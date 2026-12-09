package backend.post.model.entity;

import java.time.LocalTime;

// 끼니 (JM-51, 기획서 20.5, 영양 기준 자료 7절). 회원의 글에만 있고 공개다 (피드 카드와 글 화면에 작게 보인다)
// 순서는 화면의 순서다: 글쓰기의 선택 칸과 내 기록의 끼니별 묶음 (아침, 점심, 저녁, 야식, 간식)
// label: 화면에 보이는 이름. JSP에서 ${post.meal.label}로 꺼낸다
public enum Meal {
    BREAKFAST("아침"),
    LUNCH("점심"),
    DINNER("저녁"),
    LATE_NIGHT("야식"),
    SNACK("간식");

    private final String label;

    Meal(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }

    // 이 시각(한국 시각)에 먹었다면 미리 골라 둘 끼니 (영양 기준 자료 7절의 우리 규칙)
    // 05:00 ~ 10:59 아침, 11:00 ~ 14:59 점심, 15:00 ~ 16:59 간식, 17:00 ~ 20:59 저녁, 21:00 ~ 04:59 야식
    // 글쓰기 화면의 script(posts/new.jsp)가 사진의 찍은 시각으로 같은 규칙을 한 번 더 쓴다. 고칠 때 둘을 함께 고친다
    public static Meal at(LocalTime time){
        int hour = time.getHour();
        if(hour >= 5 && hour < 11){
            return BREAKFAST;
        }
        if(hour >= 11 && hour < 15){
            return LUNCH;
        }
        if(hour >= 15 && hour < 17){
            return SNACK;
        }
        if(hour >= 17 && hour < 21){
            return DINNER;
        }
        return LATE_NIGHT;
    }

    // 화면에서 온 이름("LUNCH")을 끼니로. 비었거나 없는 이름이면 null (valueOf처럼 예외를 던지지 않는다)
    public static Meal parse(String name){
        if(name == null){
            return null;
        }
        for(Meal meal : values()){
            if(meal.name().equals(name)){
                return meal;
            }
        }
        return null;
    }
}
