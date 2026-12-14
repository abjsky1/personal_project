package backend.body.model.dto;

import java.math.BigDecimal;

import org.springframework.validation.BindingResult;

import backend.body.model.entity.BodyValues;
import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Goal;
import backend.body.model.entity.Sex;
import backend.body.model.entity.WorkStyle;

// 몸 정보 화면의 칸 (JM-116, 기획서 20.10의 6). 모든 칸을 비워 둘 수 있다
// 숫자 칸도 글자로 받는다: 숫자가 아닌 값이 와도 스프링의 영어 문구 대신 우리 문구를 달 수 있게 (check에서 바꾼다)
// consent: 처음 저장할 때의 따로 받는 동의 (체크하지 않으면 보내지 않아 false)
public class BodyForm {

    // 키 100 ~ 230 cm, 몸무게 25 ~ 250 kg (기획서 20.9의 안), 소수 첫째 자리까지
    static final BigDecimal HEIGHT_MIN = new BigDecimal("100");
    static final BigDecimal HEIGHT_MAX = new BigDecimal("230");
    static final BigDecimal WEIGHT_MIN = new BigDecimal("25");
    static final BigDecimal WEIGHT_MAX = new BigDecimal("250");
    private static final String DECIMAL = "\\d{1,3}(\\.\\d)?";

    // 출생 연도는 만 14세 이상(가입 조건)부터 120년 전까지
    public static final int YOUNGEST_AGE = 14;
    public static final int OLDEST_AGE = 120;

    // 몸 화면의 문구: 웹(BodyController)과 앱(AppBodyApiController, JM-144)이 같이 쓴다
    // 모든 칸을 비우고 저장했을 때 (폼 전체의 문구. 웹은 폼 맨 위에, 앱 API는 FieldErrorResponse의 "form"으로)
    public static final String BLANK_MESSAGE = "한 칸 이상 넣어 주세요. 몸 정보를 모두 지우려면 아래의 \"몸 정보 지우기\"를 눌러 주세요.";
    // 처음 저장하는데 동의하지 않았을 때 (동의 칸의 문구)
    public static final String CONSENT_MESSAGE = "몸 정보를 저장하려면 동의가 필요해요.";
    // 저장과 지우기의 결과 (웹은 화면 맨 위의 알림, 앱은 답의 notice)
    public static final String SAVED_NOTICE = "몸 정보를 저장했어요.";
    public static final String DELETED_NOTICE = "몸 정보를 지웠어요.";
    public static final String NOTHING_TO_DELETE_NOTICE = "지울 몸 정보가 없어요.";

    private String sex;
    private String birthYear;
    private String heightCm;
    private String weightKg;
    private String workStyle;
    private String exerciseBand;
    private String strengthTraining;
    private String goal;
    private boolean consent;

    // 저장된 값을 화면의 칸으로 (몸 정보가 없으면 빈 칸)
    public static BodyForm from(BodyValues values){
        BodyForm form = new BodyForm();
        if(values == null){
            return form;
        }
        form.sex = values.sex() == null ? null : values.sex().name();
        form.birthYear = values.birthYear() == null ? null : String.valueOf(values.birthYear());
        form.heightCm = values.heightCm() == null ? null : values.heightCm().stripTrailingZeros().toPlainString();
        form.weightKg = values.weightKg() == null ? null : values.weightKg().stripTrailingZeros().toPlainString();
        form.workStyle = values.workStyle() == null ? null : values.workStyle().name();
        form.exerciseBand = values.exerciseBand() == null ? null : values.exerciseBand().name();
        form.strengthTraining = values.strengthTraining() == null ? null : values.strengthTraining() ? "YES" : "NO";
        form.goal = values.goal() == null ? null : values.goal().name();
        return form;
    }

    // 칸을 검사해 값으로 바꾼다. 틀린 칸에는 bindingResult로 문구를 단다 (틀린 칸이 있으면 돌려준 값은 쓰지 않는다)
    // thisYear: 출생 연도의 범위를 정할 올해 (한국 날짜)
    public BodyValues check(BindingResult result , int thisYear){
        Sex sexValue = null;
        if(!blank(sex)){
            sexValue = Sex.parse(sex.trim());
            if(sexValue == null){
                result.rejectValue("sex" , "invalid" , "성별을 다시 골라 주세요.");
            }
        }

        Integer year = null;
        if(!blank(birthYear)){
            int from = thisYear - OLDEST_AGE;
            int to = thisYear - YOUNGEST_AGE;
            String text = birthYear.trim();
            if(text.matches("\\d{4}") && Integer.parseInt(text) >= from && Integer.parseInt(text) <= to){
                year = Integer.parseInt(text);
            }
            else{
                result.rejectValue("birthYear" , "invalid" , "출생 연도는 " + from + " ~ " + to + " 사이의 네 자리 숫자로 적어 주세요.");
            }
        }

        BigDecimal height = decimal(heightCm , HEIGHT_MIN , HEIGHT_MAX);
        if(!blank(heightCm) && height == null){
            result.rejectValue("heightCm" , "invalid" , "키는 100 ~ 230 cm 사이로, 소수 첫째 자리까지 적어 주세요.");
        }
        BigDecimal weight = decimal(weightKg , WEIGHT_MIN , WEIGHT_MAX);
        if(!blank(weightKg) && weight == null){
            result.rejectValue("weightKg" , "invalid" , "몸무게는 25 ~ 250 kg 사이로, 소수 첫째 자리까지 적어 주세요.");
        }

        WorkStyle work = null;
        if(!blank(workStyle)){
            work = WorkStyle.parse(workStyle.trim());
            if(work == null){
                result.rejectValue("workStyle" , "invalid" , "하루를 어떻게 보내는지 다시 골라 주세요.");
            }
        }
        ExerciseBand exercise = null;
        if(!blank(exerciseBand)){
            exercise = ExerciseBand.parse(exerciseBand.trim());
            if(exercise == null){
                result.rejectValue("exerciseBand" , "invalid" , "운동 시간을 다시 골라 주세요.");
            }
        }
        Boolean strength = null;
        if(!blank(strengthTraining)){
            if("YES".equals(strengthTraining.trim())){
                strength = true;
            }
            else if("NO".equals(strengthTraining.trim())){
                strength = false;
            }
            else{
                result.rejectValue("strengthTraining" , "invalid" , "근력운동을 다시 골라 주세요.");
            }
        }
        Goal goalValue = null;
        if(!blank(goal)){
            goalValue = Goal.parse(goal.trim());
            if(goalValue == null){
                result.rejectValue("goal" , "invalid" , "목표를 다시 골라 주세요.");
            }
        }
        return new BodyValues(sexValue , year , height , weight , work , exercise , strength , goalValue);
    }

    // 소수 첫째 자리까지의 숫자이고 범위 안이면 그 값, 아니면 null
    private static BigDecimal decimal(String text , BigDecimal min , BigDecimal max){
        if(blank(text) || !text.trim().matches(DECIMAL)){
            return null;
        }
        BigDecimal value = new BigDecimal(text.trim());
        if(value.compareTo(min) < 0 || value.compareTo(max) > 0){
            return null;
        }
        return value;
    }

    private static boolean blank(String text){
        return text == null || text.isBlank();
    }

    public String getSex(){
        return sex;
    }

    public void setSex(String sex){
        this.sex = sex;
    }

    public String getBirthYear(){
        return birthYear;
    }

    public void setBirthYear(String birthYear){
        this.birthYear = birthYear;
    }

    public String getHeightCm(){
        return heightCm;
    }

    public void setHeightCm(String heightCm){
        this.heightCm = heightCm;
    }

    public String getWeightKg(){
        return weightKg;
    }

    public void setWeightKg(String weightKg){
        this.weightKg = weightKg;
    }

    public String getWorkStyle(){
        return workStyle;
    }

    public void setWorkStyle(String workStyle){
        this.workStyle = workStyle;
    }

    public String getExerciseBand(){
        return exerciseBand;
    }

    public void setExerciseBand(String exerciseBand){
        this.exerciseBand = exerciseBand;
    }

    public String getStrengthTraining(){
        return strengthTraining;
    }

    public void setStrengthTraining(String strengthTraining){
        this.strengthTraining = strengthTraining;
    }

    public String getGoal(){
        return goal;
    }

    public void setGoal(String goal){
        this.goal = goal;
    }

    public boolean isConsent(){
        return consent;
    }

    public void setConsent(boolean consent){
        this.consent = consent;
    }
}
