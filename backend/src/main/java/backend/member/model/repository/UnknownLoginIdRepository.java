package backend.member.model.repository;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.UnknownLoginId;

// 회원이 아닌 아이디로 로그인을 틀린 횟수 (UnknownLoginId). 한 번 대 보는 자격은 LoginService.takeUnknownAttempt가 둘을 차례로 불러 얻는다
public interface UnknownLoginIdRepository extends JpaRepository<UnknownLoginId,String> {

    // 이 아이디로 처음 틀렸으면 1로 줄을 만든다. 돌려주는 값이 0이면 이미 줄이 있다 (INSERT IGNORE: 같은 열쇠가 있으면 만들지 않는다)
    // 같은 아이디의 첫 요청 둘이 같이 와도 한쪽만 1을 받는다. 다른 쪽은 takeAttempt로 그 줄에서 센다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(nativeQuery = true , value = "INSERT IGNORE INTO unknown_login_ids (id_key, failures, last_failed_at) VALUES (:key, 1, :now)")
    int insertFirst(@Param("key") String key , @Param("now") Instant now);

    // 한 번 대 보는 자격을 얻는다: 틀린 횟수를 먼저 하나 올린다. 돌려주는 값이 0이면 줄이 없거나 이미 :max번이다
    // 회원의 MemberRepository.takeAttempt와 같다: UPDATE 한 문장이라 같이 온 요청도, app 둘이 같이 떠 있어도(무중단 배포) 어긋나지 않는다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update UnknownLoginId u set u.failures = u.failures + 1, u.lastFailedAt = :now where u.idKey = :key and u.failures < :max")
    int takeAttempt(@Param("key") String key , @Param("max") int max , @Param("now") Instant now);

    // 지금까지 틀린 횟수. 줄이 없으면 0
    @Query(nativeQuery = true , value = "SELECT COALESCE((SELECT failures FROM unknown_login_ids WHERE id_key = :key), 0)")
    int failuresOf(@Param("key") String key);
}
