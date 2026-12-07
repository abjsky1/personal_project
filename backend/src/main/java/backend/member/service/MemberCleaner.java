package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import backend.common.logging.TraceIdFilter;
import backend.mail.model.repository.MailEventRepository;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.PasswordResetRepository;
import backend.member.model.repository.PendingSignupRepository;
import backend.userevent.model.repository.UserEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 하루가 지나도 코드를 확인하지 않은 가입과 끝나지 않은 비밀번호 찾기(둘 다 이메일이 들어 있다)와 끝난 로그인, 1년이 지난 가입과 로그인 기록(IP가 들어 있다)과
// 1년이 지난 메일 알림(mail_events)을 한 시간마다 지운다
// 기록(user_events)에 글과 댓글 같은 쓰기가 더해지면 지우기를 회원 밖의 일꾼으로 옮긴다
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.member.cleanup.enabled" , havingValue = "true" , matchIfMissing = true)
public class MemberCleaner {

    static final Duration PENDING_LIFE = Duration.ofDays(1);
    // 기록을 두는 기간 (1년은 안, 기획서 20.7)
    static final Duration EVENT_LIFE = Duration.ofDays(365);

    private final PendingSignupRepository pendingSignupRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final UserEventRepository userEventRepository;
    private final MailEventRepository mailEventRepository;

    @Scheduled(initialDelayString = "${app.member.cleanup.initial-delay}" , fixedDelayString = "${app.member.cleanup.interval}")
    public void clean(){
        MDC.put(TraceIdFilter.TRACE_ID_KEY , "member-" + UUID.randomUUID().toString().substring(0 , 8));
        try{
            Instant now = Instant.now();
            int signups = pendingSignupRepository.deleteCreatedBefore(now.minus(PENDING_LIFE));
            int resets = passwordResetRepository.deleteCreatedBefore(now.minus(PENDING_LIFE));
            int logins = memberLoginRepository.deleteExpired(now);
            int events = userEventRepository.deleteCreatedBefore(now.minus(EVENT_LIFE));
            int mails = mailEventRepository.deleteCreatedBefore(now.minus(EVENT_LIFE));
            if(signups + resets + logins + events + mails > 0){
                log.info("Member cleanup: signups={}, resets={}, logins={}, events={}, mailEvents={}" , signups , resets , logins , events ,
                        mails);
            }
        }catch(RuntimeException e){
            // DB가 잠깐 안 될 때. 경고만 남긴다 (밖으로 던지면 Spring이 ERROR로 적어 에러 메일이 간다). 다음 시간에 다시 지운다
            log.warn("Member cleanup stopped: {}" , e.getClass().getSimpleName());
        }finally{
            MDC.remove(TraceIdFilter.TRACE_ID_KEY);
        }
    }
}
