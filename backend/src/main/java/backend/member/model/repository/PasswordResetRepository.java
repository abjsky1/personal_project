package backend.member.model.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.PasswordReset;

// 진행 중인 비밀번호 찾기. 코드를 대 보는 것과 다시 보내는 것은 PendingSignupRepository와 같다
// 다른 점: 코드를 맞힌 뒤(verifiedAt이 찬 뒤)에는 코드를 더 대 보거나 다시 받지 않는다
public interface PasswordResetRepository extends JpaRepository<PasswordReset,Long> {

    Optional<PasswordReset> findByTicketHash(String ticketHash);

    // 코드를 한 번 대 보는 자격. 0이면 이 코드는 더 댈 수 없다 (5번 틀렸거나 10분이 지났거나 다시 받은 코드가 있다)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update PasswordReset p set p.attempts = p.attempts + 1 where p.id = :id and p.codeHash = :codeHash"
            + " and p.attempts < :max and p.codeExpiresAt > :now and p.verifiedAt is null")
    int takeAttempt(@Param("id") Long id , @Param("codeHash") String codeHash , @Param("max") int max , @Param("now") Instant now);

    // 코드를 맞혔다. 찾기표도 새것으로 바꾼다 (FindAccountService.confirm). 두 요청이 같이 와도 한쪽만 1
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update PasswordReset p set p.verifiedAt = :now, p.ticketHash = :ticketHash where p.id = :id and p.verifiedAt is null")
    int markVerified(@Param("id") Long id , @Param("ticketHash") String ticketHash , @Param("now") Instant now);

    // 코드를 다시 보낸다: 새 코드로 바꾸고 틀린 횟수를 0으로. 앞서 보낸 지 얼마 안 됐거나 보낸 횟수가 찼거나 이미 맞혔으면 0
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update PasswordReset p set p.codeHash = :codeHash, p.attempts = 0, p.sends = p.sends + 1, p.codeSentAt = :now,"
            + " p.codeExpiresAt = :expiresAt where p.id = :id and p.codeSentAt <= :sentBefore and p.sends < :maxSends"
            + " and p.verifiedAt is null")
    int renewCode(@Param("id") Long id , @Param("codeHash") String codeHash , @Param("now") Instant now ,
            @Param("expiresAt") Instant expiresAt , @Param("sentBefore") Instant sentBefore , @Param("maxSends") int maxSends);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from PasswordReset p where p.id = :id")
    int deleteOne(@Param("id") Long id);

    // 새 비밀번호를 정했을 때 그 회원의 다른 찾기도 지운다 (다른 탭이나 다른 브라우저에서 시작한 것)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from PasswordReset p where p.memberId = :memberId")
    int deleteByMemberId(@Param("memberId") Long memberId);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from PasswordReset p where p.createdAt <= :before")
    int deleteCreatedBefore(@Param("before") Instant before);
}
