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

// 비밀번호 찾기 코드를 넣어 본 횟수 (password_code_tries 테이블, JM-114, 12-08)
// 같은 이메일의 코드는 IP마다 하루 10번, 이메일 전체로 하루 30번까지 넣는다 (운영자 결정 12-08). 줄은 이메일과 IP마다 하나,
// 이메일 전체를 세는 줄은 ip가 빈 값이다. 앱 메모리가 아니라 DB에 세서 배포해도 처음부터 세지 않는다
// 맞는 회원이 없는 찾기(PasswordReset.memberId가 빈 것)도 똑같이 센다: 걸리는지 아닌지로 아이디와 이메일이 맞는지 드러나지 않게
// 처음 넣은 때부터 하루가 지나면 다시 1부터 센다. 하루가 지난 줄은 지운다 (MemberCleaner)
@Entity
@Table(name = "password_code_tries" ,
        uniqueConstraints = @UniqueConstraint(name = "uk_password_code_tries_email_ip" , columnNames = {"email", "ip"}) ,
        indexes = @Index(name = "idx_password_code_tries_window_start" , columnList = "window_start"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PasswordCodeTry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 찾기에 넣은 이메일 (PasswordReset.email과 같은 값)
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
