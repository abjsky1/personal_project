package backend.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import backend.common.GuestPasswords.Target;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import io.github.bucket4j.TimeMeter;

// 비회원 비밀번호를 맞춰 보는 곳의 규칙 (JM-141): 번호마다 틀린 횟수, 동시에 계산하는 수, 세지 않는 것
// Spring 없이 만든다: 숫자를 정해 넣고, 양동이의 시계와 비밀번호 도구를 테스트용으로 바꿔 넣는다
class GuestPasswordsTest {

    private final FakeEncoder encoder = new FakeEncoder();
    private final FakeTime time = new FakeTime();
    // 운영과 같은 숫자 (1시간에 5번, 하루 20번, 동시에 2개). 기다리는 시간만 테스트가 빨리 끝나게 짧게
    private final GuestPasswords guestPasswords = new GuestPasswords(encoder , 5 , 20 , 2 , 200 , time);
    // 저장된 비밀번호는 1234
    private final String hash = encoder.encode("1234");

    @Test
    void 같은_댓글에_다섯_번_틀리면_여섯_번째부터는_맞춰_보지_않고_TOO_MANY_PASSWORD_TRIES다(){
        for(int i = 0 ; i < 5 ; i++){
            assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        }
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        // 맞는 비밀번호도 맞춰 보지 않는다: 남이 다 틀려 놓으면 글쓴이도 잠시 기다린다 (12분에 1번씩 돌아온다)
        assertThat(check(Target.COMMENT , 1L , "1234")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        assertThat(encoder.matchCount.get()).isEqualTo(5);
    }

    // 틀린 것만 센다: 메모를 여러 번 고쳐도 막히지 않는다
    @Test
    void 맞은_비밀번호는_세지_않는다(){
        for(int i = 0 ; i < 4 ; i++){
            assertThat(check(Target.POST , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        }
        for(int i = 0 ; i < 10 ; i++){
            assertThat(check(Target.POST , 1L , "1234")).isNull();
        }
        assertThat(check(Target.POST , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        assertThat(check(Target.POST , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
    }

    // 다른 번호와 다른 종류(글, 댓글, 피드백)는 따로 센다: 한 댓글이 막혀도 다른 것은 그대로 지울 수 있다
    @Test
    void 번호와_종류마다_따로_센다(){
        for(int i = 0 ; i < 5 ; i++){
            check(Target.FEEDBACK , 7L , "0000");
        }
        assertThat(check(Target.FEEDBACK , 7L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);

        assertThat(check(Target.FEEDBACK , 8L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        assertThat(check(Target.COMMENT , 7L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        assertThat(check(Target.POST , 7L , "1234")).isNull();
    }

    // 비밀번호 칸 없이 온 요청(회원의 화면)과 비밀번호가 없는 것(탈퇴한 회원의 글)은 해시를 쓰지 않아서 세지 않는다
    @Test
    void 비밀번호를_넣지_않았거나_비밀번호가_없는_것은_맞춰_보지_않고_세지도_않는다(){
        for(int i = 0 ; i < 10 ; i++){
            assertThat(check(Target.COMMENT , 1L , null)).isEqualTo(ErrorCode.INVALID_PASSWORD);
            assertThat(errorOf(() -> guestPasswords.check(Target.POST , 2L , "1234" , null))).isEqualTo(ErrorCode.INVALID_PASSWORD);
        }
        assertThat(encoder.matchCount.get()).isZero();

        for(int i = 0 ; i < 5 ; i++){
            assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        }
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
    }

    // 지우기와 고치기는 DB를 읽기 전에 막힌 번호인지 먼저 본다. 맞춰 본 적이 없는 번호는 그냥 지나간다
    @Test
    void 틀린_횟수를_다_쓴_번호만_읽기_전에_막는다(){
        assertThat(errorOf(() -> guestPasswords.requireTriesLeft(Target.COMMENT , 1L))).isNull();
        for(int i = 0 ; i < 4 ; i++){
            check(Target.COMMENT , 1L , "0000");
        }
        // 한 번 남았다
        assertThat(errorOf(() -> guestPasswords.requireTriesLeft(Target.COMMENT , 1L))).isNull();
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);

        assertThat(errorOf(() -> guestPasswords.requireTriesLeft(Target.COMMENT , 1L))).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        // 다른 번호와 다른 종류는 그대로
        assertThat(errorOf(() -> guestPasswords.requireTriesLeft(Target.COMMENT , 2L))).isNull();
        assertThat(errorOf(() -> guestPasswords.requireTriesLeft(Target.POST , 1L))).isNull();
        // 한 번이 돌아오면(12분) 다시 지나간다
        time.pass(Duration.ofMinutes(13));
        assertThat(errorOf(() -> guestPasswords.requireTriesLeft(Target.COMMENT , 1L))).isNull();
        assertThat(encoder.matchCount.get()).isEqualTo(5);
    }

    // 1시간에 5번은 조금씩 계속 돌아온다: 12분에 1번
    @Test
    void 막힌_뒤_열두_분이_지나면_한_번_한_시간이_지나면_다섯_번을_다시_넣어_볼_수_있다(){
        for(int i = 0 ; i < 5 ; i++){
            check(Target.COMMENT , 1L , "0000");
        }
        time.pass(Duration.ofMinutes(11));
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        time.pass(Duration.ofMinutes(2));
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);

        time.pass(Duration.ofHours(1));
        for(int i = 0 ; i < 5 ; i++){
            assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        }
        assertThat(check(Target.COMMENT , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
    }

    // 하루 20번은 처음 센 때부터 하루가 지나야 한꺼번에 돌아온다
    @Test
    void 하루에_스무_번을_틀리면_다음_날까지_막힌다(){
        for(int hour = 0 ; hour < 4 ; hour++){
            for(int i = 0 ; i < 5 ; i++){
                assertThat(check(Target.FEEDBACK , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
            }
            time.pass(Duration.ofHours(1));
        }
        // 1시간 양동이는 다시 찼지만 하루 양동이를 다 썼다
        assertThat(check(Target.FEEDBACK , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        time.pass(Duration.ofHours(18));
        assertThat(check(Target.FEEDBACK , 1L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        time.pass(Duration.ofHours(3));
        assertThat(check(Target.FEEDBACK , 1L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
    }

    // 해시 계산이 다 차 있으면 기다리다 503으로 끝낸다. 맞춰 보지 못한 것은 틀린 횟수로 세지 않는다
    @Test
    void 해시_차례가_오지_않으면_PASSWORD_CHECK_BUSY이고_센_것을_돌려준다() throws Exception{
        GuestPasswords onlyOne = new GuestPasswords(encoder , 5 , 20 , 1 , 50 , time);
        for(int i = 0 ; i < 4 ; i++){
            assertThat(check(onlyOne , Target.COMMENT , 2L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        }

        // 다른 요청이 하나뿐인 차례를 쥔 채로 맞춰 보는 중이다
        encoder.release = new CountDownLatch(1);
        ExecutorService other = Executors.newSingleThreadExecutor();
        try{
            Future<ErrorCode> holding = other.submit(() -> check(onlyOne , Target.COMMENT , 1L , "1234"));
            assertThat(encoder.entered.await(5 , TimeUnit.SECONDS)).isTrue();

            // 기다려도 차례가 오지 않는다: 맞춰 보지 않고 503. 남길 때 해시를 만드는 것도 같다
            assertThat(check(onlyOne , Target.COMMENT , 2L , "0000")).isEqualTo(ErrorCode.PASSWORD_CHECK_BUSY);
            assertThat(errorOf(() -> onlyOne.encode("5678"))).isEqualTo(ErrorCode.PASSWORD_CHECK_BUSY);

            encoder.release.countDown();
            assertThat(holding.get(5 , TimeUnit.SECONDS)).isNull();
        }finally{
            other.shutdownNow();
        }
        encoder.release = null;

        // 503은 세지 않았다: 다섯 번째로 틀린 것은 아직 맞춰 보고, 여섯 번째부터 막힌다
        assertThat(check(onlyOne , Target.COMMENT , 2L , "0000")).isEqualTo(ErrorCode.INVALID_PASSWORD);
        assertThat(check(onlyOne , Target.COMMENT , 2L , "0000")).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES);
        assertThat(onlyOne.encode("5678")).isEqualTo("hash:5678");
    }

    private ErrorCode check(Target target , Long id , String password){
        return check(guestPasswords , target , id , password);
    }

    private ErrorCode check(GuestPasswords passwords , Target target , Long id , String password){
        return errorOf(() -> passwords.check(target , id , password , hash));
    }

    // 던진 에러 코드. 에러 없이 끝나면 null
    private static ErrorCode errorOf(Runnable call){
        try{
            call.run();
            return null;
        }catch(BusinessException e){
            return e.getErrorCode();
        }
    }

    // BCrypt 대신 쓰는 비밀번호 도구: "해시"는 앞에 hash:를 붙인 것이다. 맞춰 본 횟수를 센다.
    // release가 있으면 맞춰 보는 중에 entered로 알리고, release가 열릴 때까지 차례를 쥔 채로 기다린다
    private static class FakeEncoder implements PasswordEncoder {
        private final AtomicInteger matchCount = new AtomicInteger();
        private final CountDownLatch entered = new CountDownLatch(1);
        private volatile CountDownLatch release;

        @Override
        public String encode(CharSequence rawPassword){
            return "hash:" + rawPassword;
        }

        @Override
        public boolean matches(CharSequence rawPassword , String encodedPassword){
            matchCount.incrementAndGet();
            CountDownLatch waitFor = release;
            if(waitFor != null){
                entered.countDown();
                try{
                    waitFor.await(5 , TimeUnit.SECONDS);
                }catch(InterruptedException e){
                    Thread.currentThread().interrupt();
                }
            }
            return encodedPassword.equals("hash:" + rawPassword);
        }
    }

    // 양동이가 보는 시계. 테스트가 시간을 앞으로 돌린다
    private static class FakeTime implements TimeMeter {
        private final AtomicLong nanos = new AtomicLong(Duration.ofDays(1).toNanos());

        void pass(Duration duration){
            nanos.addAndGet(duration.toNanos());
        }

        @Override
        public long currentTimeNanos(){
            return nanos.get();
        }

        @Override
        public boolean isWallClockBased(){
            return false;
        }
    }
}
