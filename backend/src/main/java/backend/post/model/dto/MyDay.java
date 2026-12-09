package backend.post.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import backend.analysis.model.entity.AnalysisStatus;
import backend.analysis.model.entity.FoodAnalysis;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;

// 마이페이지의 내 기록 하루 (JM-51, 기획서 20.5, 20.10의 5)
// 그날 먹은 내 글을 끼니별로 묶고, 분석이 끝난 글의 칼로리와 탄단지를 더한다. 계산한 합계는 저장하지 않고 열 때마다 계산한다
//
// day: 보는 날 / dayLabel: "12월 9일 (화)" / today: 오늘인지
// previousDay, nextDay: 앞뒤 날의 주소 값("2026-12-08"). 오늘이면 다음 날이 없다(null)
// totalKcal, carbsG, proteinG, fatG: 더한 값. 글마다 확정했으면 확정한 값(REAL), 아니면 AI의 첫 답 (목록 카드와 같은 규칙)
// carbsPercent, proteinPercent, fatPercent: 탄단지를 에너지(1 g에 4, 4, 9 kcal)로 바꾼 비율. AI의 칼로리 합계와 조금 다를 수 있다
// countedCount: 더한 글 수 / aiCount: 그 가운데 확정하지 않은 글 수 ("AI 값 N개 포함")
// uncountedCount: 더하지 못한 글 수 (분석 중, 실패, 상한 초과, 음식 아님, 분석 기록 없음)
// meals: 끼니별 묶음 (글이 있는 끼니만, 아침, 점심, 저녁, 야식, 간식 차례)
public record MyDay(
        LocalDate day ,
        String dayLabel ,
        boolean today ,
        String previousDay ,
        String nextDay ,
        BigDecimal totalKcal ,
        BigDecimal carbsG ,
        BigDecimal proteinG ,
        BigDecimal fatG ,
        int carbsPercent ,
        int proteinPercent ,
        int fatPercent ,
        int countedCount ,
        int aiCount ,
        int uncountedCount ,
        List<MealGroup> meals) {

    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("M월 d일 (E)" , Locale.KOREAN);

    // 끼니 하나의 묶음. kcal: 이 끼니에서 더한 칼로리
    public record MealGroup(Meal meal , BigDecimal kcal , List<DayItem> items) {
    }

    // 글 하나. kcal: 더한 칼로리(더하지 못한 글은 null) / shownBy: "REAL"(확정함) 또는 "AI" (더하지 못한 글은 null)
    // note: 더하지 못한 까닭 ("분석 중" 등) / photoHeld: 사진을 가린 글 (JM-80, 썸네일 대신 안내)
    public record DayItem(Long postId , String thumbnailUrl , boolean photoHeld , BigDecimal kcal , String shownBy , String note ,
            boolean privatePost) {
    }

    // day: 보는 날, today: 먹은 날로 치는 오늘 (MealDay.currentDay, 새벽 5시 전이면 어제), posts: 그날의 내 글(올린 차례), analyses: 글 번호 → 분석 기록 (없는 글은 지도에 없다)
    public static MyDay of(LocalDate day , LocalDate today , List<Post> posts , Map<Long,FoodAnalysis> analyses){
        BigDecimal kcal = BigDecimal.ZERO;
        BigDecimal carbs = BigDecimal.ZERO;
        BigDecimal protein = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        int counted = 0;
        int ai = 0;
        int uncounted = 0;
        // EnumMap: 끼니 차례(enum의 순서)대로 꺼내지는 지도
        Map<Meal,List<DayItem>> items = new EnumMap<>(Meal.class);
        Map<Meal,BigDecimal> mealKcal = new EnumMap<>(Meal.class);

        for(Post post : posts){
            FoodAnalysis analysis = analyses.get(post.getId());
            AnalysisStatus status = analysis == null ? null : analysis.getStatus();
            boolean photoHeld = post.isPhotoHeld(status);
            String thumbnail = "/images/" + (post.getSmallThumbnailKey() == null ? post.getThumbnailKey() : post.getSmallThumbnailKey());
            // 먹은 날이 있는 글은 끼니도 있다 (함께 저장하고 함께 고친다). 혹시 비어 있으면 간식으로 둔다
            Meal meal = post.getMeal() == null ? Meal.SNACK : post.getMeal();
            DayItem item;
            if(status == AnalysisStatus.DONE && analysis.getShownTotalKcal() != null){
                BigDecimal itemKcal = analysis.getShownTotalKcal();
                kcal = kcal.add(itemKcal);
                carbs = carbs.add(orZero(analysis.getShownCarbsG()));
                protein = protein.add(orZero(analysis.getShownProteinG()));
                fat = fat.add(orZero(analysis.getShownFatG()));
                counted++;
                if(!analysis.isConfirmed()){
                    ai++;
                }
                mealKcal.merge(meal , itemKcal , BigDecimal::add);
                item = new DayItem(post.getId() , thumbnail , photoHeld , itemKcal , analysis.isConfirmed() ? "REAL" : "AI" , null ,
                        post.isPrivate());
            }
            else{
                uncounted++;
                mealKcal.putIfAbsent(meal , BigDecimal.ZERO);
                item = new DayItem(post.getId() , thumbnail , photoHeld , null , null , noteOf(status) , post.isPrivate());
            }
            items.computeIfAbsent(meal , m -> new ArrayList<>()).add(item);
        }

        List<MealGroup> groups = new ArrayList<>();
        for(Map.Entry<Meal,List<DayItem>> entry : items.entrySet()){
            groups.add(new MealGroup(entry.getKey() , mealKcal.get(entry.getKey()) , entry.getValue()));
        }

        // 탄단지 비율: 셋을 에너지로 바꾼 합에서 저마다의 몫. 셋이 모두 0이면 비율도 0
        BigDecimal carbsKcal = carbs.multiply(BigDecimal.valueOf(4));
        BigDecimal proteinKcal = protein.multiply(BigDecimal.valueOf(4));
        BigDecimal fatKcal = fat.multiply(BigDecimal.valueOf(9));
        BigDecimal energy = carbsKcal.add(proteinKcal).add(fatKcal);

        boolean isToday = day.equals(today);
        return new MyDay(
                day ,
                DAY_LABEL.format(day) ,
                isToday ,
                day.minusDays(1).toString() ,
                day.isBefore(today) ? day.plusDays(1).toString() : null ,
                kcal ,
                carbs ,
                protein ,
                fat ,
                percentOf(carbsKcal , energy) ,
                percentOf(proteinKcal , energy) ,
                percentOf(fatKcal , energy) ,
                counted ,
                ai ,
                uncounted ,
                groups);
    }

    private static BigDecimal orZero(BigDecimal value){
        return value == null ? BigDecimal.ZERO : value;
    }

    // 반올림한 백분율 (셋을 더하면 99 ~ 101이 될 수 있다)
    private static int percentOf(BigDecimal part , BigDecimal whole){
        if(whole.signum() == 0){
            return 0;
        }
        return part.multiply(BigDecimal.valueOf(100)).divide(whole , 0 , RoundingMode.HALF_UP).intValue();
    }

    // 더하지 못한 까닭 (화면에 작게)
    private static String noteOf(AnalysisStatus status){
        if(status == null){
            return "분석 기록 없음";
        }
        return switch(status){
            case PENDING -> "분석 중";
            case NOT_FOOD -> "음식이 아님";
            case FAILED -> "분석 실패";
            case LIMIT_EXCEEDED -> "오늘 분석 상한";
            // DONE인데 칼로리가 비어 있는 경우 (생기지 않아야 한다)
            case DONE -> "칼로리 없음";
        };
    }
}
