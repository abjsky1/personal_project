package backend.push.model.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.push.model.entity.PushSubscription;

// 회원 기기의 웹 푸시 자리 (JM-120)
public interface PushSubscriptionRepository extends JpaRepository<PushSubscription,Long> {

    // 회원의 기기들, 오래된 것부터
    List<PushSubscription> findByMemberIdOrderByIdAsc(Long memberId);

    long countByMemberId(Long memberId);

    // 보냈다: 이어서 못 보낸 수를 0으로
    @Modifying(clearAutomatically = true)
    @Query("update PushSubscription s set s.lastSentAt = :at , s.failures = 0 where s.id = :id")
    int markSent(@Param("id") Long id , @Param("at") Instant at);

    // 못 보냈다: 이어서 못 보낸 수에 하나 더한다
    @Modifying(clearAutomatically = true)
    @Query("update PushSubscription s set s.failures = s.failures + 1 where s.id = :id")
    int markFailed(@Param("id") Long id);

    // 이어서 못 보낸 수가 한도에 이른 기기를 지운다
    @Modifying(clearAutomatically = true)
    @Query("delete from PushSubscription s where s.id = :id and s.failures >= :max")
    int deleteIfFailing(@Param("id") Long id , @Param("max") int max);

    // 기기 하나 지우기 (없어진 자리, 끝난 로그인)
    @Modifying(clearAutomatically = true)
    @Query("delete from PushSubscription s where s.id = :id")
    int deleteOne(@Param("id") Long id);

    // 같은 기기를 다시 켤 때 앞 줄을 지운다 (다른 회원의 줄이어도)
    @Modifying(clearAutomatically = true)
    @Query("delete from PushSubscription s where s.endpoint = :endpoint")
    int deleteByEndpoint(@Param("endpoint") String endpoint);

    @Modifying(clearAutomatically = true)
    @Query("delete from PushSubscription s where s.endpoint = :endpoint and s.memberId = :memberId")
    int deleteOf(@Param("memberId") Long memberId , @Param("endpoint") String endpoint);

    // 탈퇴: 그 회원의 기기 모두
    @Modifying(clearAutomatically = true)
    @Query("delete from PushSubscription s where s.memberId = :memberId")
    int deleteAllOf(@Param("memberId") Long memberId);
}
