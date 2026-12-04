package backend.member.model.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.Member;

public interface MemberRepository extends JpaRepository<Member,Long> {

    Optional<Member> findByLoginId(String loginId);

    boolean existsByLoginId(String loginId);

    boolean existsByEmail(String email);

    // 글자 규칙(utf8mb4_0900_ai_ci)이 영문 대소문자를 가리지 않는다
    boolean existsByNickname(String nickname);

    // 로그인을 한 번 해 보는 자격을 얻는다: 틀린 횟수를 먼저 하나 올리고 나서 비밀번호를 본다. 돌려주는 값이 0이면 잠긴 계정이다.
    // 비밀번호를 본 뒤에 올리면, 한꺼번에 보낸 요청 수백 개가 모두 "아직 안 잠김"을 보고 비밀번호를 대 볼 수 있다.
    // UPDATE 한 문장이라 app 둘이 같이 떠 있어도(무중단 배포) 세는 것이 어긋나지 않는다.
    // - 잠긴 시간이 지났으면 1부터 다시 센다 / 다섯 번째(:max)면 그때부터 :until까지 잠근다
    // - MySQL의 UPDATE는 SET을 적은 차례로 계산한다: failed_logins를 먼저 올리고, locked_until은 올린 값을 본다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(value = """
            update members
               set failed_logins = if(locked_until is null, failed_logins + 1, 1),
                   locked_until = if(failed_logins >= :max, :until, null)
             where id = :id and (locked_until is null or locked_until <= :now)
            """ , nativeQuery = true)
    int takeAttempt(@Param("id") Long id , @Param("now") Instant now , @Param("until") Instant until , @Param("max") int max);

    // 비밀번호가 맞았다: 센 것을 지우고 들어온 때를 적는다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.failedLogins = 0, m.lockedUntil = null, m.lastLoginAt = :now where m.id = :id")
    int loginSucceeded(@Param("id") Long id , @Param("now") Instant now);

    // 지금 잠겨 있는지
    @Query("select count(m) > 0 from Member m where m.id = :id and m.lockedUntil > :now")
    boolean isLocked(@Param("id") Long id , @Param("now") Instant now);
}
