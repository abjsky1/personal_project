package backend.feedback.service;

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
import org.springframework.transaction.support.TransactionTemplate;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.feedback.model.dto.FeedbackCreateForm;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.entity.FeedbackProgress;
import backend.feedback.model.repository.FeedbackRepository;
import backend.post.model.entity.PostStatus;

// 같은 피드백의 삭제 둘이 겹칠 때 늦은 쪽은 FEEDBACK_NOT_FOUND이고, 먼저 지운 쪽의 값을 덮어쓰지 않는지 (JM-141, 글은 JM-138의 PostDeleteRaceTest)
// 작성자 삭제는 "피드백을 읽고, 비밀번호를 맞춰 보고(BCrypt, 0.1초쯤), 쓴다". 맞춰 보는 사이에 다른 요청이 같은 피드백을 먼저 지운 때를 만든다:
// 비밀번호 도구를 엿봐서, 맞춰 보기 전에 다른 스레드(다른 요청)가 같은 피드백을 지우고 끝날 때까지 기다린다
// 트랜잭션 하나로 묶으면 겹친 요청을 흉내 낼 수 없어서 @Transactional을 쓰지 않고, 만든 피드백은 끝에 직접 지운다
// 비밀번호 도구는 뒤에서 도는 일꾼(@Async, @Scheduled)이 쓰지 않아서, Mockito로 동작을 심는 사이에 끼어들 스레드가 없다
// (트랜잭션으로 묶지 않은 테스트의 주의, troubleshooting 2026-12-10-race-test-mockito-stubbing)
@SpringBootTest
class FeedbackDeleteRaceTest {

    private static final String PASSWORD = "race1234";

    // 이 테스트가 만드는 피드백의 닉네임 (끝에 지울 때 이것으로 찾는다)
    private static final String NICKNAME = "겹친삭제시험";

    @Autowired
    private FeedbackService feedbackService;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    // 비밀번호 도구를 엿본다. 테스트마다 처음처럼(진짜로 계산함) 되돌려진다
    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    // 지난 실행이 중간에 멈춰 남긴 피드백이 있어도 겹치지 않게, 시작할 때도 지운다
    @BeforeEach
    void 남은_피드백을_지운다(){
        deleteTestFeedbacks();
    }

    @AfterEach
    void 만든_피드백을_지운다(){
        deleteTestFeedbacks();
    }

    private void deleteTestFeedbacks(){
        jdbcTemplate.update("DELETE FROM feedbacks WHERE nickname = ?" , NICKNAME);
    }

    // 전에는 늦은 쪽도 지우기에 성공해(앱 204, 웹은 목록으로) 지운 시각을 조금 늦은 값으로 덮어썼다
    @Test
    void 비밀번호를_맞춰_보는_사이에_같은_피드백의_다른_삭제가_끝났으면_늦은_쪽은_FEEDBACK_NOT_FOUND이고_먼저_지운_시각이_남는다(){
        Feedback feedback = saveGuestFeedback();
        AtomicReference<Timestamp> firstDeletedAt = new AtomicReference<>();
        beforeFirstPasswordCheck(() -> {
            feedbackService.deleteByAuthor(feedback.getId() , PASSWORD , null);
            firstDeletedAt.set(deletedAtOf(feedback.getId()));
        });

        assertThatThrownBy(() -> feedbackService.deleteByAuthor(feedback.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEEDBACK_NOT_FOUND));

        assertThat(firstDeletedAt.get()).isNotNull();
        assertThat(statusOf(feedback.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
        assertThat(deletedAtOf(feedback.getId())).isEqualTo(firstDeletedAt.get());
    }

    // 전에는 늦게 끝난 작성자 삭제가 상태를 "작성자가 지움"으로 덮어썼다
    @Test
    void 비밀번호를_맞춰_보는_사이에_운영자가_지웠으면_작성자_삭제는_FEEDBACK_NOT_FOUND이고_운영자가_지운_것으로_남는다(){
        Feedback feedback = saveGuestFeedback();
        beforeFirstPasswordCheck(() -> feedbackService.deleteByAdmin(feedback.getId()));

        assertThatThrownBy(() -> feedbackService.deleteByAuthor(feedback.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEEDBACK_NOT_FOUND));

        assertThat(statusOf(feedback.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
    }

    // 이미 지운 피드백은 운영자도 다시 지우지 않는다: 작성자가 지운 것으로 남고 FEEDBACK_NOT_FOUND (전과 같다. 이제는 조회 없이 UPDATE 한 문장)
    @Test
    void 작성자가_지운_피드백을_운영자가_지우면_FEEDBACK_NOT_FOUND이고_작성자가_지운_것으로_남는다(){
        Feedback feedback = saveGuestFeedback();
        feedbackService.deleteByAuthor(feedback.getId() , PASSWORD , null);

        assertThatThrownBy(() -> feedbackService.deleteByAdmin(feedback.getId()))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEEDBACK_NOT_FOUND));

        assertThat(statusOf(feedback.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
    }

    // 운영자가 처리 상태를 바꾸는 트랜잭션(FeedbackService.updateByAdmin처럼 읽고, 값을 바꾸고, 끝날 때 저장) 사이에 작성자가 지워도
    // 지운 피드백으로 남는다. @DynamicUpdate라서 끝날 때의 UPDATE가 바뀐 칸(처리 상태)만 쓴다.
    // 전에는 읽었을 때의 값으로 모든 칸을 다시 써서, 지운 피드백이 살아 있는 것으로 돌아왔다
    @Test
    void 처리_상태를_바꾸는_사이에_작성자가_지워도_지운_피드백으로_남는다(){
        Feedback feedback = saveGuestFeedback();

        transactionTemplate.executeWithoutResult(status -> {
            Feedback read = feedbackRepository.findById(feedback.getId()).orElseThrow();
            read.changeProgress(FeedbackProgress.DONE);
            runInOtherRequest(() -> feedbackService.deleteByAuthor(feedback.getId() , PASSWORD , null));
        });

        assertThat(statusOf(feedback.getId())).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
        assertThat(deletedAtOf(feedback.getId())).isNotNull();
        assertThat(jdbcTemplate.queryForObject("SELECT progress FROM feedbacks WHERE id = ?" , String.class , feedback.getId()))
                .isEqualTo(FeedbackProgress.DONE.name());
    }

    // 틀린 횟수를 다 쓴 피드백은 DB를 읽기 전에 막는다 (JM-141): 그 뒤에 운영자가 지웠어도 FEEDBACK_NOT_FOUND가 아니라 TOO_MANY_PASSWORD_TRIES
    @Test
    void 틀린_횟수를_다_쓴_피드백은_읽기_전에_TOO_MANY_PASSWORD_TRIES다(){
        Feedback feedback = saveGuestFeedback();
        for(int i = 0 ; i < 5 ; i++){
            assertThatThrownBy(() -> feedbackService.deleteByAuthor(feedback.getId() , "wrong-pass" , null))
                    .isInstanceOfSatisfying(BusinessException.class ,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_PASSWORD));
        }
        feedbackService.deleteByAdmin(feedback.getId());

        assertThatThrownBy(() -> feedbackService.deleteByAuthor(feedback.getId() , PASSWORD , null))
                .isInstanceOfSatisfying(BusinessException.class ,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_PASSWORD_TRIES));
        assertThat(statusOf(feedback.getId())).isEqualTo(PostStatus.DELETED_BY_ADMIN.name());
    }

    // 비밀번호의 해시를 만들고 맞춰 보는 동안(0.1초쯤)은 트랜잭션 밖이다 = DB 연결을 쥐지 않는다 (JM-141)
    @Test
    void 남기고_지울_때_해시는_트랜잭션_밖에서_계산한다(){
        List<Boolean> inTransaction = recordTransactionWhileHashing();

        Long id = feedbackService.create(guestForm() , null);
        feedbackService.deleteByAuthor(id , PASSWORD , null);

        assertThat(inTransaction).containsExactly(false , false);
        assertThat(statusOf(id)).isEqualTo(PostStatus.DELETED_BY_AUTHOR.name());
    }

    // 비회원의 피드백 하나 (비밀번호는 진짜 BCrypt 해시)
    private Feedback saveGuestFeedback(){
        return feedbackRepository.save(new Feedback(NICKNAME , passwordEncoder.encode(PASSWORD) , "겹친 삭제" , "겹친 삭제 시험"));
    }

    private FeedbackCreateForm guestForm(){
        FeedbackCreateForm form = new FeedbackCreateForm();
        form.setNickname(NICKNAME);
        form.setPassword(PASSWORD);
        form.setTitle("트랜잭션 밖 해시");
        form.setContent("트랜잭션 밖 해시 시험");
        return form;
    }

    // 다음 비밀번호 맞춰 보기 한 번 전에 otherRequest를 다른 스레드에서 끝까지 돌린다 (그 요청이 맞춰 볼 때는 진짜로 맞춰 본다)
    private void beforeFirstPasswordCheck(Runnable otherRequest){
        AtomicBoolean done = new AtomicBoolean(false);
        doAnswer(invocation -> {
            if(done.compareAndSet(false , true)){
                runInOtherRequest(otherRequest);
            }
            return invocation.callRealMethod();
        }).when(passwordEncoder).matches(any() , any());
    }

    // 다른 스레드는 따로 트랜잭션을 열고, 끝날 때 저장(커밋)까지 마친다. 지금 스레드는 그동안 기다린다
    private void runInOtherRequest(Runnable otherRequest){
        ExecutorService other = Executors.newSingleThreadExecutor();
        try{
            other.submit(otherRequest).get(10 , TimeUnit.SECONDS);
        }catch(Exception e){
            throw new IllegalStateException(e);
        }finally{
            other.shutdownNow();
        }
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

    private String statusOf(Long feedbackId){
        return jdbcTemplate.queryForObject("SELECT status FROM feedbacks WHERE id = ?" , String.class , feedbackId);
    }

    private Timestamp deletedAtOf(Long feedbackId){
        return jdbcTemplate.queryForObject("SELECT deleted_at FROM feedbacks WHERE id = ?" , Timestamp.class , feedbackId);
    }
}
