package backend.body.model.vo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.Goal;
import backend.body.model.entity.Sex;

// 2025 한국인 영양소 섭취기준 (보건복지부, 한국영양학회, 2025-12-31)의 성인 값과 필요추정량 식 (JM-116, 영양 기준 자료 2절, 3절)
// 값은 영양 기준 자료에 출처와 함께 있다. 값을 바꿀 때는 그 문서부터 고친다. 2030년에 개정되면 이 옆에 새 판을 더한다 (기획서 20.4)
public final class Kdri2025 {

    // 섭취기준의 권장량은 19세 이상 성인만 낸다 (기획서 20.1의 제외)
    public static final int ADULT_AGE = 19;

    // 연령 구간: 19 ~ 29, 30 ~ 49, 50 ~ 64, 65 ~ 74, 75세 이상 (시작 나이)
    private static final int[] BAND_START = {19, 30, 50, 65, 75};
    private static final String[] BAND_LABEL = {"19 ~ 29세", "30 ~ 49세", "50 ~ 64세", "65 ~ 74세", "75세 이상"};

    // 체위기준 (총론 표 3): 키 cm, 체중 kg
    static final double[] MALE_HEIGHT = {174.8, 173.4, 169.2, 166.5, 163.5};
    static final double[] FEMALE_HEIGHT = {161.5, 160.0, 156.7, 153.0, 146.9};
    static final double[] MALE_WEIGHT = {69.1, 68.0, 64.7, 62.7, 60.4};
    static final double[] FEMALE_WEIGHT = {55.9, 54.8, 52.5, 50.1, 46.2};

    // 요약표의 필요추정량 kcal/일 (ix쪽)과 단백질 권장섭취량 g/일 (x쪽)
    static final int[] MALE_KCAL = {2600, 2500, 2200, 2000, 1900};
    static final int[] FEMALE_KCAL = {2000, 1900, 1700, 1600, 1500};
    static final int[] MALE_PROTEIN = {65, 65, 60, 60, 60};
    static final int[] FEMALE_PROTEIN = {55, 50, 50, 50, 50};

    // 단백질 권장섭취량 체중 1 kg당 0.9125 g = 평균필요량 0.73 × (1 + 2 × 변이계수 0.125)
    static final double PROTEIN_PER_KG = 0.9125;

    // 이 칼로리 이하로 나오면 어떤 목표에서도 권장량을 내지 않는다 (의학적 감시가 필요한 초저열량식, 영양 기준 자료 5절의 막는 것, JM-117)
    // 바른 범위의 키와 몸무게로도 아주 작고 나이 든 몸이면 식이 800 kcal 아래로 나온다 (예: 여 120세, 100 cm, 25 kg, 비활동적 464 kcal)
    public static final int NO_TARGET_KCAL = 800;

    // 탄수화물 권장섭취량 (모든 성인)
    public static final int CARBS_MIN_G = 130;

    // 에너지적정비율 % (모든 성인, viii쪽)
    public static final int CARBS_FROM = 50;
    public static final int CARBS_TO = 65;
    public static final int PROTEIN_FROM = 10;
    public static final int PROTEIN_TO = 20;
    public static final int FAT_FROM = 15;
    public static final int FAT_TO = 30;

    private Kdri2025(){
    }

    // 나이 = 올해 - 출생 연도 (몸 정보는 출생 연도만 받는다, 기획서 20.9)
    public static int ageOf(int birthYear , LocalDate today){
        return today.getYear() - birthYear;
    }

    // 나이가 든 연령 구간의 번호 (0 ~ 4). 19세 미만은 부르지 않는다
    static int bandOf(int age){
        int band = 0;
        for(int i = 0; i < BAND_START.length; i++){
            if(age >= BAND_START[i]){
                band = i;
            }
        }
        return band;
    }

    // 필요추정량 식 (IOM 2005, 섭취기준이 2005년부터 쓴다). 나이 세, 키 cm, 체중 kg. 버리기 전의 값
    // 남: 662 - 9.53 × 나이 + PA × (15.91 × 체중 + 539.6 × 키 m)
    // 여: 354 - 6.91 × 나이 + PA × (9.36 × 체중 + 726 × 키 m)
    static double formula(Sex sex , int age , double heightCm , double weightKg , ActivityLevel level){
        double heightM = heightCm / 100;
        double factor = level.factorOf(sex);
        if(sex == Sex.MALE){
            return 662 - 9.53 * age + factor * (15.91 * weightKg + 539.6 * heightM);
        }
        return 354 - 6.91 * age + factor * (9.36 * weightKg + 726 * heightM);
    }

    // 섭취기준처럼 100 kcal 단위로 버린다 (2025년판, 최근 비만 유병률 증가를 고려. 기획서 20.13의 2번 권장안)
    static int floorTo100(double kcal){
        return (int) Math.floor(kcal / 100) * 100;
    }

    // 단계 1: 같은 성별, 같은 연령 구간의 표의 값 (기준 체위, 저활동적)
    static DailyTarget table(Sex sex , int age){
        int band = bandOf(age);
        boolean male = sex == Sex.MALE;
        return target(DailyTarget.Basis.TABLE , male ? MALE_KCAL[band] : FEMALE_KCAL[band] , male ? MALE_PROTEIN[band] : FEMALE_PROTEIN[band] ,
                BAND_LABEL[band] , sex , ActivityLevel.LOW_ACTIVE);
    }

    // 단계 2: 내 키, 몸무게, 활동 단계를 넣은 식. 단백질은 체중 × 0.9125 g (반올림)
    static DailyTarget formulaTarget(Sex sex , int age , BigDecimal heightCm , BigDecimal weightKg , ActivityLevel level){
        int kcal = floorTo100(formula(sex , age , heightCm.doubleValue() , weightKg.doubleValue() , level));
        int protein = weightKg.multiply(BigDecimal.valueOf(PROTEIN_PER_KG)).setScale(0 , RoundingMode.HALF_UP).intValue();
        return target(DailyTarget.Basis.FORMULA , kcal , protein , BAND_LABEL[bandOf(age)] , sex , level);
    }

    private static DailyTarget target(DailyTarget.Basis basis , int kcal , int protein , String band , Sex sex , ActivityLevel level){
        return new DailyTarget(basis , kcal , protein , CARBS_MIN_G , CARBS_FROM , CARBS_TO , PROTEIN_FROM , PROTEIN_TO , FAT_FROM , FAT_TO , band ,
                sex , level , Goal.MAINTAIN , kcal);
    }

    // 몸 정보로 권장량과 안내를 고른다 (기획서 20.3의 단계). 목표는 단계 2에서만 넣는다 (BMI와 체중 1 kg당 단백질에 키와 몸무게가 있어야 해서)
    // values: 몸 정보 (없으면 null) / today: 나이를 셀 날 (한국 날짜)
    public static MyTarget of(BodyValues values , LocalDate today){
        if(values == null){
            return new MyTarget(null , "몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요." , false);
        }
        if(values.sex() == null || values.birthYear() == null){
            return new MyTarget(null , "성별과 출생 연도를 넣으면 섭취기준 표의 권장량이 나와요." , true);
        }
        int age = ageOf(values.birthYear() , today);
        if(age < ADULT_AGE){
            return new MyTarget(null , "섭취기준의 권장량은 19세 이상 성인만 보여 드려요." , true);
        }
        if(values.heightCm() == null || values.weightKg() == null){
            boolean goal = values.goal() != null && values.goal() != Goal.MAINTAIN;
            String hint = goal ? "키와 몸무게를 넣으면 내 몸과 목표(" + values.goal().getLabel() + ")에 맞춰져요." : "키와 몸무게를 넣으면 내 몸에 맞춰져요.";
            return new MyTarget(table(values.sex() , age) , hint , true);
        }
        ActivityLevel level = ActivityLevel.of(values.workStyle() , values.exerciseBand());
        DailyTarget base = formulaTarget(values.sex() , age , values.heightCm() , values.weightKg() , level);
        if(base.kcal() <= NO_TARGET_KCAL){
            return new MyTarget(null , "식으로 구한 하루 칼로리가 800 kcal 이하로 나와 권장량을 내지 않아요. 키와 몸무게를 다시 확인해 주세요." , true);
        }
        GoalRule.Result withGoal = GoalRule.apply(base , values);
        return new MyTarget(withGoal.target() , null , true , withGoal.notes());
    }
}
