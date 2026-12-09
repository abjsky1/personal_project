package backend.body.model.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import backend.post.model.vo.MealDay;

// 체성분 기준 하루 칼로리 (JM-118, 기획서 20.3의 단계 3, 영양 기준 자료 6절). 칼로리 막대의 둘째 줄
// 섭취기준의 권장량(DailyTarget)이 기준 줄이고, 이 값은 내 체성분으로 구한 참고 줄이다. 판정(적어요, 많아요)에는 쓰지 않는다
// kcal: 목표를 넣은 값 / baseKcal: 목표를 넣기 전 (기초대사량 × PAL, 반올림)
// bmrKcal: 쓴 기초대사량 (반올림) / bmrFromSheet: 결과지의 기초대사량을 썼는지 (아니면 370 + 21.6 × 제지방량) / fatFreeMassKg: 식에 쓴 제지방량
// pal, levelLabel: 활동 단계의 PAL과 이름 / measuredOn: 쓴 측정의 날
public record CompTarget(
        int kcal ,
        int baseKcal ,
        int bmrKcal ,
        boolean bmrFromSheet ,
        BigDecimal fatFreeMassKg ,
        BigDecimal pal ,
        String levelLabel ,
        LocalDate measuredOn) {

    // 감량으로 줄인 칼로리 (줄이지 않았으면 0)
    public int reducedKcal(){
        return baseKcal - kcal;
    }

    // 쓴 측정의 날 ("12월 5일", 올해가 아니면 해를 붙인다)
    public String measuredLabel(){
        return CompChart.dayLabel(measuredOn , MealDay.today().getYear());
    }

    // 먹은 칼로리가 이 값의 몇 %인지 (DayCompare의 칼로리 %와 같은 반올림)
    public int percentOf(int eatenKcal){
        return (int) Math.round(eatenKcal * 100.0 / kcal);
    }

    // 막대의 너비 (0 ~ 100)
    public int barOf(int eatenKcal){
        return Math.min(percentOf(eatenKcal) , 100);
    }
}
