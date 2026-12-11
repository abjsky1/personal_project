package backend.body.model.vo;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import backend.body.model.dto.BodyCompForm;
import backend.body.model.dto.SheetAnswer;

// 결과지를 AI가 읽은 답을 확인 화면의 칸으로 바꾸고, 회원이 고친 칸을 센다 (JM-119, 영양 기준 자료 6.3)
// 칸의 범위와 자릿수는 여기서 고치지 않는다: 칸에 채운 뒤 직접 입력과 같은 검사(BodyCompForm.check)가 틀린 칸을 알려 준다
public final class SheetValues {

    // 확인 화면의 칸 (AI가 처음 읽은 값 ai_read와 고친 칸을 셀 때 이 이름으로 본다)
    public static final List<String> FIELDS = List.of("measuredDate" , "measuredTime" , "deviceModel" , "weightKg" , "skeletalMuscleKg" , "bodyFatKg" ,
            "bodyFatPct" , "fatFreeMassKg" , "bmrKcal" , "visceralFatLevel" , "waistCm" , "waistHipRatio" , "totalBodyWaterL" , "proteinKg" , "mineralKg" ,
            "bmi" , "inbodyScore" , "phaseAngleDeg");

    // 칸마다 소수 자리 (BodyCompForm.check와 같다. 0이면 정수 칸)
    private static final Map<String,Integer> SCALES = Map.ofEntries(Map.entry("weightKg" , 1) , Map.entry("skeletalMuscleKg" , 1) ,
            Map.entry("bodyFatKg" , 1) , Map.entry("bodyFatPct" , 1) , Map.entry("fatFreeMassKg" , 1) , Map.entry("bmrKcal" , 0) ,
            Map.entry("visceralFatLevel" , 0) , Map.entry("waistCm" , 1) , Map.entry("waistHipRatio" , 2) , Map.entry("totalBodyWaterL" , 2) ,
            Map.entry("proteinKg" , 2) , Map.entry("mineralKg" , 2) , Map.entry("bmi" , 1) , Map.entry("inbodyScore" , 0) , Map.entry("phaseAngleDeg" , 1));

    // 검사일시의 여러 모양: 2026-11-19 20:50, 2026.11.19. 20:50, 26.11.19 20:50, 2026-11-19T20:50, 2026-11-19
    // AI가 지시한 모양으로 바꾸지 않고 결과지의 글자대로 답할 때가 있다 (시험에서 신체변화의 "21.11.09 19:37").
    // 결과지는 날짜와 시각을 두 줄로 적어서 그 사이가 줄바꿈이나 탭일 수도 있다 (PR 전 검토)
    private static final Pattern WHEN = Pattern.compile(
            "(\\d{4}|\\d{2})\\s*[-./]\\s*(\\d{1,2})\\s*[-./]\\s*(\\d{1,2})\\.?(?:(?:\\s*T\\s*|\\s+)(\\d{1,2}):(\\d{2})(?::\\d{2})?)?");

    // 신체변화에서 받는 줄 수 (결과지에는 8줄까지 있다)
    public static final int MAX_HISTORY = 12;

    private static final LocalDate OLDEST_DAY = LocalDate.of(2000 , 1 , 1);

    private SheetValues(){
    }

    // 검사일과 시각 (시각이 없는 결과지면 time은 null)
    public record When(LocalDate date , LocalTime time) {

        public LocalDateTime at(){
            return date.atTime(time == null ? LocalTime.MIDNIGHT : time);
        }
    }

    // 신체변화의 지난 측정 한 줄 (값은 범위를 지난 것만. 범위 밖이면 그 값만 null)
    public record HistoryLine(LocalDateTime measuredAt , BigDecimal weightKg , BigDecimal skeletalMuscleKg , BigDecimal bodyFatPct) {
    }

    // 검사일시 글자를 읽는다. 날짜가 아니면 null. 두 자리 연도는 2000년대로 본다. 시각만 틀리면(24:00) 날짜는 살리고 시각만 비운다
    public static When whenOf(String text){
        if(text == null){
            return null;
        }
        Matcher matcher = WHEN.matcher(text.trim());
        if(!matcher.matches()){
            return null;
        }
        int year = Integer.parseInt(matcher.group(1));
        if(year < 100){
            year = 2000 + year;
        }
        LocalDate date;
        try{
            date = LocalDate.of(year , Integer.parseInt(matcher.group(2)) , Integer.parseInt(matcher.group(3)));
        }catch(DateTimeException e){
            return null;
        }
        LocalTime time = null;
        if(matcher.group(4) != null){
            try{
                time = LocalTime.of(Integer.parseInt(matcher.group(4)) , Integer.parseInt(matcher.group(5)));
            }catch(DateTimeException e){
                time = null;
            }
        }
        return new When(date , time);
    }

    // AI의 답을 확인 화면의 칸으로. 읽지 못한 칸은 빈칸 (검사일을 못 읽었으면 검사일도 비워서 회원이 넣게 한다)
    public static BodyCompForm formOf(SheetAnswer answer){
        BodyCompForm form = new BodyCompForm();
        When when = whenOf(answer.measuredAt());
        if(when != null){
            form.setMeasuredDate(when.date().toString());
            form.setMeasuredTime(when.time() == null ? null : when.time().toString());
        }
        form.setDeviceModel(deviceOf(answer.deviceModel()));
        form.setWeightKg(text(answer.weightKg() , "weightKg"));
        form.setSkeletalMuscleKg(text(answer.skeletalMuscleKg() , "skeletalMuscleKg"));
        form.setBodyFatKg(text(answer.bodyFatKg() , "bodyFatKg"));
        form.setBodyFatPct(text(answer.bodyFatPct() , "bodyFatPct"));
        form.setFatFreeMassKg(text(answer.fatFreeMassKg() , "fatFreeMassKg"));
        form.setBmrKcal(text(answer.bmrKcal() , "bmrKcal"));
        form.setVisceralFatLevel(text(answer.visceralFatLevel() , "visceralFatLevel"));
        form.setWaistCm(text(answer.waistCm() , "waistCm"));
        form.setWaistHipRatio(text(answer.waistHipRatio() , "waistHipRatio"));
        form.setTotalBodyWaterL(text(answer.totalBodyWaterL() , "totalBodyWaterL"));
        form.setProteinKg(text(answer.proteinKg() , "proteinKg"));
        form.setMineralKg(text(answer.mineralKg() , "mineralKg"));
        form.setBmi(text(answer.bmi() , "bmi"));
        form.setInbodyScore(text(answer.inbodyScore() , "inbodyScore"));
        form.setPhaseAngleDeg(text(answer.phaseAngleDeg() , "phaseAngleDeg"));
        return form;
    }

    // 칸의 이름과 글자 (값이 있는 칸만, FIELDS의 차례로). AI가 처음 읽은 값(ai_read)으로 저장한다
    public static Map<String,String> filled(BodyCompForm form){
        BeanWrapper wrapper = new BeanWrapperImpl(form);
        Map<String,String> filled = new LinkedHashMap<>();
        for(String field : FIELDS){
            if(wrapper.getPropertyValue(field) instanceof String text && !text.isBlank()){
                filled.put(field , text.trim());
            }
        }
        return filled;
    }

    // 회원이 고친 칸: AI가 처음 읽은 값과 저장하는 칸이 다른 것 (AI가 비운 칸을 채운 것, 읽은 칸을 비운 것도 고친 것이다)
    // 숫자는 값으로 견준다 (86.8과 86.80, 1,716과 1716은 같다)
    public static List<String> fixedFields(Map<String,String> aiRead , BodyCompForm form){
        Map<String,String> saved = filled(form);
        List<String> fixed = new ArrayList<>();
        for(String field : FIELDS){
            if(!same(aiRead.get(field) , saved.get(field))){
                fixed.add(field);
            }
        }
        return fixed;
    }

    // 신체변화의 줄 가운데 날짜를 읽은 것 (2000년부터 지금까지). 값은 직접 입력과 같은 범위만 받고, 세 값이 모두 없으면 뺀다
    // 같은 검사일시가 두 번 오면 앞의 것만
    public static List<HistoryLine> historyOf(SheetAnswer answer , LocalDateTime now){
        List<HistoryLine> lines = new ArrayList<>();
        if(answer.history() == null){
            return lines;
        }
        Set<LocalDateTime> seen = new LinkedHashSet<>();
        for(SheetAnswer.HistoryRow row : answer.history()){
            if(row == null || lines.size() >= MAX_HISTORY){
                continue;
            }
            When when = whenOf(row.measuredAt());
            if(when == null || when.date().isBefore(OLDEST_DAY) || when.at().isAfter(now) || !seen.add(when.at())){
                continue;
            }
            BigDecimal weight = inRange(row.weightKg() , "25" , "250" , 1);
            BigDecimal muscle = inRange(row.skeletalMuscleKg() , "5" , "80" , 1);
            BigDecimal fatPct = inRange(row.bodyFatPct() , "3" , "70" , 1);
            if(weight != null && muscle != null && muscle.compareTo(weight) >= 0){
                muscle = null;
            }
            if(weight == null && muscle == null && fatPct == null){
                continue;
            }
            lines.add(new HistoryLine(when.at() , weight , muscle , fatPct));
        }
        return lines;
    }

    // 지금 측정의 칸 가운데 AI가 값을 읽은 칸 수
    public static int readCount(SheetAnswer answer){
        return filled(formOf(answer)).size();
    }

    // 기종 이름: 대괄호를 빼고 30자까지 ("[InBody270S]" → "InBody270S")
    private static String deviceOf(String text){
        if(text == null){
            return null;
        }
        String device = text.replace("[" , "").replace("]" , "").trim();
        if(device.isEmpty()){
            return null;
        }
        return device.length() > 30 ? device.substring(0 , 30) : device;
    }

    // 숫자를 칸의 글자로. 뒤의 0 때문에 자리가 넘치면(86.80, 정수 칸의 71.0) 줄이고,
    // 정말 자리가 많은 값(1716.5)은 그대로 두어 칸의 검사가 알려 준다.
    // 정수 부분이 7자리를 넘거나 소수가 6자리를 넘는 값(1E+999999999 같은 지수)은 읽지 못한 칸으로 둔다:
    // 그대로 글자로 바꾸면 10억 자리의 글자를 만들다 서버 메모리가 모자란다 (PR 전 검토)
    static String text(BigDecimal value , String field){
        if(value == null || value.precision() - value.scale() > 7 || value.scale() > 6){
            return null;
        }
        int scale = SCALES.get(field);
        BigDecimal shown = value;
        if(shown.scale() > scale){
            BigDecimal stripped = value.stripTrailingZeros();
            if(stripped.scale() <= scale){
                shown = stripped.scale() < 0 ? stripped.setScale(0) : stripped;
            }
        }
        return shown.toPlainString();
    }

    private static BigDecimal inRange(BigDecimal value , String min , String max , int scale){
        if(value == null){
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if(stripped.scale() > scale || value.compareTo(new BigDecimal(min)) < 0 || value.compareTo(new BigDecimal(max)) > 0){
            return null;
        }
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    // 두 칸의 글자가 같은 값인지 (비었으면 null)
    private static boolean same(String a , String b){
        if(a == null || b == null){
            return a == null && b == null;
        }
        BigDecimal x = numberOf(a);
        BigDecimal y = numberOf(b);
        if(x != null && y != null){
            return x.compareTo(y) == 0;
        }
        return a.trim().equals(b.trim());
    }

    private static BigDecimal numberOf(String text){
        String plain = text.trim().replace("," , "");
        return plain.matches("\\d{1,6}(\\.\\d{1,4})?") ? new BigDecimal(plain) : null;
    }
}
