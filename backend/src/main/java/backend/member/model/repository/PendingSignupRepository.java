package backend.member.model.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.PendingSignup;

public interface PendingSignupRepository extends JpaRepository<PendingSignup,Long> {

    Optional<PendingSignup> findByTicketHash(String ticketHash);

    // 코드를 한 번 대 보는 자격 (MemberRepository.takeAttempt와 같은 까닭). 0이면 이 코드는 더 댈 수 없다
    // codeHash까지 보는 이유: 그사이 코드를 다시 받았으면 옛 코드로 댄 것을 새 코드의 횟수에 세지 않는다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update PendingSignup p set p.attempts = p.attempts + 1"
            + " where p.id = :id and p.codeHash = :codeHash and p.attempts < :max and p.codeExpiresAt > :now")
    int takeAttempt(@Param("id") Long id , @Param("codeHash") String codeHash , @Param("max") int max , @Param("now") Instant now);

    // 코드를 다시 보낸다: 새 코드로 바꾸고 틀린 횟수를 0으로. 앞서 보낸 지 얼마 안 됐거나(:sentBefore) 보낸 횟수가 찼으면 0
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update PendingSignup p set p.codeHash = :codeHash, p.attempts = 0, p.sends = p.sends + 1, p.codeSentAt = :now,"
            + " p.codeExpiresAt = :expiresAt where p.id = :id and p.codeSentAt <= :sentBefore and p.sends < :maxSends")
    int renewCode(@Param("id") Long id , @Param("codeHash") String codeHash , @Param("now") Instant now ,
            @Param("expiresAt") Instant expiresAt , @Param("sentBefore") Instant sentBefore , @Param("maxSends") int maxSends);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from PendingSignup p where p.id = :id")
    int deleteOne(@Param("id") Long id);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from PendingSignup p where p.createdAt <= :before")
    int deleteCreatedBefore(@Param("before") Instant before);
}
