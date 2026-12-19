package backend.post.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import backend.post.model.dto.FeedPage;
import lombok.extern.slf4j.Slf4j;

// 첫 화면(필터 없는 피드 1쪽)을 잠깐 들고 있는 곳 (JM-158)
// 왜: 운영 DB(db.t4g.micro)는 매분 0초에 0.2 ~ 0.7초 동안 CPU를 받지 못한다 (호스트가 CPU를 내주지 않는 시간 = steal, 0초 평균 31%).
//     그동안 SQL이 멈춰서, 그때 온 첫 화면이 그만큼 늦었다 (기록은 records 저장소의 update_picture/JM-158)
// 규칙
// - 매분 55초에 1쪽을 미리 읽어 둔다 (refresh). 그래서 0초 앞뒤로 온 첫 화면은 DB를 거치지 않는다
// - 읽기 시작한 지 maxAge(운영 10초)가 안 된 것만 쓴다. 지났으면 DB에서 다시 읽고 그것을 들고 있는다 → 첫 화면은 길어야 10초 늦게 바뀐다
// - 글쓴이나 운영자가 피드에 보이는 것을 바꾸면 그 일이 DB에 들어간 뒤 버린다 (FeedChanged). 그래서 글을 올린 사람은 자기 글을 바로 본다
// - 좋아요, 조회수, 댓글 수, AI 분석이 끝난 것으로는 버리지 않는다. 10초 안에 따라온다
// 피드는 보는 사람과 상관없이 같은 내용이라(공개 글만, PostService.getFeed) 모두에게 같은 것을 준다.
// 앱(서버 프로그램)마다 따로 들고 있다. 무중단 배포(JM-62)로 두 앱이 잠깐 같이 떠도 각자 읽고 각자 버린다.
// 그래서 배포로 넘어가는 순간 옛 앱에서 끝난 올리기나 지우기는 새 앱이 들고 있는 첫 화면을 버리지 못한다.
// 그 글은 새 앱의 첫 화면에 길어야 10초 늦게 나타나거나 사라진다 (배포 때만, PR 전 검토)
@Slf4j
@Component
public class FirstPageFeed {

    private final PostService postService;
    // 들고 있는 것을 쓰는 최대 시간 (app.feed.first-page.max-age). 0이면 늘 DB에서 읽는다 (테스트 설정)
    private final Duration maxAge;
    private final Clock clock;

    // 들고 있는 1쪽. 없으면 null
    // volatile: 요청 스레드들과 일정 스레드가 함께 보는 값이라, 한 스레드가 바꾼 것을 다른 스레드가 바로 보게 한다
    private volatile Kept kept;
    // 버린 횟수. 읽는 사이에 버려졌는지 알아보는 데 쓴다 (아래 keep). synchronized 메서드 안에서만 읽고 쓴다
    private long forgets;

    // 들고 있는 1쪽과 그것을 읽기 시작한 시각
    private record Kept(FeedPage page , Instant readAt) {
    }

    @Autowired
    public FirstPageFeed(PostService postService , @Value("${app.feed.first-page.max-age}") Duration maxAge){
        this(postService , maxAge , Clock.systemUTC());
    }

    // 시계를 바꿔 보는 테스트도 이 생성자를 쓴다
    FirstPageFeed(PostService postService , Duration maxAge , Clock clock){
        this.postService = postService;
        this.maxAge = maxAge;
        this.clock = clock;
    }

    // 첫 화면의 1쪽. 들고 있는 것이 maxAge 안이면 그것을, 아니면 DB에서 읽은 것을 준다
    public FeedPage get(){
        Kept current = kept;
        if(current != null && clock.instant().isBefore(current.readAt().plus(maxAge))){
            return current.page();
        }
        return read();
    }

    // 매분 55초에 미리 읽어 둔다 (app.feed.first-page.refresh-cron. 테스트는 "-"로 끈다)
    // 실패해도 다음 요청이 DB에서 읽으므로 경고 로그만 남긴다 (예외가 밖으로 나가면 Spring이 ERROR 로그를 찍어 에러 알림 메일이 간다)
    @Scheduled(cron = "${app.feed.first-page.refresh-cron}")
    public void refresh(){
        try{
            read();
        }catch(RuntimeException e){
            log.warn("First page refresh failed: {}" , e.getClass().getSimpleName());
        }
    }

    // 피드에 보이는 것이 바뀌었다는 알림 (PostService, AccountService가 보낸다). 들고 있던 것을 버린다
    // @TransactionalEventListener: 알린 쪽의 트랜잭션이 DB에 들어간(commit) 뒤에 부른다. 되돌려지면(rollback) 부르지 않는다
    //   → 아직 DB에 들어가기 전에 버렸다가, 그 사이 다른 요청이 바뀌기 전의 1쪽을 다시 읽어 들고 있는 일이 없다
    // fallbackExecution = true: 트랜잭션 밖에서 알렸으면(이미 DB에 들어간 뒤에 알린 경우) 바로 부른다
    @TransactionalEventListener(fallbackExecution = true)
    public void onFeedChanged(FeedChanged event){
        forget();
    }

    // DB에서 1쪽을 읽고, 읽는 사이에 버려지지 않았으면 들고 있는다
    private FeedPage read(){
        long forgetsBefore = forgetsNow();
        Instant readAt = clock.instant();
        FeedPage page = postService.getFeed(1);
        keep(page , readAt , forgetsBefore);
        return page;
    }

    // synchronized: 아래 셋은 한 번에 한 스레드만 들어온다 (들고 있기와 버리기가 겹치지 않게)
    // 읽는 사이에 버려졌으면 들고 있지 않는다: 바뀌기 전의 글을 읽었을 수 있다. 이번 요청에는 읽은 것을 그대로 준다
    private synchronized void keep(FeedPage page , Instant readAt , long forgetsBefore){
        if(forgets == forgetsBefore){
            kept = new Kept(page , readAt);
        }
    }

    private synchronized long forgetsNow(){
        return forgets;
    }

    private synchronized void forget(){
        forgets++;
        kept = null;
    }
}
