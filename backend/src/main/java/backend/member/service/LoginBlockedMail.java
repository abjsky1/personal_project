package backend.member.service;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

// 로그인을 막았다는 안내 메일을 요청 밖에서 보낸다 (JM-157)
// 요청은 메일을 기다리지 않고 바로 답한다: SES에 보내는 데 0.15초쯤 걸리는데, 회원이 아닌 아이디는 보낼 곳이 없어 메일이 없다.
// 기다리면 열 번째 틀림의 답이 회원의 아이디일 때만 늦어진다
// 일꾼 스레드 하나를 이 클래스가 직접 둔다 (PageFlowRecorder와 같은 까닭):
// - @Async로 AI 분석의 실행기(spring.task.execution, 2명, 줄 50)에 맡기면 분석이 밀린 동안 메일도 밀리고, 줄이 차면 맡기기가 거절되어 로그인 답이 실패한다
// - 실행기를 빈으로 하나 더 두면 Spring Boot가 분석의 실행기를 만들지 않는다
// app.member.login-blocked-mail.async=false면 부른 스레드에서 바로 보낸다 (테스트가 이렇게 쓴다: 보낸 메일을 바로 확인한다)
@Slf4j
@Component
public class LoginBlockedMail {

    // MemberMailer는 회원 기능이 켜졌을 때만 있다
    private final ObjectProvider<MemberMailer> mailer;
    // null이면 부른 스레드에서 바로 보낸다
    private final ExecutorService worker;

    public LoginBlockedMail(ObjectProvider<MemberMailer> mailer , @Value("${app.member.login-blocked-mail.async:true}") boolean async){
        this.mailer = mailer;
        this.worker = async ? Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task , "login-blocked-mail");
            thread.setDaemon(true);
            return thread;
        }) : null;
    }

    // 일꾼에게 맡기고 바로 돌아간다. 보내지 못하면 메일러가 ERROR 로그를 남긴다 (SesMemberMailer.send)
    public void send(String email){
        if(worker == null){
            sendNow(email);
            return;
        }
        // 일꾼 스레드의 로그에도 이 요청의 [traceId]가 찍히게 넘겨준다 (AsyncConfig와 같은 이유)
        Map<String,String> context = MDC.getCopyOfContextMap();
        try{
            worker.execute(() -> {
                if(context != null){
                    MDC.setContextMap(context);
                }
                try{
                    sendNow(email);
                }finally{
                    MDC.clear();
                }
            });
        }catch(RejectedExecutionException e){
            // 서버를 끄는 중이다 (배포). 이 한 통은 보내지 못한다: 막힌 것은 그대로고, 로그인 화면이 비밀번호 찾기를 알린다
            log.warn("Login blocked mail not sent: shutting down");
        }
    }

    private void sendNow(String email){
        MemberMailer found = mailer.getIfAvailable();
        if(found != null){
            found.sendLoginBlocked(email);
        }
    }

    // 서버를 끌 때(배포) 맡은 메일을 5초까지 마저 보낸다
    @PreDestroy
    void stop() throws InterruptedException{
        if(worker == null){
            return;
        }
        worker.shutdown();
        if(!worker.awaitTermination(5 , TimeUnit.SECONDS)){
            log.warn("Login blocked mails not sent at shutdown: {}" , worker.shutdownNow().size());
        }
    }
}
