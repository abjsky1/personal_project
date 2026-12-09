package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

// 앱 조회 기록의 하루 상한 (JM-90, 기획서 19.3). 글과 공지의 표를 따로 센다 (JM-134)
class AppViewDailyLimitTest {

    private static final AppViewDailyLimit.Kind POST = AppViewDailyLimit.Kind.POST;
    private static final AppViewDailyLimit.Kind NOTICE = AppViewDailyLimit.Kind.NOTICE;

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    @Test
    void 하루_상한까지만_받고_한국_날짜가_바뀌면_다시_받는다(){
        // 한국 시간 2026-11-28 12:00
        MovableClock clock = new MovableClock(Instant.parse("2026-11-28T03:00:00Z"));
        AppViewDailyLimit limit = new AppViewDailyLimit(2 , clock);

        assertThat(limit.tryCount(POST)).isTrue();
        assertThat(limit.tryCount(POST)).isTrue();
        assertThat(limit.tryCount(POST)).isFalse();
        assertThat(limit.tryCount(POST)).isFalse();

        // 한국 시간 자정이 지나면(11-29 00:00:01) 0부터 다시 센다
        clock.now = Instant.parse("2026-11-28T15:00:01Z");
        assertThat(limit.tryCount(POST)).isTrue();
        assertThat(limit.tryCount(POST)).isTrue();
        assertThat(limit.tryCount(POST)).isFalse();
    }

    @Test
    void UTC_날짜가_바뀌어도_한국_날짜가_같으면_이어서_센다(){
        // 한국 시간 11-28 08:59 → 09:01 (UTC로는 11-27에서 11-28로 넘어간다)
        MovableClock clock = new MovableClock(Instant.parse("2026-11-27T23:59:00Z"));
        AppViewDailyLimit limit = new AppViewDailyLimit(1 , clock);

        assertThat(limit.tryCount(POST)).isTrue();
        clock.now = Instant.parse("2026-11-28T00:01:00Z");
        assertThat(limit.tryCount(POST)).isFalse();
    }

    @Test
    void 글과_공지는_따로_세서_한쪽이_상한을_다_써도_다른_쪽은_받고_날이_바뀌면_둘_다_다시_받는다(){
        MovableClock clock = new MovableClock(Instant.parse("2026-12-09T03:00:00Z"));
        AppViewDailyLimit limit = new AppViewDailyLimit(2 , clock);

        // 공지의 기록만 상한을 넘게 보낸다 (스크립트가 공지 하나를 계속 부르는 때)
        assertThat(limit.tryCount(NOTICE)).isTrue();
        assertThat(limit.tryCount(NOTICE)).isTrue();
        assertThat(limit.tryCount(NOTICE)).isFalse();
        // 글의 기록은 그래도 받는다
        assertThat(limit.tryCount(POST)).isTrue();
        assertThat(limit.tryCount(POST)).isTrue();
        assertThat(limit.tryCount(POST)).isFalse();

        // 한국 날짜가 바뀌면 둘 다 0부터
        clock.now = Instant.parse("2026-12-09T15:00:01Z");
        assertThat(limit.tryCount(NOTICE)).isTrue();
        assertThat(limit.tryCount(POST)).isTrue();
    }

    // 테스트에서 시각을 옮길 수 있는 시계 (PageFlowRecorderTest와 같다)
    private static final class MovableClock extends Clock {

        private Instant now;

        private MovableClock(Instant now){
            this.now = now;
        }

        @Override
        public ZoneId getZone(){
            return KOREA;
        }

        @Override
        public Clock withZone(ZoneId zone){
            return this;
        }

        @Override
        public Instant instant(){
            return now;
        }
    }
}
