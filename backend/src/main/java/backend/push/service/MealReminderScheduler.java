package backend.push.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import backend.post.model.entity.Meal;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.push.model.entity.MealReminder;
import backend.push.model.repository.MealReminderRepository;
import backend.push.model.repository.MealReminderSendRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 끼니 30분 전에 알린다 (JM-120, 기획서 20.8). 1분마다 "지금부터 30분 뒤"가 끼니 시각인 회원을 찾는다
// 그 끼니를 이미 올렸으면 보내지 않는다 (먹은 날과 끼니가 같은 글이 있으면). 한 끼니는 하루에 한 번만 (MealReminderSend)
// 한 번 돌 때 지난 10분도 다시 본다 (보낸 것은 보낸 기록으로 걸러진다): 배포로 앱이 다시 켜지거나, 앞의 회차가 늦게 끝나
// Spring이 다음 회차를 건너뛰어도 그 분의 끼니를 잃지 않게 (PR 전 검토). 그래서 늦어도 10분 안에는 보낸다
// 열쇠가 없으면(PushSender.isReady가 false) 아무것도 하지 않는다: 내 PC와 테스트, 열쇠를 넣기 전의 운영
@Slf4j
@Component
@RequiredArgsConstructor
public class MealReminderScheduler {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    // 끼니 시각보다 이만큼 먼저 알린다. 알림의 TTL(푸시 서버가 들고 기다리는 시간)도 같다: 끼니가 지난 알림은 버려도 된다
    static final Duration BEFORE = Duration.ofMinutes(30);
    // 보낸 기록을 남겨 두는 날 수
    private static final int KEEP_DAYS = 8;
    // 한 번 돌 때 다시 보는 지난 분 수
    static final int LOOK_BACK_MINUTES = 10;
    private static final List<Meal> MEALS = List.of(Meal.BREAKFAST , Meal.LUNCH , Meal.DINNER);

    private final MealReminderRepository mealReminderRepository;
    private final MealReminderSendRepository mealReminderSendRepository;
    private final PostRepository postRepository;
    private final MealReminderService mealReminderService;
    private final PushSender pushSender;
    private final TransactionTemplate transactionTemplate;

    // cron "0 * * * * *": 매분 0초 (한국 시각)
    @Scheduled(cron = "0 * * * * *" , zone = "Asia/Seoul")
    public void remind(){
        remindAt(LocalDateTime.now(KOREA));
    }

    // now: 지금 한국 시각 (테스트가 시각을 정해 부른다)
    // 30초를 더해 분으로 자른다: Spring이 정각보다 조금 일찍(11:59:59.999) 부르는 때도 12:00으로 본다
    void remindAt(LocalDateTime now){
        if(!pushSender.isReady()){
            return;
        }
        LocalDateTime minute = now.plusSeconds(30).truncatedTo(ChronoUnit.MINUTES);
        // 하루 한 번 새벽 4시에 오래된 보낸 기록을 지운다
        if(minute.getHour() == 4 && minute.getMinute() == 0){
            LocalDate before = minute.toLocalDate().minusDays(KEEP_DAYS);
            transactionTemplate.executeWithoutResult(status -> mealReminderSendRepository.deleteBefore(before));
        }
        for(int back = LOOK_BACK_MINUTES; back >= 0; back--){
            LocalDateTime mealAt = minute.minusMinutes(back).plus(BEFORE);
            LocalTime time = mealAt.toLocalTime();
            for(MealReminder reminder : mealReminderRepository.findDue(time)){
                for(Meal meal : MEALS){
                    if(time.equals(reminder.timeOf(meal))){
                        try{
                            remindOne(reminder , meal , mealAt);
                        }catch(RuntimeException e){
                            // 한 회원의 실패가 다른 회원의 알림을 막지 않게 넘어간다 (WARN이라 에러 메일은 가지 않는다)
                            log.warn("Meal reminder failed: memberId={}, meal={}, cause={}" , reminder.getMemberId() , meal , String.valueOf(e));
                        }
                    }
                }
            }
        }
    }

    private void remindOne(MealReminder reminder , Meal meal , LocalDateTime mealAt){
        Long memberId = reminder.getMemberId();
        // 그 끼니의 먹은 날 (새벽 5시 전 끼니는 전날, MealDay와 같은 규칙)
        LocalDate day = MealDay.guess(mealAt.atZone(KOREA).toInstant()).eatenOn();
        // 이미 보냈으면 (지난 회차가 보냈거나, 배포 중 다른 앱이 보냈다) 다시 보지 않는다
        if(mealReminderService.alreadySent(memberId , meal , day)){
            return;
        }
        if(postRepository.existsByMemberIdAndStatusAndEatenOnAndMeal(memberId , PostStatus.ACTIVE , day , meal)){
            return;
        }
        if(!mealReminderService.claim(memberId , meal , day)){
            return;
        }
        ReminderMessage message = mealReminderService.messageFor(memberId , meal , reminder.isHideNumbers() , day);
        // 보내기는 기다리지 않는다 (푸시 서버가 느려도 이 일정의 스레드를 붙잡지 않게). 끝나면 보낸 기기 수를 남긴다
        mealReminderService.deliver(memberId , message , BEFORE)
                .thenAccept(sent -> log.info("Meal reminder sent: memberId={}, meal={}, devices={}" , memberId , meal , sent));
    }
}
