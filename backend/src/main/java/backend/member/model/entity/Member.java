package backend.member.model.entity;

import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원 한 명 (members 테이블, JM-114, 기획서 20.9). 이메일 코드를 확인한 사람만 여기에 생긴다 (확인 전에는 pending_signups)
// 남에게 보이는 것은 닉네임뿐이다. 아이디와 이메일은 화면에도 로그에도 남기지 않는다
// 아이디, 이메일, 닉네임은 저마다 유일하다. 글자 규칙(utf8mb4_0900_ai_ci)이 영문 대소문자를 가리지 않아서 "Jjik"과 "jjik"은 같은 닉네임이다
@Entity
@DynamicUpdate
@Table(name = "members" , uniqueConstraints = {
        @UniqueConstraint(name = "uk_members_login_id" , columnNames = "login_id"),
        @UniqueConstraint(name = "uk_members_email" , columnNames = "email"),
        @UniqueConstraint(name = "uk_members_nickname" , columnNames = "nickname")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 로그인 아이디: 영문 소문자와 숫자 4 ~ 20자. 가입한 뒤에는 바꾸지 않는다
    @Column(name = "login_id" , nullable = false , length = 20)
    private String loginId;

    @Column(nullable = false , length = 254)
    private String email;

    // BCrypt 해시
    @Column(nullable = false , length = 100)
    private String passwordHash;

    @Column(nullable = false , length = 20)
    private String nickname;

    // 마지막으로 닉네임을 바꾼 때 (24시간에 한 번). 가입 때 정한 것은 바꾼 것으로 치지 않아서 비어 있다
    private Instant nicknameChangedAt;

    // 로그인을 이어서 틀린 횟수 (MemberRepository.takeAttempt가 DB에서 바로 올린다). 로그인하면 0으로
    @Column(nullable = false)
    private int failedLogins;

    // 10번 틀려 비밀번호 로그인을 막은 때. 새 비밀번호를 정하면 비운다 (비밀번호 찾기, 다음 조각). 막기 전에 자격을 얻은 맞는 로그인도 비운다
    private Instant lockedAt;

    // 휴대폰 번호, 선택 (계정 화면에서, 숫자만). 확인하지 않은 번호라 유일하지 않고 찾기에 쓰지 않는다 (운영자 결정 12-04)
    @Column(length = 20)
    private String phone;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant lastLoginAt;

    public Member(String loginId , String email , String passwordHash , String nickname){
        this.loginId = loginId;
        this.email = email;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.createdAt = Instant.now();
    }
}
