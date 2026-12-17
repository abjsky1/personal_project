package backend.member.model.repository;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.UnknownLoginId;

// 회원이 아닌 아이디로 로그인을 틀린 횟수 (UnknownLoginId)
public interface UnknownLoginIdRepository extends JpaRepository<UnknownLoginId,String> {

    // 지금까지 틀린 횟수. 줄이 없으면 0
    @Query(nativeQuery = true , value = "SELECT COALESCE((SELECT failures FROM unknown_login_ids WHERE id_key = :key), 0)")
    int failuresOf(@Param("key") String key);

    // 한 번 센다: 줄이 없으면 1로 만들고, 있으면 1을 더한다. :max에서 더 늘지 않는다
    // 문장 하나라 같이 온 요청도, app 둘이 같이 떠 있어도(무중단 배포) 빠지는 수 없이 센다 (EmailCodeTryRepository.count와 같은 방법)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(nativeQuery = true , value = "INSERT INTO unknown_login_ids (id_key, failures, last_failed_at) VALUES (:key, 1, :now)"
            + " ON DUPLICATE KEY UPDATE failures = LEAST(failures + 1, :max), last_failed_at = :now")
    int count(@Param("key") String key , @Param("max") int max , @Param("now") Instant now);
}
