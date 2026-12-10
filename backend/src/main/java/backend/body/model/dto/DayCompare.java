package backend.body.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import backend.post.model.dto.MyDay;

// 내 기록의 하루를 권장량과 견준 것 (JM-116, 기획서 20.10의 5, 영양 기준 자료 8절의 안내 문구)
// 화면 맨 위의 칼로리 막대(먹은 값 / 목표, %)와 탄단지 줄 셋(권장 범위는 띠, 먹은 비율은 점), 안내 문구 한두 줄
//
// counted: 더한 글이 있는지 (없으면 화면은 목표만 보이고 견주지 않는다: 기록이 없는 날을 "적어요"라고 하지 않게)
// eatenKcal, targetKcal, kcalPercent: 먹은 칼로리, 목표, 목표의 몇 % / kcalBar: 막대의 너비 (0 ~ 100)
// kcalStatus: 지난 날의 한 마디 (적어요, 알맞아요, 많아요). 오늘은 하루가 끝나지 않아서 null
// kcalLine: 오늘의 한 줄 ("목표까지 1,250 kcal 남았어요"). 지난 날은 null
// macros: 탄수화물, 단백질, 지방 / lackLine: 오늘 지금까지 모자란 것 하나 ("단백질이 지금까지 38 g, 권장 62 g까지 24 g 남았어요")
// 앱의 내 기록(AppMyDay, JM-140)이 이 record를 그대로 JSON으로 보낸다: 칸 이름을 바꾸면 앱도 함께 바꿔야 한다 (AppMyApiTest가 이름을 본다)
public record DayCompare(
        boolean counted ,
        int eatenKcal ,
        int targetKcal ,
        int kcalPercent ,
        int kcalBar ,
        String kcalStatus ,
        String kcalLine ,
        List<MacroRow> macros ,
        String lackLine) {

    // 칼로리가 목표의 90% 미만이면 적어요, 110% 넘으면 많아요 (출처가 없는 우리 규칙, 베타 사용자의 반응을 보고 고친다)
    static final int LOW_PERCENT = 90;
    static final int HIGH_PERCENT = 110;

    // 탄단지 줄 하나
    // name: "탄수화물" / grams: 먹은 g / percent: 에너지 비율 % / from ~ to: 에너지적정비율의 띠 / dot: 점의 자리 (0 ~ 100)
    // status: 지난 날의 비율 한 마디 (낮아요, 알맞아요, 높아요). 오늘은 null
    // gramTarget: 권장 g ("62 g 이상"). 지방은 g 권장량이 없어서 null
    // lacking: 지난 날에 권장 g보다 적게 먹었는지 ("부족해요")
    public record MacroRow(String name , int grams , int percent , int from , int to , int dot , String status , String gramTarget , boolean lacking) {
    }

    public static DayCompare of(MyDay day , DailyTarget target){
        boolean counted = day.countedCount() > 0;
        // 끝난 날: 먹은 날로 치는 오늘보다 앞선 날 (MyDay는 그런 날에만 다음 날을 둔다)
        // 새벽 5시 전에 달력의 오늘을 열면 오늘(어제)보다 뒤라서, 아직 끝나지 않은 날로 본다
        boolean ended = day.nextDay() != null;
        int eaten = rounded(day.totalKcal());
        int percent = target.kcal() == 0 ? 0 : (int) Math.round(eaten * 100.0 / target.kcal());

        String kcalStatus = null;
        String kcalLine = null;
        if(counted && ended){
            // 반올림한 %가 아니라 값 그대로 견준다 (1,790 / 2,000은 89.5%라 "적어요")
            long scaled = eaten * 100L;
            kcalStatus = scaled < (long) LOW_PERCENT * target.kcal() ? "적어요" : scaled > (long) HIGH_PERCENT * target.kcal() ? "많아요" : "알맞아요";
        }
        if(!ended){
            int left = target.kcal() - eaten;
            kcalLine = left >= 0 ? "목표까지 " + comma(left) + " kcal 남았어요" : "목표보다 " + comma(-left) + " kcal 더 먹었어요";
        }

        int carbs = rounded(day.carbsG());
        int protein = rounded(day.proteinG());
        int fat = rounded(day.fatG());
        boolean judge = counted && ended;
        List<MacroRow> macros = List.of(
                row("탄수화물" , carbs , day.carbsPercent() , target.carbsFrom() , target.carbsTo() , judge , target.carbsMinG()) ,
                row("단백질" , protein , day.proteinPercent() , target.proteinFrom() , target.proteinTo() , judge , target.proteinG()) ,
                row("지방" , fat , day.fatPercent() , target.fatFrom() , target.fatTo() , judge , null));

        // 오늘 지금까지 모자란 것 하나만: 권장 g에 견준 몫이 더 작은 쪽 (끼니마다 나눈 목표는 출처가 없어서 내지 않는다)
        String lackLine = null;
        if(!ended && counted){
            double proteinShare = protein / (double) target.proteinG();
            double carbsShare = carbs / (double) target.carbsMinG();
            if(proteinShare < 1 && proteinShare <= carbsShare){
                lackLine = lack("단백질이" , protein , target.proteinG());
            }
            else if(carbsShare < 1){
                lackLine = lack("탄수화물이" , carbs , target.carbsMinG());
            }
        }
        return new DayCompare(counted , eaten , target.kcal() , percent , Math.min(percent , 100) , kcalStatus , kcalLine , macros , lackLine);
    }

    private static MacroRow row(String name , int grams , int percent , int from , int to , boolean judge , Integer minGrams){
        String status = null;
        if(judge){
            status = percent < from ? "낮아요" : percent > to ? "높아요" : "알맞아요";
            // 권장 g까지만 먹었으면 비율이 띠를 넘어도 높다고 하지 않는다 (JM-117)
            // 칼로리를 목표보다 덜 먹은 날은 목표만큼 먹은 단백질도 비율이 올라간다 (2,000 kcal 목표의 109 g을 1,900 kcal에 먹으면 23%)
            if(percent > to && minGrams != null && grams <= minGrams){
                status = "알맞아요";
            }
        }
        String gramTarget = minGrams == null ? null : minGrams + " g 이상";
        boolean lacking = judge && minGrams != null && grams < minGrams;
        return new MacroRow(name , grams , percent , from , to , Math.max(0 , Math.min(percent , 100)) , status , gramTarget , lacking);
    }

    private static String lack(String subject , int grams , int target){
        return subject + " 지금까지 " + grams + " g, 권장 " + target + " g까지 " + (target - grams) + " g 남았어요";
    }

    // 화면의 fmt:formatNumber와 같은 반올림 (HALF_EVEN, 0.5는 짝수 쪽). 끼니별 칼로리와 피드 맨 위 한 줄의 숫자와 어긋나지 않게
    private static int rounded(BigDecimal value){
        return value == null ? 0 : value.setScale(0 , RoundingMode.HALF_EVEN).intValue();
    }

    private static String comma(int value){
        return String.format("%,d" , value);
    }
}
