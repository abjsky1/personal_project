package backend.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import backend.mail.model.entity.MailEvent;
import backend.mail.model.entity.MailEventType;
import backend.mail.model.entity.MailKind;
import backend.mail.model.repository.MailEventRepository;
import backend.mail.service.MailEventRecorder;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.PasswordCodeTryRepository;
import backend.member.model.repository.PasswordResetRepository;
import backend.member.model.repository.PendingSignupRepository;
import backend.member.service.MemberCleaner;

// mail_events를 진짜 DB(개발 MySQL)에 넣어 본다 (JM-114): 같은 알림은 한 줄, 때는 UTC로 넣고 같은 때로 읽기, 1년 뒤 지우기
// 이 테스트가 넣은 줄은 메일 번호가 jmtest-로 시작하고, 앞뒤로 지운다
@SpringBootTest
class MailEventsDbTest {

    @Autowired
    private MailEventRecorder recorder;

    @Autowired
    private MailEventRepository mailEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PendingSignupRepository pendingSignupRepository;

    @Autowired
    private PasswordResetRepository passwordResetRepository;

    @Autowired
    private PasswordCodeTryRepository passwordCodeTryRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @BeforeEach
    @AfterEach
    void 시험_줄을_지운다(){
        jdbcTemplate.update("DELETE FROM mail_events WHERE ses_message_id LIKE 'jmtest-%'");
    }

    private static String delivery(String messageId){
        return "{\"eventType\":\"Delivery\",\"delivery\":{\"processingTimeMillis\":612,\"timestamp\":\"2026-12-07T03:00:01.250Z\"},"
                + "\"mail\":{\"timestamp\":\"2026-12-07T03:00:00.638Z\",\"messageId\":\"" + messageId + "\","
                + "\"destination\":[\"success@simulator.amazonses.com\"],\"tags\":{\"kind\":[\"TEST\"]}}}";
    }

    @Test
    void 같은_알림이_두_번_와도_한_줄만_남고_때는_넣은_그대로_읽힌다(){
        recorder.record(delivery("jmtest-1"));
        recorder.record(delivery("jmtest-1"));

        assertThat(mailEventRepository.findTop50ByOrderByIdDesc()).filteredOn(event -> event.getSesMessageId().equals("jmtest-1"))
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getType()).isEqualTo(MailEventType.DELIVERY);
                    assertThat(event.getKind()).isEqualTo(MailKind.TEST);
                    assertThat(event.getRecipientDomain()).isEqualTo("simulator.amazonses.com");
                    assertThat(event.getDeliveryMs()).isEqualTo(612);
                    // JDBC로 넣은 UTC 때를 JPA가 같은 때로 읽는다 (9시간 어긋나면 여기서 걸린다)
                    assertThat(event.getSentAt()).isEqualTo(Instant.parse("2026-12-07T03:00:00.638Z"));
                    assertThat(event.getEventAt()).isEqualTo(Instant.parse("2026-12-07T03:00:01.250Z"));
                    assertThat(Duration.between(event.getCreatedAt() , Instant.now()).abs()).isLessThan(Duration.ofMinutes(1));
                });
    }

    @Test
    void 일_년이_지난_알림은_지운다(){
        recorder.record(delivery("jmtest-old"));
        recorder.record(delivery("jmtest-almost"));
        recorder.record(delivery("jmtest-new"));
        jdbcTemplate.update("UPDATE mail_events SET created_at = created_at - INTERVAL 366 DAY WHERE ses_message_id = 'jmtest-old'");
        // 1년이 아직 안 된 줄은 남는다 (보관 기간을 짧게 바꾸면 여기서 걸린다)
        jdbcTemplate.update("UPDATE mail_events SET created_at = created_at - INTERVAL 364 DAY WHERE ses_message_id = 'jmtest-almost'");

        // 운영에서 한 시간마다 도는 지우기를 직접 부른다 (테스트에서는 일정이 꺼져 있다)
        new MemberCleaner(pendingSignupRepository , passwordResetRepository , passwordCodeTryRepository , memberLoginRepository ,
                mailEventRepository)
                .clean();

        assertThat(mailEventRepository.findTop50ByOrderByIdDesc()).extracting(MailEvent::getSesMessageId)
                .contains("jmtest-new" , "jmtest-almost").doesNotContain("jmtest-old");
    }
}
