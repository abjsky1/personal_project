package backend.body.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import backend.body.model.entity.BodyComposition;

// 체성분 변화 그래프 (JM-118, 기획서 20.10의 7): 체중, 골격근량, 체지방률을 작은 그래프 셋으로 (단위가 달라서 한 그래프에 겹치지 않는다)
// 결과지의 신체변화처럼 최근 측정 8번까지. 가로는 측정 시각의 간격대로(같은 날 두 번 잰 것도 시각만큼 떨어진다), 세로는 그래프마다 그 값의 범위로 잡는다
// 화면은 선을 SVG(가로세로 100의 좌표)로, 점은 HTML로 그린다 (점이 늘어나지 않고 동그랗게 남게). 좌표는 % 값이다
// firstDay, lastDay: 가로축 양 끝의 날 / series: 값이 둘 이상인 것만
public record CompChart(String firstDay , String lastDay , List<Series> series) {

    // 그래프에 넣는 최근 측정 수
    static final int POINTS = 8;

    // 점이 상자 끝에 잘리지 않게 남기는 여백 (%)
    private static final double X_PAD = 4;
    private static final double Y_PAD = 14;

    // name: 이름 / latest: 가장 최근 값 ("68.0 kg") / change: 첫 점과 견준 문구 ("12월 1일보다 -2.1 kg") / line: SVG polyline의 points / dots: 점
    public record Series(String name , String latest , String change , String line , List<Dot> dots) {
    }

    // x, y: 상자 안의 자리 (%) / label: 마우스를 올리면 보이는 날짜와 값
    public record Dot(String x , String y , String label) {
    }

    // comps: 측정 (최근부터) / thisYear: 올해 (날짜에 해를 붙일지 고른다). 값이 둘 이상인 그래프가 없으면 null
    public static CompChart of(List<BodyComposition> comps , int thisYear){
        List<BodyComposition> recent = new ArrayList<>(comps.subList(0 , Math.min(POINTS , comps.size())));
        // 왼쪽이 오래된 측정이 되게 뒤집는다
        Collections.reverse(recent);
        if(recent.size() < 2){
            return null;
        }
        long from = secondsOf(recent.get(0).getMeasuredAt());
        long to = secondsOf(recent.get(recent.size() - 1).getMeasuredAt());
        List<Series> series = new ArrayList<>();
        addSeries(series , "체중" , "kg" , recent , BodyComposition::getWeightKg , from , to , thisYear);
        addSeries(series , "골격근량" , "kg" , recent , BodyComposition::getSkeletalMuscleKg , from , to , thisYear);
        addSeries(series , "체지방률" , "%" , recent , BodyComposition::getBodyFatPct , from , to , thisYear);
        if(series.isEmpty()){
            return null;
        }
        return new CompChart(dayLabel(recent.get(0).getMeasuredAt().toLocalDate() , thisYear) ,
                dayLabel(recent.get(recent.size() - 1).getMeasuredAt().toLocalDate() , thisYear) , series);
    }

    private static void addSeries(List<Series> series , String name , String unit , List<BodyComposition> recent , Function<BodyComposition,BigDecimal> value ,
            long from , long to , int thisYear){
        List<BodyComposition> withValue = recent.stream().filter(comp -> value.apply(comp) != null).toList();
        if(withValue.size() < 2){
            return;
        }
        BigDecimal min = withValue.stream().map(value).min(BigDecimal::compareTo).orElseThrow();
        BigDecimal max = withValue.stream().map(value).max(BigDecimal::compareTo).orElseThrow();
        String space = "%".equals(unit) ? "" : " ";
        List<Dot> dots = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for(int i = 0; i < withValue.size(); i++){
            BodyComposition comp = withValue.get(i);
            LocalDateTime at = comp.getMeasuredAt();
            // 첫 측정과 마지막 측정이 같은 시각일 수는 없지만(검사일시는 회원마다 하나), 0으로 나누지 않게 차례대로 놓는다
            double x = to == from ? X_PAD + (100 - 2 * X_PAD) * i / (withValue.size() - 1)
                    : X_PAD + (100 - 2 * X_PAD) * (secondsOf(at) - from) / (double) (to - from);
            // 값이 모두 같으면 가운데. 큰 값이 위로 가게 뒤집는다
            double y = max.compareTo(min) == 0 ? 50
                    : 100 - Y_PAD - (100 - 2 * Y_PAD) * value.apply(comp).subtract(min).doubleValue() / max.subtract(min).doubleValue();
            String xText = round(x);
            String yText = round(y);
            // 시각을 넣은 측정은 시각도 (같은 날 두 번 잰 점을 가른다)
            String when = dayLabel(at.toLocalDate() , thisYear) + (at.toLocalTime().equals(LocalTime.MIDNIGHT) ? "" : " " + at.toLocalTime());
            dots.add(new Dot(xText , yText , when + " " + plain(value.apply(comp)) + space + unit));
            if(i > 0){
                line.append(' ');
            }
            line.append(xText).append(',').append(yText);
        }
        BigDecimal first = value.apply(withValue.get(0));
        BigDecimal last = value.apply(withValue.get(withValue.size() - 1));
        BigDecimal diff = last.subtract(first);
        // 날짜는 늘 "일"로 끝나서 "과"를 붙인다
        String firstDay = dayLabel(withValue.get(0).getMeasuredAt().toLocalDate() , thisYear);
        String change = diff.signum() == 0 ? firstDay + "과 같아요" : firstDay + "보다 " + (diff.signum() > 0 ? "+" : "") + plain(diff) + space + unit;
        series.add(new Series(name , plain(last) + space + unit , change , line.toString() , dots));
    }

    // 측정 시각을 초로 (가로 자리를 잡는 데만 쓴다. 한국 시각 그대로 견주므로 어느 오프셋이든 같다)
    private static long secondsOf(LocalDateTime at){
        return at.toEpochSecond(ZoneOffset.UTC);
    }

    // "12월 5일", 올해가 아니면 "2025년 12월 5일"
    public static String dayLabel(LocalDate day , int thisYear){
        String monthDay = day.getMonthValue() + "월 " + day.getDayOfMonth() + "일";
        return day.getYear() == thisYear ? monthDay : day.getYear() + "년 " + monthDay;
    }

    private static String round(double value){
        return BigDecimal.valueOf(value).setScale(1 , RoundingMode.HALF_UP).toPlainString();
    }

    private static String plain(BigDecimal value){
        return value.setScale(1 , RoundingMode.HALF_UP).toPlainString();
    }
}
