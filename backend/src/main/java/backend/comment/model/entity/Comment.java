// 댓글 도메인의 엔티티를 두는 패키지
package backend.comment.model.entity;

import java.time.Instant;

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

// 댓글 엔티티: DB의 comments 테이블과 짝을 이룬다. (서버가 켜질 때 JPA가 테이블을 만든다, Post와 같은 방식)
// 인덱스 (post_id, status, id): 상세 화면의 댓글 목록 조회("이 글의 ACTIVE 댓글을 오래된 순으로 20개")를 빠르게 한다.
// 인덱스 (parent_id, status, id): 화면에 나온 댓글들의 답글을 한 번에 읽을 때 쓴다.
// 인덱스 (member_id): 회원이 닉네임을 바꾸거나 탈퇴할 때 그 회원의 댓글을 고친다 (JM-137)
@Entity
@Table(name = "comments" , indexes = {
        @Index(name = "idx_comments_post_status_id" , columnList = "post_id, status, id"),
        @Index(name = "idx_comments_parent_status_id" , columnList = "parent_id, status, id"),
        @Index(name = "idx_comments_member_id" , columnList = "member_id")
})
public class Comment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 어느 글의 댓글인지. 글 객체(Post)를 통째로 잇지 않고 번호만 둔다.
    // 댓글을 보여 줄 때 글의 다른 정보는 필요 없고, 객체로 이으면 지연 로딩, N+1 같은 신경 쓸 거리만 늘기 때문이다.
    @Column(nullable = false)
    private Long postId;

    // 답글이면 달린 댓글의 번호, 일반 댓글이면 null. 답글은 한 단계만 달 수 있다 (CommentService.saveReply).
    // postId와 같은 이유로 객체 대신 번호만 둔다.
    private Long parentId;

    @Column(nullable = false , length = 20)
    private String nickname;

    // 비밀번호는 BCrypt 해시로만 저장한다 (Post와 같음)
    // 회원의 댓글(JM-137)은 비밀번호가 없어서 MEMBER_PASSWORD를 둔다 (칸이 NOT NULL이라 비워 둘 수 없다, 회원의 글과 같다).
    // BCrypt 해시가 아니라 어떤 비밀번호와도 맞지 않고, 비밀번호로 지우는 곳은 회원의 댓글이면 맞춰 보기 전에 돌려보낸다
    @Column(nullable = false , length = 100)
    private String passwordHash;

    public static final String MEMBER_PASSWORD = Post.MEMBER_POST_PASSWORD;

    // 로그인하고 단 댓글의 회원 번호 (JM-137). 비회원의 댓글과 예전 댓글은 비어 있다(null).
    // 탈퇴하면 비운다 (댓글은 남고, 그 뒤로는 운영자만 지운다)
    private Long memberId;

    @Column(nullable = false , length = 500)
    private String content;

    // 상태 값은 게시글과 같은 것을 쓴다 (ACTIVE / DELETED_BY_AUTHOR / DELETED_BY_ADMIN, 기획서 5.1절)
    // VARCHAR로 만들고 CHECK 제약을 두지 않는 이유는 Post.status와 같다.
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 30)
    private PostStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant deletedAt;

    protected Comment(){
    }

    public Comment(Long postId , String nickname , String passwordHash , String content){
        this(postId , null , nickname , passwordHash , content);
    }

    // 답글을 만들 때 쓴다 (parentId = 달린 댓글의 번호)
    public Comment(Long postId , Long parentId , String nickname , String passwordHash , String content){
        this.postId = postId;
        this.parentId = parentId;
        this.nickname = nickname;
        this.passwordHash = passwordHash;
        this.content = content;
        this.status = PostStatus.ACTIVE;
        this.createdAt = Instant.now();
    }

    // 회원의 댓글이나 답글 (JM-137): 닉네임은 그 회원의 닉네임이고 비밀번호는 없다. parentId: 답글이면 달린 댓글의 번호, 댓글이면 null
    public static Comment byMember(Long postId , Long parentId , Long memberId , String nickname , String content){
        Comment comment = new Comment(postId , parentId , nickname , MEMBER_PASSWORD , content);
        comment.memberId = memberId;
        return comment;
    }

    // 비밀번호로 지우는 댓글인지 (비회원이 단 댓글). 회원의 댓글은 탈퇴로 회원 번호가 비어도 비밀번호로 지울 수 없다
    public boolean passwordComment(){
        return !MEMBER_PASSWORD.equals(passwordHash);
    }

    // 이 회원이 단 댓글인지 (memberId: 로그인한 사람, 로그인하지 않았으면 null)
    public boolean isOwnedBy(Long memberId){
        return memberId != null && memberId.equals(this.memberId);
    }

    // 작성자 삭제: DB에서 지우지 않고 상태만 바꾼다. (변경 감지로 UPDATE가 나간다, Post.deleteByAuthor와 같음)
    // 서비스(CommentService)는 JM-141부터 이 메서드 대신 "살아 있는 댓글일 때만" 바꾸는 UPDATE 한 문장(CommentRepository.markDeleted)으로 지운다.
    // 이 메서드와 아래 deleteByAdmin은 테스트가 지운 댓글을 만들 때 쓴다 (글과 같다)
    public void deleteByAuthor(){
        this.status = PostStatus.DELETED_BY_AUTHOR;
        this.deletedAt = Instant.now();
    }

    // 운영자 삭제. 서비스는 JM-141부터 CommentRepository.markDeleted로 지우고, 이 메서드는 테스트가 쓴다 (위 deleteByAuthor와 같다)
    public void deleteByAdmin(){
        this.status = PostStatus.DELETED_BY_ADMIN;
        this.deletedAt = Instant.now();
    }

    public Long getId(){
        return id;
    }

    public Long getPostId(){
        return postId;
    }

    public Long getParentId(){
        return parentId;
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

    public String getContent(){
        return content;
    }

    public PostStatus getStatus(){
        return status;
    }

    public Instant getCreatedAt(){
        return createdAt;
    }

    public Instant getDeletedAt(){
        return deletedAt;
    }
}
