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

// 로그인 하나 = 로그인한 브라우저 하나 (member_logins 테이블, JM-114, 기획서 20.7)
// 브라우저에는 길고 무작위인 값(쿠키 jm_login)을 주고, DB에는 그 값의 SHA-256 해시만 둔다 (DB가 새어도 쿠키 값은 알 수 없다. 관리자 기기와 같은 방식).
// 세션(서버 메모리)에 두지 않는 이유: 무중단 배포로 app이 바뀔 때마다 세션이 사라져서 모두 로그아웃된다.
// 세션을 통째로 DB에 두는 방법(Spring Session)을 쓰지 않은 이유: 30일짜리 세션이 되면 "세션마다 방문 한 번"으로 세는
// 방문 통계(JM-86)와 사용자 흐름(JM-92)이 틀어지고, 세션에 든 자바 객체를 옛 app과 새 app이 서로 못 읽을 수 있다
@Entity
@Table(name = "member_logins" ,
        uniqueConstraints = @UniqueConstraint(name = "uk_member_logins_token_hash" , columnNames = "token_hash") ,
        indexes = {
                @Index(name = "idx_member_logins_member_id" , columnList = "member_id"),
                @Index(name = "idx_member_logins_expires_at" , columnList = "expires_at")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberLogin {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id" , nullable = false)
    private Long memberId;

    // 쿠키 값의 SHA-256 해시 (16진수 64글자)
    @Column(name = "token_hash" , nullable = false , length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Instant createdAt;

    // 이때가 지나면 로그인이 풀린다. 지난 줄은 MemberCleaner가 지운다
    @Column(name = "expires_at" , nullable = false)
    private Instant expiresAt;

    public MemberLogin(Long memberId , String tokenHash , Instant now , Instant expiresAt){
        this.memberId = memberId;
        this.tokenHash = tokenHash;
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }
}
