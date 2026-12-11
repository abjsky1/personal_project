package backend.body.model.dto;

import java.math.BigDecimal;
import java.util.List;

// 결과지 사진을 AI가 읽은 답 (JM-119, 영양 기준 자료 6.3). 칸 이름은 GeminiBodySheetReader의 응답 형식과 같다. 읽지 못한 칸은 null
// 숫자는 결과지에 적힌 대로 옮긴 값이라, 범위와 자릿수는 화면의 칸에 채운 뒤 직접 입력과 같은 검사(BodyCompForm.check)로 본다
// isSheet: 체성분 결과지인지 / measuredAt: 검사일시 ("2026-11-19 20:50" 모양을 바라지만 다른 모양도 올 수 있다, SheetValues가 읽는다)
// heightCm: 머리줄의 신장 (BMI를 맞춰 볼 때 쓴다) / history: 신체변화 표의 세로줄 (지난 측정과 지금 측정)
public record SheetAnswer(boolean isSheet , String deviceModel , String measuredAt , BigDecimal heightCm , BigDecimal weightKg , BigDecimal skeletalMuscleKg ,
        BigDecimal bodyFatKg , BigDecimal bodyFatPct , BigDecimal fatFreeMassKg , BigDecimal bmrKcal , BigDecimal visceralFatLevel , BigDecimal waistCm ,
        BigDecimal waistHipRatio , BigDecimal totalBodyWaterL , BigDecimal proteinKg , BigDecimal mineralKg , BigDecimal bmi , BigDecimal inbodyScore ,
        BigDecimal phaseAngleDeg , List<HistoryRow> history) {

    // 신체변화의 세로줄 하나: 날짜와 체중, 골격근량, 체지방률
    public record HistoryRow(String measuredAt , BigDecimal weightKg , BigDecimal skeletalMuscleKg , BigDecimal bodyFatPct) {
    }
}
