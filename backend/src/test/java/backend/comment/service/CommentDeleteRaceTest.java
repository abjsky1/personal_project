package backend.comment.service;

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

import backend.comment.model.dto.CommentCreateForm;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;

// 같은 댓글의 삭제 둘이 겹칠 때 늦은 쪽은 COMMENT_NOT_FOUND이고, 먼저 지운 쪽의 값을 덮어쓰지 않는지 (JM-141, 글은 JM-138의 PostDeleteRaceTest)
// 작성자 삭제는 "댓글을 읽고, 비밀번호를 맞춰 보고(BCrypt, 0.1초쯤), 쓴다". 맞춰 보는 사이에 다른 요청이 같은 댓글을 먼저 지운 때를 만든다:
// 비밀번호 도구를 엿봐서, 맞춰 보기 전에 다른 스레드(다른 요청)가 같은 댓글을 지우고 끝날 때까지 기다린다
// 트랜잭션 하나로 묶으면 겹친 요청을 흉내 낼 수 없어서 @Transactional을 쓰지 않고, 만든 글과 댓글은 끝에 직접 지운다
// 비밀번호 도구는 뒤에서 도는 일꾼(@Async, @Scheduled)이 쓰지 않아서, Mockito로 동작을 심는 사이에 끼어들 스레드가 없다
// (트랜잭션으로 묶지 않은 테스트의 주의, troubleshooting 2026-12-10-race-test-mockito-stubbing)
@SpringBootTest
class CommentDeleteRaceTest {

    private static final String PASSWORD = "race1234";

    // 이 테스트가 만드는 글과 댓글의 닉네임 (끝에 지울 때 이것으로 찾는다)
    private static final String NICKNAME = "겹친삭제시험";

    @Autowired
    private CommentService commentService;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 비밀번호 도구를 엿본다. 테스트마다 처음처럼(진짜로 계산함) 되돌려진다
    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    // 지난 실행이 중간에 멈춰 남긴 것이 있어도 겹치지 않게, 시작할 때도 지운다
    @BeforeEach
    void 남은_글과_댓글을_지운다(){
        deleteTestRows();
    }

    @AfterEach
    void 만든_글과_댓글을_지운다(){
        deleteTestRows();
    }

    private void deleteTestRows(){
        jdbcTemplate.update("DELETE FROM comments WHERE nickname = ?" , NICKNAME);
        jdbcTemplate.update("DELETE FROM posts WHERE nickname = ?" , NICKNAME);
    }

    // 전에는 늦은 쪽도 지우기에 성공해(앱 204, 웹은 댓글 자리로) 지운 시각을 조금 늦은 값으로 덮어썼다
    @Test
    void 비밀번호를_맞춰_보는_사이에_같은_댓글의_다른_삭제가_끝났으면_늦은_쪽은_COMMENT_NOT_FOUND이고_먼저_지운_시각이_남는다(){
        Comment comment = saveGuestComment(savePost());
        AtomicReference<Timestamp> firstDeletedAt = new AtomicReference<>();
        beforeFirstPasswordCheck(() -> {
            commentService.deleteByAuthor(comment.getPostId() , comment.getId() , PASSWORD , null);
            firstDeletedAt.set(deletedAtOf(comment.getId()));
        });

        assertThatThrownBy(() -> commentService.deleteByAuthor(comment.getPostId() , comment.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMENT_NOT_FOUND));

        assertThat(firstDeletedAt.get()).isNotNull();
        assertThat(statusOf(comment.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
        assertThat(deletedAtOf(comment.getId())).isEqualTo(firstDeletedAt.get());
    }

    // 전에는 늦게 끝난 작성자 삭제가 상태를 "작성자가 지움"으로 덮어썼다 (화면의 문구도 "작성자에 의해 삭제된 댓글입니다."로 바뀌었다)
    @Test
    void 비밀번호를_맞춰_보는_사이에_운영자가_지웠으면_작성자_삭제는_COMMENT_NOT_FOUND이고_운영자가_지운_것으로_남는다(){
        Comment comment = saveGuestComment(savePost());
        beforeFirstPasswordCheck(() -> commentService.deleteByAdmin(comment.getId()));

        assertThatThrownBy(() -> commentService.deleteByAuthor(comment.getPostId() , comment.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMENT_NOT_FOUND));

        assertThat(statusOf(comment.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
    }

    // 이미 지운 댓글은 운영자도 다시 지우지 않는다: 작성자가 지운 것으로 남고 COMMENT_NOT_FOUND (전과 같다)
    @Test
    void 작성자가_지운_댓글을_운영자가_지우면_COMMENT_NOT_FOUND이고_작성자가_지운_것으로_남는다(){
        Comment comment = saveGuestComment(savePost());
        commentService.deleteByAuthor(comment.getPostId() , comment.getId() , PASSWORD , null);

        assertThatThrownBy(() -> commentService.deleteByAdmin(comment.getId()))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMENT_NOT_FOUND));

        assertThat(statusOf(comment.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
    }

    // 틀린 횟수를 다 쓴 댓글은 DB를 읽기 전에 막는다 (JM-141): 그 뒤에 운영자가 지웠어도 COMMENT_NOT_FOUND가 아니라 TOO_MANY_PASSWORD_TRIES
    @Test
    void 틀린_횟수를_다_쓴_댓글은_읽기_전에_TOO_MANY_PASSWORD_TRIES다(){
        Comment comment = saveGuestComment(savePost());
        for(int i = 0; i < 5; i++){
            assertThatThrownBy(() -> commentService.deleteByAuthor(comment.getPostId() , comment.getId() , "wrong-pass" , null))
                    .isInstanceOfSatisfying(BusinessException.class ,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PASSWORD));
        }
        commentService.deleteByAdmin(comment.getId());

        assertThatThrownBy(() -> commentService.deleteByAuthor(comment.getPostId() , comment.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES));
        assertThat(statusOf(comment.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
    }

    // 비밀번호의 해시를 만들고 맞춰 보는 동안(0.1초쯤)은 트랜잭션 밖이다 = DB 연결을 쥐지 않는다 (JM-141)
    // 웹과 앱의 댓글 달기, 답글 달기 넷과 지우기 하나
    @Test
    void 댓글과_답글을_달고_지울_때_해시는_트랜잭션_밖에서_계산한다(){
        Post post = savePost();
        List<Boolean> inTransaction = recordTransactionWhileHashing();

        Long commentId = commentService.create(post.getId() , guestForm() , null);
        Long replyId = commentService.createReply(post.getId() , commentId , guestForm() , null);
        commentService.createForApp(post.getId() , guestForm() , null);
        commentService.createReplyForApp(post.getId() , commentId , guestForm() , null);
        commentService.deleteByAuthor(post.getId() , replyId , PASSWORD , null);

        assertThat(inTransaction).containsExactly(false , false , false , false , false);
        assertThat(statusOf(replyId)).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
        assertThat(commentRepository.findById(commentId).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // 없는 글이나 지운 글, 없는 댓글에 달면 비밀번호 해시를 만들기 전에 404 (JM-141 검토: 그런 요청이 해시 차례를 쓰지 않게)
    @Test
    void 없는_글이나_댓글에_달면_해시를_만들지_않고_404다(){
        Post post = savePost();
        Comment comment = saveGuestComment(post);
        Post deleted = savePost();
        jdbcTemplate.update("UPDATE posts SET status = 'DELETED_BY_AUTHOR' WHERE id = ?" , deleted.getId());
        List<Boolean> hashed = recordTransactionWhileHashing();

        assertNotFound(() -> commentService.create(Long.MAX_VALUE , guestForm() , null) , ErrorCode.POST_NOT_FOUND);
        assertNotFound(() -> commentService.create(deleted.getId() , guestForm() , null) , ErrorCode.POST_NOT_FOUND);
        assertNotFound(() -> commentService.createForApp(Long.MAX_VALUE , guestForm() , null) , ErrorCode.POST_NOT_FOUND);
        assertNotFound(() -> commentService.createReply(post.getId() , Long.MAX_VALUE , guestForm() , null) , ErrorCode.COMMENT_NOT_FOUND);
        assertNotFound(() -> commentService.createReply(deleted.getId() , comment.getId() , guestForm() , null) , ErrorCode.POST_NOT_FOUND);
        assertNotFound(() -> commentService.createReplyForApp(post.getId() , Long.MAX_VALUE , guestForm() , null) , ErrorCode.COMMENT_NOT_FOUND);

        assertThat(hashed).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE nickname = ?" , Long.class , NICKNAME)).isEqualTo(1L);
    }

    private void assertNotFound(Runnable call , ErrorCode expected){
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(BusinessException.class , e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    // 비회원의 공개 글 하나 (댓글을 달 글. 비밀번호는 보지 않아서 아무 값)
    private Post savePost(){
        return postRepository.save(new Post(NICKNAME , "hash" , null , "race-comment.jpg" , "race-comment-thumb.jpg" , null));
    }

    // 비회원의 댓글 하나 (비밀번호는 진짜 BCrypt 해시)
    private Comment saveGuestComment(Post post){
        return commentRepository.save(new Comment(post.getId() , NICKNAME , passwordEncoder.encode(PASSWORD) , "겹친 삭제 시험"));
    }

    private CommentCreateForm guestForm(){
        CommentCreateForm form = new CommentCreateForm();
        form.setNickname(NICKNAME);
        form.setPassword(PASSWORD);
        form.setContent("트랜잭션 밖 해시 시험");
        return form;
    }

    // 다음 비밀번호 맞춰 보기 한 번 전에 otherRequest를 다른 스레드에서 끝까지 돌린다 (그 요청이 맞춰 볼 때는 진짜로 맞춰 본다)
    // 다른 스레드라서 그 요청은 따로 트랜잭션을 열고, 끝날 때 저장(커밋)까지 마친다. 지금 요청은 그동안 댓글을 읽은 채로 기다린다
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

    // 해시를 만들거나 맞춰 볼 때마다 그 순간 트랜잭션 안인지 적는다
    private List<Boolean> recordTransactionWhileHashing(){
        List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(passwordEncoder).encode(any());
        doAnswer(invocation -> {
            inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        }).when(passwordEncoder).matches(any() , any());
        return inTransaction;
    }

    private String statusOf(Long commentId){
        return jdbcTemplate.queryForObject("SELECT status FROM comments WHERE id = ?" , String.class , commentId);
    }

    private Timestamp deletedAtOf(Long commentId){
        return jdbcTemplate.queryForObject("SELECT deleted_at FROM comments WHERE id = ?" , Timestamp.class , commentId);
    }
}
