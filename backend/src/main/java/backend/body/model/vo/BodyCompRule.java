package backend.body.model.vo;

import java.math.BigDecimal;
import java.math.RoundingMode;

import backend.body.model.dto.CompTarget;
import backend.body.model.dto.DailyTarget;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.Goal;

// 체성분 기준 하루 칼로리 (JM-118, 영양 기준 자료 6절)
// 기초대사량 = 결과지의 값. 없으면 370 + 21.6 × 제지방량 (B1). 하루 칼로리 = 기초대사량 × PAL (활동 단계의 가운데 값, ActivityLevel)
// 예 (68.0 kg, 저활동적 1.5): 체지방률 12%면 2,493 (저장한 제지방량 59.8 kg으로), 20%면 2,318, 30%면 2,097 kcal
// 목표가 감량이면 같은 규칙(500 kcal 덜, 1,200 아래로는 줄이지 않는다)을 쓴다. 섭취기준의 권장량이 감량을 막았으면(BMI 18.5 미만) 여기서도 줄이지 않는다
// 체성분 값은 우리 서버의 계산에만 쓰고 AI에는 보내지 않는다
public final class BodyCompRule {

    private BodyCompRule(){
    }

    // latest: 기초대사량이나 제지방량이 있는 가장 최근 측정 (없으면 null)
    // target: 섭취기준의 권장량 (없으면 null: 19세 미만이거나 몸 정보가 모자라면 체성분 줄도 내지 않는다) / level: 활동 질문의 답으로 고른 단계
    public static CompTarget of(BodyComposition latest , DailyTarget target , ActivityLevel level){
        if(latest == null || target == null){
            return null;
        }
        boolean fromSheet = latest.getBmrKcal() != null;
        BigDecimal bmr;
        if(fromSheet){
            bmr = BigDecimal.valueOf(latest.getBmrKcal());
        }
        else if(latest.getFatFreeMassKg() != null){
            bmr = BodyCompCheck.bmrOf(latest.getFatFreeMassKg());
        }
        else{
            return null;
        }
        int base = bmr.multiply(level.getPal()).setScale(0 , RoundingMode.HALF_UP).intValue();
        int kcal = base;
        if(target.goal() == Goal.LOSE && base > GoalRule.LOSE_FLOOR_KCAL){
            kcal = Math.max(base - GoalRule.LOSE_KCAL , GoalRule.LOSE_FLOOR_KCAL);
        }
        // 하루 800 kcal 이하로 나오면 내지 않는다 (섭취기준의 권장량과 같은 규칙)
        if(kcal <= Kdri2025.NO_TARGET_KCAL){
            return null;
        }
        return new CompTarget(kcal , base , bmr.setScale(0 , RoundingMode.HALF_UP).intValue() , fromSheet , latest.getFatFreeMassKg() , level.getPal() ,
                level.getLabel() , latest.getMeasuredAt().toLocalDate());
    }
}
