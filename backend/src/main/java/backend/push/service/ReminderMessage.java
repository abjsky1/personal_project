package backend.push.service;

import backend.body.model.dto.DayCompare;
import backend.post.model.entity.Meal;

// 끼니 알림 하나의 글 (JM-120, 기획서 20.8). 서비스 워커(sw.js)가 이 값으로 알림을 띄운다
// title: 알림의 굵은 줄 / body: 아래 줄들 / url: 알림을 누르면 열 주소 / tag: 같은 tag의 앞 알림은 새 알림으로 바뀐다 (끼니마다 하나만 남게)
public record ReminderMessage(String title , String body , String url , String tag) {

    // 숫자를 숨기면 칼로리와 영양 없이 끼니만 알린다 (잠금 화면에 몸 정보에서 나온 값이 보이지 않게)
    static final String HIDDEN_BODY = "먹은 사진을 올리면 칼로리와 영양을 알려 드려요.";

    // 끼니 30분 전 알림
    // kcal: 먹은 날로 치는 오늘 지금까지 / targetKcal, targetName: 하루 권장량과 그 이름("권장", "감량 목표"). 몸 정보가 없으면 null
    // compare: 권장량과 견준 오늘 (몸 정보가 없으면 null). 모자란 것 한 줄(lackLine)을 둘째 줄로 쓴다
    static ReminderMessage meal(Meal meal , boolean hideNumbers , int kcal , Integer targetKcal , String targetName , DayCompare compare){
        String title = meal.getLabel() + " 30분 전이에요";
        return new ReminderMessage(title , body(hideNumbers , kcal , targetKcal , targetName , compare) , "/posts/new" , "meal-" + meal.name());
    }

    // 알림 설정 화면의 "시험 알림 보내기"
    static ReminderMessage test(boolean hideNumbers , int kcal , Integer targetKcal , String targetName , DayCompare compare){
        return new ReminderMessage("알림이 이렇게 와요" , body(hideNumbers , kcal , targetKcal , targetName , compare) , "/me/account/reminders" ,
                "meal-test");
    }

    // "오늘 지금까지 1,250 kcal / 권장 2,500 kcal" (피드 맨 위 한 줄과 같은 모양), 모자란 것이 있으면 다음 줄에
    private static String body(boolean hideNumbers , int kcal , Integer targetKcal , String targetName , DayCompare compare){
        if(hideNumbers){
            return HIDDEN_BODY;
        }
        String line = "오늘 지금까지 " + String.format("%,d" , kcal) + " kcal";
        if(targetKcal != null){
            line += " / " + targetName + " " + String.format("%,d" , targetKcal) + " kcal";
        }
        if(compare != null && compare.lackLine() != null){
            line += "\n" + compare.lackLine();
        }
        return line;
    }
}
