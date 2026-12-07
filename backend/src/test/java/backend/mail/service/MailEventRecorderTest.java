package backend.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import backend.mail.model.entity.MailEventType;
import backend.mail.model.entity.MailKind;
import tools.jackson.databind.json.JsonMapper;

// SES 알림 JSON을 어떻게 읽어 남기는지 (JM-114). DB 없이 JdbcTemplate을 가짜로 두고 보낸 값만 본다
// 알림의 모양은 12-07 운영자가 SES 콘솔에서 시뮬레이터로 보낸 반송 알림을 줄인 것이다 (계정 번호, IP는 지움)
class MailEventRecorderTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final MailEventRecorder recorder = new MailEventRecorder(jdbc , JsonMapper.builder().build());

    // 반송 알림 하나. tags: 보낼 때 붙인 꼬리표가 SES가 붙인 것(ses:...)과 함께 온다
    private static String bounce(String subType , String tags){
        return """
                {"eventType":"Bounce","bounce":{"feedbackId":"f-1","bounceType":"Permanent","bounceSubType":"%s",
                "bouncedRecipients":[{"emailAddress":"Someone@Naver.com","action":"failed","status":"5.1.1"}],
                "timestamp":"2026-12-07T03:47:16.688Z"},
                "mail":{"timestamp":"2026-12-07T03:47:16.100Z","source":"no-reply@jjikmuk.com","messageId":"m-1",
                "destination":["Someone@Naver.com"],"tags":{"ses:configuration-set":["macros-mail"]%s}}}
                """.formatted(subType , tags);
    }

    @Test
    void 반송_알림에서_종류와_까닭과_꼬리표와_받는_곳의_도메인과_때를_읽는다(){
        MailEventRecorder.Parsed event = recorder.parse(bounce("General" , ",\"kind\":[\"SIGNUP_CODE\"]"));

        assertThat(event).isEqualTo(new MailEventRecorder.Parsed(MailEventType.BOUNCE , "Permanent/General" , MailKind.SIGNUP_CODE ,
                "naver.com" , "m-1" , Instant.parse("2026-12-07T03:47:16.100Z") , Instant.parse("2026-12-07T03:47:16.688Z") , null));
    }

    // 계정 금지 목록에 있어 SES가 보내지 않은 메일도 반송으로 온다 (반송률에는 세지 않는다)
    @Test
    void 금지_목록이라_보내지_않은_메일과_꼬리표_없는_메일도_읽는다(){
        MailEventRecorder.Parsed event = recorder.parse(bounce("OnAccountSuppressionList" , ""));

        assertThat(event.detail()).isEqualTo("Permanent/OnAccountSuppressionList");
        // SES 콘솔에서 직접 보낸 메일처럼 꼬리표가 없으면 비어 있다. 모르는 꼬리표 값도 비어 있다
        assertThat(event.kind()).isNull();
        assertThat(recorder.parse(bounce("General" , ",\"kind\":[\"NOPE\"]")).kind()).isNull();
    }

    @Test
    void 스팸_신고는_신고_종류를_늦어짐은_까닭을_전달은_걸린_시간을_읽는다(){
        String mail = "\"mail\":{\"timestamp\":\"2026-12-07T03:00:00Z\",\"messageId\":\"m-2\",\"destination\":[\"a@b.com\"],"
                + "\"tags\":{\"kind\":[\"LOGIN_BLOCKED\"]}}";

        MailEventRecorder.Parsed complaint = recorder.parse("{\"eventType\":\"Complaint\",\"complaint\":{\"complaintFeedbackType\":\"abuse\","
                + "\"timestamp\":\"2026-12-07T03:05:00Z\"}," + mail + "}");
        assertThat(complaint.type()).isEqualTo(MailEventType.COMPLAINT);
        assertThat(complaint.detail()).isEqualTo("abuse");
        assertThat(complaint.kind()).isEqualTo(MailKind.LOGIN_BLOCKED);
        assertThat(complaint.eventAt()).isEqualTo(Instant.parse("2026-12-07T03:05:00Z"));

        // 금지 목록이라 보내지 않은 신고는 신고 종류 대신 그것을 남긴다
        MailEventRecorder.Parsed suppressed = recorder.parse("{\"eventType\":\"Complaint\",\"complaint\":{\"complaintSubType\":\"OnAccountSuppressionList\","
                + "\"timestamp\":\"2026-12-07T03:05:00Z\"}," + mail + "}");
        assertThat(suppressed.detail()).isEqualTo("OnAccountSuppressionList");

        MailEventRecorder.Parsed delay = recorder.parse("{\"eventType\":\"DeliveryDelay\",\"deliveryDelay\":{\"delayType\":\"MailboxFull\","
                + "\"timestamp\":\"2026-12-07T03:10:00Z\"}," + mail + "}");
        assertThat(delay.type()).isEqualTo(MailEventType.DELAY);
        assertThat(delay.detail()).isEqualTo("MailboxFull");

        MailEventRecorder.Parsed delivery = recorder.parse("{\"eventType\":\"Delivery\",\"delivery\":{\"processingTimeMillis\":612,"
                + "\"timestamp\":\"2026-12-07T03:00:01Z\"}," + mail + "}");
        assertThat(delivery.type()).isEqualTo(MailEventType.DELIVERY);
        assertThat(delivery.detail()).isNull();
        assertThat(delivery.deliveryMs()).isEqualTo(612);
        assertThat(delivery.recipientDomain()).isEqualTo("b.com");
    }

    // 구독의 원시 메시지 전송이 꺼지면 SNS 봉투에 싸여 온다. 봉투를 벗겨 같은 값을 읽는다
    @Test
    void SNS_봉투에_싸인_알림도_읽는다(){
        String inner = bounce("General" , ",\"kind\":[\"SIGNUP_CODE\"]");
        String wrapped = "{\"Type\":\"Notification\",\"MessageId\":\"sns-1\",\"Message\":"
                + JsonMapper.builder().build().writeValueAsString(inner) + "}";

        assertThat(recorder.parse(wrapped)).isEqualTo(recorder.parse(inner)).isNotNull();
    }

    // int에 들어가지 않는 숫자는 버리고 나머지는 남긴다 (예외로 같은 알림을 계속 다시 읽지 않게)
    @Test
    void 걸린_시간이_너무_크면_비우고_남긴다(){
        MailEventRecorder.Parsed delivery = recorder.parse("{\"eventType\":\"Delivery\",\"delivery\":{\"processingTimeMillis\":30000000000,"
                + "\"timestamp\":\"2026-12-07T03:00:01Z\"},\"mail\":{\"timestamp\":\"2026-12-07T03:00:00Z\",\"messageId\":\"m-5\"}}");

        assertThat(delivery.type()).isEqualTo(MailEventType.DELIVERY);
        assertThat(delivery.deliveryMs()).isNull();
    }

    // 구성 세트에 SNS를 붙일 때 SES가 보내는 확인 글은 12-07 우편함에 실제로 들어왔다 (65바이트)
    @Test
    void 알림이_아니면_남기지_않는다(){
        for(String body : new String[] {
                "Successfully validated SNS topic for Amazon SES event publishing.",
                "",
                "{}",
                "[1, 2]",
                // 고르지 않은 종류
                "{\"eventType\":\"Send\",\"send\":{},\"mail\":{\"messageId\":\"m-3\",\"timestamp\":\"2026-12-07T03:00:00Z\"}}",
                // 메일 번호가 없다
                "{\"eventType\":\"Delivery\",\"delivery\":{\"timestamp\":\"2026-12-07T03:00:01Z\"},\"mail\":{}}",
                // 때가 없다
                "{\"eventType\":\"Delivery\",\"delivery\":{},\"mail\":{\"messageId\":\"m-4\"}}"}){
            assertThat(recorder.parse(body)).as(body).isNull();
            recorder.record(body);
        }
        recorder.record(null);
        verify(jdbc , never()).update(anyString() , any(Object[].class) , any(int[].class));
    }

    @Test
    void 저장할_때는_칸_차례대로_보내고_때는_UTC로_보낸다(){
        when(jdbc.update(anyString() , any(Object[].class) , any(int[].class))).thenReturn(1);

        recorder.record(bounce("General" , ",\"kind\":[\"SIGNUP_CODE\"]"));

        ArgumentCaptor<Object[]> values = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(anyString() , values.capture() , any(int[].class));
        assertThat(values.getValue()).hasSize(9);
        assertThat(values.getValue()).startsWith("BOUNCE" , "Permanent/General" , "SIGNUP_CODE" , "naver.com" , "m-1" ,
                LocalDateTime.parse("2026-12-07T03:47:16.100") , LocalDateTime.parse("2026-12-07T03:47:16.688") , null);
    }

    @Test
    void 받는_주소는_도메인만_소문자로_남긴다(){
        assertThat(MailEventRecorder.domainOf("Kim.Test@Company.CO.KR")).isEqualTo("company.co.kr");
        assertThat(MailEventRecorder.domainOf("no-at-sign")).isNull();
        assertThat(MailEventRecorder.domainOf("ends-with@")).isNull();
        assertThat(MailEventRecorder.domainOf("a@" + "b".repeat(300))).hasSize(MailEventRecorder.MAX_DOMAIN);
    }
}
