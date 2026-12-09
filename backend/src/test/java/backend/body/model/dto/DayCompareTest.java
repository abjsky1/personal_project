package backend.body.model.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import backend.body.model.entity.Goal;
import backend.body.model.entity.Sex;
import backend.body.model.vo.ActivityLevel;
import backend.post.model.dto.MyDay;

// 내 기록의 하루를 권장량과 견주기 (JM-116, 영양 기준 자료 8절의 안내 문구)
class DayCompareTest {

    private static final LocalDate DAY = LocalDate.of(2026 , 12 , 8);

    // 2,000 kcal, 단백질 권장 60 g, 탄수화물 130 g
    private static final DailyTarget TARGET = new DailyTarget(DailyTarget.Basis.FORMULA , 2000 , 60 , 130 , 50 , 65 , 10 , 20 , 15 , 30 ,
            "30 ~ 49세" , Sex.FEMALE , ActivityLevel.LOW_ACTIVE , Goal.MAINTAIN , 2000);

    @Test
    void 지난_날은_칼로리를_90퍼센트와_110퍼센트로_가른다(){
        assertThat(DayCompare.of(day(false , "1790" , 200 , 70 , 60 , 1) , TARGET).kcalStatus()).isEqualTo("적어요");
        assertThat(DayCompare.of(day(false , "1800" , 200 , 70 , 60 , 1) , TARGET).kcalStatus()).isEqualTo("알맞아요");
        assertThat(DayCompare.of(day(false , "2200" , 200 , 70 , 60 , 1) , TARGET).kcalStatus()).isEqualTo("알맞아요");
        DayCompare many = DayCompare.of(day(false , "2210" , 200 , 70 , 60 , 1) , TARGET);
        assertThat(many.kcalStatus()).isEqualTo("많아요");
        assertThat(many.kcalPercent()).isEqualTo(111);
        // 막대는 100%에서 멈춘다
        assertThat(many.kcalBar()).isEqualTo(100);
        assertThat(many.kcalLine()).isNull();
        assertThat(many.lackLine()).isNull();
    }

    @Test
    void 지난_날은_탄단지의_비율과_권장_g을_본다(){
        // 탄수화물 120 g(48%, 130 g 미만), 단백질 80 g(32%), 지방 9 g(8%)
        DayCompare compare = DayCompare.of(day(false , "1000" , 120 , 80 , 9 , 1 , 48 , 32 , 8) , TARGET);
        List<DayCompare.MacroRow> rows = compare.macros();
        assertThat(rows).extracting(DayCompare.MacroRow::name).containsExactly("탄수화물" , "단백질" , "지방");
        assertThat(rows.get(0).status()).isEqualTo("낮아요");
        assertThat(rows.get(0).lacking()).isTrue();
        assertThat(rows.get(0).gramTarget()).isEqualTo("130 g 이상");
        assertThat(rows.get(1).status()).isEqualTo("높아요");
        assertThat(rows.get(1).lacking()).isFalse();
        assertThat(rows.get(2).status()).isEqualTo("낮아요");
        assertThat(rows.get(2).gramTarget()).isNull();
        // 띠는 에너지적정비율, 점은 먹은 비율
        assertThat(rows.get(1).from()).isEqualTo(10);
        assertThat(rows.get(1).to()).isEqualTo(20);
        assertThat(rows.get(1).dot()).isEqualTo(32);
    }

    @Test
    void 목표_단백질까지_먹은_날은_비율이_띠를_넘어도_높다고_하지_않는다(){
        // 감량 목표 2,000 kcal (유지 2,500), 단백질 109 g, 단백질 띠 10 ~ 22% (JM-117)
        DailyTarget lose = new DailyTarget(DailyTarget.Basis.FORMULA , 2000 , 109 , 130 , 50 , 65 , 10 , 22 , 15 , 30 , "30 ~ 49세" , Sex.MALE ,
                ActivityLevel.LOW_ACTIVE , Goal.LOSE , 2500);
        // 1,900 kcal(95%, 알맞아요)에 단백질을 목표만큼 109 g 먹으면 23%라 띠를 넘지만, 목표보다 많이 먹은 게 아니다
        DayCompare exact = DayCompare.of(day(false , "1900" , 240 , 109 , 56 , 1 , 51 , 23 , 27) , lose);
        assertThat(exact.kcalStatus()).isEqualTo("알맞아요");
        assertThat(exact.macros().get(1).status()).isEqualTo("알맞아요");
        assertThat(exact.macros().get(1).lacking()).isFalse();
        // 105 g은 목표보다 적다: "부족해요"와 "높아요"가 같이 나오지 않는다
        DayCompare less = DayCompare.of(day(false , "1800" , 230 , 105 , 51 , 1 , 51 , 23 , 25) , lose);
        assertThat(less.macros().get(1).lacking()).isTrue();
        assertThat(less.macros().get(1).status()).isEqualTo("알맞아요");
        // 목표보다 많이 먹고 띠도 넘으면 높아요
        assertThat(DayCompare.of(day(false , "1900" , 220 , 120 , 56 , 1 , 46 , 25 , 27) , lose).macros().get(1).status()).isEqualTo("높아요");
    }

    @Test
    void 오늘은_한_마디_대신_남은_칼로리와_모자란_것_하나를_보인다(){
        // 단백질 30 g은 권장 60 g의 절반, 탄수화물 100 g은 130 g의 77%: 더 모자란 단백질
        DayCompare today = DayCompare.of(day(true , "1250" , 100 , 30 , 20 , 2) , TARGET);
        assertThat(today.kcalStatus()).isNull();
        assertThat(today.kcalLine()).isEqualTo("목표까지 750 kcal 남았어요");
        assertThat(today.lackLine()).isEqualTo("단백질이 지금까지 30 g, 권장 60 g까지 30 g 남았어요");
        assertThat(today.macros()).allSatisfy(row -> {
            assertThat(row.status()).isNull();
            assertThat(row.lacking()).isFalse();
        });
        // 탄수화물이 더 모자라면 탄수화물
        assertThat(DayCompare.of(day(true , "800" , 40 , 50 , 20 , 1) , TARGET).lackLine())
                .isEqualTo("탄수화물이 지금까지 40 g, 권장 130 g까지 90 g 남았어요");
        // 둘 다 채웠으면 없다
        assertThat(DayCompare.of(day(true , "1800" , 200 , 70 , 50 , 3) , TARGET).lackLine()).isNull();
        // 넘으면 넘은 만큼
        assertThat(DayCompare.of(day(true , "2345" , 200 , 70 , 50 , 3) , TARGET).kcalLine()).isEqualTo("목표보다 345 kcal 더 먹었어요");
    }

    @Test
    void 더한_글이_없는_날은_견주지_않는다(){
        // 기록이 없는 지난 날을 "적어요"라고 하지 않는다 (먹지 않은 것과 올리지 않은 것을 가를 수 없다)
        DayCompare empty = DayCompare.of(day(false , "0" , 0 , 0 , 0 , 0) , TARGET);
        assertThat(empty.counted()).isFalse();
        assertThat(empty.kcalStatus()).isNull();
        assertThat(empty.macros()).allSatisfy(row -> assertThat(row.status()).isNull());
        DayCompare today = DayCompare.of(day(true , "0" , 0 , 0 , 0 , 0) , TARGET);
        assertThat(today.kcalLine()).isEqualTo("목표까지 2,000 kcal 남았어요");
        assertThat(today.lackLine()).isNull();
    }

    @Test
    void 새벽에_연_달력의_오늘은_아직_끝나지_않은_날이라_판정하지_않는다(){
        // 12-10 01:00: 먹은 날로 치는 오늘은 12-09이고, 달력의 오늘 12-10은 그 뒤라 다음 날이 없다 (MyDay.of)
        MyDay early = new MyDay(DAY.plusDays(2) , "12월 10일 (목)" , false , "2026-12-09" , null , new BigDecimal("300") , BigDecimal.valueOf(40) ,
                BigDecimal.valueOf(10) , BigDecimal.valueOf(10) , 50 , 13 , 30 , 1 , 1 , 0 , List.of());
        DayCompare compare = DayCompare.of(early , TARGET);
        assertThat(compare.kcalStatus()).isNull();
        assertThat(compare.macros()).allSatisfy(row -> {
            assertThat(row.status()).isNull();
            assertThat(row.lacking()).isFalse();
        });
        assertThat(compare.kcalLine()).isEqualTo("목표까지 1,700 kcal 남았어요");
    }

    @Test
    void 칼로리는_화면의_숫자처럼_반올림한다(){
        // fmt:formatNumber와 같이 0.5는 짝수 쪽: 1250.5 → 1,250, 1251.5 → 1,252
        assertThat(DayCompare.of(day(false , "1250.5" , 200 , 70 , 60 , 1) , TARGET).eatenKcal()).isEqualTo(1250);
        assertThat(DayCompare.of(day(false , "1251.5" , 200 , 70 , 60 , 1) , TARGET).eatenKcal()).isEqualTo(1252);
    }

    private static MyDay day(boolean today , String kcal , int carbs , int protein , int fat , int counted){
        return day(today , kcal , carbs , protein , fat , counted , 50 , 20 , 30);
    }

    private static MyDay day(boolean today , String kcal , int carbs , int protein , int fat , int counted , int carbsPct , int proteinPct ,
            int fatPct){
        return new MyDay(DAY , "12월 8일 (화)" , today , "2026-12-07" , today ? null : "2026-12-09" , new BigDecimal(kcal) ,
                BigDecimal.valueOf(carbs) , BigDecimal.valueOf(protein) , BigDecimal.valueOf(fat) , carbsPct , proteinPct , fatPct , counted , 0 , 0 ,
                List.of());
    }
}
