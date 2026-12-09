package backend.body.model.vo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import backend.body.model.dto.CompTarget;
import backend.body.model.dto.DailyTarget;
import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.CompSource;
import backend.body.model.entity.Goal;
import backend.body.model.entity.Sex;

// 체성분 기준 하루 칼로리 (JM-118, 영양 기준 자료 6절): 기초대사량 × PAL, 기초대사량은 결과지의 값이나 370 + 21.6 × 제지방량
class BodyCompRuleTest {

    @Test
    void 기준_자료의_예처럼_제지방량으로_기초대사량을_구해_PAL을_곱한다(){
        // 40세 남 68.0 kg 저활동적(PAL 1.5). 제지방량은 체중과 체지방률로 채운 값 (결과지처럼 소수 첫째 자리)
        // 20%: 54.4 kg → (370 + 21.6 × 54.4) × 1.5 = 2,317.56 → 2,318 / 30%: 47.6 kg → 2,097
        // 12%: 59.84 → 59.8 kg → 2,492.52 → 2,493 (제지방량을 버리지 않으면 2,494)
        assertThat(kcalOf("68.0" , "20.0")).isEqualTo(2318);
        assertThat(kcalOf("68.0" , "30.0")).isEqualTo(2097);
        assertThat(kcalOf("68.0" , "12.0")).isEqualTo(2493);
        CompTarget target = BodyCompRule.of(comp(null , "54.4") , maintain() , ActivityLevel.LOW_ACTIVE);
        assertThat(target.bmrKcal()).isEqualTo(1545);
        assertThat(target.bmrFromSheet()).isFalse();
        assertThat(target.pal()).isEqualByComparingTo("1.5");
        assertThat(target.measuredOn()).isEqualTo(LocalDate.of(2026 , 12 , 5));
        assertThat(target.reducedKcal()).isZero();
    }

    @Test
    void 결과지의_기초대사량이_있으면_그_값을_쓰고_활동_단계마다_PAL이_다르다(){
        // 제지방량(54.4)으로는 1,545지만 결과지의 1,600을 쓴다
        CompTarget sheet = BodyCompRule.of(comp(1600 , "54.4") , maintain() , ActivityLevel.LOW_ACTIVE);
        assertThat(sheet.kcal()).isEqualTo(2400);
        assertThat(sheet.bmrFromSheet()).isTrue();
        assertThat(BodyCompRule.of(comp(1600 , null) , maintain() , ActivityLevel.SEDENTARY).kcal()).isEqualTo(1920);
        assertThat(BodyCompRule.of(comp(1600 , null) , maintain() , ActivityLevel.ACTIVE).kcal()).isEqualTo(2800);
        assertThat(BodyCompRule.of(comp(1600 , null) , maintain() , ActivityLevel.VERY_ACTIVE).kcal()).isEqualTo(3520);
    }

    @Test
    void 감량이면_500_kcal을_덜고_1200_kcal_아래로는_줄이지_않는다(){
        CompTarget lose = BodyCompRule.of(comp(1600 , null) , lose() , ActivityLevel.LOW_ACTIVE);
        assertThat(lose.kcal()).isEqualTo(1900);
        assertThat(lose.baseKcal()).isEqualTo(2400);
        assertThat(lose.reducedKcal()).isEqualTo(500);
        // 1,100 × 1.2 = 1,320 → 1,200에서 멈춘다
        assertThat(BodyCompRule.of(comp(1100 , null) , lose() , ActivityLevel.SEDENTARY).kcal()).isEqualTo(1200);
        // 1,000 × 1.2 = 1,200: 이미 1,200 이하라 줄이지 않는다
        assertThat(BodyCompRule.of(comp(1000 , null) , lose() , ActivityLevel.SEDENTARY).reducedKcal()).isZero();
        // 섭취기준의 권장량이 감량을 막았으면(BMI 18.5 미만이면 goal이 건강 유지) 여기서도 줄이지 않는다
        assertThat(BodyCompRule.of(comp(1600 , null) , maintain() , ActivityLevel.LOW_ACTIVE).kcal()).isEqualTo(2400);
    }

    @Test
    void 하루_800_kcal_이하이거나_권장량이나_측정이_없으면_내지_않는다(){
        // 제지방량 10 kg: (370 + 216) × 1.2 = 703 kcal
        assertThat(BodyCompRule.of(comp(null , "10.0") , maintain() , ActivityLevel.SEDENTARY)).isNull();
        assertThat(BodyCompRule.of(comp(1600 , null) , null , ActivityLevel.LOW_ACTIVE)).isNull();
        assertThat(BodyCompRule.of(null , maintain() , ActivityLevel.LOW_ACTIVE)).isNull();
        assertThat(BodyCompRule.of(comp(null , null) , maintain() , ActivityLevel.LOW_ACTIVE)).isNull();
    }

    @Test
    void 먹은_칼로리의_퍼센트와_막대는_100에서_멈춘다(){
        CompTarget target = BodyCompRule.of(comp(1600 , null) , maintain() , ActivityLevel.LOW_ACTIVE);
        assertThat(target.percentOf(1200)).isEqualTo(50);
        assertThat(target.percentOf(3000)).isEqualTo(125);
        assertThat(target.barOf(3000)).isEqualTo(100);
    }

    // 체중과 체지방률만 넣은 측정의 체성분 기준 칼로리 (제지방량은 BodyCompCheck가 채운다)
    private static int kcalOf(String weight , String fatPct){
        BodyCompValues entered = new BodyCompValues(LocalDateTime.of(2026 , 12 , 5 , 0 , 0) , null , new BigDecimal(weight) , null , null , new BigDecimal(fatPct) , null ,
                null , null , null , null , null , null , null , null , null , null);
        BodyCompCheck.Result checked = BodyCompCheck.check(entered , null);
        BodyComposition comp = new BodyComposition(1L , CompSource.MANUAL);
        comp.change(checked.values() , checked.computed() , checked.flags());
        return BodyCompRule.of(comp , maintain() , ActivityLevel.LOW_ACTIVE).kcal();
    }

    private static BodyComposition comp(Integer bmr , String fatFree){
        BodyComposition comp = new BodyComposition(1L , CompSource.MANUAL);
        comp.change(new BodyCompValues(LocalDateTime.of(2026 , 12 , 5 , 9 , 30) , null , null , null , null , null , fatFree == null ? null : new BigDecimal(fatFree) ,
                bmr , null , null , null , null , null , null , null , null , null) , List.of() , List.of());
        return comp;
    }

    private static DailyTarget maintain(){
        return target(Goal.MAINTAIN , 2500);
    }

    private static DailyTarget lose(){
        return target(Goal.LOSE , 2000);
    }

    private static DailyTarget target(Goal goal , int kcal){
        return new DailyTarget(DailyTarget.Basis.FORMULA , kcal , 62 , 130 , 50 , 65 , 10 , 20 , 15 , 30 , "30 ~ 49세" , Sex.MALE , ActivityLevel.LOW_ACTIVE , goal ,
                2500);
    }
}
