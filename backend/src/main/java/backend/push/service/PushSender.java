package backend.push.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import backend.push.VapidSigner;
import backend.push.WebPushCrypto;
import backend.push.model.entity.PushSubscription;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

// 웹 푸시 하나를 보낸다 (JM-120). 브라우저 회사의 푸시 서버가 받아서 그 기기에 전한다 (구글, 애플, 모질라. 돈이 들지 않는다)
// 1. 알림 글(JSON)을 기기의 열쇠로 암호화한다 (RFC 8291, WebPushCrypto). 푸시 서버는 내용을 읽지 못한다
// 2. 우리 서버가 보냈다는 서명을 붙인다 (VAPID, RFC 8292, VapidSigner). 열쇠 한 쌍은 서버 .env에만 있다
// 3. 기기의 푸시 주소로 POST. 201이면 보냄, 404와 410은 그 자리가 없어진 것 (부른 쪽이 지운다)
// 열쇠가 비어 있으면 보내지 않는다(isReady false): 내 PC와 테스트, 운영에 열쇠를 넣기 전
@Slf4j
@Component
public class PushSender {

    public enum Outcome {
        SENT ,
        GONE ,
        FAILED
    }

    private final VapidSigner signer;
    private final String publicKey;
    private final JsonMapper jsonMapper;
    // 다른 주소로 넘기는 답(3xx)은 따라가지 않는다 (푸시 서버가 아닌 곳으로 가지 않게, PushEndpoints와 같은 까닭)
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    // app.push.*: application.properties. 열쇠는 서버 .env의 APP_PUSH_VAPID_PUBLIC_KEY, APP_PUSH_VAPID_PRIVATE_KEY (base64url)
    public PushSender(@Value("${app.push.vapid-public-key:}") String publicKey , @Value("${app.push.vapid-private-key:}") String privateKey ,
            @Value("${app.push.subject:https://jjikmuk.com}") String subject , JsonMapper jsonMapper){
        this.jsonMapper = jsonMapper;
        VapidSigner made = null;
        if(publicKey.isBlank() || privateKey.isBlank()){
            log.info("Push keys not set, meal reminders are off");
        }
        else{
            try{
                made = new VapidSigner(publicKey.strip() , privateKey.strip() , subject);
            }catch(IllegalArgumentException e){
                // 열쇠 한 쌍이 서로 맞지 않거나 모양이 틀렸다. 서버는 켜지게 두고 알림만 끈다 (ERROR라 운영자 메일이 간다)
                log.error("Push keys are wrong, meal reminders are off: {}" , e.getMessage());
            }
        }
        this.signer = made;
        this.publicKey = made == null ? null : publicKey.strip();
    }

    public boolean isReady(){
        return signer != null;
    }

    // 브라우저가 구독할 때 쓰는 공개 열쇠 (보낼 수 없으면 null)
    public String publicKey(){
        return publicKey;
    }

    // ttl: 기기가 꺼져 있을 때 푸시 서버가 들고 기다리는 시간. 끼니 알림은 끼니가 지나면 쓸모가 없어 30분이다
    // 기다리지 않고 바로 돌아온다 (결과는 나중에 채워지는 CompletableFuture). 1분마다 도는 일정의 스레드를 붙잡지 않게 (PR 전 검토)
    // 한 요청은 응답을 다 받을 때까지 15초가 한도다: 머리만 보내고 멈춘 서버도 15초 뒤 실패로 끝난다
    // (HttpRequest.timeout은 응답 머리까지만 재서 따로 건다)
    public CompletableFuture<Outcome> send(PushSubscription subscription , ReminderMessage message , Duration ttl){
        if(signer == null || !PushEndpoints.isAllowed(subscription.getEndpoint())){
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        HttpRequest request;
        try{
            byte[] payload = jsonMapper.writeValueAsBytes(message);
            byte[] body = WebPushCrypto.encrypt(payload , Base64.getUrlDecoder().decode(subscription.getP256dh()) ,
                    Base64.getUrlDecoder().decode(subscription.getAuth()));
            request = HttpRequest.newBuilder(URI.create(subscription.getEndpoint()))
                    .timeout(Duration.ofSeconds(10))
                    .header("TTL" , String.valueOf(ttl.toSeconds()))
                    .header("Urgency" , "normal")
                    .header("Content-Encoding" , "aes128gcm")
                    .header("Content-Type" , "application/octet-stream")
                    .header("Authorization" , signer.authorization(subscription.getEndpoint() , Instant.now()))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
        }catch(IllegalArgumentException e){
            log.warn("Push send failed: subscriptionId={}, cause={}" , subscription.getId() , String.valueOf(e));
            return CompletableFuture.completedFuture(Outcome.FAILED);
        }
        return client.sendAsync(request , HttpResponse.BodyHandlers.discarding())
                .orTimeout(15 , TimeUnit.SECONDS)
                .handle((response , error) -> {
                    if(error != null){
                        log.warn("Push send failed: subscriptionId={}, cause={}" , subscription.getId() , String.valueOf(error));
                        return Outcome.FAILED;
                    }
                    Outcome outcome = outcomeOf(response.statusCode());
                    if(outcome == Outcome.FAILED){
                        log.warn("Push send refused: subscriptionId={}, status={}" , subscription.getId() , response.statusCode());
                    }
                    return outcome;
                });
    }

    // 푸시 서버의 답: 2xx는 보냄(보통 201), 404와 410은 그 자리가 없어졌다(앱을 지웠거나 알림을 끔), 그 밖은 실패
    static Outcome outcomeOf(int status){
        if(status >= 200 && status < 300){
            return Outcome.SENT;
        }
        if(status == 404 || status == 410){
            return Outcome.GONE;
        }
        return Outcome.FAILED;
    }
}
