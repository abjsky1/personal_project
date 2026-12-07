package backend.member.model.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 진행 중인 비밀번호 찾기 (password_resets 테이블, JM-114). 새 비밀번호를 정하면 지운다. 하루가 지나도 지운다 (MemberCleaner)
// 가입(pending_signups)과 같은 방식이다: 브라우저에는 찾기표(쿠키 jm_reset)를 주고 DB에는 그 해시만 둔다. 코드 규칙도 가입과 같다
// 아이디와 이메일이 맞는 회원이 없어도 줄을 만든다 (회원 번호는 비어 있다): 화면과 걸리는 시간이 같아야 어떤 아이디와 이메일이
// 가입했는지 알아내지 못한다. 그 줄의 코드는 메일로 보내지 않아서 아무도 모르고, 맞혀도 새 비밀번호를 정할 회원이 없다
@Entity
@Table(name = "password_resets" ,
        uniqueConstraints = @UniqueConstraint(name = "uk_password_resets_ticket_hash" , columnNames = "ticket_hash") ,
        indexes = {
                @Index(name = "idx_password_resets_member_id" , columnList = "member_id"),
                @Index(name = "idx_password_resets_created_at" , columnList = "created_at")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PasswordReset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_hash" , nullable = false , length = 64)
    private String ticketHash;

    // 아이디와 이메일이 맞는 회원. 맞는 회원이 없으면 비어 있다
    @Column(name = "member_id")
    private Long memberId;

    // 넣은 이메일 (코드를 다시 보낼 곳, 코드 화면에 보여 준다)
    @Column(nullable = false , length = 254)
    private String email;

    // 6자리 코드를 찾기표와 함께 해시한 값 (PendingSignup.codeHash와 같은 까닭)
    @Column(nullable = false , length = 64)
    private String codeHash;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private int sends;

    @Column(nullable = false)
    private Instant codeSentAt;

    @Column(nullable = false)
    private Instant codeExpiresAt;

    // 코드를 맞힌 때. 이때부터 10분 동안 새 비밀번호를 정할 수 있다 (둘째 화면). 맞히기 전에는 비어 있다
    private Instant verifiedAt;

    @Column(name = "created_at" , nullable = false)
    private Instant createdAt;

    public PasswordReset(String ticketHash , Long memberId , String email , String codeHash , Instant now , Instant codeExpiresAt){
        this.ticketHash = ticketHash;
        this.memberId = memberId;
        this.email = email;
        this.codeHash = codeHash;
        this.attempts = 0;
        this.sends = 1;
        this.codeSentAt = now;
        this.codeExpiresAt = codeExpiresAt;
        this.createdAt = now;
    }
}
