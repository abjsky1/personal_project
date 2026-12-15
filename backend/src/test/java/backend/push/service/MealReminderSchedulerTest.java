package backend.push.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.MemberMailer;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.push.model.entity.MealReminder;
import backend.push.model.entity.PushSubscription;
import backend.push.model.repository.MealReminderRepository;
import backend.push.model.repository.PushSubscriptionRepository;
import jakarta.persistence.EntityManager;

// 끼니 30분 전 알림 (JM-120, 기획서 20.8). 보내기(PushSender)는 가짜로 바꿔 무엇을 보냈는지만 본다
@SpringBootTest
@Transactional
class MealReminderSchedulerTest {

    @Autowired
    private MealReminderScheduler scheduler;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MealReminderRepository mealReminderRepository;

    @Autowired
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private PushSender pushSender;

    @MockitoBean
    private MemberMailer mailer;

    @BeforeEach
    void ready(){
        when(pushSender.isReady()).thenReturn(true);
        when(pushSender.send(any() , any() , any())).thenReturn(PushSender.Outcome.SENT);
    }

    @Test
    void 끼니_시각_30분_전에_한_번만_보낸다(){
        Member member = member("jmremsch01" , "알림일정하나");
        remind(member , false , LocalTime.of(12 , 0));
        device(member , "https://fcm.googleapis.com/fcm/send/sch-1");

        // 11:29에는 아직 아니고, 11:30에 보낸다. 같은 분에 다시 불러도(앱 둘이 함께 떠 있는 배포 중) 두 번 보내지 않는다
        scheduler.remindAt(today(11 , 29));
        verify(pushSender , never()).send(any() , any() , any());
        scheduler.remindAt(today(11 , 30));
        scheduler.remindAt(today(11 , 30));

        ArgumentCaptor<ReminderMessage> message = ArgumentCaptor.forClass(ReminderMessage.class);
        verify(pushSender , times(1)).send(any() , message.capture() , any());
        assertThat(message.getValue().title()).isEqualTo("점심 30분 전이에요");
        assertThat(message.getValue().body()).startsWith("오늘 지금까지 0 kcal");
    }

    @Test
    void 그_끼니의_글을_이미_올렸으면_보내지_않는다(){
        Member member = member("jmremsch02" , "알림일정둘");
        remind(member , false , LocalTime.of(12 , 0));
        device(member , "https://fcm.googleapis.com/fcm/send/sch-2");
        postRepository.saveAndFlush(Post.byMember(member.getId() , member.getNickname() , PostVisibility.PUBLIC ,
                new MealDay(Meal.LUNCH , MealDay.today()) , null , "sch-2.jpg" , "sch-2-t.jpg" , null));

        scheduler.remindAt(today(11 , 30));

        verify(pushSender , never()).send(any() , any() , any());
    }

    @Test
    void 숫자를_숨기면_칼로리_없이_보낸다(){
        Member member = member("jmremsch03" , "알림일정셋");
        remind(member , true , LocalTime.of(12 , 0));
        device(member , "https://fcm.googleapis.com/fcm/send/sch-3");

        scheduler.remindAt(today(11 , 30));

        ArgumentCaptor<ReminderMessage> message = ArgumentCaptor.forClass(ReminderMessage.class);
        verify(pushSender).send(any() , message.capture() , any());
        assertThat(message.getValue().body()).isEqualTo(ReminderMessage.HIDDEN_BODY);
    }

    @Test
    void 푸시_서버가_없는_자리라고_답한_기기는_지운다(){
        Member member = member("jmremsch04" , "알림일정넷");
        remind(member , false , LocalTime.of(12 , 0));
        device(member , "https://fcm.googleapis.com/fcm/send/sch-4");
        when(pushSender.send(any() , any() , any())).thenReturn(PushSender.Outcome.GONE);

        scheduler.remindAt(today(11 , 30));

        entityManager.clear();
        assertThat(pushSubscriptionRepository.countByMemberId(member.getId())).isZero();
    }

    @Test
    void 끈_설정과_열쇠가_없는_서버는_보내지_않는다(){
        Member member = member("jmremsch05" , "알림일정다섯");
        MealReminder off = new MealReminder(member.getId());
        off.change(false , false , null , LocalTime.of(12 , 0) , null , Instant.now());
        mealReminderRepository.saveAndFlush(off);
        device(member , "https://fcm.googleapis.com/fcm/send/sch-5");

        scheduler.remindAt(today(11 , 30));
        when(pushSender.isReady()).thenReturn(false);
        remind(member("jmremsch05b" , "알림일정다섯둘") , false , LocalTime.of(12 , 0));
        scheduler.remindAt(today(11 , 30));

        verify(pushSender , never()).send(any() , any() , any());
    }

    private Member member(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode("jjikmuk-1234") , nickname));
    }

    // 점심만 켠 설정
    private void remind(Member member , boolean hideNumbers , LocalTime lunch){
        MealReminder reminder = new MealReminder(member.getId());
        reminder.change(true , hideNumbers , null , lunch , null , Instant.now());
        mealReminderRepository.saveAndFlush(reminder);
    }

    private void device(Member member , String endpoint){
        pushSubscriptionRepository.saveAndFlush(new PushSubscription(member.getId() , endpoint , "p" , "a" , "시험 기기" , Instant.now()));
    }

    private static LocalDateTime today(int hour , int minute){
        LocalDate day = MealDay.today();
        return LocalDateTime.of(day , LocalTime.of(hour , minute));
    }
}
