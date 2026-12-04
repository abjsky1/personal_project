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

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberLogin l where l.tokenHash = :tokenHash")
    int deleteByTokenHash(@Param("tokenHash") String tokenHash);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberLogin l where l.expiresAt <= :now")
    int deleteExpired(@Param("now") Instant now);
}
