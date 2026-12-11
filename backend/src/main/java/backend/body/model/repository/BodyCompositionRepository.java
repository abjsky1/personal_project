package backend.body.model.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.body.model.entity.BodyComposition;

// 체성분 측정 (JM-118). 한 회원의 줄은 (member_id, measured_at) 인덱스로 읽는다
public interface BodyCompositionRepository extends JpaRepository<BodyComposition,Long> {

    // 몸 화면의 목록과 변화 그래프: 최근 측정부터
    List<BodyComposition> findByMemberIdOrderByMeasuredAtDesc(Long memberId);

    // 고치기와 지우기: 다른 회원의 줄이면 빈 값 (번호를 바꿔 넣어도 남의 측정을 보거나 고칠 수 없다)
    Optional<BodyComposition> findByIdAndMemberId(Long id , Long memberId);

    long countByMemberId(Long memberId);

    // 같은 검사일시의 다른 줄이 있는지 (맞춰 보기 6번). 고칠 때는 그 줄 자신을 빼고 본다 (새로 넣을 때 exceptId는 0)
    boolean existsByMemberIdAndMeasuredAtAndIdNot(Long memberId , LocalDateTime measuredAt , Long exceptId);

    // 하루(from 이상 to 미만)의 줄 (결과지 사진으로 넣을 때, 다른 결과지의 신체변화에서 가져온 그날의 지난 측정이 있는지 본다. JM-119)
    List<BodyComposition> findByMemberIdAndMeasuredAtGreaterThanEqualAndMeasuredAtLessThan(Long memberId , LocalDateTime from , LocalDateTime to);

    // 권장량에 쓸 최근 측정 둘을 한 문장으로 (내 기록과 피드): 체중이 있는 가장 늦은 측정(기획서 20.3의 최근 체중)과,
    // 기초대사량이나 제지방량이 있는 가장 늦은 측정(체성분 기준 칼로리). 같은 측정이면 한 줄, 늦은 것부터
    // 검사일시는 회원마다 하나라서(고유 인덱스) max로 고른 검사일시가 곧 그 줄이다
    @Query("select c from BodyComposition c where c.memberId = :memberId and ("
            + "c.measuredAt = (select max(w.measuredAt) from BodyComposition w where w.memberId = :memberId and w.weightKg is not null)"
            + " or c.measuredAt = (select max(t.measuredAt) from BodyComposition t where t.memberId = :memberId"
            + " and (t.bmrKcal is not null or t.fatFreeMassKg is not null))) order by c.measuredAt desc")
    List<BodyComposition> findLatestForBody(@Param("memberId") Long memberId);

    // 체성분 모두 지우기와 탈퇴: DELETE 한 문장 (지운 줄 수)
    @Modifying(clearAutomatically = true)
    @Query("delete from BodyComposition c where c.memberId = :memberId")
    int deleteAllOf(@Param("memberId") Long memberId);
}
