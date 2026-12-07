package backend.member.model.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.dto.LoginMember;
import backend.member.model.entity.MemberLogin;

public interface MemberLoginRepository extends JpaRepository<MemberLogin,Long> {

    // 쿠키 값의 해시로 로그인한 회원을 찾는다 (끝난 로그인은 찾지 않는다). 로그인한 사람의 화면마다 한 번 부른다
    @Query("select new backend.member.model.dto.LoginMember(m.id, m.nickname) from MemberLogin l, Member m"
            + " where m.id = l.memberId and l.tokenHash = :tokenHash and l.expiresAt > :now")
    Optional<LoginMember> findLoginMember(@Param("tokenHash") String tokenHash , @Param("now") Instant now);

    // 회원의 비밀번호 해시가 passwordHash 그대로일 때만 로그인 한 줄을 넣는다. 넣었으면 1, 그사이 비밀번호가 바뀌었으면 0 (LoginService.start)
    // INSERT ... SELECT는 members 줄을 읽으며 잠근다: 비밀번호를 바꾸는 트랜잭션이 끝나기를 기다렸다가 바뀐 해시를 본다
    @Transactional
    @Modifying
    @Query(value = "INSERT INTO member_logins (member_id, token_hash, created_at, expires_at)"
            + " SELECT m.id, :tokenHash, :now, :expiresAt FROM members m WHERE m.id = :memberId AND m.password_hash = :passwordHash" ,
            nativeQuery = true)
    int insertIfPasswordIs(@Param("memberId") Long memberId , @Param("passwordHash") String passwordHash ,
            @Param("tokenHash") String tokenHash , @Param("now") Instant now , @Param("expiresAt") Instant expiresAt);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberLogin l where l.tokenHash = :tokenHash")
    int deleteByTokenHash(@Param("tokenHash") String tokenHash);

    // 한 회원의 로그인을 모두 끝낸다 (비밀번호 찾기로 새 비밀번호를 정했을 때. 남이 로그인해 둔 기기도 끊긴다)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberLogin l where l.memberId = :memberId")
    int deleteByMemberId(@Param("memberId") Long memberId);

    // 쿠키 값의 해시로 로그인 한 줄을 찾는다 (계정 화면에서 비밀번호를 바꿀 때 이 브라우저의 로그인이 30일 유지였는지 본다)
    Optional<MemberLogin> findByTokenHash(String tokenHash);

    // 이 브라우저(keepHash)만 남기고 한 회원의 살아 있는 로그인을 모두 끝낸다 (계정 화면의 다른 기기 모두 로그아웃)
    // 이미 끝난 로그인은 세지 않는다: 끊은 수가 화면의 "로그인해 있는 곳"과 맞게. 끝난 줄은 한 시간마다 MemberCleaner가 지운다
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberLogin l where l.memberId = :memberId and l.tokenHash <> :keepHash and l.expiresAt > :now")
    int deleteOthers(@Param("memberId") Long memberId , @Param("keepHash") String keepHash , @Param("now") Instant now);

    // 지금 살아 있는 로그인 수 (계정 화면의 로그인 기록 위에 보인다)
    @Query("select count(l) from MemberLogin l where l.memberId = :memberId and l.expiresAt > :now")
    long countAlive(@Param("memberId") Long memberId , @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberLogin l where l.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
