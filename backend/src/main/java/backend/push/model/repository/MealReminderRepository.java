package backend.push.model.repository;

import java.time.LocalTime;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.push.model.entity.MealReminder;

// 끼니 알림 설정 (JM-120). 줄 번호가 회원 번호다
public interface MealReminderRepository extends JpaRepository<MealReminder,Long> {

    // 켜 둔 설정 가운데 아침, 점심, 저녁 시각 하나가 그 시각인 것 (끼니 30분 전에 끼니 시각으로 찾는다)
    @Query("select r from MealReminder r where r.enabled = true and (r.breakfastAt = :at or r.lunchAt = :at or r.dinnerAt = :at)")
    List<MealReminder> findDue(@Param("at") LocalTime at);

    // 탈퇴
    @Modifying(clearAutomatically = true)
    @Query("delete from MealReminder r where r.memberId = :memberId")
    int deleteOf(@Param("memberId") Long memberId);
}
