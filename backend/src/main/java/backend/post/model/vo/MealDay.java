package backend.post.model.vo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

import backend.post.model.entity.Meal;

// 회원의 글 하나를 먹은 끼니와 날 (JM-51, 기획서 20.5, 영양 기준 자료 7절)
// 먹은 날은 내 기록에만 쓴다 (남에게 보이지 않는다). 끼니는 공개다
// record: 값 둘을 묶어 담기만 하는 클래스
public record MealDay(Meal meal , LocalDate eatenOn) {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    // 먹은 날로 고를 수 있는 가장 먼 날: 오늘부터 1년 전까지 (안). 더 먼 날은 하루 기록으로 쓸 일이 드물고, 잘못 누른 날을 막는다
    public static final int MAX_DAYS_BACK = 365;

    // 내 기록에서 볼 수 있는 가장 먼 날. 찍먹이 생기기(2026-11) 한참 전이라 실제 글의 먹은 날은 모두 이 뒤다
    private static final LocalDate OLDEST_DAY = LocalDate.of(2000 , 1 , 1);

    // 이 시각에 먹었다면 미리 골라 둘 끼니와 먹은 날 (영양 기준 자료 7절)
    // 먹은 날은 그 시각의 한국 날짜. 다만 0:00 ~ 4:59의 야식은 전날로 고른다 (자기 전에 먹은 것을 그날 하루에 넣는다)
    // 글쓰기 화면은 지금 시각으로 미리 고르고, 사진을 고르면 화면의 script가 사진의 찍은 시각으로 다시 고른다 (posts/new.jsp)
    public static MealDay guess(Instant at){
        LocalDateTime time = LocalDateTime.ofInstant(at , KOREA);
        LocalDate day = time.getHour() < 5 ? time.toLocalDate().minusDays(1) : time.toLocalDate();
        return new MealDay(Meal.at(time.toLocalTime()) , day);
    }

    // 한국 날짜 기준의 오늘
    public static LocalDate today(){
        return LocalDate.now(KOREA);
    }

    // 먹은 날로 치는 오늘: guess와 같은 규칙이라 새벽 5시 전이면 어제다 (방금 올린 야식이 들어간 날). 내 기록이 처음 여는 날
    public static LocalDate currentDay(){
        return guess(Instant.now()).eatenOn();
    }

    // 먹은 날로 고를 수 있는 날인지: 오늘부터 1년 전까지 (오늘 포함)
    public static boolean isAllowed(LocalDate day , LocalDate today){
        return !day.isAfter(today) && !day.isBefore(today.minusDays(MAX_DAYS_BACK));
    }

    // 내 기록이 보여 줄 날 (웹의 /me/days와 앱의 /api/me/days가 같이 쓴다, JM-140)
    // 날짜가 없거나 틀리거나, 앞날이거나 아주 먼 옛날이면 먹은 날로 치는 오늘 (새벽 5시 전이면 어제: 방금 올린 야식이 있는 날)
    // 아주 먼 옛날(OLDEST_DAY 전)은 받지 않는다: LocalDate.MIN 같은 값은 전날을 셀 때 예외가 나서 500이 된다
    public static LocalDate dayToShow(String text){
        return dayToShow(text , Instant.now());
    }

    // 위와 같고, 지금 시각(now)을 받는다. 테스트가 새벽 5시 앞뒤의 시각을 정해 보려고 나눴다 (JM-140 PR 전 검토)
    // 지금 시각으로 부르는 테스트는 새벽 5시부터 밤 12시까지 "오늘"과 "먹은 날로 치는 오늘"이 같아서 둘을 헷갈려도 통과한다
    static LocalDate dayToShow(String text , Instant now){
        LocalDate day = parseDay(text);
        LocalDate today = LocalDate.ofInstant(now , KOREA);
        if(day == null || day.isAfter(today) || day.isBefore(OLDEST_DAY)){
            return guess(now).eatenOn();
        }
        return day;
    }

    // 화면에서 온 날짜("2026-12-09")를 날로. 비었거나 모양이 틀리면 null
    public static LocalDate parseDay(String text){
        if(text == null || text.isBlank()){
            return null;
        }
        try{
            return LocalDate.parse(text.strip());
        }catch(DateTimeParseException e){
            return null;
        }
    }
}
