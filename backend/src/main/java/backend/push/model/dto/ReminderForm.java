package backend.push.model.dto;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

import backend.push.model.entity.MealReminder;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

// 끼니 알림 설정 form (JM-120). 화면의 칸 이름과 같다
// 끼니마다 "받기" 칸(breakfastOn 등)과 시각 칸(breakfastAt 등, "08:00"). 받기를 끈 끼니는 시각을 저장하지 않는다
@Getter
@Setter
public class ReminderForm {

    // 시각 칸: 브라우저의 시각 칸은 "08:00"을 보낸다 (초 칸이 붙은 "08:00:00"도 받는다). 비어 있어도 된다 (받기를 끈 끼니)
    private static final String TIME = "^$|^([01][0-9]|2[0-3]):[0-5][0-9](:[0-5][0-9])?$";
    private static final String TIME_MESSAGE = "시각을 다시 골라 주세요.";

    private boolean enabled;

    private boolean hideNumbers;

    private boolean breakfastOn;

    @Pattern(regexp = TIME , message = TIME_MESSAGE)
    private String breakfastAt;

    private boolean lunchOn;

    @Pattern(regexp = TIME , message = TIME_MESSAGE)
    private String lunchAt;

    private boolean dinnerOn;

    @Pattern(regexp = TIME , message = TIME_MESSAGE)
    private String dinnerAt;

    // 저장된 설정으로 채운 form. 설정이 없으면 꺼짐과 미리 정한 시각, 끼니 셋 모두 받기
    public static ReminderForm of(MealReminder reminder){
        ReminderForm form = new ReminderForm();
        form.enabled = reminder != null && reminder.isEnabled();
        form.hideNumbers = reminder != null && reminder.isHideNumbers();
        LocalTime breakfast = reminder == null ? MealReminder.DEFAULT_BREAKFAST : reminder.getBreakfastAt();
        LocalTime lunch = reminder == null ? MealReminder.DEFAULT_LUNCH : reminder.getLunchAt();
        LocalTime dinner = reminder == null ? MealReminder.DEFAULT_DINNER : reminder.getDinnerAt();
        form.breakfastOn = breakfast != null;
        form.breakfastAt = text(breakfast == null ? MealReminder.DEFAULT_BREAKFAST : breakfast);
        form.lunchOn = lunch != null;
        form.lunchAt = text(lunch == null ? MealReminder.DEFAULT_LUNCH : lunch);
        form.dinnerOn = dinner != null;
        form.dinnerAt = text(dinner == null ? MealReminder.DEFAULT_DINNER : dinner);
        return form;
    }

    public LocalTime breakfastTime(){
        return breakfastOn ? parse(breakfastAt) : null;
    }

    public LocalTime lunchTime(){
        return lunchOn ? parse(lunchAt) : null;
    }

    public LocalTime dinnerTime(){
        return dinnerOn ? parse(dinnerAt) : null;
    }

    // "08:00" → 08:00 (분까지만. 알림은 분 단위로 찾는다). 비었거나 모양이 틀리면 null (그 끼니는 알리지 않는다)
    private static LocalTime parse(String text){
        if(text == null || text.isBlank()){
            return null;
        }
        try{
            return LocalTime.parse(text).truncatedTo(ChronoUnit.MINUTES);
        }catch(DateTimeParseException e){
            return null;
        }
    }

    private static String text(LocalTime time){
        return String.format("%02d:%02d" , time.getHour() , time.getMinute());
    }
}
