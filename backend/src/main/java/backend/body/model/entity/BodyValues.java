package backend.body.model.entity;

import java.math.BigDecimal;

// 몸 정보의 값 여덟 (모두 비울 수 있다). 화면의 칸을 검사한 뒤의 값이고, 권장량 계산(Kdri2025)이 이 값만 본다
public record BodyValues(
        Sex sex ,
        Integer birthYear ,
        BigDecimal heightCm ,
        BigDecimal weightKg ,
        WorkStyle workStyle ,
        ExerciseBand exerciseBand ,
        Boolean strengthTraining ,
        Goal goal) {

    // 체중만 바꾼 값 (권장량 계산에 체성분 측정의 더 최근 체중을 넣을 때, BodyService.basisOf)
    public BodyValues withWeight(BigDecimal weight){
        return new BodyValues(sex , birthYear , heightCm , weight , workStyle , exerciseBand , strengthTraining , goal);
    }

    // 한 칸도 넣지 않았는지
    public boolean isBlank(){
        return sex == null && birthYear == null && heightCm == null && weightKg == null && workStyle == null && exerciseBand == null
                && strengthTraining == null && goal == null;
    }
}
