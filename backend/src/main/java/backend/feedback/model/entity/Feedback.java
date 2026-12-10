package backend.feedback.model.entity;

import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

// 피드백 엔티티: DB의 feedbacks 테이블과 짝을 이룬다 (Post, Comment와 같은 방식, 서버가 켜질 때 JPA가 테이블을 만든다)
// 인덱스 (status, id): 처음에는 목록 조회("ACTIVE인 피드백을 최신순으로 20개")용이었다.
// JM-76부터 목록은 삭제된 글의 번호와 자리도 지키려고 상태를 가리지 않고 번호(기본 키) 순으로 읽는다. 인덱스는 그대로 둔다
// 인덱스 (member_id): 회원이 닉네임을 바꾸거나 탈퇴할 때 그 회원의 피드백을 고친다 (JM-137)
// @DynamicUpdate: 바뀐 칸만 UPDATE에 넣는다 (JM-141, 글은 JM-102). 없으면 JPA가 읽었을 때의 값으로 모든 칸을 다시 쓴다
//   → 운영자가 처리 상태를 바꾸는 사이에 작성자가 지웠으면, 읽었을 때의 상태(살아 있음)로 되돌려 지운 피드백이 다시 보였다
@Entity
@DynamicUpdate
@Table(name = "feedbacks" , indexes = {
        @Index(name = "idx_feedbacks_status_id" , columnList = "status, id"),
        @Index(name = "idx_feedbacks_member_id" , columnList = "member_id")
})
public class Feedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false , length = 20)
    private String nickname;

    // 회원의 피드백(JM-137)은 비밀번호가 없어서 MEMBER_PASSWORD를 둔다 (회원의 글, 댓글과 같다. 어떤 비밀번호와도 맞지 않는다)
    @Column(nullable = false , length = 100)
    private String passwordHash;

    public static final String MEMBER_PASSWORD = Post.MEMBER_POST_PASSWORD;

    // 로그인하고 남긴 피드백의 회원 번호 (JM-137). 비회원의 피드백과 예전 피드백은 비어 있다(null). 탈퇴하면 비운다 (피드백은 남는다)
    private Long memberId;

    @Column(nullable = false , length = 100)
    private String title;

    @Column(nullable = false , length = 2000)
    private String content;

    // 삭제 여부 (게시글, 댓글과 같은 상태 값)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 30)
    private PostStatus status;

    // 운영자의 처리 상태 (접수 → 진행 중 → 반영 완료 / 보류)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 20)
    private FeedbackProgress progress;

    // 운영자 답변은 이 엔티티가 아니라 FeedbackReply(feedback_replies 테이블)에 한 줄씩 쌓인다 (JM-77).
    // JM-77 전의 답변 칸(admin_reply, replied_at)은 옮긴 것을 확인하고 코드에서 뺐다 (2026-11-16, JM-84).
    // DB에는 두 칸이 그대로 남아 있다. JM-77 전에 답변을 단 글은 예전 값을 그대로 갖고 있고(옮길 때 복사만 하고 지우지 않았다),
    // 그 뒤에 쓴 글은 비어 있다. 빈 값을 허용하는 칸이라 새 글을 저장할 때 문제가 없고, ddl-auto=update는 칸을 지우지 않는다

    @Column(nullable = false)
    private Instant createdAt;

    private Instant deletedAt;

    protected Feedback(){
    }

    public Feedback(String nickname , String passwordHash , String title , String content){
        this.nickname = nickname;
        this.passwordHash = passwordHash;
        this.title = title;
        this.content = content;
        this.status = PostStatus.ACTIVE;
        this.progress = FeedbackProgress.RECEIVED;
        this.createdAt = Instant.now();
    }

    // 회원의 피드백 (JM-137): 닉네임은 그 회원의 닉네임이고 비밀번호는 없다
    public static Feedback byMember(Long memberId , String nickname , String title , String content){
        Feedback feedback = new Feedback(nickname , MEMBER_PASSWORD , title , content);
        feedback.memberId = memberId;
        return feedback;
    }

    // 비밀번호로 지우는 피드백인지 (비회원이 남긴 것). 회원의 피드백은 탈퇴로 회원 번호가 비어도 비밀번호로 지울 수 없다
    public boolean passwordFeedback(){
        return !MEMBER_PASSWORD.equals(passwordHash);
    }

    // 이 회원이 남긴 피드백인지 (memberId: 로그인한 사람, 로그인하지 않았으면 null)
    public boolean isOwnedBy(Long memberId){
        return memberId != null && memberId.equals(this.memberId);
    }

    // 작성자 삭제: 상태만 바꾼다 (기획서 5.1절)
    // 서비스(FeedbackService)는 JM-141부터 이 메서드 대신 "살아 있는 피드백일 때만" 바꾸는 UPDATE 한 문장(FeedbackRepository.markDeleted)으로 지운다.
    // 이 메서드와 아래 deleteByAdmin은 테스트가 지운 피드백을 만들 때 쓴다 (글과 같다)
    public void deleteByAuthor(){
        this.status = PostStatus.DELETED_BY_AUTHOR;
        this.deletedAt = Instant.now();
    }

    // ---- 아래는 운영자용 ----

    // 운영자 삭제. 서비스는 JM-141부터 FeedbackRepository.markDeleted로 지우고, 이 메서드는 테스트가 쓴다 (위 deleteByAuthor와 같다)
    public void deleteByAdmin(){
        this.status = PostStatus.DELETED_BY_ADMIN;
        this.deletedAt = Instant.now();
    }

    // 처리 상태 바꾸기 (운영자 API, FeedbackService.updateByAdmin). @DynamicUpdate라 이 칸만 쓴다
    public void changeProgress(FeedbackProgress progress){
        this.progress = progress;
    }

    public Long getId(){
        return id;
    }

    public String getNickname(){
        return nickname;
    }

    public String getPasswordHash(){
        return passwordHash;
    }

    public Long getMemberId(){
        return memberId;
    }

    public String getTitle(){
        return title;
    }

    public String getContent(){
        return content;
    }

    public PostStatus getStatus(){
        return status;
    }

    public FeedbackProgress getProgress(){
        return progress;
    }

    public Instant getCreatedAt(){
        return createdAt;
    }

    public Instant getDeletedAt(){
        return deletedAt;
    }
}
