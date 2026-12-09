package backend.body.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.body.model.entity.MemberBody;

// 몸 정보 (JM-116). 줄 번호가 회원 번호다
public interface MemberBodyRepository extends JpaRepository<MemberBody,Long> {

    // 몸 정보 지우기와 탈퇴: DELETE 한 문장 (지운 줄 수, 없으면 0)
    @Modifying(clearAutomatically = true)
    @Query("delete from MemberBody b where b.memberId = :memberId")
    int deleteOf(@Param("memberId") Long memberId);
}
