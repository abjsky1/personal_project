package backend.body.model.dto;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;

import org.springframework.validation.BindingResult;

import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import lombok.Getter;
import lombok.Setter;

// 체성분 직접 입력 화면의 칸 (JM-118, 기획서 20.10의 9, 영양 기준 자료 6.1, 6.2)
// 검사일 말고는 모두 비워 둘 수 있다 (한 칸 이상). 숫자 칸도 글자로 받는다: 숫자가 아닌 값에 스프링의 영어 문구 대신 우리 문구를 달려고 (check에서 바꾼다)
// 값마다 범위(맞춰 보기 7번)를 벗어나면 저장하지 않는다. 범위는 우리 규칙이고 영양 기준 자료 6.2에 있다
// consent: 처음 넣을 때의 따로 받는 동의 / accept: 맞춰 보기에 걸린 칸을 확인하고 "이대로 저장"을 눌렀는지
@Getter
@Setter
public class BodyCompForm {

    // 넣기, 고치기, 지우기의 결과 문구 (웹 몸 화면의 체성분 칸 알림과 앱의 compNotice, JM-147에서 한곳으로 모았다)
    public static final String SAVED_NOTICE = "체성분 측정을 저장했어요.";
    public static final String CHANGED_NOTICE = "측정을 고쳤어요.";
    public static final String DELETED_NOTICE = "측정을 지웠어요.";
    public static final String NOTHING_TO_DELETE_NOTICE = "지울 측정이 없어요.";
    // 모두 지우기의 확인 칸에 표시하지 않았을 때 (웹은 체성분 칸의 알림, 앱은 그 칸 아래의 문구)
    public static final String CONFIRM_MESSAGE = "모두 지우려면 확인 칸에 표시해 주세요.";

    // 검사일은 2000년부터 (그 전의 결과지는 받지 않는다)
    static final LocalDate OLDEST_DAY = LocalDate.of(2000 , 1 , 1);
    private static final String DEVICE = "[A-Za-z0-9가-힣 ._()\\-]{1,30}";

    private String measuredDate;
    private String measuredTime;
    private String weightKg;
    private String skeletalMuscleKg;
    private String bodyFatKg;
    private String bodyFatPct;
    private String fatFreeMassKg;
    private String bmrKcal;
    private String visceralFatLevel;
    private String waistCm;
    private String waistHipRatio;
    private String totalBodyWaterL;
    private String proteinKg;
    private String mineralKg;
    private String bmi;
    private String inbodyScore;
    private String phaseAngleDeg;
    private String deviceModel;
    private boolean consent;
    private boolean accept;

    // 새 측정: 검사일은 오늘로 미리 채운다
    public static BodyCompForm empty(LocalDate today){
        BodyCompForm form = new BodyCompForm();
        form.measuredDate = today.toString();
        return form;
    }

    // 저장한 측정을 화면의 칸으로. 서버가 채운 칸은 비워 두고 화면이 "계산한 값"으로 보여 준다 (다시 저장하면 그때의 값으로 다시 채운다)
    public static BodyCompForm from(BodyComposition comp){
        BodyCompForm form = new BodyCompForm();
        BodyCompValues v = comp.values();
        form.measuredDate = v.measuredAt().toLocalDate().toString();
        LocalTime time = v.measuredAt().toLocalTime();
        form.measuredTime = time.equals(LocalTime.MIDNIGHT) ? null : String.format("%02d:%02d" , time.getHour() , time.getMinute());
        form.deviceModel = v.deviceModel();
        form.weightKg = text(v.weightKg());
        form.skeletalMuscleKg = text(v.skeletalMuscleKg());
        form.bodyFatKg = text(v.bodyFatKg());
        form.bodyFatPct = comp.computedList().contains("bodyFatPct") ? null : text(v.bodyFatPct());
        form.fatFreeMassKg = comp.computedList().contains("fatFreeMassKg") ? null : text(v.fatFreeMassKg());
        form.bmrKcal = v.bmrKcal() == null ? null : String.valueOf(v.bmrKcal());
        form.visceralFatLevel = v.visceralFatLevel() == null ? null : String.valueOf(v.visceralFatLevel());
        form.waistCm = text(v.waistCm());
        form.waistHipRatio = text(v.waistHipRatio());
        form.totalBodyWaterL = text(v.totalBodyWaterL());
        form.proteinKg = text(v.proteinKg());
        form.mineralKg = text(v.mineralKg());
        form.bmi = comp.computedList().contains("bmi") ? null : text(v.bmi());
        form.inbodyScore = v.inbodyScore() == null ? null : String.valueOf(v.inbodyScore());
        form.phaseAngleDeg = text(v.phaseAngleDeg());
        return form;
    }

    // 모두 지운 뒤의 문구 (지운 것이 없었으면 NOTHING_TO_DELETE_NOTICE)
    public static String deletedAllNotice(int deleted){
        return deleted > 0 ? "체성분 측정 " + deleted + "개를 모두 지웠어요." : NOTHING_TO_DELETE_NOTICE;
    }

    // 칸을 검사해 값으로 바꾼다. 틀린 칸에는 bindingResult로 문구를 단다 (틀린 칸이 있으면 돌려준 값은 쓰지 않는다)
    // now: 지금 (한국 시각). 검사일시가 이보다 뒤면 받지 않는다 (맞춰 보기 6번의 앞쪽)
    public BodyCompValues check(BindingResult result , LocalDateTime now){
        LocalDateTime measuredAt = measuredAt(result , now);
        BigDecimal weight = number(result , "weightKg" , weightKg , "체중은" , "kg" , "25" , "250" , 1);
        BigDecimal muscle = number(result , "skeletalMuscleKg" , skeletalMuscleKg , "골격근량은" , "kg" , "5" , "80" , 1);
        BigDecimal fatKg = number(result , "bodyFatKg" , bodyFatKg , "체지방량은" , "kg" , "0.5" , "180" , 1);
        BigDecimal fatPct = number(result , "bodyFatPct" , bodyFatPct , "체지방률은" , "%" , "3" , "70" , 1);
        BigDecimal fatFree = number(result , "fatFreeMassKg" , fatFreeMassKg , "제지방량은" , "kg" , "10" , "200" , 1);
        BigDecimal bmr = number(result , "bmrKcal" , bmrKcal , "기초대사량은" , "kcal" , "500" , "4000" , 0);
        BigDecimal visceral = number(result , "visceralFatLevel" , visceralFatLevel , "내장지방레벨은" , "" , "1" , "30" , 0);
        BigDecimal waist = number(result , "waistCm" , waistCm , "허리둘레는" , "cm" , "40" , "200" , 1);
        BigDecimal waistHip = number(result , "waistHipRatio" , waistHipRatio , "복부지방률은" , "" , "0.5" , "1.5" , 2);
        BigDecimal water = number(result , "totalBodyWaterL" , totalBodyWaterL , "체수분은" , "L" , "10" , "150" , 2);
        BigDecimal protein = number(result , "proteinKg" , proteinKg , "단백질은" , "kg" , "2" , "40" , 2);
        BigDecimal mineral = number(result , "mineralKg" , mineralKg , "무기질은" , "kg" , "0.5" , "15" , 2);
        BigDecimal bmiValue = number(result , "bmi" , bmi , "BMI는" , "" , "8" , "90" , 1);
        BigDecimal score = number(result , "inbodyScore" , inbodyScore , "인바디점수는" , "점" , "0" , "100" , 0);
        BigDecimal phase = number(result , "phaseAngleDeg" , phaseAngleDeg , "위상각은" , "°" , "1" , "15" , 1);

        String device = null;
        if(!blank(deviceModel)){
            device = deviceModel.trim();
            if(!device.matches(DEVICE)){
                result.rejectValue("deviceModel" , "invalid" , "기종은 30자 안의 글자, 숫자, 띄어쓰기, 점, 괄호, 하이픈으로 적어 주세요.");
                device = null;
            }
        }

        // 체중보다 큰 몸 속 무게는 없다 (범위를 지난 값끼리만 견준다)
        if(weight != null && fatKg != null && fatKg.compareTo(weight) >= 0){
            result.rejectValue("bodyFatKg" , "invalid" , "체지방량은 체중보다 작아야 해요.");
        }
        if(weight != null && fatFree != null && fatFree.compareTo(weight) > 0){
            result.rejectValue("fatFreeMassKg" , "invalid" , "제지방량은 체중보다 클 수 없어요.");
        }
        if(weight != null && muscle != null && muscle.compareTo(weight) >= 0){
            result.rejectValue("skeletalMuscleKg" , "invalid" , "골격근량은 체중보다 작아야 해요.");
        }

        BodyCompValues values = new BodyCompValues(measuredAt , device , weight , muscle , fatKg , fatPct , fatFree , intOf(bmr) , intOf(visceral) , waist , waistHip ,
                water , protein , mineral , bmiValue , intOf(score) , phase);
        if(!result.hasErrors() && values.isBlank()){
            result.reject("blank" , "검사일 말고 한 칸 이상 넣어 주세요.");
        }
        return values;
    }

    // 검사일(yyyy-MM-dd, 꼭 넣는다)과 시각(HH:mm, 비우면 그날 0시)
    private LocalDateTime measuredAt(BindingResult result , LocalDateTime now){
        LocalDate date = null;
        if(blank(measuredDate)){
            result.rejectValue("measuredDate" , "required" , "검사일을 넣어 주세요.");
        }
        else{
            try{
                date = LocalDate.parse(measuredDate.trim());
            }catch(DateTimeParseException e){
                date = null;
            }
            if(date == null || date.isBefore(OLDEST_DAY) || date.isAfter(now.toLocalDate())){
                result.rejectValue("measuredDate" , "invalid" , "검사일은 2000년 1월 1일부터 오늘까지로 넣어 주세요.");
                date = null;
            }
        }
        LocalTime time = LocalTime.MIDNIGHT;
        if(!blank(measuredTime)){
            String text = measuredTime.trim();
            // 브라우저의 시각 칸은 "09:30"을 보낸다. 초가 붙어 오면(일부 브라우저) 초는 버린다
            if(text.matches("\\d{2}:\\d{2}(:\\d{2})?")){
                try{
                    time = LocalTime.parse(text.substring(0 , 5));
                }catch(DateTimeParseException e){
                    time = null;
                }
            }
            else{
                time = null;
            }
            if(time == null){
                result.rejectValue("measuredTime" , "invalid" , "검사 시각은 09:30처럼 넣어 주세요.");
                return null;
            }
        }
        if(date == null){
            return null;
        }
        LocalDateTime at = date.atTime(time);
        if(at.isAfter(now)){
            result.rejectValue("measuredTime" , "future" , "검사 시각이 지금보다 뒤예요.");
            return null;
        }
        return at;
    }

    // 숫자 칸 하나: 소수 scale 자리까지의 숫자이고 범위 안이면 그 값. 아니면 문구를 달고 null (비웠으면 null)
    // 천 단위 쉼표(1,545)는 지우고 본다
    private static BigDecimal number(BindingResult result , String field , String text , String name , String unit , String min , String max , int scale){
        if(blank(text)){
            return null;
        }
        String plain = text.trim().replace("," , "");
        String pattern = scale == 0 ? "\\d{1,4}" : "\\d{1,4}(\\.\\d{1," + scale + "})?";
        BigDecimal value = plain.matches(pattern) ? new BigDecimal(plain) : null;
        if(value == null || value.compareTo(new BigDecimal(min)) < 0 || value.compareTo(new BigDecimal(max)) > 0){
            String digits = scale == 0 ? "정수로" : scale == 1 ? "소수 첫째 자리까지" : "소수 둘째 자리까지";
            // %와 °는 숫자에 붙여 쓴다 (3 ~ 70%), 다른 단위는 띄운다 (25 ~ 250 kg)
            String range = shown(min) + " ~ " + shown(max) + (unit.isEmpty() || "%".equals(unit) || "°".equals(unit) || "점".equals(unit) ? unit : " " + unit);
            result.rejectValue(field , "invalid" , name + " " + range + " 사이로, " + digits + " 적어 주세요.");
            return null;
        }
        return value;
    }

    // 범위의 숫자를 화면에 보일 모양으로 (4000 → 4,000)
    private static String shown(String number){
        return NumberFormat.getNumberInstance(Locale.KOREA).format(new BigDecimal(number));
    }

    private static Integer intOf(BigDecimal value){
        return value == null ? null : value.intValue();
    }

    private static String text(BigDecimal value){
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private static boolean blank(String text){
        return text == null || text.isBlank();
    }
}
