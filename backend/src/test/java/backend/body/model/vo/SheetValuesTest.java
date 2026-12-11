package backend.body.model.vo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import backend.body.model.dto.BodyCompForm;
import backend.body.model.dto.SheetAnswer;
import backend.body.model.dto.SheetAnswer.HistoryRow;

// 결과지를 AI가 읽은 답을 확인 화면의 칸으로 바꾸고, 회원이 고친 칸을 세기 (JM-119, 영양 기준 자료 6.3). 값은 지어낸 것이다
class SheetValuesTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026 , 12 , 11 , 15 , 0);

    @Test
    void 검사일시는_결과지의_여러_모양을_읽는다(){
        assertThat(SheetValues.whenOf("2026.11.19. 20:50")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 11 , 19) , LocalTime.of(20 , 50)));
        assertThat(SheetValues.whenOf("2026-11-19 20:50")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 11 , 19) , LocalTime.of(20 , 50)));
        assertThat(SheetValues.whenOf("2026-11-19T20:50:00")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 11 , 19) , LocalTime.of(20 , 50)));
        // 신체변화의 아래 칸처럼 두 자리 연도 (AI가 지시한 모양으로 바꾸지 않고 답할 때가 있다)
        assertThat(SheetValues.whenOf("26.10.27. 00:04")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 10 , 27) , LocalTime.of(0 , 4)));
        assertThat(SheetValues.whenOf("21.11.09 19:37")).isEqualTo(new SheetValues.When(LocalDate.of(2021 , 11 , 9) , LocalTime.of(19 , 37)));
        // 시각이 없는 결과지
        assertThat(SheetValues.whenOf("2026-06-01")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 6 , 1) , null));
        assertThat(SheetValues.whenOf("2026.06.01").at()).isEqualTo(LocalDateTime.of(2026 , 6 , 1 , 0 , 0));

        assertThat(SheetValues.whenOf("2026.13.01")).isNull();
        // 시각만 틀리면 날짜는 살린다 (시각은 회원이 확인 화면에서 넣는다)
        assertThat(SheetValues.whenOf("2026.11.19 25:00")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 11 , 19) , null));
        // 결과지처럼 날짜와 시각 사이가 줄바꿈이나 탭이어도 읽는다
        assertThat(SheetValues.whenOf("26.10.27.\n00:04")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 10 , 27) , LocalTime.of(0 , 4)));
        assertThat(SheetValues.whenOf("2026-10-27\t00:04")).isEqualTo(new SheetValues.When(LocalDate.of(2026 , 10 , 27) , LocalTime.of(0 , 4)));
        assertThat(SheetValues.whenOf("-")).isNull();
        assertThat(SheetValues.whenOf(null)).isNull();
    }

    @Test
    void 칸에는_칸의_자릿수로_적고_기종의_대괄호는_뺀다(){
        BodyCompForm form = SheetValues.formOf(answer("2026.11.19. 20:50" , new BigDecimal("1545") , List.of()));

        assertThat(form.getMeasuredDate()).isEqualTo("2026-11-19");
        assertThat(form.getMeasuredTime()).isEqualTo("20:50");
        assertThat(form.getDeviceModel()).isEqualTo("InBody270S");
        assertThat(form.getWeightKg()).isEqualTo("68.0");
        // 뒤의 0 때문에 자리가 넘치는 값은 줄인다 (정수 칸의 71.0은 71, 30.80은 30.8)
        assertThat(form.getInbodyScore()).isEqualTo("71");
        assertThat(form.getSkeletalMuscleKg()).isEqualTo("30.8");
        // 읽지 못한 칸은 빈칸
        assertThat(form.getWaistCm()).isNull();
    }

    @Test
    void 지수가_아주_큰_값은_글자로_바꾸지_않고_읽지_못한_칸으로_둔다(){
        // 1E+999999999를 글자로 바꾸면 10억 자리가 되어 서버 메모리가 모자란다
        assertThat(SheetValues.formOf(answer("2026.11.19. 20:50" , new BigDecimal("1E+999999999") , List.of())).getBmrKcal()).isNull();
        assertThat(SheetValues.formOf(answer("2026.11.19. 20:50" , new BigDecimal("1E-999999999") , List.of())).getBmrKcal()).isNull();
        // 보통의 지수 모양은 그대로 읽는다
        assertThat(SheetValues.formOf(answer("2026.11.19. 20:50" , new BigDecimal("1.5E+3") , List.of())).getBmrKcal()).isEqualTo("1500");
    }

    @Test
    void 정말_자리가_많은_값과_검사일을_못_읽은_답은_그대로_두어_칸의_검사가_알려_준다(){
        BodyCompForm form = SheetValues.formOf(answer("어제" , new BigDecimal("1545.5") , List.of()));

        assertThat(form.getBmrKcal()).isEqualTo("1545.5");
        assertThat(form.getMeasuredDate()).isNull();
        assertThat(form.getMeasuredTime()).isNull();
    }

    @Test
    void 처음_읽은_값과_다르게_저장한_칸만_고친_칸으로_센다(){
        BodyCompForm form = SheetValues.formOf(answer("2026.11.19. 20:50" , new BigDecimal("1545") , List.of()));
        Map<String,String> aiRead = SheetValues.filled(form);
        assertThat(aiRead).containsEntry("weightKg" , "68.0").containsEntry("deviceModel" , "InBody270S").doesNotContainKey("waistCm");
        assertThat(aiRead).hasSize(17);

        // 같은 값을 다르게 적은 것(68.0과 68, 1545와 1,545)은 고친 것이 아니다
        form.setWeightKg("68");
        form.setBmrKcal("1,545");
        assertThat(SheetValues.fixedFields(aiRead , form)).isEmpty();

        // 값을 바꾼 칸, AI가 비운 칸을 채운 것, 읽은 칸을 비운 것은 고친 것이다
        form.setInbodyScore("70");
        form.setWaistCm("82.0");
        form.setPhaseAngleDeg(" ");
        assertThat(SheetValues.fixedFields(aiRead , form)).containsExactly("waistCm" , "inbodyScore" , "phaseAngleDeg");
    }

    @Test
    void 신체변화는_날짜를_읽은_줄만_범위_안의_값으로_받는다(){
        List<HistoryRow> rows = List.of(
                row("26.11.19. 20:50" , "68.0" , "30.8" , "20.0") ,
                row("26.10.27. 00:04" , "68.5" , "30.5" , "21.0") ,
                // 같은 검사일시가 또 오면 앞의 것만
                row("26.10.27. 00:04" , "70.0" , "31.0" , "22.0") ,
                // 범위 밖의 값(체지방률 75%)과 체중보다 큰 골격근량은 그 값만 뺀다
                row("26.09.01. 08:10" , "69.0" , "80.0" , "75.0") ,
                // 세 값이 모두 없는 줄, 날짜가 아닌 줄, 앞으로의 날, 2000년 전은 뺀다
                row("26.08.03. 19:30" , null , null , null) ,
                row("-" , "68.0" , "30.0" , "20.0") ,
                row("2026.12.25. 10:00" , "68.0" , "30.0" , "20.0") ,
                row("1999.12.31." , "68.0" , "30.0" , "20.0"));

        List<SheetValues.HistoryLine> lines = SheetValues.historyOf(answer("2026.11.19. 20:50" , new BigDecimal("1545") , rows) , NOW);

        assertThat(lines).extracting(SheetValues.HistoryLine::measuredAt).containsExactly(LocalDateTime.of(2026 , 11 , 19 , 20 , 50) ,
                LocalDateTime.of(2026 , 10 , 27 , 0 , 4) , LocalDateTime.of(2026 , 9 , 1 , 8 , 10));
        assertThat(lines.get(1).weightKg()).isEqualByComparingTo("68.5");
        assertThat(lines.get(1).bodyFatPct()).isEqualByComparingTo("21.0");
        assertThat(lines.get(2).weightKg()).isEqualByComparingTo("69.0");
        assertThat(lines.get(2).skeletalMuscleKg()).isNull();
        assertThat(lines.get(2).bodyFatPct()).isNull();
    }

    @Test
    void 신체변화는_12줄까지만_받고_없으면_빈_목록이다(){
        List<HistoryRow> rows = new ArrayList<>();
        for(int day = 1; day <= 20; day++){
            rows.add(row("2026.10." + day + ". 08:00" , "68.0" , "30.0" , "20.0"));
        }

        assertThat(SheetValues.historyOf(answer("2026.11.19. 20:50" , new BigDecimal("1545") , rows) , NOW)).hasSize(12);
        assertThat(SheetValues.historyOf(answer("2026.11.19. 20:50" , new BigDecimal("1545") , null) , NOW)).isEmpty();
    }

    // 맞춰 보기 1 ~ 5번에 걸리지 않는 남자 결과지 (키 173.4 cm). 허리둘레는 읽지 못했다
    private static SheetAnswer answer(String measuredAt , BigDecimal bmr , List<HistoryRow> history){
        return new SheetAnswer(true , "[InBody270S]" , measuredAt , new BigDecimal("173.4") , new BigDecimal("68.0") , new BigDecimal("30.80") ,
                new BigDecimal("13.6") , new BigDecimal("20.0") , new BigDecimal("54.4") , bmr , new BigDecimal("6") , null , new BigDecimal("0.88") ,
                new BigDecimal("40.0") , new BigDecimal("10.8") , new BigDecimal("3.66") , new BigDecimal("22.6") , new BigDecimal("71.0") ,
                new BigDecimal("6.9") , history);
    }

    private static HistoryRow row(String measuredAt , String weight , String muscle , String fatPct){
        return new HistoryRow(measuredAt , weight == null ? null : new BigDecimal(weight) , muscle == null ? null : new BigDecimal(muscle) ,
                fatPct == null ? null : new BigDecimal(fatPct));
    }
}
