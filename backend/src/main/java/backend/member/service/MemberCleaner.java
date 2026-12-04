package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import backend.common.logging.TraceIdFilter;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.PendingSignupRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 하루가 지나도 코드를 확인하지 않은 가입(이메일이 들어 있다)과 끝난 로그인을 한 시간마다 지운다
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.member.cleanup.enabled" , havingValue = "true" , matchIfMissing = true)
public class MemberCleaner {

    static final Duration PENDING_LIFE = Duration.ofDays(1);

    private final PendingSignupRepository pendingSignupRepository;
    private final MemberLoginRepository memberLoginRepository;

    @Scheduled(initialDelayString = "${app.member.cleanup.initial-delay}" , fixedDelayString = "${app.member.cleanup.interval}")
    public void clean(){
        MDC.put(TraceIdFilter.TRACE_ID_KEY , "member-" + UUID.randomUUID().toString().substring(0 , 8));
        try{
            Instant now = Instant.now();
            int signups = pendingSignupRepository.deleteCreatedBefore(now.minus(PENDING_LIFE));
            int logins = memberLoginRepository.deleteExpired(now);
            if(signups + logins > 0){
                log.info("Member cleanup: signups={}, logins={}" , signups , logins);
            }
        }catch(RuntimeException e){
            // DB가 잠깐 안 될 때. 경고만 남긴다 (밖으로 던지면 Spring이 ERROR로 적어 에러 메일이 간다). 다음 시간에 다시 지운다
            log.warn("Member cleanup stopped: {}" , e.getClass().getSimpleName());
        }finally{
            MDC.remove(TraceIdFilter.TRACE_ID_KEY);
        }
    }
}
