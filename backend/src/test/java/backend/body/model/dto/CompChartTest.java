package backend.body.model.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.CompSource;

// 체성분 변화 그래프의 자리와 글자 (JM-118)
class CompChartTest {

    @Test
    void 가로는_측정_시각의_간격대로_놓아_같은_날_두_번_잰_점도_떨어진다(){
        // 최근부터: 12월 1일 18시, 12월 1일 9시, 11월 20일 0시
        List<BodyComposition> comps = List.of(comp("2026-12-01T18:00" , "68.0") , comp("2026-12-01T09:00" , "68.4") , comp("2026-11-20T00:00" , "69.0"));
        CompChart chart = CompChart.of(comps , 2026);

        List<CompChart.Dot> dots = chart.series().get(0).dots();
        assertThat(dots).extracting(CompChart.Dot::x).containsExactly("4.0" , "93.1" , "96.0");
        // 시각을 넣은 측정은 점의 글자에 시각도
        assertThat(dots).extracting(CompChart.Dot::label).containsExactly("11월 20일 69.0 kg" , "12월 1일 09:00 68.4 kg" , "12월 1일 18:00 68.0 kg");
        assertThat(chart.firstDay()).isEqualTo("11월 20일");
        assertThat(chart.lastDay()).isEqualTo("12월 1일");
        assertThat(chart.series().get(0).change()).isEqualTo("11월 20일보다 -1.0 kg");
    }

    @Test
    void 처음과_같으면_같다고_적고_값이_하나뿐인_그래프는_빼고_올해가_아니면_해를_붙인다(){
        List<BodyComposition> comps = List.of(comp("2026-01-10T00:00" , "68.0") , comp("2025-12-20T00:00" , "68.0"));
        CompChart chart = CompChart.of(comps , 2026);

        assertThat(chart.series()).extracting(CompChart.Series::name).containsExactly("체중");
        assertThat(chart.series().get(0).change()).isEqualTo("2025년 12월 20일과 같아요");
        // 값이 모두 같으면 세로 가운데
        assertThat(chart.series().get(0).dots()).extracting(CompChart.Dot::y).containsExactly("50.0" , "50.0");
        // 측정이 하나면 그래프가 없다
        assertThat(CompChart.of(comps.subList(0 , 1) , 2026)).isNull();
    }

    private static BodyComposition comp(String measuredAt , String weight){
        BodyComposition comp = new BodyComposition(1L , CompSource.MANUAL);
        comp.change(new BodyCompValues(LocalDateTime.parse(measuredAt) , null , new BigDecimal(weight) , null , null , null , null , null , null , null , null ,
                null , null , null , null , null , null) , List.of() , List.of());
        return comp;
    }
}
