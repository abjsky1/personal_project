package backend.body.model.vo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import backend.body.model.entity.BodyCompValues;

// 체성분 맞춰 보기와 계산한 칸 (JM-118, 영양 기준 자료 6.2)
// 기준 결과지 (서로 맞물리게 만든 값): 키 173.4 cm, 체중 68.0, 체수분 39.9, 단백질 10.7, 무기질 3.77, 체지방량 13.6 kg (합 67.97),
// 제지방량 54.4 kg (68.0 - 13.6), 체지방률 20.0% (13.6 ÷ 68.0), BMI 22.6 (68.0 ÷ 1.734²), 기초대사량 1,545 kcal (370 + 21.6 × 54.4 = 1,545.04)
class BodyCompCheckTest {

    private static final BigDecimal HEIGHT = new BigDecimal("173.4");

    @Test
    void 맞물린_결과지는_어긋난_칸이_없고_채울_칸도_없다(){
        BodyCompCheck.Result result = BodyCompCheck.check(sheet("39.9" , "54.4" , "20.0" , "22.6" , 1545) , HEIGHT);
        assertThat(result.mismatches()).isEmpty();
        assertThat(result.computed()).isEmpty();
        assertThat(result.flags()).isEmpty();
    }

    @Test
    void 비운_제지방량과_체지방률과_BMI를_계산해_채운다(){
        BodyCompCheck.Result result = BodyCompCheck.check(values("68.0" , "13.6" , null , null , null , null) , HEIGHT);
        assertThat(result.values().fatFreeMassKg()).isEqualByComparingTo("54.4");
        assertThat(result.values().bodyFatPct()).isEqualByComparingTo("20.0");
        assertThat(result.values().bmi()).isEqualByComparingTo("22.6");
        assertThat(result.computed()).containsExactly("fatFreeMassKg" , "bodyFatPct" , "bmi");
        assertThat(result.isComputed("bmi")).isTrue();
        assertThat(result.computedValue("fatFreeMassKg")).isEqualTo("54.4");
        // 채운 값으로 맞춰 봐도 어긋나지 않는다
        assertThat(result.mismatches()).isEmpty();
    }

    @Test
    void 체지방량이_없으면_체지방률로_제지방량을_채우고_키가_없으면_BMI는_비워_둔다(){
        // 68.0 × (1 - 0.12) = 59.84 → 결과지처럼 소수 첫째 자리 59.8
        BodyCompCheck.Result result = BodyCompCheck.check(values("68.0" , null , "12.0" , null , null , null) , null);
        assertThat(result.values().fatFreeMassKg()).isEqualByComparingTo("59.8");
        assertThat(result.values().bmi()).isNull();
        assertThat(result.computed()).containsExactly("fatFreeMassKg");
    }

    @Test
    void 넣은_칸은_계산한_값으로_바꾸지_않는다(){
        BodyCompCheck.Result result = BodyCompCheck.check(values("68.0" , "13.6" , "20.0" , "54.4" , null , null) , null);
        assertThat(result.computed()).isEmpty();
    }

    @Test
    void 어긋난_검사마다_번호와_노랗게_할_칸을_낸다(){
        // 1. 체수분을 40.5로 잘못 넣으면 합이 68.57 kg
        BodyCompCheck.Result sum = BodyCompCheck.check(sheet("40.5" , "54.4" , "20.0" , "22.6" , 1545) , HEIGHT);
        assertThat(sum.flags()).containsExactly(1);
        assertThat(sum.mismatches().get(0).message()).contains("합 68.57 kg").contains("체중(68 kg)");
        assertThat(sum.flagged("totalBodyWaterL")).isTrue();
        assertThat(sum.flagged("bmrKcal")).isFalse();

        // 2. 제지방량 55.0 (체중 - 체지방량 = 54.4). 5번(기초대사량)도 함께 어긋난다
        BodyCompCheck.Result fatFree = BodyCompCheck.check(sheet("39.9" , "55.0" , "20.0" , "22.6" , 1545) , HEIGHT);
        assertThat(fatFree.flags()).containsExactly(2 , 5);

        // 3. 체지방률 21.0 (13.6 ÷ 68.0 = 20.0%)
        BodyCompCheck.Result pct = BodyCompCheck.check(sheet("39.9" , "54.4" , "21.0" , "22.6" , 1545) , HEIGHT);
        assertThat(pct.flags()).containsExactly(3);
        assertThat(pct.flagged("bodyFatPct")).isTrue();

        // 4. BMI 23.0 (몸 정보의 키로 22.6)
        BodyCompCheck.Result bmi = BodyCompCheck.check(sheet("39.9" , "54.4" , "20.0" , "23.0" , 1545) , HEIGHT);
        assertThat(bmi.flags()).containsExactly(4);
        assertThat(bmi.mismatches().get(0).message()).contains("몸 정보의 키 173.4 cm");
        // 키가 없으면 4번은 보지 않는다
        assertThat(BodyCompCheck.check(sheet("39.9" , "54.4" , "20.0" , "23.0" , 1545) , null).flags()).isEmpty();

        // 5. 기초대사량 1,560 (370 + 21.6 × 54.4 = 1,545)
        BodyCompCheck.Result bmr = BodyCompCheck.check(sheet("39.9" , "54.4" , "20.0" , "22.6" , 1560) , HEIGHT);
        assertThat(bmr.flags()).containsExactly(5);
        assertThat(bmr.mismatches().get(0).message()).contains("구한 값(1,545 kcal)이 기초대사량(1,560 kcal)과").contains("기종에 따라");
    }

    @Test
    void 허용_폭과_같거나_작으면_맞은_것으로_본다(){
        // 합 68.30 kg: 체중과 꼭 0.3 kg 다르다 → 맞음. 68.31 kg → 어긋남
        assertThat(BodyCompCheck.check(sheet("40.23" , "54.4" , "20.0" , "22.6" , 1545) , HEIGHT).flags()).isEmpty();
        assertThat(BodyCompCheck.check(sheet("40.24" , "54.4" , "20.0" , "22.6" , 1545) , HEIGHT).flags()).containsExactly(1);
        // 기초대사량 1,548은 1,545.04와 2.96 kcal 차이 → 맞음. 1,549는 3.96 → 어긋남
        assertThat(BodyCompCheck.check(sheet("39.9" , "54.4" , "20.0" , "22.6" , 1548) , HEIGHT).flags()).isEmpty();
        assertThat(BodyCompCheck.check(sheet("39.9" , "54.4" , "20.0" , "22.6" , 1549) , HEIGHT).flags()).containsExactly(5);
    }

    // 기준 결과지 (체중 68.0, 단백질 10.7, 무기질 3.77, 체지방량 13.6) 가운데 바꿔 볼 칸만 받는다
    private static BodyCompValues sheet(String water , String fatFree , String fatPct , String bmi , Integer bmr){
        return new BodyCompValues(LocalDateTime.of(2026 , 12 , 5 , 9 , 30) , "InBody270S" , dec("68.0") , dec("30.1") , dec("13.6") , dec(fatPct) , dec(fatFree) ,
                bmr , 6 , null , null , dec(water) , dec("10.7") , dec("3.77") , dec(bmi) , 78 , null);
    }

    private static BodyCompValues values(String weight , String fatKg , String fatPct , String fatFree , String bmi , Integer bmr){
        return new BodyCompValues(LocalDateTime.of(2026 , 12 , 5 , 0 , 0) , null , dec(weight) , null , dec(fatKg) , dec(fatPct) , dec(fatFree) , bmr , null , null ,
                null , null , null , null , dec(bmi) , null , null);
    }

    private static BigDecimal dec(String text){
        return text == null ? null : new BigDecimal(text);
    }
}
