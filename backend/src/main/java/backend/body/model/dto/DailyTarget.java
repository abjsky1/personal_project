package backend.body.model.dto;

import backend.body.model.entity.Goal;
import backend.body.model.entity.Sex;
import backend.body.model.vo.ActivityLevel;

// 하루 권장량 하나 (JM-116, 기획서 20.3, 20.4). 저장하지 않고 열 때마다 몸 정보로 계산한다 (Kdri2025, 목표는 GoalRule)
//
// basis: TABLE(단계 1, 섭취기준 표의 값) 또는 FORMULA(단계 2, 내 키와 몸무게를 넣은 식)
// kcal: 하루 칼로리 (100 kcal 단위로 버림, 목표를 넣은 값) / proteinG: 단백질 권장량 (g) / carbsMinG: 탄수화물 권장섭취량 130 g
// carbsFrom ~ carbsTo, proteinFrom ~ proteinTo, fatFrom ~ fatTo: 에너지적정비율 (%). 운동 영양 기준의 단백질이 20%를 넘으면 proteinTo를 그만큼 넓힌다
// ageBand: "30 ~ 49세" / sex: 성별 / level: 계산에 쓴 활동 단계 (표의 값은 섭취기준의 기본인 저활동적)
// goal: 숫자에 넣은 목표 (JM-117. 단계 1이거나 감량을 막았으면 건강 유지) / baseKcal: 목표를 넣기 전의 유지 칼로리
public record DailyTarget(
        Basis basis ,
        int kcal ,
        int proteinG ,
        int carbsMinG ,
        int carbsFrom ,
        int carbsTo ,
        int proteinFrom ,
        int proteinTo ,
        int fatFrom ,
        int fatTo ,
        String ageBand ,
        Sex sex ,
        ActivityLevel level ,
        Goal goal ,
        int baseKcal) {

    public enum Basis {
        TABLE,
        FORMULA
    }

    // 목표를 넣은 값으로 바꾼 것 (칼로리, 단백질, 단백질 비율의 위 끝). 유지 칼로리는 이 권장량의 칼로리로 남긴다
    public DailyTarget withGoal(Goal goal , int kcal , int proteinG , int proteinTo){
        return new DailyTarget(basis , kcal , proteinG , carbsMinG , carbsFrom , carbsTo , proteinFrom , proteinTo , fatFrom , fatTo , ageBand , sex , level ,
                goal , this.kcal);
    }

    // 화면에서 칼로리 앞에 붙이는 이름: 감량으로 줄였으면 "감량 목표", 아니면 섭취기준의 "권장"
    public String kcalName(){
        return kcal < baseKcal ? "감량 목표" : "권장";
    }
}
