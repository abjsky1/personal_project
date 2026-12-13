package backend.post.controller;

import java.time.LocalDate;

import org.springframework.validation.BindingResult;

import backend.post.model.entity.Meal;
import backend.post.model.vo.MealDay;

// 끼니와 먹은 날 칸의 검사 (JM-51). 글쓰기(PostController.create)와 글 화면의 끼니와 날짜 고치기(changeMeal)가 함께 쓴다
// 앱의 글 올리기(PostApiController.create)와 끼니와 날짜 고치기(PostEditApiController.changeMeal, JM-143)도 같은 검사와 문구를 쓴다
// 화면의 칸은 고르기만 하므로 틀린 값은 손으로 만든 요청이나, 날짜 칸을 모르는 옛 브라우저에서 글자로 친 날짜다
// final class와 private 생성자: static 메서드만 부르는 도구 모음 (PostImageField와 같다)
final class MealFields {

    static final String MEAL = "meal";
    static final String EATEN_ON = "eatenOn";

    static final String MEAL_MESSAGE = "끼니를 골라 주세요.";
    static final String DAY_MESSAGE = "먹은 날을 골라 주세요.";
    static final String DAY_RANGE_MESSAGE = "먹은 날은 오늘부터 1년 전까지 고를 수 있어요.";

    private MealFields(){
    }

    // 글쓰기: 값이 있는데 틀리면 그 칸 아래에 문구를 단다.
    // 비어 있으면 받는다: 서버가 지금 시각으로 고른다 (PostService.memberPost. 이 칸을 모르는 예전 화면이 열려 있던 경우)
    static void rejectIfInvalid(String meal , String eatenOn , BindingResult bindingResult){
        if(meal != null && !meal.isBlank() && Meal.parse(meal) == null){
            bindingResult.rejectValue(MEAL , "invalid" , MEAL_MESSAGE);
        }
        if(eatenOn != null && !eatenOn.isBlank()){
            String problem = dayProblemOf(eatenOn);
            if(problem != null){
                bindingResult.rejectValue(EATEN_ON , "invalid" , problem);
            }
        }
    }

    // 글 화면의 끼니와 날짜 고치기: 둘 다 있어야 한다. 맞으면 null, 틀리면 화면에 보일 문구
    // 고를 수 있는 날인지는 글의 지금 날짜와 함께 PostService.changeMealDay가 본다 (1년이 지난 글의 날짜는 그대로 둘 수 있다)
    static String problemOf(String meal , String eatenOn){
        if(Meal.parse(meal) == null){
            return MEAL_MESSAGE;
        }
        if(MealDay.parseDay(eatenOn) == null){
            return DAY_MESSAGE;
        }
        return null;
    }

    // 앱의 끼니와 날짜 고치기 (JM-143): 둘 다 있어야 한다. 틀린 칸마다 그 칸에 문구를 단다 (문구는 위의 problemOf와 같다)
    // 웹은 문구 하나를 칸 묶음 아래에 보이고, 앱은 칸 이름(meal, eatenOn)과 함께 받아 그 칸 아래에 보인다
    // 고를 수 있는 날인지는 웹처럼 PostService.changeMealDay가 글의 지금 날짜와 함께 본다
    static void rejectIfMissing(String meal , String eatenOn , BindingResult bindingResult){
        if(Meal.parse(meal) == null){
            bindingResult.rejectValue(MEAL , "invalid" , MEAL_MESSAGE);
        }
        if(MealDay.parseDay(eatenOn) == null){
            bindingResult.rejectValue(EATEN_ON , "invalid" , DAY_MESSAGE);
        }
    }

    private static String dayProblemOf(String eatenOn){
        LocalDate day = MealDay.parseDay(eatenOn);
        if(day == null){
            return DAY_MESSAGE;
        }
        if(!MealDay.isAllowed(day , MealDay.today())){
            return DAY_RANGE_MESSAGE;
        }
        return null;
    }
}
