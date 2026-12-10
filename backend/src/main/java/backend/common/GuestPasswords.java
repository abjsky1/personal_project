package backend.common;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;
import lombok.extern.slf4j.Slf4j;

// 비회원의 비밀번호를 해시로 만들고 맞춰 보는 곳 (JM-141). 피드백, 댓글, 글이 함께 쓴다.
//
// 비회원의 글, 댓글, 피드백은 남길 때 넣은 비밀번호로 지우거나 고친다. 해시(BCrypt)는 한 번에 0.1초쯤 CPU를 쓴다.
// 막는 것이 없으면 남의 비밀번호를 끝없이 대 볼 수 있고, 한꺼번에 몰린 요청이 CPU를 다 써서 사이트 전체가 느려진다. 그래서 둘을 둔다.
// 1. 틀린 횟수: 같은 글(댓글, 피드백)마다 틀린 비밀번호는 1시간에 5번, 하루 20번까지 (application.properties).
//    넘으면 맞춰 보지 않고 TOO_MANY_PASSWORD_TRIES(429). 맞으면 센 것을 돌려준다 (틀린 것만 센다: 메모를 여러 번 고쳐도 막히지 않게)
//    좋아요(LikeRateLimiter)처럼 IP가 아니라 번호마다 센다. 서버 메모리에만 두어서, 서버를 다시 켜면(배포) 처음부터 센다
// 2. 동시에 계산하는 수: 해시는 한 번에 2개까지 (운영 서버의 vCPU가 둘). 1초 기다려도 차례가 오지 않으면 PASSWORD_CHECK_BUSY(503)
//    몰린 요청이 CPU를 다 쓰지 않게 해서, 피드나 상세 같은 다른 화면이 같이 느려지지 않게 한다
// 트랜잭션 안에서 부르지 않는다: 해시를 계산하는 동안 DB 연결을 쥐지 않게 (부르는 쪽이 읽기와 쓰기를 따로 짧게 한다).
// 부르는 쪽은 DB를 읽기 전에 requireTriesLeft로 막힌 번호인지 먼저 본다: 막힌 번호에 몰린 요청은 DB 연결도 쓰지 않고 429로 끝난다
// 글 올리기(PostService.create)의 해시는 업로드 횟수 제한(UploadLimiter)을 지난 뒤라 여기를 지나지 않는다. 회원의 비밀번호는 LoginService가 따로 센다
@Slf4j
@Component
public class GuestPasswords {

    // 비밀번호를 맞춰 보다 난 에러들: 틀림, 틀린 횟수를 다 씀, 차례가 오지 않음.
    // 웹의 삭제와 메모 수정, 확정 폼은 이것만 그 칸 아래에 문구로 보여 주고, 다른 에러(없는 글 등)는 에러 화면으로 보낸다
    public static final Set<ErrorCode> PASSWORD_ERRORS = EnumSet.of(
            ErrorCode.INVALID_PASSWORD , ErrorCode.TOO_MANY_PASSWORD_TRIES , ErrorCode.PASSWORD_CHECK_BUSY);

    // 비밀번호로 지키는 것의 종류. 같은 번호라도 글과 댓글은 따로 센다.
    // logName: 로그에 남기는 이름 (전과 같은 "Password mismatch: commentId=..." 줄이 되게)
    public enum Target {
        POST("postId") , COMMENT("commentId") , FEEDBACK("feedbackId");

        private final String logName;

        Target(String logName){
            this.logName = logName;
        }
    }

    private final PasswordEncoder passwordEncoder;
    private final int perHour;
    private final int perDay;
    private final long waitMillis;
    // 양동이가 시간을 재는 시계 (서버에서는 시스템 시계, 테스트에서는 바꿔 넣는다)
    private final TimeMeter timeMeter;
    // 해시를 계산할 차례표. 차례가 오는 순서대로 준다 (fair)
    private final Semaphore hashing;

    // 번호별 틀린 횟수 양동이 (키는 "COMMENT:15"처럼 종류와 번호). 하루 동안 쓰지 않은 양동이는 지운다 → 메모리가 끝없이 늘지 않는다
    private final Cache<String,Bucket> wrongTries = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofDays(1))
            .maximumSize(100_000)
            .build();

    // 서버에서 쓰는 생성자: 숫자는 application.properties에서 가져온다
    // @Autowired: 생성자가 둘이라 Spring이 어느 것을 쓸지 알려 준다 (UploadLimiter와 같다)
    @Autowired
    public GuestPasswords(
            PasswordEncoder passwordEncoder ,
            @Value("${app.rate-limit.password-wrong-per-target-per-hour}") int perHour ,
            @Value("${app.rate-limit.password-wrong-per-target-per-day}") int perDay ,
            @Value("${app.guest-password.hashing-at-once}") int hashingAtOnce ,
            @Value("${app.guest-password.wait-ms}") long waitMillis){
        this(passwordEncoder , perHour , perDay , hashingAtOnce , waitMillis , TimeMeter.SYSTEM_MILLISECONDS);
    }

    // 테스트용: 양동이의 시계를 바꿔 넣는다 (1시간, 하루가 지난 것을 흉내 낸다)
    GuestPasswords(PasswordEncoder passwordEncoder , int perHour , int perDay , int hashingAtOnce , long waitMillis , TimeMeter timeMeter){
        this.passwordEncoder = passwordEncoder;
        this.perHour = perHour;
        this.perDay = perDay;
        this.waitMillis = waitMillis;
        this.timeMeter = timeMeter;
        this.hashing = new Semaphore(hashingAtOnce , true);
    }

    // 비회원이 남길 때: 비밀번호를 해시로 바꾼다. 같은 비밀번호도 매번 다른 해시가 나온다 (salt)
    // 차례를 기다려도 오지 않으면 PASSWORD_CHECK_BUSY (저장하지 않는다)
    public String encode(String password){
        return hashed(() -> passwordEncoder.encode(password) , "new");
    }

    // 이 번호에 틀린 횟수를 이미 다 썼으면 TOO_MANY_PASSWORD_TRIES (지우기, 메모 수정, 확정이 글이나 댓글, 피드백을 DB에서 읽기 전에 부른다)
    // 같은 번호에 몰린 요청을 DB를 읽기 전에 끝내서, DB 연결을 다른 화면에 남겨 둔다 (429마다 한 번씩 읽으면 연결이 그 일에 쓰인다)
    // 양동이를 만들지는 않는다: 맞춰 본 적이 없는 번호는 그냥 지나간다 (없는 번호로 메모리를 채우지 못하게. 양동이는 check가 만든다)
    public void requireTriesLeft(Target target , Long id){
        Bucket bucket = wrongTries.getIfPresent(key(target , id));
        // getAvailableTokens: 지금 남은 횟수 (1시간과 하루 가운데 적은 쪽)
        if(bucket != null && bucket.getAvailableTokens() < 1){
            log.warn("Password tries used up: {}" , target.logName + "=" + id);
            throw new BusinessException(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        }
    }

    // 비회원의 것을 지우거나 고칠 때: 넣은 비밀번호가 맞는지 본다. 맞으면 그냥 돌아온다
    // - 비밀번호를 넣지 않았거나(null) 비밀번호가 없는 것(passwordHash가 null)은 맞춰 보지 않고 INVALID_PASSWORD (해시를 쓰지 않아 세지 않는다)
    // - 이 번호에 틀린 횟수를 다 썼으면 맞춰 보지 않고 TOO_MANY_PASSWORD_TRIES
    // - 틀리면 INVALID_PASSWORD
    // 틀리면 로그를 남긴다 (기획서 5절). 입력한 비밀번호 자체는 절대 로그에 남기지 않는다
    public void check(Target target , Long id , String password , String passwordHash){
        String name = target.logName + "=" + id;
        if(password == null || passwordHash == null){
            log.warn("Password mismatch: {}" , name);
            throw new BusinessException(ErrorCode.INVALID_PASSWORD);
        }

        // get(키, 없을 때 만드는 방법): 이 번호의 양동이가 없으면 새로 만들어 넣고, 있으면 그대로 꺼낸다
        Bucket bucket = wrongTries.get(key(target , id) , key -> newBucket());
        // 맞춰 보기 전에 한 번을 먼저 쓴다: 한꺼번에 온 요청들이 남은 횟수보다 많이 맞춰 보지 못하게
        if(!bucket.tryConsume(1)){
            log.warn("Password tries used up: {}" , name);
            throw new BusinessException(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        }

        boolean matched;
        try{
            // matches(입력한 비밀번호, 저장된 해시): 입력값을 같은 방식으로 해시해서 저장된 해시와 같은지 비교한다
            matched = hashed(() -> passwordEncoder.matches(password , passwordHash) , name);
        }catch(BusinessException busy){
            // 차례가 오지 않아 맞춰 보지 못했다 → 센 것을 돌려준다
            bucket.addTokens(1);
            throw busy;
        }
        if(matched){
            // 맞았으면 센 것을 돌려준다 (틀린 것만 센다)
            bucket.addTokens(1);
            return;
        }
        log.warn("Password mismatch: {}" , name);
        throw new BusinessException(ErrorCode.INVALID_PASSWORD);
    }

    // 해시 계산 하나를 차례대로 한다. 동시에 계산하는 수가 다 찼으면 waitMillis까지 기다리고, 그래도 차례가 오지 않으면 PASSWORD_CHECK_BUSY
    // name: 로그에 남길 대상 (남기기면 "new")
    private <T> T hashed(Supplier<T> work , String name){
        boolean got;
        try{
            got = hashing.tryAcquire(waitMillis , TimeUnit.MILLISECONDS);
        }catch(InterruptedException e){
            // 서버가 꺼지는 중이다. 끊긴 표시를 되살려 두고 차례가 오지 않은 것으로 끝낸다
            Thread.currentThread().interrupt();
            got = false;
        }
        if(!got){
            log.warn("Password hashing busy: {}" , name);
            throw new BusinessException(ErrorCode.PASSWORD_CHECK_BUSY);
        }
        try{
            return work.get();
        }finally{
            hashing.release();
        }
    }

    // 양동이를 찾는 열쇠: "COMMENT:15"처럼 종류와 번호
    private static String key(Target target , Long id){
        return target.name() + ":" + id;
    }

    // 1시간 양동이는 조금씩 계속 채우고 (5번이면 12분에 1번), 하루 양동이는 하루가 지나면 한꺼번에 채운다 (LikeRateLimiter와 같은 방식)
    private Bucket newBucket(){
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(perHour).refillGreedy(perHour , Duration.ofHours(1)))
                .addLimit(limit -> limit.capacity(perDay).refillIntervally(perDay , Duration.ofDays(1)))
                .withCustomTimePrecision(timeMeter)
                .build();
    }
}
