package backend.post.model.dto;

// 앱의 끼니와 날짜 고치기에서 보내는 값 (POST /api/posts/{id}/meal, JM-143)
// 예: {"meal":"LUNCH","eatenOn":"2026-12-09"}
// 웹 글 화면의 "끼니와 날짜" 칸(끼니 다섯 가운데 하나와 먹은 날)과 같은 두 칸이다. 둘 다 있어야 한다
// 글쓰기 폼(PostCreateForm)처럼 보낸 글자 그대로 받는다: enum이나 날짜로 받으면 틀린 값에 JSON을 읽지 못한 400만 가서
// 어느 칸이 틀렸는지 말하지 못한다. 맞는지는 Controller가 보고(MealFields) 웹과 같은 문구를 그 칸에 단다
// record가 아닌 클래스인 까닭: 칸 오류를 BindingResult에 담을 때 Spring이 getMeal 같은 메서드로 보낸 값을 읽는다 (PostMemoForm과 같다)
public class AppPostMealForm {

    private String meal;

    private String eatenOn;

    public String getMeal(){
        return meal;
    }

    public void setMeal(String meal){
        this.meal = meal;
    }

    public String getEatenOn(){
        return eatenOn;
    }

    public void setEatenOn(String eatenOn){
        this.eatenOn = eatenOn;
    }
}
