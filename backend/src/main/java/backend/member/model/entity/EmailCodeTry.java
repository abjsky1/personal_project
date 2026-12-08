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

// 이메일로 보낸 코드(가입 코드와 비밀번호 찾기 코드)를 넣어 본 횟수 (email_code_tries 테이블, JM-114, 12-08)
// 같은 이메일의 코드는 IP마다 하루 10번, 이메일 전체로 하루 30번까지 넣는다 (운영자 결정 12-08, 가입 코드도 같게는 PR 전 검토).
// 줄은 이메일과 IP마다 하나, 이메일 전체를 세는 줄은 ip가 빈 값이다. 앱 메모리가 아니라 DB에 세서 배포해도 처음부터 세지 않는다
// 맞는 회원이 없는 찾기와 이미 가입한 이메일의 가입(코드를 보내지 않은 것)도 똑같이 센다: 걸리는지로 계정이 있는지 드러나지 않게
// 처음 넣은 때부터 하루가 지나면 다시 1부터 센다. 하루가 지난 줄은 지운다 (MemberCleaner). 세는 일은 EmailCodeTries
@Entity
@Table(name = "email_code_tries" ,
        uniqueConstraints = @UniqueConstraint(name = "uk_email_code_tries_email_ip" , columnNames = {"email", "ip"}) ,
        indexes = @Index(name = "idx_email_code_tries_window_start" , columnList = "window_start"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailCodeTry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 코드를 보낸 이메일 (PendingSignup.email, PasswordReset.email과 같은 값)
    @Column(nullable = false , length = 254)
    private String email;

    // 코드를 넣은 IP. 이메일 전체를 세는 줄은 빈 값
    @Column(nullable = false , length = 45)
    private String ip;

    // 이 하루를 세기 시작한 때 (처음 넣은 때)
    @Column(name = "window_start" , nullable = false)
    private Instant windowStart;

    @Column(nullable = false)
    private int tries;
}
