package backend.body.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalTime;

import backend.body.model.entity.BodyComposition;

// 몸 화면의 체성분 측정 목록의 한 줄 (JM-118, 기획서 20.10의 7): 검사일, 체중, 골격근량, 체지방률, 기종, 넣은 방법
// 비운 값은 null (화면은 "-"). flagged: 맞춰 보기에 걸린 채로 저장했는지
public record CompRow(
        Long id ,
        String day ,
        String time ,
        String weight ,
        String muscle ,
        String fatPct ,
        String device ,
        String source ,
        boolean flagged) {

    public static CompRow of(BodyComposition comp , int thisYear){
        LocalTime at = comp.getMeasuredAt().toLocalTime();
        String time = at.equals(LocalTime.MIDNIGHT) ? null : String.format("%02d:%02d" , at.getHour() , at.getMinute());
        return new CompRow(comp.getId() , CompChart.dayLabel(comp.getMeasuredAt().toLocalDate() , thisYear) , time , text(comp.getWeightKg()) ,
                text(comp.getSkeletalMuscleKg()) , text(comp.getBodyFatPct()) , comp.getDeviceModel() , comp.getSource().getLabel() , comp.getCheckFlags() != null);
    }

    private static String text(BigDecimal value){
        return value == null ? null : value.setScale(1 , RoundingMode.HALF_UP).toPlainString();
    }
}
