package backend.body.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import backend.body.model.dto.BodyBasis;
import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.CompSource;
import backend.body.model.entity.Goal;
import backend.body.model.entity.MemberBody;
import backend.body.model.entity.Sex;

// 권장량에 넣는 체중: 몸 정보의 몸무게와 체성분 측정의 체중 가운데 더 최근의 것 (JM-118, 기획서 20.3)
// 몸 정보의 몸무게는 몸무게를 넣은(바꾼) 때로, 측정의 체중은 검사일시로 견준다
class BodyBasisTest {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    @Test
    void 몸_정보를_저장한_뒤에_잰_측정의_체중을_쓰고_앞서_잰_측정은_쓰지_않는다(){
        // 몸 정보는 12월 1일 10시에 68.0 kg으로 저장
        Optional<MemberBody> body = body("68.0" , "2026-12-01T10:00");

        BodyBasis later = BodyService.basisOf(body , comp("2026-12-05T09:30" , "66.0" , "2026-12-05T20:00"));
        assertThat(later.values().weightKg()).isEqualByComparingTo("66.0");
        assertThat(later.weightComp()).isNotNull();
        // 체중 말고는 몸 정보의 값 그대로
        assertThat(later.values().heightCm()).isEqualByComparingTo("173.4");

        // 예전 결과지를 오늘 넣었다: 검사일시가 몸 정보를 저장한 때보다 앞이면 몸 정보의 몸무게
        BodyBasis earlier = BodyService.basisOf(body , comp("2026-11-20T00:00" , "70.0" , "2026-12-09T20:00"));
        assertThat(earlier.values().weightKg()).isEqualByComparingTo("68.0");
        assertThat(earlier.weightComp()).isNull();

        // 측정이 없으면 몸 정보의 몸무게
        assertThat(BodyService.basisOf(body , null).values().weightKg()).isEqualByComparingTo("68.0");
    }

    @Test
    void 몸무게를_넣은_날과_같은_날_날짜만_넣은_측정은_더_늦게_넣은_쪽을_쓴다(){
        Optional<MemberBody> body = body("68.0" , "2026-12-01T10:00");

        assertThat(BodyService.basisOf(body , comp("2026-12-01T00:00" , "66.0" , "2026-12-01T15:00")).values().weightKg()).isEqualByComparingTo("66.0");
        assertThat(BodyService.basisOf(body , comp("2026-12-01T00:00" , "66.0" , "2026-12-01T09:00")).values().weightKg()).isEqualByComparingTo("68.0");
        // 측정을 넣은 때는 처음 넣은 때: 9시에 넣고 18시에 다른 칸을 고쳐도 몸무게(10시)보다 앞이다
        BodyComposition edited = comp("2026-12-01T00:00" , "66.0" , "2026-12-01T09:00");
        ReflectionTestUtils.setField(edited , "updatedAt" , LocalDateTime.parse("2026-12-01T18:00").atZone(KOREA).toInstant());
        assertThat(BodyService.basisOf(body , edited).values().weightKg()).isEqualByComparingTo("68.0");
        // 시각까지 넣은 측정은 검사 시각으로 견준다
        assertThat(BodyService.basisOf(body , comp("2026-12-01T09:00" , "66.0" , "2026-12-01T15:00")).values().weightKg()).isEqualByComparingTo("68.0");
        assertThat(BodyService.basisOf(body , comp("2026-12-01T11:00" , "66.0" , "2026-12-01T15:00")).values().weightKg()).isEqualByComparingTo("66.0");
    }

    @Test
    void 몸무게를_비워_두었으면_측정의_체중을_쓰고_같은_값이면_몸_정보의_것으로_본다(){
        BodyBasis noWeight = BodyService.basisOf(body(null , "2026-12-01T10:00") , comp("2026-11-01T00:00" , "66.0" , "2026-11-01T20:00"));
        assertThat(noWeight.values().weightKg()).isEqualByComparingTo("66.0");
        assertThat(noWeight.weightComp()).isNotNull();
        // 화면이 "몸 정보에 몸무게가 없어서"라고 적게 몸 정보의 몸무게는 비어 있다
        assertThat(noWeight.bodyWeight()).isNull();

        BodyBasis same = BodyService.basisOf(body("68.0" , "2026-12-01T10:00") , comp("2026-12-05T00:00" , "68.0" , "2026-12-05T20:00"));
        assertThat(same.weightComp()).isNull();

        // 몸 정보가 없으면 권장량도 없다
        assertThat(BodyService.basisOf(Optional.empty() , comp("2026-12-05T00:00" , "68.0" , "2026-12-05T20:00")).values()).isNull();
    }

    @Test
    void 몸무게를_그대로_두고_다른_칸만_바꿔_저장하면_몸무게를_넣은_때는_그대로다(){
        Optional<MemberBody> found = body("72.0" , "2026-11-01T10:00");
        MemberBody body = found.get();
        // 목표만 바꿔 저장 (몸무게 72와 72.0은 같은 값)
        body.change(new BodyValues(Sex.MALE , 1986 , new BigDecimal("173.4") , new BigDecimal("72") , null , null , null , Goal.LOSE));
        assertThat(body.weightTime()).isEqualTo(LocalDateTime.parse("2026-11-01T10:00").atZone(KOREA).toInstant());
        // 그래서 그 뒤 아침에 잰 측정의 체중을 쓴다 (목표를 저장한 때보다 앞이어도)
        assertThat(BodyService.basisOf(found , comp("2026-11-05T09:00" , "70.0" , "2026-11-05T15:00")).values().weightKg()).isEqualByComparingTo("70.0");

        // 몸무게를 바꿔 저장하면 지금이 몸무게를 넣은 때다
        body.change(new BodyValues(Sex.MALE , 1986 , new BigDecimal("173.4") , new BigDecimal("71.0") , null , null , null , Goal.LOSE));
        assertThat(body.weightTime()).isAfter(LocalDateTime.parse("2026-11-05T09:00").atZone(KOREA).toInstant());
    }

    @Test
    void 몸무게를_넣은_때가_없는_예전_줄은_지난_저장_때로_보고_처음_고칠_때_그때를_적어_둔다(){
        MemberBody body = body("68.0" , "2026-11-01T10:00").get();
        ReflectionTestUtils.setField(body , "weightUpdatedAt" , null);
        assertThat(body.weightTime()).isEqualTo(LocalDateTime.parse("2026-11-01T10:00").atZone(KOREA).toInstant());

        body.change(new BodyValues(Sex.MALE , 1986 , new BigDecimal("173.4") , new BigDecimal("68.0") , null , null , true , null));
        assertThat(body.getWeightUpdatedAt()).isEqualTo(LocalDateTime.parse("2026-11-01T10:00").atZone(KOREA).toInstant());
        assertThat(body.getUpdatedAt()).isAfter(body.getWeightUpdatedAt());
    }

    @Test
    void 체중이_있는_가장_늦은_측정을_고른다(){
        BodyComposition bmrOnly = new BodyComposition(1L , CompSource.MANUAL);
        bmrOnly.change(new BodyCompValues(LocalDateTime.parse("2026-12-08T00:00") , null , null , null , null , null , null , 1600 , null , null , null , null ,
                null , null , null , null , null) , List.of() , List.of());
        BodyComposition withWeight = comp("2026-12-05T00:00" , "66.0" , "2026-12-05T20:00");

        assertThat(BodyService.latestWithWeight(List.of(bmrOnly , withWeight))).isSameAs(withWeight);
        assertThat(BodyService.latestWithWeight(List.of(bmrOnly))).isNull();
    }

    // 40세 남 173.4 cm, savedAt(한국 시각)에 몸무게와 함께 저장한 몸 정보
    private static Optional<MemberBody> body(String weight , String savedAt){
        MemberBody body = new MemberBody(1L);
        body.change(new BodyValues(Sex.MALE , 1986 , new BigDecimal("173.4") , weight == null ? null : new BigDecimal(weight) , null , null , null , null));
        ReflectionTestUtils.setField(body , "updatedAt" , LocalDateTime.parse(savedAt).atZone(KOREA).toInstant());
        ReflectionTestUtils.setField(body , "weightUpdatedAt" , LocalDateTime.parse(savedAt).atZone(KOREA).toInstant());
        return Optional.of(body);
    }

    // measuredAt에 잰 체중, enteredAt(한국 시각)에 넣은 측정
    private static BodyComposition comp(String measuredAt , String weight , String enteredAt){
        BodyComposition comp = new BodyComposition(1L , CompSource.MANUAL);
        comp.change(new BodyCompValues(LocalDateTime.parse(measuredAt) , null , new BigDecimal(weight) , null , null , null , null , null , null , null , null ,
                null , null , null , null , null , null) , List.of() , List.of());
        ReflectionTestUtils.setField(comp , "createdAt" , LocalDateTime.parse(enteredAt).atZone(KOREA).toInstant());
        ReflectionTestUtils.setField(comp , "updatedAt" , LocalDateTime.parse(enteredAt).atZone(KOREA).toInstant());
        return comp;
    }
}
