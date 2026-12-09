package backend.body.model.vo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Goal;
import backend.body.model.entity.Sex;
import backend.body.model.entity.WorkStyle;

// 목표별 안내와 막는 규칙 (JM-117, 기획서 20.4의 시험, 영양 기준 자료 5절)
// 기준 몸: 2026년에 40세 남 173.4 cm 68.0 kg 저활동적 → 유지 칼로리 2,500 kcal, 단백질 62 g (Kdri2025Test와 같다)
class GoalRuleTest {

    private static final LocalDate TODAY = LocalDate.of(2026 , 12 , 9);

    @Test
    void 건강_유지와_고르지_않은_목표는_섭취기준의_값_그대로다(){
        for(Goal goal : new Goal[] {null, Goal.MAINTAIN}){
            MyTarget target = Kdri2025.of(man(goal , null) , TODAY);
            assertThat(target.target().kcal()).isEqualTo(2500);
            assertThat(target.target().baseKcal()).isEqualTo(2500);
            assertThat(target.target().proteinG()).isEqualTo(62);
            assertThat(target.target().proteinTo()).isEqualTo(20);
            assertThat(target.target().goal()).isEqualTo(Goal.MAINTAIN);
            assertThat(target.target().kcalName()).isEqualTo("권장");
            assertThat(target.goalNotes()).isEmpty();
        }
    }

    @Test
    void 감량은_유지_칼로리에서_500_kcal을_덜고_목표_체중은_내지_않는다(){
        MyTarget lose = Kdri2025.of(man(Goal.LOSE , null) , TODAY);
        assertThat(lose.target().kcal()).isEqualTo(2000);
        assertThat(lose.target().baseKcal()).isEqualTo(2500);
        assertThat(lose.target().goal()).isEqualTo(Goal.LOSE);
        assertThat(lose.target().kcalName()).isEqualTo("감량 목표");
        // 근력운동을 하지 않으면 단백질은 섭취기준의 권장섭취량 그대로
        assertThat(lose.target().proteinG()).isEqualTo(62);
        assertThat(lose.goalNotes()).anyMatch(note -> note.contains("2,500 kcal에서 500 kcal 줄였어요"));
        assertThat(lose.goalNotes()).anyMatch(note -> note.contains("1주에 0.5 ~ 1.0 kg") && note.contains("목표 체중은 내지 않아요"));
        assertThat(lose.goalNotes()).anyMatch(note -> note.contains("0.9125 g"));

        // 근력운동을 주 2회 이상 하면 근육을 지키도록 1.6 g/kg: 68.0 × 1.6 = 108.8 → 109 g
        // 109 g × 4 = 436 kcal는 2,000 kcal의 21.8%라, 적정비율의 위 끝을 22%로 넓히고 그렇다고 적는다
        MyTarget strong = Kdri2025.of(man(Goal.LOSE , true) , TODAY);
        assertThat(strong.target().proteinG()).isEqualTo(109);
        assertThat(strong.target().proteinTo()).isEqualTo(22);
        assertThat(strong.target().proteinFrom()).isEqualTo(10);
        assertThat(strong.goalNotes()).anyMatch(note -> note.contains("1 kg에 1.6 g"));
        assertThat(strong.goalNotes()).anyMatch(note -> note.contains("22%까지") && note.contains("운동 영양 기준"));
    }

    @Test
    void 감량은_하루_1200_kcal_아래로_줄이지_않는다(){
        // 2026년에 80세 여 150 cm 45 kg 비활동적: 354 - 6.91 × 80 + 1.0 × (9.36 × 45 + 726 × 1.5) = 1,311 → 1,300
        // 500을 덜면 800이지만 1,200에서 멈춘다 (100 kcal만 줄인다)
        MyTarget floor = Kdri2025.of(woman(1946 , "150" , "45" , Goal.LOSE , null) , TODAY);
        assertThat(floor.target().baseKcal()).isEqualTo(1300);
        assertThat(floor.target().kcal()).isEqualTo(1200);
        assertThat(floor.goalNotes()).anyMatch(note -> note.contains("100 kcal 줄였어요") && note.contains("1,200 kcal 아래로는"));
        // 근력운동까지 하면 45 × 1.6 = 72 g, 72 × 4 = 288 kcal는 1,200 kcal의 24%
        assertThat(Kdri2025.of(woman(1946 , "150" , "45" , Goal.LOSE , true) , TODAY).target().proteinTo()).isEqualTo(24);

        // 유지 칼로리가 1,200 이하면 더 줄이지 않는다: 90세 여 145 cm 40 kg 비활동적 1,159 → 1,100
        MyTarget low = Kdri2025.of(woman(1936 , "145" , "40" , Goal.LOSE , null) , TODAY);
        assertThat(low.target().kcal()).isEqualTo(1100);
        assertThat(low.target().kcalName()).isEqualTo("권장");
        assertThat(low.goalNotes()).anyMatch(note -> note.contains("1,100 kcal라 더 줄이지 않았어요"));
    }

    @Test
    void BMI가_18점5보다_낮으면_감량을_내지_않는다(){
        // 173.4 cm 55.0 kg은 BMI 18.29: 감량 칼로리 대신 건강 유지, 보이는 BMI는 버려서 18.2
        MyTarget thin = Kdri2025.of(man("173.4" , "55.0" , Goal.LOSE , true) , TODAY);
        assertThat(thin.target().goal()).isEqualTo(Goal.MAINTAIN);
        assertThat(thin.target().kcal()).isEqualTo(thin.target().baseKcal());
        assertThat(thin.target().proteinG()).isEqualTo(50);
        assertThat(thin.goalNotes()).containsExactly("BMI(18.2)가 18.5보다 낮아서 감량 칼로리를 내지 않고 건강 유지로 보여 드려요.");

        // 경계: 170 cm 53.4 kg은 18.477이라 막고(반올림한 18.5로 견주지 않는다), 53.5 kg은 18.512라 줄인다
        MyTarget edge = Kdri2025.of(man("170" , "53.4" , Goal.LOSE , null) , TODAY);
        assertThat(edge.target().goal()).isEqualTo(Goal.MAINTAIN);
        assertThat(edge.goalNotes()).containsExactly("BMI(18.4)가 18.5보다 낮아서 감량 칼로리를 내지 않고 건강 유지로 보여 드려요.");
        // "17.3로"처럼 숫자 뒤의 조사가 틀리지 않게 숫자는 괄호 안에 (170 cm 50.0 kg은 17.30)
        assertThat(Kdri2025.of(man("170" , "50.0" , Goal.LOSE , null) , TODAY).goalNotes()).containsExactly(
                "BMI(17.3)가 18.5보다 낮아서 감량 칼로리를 내지 않고 건강 유지로 보여 드려요.");
        MyTarget over = Kdri2025.of(man("170" , "53.5" , Goal.LOSE , null) , TODAY);
        assertThat(over.target().goal()).isEqualTo(Goal.LOSE);
        assertThat(over.target().kcal()).isEqualTo(over.target().baseKcal() - 500);
        assertThat(GoalRule.bmiOf(new BigDecimal("170") , new BigDecimal("53.4"))).isEqualByComparingTo("18.477509");

        // 근육 늘리기는 마른 몸에도 낸다 (칼로리를 줄이지 않아서)
        assertThat(Kdri2025.of(man("173.4" , "55.0" , Goal.MUSCLE , true) , TODAY).target().goal()).isEqualTo(Goal.MUSCLE);
    }

    @Test
    void 칼로리를_줄여_권장섭취량이_20퍼센트를_넘으면_운동_영양_기준이라고_하지_않는다(){
        // 2026년에 40세 여 160 cm 80 kg 비활동적: 1,988 → 1,900, 감량 1,400 kcal. 단백질은 권장섭취량 80 × 0.9125 = 73 g
        // 73 × 4 = 292 kcal는 1,400 kcal의 20.9%: 띠는 21%까지 넓히지만, 운동 영양 기준이 아니라 줄인 칼로리 때문이라고 적는다
        MyTarget lose = Kdri2025.of(woman(1986 , "160" , "80" , Goal.LOSE , false) , TODAY);
        assertThat(lose.target().kcal()).isEqualTo(1400);
        assertThat(lose.target().proteinG()).isEqualTo(73);
        assertThat(lose.target().proteinTo()).isEqualTo(21);
        assertThat(lose.goalNotes()).noneMatch(note -> note.contains("운동 영양 기준"));
        assertThat(lose.goalNotes()).anyMatch(note -> note.contains("21%까지") && note.contains("칼로리를 줄여서"));
    }

    @Test
    void 운동_영양_기준의_단백질은_하루_칼로리의_35퍼센트까지만(){
        // 같은 여자가 근력운동을 하면 80 × 1.6 = 128 g, 1,400 kcal의 36.6%라 탄수화물 50%와 지방 15%를 함께 지킬 수 없다
        // 섭취기준이 바탕으로 쓴 IOM 2005의 단백질 적정비율 위 끝 35%에서 멈춘다: 1,400 × 0.35 / 4 = 122.5 → 122 g, 띠 35%
        MyTarget capped = Kdri2025.of(woman(1986 , "160" , "80" , Goal.LOSE , true) , TODAY);
        assertThat(capped.target().proteinG()).isEqualTo(122);
        assertThat(capped.target().proteinTo()).isEqualTo(35);
        assertThat(capped.target().carbsFrom() + capped.target().fatFrom() + capped.target().proteinTo()).isLessThanOrEqualTo(100);
        assertThat(capped.goalNotes()).anyMatch(note -> note.contains("35%") && note.contains("122 g"));
        // 폼이 받는 가장 무거운 몸(250 kg)도 35%를 넘지 않는다
        DailyTarget heaviest = Kdri2025.of(woman(1986 , "160" , "250" , Goal.MUSCLE , true) , TODAY).target();
        assertThat(heaviest.proteinTo()).isEqualTo(35);
        assertThat(heaviest.proteinG() * 400L).isLessThanOrEqualTo(35L * heaviest.kcal());
    }

    @Test
    void 근육_늘리기는_칼로리를_그대로_두고_단백질을_1점6_g_kg으로(){
        MyTarget muscle = Kdri2025.of(man(Goal.MUSCLE , true) , TODAY);
        assertThat(muscle.target().kcal()).isEqualTo(2500);
        assertThat(muscle.target().kcalName()).isEqualTo("권장");
        assertThat(muscle.target().proteinG()).isEqualTo(109);
        // 109 × 4 = 436 kcal는 2,500 kcal의 17.4%라 적정비율 안 (위 끝을 넓히지 않는다)
        assertThat(muscle.target().proteinTo()).isEqualTo(20);
        assertThat(muscle.goalNotes()).hasSize(2);
        assertThat(muscle.goalNotes().get(0)).contains("유지 칼로리 그대로");

        // 근력운동을 하지 않으면 함께 하라는 한 줄을 더한다
        MyTarget noStrength = Kdri2025.of(man(Goal.MUSCLE , false) , TODAY);
        assertThat(noStrength.target().proteinG()).isEqualTo(109);
        assertThat(noStrength.goalNotes()).hasSize(3).last().asString().contains("근력운동과 함께");
    }

    @Test
    void 하루_800_kcal_이하로_나오면_어떤_목표에서도_권장량을_내지_않는다(){
        // 2026년에 120세 여 100 cm 25 kg 비활동적: 354 - 6.91 × 120 + 1.0 × (9.36 × 25 + 726 × 1.0) = 485 → 400
        for(Goal goal : Goal.values()){
            MyTarget tiny = Kdri2025.of(woman(1906 , "100" , "25" , goal , null) , TODAY);
            assertThat(tiny.target()).as("%s" , goal).isNull();
            assertThat(tiny.hint()).contains("800 kcal 이하");
        }
    }

    @Test
    void 키와_몸무게가_없으면_목표를_넣지_않고_넣으라고_알려_준다(){
        // 단계 1 (표의 값): BMI와 체중 1 kg당 단백질을 구할 수 없어서 목표를 넣지 않는다
        BodyValues table = new BodyValues(Sex.FEMALE , 1986 , null , null , null , null , null , Goal.LOSE);
        MyTarget target = Kdri2025.of(table , TODAY);
        assertThat(target.target().basis()).isEqualTo(DailyTarget.Basis.TABLE);
        assertThat(target.target().kcal()).isEqualTo(1900);
        assertThat(target.target().goal()).isEqualTo(Goal.MAINTAIN);
        assertThat(target.hint()).isEqualTo("키와 몸무게를 넣으면 내 몸과 목표(감량)에 맞춰져요.");
        assertThat(target.goalNotes()).isEmpty();
        // 19세 미만은 목표를 골라도 권장량이 없다
        assertThat(Kdri2025.of(man(2008 , "175" , "65" , Goal.MUSCLE) , TODAY).target()).isNull();
    }

    private static BodyValues man(Goal goal , Boolean strength){
        return new BodyValues(Sex.MALE , 1986 , new BigDecimal("173.4") , new BigDecimal("68.0") , null , null , strength , goal);
    }

    private static BodyValues man(String heightCm , String weightKg , Goal goal , Boolean strength){
        return new BodyValues(Sex.MALE , 1986 , new BigDecimal(heightCm) , new BigDecimal(weightKg) , null , null , strength , goal);
    }

    private static BodyValues man(int birthYear , String heightCm , String weightKg , Goal goal){
        return new BodyValues(Sex.MALE , birthYear , new BigDecimal(heightCm) , new BigDecimal(weightKg) , null , null , null , goal);
    }

    // 비활동적 (하루 대부분 앉아서, 운동 거의 안 함)
    private static BodyValues woman(int birthYear , String heightCm , String weightKg , Goal goal , Boolean strength){
        return new BodyValues(Sex.FEMALE , birthYear , new BigDecimal(heightCm) , new BigDecimal(weightKg) , WorkStyle.SITTING , ExerciseBand.NONE ,
                strength , goal);
    }
}
