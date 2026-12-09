package backend.body.model.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// 체성분 측정 한 번의 값 (JM-118, 기획서 20.9의 body_compositions, 영양 기준 자료 6.1). 측정 시각 말고는 모두 비울 수 있다
// measuredAt: 검사일시 (한국 시각. 날짜만 넣으면 그날 0시) / deviceModel: 기종 (예: InBody270S)
// 무게는 kg, 체지방률은 %, 허리둘레는 cm, 체수분은 L, 기초대사량은 kcal, 위상각은 도(°)
public record BodyCompValues(
        LocalDateTime measuredAt ,
        String deviceModel ,
        BigDecimal weightKg ,
        BigDecimal skeletalMuscleKg ,
        BigDecimal bodyFatKg ,
        BigDecimal bodyFatPct ,
        BigDecimal fatFreeMassKg ,
        Integer bmrKcal ,
        Integer visceralFatLevel ,
        BigDecimal waistCm ,
        BigDecimal waistHipRatio ,
        BigDecimal totalBodyWaterL ,
        BigDecimal proteinKg ,
        BigDecimal mineralKg ,
        BigDecimal bmi ,
        Integer inbodyScore ,
        BigDecimal phaseAngleDeg) {

    // 서버가 비운 칸을 채운 것 (BodyCompCheck): 제지방량, 체지방률, BMI만 바꾼다
    public BodyCompValues withComputed(BigDecimal fatFreeMassKg , BigDecimal bodyFatPct , BigDecimal bmi){
        return new BodyCompValues(measuredAt , deviceModel , weightKg , skeletalMuscleKg , bodyFatKg , bodyFatPct , fatFreeMassKg , bmrKcal ,
                visceralFatLevel , waistCm , waistHipRatio , totalBodyWaterL , proteinKg , mineralKg , bmi , inbodyScore , phaseAngleDeg);
    }

    // 측정 시각 말고 넣은 칸이 하나도 없는지
    public boolean isBlank(){
        return deviceModel == null && weightKg == null && skeletalMuscleKg == null && bodyFatKg == null && bodyFatPct == null && fatFreeMassKg == null
                && bmrKcal == null && visceralFatLevel == null && waistCm == null && waistHipRatio == null && totalBodyWaterL == null && proteinKg == null
                && mineralKg == null && bmi == null && inbodyScore == null && phaseAngleDeg == null;
    }
}
