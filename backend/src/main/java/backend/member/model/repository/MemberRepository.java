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

    // 아이디 찾기 (이메일은 소문자로 둔다)
    Optional<Member> findByEmail(String email);

    // 글자 규칙(utf8mb4_0900_ai_ci)이 영문 대소문자를 가리지 않는다
    boolean existsByNickname(String nickname);

    // 회원의 글을 저장하는 트랜잭션 안에서 회원 줄을 공유 잠금(for share)으로 읽고 지금 닉네임을 돌려준다 (JM-115, PostService.create).
    // 잠근 동안 탈퇴(회원 줄 DELETE)와 닉네임 바꾸기(UPDATE)는 글이 저장될 때까지 기다리므로, 그 뒤의 글 정리와 이름 바꾸기에 이 글도 들어간다.
    // 회원 줄이 없으면(사진을 처리하는 동안 탈퇴) 빈 값이다
    @Query(value = "select nickname from members where id = :id for share" , nativeQuery = true)
    Optional<String> findNicknameForShare(@Param("id") Long id);

    // 몸 정보를 저장하는 트랜잭션 안에서 회원 줄을 배타 잠금(for update)으로 읽는다 (JM-116, BodyService.save).
    // 같은 회원의 저장 둘은 차례로 돌고, 잠근 동안 탈퇴는 저장이 끝날 때까지 기다린다. 회원 줄이 없으면(그사이 탈퇴) 빈 값이다
    @Query(value = "select id from members where id = :id for update" , nativeQuery = true)
    Optional<Long> lockForUpdate(@Param("id") Long id);

    // 로그인을 한 번 해 보는 자격을 얻는다: 틀린 횟수를 먼저 하나 올리고 나서 비밀번호를 본다. 돌려주는 값이 0이면 이미 :max번 쓴 계정이다.
    // 비밀번호를 본 뒤에 올리면, 한꺼번에 보낸 요청 수백 개가 모두 "아직 안 막힘"을 보고 비밀번호를 대 볼 수 있다.
    // UPDATE 한 문장이라 app 둘이 같이 떠 있어도(무중단 배포) 세는 것이 어긋나지 않는다. 어느 DB에서나 같은 뜻인 JPQL로 쓴다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.failedLogins = m.failedLogins + 1 where m.id = :id and m.failedLogins < :max")
    int takeAttempt(@Param("id") Long id , @Param("max") int max);

    // :max번째로 틀린 요청 하나만 1을 받는다 (막은 때가 비어 있을 때만 적으므로): 막았다는 메일을 한 번만 보낸다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.lockedAt = :now where m.id = :id and m.failedLogins >= :max and m.lockedAt is null")
    int lockIfUsedUp(@Param("id") Long id , @Param("now") Instant now , @Param("max") int max);

    // 지금까지 이어서 틀린 횟수
    @Query("select m.failedLogins from Member m where m.id = :id")
    int failedLoginsOf(@Param("id") Long id);

    // 비밀번호가 맞았다: 센 것과 막은 때를 지우고 들어온 때를 적는다.
    // 막은 때도 지우는 까닭: 남의 열 번째 틀림과 주인의 맞는 비밀번호가 겹치면(둘 다 자격을 얻은 뒤 해시를 계산하는 0.1초 사이),
    // 틀린 쪽이 막은 때를 적고 맞는 쪽이 센 것을 0으로 돌린다. 막은 때가 남아 있으면 다음에 정말 막힐 때 lockIfUsedUp이 0을 돌려
    // 메일도 막음 기록도 없이 막힌다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.failedLogins = 0, m.lockedAt = null, m.lastLoginAt = :now where m.id = :id")
    int loginSucceeded(@Param("id") Long id , @Param("now") Instant now);

    // 비밀번호 찾기로 새 비밀번호를 정했다: 틀린 횟수와 막은 때도 지운다 (막힌 계정은 이것으로 다시 로그인할 수 있다)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.passwordHash = :passwordHash, m.failedLogins = 0, m.lockedAt = null where m.id = :id")
    int resetPassword(@Param("id") Long id , @Param("passwordHash") String passwordHash);

    // 이 닉네임을 쓰는 회원의 번호 (비회원이 회원 닉네임을 쓰는지 볼 때, MemberNicknames). 같은지는 DB의 글자 규칙이 정한다 (영문 대소문자를 가리지 않는다)
    @Query("select m.id from Member m where m.nickname = :nickname")
    Optional<Long> findIdByNickname(@Param("nickname") String nickname);

    // 닉네임을 바꾼다. 마지막으로 바꾼 지 하루가 지났을 때만 (가입 때 정한 것은 바꾼 것으로 치지 않아서 비어 있다).
    // 0이면 아직 하루가 안 됐다: 두 번 눌러 같이 온 요청도 한쪽만 바꾼다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.nickname = :nickname, m.nicknameChangedAt = :now"
            + " where m.id = :id and (m.nicknameChangedAt is null or m.nicknameChangedAt <= :before)")
    int changeNickname(@Param("id") Long id , @Param("nickname") String nickname , @Param("now") Instant now ,
            @Param("before") Instant before);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.phone = :phone where m.id = :id")
    int changePhone(@Param("id") Long id , @Param("phone") String phone);

    // 계정 화면에서 지금 비밀번호를 넣고 바꾼다: 맞춰 본 해시 그대로일 때만 (그사이 비밀번호 찾기로 바뀌었으면 0).
    // 틀린 횟수와 막은 때도 지운다 (resetPassword와 같다)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Member m set m.passwordHash = :passwordHash, m.failedLogins = 0, m.lockedAt = null"
            + " where m.id = :id and m.passwordHash = :checkedHash")
    int changePassword(@Param("id") Long id , @Param("checkedHash") String checkedHash , @Param("passwordHash") String passwordHash);

    // 탈퇴: 맞춰 본 해시 그대로일 때만 회원 줄을 지운다 (그사이 비밀번호가 바뀌었으면 0)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from Member m where m.id = :id and m.passwordHash = :checkedHash")
    int deleteIfPasswordIs(@Param("id") Long id , @Param("checkedHash") String checkedHash);
}
