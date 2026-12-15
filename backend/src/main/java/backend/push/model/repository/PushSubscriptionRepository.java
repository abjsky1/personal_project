package backend.push.model.repository;

import java.util.List;
import java.util.Optional;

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

    Optional<PushSubscription> findByEndpoint(String endpoint);

    // 기기 하나 끊기와 푸시 서버가 "없는 자리"라고 답했을 때 (404, 410)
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
