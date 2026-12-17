package backend.member.model.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원이 아닌 아이디로 로그인을 틀린 횟수 (unknown_login_ids 테이블, JM-157, 기획서 20.7)
// 회원의 아이디는 회원 줄(members.failed_logins)에 센다. 회원이 아닌 아이디도 같은 수를 세서, 남은 횟수 문구와 막힘이 회원의 아이디와 같다
// 넣은 아이디는 두지 않고 서버의 비밀 값으로 만든 HMAC만 둔다: 아이디 칸에 비밀번호를 잘못 넣는 일이 있다 (LoginIdKeys)
// 앱 메모리가 아니라 DB에 세서 배포해도 처음부터 세지 않는다 (회원의 틀린 횟수도 배포와 상관없이 남는다)
// 줄은 지우지 않는다: 회원의 틀린 횟수도 시간이 지나도 줄지 않는다. 세는 일은 LoginService
@Entity
@Table(name = "unknown_login_ids" ,
        indexes = @Index(name = "idx_unknown_login_ids_last_failed_at" , columnList = "last_failed_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UnknownLoginId {

    // 넣은 아이디의 HMAC-SHA256 (16진수 64글자, LoginIdKeys.of)
    @Id
    @Column(name = "id_key" , length = 64)
    private String idKey;

    // 이어서 틀린 횟수. LoginService.MAX_FAILURES에서 멈춘다
    @Column(nullable = false)
    private int failures;

    // 마지막으로 센 때
    @Column(name = "last_failed_at" , nullable = false)
    private Instant lastFailedAt;
}
