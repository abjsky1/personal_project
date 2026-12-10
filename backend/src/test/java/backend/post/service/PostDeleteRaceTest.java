package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.sql.Timestamp;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;

// 같은 글의 삭제 둘이 겹칠 때 늦은 쪽은 POST_NOT_FOUND이고, 먼저 지운 쪽의 값을 덮어쓰지 않는지 (JM-138, 찾은 문제 2026-12-09-post-delete-overlap-500)
// 작성자 삭제는 "글을 읽고, 비밀번호를 맞춰 보고(BCrypt, 0.1초쯤), 쓴다". 맞춰 보는 사이에 다른 요청이 같은 글을 먼저 지운 때를 만든다:
// 비밀번호 도구를 엿봐서, 맞춰 보기 전에 다른 스레드(다른 요청, 따로 연 트랜잭션)가 같은 글을 지우고 끝날 때까지 기다린다
// 트랜잭션 하나로 묶으면 겹친 요청을 흉내 낼 수 없어서 @Transactional을 쓰지 않고, 만든 글은 끝에 직접 지운다 (PostUploadKeyRaceTest와 같다)
// JM-141: 메모 수정도 같은 방법으로 쓰고, 비밀번호는 트랜잭션 밖에서 맞춰 본다 (아래 두 테스트)
@SpringBootTest
class PostDeleteRaceTest {

    private static final String PASSWORD = "race1234";

    // 이 테스트가 만드는 글의 닉네임 (끝에 지울 때 이것으로 찾는다)
    private static final String NICKNAME = "겹친삭제시험";

    @Autowired
    private PostService postService;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 비밀번호 도구를 엿본다: 첫 맞춰 보기 전에 다른 요청의 삭제를 끝내 둔다. 테스트마다 처음처럼(진짜로 맞춰 봄) 되돌려진다
    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    // 지난 실행이 중간에 멈춰 남긴 글이 있어도 겹치지 않게, 시작할 때도 지운다
    @BeforeEach
    void 남은_글을_지운다(){
        deleteTestPosts();
    }

    @AfterEach
    void 만든_글을_지운다(){
        deleteTestPosts();
    }

    private void deleteTestPosts(){
        jdbcTemplate.update("DELETE FROM posts WHERE nickname = ?" , NICKNAME);
    }

    // 전에는 늦은 쪽도 지우기에 성공해(앱 204, 웹은 목록으로) 지운 시각을 조금 늦은 값으로 덮어썼다
    @Test
    void 비밀번호를_맞춰_보는_사이에_같은_글의_다른_삭제가_끝났으면_늦은_쪽은_POST_NOT_FOUND이고_먼저_지운_시각이_남는다(){
        Post post = saveGuestPost();
        AtomicReference<Timestamp> firstDeletedAt = new AtomicReference<>();
        beforeFirstPasswordCheck(() -> {
            postService.deleteByAuthor(post.getId() , PASSWORD , null);
            firstDeletedAt.set(deletedAtOf(post.getId()));
        });

        assertThatThrownBy(() -> postService.deleteByAuthor(post.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND));

        assertThat(firstDeletedAt.get()).isNotNull();
        assertThat(statusOf(post.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
        assertThat(deletedAtOf(post.getId())).isEqualTo(firstDeletedAt.get());
    }

    // 운영자가 먼저 지운 글은 운영자가 지운 글로 남아야 보관함에서 되돌릴 수 있다 (JM-132: 되돌리기는 운영자가 지운 글만)
    // 전에는 늦게 끝난 작성자 삭제가 상태를 "작성자가 지움"으로 덮어써서 되돌릴 수 없게 됐다
    @Test
    void 비밀번호를_맞춰_보는_사이에_운영자가_지웠으면_작성자_삭제는_POST_NOT_FOUND이고_운영자가_지운_글로_남는다(){
        Post post = saveGuestPost();
        beforeFirstPasswordCheck(() -> postService.deleteByAdmin(post.getId()));

        assertThatThrownBy(() -> postService.deleteByAuthor(post.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND));

        assertThat(statusOf(post.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
    }

    // 이미 지운 글은 운영자도 다시 지우지 않는다: 작성자가 지운 글로 남고 POST_NOT_FOUND (전과 같다. 이제는 조회 없이 UPDATE 한 문장)
    @Test
    void 작성자가_지운_글을_운영자가_지우면_POST_NOT_FOUND이고_작성자가_지운_글로_남는다(){
        Post post = saveGuestPost();
        postService.deleteByAuthor(post.getId() , PASSWORD , null);

        assertThatThrownBy(() -> postService.deleteByAdmin(post.getId()))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND));

        assertThat(statusOf(post.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
    }

    // 메모를 고치려고 비밀번호를 맞춰 보는 사이에 글이 지워졌으면 POST_NOT_FOUND이고 지운 글의 메모를 바꾸지 않는다 (JM-141)
    // 전에는 고치기가 성공으로 끝나며 지운 글의 메모를 바꿨다 (메모 칸만 쓰는 UPDATE가 글의 상태를 보지 않았다)
    @Test
    void 메모를_고치려고_비밀번호를_맞춰_보는_사이에_글이_지워졌으면_POST_NOT_FOUND이고_메모는_그대로다(){
        Post post = saveGuestPost();
        beforeFirstPasswordCheck(() -> postService.deleteByAdmin(post.getId()));

        assertThatThrownBy(() -> postService.updateMemo(post.getId() , "늦은 메모" , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND));

        assertThat(statusOf(post.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
        assertThat(memoOf(post.getId())).isNull();
    }

    // 틀린 횟수를 다 쓴 글은 DB를 읽기 전에 막는다 (JM-141, 메모 수정과 삭제가 같은 글의 횟수를 함께 쓴다).
    // 그 뒤에 운영자가 지웠어도 POST_NOT_FOUND가 아니라 TOO_MANY_PASSWORD_TRIES
    @Test
    void 틀린_횟수를_다_쓴_글은_읽기_전에_TOO_MANY_PASSWORD_TRIES다(){
        Post post = saveGuestPost();
        for(int i = 0 ; i < 5 ; i++){
            assertThatThrownBy(() -> postService.deleteByAuthor(post.getId() , "wrong-pass" , null))
                    .isInstanceOfSatisfying(BusinessException.class ,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PASSWORD));
        }
        postService.deleteByAdmin(post.getId());

        assertThatThrownBy(() -> postService.deleteByAuthor(post.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES));
        assertThatThrownBy(() -> postService.updateMemo(post.getId() , "늦은 메모" , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES));
        assertThat(statusOf(post.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
    }

    // 비밀번호를 맞춰 보는 동안(0.1초쯤)은 트랜잭션 밖이다 = DB 연결을 쥐지 않는다 (JM-141)
    @Test
    void 메모를_고치고_지울_때_비밀번호는_트랜잭션_밖에서_맞춰_본다(){
        Post post = saveGuestPost();
        List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(passwordEncoder).matches(any() , any());

        postService.updateMemo(post.getId() , "고친 메모" , PASSWORD , null);
        postService.deleteByAuthor(post.getId() , PASSWORD , null);

        assertThat(inTransaction).containsExactly(false , false);
        assertThat(memoOf(post.getId())).isEqualTo("고친 메모");
        assertThat(statusOf(post.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
    }

    // 비회원의 공개 글 하나 (비밀번호는 진짜 BCrypt 해시)
    private Post saveGuestPost(){
        return postRepository.save(new Post(NICKNAME , passwordEncoder.encode(PASSWORD) , null , "race-delete.jpg" ,
                "race-delete-thumb.jpg" , null));
    }

    // 다음 비밀번호 맞춰 보기 한 번 전에 otherRequest를 다른 스레드에서 끝까지 돌린다 (그 요청이 맞춰 볼 때는 진짜로 맞춰 본다)
    // 다른 스레드라서 그 요청은 따로 트랜잭션을 열고, 끝날 때 저장(커밋)까지 마친다. 지금 요청은 그동안 글을 읽은 채로 기다린다
    private void beforeFirstPasswordCheck(Runnable otherRequest){
        AtomicBoolean done = new AtomicBoolean(false);
        doAnswer(invocation -> {
            if(done.compareAndSet(false , true)){
                ExecutorService other = Executors.newSingleThreadExecutor();
                try{
                    other.submit(otherRequest).get(10 , TimeUnit.SECONDS);
                }finally{
                    other.shutdownNow();
                }
            }
            return invocation.callRealMethod();
        }).when(passwordEncoder).matches(any() , any());
    }

    private String statusOf(Long postId){
        return jdbcTemplate.queryForObject("SELECT status FROM posts WHERE id = ?" , String.class , postId);
    }

    private Timestamp deletedAtOf(Long postId){
        return jdbcTemplate.queryForObject("SELECT deleted_at FROM posts WHERE id = ?" , Timestamp.class , postId);
    }

    private String memoOf(Long postId){
        return jdbcTemplate.queryForObject("SELECT memo FROM posts WHERE id = ?" , String.class , postId);
    }
}
