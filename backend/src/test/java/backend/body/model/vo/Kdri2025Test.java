package backend.body.model.vo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Sex;
import backend.body.model.entity.WorkStyle;

// 2025 한국인 영양소 섭취기준의 값과 필요추정량 식, 활동 단계, 몸 정보의 단계 (JM-116, 기획서 20.3, 20.4, 영양 기준 자료 2 ~ 4절)
class Kdri2025Test {

    private static final LocalDate TODAY = LocalDate.of(2026 , 12 , 9);

    // 기획서 20.4의 시험: 식에 체위기준(표 3)과 저활동적 계수를 넣고 100 kcal 단위로 버리면 요약표의 필요추정량 10개가 나온다
    // 나이는 연령 구간마다 그 안의 한 나이 (구간 끝의 나이는 반올림 차이로 100 kcal 어긋날 수 있다, 영양 기준 자료 3절)
    @Test
    void 식에_체위기준을_넣으면_요약표의_필요추정량이_나온다(){
        int[] maleAges = {27, 40, 60, 72, 80};
        int[] femaleAges = {25, 40, 60, 70, 76};
        for(int band = 0; band < 5; band++){
            double male = Kdri2025.formula(Sex.MALE , maleAges[band] , Kdri2025.MALE_HEIGHT[band] , Kdri2025.MALE_WEIGHT[band] ,
                    ActivityLevel.LOW_ACTIVE);
            double female = Kdri2025.formula(Sex.FEMALE , femaleAges[band] , Kdri2025.FEMALE_HEIGHT[band] , Kdri2025.FEMALE_WEIGHT[band] ,
                    ActivityLevel.LOW_ACTIVE);
            assertThat(Kdri2025.floorTo100(male)).as("남 %d세" , maleAges[band]).isEqualTo(Kdri2025.MALE_KCAL[band]);
            assertThat(Kdri2025.floorTo100(female)).as("여 %d세" , femaleAges[band]).isEqualTo(Kdri2025.FEMALE_KCAL[band]);
        }
        // 영양 기준 자료 3절의 예: 30 ~ 49세 남 40세 2,520 → 2,500, 여 40세 1,953 → 1,900
        assertThat(Kdri2025.formula(Sex.MALE , 40 , 173.4 , 68.0 , ActivityLevel.LOW_ACTIVE)).isBetween(2520.0 , 2521.0);
        assertThat(Kdri2025.formula(Sex.FEMALE , 40 , 160.0 , 54.8 , ActivityLevel.LOW_ACTIVE)).isBetween(1953.0 , 1954.0);
    }

    @Test
    void 활동_질문의_답_둘로_활동_단계를_고른다(){
        assertThat(ActivityLevel.of(WorkStyle.SITTING , ExerciseBand.NONE)).isEqualTo(ActivityLevel.SEDENTARY);
        assertThat(ActivityLevel.of(WorkStyle.MOVING , ExerciseBand.NONE)).isEqualTo(ActivityLevel.LOW_ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.SITTING , ExerciseBand.UNDER_150)).isEqualTo(ActivityLevel.LOW_ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.MOVING , ExerciseBand.UNDER_150)).isEqualTo(ActivityLevel.ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.SITTING , ExerciseBand.FROM_150_TO_300)).isEqualTo(ActivityLevel.ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.MOVING , ExerciseBand.FROM_150_TO_300)).isEqualTo(ActivityLevel.VERY_ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.SITTING , ExerciseBand.OVER_300)).isEqualTo(ActivityLevel.VERY_ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.MOVING , ExerciseBand.OVER_300)).isEqualTo(ActivityLevel.VERY_ACTIVE);
        // 답하지 않은 질문은 기본 칸(앉아서, 주 150분 미만)으로: 둘 다 비면 섭취기준의 기본인 저활동적
        assertThat(ActivityLevel.of(null , null)).isEqualTo(ActivityLevel.LOW_ACTIVE);
        assertThat(ActivityLevel.of(WorkStyle.MOVING , null)).isEqualTo(ActivityLevel.ACTIVE);
        assertThat(ActivityLevel.of(null , ExerciseBand.NONE)).isEqualTo(ActivityLevel.SEDENTARY);
        // 신체활동계수: 남자는 공청회 자료, 여자는 IOM 2005의 여자 식 계수
        assertThat(ActivityLevel.ACTIVE.factorOf(Sex.MALE)).isEqualTo(1.25);
        assertThat(ActivityLevel.ACTIVE.factorOf(Sex.FEMALE)).isEqualTo(1.27);
        assertThat(ActivityLevel.VERY_ACTIVE.factorOf(Sex.FEMALE)).isEqualTo(1.45);
    }

    @Test
    void 몸_정보를_넣은_만큼_단계별로_권장량이_나온다(){
        // 단계 0: 몸 정보가 없거나 성별과 출생 연도가 모자라면 권장량이 없고 무엇을 넣으면 되는지 알려 준다
        MyTarget none = Kdri2025.of(null , TODAY);
        assertThat(none.target()).isNull();
        assertThat(none.hasBody()).isFalse();
        assertThat(none.hint()).contains("몸 정보를 넣으면");
        MyTarget sexOnly = Kdri2025.of(values(Sex.MALE , null , null , null) , TODAY);
        assertThat(sexOnly.target()).isNull();
        assertThat(sexOnly.hint()).contains("성별과 출생 연도");

        // 단계 1: 성별과 출생 연도 → 같은 성별, 같은 연령 구간의 표의 값 (2026년에 1986년생은 40세, 30 ~ 49세)
        MyTarget table = Kdri2025.of(values(Sex.FEMALE , 1986 , null , null) , TODAY);
        assertThat(table.target().basis()).isEqualTo(DailyTarget.Basis.TABLE);
        assertThat(table.target().kcal()).isEqualTo(1900);
        assertThat(table.target().proteinG()).isEqualTo(50);
        assertThat(table.target().ageBand()).isEqualTo("30 ~ 49세");
        assertThat(table.hint()).contains("키와 몸무게");
        // 키만 넣고 몸무게가 없어도 표의 값
        assertThat(Kdri2025.of(values(Sex.FEMALE , 1986 , "160" , null) , TODAY).target().basis()).isEqualTo(DailyTarget.Basis.TABLE);

        // 단계 2: 키와 몸무게까지 → 내 식 (40세 남 173.4 cm 68.0 kg 저활동적 2,520 → 2,500), 단백질은 68.0 × 0.9125 = 62.05 → 62 g
        MyTarget formula = Kdri2025.of(values(Sex.MALE , 1986 , "173.4" , "68.0") , TODAY);
        assertThat(formula.target().basis()).isEqualTo(DailyTarget.Basis.FORMULA);
        assertThat(formula.target().kcal()).isEqualTo(2500);
        assertThat(formula.target().proteinG()).isEqualTo(62);
        assertThat(formula.target().level()).isEqualTo(ActivityLevel.LOW_ACTIVE);
        assertThat(formula.target().carbsMinG()).isEqualTo(130);
        assertThat(formula.hint()).isNull();
        // 활동을 답하면 그 단계로: 주 300분 넘게 운동하면 매우 활동적 (1.48)
        BodyValues active = new BodyValues(Sex.MALE , 1986 , new BigDecimal("173.4") , new BigDecimal("68.0") , WorkStyle.SITTING ,
                ExerciseBand.OVER_300 , true , null);
        DailyTarget veryActive = Kdri2025.of(active , TODAY).target();
        assertThat(veryActive.level()).isEqualTo(ActivityLevel.VERY_ACTIVE);
        assertThat(veryActive.kcal()).isEqualTo(Kdri2025.floorTo100(Kdri2025.formula(Sex.MALE , 40 , 173.4 , 68.0 , ActivityLevel.VERY_ACTIVE)));
        assertThat(veryActive.kcal()).isEqualTo(3200);
    }

    @Test
    void 열아홉_살_미만에게는_권장량을_내지_않는다(){
        // 나이 = 올해 - 출생 연도. 2026년에 2008년생은 18세, 2007년생은 19세
        MyTarget young = Kdri2025.of(values(Sex.MALE , 2008 , "175" , "65") , TODAY);
        assertThat(young.target()).isNull();
        assertThat(young.hint()).contains("19세 이상");
        assertThat(Kdri2025.of(values(Sex.MALE , 2007 , "175" , "65") , TODAY).target()).isNotNull();
        // 75세 이상은 마지막 구간
        assertThat(Kdri2025.of(values(Sex.FEMALE , 1930 , null , null) , TODAY).target().kcal()).isEqualTo(1500);
    }

    private static BodyValues values(Sex sex , Integer birthYear , String heightCm , String weightKg){
        return new BodyValues(sex , birthYear , heightCm == null ? null : new BigDecimal(heightCm) , weightKg == null ? null : new BigDecimal(weightKg) ,
                null , null , null , null);
    }
}
