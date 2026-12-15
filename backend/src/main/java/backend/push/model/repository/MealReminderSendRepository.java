package backend.push.model.repository;

import java.time.LocalDate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.push.model.entity.MealReminderSend;

// 끼니 알림을 보낸 기록 (JM-120)
public interface MealReminderSendRepository extends JpaRepository<MealReminderSend,Long> {

    // 탈퇴
    @Modifying(clearAutomatically = true)
    @Query("delete from MealReminderSend s where s.memberId = :memberId")
    int deleteOf(@Param("memberId") Long memberId);

    // 오래된 기록 정리 (그날 두 번 보내지 않는 데만 쓰므로 며칠이면 충분하다)
    @Modifying(clearAutomatically = true)
    @Query("delete from MealReminderSend s where s.sentOn < :before")
    int deleteBefore(@Param("before") LocalDate before);
}
