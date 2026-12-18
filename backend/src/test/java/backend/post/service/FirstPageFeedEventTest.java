package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import backend.post.model.dto.FeedPage;
import backend.post.model.dto.PostSummary;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;

// 첫 화면을 들고 있다가(JM-158) 글이 바뀌면 트랜잭션이 끝난 뒤에 버리는지 실제 DB와 Spring으로 확인한다.
// 다른 테스트는 들고 있지 않게(max-age=PT0S) 해 두었으므로, 이 테스트만 운영처럼 10초 동안 들고 있게 바꾼다
// (설정이 달라서 Spring을 따로 하나 더 띄운다). 미리 읽기 일정은 테스트 설정대로 꺼져 있다
// 트랜잭션 하나로 묶으면 끝난 뒤(commit)를 볼 수 없어서 @Transactional을 쓰지 않고, 만든 글은 끝에 직접 지운다 (PostDeleteRaceTest와 같다)
@SpringBootTest(properties = "app.feed.first-page.max-age=PT10S")
class FirstPageFeedEventTest {

    // 이 테스트가 만드는 글의 닉네임 (끝에 지울 때 이것으로 찾는다)
    private static final String NICKNAME = "첫화면시험";

    @Autowired
    private FirstPageFeed feed;

    @Autowired
    private PostService postService;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 지난 실행이 남긴 글과, 앞 테스트가 들고 있던 첫 화면을 치운다
    @BeforeEach
    void 남은_글과_들고_있던_첫_화면을_치운다(){
        deleteTestPosts();
        feed.onFeedChanged(new FeedChanged());
    }

    @AfterEach
    void 만든_글을_지운다(){
        deleteTestPosts();
    }

    private void deleteTestPosts(){
        jdbcTemplate.update("DELETE FROM posts WHERE nickname = ?" , NICKNAME);
    }

    @Test
    void 운영자가_지운_글은_첫_화면에서_바로_빠진다(){
        Post post = savePost();
        assertThat(idsOf(feed.get())).contains(post.getId());

        postService.deleteByAdmin(post.getId());

        assertThat(idsOf(feed.get())).doesNotContain(post.getId());
    }

    // 알림이 없으면 들고 있던 것을 준다: 위 테스트가 지나간 것이 알림 덕분인지 가린다
    @Test
    void 알림_없이_DB만_바뀌면_10초_안에는_들고_있던_첫_화면을_준다(){
        Post post = savePost();
        assertThat(idsOf(feed.get())).contains(post.getId());

        jdbcTemplate.update("UPDATE posts SET status = 'DELETED_BY_ADMIN' WHERE id = ?" , post.getId());

        assertThat(idsOf(feed.get())).contains(post.getId());
    }

    // 트랜잭션 안에서 알리면 그 트랜잭션이 DB에 들어간 뒤에 버린다 (그 전에 버리면 다른 요청이 바뀌기 전의 1쪽을 다시 들고 있을 수 있다)
    @Test
    void 트랜잭션_안에서_보낸_알림은_트랜잭션이_끝난_뒤에_버린다(){
        FeedPage kept = feed.get();

        transactionTemplate.executeWithoutResult(status -> {
            events.publishEvent(new FeedChanged());
            assertThat(feed.get()).isSameAs(kept);
        });

        assertThat(feed.get()).isNotSameAs(kept);
    }

    @Test
    void 트랜잭션이_되돌려지면_버리지_않는다(){
        FeedPage kept = feed.get();

        transactionTemplate.executeWithoutResult(status -> {
            events.publishEvent(new FeedChanged());
            status.setRollbackOnly();
        });

        assertThat(feed.get()).isSameAs(kept);
    }

    // 글 올리기, 작성자 삭제, 메모 고치기처럼 트랜잭션이 끝난 뒤에 알리는 곳 (fallbackExecution)
    @Test
    void 트랜잭션_밖에서_보낸_알림은_바로_버린다(){
        FeedPage kept = feed.get();

        events.publishEvent(new FeedChanged());

        assertThat(feed.get()).isNotSameAs(kept);
    }

    private Post savePost(){
        return postRepository.save(new Post(NICKNAME , "hash" , null , "first-page.jpg" , "first-page-thumb.jpg" , null));
    }

    private static List<Long> idsOf(FeedPage page){
        return page.posts().stream().map(PostSummary::id).toList();
    }
}
