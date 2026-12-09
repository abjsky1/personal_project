package backend.body.model.dto;

import backend.body.model.entity.Sex;
import backend.body.model.vo.ActivityLevel;

// 하루 권장량 하나 (JM-116, 기획서 20.3, 20.4). 저장하지 않고 열 때마다 몸 정보로 계산한다 (Kdri2025)
//
// basis: TABLE(단계 1, 섭취기준 표의 값) 또는 FORMULA(단계 2, 내 키와 몸무게를 넣은 식)
// kcal: 하루 칼로리 (100 kcal 단위로 버림) / proteinG: 단백질 권장섭취량 (g) / carbsMinG: 탄수화물 권장섭취량 130 g
// carbsFrom ~ carbsTo, proteinFrom ~ proteinTo, fatFrom ~ fatTo: 에너지적정비율 (%)
// ageBand: "30 ~ 49세" / sex: 성별 / level: 계산에 쓴 활동 단계 (표의 값은 섭취기준의 기본인 저활동적)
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
        ActivityLevel level) {

    public enum Basis {
        TABLE,
        FORMULA
    }
}
