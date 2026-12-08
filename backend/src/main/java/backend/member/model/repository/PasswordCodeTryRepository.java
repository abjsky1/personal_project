package backend.member.model.repository;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.PasswordCodeTry;

// 비밀번호 찾기 코드를 넣어 본 횟수 (PasswordCodeTry)
public interface PasswordCodeTryRepository extends JpaRepository<PasswordCodeTry,Long> {

    // 한 번 센다: 줄이 없으면 1로 만들고, 있으면 1을 더한다. 세기 시작한 지 하루가 지났으면 지금부터 다시 1
    // (ON DUPLICATE KEY UPDATE의 칸은 적은 차례대로 바뀐다: tries를 정할 때의 window_start는 아직 앞의 값이다)
    // 같이 온 요청도 문장 하나씩이라 빠지는 수 없이 센다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(nativeQuery = true , value = "INSERT INTO password_code_tries (email, ip, window_start, tries) VALUES (:email, :ip, :now, 1)"
            + " ON DUPLICATE KEY UPDATE tries = IF(window_start <= :dayAgo, 1, tries + 1),"
            + " window_start = IF(window_start <= :dayAgo, :now, window_start)")
    int count(@Param("email") String email , @Param("ip") String ip , @Param("now") Instant now , @Param("dayAgo") Instant dayAgo);

    // 센 뒤의 횟수. 같이 온 다른 요청이 그사이 더 셌으면 그만큼 크게 보인다 (한도보다 덜 막는 일은 없다)
    @Query(nativeQuery = true , value = "SELECT tries FROM password_code_tries WHERE email = :email AND ip = :ip")
    int triesOf(@Param("email") String email , @Param("ip") String ip);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from PasswordCodeTry t where t.windowStart <= :before")
    int deleteWindowBefore(@Param("before") Instant before);
}
