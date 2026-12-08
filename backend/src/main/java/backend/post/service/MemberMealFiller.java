package backend.post.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import backend.common.logging.TraceIdFilter;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 끼니가 생기기 전(JM-51)에 올린 회원의 글에 끼니와 먹은 날을 채운다. 새 글은 올릴 때 회원이 고른다
// 채우는 값은 글쓰기 화면이 미리 골라 주는 규칙과 같다 (MealDay.guess): 찍은 시각이 있으면 그 시각(위치와 시각 제공에 동의한 글), 없거나 1년 밖이면 올린 시각
// 회원 기능은 12-08 11:34에, 회원의 글은 12-09 00:23에 운영에 나와서 채울 글은 많지 않다. app이 켜진 뒤 한 번만 돌고,
// 다 채운 뒤에는 찾은 글이 0이라 바로 끝난다. 운영에서 0이 된 것을 본 뒤에 이 클래스를 지운다 (JM-84에서 지난 채우기를 지운 것처럼)
// 0은 이 로그가 아니라 운영 DB에서 직접 센다: 배포하는 사이 옛 app이 받은 글은 이 작업이 돈 뒤에 저장될 수 있다 (다음에 app이 켜질 때 채운다)
// 무중단 배포로 app 둘이 같이 떠 있어도 먼저 채운 값만 남는다 (fillMealDay는 먹은 날이 비어 있을 때만 쓴다)
//
// @ConditionalOnProperty: app.member-meals.fill.enabled가 false면 이 빈을 만들지 않는다 (테스트에서는 끈다)
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.member-meals.fill.enabled" , havingValue = "true" , matchIfMissing = true)
public class MemberMealFiller {

    private final PostRepository postRepository;

    // @Scheduled에 처음 기다리는 시간(initialDelay)만 적으면 한 번만 부른다
    @Scheduled(initialDelayString = "${app.member-meals.fill.initial-delay}")
    public void fill(){
        MDC.put(TraceIdFilter.TRACE_ID_KEY , "meal-" + UUID.randomUUID().toString().substring(0 , 8));
        int found = 0;
        int filled = 0;
        try{
            List<Post> posts = postRepository.findMemberPostsWithoutMeal();
            found = posts.size();
            LocalDate today = MealDay.today();
            for(Post post : posts){
                Instant at = post.getPhotoTakenAt() == null ? post.getCreatedAt() : post.getPhotoTakenAt();
                MealDay guess = MealDay.guess(at);
                // 찍은 시각은 1988년부터 내일까지 받는다 (JM-112). 오래전에 찍은 사진이면 먹은 날이 1년 밖이 되어
                // 글 화면의 고치기 칸이 받지 않는 날이 된다. 그때는 올린 시각으로 고른다
                if(!MealDay.isAllowed(guess.eatenOn() , today)){
                    guess = MealDay.guess(post.getCreatedAt());
                }
                filled += postRepository.fillMealDay(post.getId() , guess.meal() , guess.eatenOn());
            }
        }catch(RuntimeException e){
            // DB가 잠깐 안 될 때. 경고만 남기고 다음에 app이 켜질 때 다시 한다 (밖으로 던지면 ERROR로 적혀 에러 메일이 간다)
            log.warn("Member meal fill stopped: {}" , e.getClass().getSimpleName());
        }finally{
            log.info("Member meal fill: found={}, filled={}" , found , filled);
            MDC.remove(TraceIdFilter.TRACE_ID_KEY);
        }
    }
}
