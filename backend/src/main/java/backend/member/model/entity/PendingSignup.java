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

// 이메일 코드를 아직 확인하지 않은 가입 (pending_signups 테이블, JM-114). 코드를 확인하면 members로 옮기고 지운다. 하루가 지나도 지운다.
// members에 먼저 만들지 않는 이유: 확인하지 않은 사람이 남의 아이디, 이메일, 닉네임을 잡아 둘 수 있다. 여기 칸에는 유일 조건이 없다
// 브라우저에는 가입표(쿠키 jm_signup)를 주고 DB에는 그 해시만 둔다. 세션에 두지 않아서 가입하는 사이에 배포가 되어도 이어진다
@Entity
@Table(name = "pending_signups" ,
        uniqueConstraints = @UniqueConstraint(name = "uk_pending_signups_ticket_hash" , columnNames = "ticket_hash") ,
        indexes = @Index(name = "idx_pending_signups_created_at" , columnList = "created_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PendingSignup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_hash" , nullable = false , length = 64)
    private String ticketHash;

    @Column(name = "login_id" , nullable = false , length = 20)
    private String loginId;

    @Column(nullable = false , length = 254)
    private String email;

    @Column(nullable = false , length = 100)
    private String passwordHash;

    @Column(nullable = false , length = 20)
    private String nickname;

    // 6자리 코드의 해시. 코드는 백만 가지뿐이라 그대로 해시하면 DB만 보고도 다 대 볼 수 있다.
    // 그래서 DB에 없는 가입표와 함께 해시한다 (SignupService.codeHash)
    @Column(nullable = false , length = 64)
    private String codeHash;

    // 이 코드를 틀린 횟수 (5번이면 다시 받아야 한다)
    @Column(nullable = false)
    private int attempts;

    // 코드를 보낸 횟수와 마지막으로 보낸 때
    @Column(nullable = false)
    private int sends;

    @Column(nullable = false)
    private Instant codeSentAt;

    @Column(nullable = false)
    private Instant codeExpiresAt;

    @Column(name = "created_at" , nullable = false)
    private Instant createdAt;

    public PendingSignup(String ticketHash , String loginId , String email , String passwordHash , String nickname , String codeHash ,
            Instant now , Instant codeExpiresAt){
        this.ticketHash = ticketHash;
        this.loginId = loginId;
        this.email = email;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.codeHash = codeHash;
        this.attempts = 0;
        this.sends = 1;
        this.codeSentAt = now;
        this.codeExpiresAt = codeExpiresAt;
        this.createdAt = now;
    }
}
