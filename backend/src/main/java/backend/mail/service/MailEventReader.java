package backend.mail.service;

import java.time.Duration;
import java.util.List;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import backend.common.logging.TraceIdFilter;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

// 우편함(SQS macros-mail-events)에서 SES 알림을 꺼내 MailEventRecorder로 남기고 지운다 (JM-114, 기획서 20.7)
// 길: SES 구성 세트 macros-mail → SNS 주제 macros-mail-events → 이 우편함 (AWS 콘솔에서 운영자가 만듦, 12-07)
//
// ① 오래 기다리기(long polling): 우편함을 열고 알림이 올 때까지 최대 20초 기다린다. 오면 그 자리에서 바로 받고,
//    20초 동안 없으면 빈손으로 돌아와 곧바로 다시 연다. 알림은 들어오자마자 받고, 여는 횟수는 한 달 약 13만 번이다 (SQS 무료 한도 100만 번)
// ② 전용 스레드 하나: @Scheduled 일꾼(둘)을 20초씩 붙잡지 않게 따로 돈다. SmartLifecycle: app이 다 켜진 뒤 시작하고 끌 때 먼저 멈춘다
// ③ 적은 뒤에 지운다: 적다가 실패하면(DB가 잠깐 안 됨) 지우지 않아서, 30초 뒤(우편함의 표시 제한 시간) 다시 나타나 또 읽는다.
//    배포 중에는 app 둘이 같이 읽지만 우편함이 한 알림을 한쪽에만 준다. 그래도 두 번 오면 표의 유일 색인이 한 줄로 막는다
// ④ 실패하면 1분 쉬고 다시: 잠깐의 끊김은 WARN, 5번 이어서 실패하면 ERROR 한 줄로 에러 경보 메일이 가게 한다 (권한이 빠졌을 때 등)
// ⑤ app.member.mailer=ses일 때만 켜진다 (운영). 내 PC와 테스트에는 이 빈이 없다
@Slf4j
@Component
@ConditionalOnProperty(name = "app.member.mailer" , havingValue = "ses")
public class MailEventReader implements SmartLifecycle {

    static final int ALERT_AFTER = 5;

    private final SqsClient sqs;
    private final MailEventRecorder recorder;
    private final String queueName;
    private final int waitSeconds;
    private final Duration retryAfter;

    private volatile boolean running;
    // 테스트가 스레드가 끝났는지 본다
    Thread worker;
    // 우편함 주소. 처음 열 때 이름으로 찾는다 (계정 번호가 든 주소를 설정에 적지 않게)
    private String queueUrl;
    private int failures;

    @Autowired
    public MailEventReader(MailEventRecorder recorder , @Value("${app.mail.region}") String region ,
            @Value("${app.mail.events.queue}") String queueName , @Value("${app.mail.events.wait-seconds}") int waitSeconds){
        // SqsClient: SQS와 통신하는 도구. 열쇠 없이 서버의 IAM 역할(macros-ec2)로 들어간다 (S3ImageStorage와 같다)
        this(SqsClient.builder().region(Region.of(region)).build() , recorder , queueName , waitSeconds , Duration.ofMinutes(1));
    }

    // 가짜 SqsClient를 넣어 보는 테스트도 이 생성자를 쓴다
    MailEventReader(SqsClient sqs , MailEventRecorder recorder , String queueName , int waitSeconds , Duration retryAfter){
        this.sqs = sqs;
        this.recorder = recorder;
        this.queueName = queueName;
        this.waitSeconds = waitSeconds;
        this.retryAfter = retryAfter;
    }

    @Override
    public void start(){
        running = true;
        worker = new Thread(this::loop , "mail-events");
        // daemon: 이 스레드가 남아 있어도 app은 꺼진다 (20초 기다리는 중일 수 있다)
        worker.setDaemon(true);
        // loop가 잡지 않는 Error(메모리 부족 등)로 스레드가 끝나면 알림이 우편함에 쌓이기만 한다. 에러 경보가 가게 ERROR 한 줄
        worker.setUncaughtExceptionHandler((thread , e) -> log.error("Mail event reader stopped: {}" , e.getClass().getSimpleName() , e));
        worker.start();
        log.info("Mail event reader started: queue={}, waitSeconds={}" , queueName , waitSeconds);
    }

    @Override
    public void stop(){
        running = false;
        if(worker != null){
            worker.interrupt();
        }
    }

    @Override
    public boolean isRunning(){
        return running;
    }

    private void loop(){
        MDC.put(TraceIdFilter.TRACE_ID_KEY , "mail-events");
        while(running){
            try{
                pollOnce();
                failures = 0;
            }catch(RuntimeException e){
                if(!running){
                    // 끄는 중에 기다림이 끊긴 것
                    break;
                }
                failures++;
                if(failures == ALERT_AFTER){
                    log.error("Mail event read failed {} times in a row: {}" , failures , e.getClass().getSimpleName());
                }
                else{
                    log.warn("Mail event read failed: {}, retry in {}" , e.getClass().getSimpleName() , retryAfter);
                }
                if(!rest()){
                    break;
                }
            }
        }
        MDC.remove(TraceIdFilter.TRACE_ID_KEY);
    }

    // 우편함을 한 번 연다: 알림이 오거나 waitSeconds가 지날 때까지 기다리고, 받은 알림을 하나씩 적고 지운다. 받은 수를 돌려준다
    int pollOnce(){
        if(queueUrl == null){
            queueUrl = sqs.getQueueUrl(GetQueueUrlRequest.builder().queueName(queueName).build()).queueUrl();
        }
        // 한 번에 10개까지 (SQS의 최대)
        List<Message> messages = sqs.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(queueUrl).maxNumberOfMessages(10).waitTimeSeconds(waitSeconds).build()).messages();
        for(Message message : messages){
            recorder.record(message.body());
            sqs.deleteMessage(DeleteMessageRequest.builder().queueUrl(queueUrl).receiptHandle(message.receiptHandle()).build());
        }
        return messages.size();
    }

    // 실패한 뒤 쉰다. 끄는 중이라 깨어났으면 false
    private boolean rest(){
        try{
            Thread.sleep(retryAfter.toMillis());
            return true;
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
