package backend.body.model.vo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import backend.body.model.dto.DailyTarget;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.Goal;

// 목표별 안내 (JM-117, 기획서 20.4, 영양 기준 자료 5절). 내 식으로 구한 유지 칼로리의 권장량(Kdri2025의 단계 2)에 목표를 넣는다
// 감량: 유지 칼로리 - 500 kcal (대한비만학회 지침의 "하루 500 ~ 1,000 kcal 덜" 가운데 아래쪽). 하루 1,200 kcal보다 낮게 내지 않는다 (중등도 절식)
// 근육 늘리기: 칼로리는 유지 칼로리 그대로 (근육을 위한 칼로리 잉여는 검증된 값이 없다), 단백질 1.6 g/kg (메타분석 Morton 2018)
// 막는 것 (우리 규칙): BMI 18.5 미만의 감량. 하루 800 kcal 이하의 값은 목표를 넣기 전에 Kdri2025가 막는다. 목표 체중은 내지 않는다
// 값을 바꿀 때는 영양 기준 자료 5절부터 고친다
public final class GoalRule {

    // 감량에서 덜 먹는 칼로리와 그 아래로 내지 않는 하루 칼로리
    static final int LOSE_KCAL = 500;
    static final int LOSE_FLOOR_KCAL = 1200;

    // 이보다 낮은 BMI에는 감량을 내지 않는다 (섭취기준이 건강한 체위로 쓴 BMI 구간의 아래 끝)
    static final BigDecimal LOW_BMI = new BigDecimal("18.5");

    // 근육 늘리기와 근력운동을 하는 감량의 단백질 (체중 1 kg당 g)
    static final BigDecimal SPORTS_PROTEIN_PER_KG = new BigDecimal("1.6");

    // 단백질이 하루 칼로리에서 차지할 수 있는 가장 큰 몫 (%). 섭취기준이 필요추정량 식의 바탕으로 쓴 IOM 2005의 성인 단백질 적정비율 10 ~ 35%의 위 끝
    // 이보다 크면 탄수화물 50%와 지방 15%(적정비율의 아래 끝)를 함께 지킬 수 없다 (50 + 15 + 35 = 100)
    static final int PROTEIN_MAX_PERCENT = 35;

    private GoalRule(){
    }

    // target: 목표를 넣은 권장량 / notes: 몸 화면에 보일 문구 (어떻게 넣었는지, 막았으면 그 까닭)
    public record Result(DailyTarget target , List<String> notes) {
    }

    // base: 목표를 넣기 전의 권장량 (단계 2, 키와 몸무게가 있다) / values: 몸 정보 (목표, 키, 몸무게, 근력운동)
    static Result apply(DailyTarget base , BodyValues values){
        Goal goal = values.goal() == null ? Goal.MAINTAIN : values.goal();
        List<String> notes = new ArrayList<>();
        if(goal == Goal.MAINTAIN){
            return new Result(base , notes);
        }

        boolean strength = Boolean.TRUE.equals(values.strengthTraining());
        int kcal = base.kcal();
        int protein = base.proteinG();
        // 단백질을 운동 영양 기준(1.6 g/kg)으로 잡았는지 (아니면 섭취기준의 권장섭취량)
        boolean sports = false;
        if(goal == Goal.LOSE){
            BigDecimal bmi = bmiOf(values.heightCm() , values.weightKg());
            if(bmi.compareTo(LOW_BMI) < 0){
                // 보이는 값은 소수 첫째 자리에서 버린다 (18.46을 18.5로 올려 "18.5보다 낮아서"와 어긋나지 않게)
                // 숫자는 괄호 안에 둔다 ("17.3로"처럼 숫자 뒤의 조사가 틀리지 않게)
                notes.add("BMI(" + bmi.setScale(1 , RoundingMode.DOWN).toPlainString() + ")가 18.5보다 낮아서 감량 칼로리를 내지 않고 건강 유지로 보여 드려요.");
                return new Result(base , notes);
            }
            if(base.kcal() <= LOSE_FLOOR_KCAL){
                notes.add("유지 칼로리가 " + comma(base.kcal()) + " kcal라 더 줄이지 않았어요. 하루 1,200 kcal 아래로는 줄이지 않아요.");
            }
            else{
                kcal = Math.max(base.kcal() - LOSE_KCAL , LOSE_FLOOR_KCAL);
                String floor = kcal == LOSE_FLOOR_KCAL ? " 하루 1,200 kcal 아래로는 줄이지 않아요." : "";
                notes.add("감량: 유지 칼로리 " + comma(base.kcal()) + " kcal에서 " + comma(base.kcal() - kcal) + " kcal 줄였어요." + floor);
            }
            notes.add("하루 500 kcal쯤 덜 먹으면 1주에 0.5 ~ 1.0 kg 줄어요. 6개월에 체중의 5 ~ 10%를 줄이는 것이 첫 목표예요. 몇 kg까지 빼라는 목표 체중은 내지 않아요.");
            if(strength){
                protein = sportsProtein(values.weightKg());
                sports = true;
                notes.add("근력운동을 주 2회 이상 해서, 근육을 지키도록 단백질은 몸무게 1 kg에 1.6 g이에요.");
            }
            else{
                notes.add("단백질은 섭취기준의 권장섭취량(몸무게 1 kg에 0.9125 g)이에요.");
            }
        }
        else{
            protein = sportsProtein(values.weightKg());
            sports = true;
            notes.add("근육 늘리기: 칼로리는 유지 칼로리 그대로예요. 근육을 위해 더 먹을 양은 검증된 값이 없어서, 체중이 몇 주째 그대로이거나 줄면 조금씩 늘려 보세요.");
            notes.add("단백질은 몸무게 1 kg에 1.6 g이에요. 운동하는 사람의 연구에서 이보다 더 먹어도 근육이 더 늘지 않았던 양이에요.");
            if(!strength){
                notes.add("근육은 근력운동과 함께 늘어요. 근력운동을 주 2회 이상 할 때 맞는 목표예요.");
            }
        }

        // 비율은 정수로 견준다: 단백질 g × 4 kcal × 100과 몫 % × 칼로리
        // 하루 칼로리의 35%를 넘는 단백질은 35%에서 멈춘다 (무거운 몸의 1.6 g/kg이나 줄인 칼로리의 권장섭취량)
        boolean capped = protein * 400L > (long) PROTEIN_MAX_PERCENT * kcal;
        if(capped){
            int max = (int) ((long) PROTEIN_MAX_PERCENT * kcal / 400);
            notes.add("단백질 " + protein + " g은 하루 칼로리의 35%를 넘어서 35%인 " + max + " g으로 잡았어요. 탄수화물과 지방을 적정비율 안에서 먹을 몫을 남겨요.");
            protein = max;
        }
        // 단백질이 칼로리의 20%(적정비율의 위 끝)를 넘으면, 내 기록이 목표만큼 먹은 날의 비율을 "높아요"라 하지 않게 위 끝을 그만큼 넓힌다
        int proteinTo = base.proteinTo();
        if(protein * 400L > (long) proteinTo * kcal){
            proteinTo = (int) ((protein * 400L + kcal - 1) / kcal);
        }
        // 35%에서 멈췄으면 위의 한 줄이 까닭을 말한다
        if(proteinTo > base.proteinTo() && !capped){
            notes.add(sports ? "단백질이 하루 칼로리의 " + proteinTo + "%까지예요. 섭취기준의 적정비율(20%)보다 높은 운동 영양 기준이에요."
                    : "칼로리를 줄여서 권장섭취량 " + protein + " g이 하루 칼로리의 " + proteinTo + "%까지 돼요. 권장섭취량만큼 먹은 날을 높다고 하지 않게 단백질 띠를 넓혔어요.");
        }
        return new Result(base.withGoal(goal , kcal , protein , proteinTo) , notes);
    }

    // BMI = 체중(kg) / 키(m)의 제곱. 18.5와 견줄 때 반올림한 값을 쓰면 18.46도 18.5가 되어 감량이 나가서, 소수 여섯째 자리까지 둔다
    static BigDecimal bmiOf(BigDecimal heightCm , BigDecimal weightKg){
        BigDecimal heightM = heightCm.divide(BigDecimal.valueOf(100));
        return weightKg.divide(heightM.multiply(heightM) , 6 , RoundingMode.HALF_UP);
    }

    // 체중 × 1.6 g, 반올림
    private static int sportsProtein(BigDecimal weightKg){
        return weightKg.multiply(SPORTS_PROTEIN_PER_KG).setScale(0 , RoundingMode.HALF_UP).intValue();
    }

    private static String comma(int value){
        return String.format("%,d" , value);
    }
}
