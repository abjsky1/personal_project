package backend.push.model.entity;

import java.time.Instant;
import java.time.LocalTime;

import org.hibernate.annotations.DynamicUpdate;

import backend.post.model.entity.Meal;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원의 끼니 알림 설정 (meal_reminders 테이블, JM-120, 기획서 20.8). 회원과 1:1이고 회원 번호가 곧 이 줄의 번호다
// 끼니 시각 30분 전에 한 번 알린다. 끼니마다 시각을 비우면 그 끼니는 알리지 않는다. 줄이 없으면 꺼진 것이다 (기본 끔)
// hideNumbers: 잠금 화면에 칼로리와 영양 숫자를 보이지 않는다 (몸 정보에서 나온 값이라서)
@Entity
@DynamicUpdate
@Table(name = "meal_reminders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MealReminder {

    // 처음 켤 때 미리 채워 두는 시각
    public static final LocalTime DEFAULT_BREAKFAST = LocalTime.of(8 , 0);
    public static final LocalTime DEFAULT_LUNCH = LocalTime.of(12 , 0);
    public static final LocalTime DEFAULT_DINNER = LocalTime.of(18 , 30);

    @Id
    private Long memberId;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false)
    private boolean hideNumbers;

    // 끼니 시각 (분까지). 비어 있으면 그 끼니는 알리지 않는다
    private LocalTime breakfastAt;

    private LocalTime lunchAt;

    private LocalTime dinnerAt;

    @Column(nullable = false)
    private Instant updatedAt;

    public MealReminder(Long memberId){
        this.memberId = memberId;
    }

    public void change(boolean enabled , boolean hideNumbers , LocalTime breakfastAt , LocalTime lunchAt , LocalTime dinnerAt , Instant now){
        this.enabled = enabled;
        this.hideNumbers = hideNumbers;
        this.breakfastAt = breakfastAt;
        this.lunchAt = lunchAt;
        this.dinnerAt = dinnerAt;
        this.updatedAt = now;
    }

    // 그 끼니의 시각 (아침, 점심, 저녁만 알린다. 야식과 간식은 null)
    public LocalTime timeOf(Meal meal){
        return switch(meal){
            case BREAKFAST -> breakfastAt;
            case LUNCH -> lunchAt;
            case DINNER -> dinnerAt;
            default -> null;
        };
    }
}
