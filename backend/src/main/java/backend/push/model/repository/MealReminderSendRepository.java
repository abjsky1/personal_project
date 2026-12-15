package backend.push.model.repository;

import java.time.LocalDate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.post.model.entity.Meal;
import backend.push.model.entity.MealReminderSend;

// 끼니 알림을 보낸 기록 (JM-120)
public interface MealReminderSendRepository extends JpaRepository<MealReminderSend,Long> {

    // 그날 그 끼니를 이미 보냈는지 (1분마다 지난 10분을 다시 보므로, 보낸 것은 먼저 걸러 낸다)
    boolean existsByMemberIdAndMealAndSentOn(Long memberId , Meal meal , LocalDate sentOn);

    // 탈퇴
    @Modifying(clearAutomatically = true)
    @Query("delete from MealReminderSend s where s.memberId = :memberId")
    int deleteOf(@Param("memberId") Long memberId);

    // 오래된 기록 정리 (그날 두 번 보내지 않는 데만 쓰므로 며칠이면 충분하다)
    @Modifying(clearAutomatically = true)
    @Query("delete from MealReminderSend s where s.sentOn < :before")
    int deleteBefore(@Param("before") LocalDate before);
}
