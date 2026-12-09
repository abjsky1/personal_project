package backend.body.model.dto;

import java.math.BigDecimal;

import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.BodyValues;
import backend.post.model.vo.MealDay;

// 권장량 계산에 넣는 몸의 값 (JM-118, 기획서 20.3): 몸 정보의 값에서 체중만 더 최근의 것으로 바꾼 것 (BodyService.basisOf)
// values: 계산에 넣는 값 (몸 정보가 없으면 null) / weightComp: 체중을 가져온 체성분 측정 (몸 정보의 몸무게를 쓰면 null)
// bodyWeight: 몸 정보에 넣은 몸무게 (비웠으면 null. 화면이 측정의 체중을 쓴 까닭을 고른다)
public record BodyBasis(BodyValues values , BodyComposition weightComp , BigDecimal bodyWeight) {

    // 체중을 가져온 측정의 날 ("12월 5일", 올해가 아니면 해도)
    public String weightDay(){
        return weightComp == null ? null : CompChart.dayLabel(weightComp.getMeasuredAt().toLocalDate() , MealDay.today().getYear());
    }
}
