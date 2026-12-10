package backend.post.model.vo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;

import backend.post.model.entity.Meal;

// 끼니와 먹은 날을 미리 고르는 규칙 (JM-51, 영양 기준 자료 7절)
class MealDayTest {

    @Test
    void 시각으로_끼니를_고른다(){
        assertThat(Meal.at(LocalTime.of(4 , 59))).isEqualTo(Meal.LATE_NIGHT);
        assertThat(Meal.at(LocalTime.of(5 , 0))).isEqualTo(Meal.BREAKFAST);
        assertThat(Meal.at(LocalTime.of(10 , 59))).isEqualTo(Meal.BREAKFAST);
        assertThat(Meal.at(LocalTime.of(11 , 0))).isEqualTo(Meal.LUNCH);
        assertThat(Meal.at(LocalTime.of(14 , 59))).isEqualTo(Meal.LUNCH);
        assertThat(Meal.at(LocalTime.of(15 , 0))).isEqualTo(Meal.SNACK);
        assertThat(Meal.at(LocalTime.of(16 , 59))).isEqualTo(Meal.SNACK);
        assertThat(Meal.at(LocalTime.of(17 , 0))).isEqualTo(Meal.DINNER);
        assertThat(Meal.at(LocalTime.of(20 , 59))).isEqualTo(Meal.DINNER);
        assertThat(Meal.at(LocalTime.of(21 , 0))).isEqualTo(Meal.LATE_NIGHT);
        assertThat(Meal.at(LocalTime.of(23 , 59))).isEqualTo(Meal.LATE_NIGHT);
        assertThat(Meal.at(LocalTime.of(0 , 0))).isEqualTo(Meal.LATE_NIGHT);
    }

    @Test
    void 먹은_날은_한국_날짜이고_새벽의_야식은_전날이다(){
        // UTC로는 12월 8일 15:30인 때가 한국의 12월 9일 00:30
        assertThat(MealDay.guess(OffsetDateTime.parse("2026-12-08T15:30:00Z").toInstant()))
                .isEqualTo(new MealDay(Meal.LATE_NIGHT , LocalDate.of(2026 , 12 , 8)));
        assertThat(MealDay.guess(OffsetDateTime.parse("2026-12-09T04:59:59+09:00").toInstant()))
                .isEqualTo(new MealDay(Meal.LATE_NIGHT , LocalDate.of(2026 , 12 , 8)));
        assertThat(MealDay.guess(OffsetDateTime.parse("2026-12-09T05:00:00+09:00").toInstant()))
                .isEqualTo(new MealDay(Meal.BREAKFAST , LocalDate.of(2026 , 12 , 9)));
        assertThat(MealDay.guess(OffsetDateTime.parse("2026-12-09T12:30:00+09:00").toInstant()))
                .isEqualTo(new MealDay(Meal.LUNCH , LocalDate.of(2026 , 12 , 9)));
        assertThat(MealDay.guess(OffsetDateTime.parse("2026-12-09T23:30:00+09:00").toInstant()))
                .isEqualTo(new MealDay(Meal.LATE_NIGHT , LocalDate.of(2026 , 12 , 9)));
    }

    @Test
    void 먹은_날은_오늘부터_1년_전까지_고른다(){
        LocalDate today = LocalDate.of(2026 , 12 , 9);

        assertThat(MealDay.isAllowed(today , today)).isTrue();
        assertThat(MealDay.isAllowed(today.plusDays(1) , today)).isFalse();
        assertThat(MealDay.isAllowed(today.minusDays(365) , today)).isTrue();
        assertThat(MealDay.isAllowed(today.minusDays(366) , today)).isFalse();
    }

    @Test
    void 내_기록이_보여_줄_날은_날짜가_없거나_틀리면_먹은_날로_치는_오늘이다(){
        // 한국의 12월 10일 새벽 4:59:59와 5:00
        Instant dawn = OffsetDateTime.parse("2026-12-10T04:59:59+09:00").toInstant();
        Instant morning = OffsetDateTime.parse("2026-12-10T05:00:00+09:00").toInstant();
        LocalDate ninth = LocalDate.of(2026 , 12 , 9);
        LocalDate tenth = LocalDate.of(2026 , 12 , 10);

        // 날짜가 없거나 모양이 틀리면 먹은 날로 치는 오늘: 새벽 5시 전이면 어제 (방금 올린 야식이 있는 날)
        assertThat(MealDay.dayToShow(null , dawn)).isEqualTo(ninth);
        assertThat(MealDay.dayToShow("" , dawn)).isEqualTo(ninth);
        assertThat(MealDay.dayToShow("12/10" , dawn)).isEqualTo(ninth);
        assertThat(MealDay.dayToShow(null , morning)).isEqualTo(tenth);
        // 한국 날짜의 오늘은 새벽 5시 전에도 그날이다 (어제 화면의 "다음 날"로 가면 온다). 앞날은 먹은 날로 치는 오늘
        assertThat(MealDay.dayToShow("2026-12-10" , dawn)).isEqualTo(tenth);
        assertThat(MealDay.dayToShow("2026-12-11" , dawn)).isEqualTo(ninth);
        assertThat(MealDay.dayToShow("2026-12-11" , morning)).isEqualTo(tenth);
        // 지난 날은 그날이고, 2000년 전과 아주 먼 옛날(LocalDate.MIN)은 먹은 날로 치는 오늘
        assertThat(MealDay.dayToShow("2026-12-01" , morning)).isEqualTo(LocalDate.of(2026 , 12 , 1));
        assertThat(MealDay.dayToShow("2000-01-01" , morning)).isEqualTo(LocalDate.of(2000 , 1 , 1));
        assertThat(MealDay.dayToShow("1999-12-31" , dawn)).isEqualTo(ninth);
        assertThat(MealDay.dayToShow("-999999999-01-01" , morning)).isEqualTo(tenth);
    }

    @Test
    void 화면에서_온_글자는_틀리면_null이다(){
        assertThat(MealDay.parseDay("2026-12-09")).isEqualTo(LocalDate.of(2026 , 12 , 9));
        assertThat(MealDay.parseDay(" 2026-12-09 ")).isEqualTo(LocalDate.of(2026 , 12 , 9));
        assertThat(MealDay.parseDay("2026-13-01")).isNull();
        assertThat(MealDay.parseDay("12/09")).isNull();
        assertThat(MealDay.parseDay("")).isNull();
        assertThat(MealDay.parseDay(null)).isNull();
        assertThat(Meal.parse("LUNCH")).isEqualTo(Meal.LUNCH);
        assertThat(Meal.parse("lunch")).isNull();
        assertThat(Meal.parse("BRUNCH")).isNull();
        assertThat(Meal.parse(null)).isNull();
    }
}
