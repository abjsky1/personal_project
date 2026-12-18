package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import backend.common.web.PageNav;
import backend.post.model.dto.FeedPage;

// 첫 화면을 잠깐 들고 있는 규칙(JM-158)을 가짜 PostService와 옮길 수 있는 시계로 확인하는 테스트.
// 글이 바뀐 알림이 트랜잭션이 끝난 뒤에 오는지는 FirstPageFeedEventTest가 실제 DB로 확인한다
class FirstPageFeedTest {

    private static final Duration MAX_AGE = Duration.ofSeconds(10);

    private final PostService postService = mock(PostService.class);
    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-18T09:04:55Z"));
    private final FirstPageFeed feed = new FirstPageFeed(postService , MAX_AGE , clock);

    // 읽을 때마다 다른 1쪽이 나오게 한다 (들고 있는 것을 줬는지, 새로 읽었는지 같은 것인지로 가린다)
    private final FeedPage first = page();
    private final FeedPage second = page();

    @Test
    void 처음에는_DB에서_읽고_10초가_안_됐으면_다시_읽지_않는다(){
        when(postService.getFeed(1)).thenReturn(first , second);

        assertThat(feed.get()).isSameAs(first);
        clock.now = clock.now.plusMillis(9_999);

        assertThat(feed.get()).isSameAs(first);
        verify(postService , times(1)).getFeed(1);
    }

    @Test
    void 읽은_지_10초가_지나면_다시_읽는다(){
        when(postService.getFeed(1)).thenReturn(first , second);

        feed.get();
        clock.now = clock.now.plusSeconds(10);

        assertThat(feed.get()).isSameAs(second);
        verify(postService , times(2)).getFeed(1);
    }

    // 매분 55초에 미리 읽어 두면, 0초(5초 뒤)에 온 첫 화면은 DB를 거치지 않는다
    @Test
    void 미리_읽어_둔_것을_0초에_온_요청이_쓴다(){
        when(postService.getFeed(1)).thenReturn(first , second);

        feed.refresh();
        clock.now = Instant.parse("2026-12-18T09:05:00.300Z");

        assertThat(feed.get()).isSameAs(first);
        verify(postService , times(1)).getFeed(1);
    }

    @Test
    void 글이_바뀌었다는_알림을_받으면_다음_요청은_DB에서_읽는다(){
        when(postService.getFeed(1)).thenReturn(first , second);

        feed.get();
        feed.onFeedChanged(new FeedChanged());

        assertThat(feed.get()).isSameAs(second);
    }

    // 읽기 시작한 뒤 끝나기 전에 글이 바뀌면, 읽은 것은 바뀌기 전의 글일 수 있어서 들고 있지 않는다
    @Test
    void 읽는_사이에_글이_바뀌었으면_읽은_것을_이번_요청에만_주고_들고_있지_않는다(){
        when(postService.getFeed(1)).thenAnswer(invocation -> {
            feed.onFeedChanged(new FeedChanged());
            return first;
        }).thenReturn(second);

        assertThat(feed.get()).isSameAs(first);

        assertThat(feed.get()).isSameAs(second);
        verify(postService , times(2)).getFeed(1);
    }

    @Test
    void 미리_읽기가_실패해도_예외를_밖으로_내지_않고_다음_요청이_DB에서_읽는다(){
        when(postService.getFeed(1)).thenThrow(new QueryTimeoutException("db stalled")).thenReturn(first);

        assertThatCode(feed::refresh).doesNotThrowAnyException();

        assertThat(feed.get()).isSameAs(first);
    }

    // 테스트 설정(app.feed.first-page.max-age=PT0S)은 이렇게 늘 DB에서 읽는다
    @Test
    void 최대_시간이_0이면_늘_DB에서_읽는다(){
        FirstPageFeed noKeep = new FirstPageFeed(postService , Duration.ZERO , clock);
        when(postService.getFeed(1)).thenReturn(first , second);

        noKeep.get();

        assertThat(noKeep.get()).isSameAs(second);
    }

    private static FeedPage page(){
        return new FeedPage(List.of() , PageNav.of(1 , 1));
    }

    // 테스트에서 시각을 옮길 수 있는 시계 (AppViewDailyLimitTest와 같다)
    private static final class MovableClock extends Clock {

        private Instant now;

        private MovableClock(Instant now){
            this.now = now;
        }

        @Override
        public ZoneId getZone(){
            return ZoneId.of("UTC");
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
