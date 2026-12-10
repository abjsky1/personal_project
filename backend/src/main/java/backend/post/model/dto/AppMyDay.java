package backend.post.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import backend.body.model.dto.CompTarget;
import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.DayCompare;
import backend.body.model.dto.MyDayWithTarget;
import backend.body.model.dto.MyTarget;

// 앱의 내 기록 하루 (JM-140, GET /api/me/days?date=2026-12-09). 웹의 내 기록(member/my-days.jsp)에 보이는 값을 JSON으로 보낸다
// 계산은 웹과 같은 클래스다: 그날의 글과 합계는 MyDay, 권장량과 견주기는 DayCompare, 체성분 기준 줄은 CompTarget
// 칼로리와 g은 웹 화면(fmt:formatNumber)처럼 소수점 아래를 반올림한 정수다 (HALF_EVEN, 0.5는 짝수 쪽). 앱은 세 자리마다 쉼표만 찍는다
//
// day: 보는 날 ("2026-12-09") / dayLabel: "12월 9일 (수)" / today: 먹은 날로 치는 오늘인지
// previousDay, nextDay: 앞뒤 날 ("2026-12-08"). 오늘이면 다음 날이 없다 (null)
// totalKcal, carbsG, proteinG, fatG: 더한 값 / carbsPercent, proteinPercent, fatPercent: 탄단지를 에너지로 바꾼 비율 (%)
// countedCount: 더한 글 수 / aiCount: 그 가운데 확정하지 않은 글 수 / uncountedCount: 더하지 못한 글 수 (분석 중, 음식 아님 등)
// meals: 끼니별 묶음 (글이 있는 끼니만, 아침, 점심, 저녁, 야식, 간식 차례). 비어 있으면 그날 먹은 기록이 없다
// compare: 권장량과 견준 것 (DayCompare를 그대로 보낸다). 몸 정보로 권장량을 구하지 못하면 null
// targetName: 권장량의 이름 ("권장량" 또는 "감량 목표"). 기록이 없는 날의 "하루 권장량 2,300 kcal"에 쓴다. 권장량이 없으면 null
// comp: 체성분 기준 줄 (JM-118). 측정이 없거나 권장량이 없으면 null
// bodyHint: 몸 정보 안내 한 줄 (무엇을 넣으면 되는지, 또는 권장량이 없는 까닭). 단계 2면 null
// hasBody: 몸 정보가 있는지 (웹은 안내 뒤의 링크를 "몸 정보 고치기"와 "몸 정보 넣기" 가운데 이것으로 고른다)
public record AppMyDay(
        String day ,
        String dayLabel ,
        boolean today ,
        String previousDay ,
        String nextDay ,
        int totalKcal ,
        int carbsG ,
        int proteinG ,
        int fatG ,
        int carbsPercent ,
        int proteinPercent ,
        int fatPercent ,
        int countedCount ,
        int aiCount ,
        int uncountedCount ,
        List<MealGroup> meals ,
        DayCompare compare ,
        String targetName ,
        Comp comp ,
        String bodyHint ,
        boolean hasBody) {

    // 끼니 하나: label 끼니 이름 ("아침"), kcal 이 끼니에서 더한 칼로리, items 그 끼니의 글 (올린 차례)
    public record MealGroup(String label , int kcal , List<Item> items) {
    }

    // 글 하나
    // thumbnailPath: 썸네일의 경로 (/images/파일이름, 작은 썸네일이 있으면 그것). 사진을 가린 글(JM-80)은 null이고 photoHeld가 true다
    // kcal: 더한 칼로리 (더하지 못한 글은 null) / shownBy: "REAL"(확정함) 또는 "AI" (더하지 못한 글은 null)
    // note: 더하지 못한 까닭 ("분석 중", "음식이 아님" 등) / privatePost: 나만 보기 글인지
    public record Item(Long postId , String thumbnailPath , boolean photoHeld , Integer kcal , String shownBy , String note ,
            boolean privatePost) {
    }

    // 체성분 기준 줄: kcal 체성분 기준 하루 칼로리, percent 먹은 칼로리가 그 몇 %인지, bar 막대의 너비 (0 ~ 100)
    // measuredLabel: 쓴 측정의 날 ("12월 7일", 올해가 아니면 해를 붙인다)
    public record Comp(int kcal , int percent , int bar , String measuredLabel) {
    }

    // read: 웹의 내 기록이 읽는 것과 같은 한 번의 읽기 (BodyService.dayWithTarget)
    public static AppMyDay of(MyDayWithTarget read){
        MyDay day = read.day();
        MyTarget myTarget = read.target();
        DailyTarget target = myTarget.target();
        // 권장량이 있을 때만 견준다 (웹의 MyPostsController와 같다)
        DayCompare compare = target == null ? null : DayCompare.of(day , target);
        // 체성분 기준 줄은 권장량과 함께만 보인다 (웹의 화면도 견주기 안에서만 그린다)
        CompTarget compTarget = compare == null ? null : read.compTarget();
        Comp comp = compTarget == null ? null
                : new Comp(compTarget.kcal() , compTarget.percentOf(compare.eatenKcal()) , compTarget.barOf(compare.eatenKcal()) ,
                        compTarget.measuredLabel());
        // 웹의 기록이 없는 날의 "하루 권장량 2,300 kcal"과 같은 이름 (감량했으면 "감량 목표")
        String targetName = target == null ? null : "권장".equals(target.kcalName()) ? "권장량" : target.kcalName();

        List<MealGroup> meals = day.meals().stream()
                .map(group -> new MealGroup(group.meal().getLabel() , rounded(group.kcal()) , group.items().stream().map(AppMyDay::itemOf).toList()))
                .toList();
        return new AppMyDay(
                day.day().toString() ,
                day.dayLabel() ,
                day.today() ,
                day.previousDay() ,
                day.nextDay() ,
                rounded(day.totalKcal()) ,
                rounded(day.carbsG()) ,
                rounded(day.proteinG()) ,
                rounded(day.fatG()) ,
                day.carbsPercent() ,
                day.proteinPercent() ,
                day.fatPercent() ,
                day.countedCount() ,
                day.aiCount() ,
                day.uncountedCount() ,
                meals ,
                compare ,
                targetName ,
                comp ,
                myTarget.hint() ,
                myTarget.hasBody());
    }

    // 사진을 가린 글은 썸네일 경로를 보내지 않는다 (웹의 내 기록도 그 사진 주소를 쓰지 않는다)
    private static Item itemOf(MyDay.DayItem item){
        return new Item(
                item.postId() ,
                item.photoHeld() ? null : item.thumbnailUrl() ,
                item.photoHeld() ,
                item.kcal() == null ? null : rounded(item.kcal()) ,
                item.shownBy() ,
                item.note() ,
                item.privatePost());
    }

    // 웹 화면의 fmt:formatNumber와 같은 반올림 (HALF_EVEN, 0.5는 짝수 쪽). 같은 날의 숫자가 웹과 앱에서 1씩 달라 보이지 않게
    private static int rounded(BigDecimal value){
        return value == null ? 0 : value.setScale(0 , RoundingMode.HALF_EVEN).intValue();
    }
}
