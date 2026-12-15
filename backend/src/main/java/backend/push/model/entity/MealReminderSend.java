package backend.push.model.entity;

import java.time.Instant;
import java.time.LocalDate;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import backend.post.model.entity.Meal;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 끼니 알림을 보낸 기록 (meal_reminder_sends 테이블, JM-120). 한 회원의 한 끼니는 하루에 한 번만 보낸다
// 배포하는 동안 앱이 둘 떠 있으면(무중단 배포, JM-62) 둘 다 같은 분에 알림을 고르므로, 이 줄을 먼저 넣은 쪽만 보낸다 (유일 조건)
// 8일이 지난 줄은 MealReminderScheduler가 지운다
@Entity
@Table(name = "meal_reminder_sends" , uniqueConstraints = @UniqueConstraint(name = "uk_meal_reminder_sends" ,
        columnNames = {"member_id" , "meal" , "sent_on"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MealReminderSend {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 20)
    private Meal meal;

    // 알린 끼니의 먹은 날 (MealDay와 같은 규칙)
    @Column(nullable = false)
    private LocalDate sentOn;

    @Column(nullable = false)
    private Instant sentAt;

    public MealReminderSend(Long memberId , Meal meal , LocalDate sentOn , Instant now){
        this.memberId = memberId;
        this.meal = meal;
        this.sentOn = sentOn;
        this.sentAt = now;
    }
}
