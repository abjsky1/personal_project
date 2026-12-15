package backend.push.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.push.model.entity.MealReminder;
import backend.push.model.entity.PushSubscription;
import backend.push.model.repository.MealReminderRepository;
import backend.push.model.repository.PushSubscriptionRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;

// 끼니 30분 전 알림 (JM-120, 기획서 20.8). 보내기(PushSender)는 가짜로 바꿔 무엇을 보냈는지만 본다
// 끼니 시각은 10:17처럼 흔하지 않은 분으로 잡는다: 로컬 DB에 남아 있는 다른 설정(점심 12:00 등)이 섞이지 않게.
// 보낸 것도 이 테스트가 넣은 기기의 주소로만 센다
@SpringBootTest
@Transactional
class MealReminderSchedulerTest {

    private static final LocalTime MEAL = LocalTime.of(10 , 17);
    private static final Requester REQUESTER = new Requester("198.51.100.62" , "JmTest/1.0");

    @Autowired
    private MealReminderScheduler scheduler;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @Autowired
    private LoginService loginService;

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
        when(pushSender.send(any() , any() , any())).thenReturn(CompletableFuture.completedFuture(PushSender.Outcome.SENT));
    }

    @Test
    void 끼니_시각_30분_전에_한_번만_보낸다(){
        Member member = member("jmremsch01" , "알림일정하나");
        remind(member , false);
        String endpoint = device(member , "sch-1");

        // 09:46에는 아직 아니고, 09:47에 보낸다. 같은 분에 다시 불러도(앱 둘이 함께 떠 있는 배포 중) 두 번 보내지 않는다
        scheduler.remindAt(today(9 , 46));
        verify(pushSender , never()).send(to(endpoint) , any() , any());
        scheduler.remindAt(today(9 , 47));
        scheduler.remindAt(today(9 , 47));
        scheduler.remindAt(today(9 , 50));

        ArgumentCaptor<ReminderMessage> message = ArgumentCaptor.forClass(ReminderMessage.class);
        verify(pushSender , times(1)).send(to(endpoint) , message.capture() , any());
        assertThat(message.getValue().title()).isEqualTo("아침 30분 전이에요");
        assertThat(message.getValue().body()).startsWith("오늘 지금까지 0 kcal");
    }

    @Test
    void 정각보다_조금_일찍_불려도_그_분으로_보고_놓친_분은_10분_안에_보낸다(){
        Member early = member("jmremsch02" , "알림일정둘");
        remind(early , false);
        String earlyEndpoint = device(early , "sch-2");

        // 09:46:59.999에 불렸다 → 09:47로 본다
        scheduler.remindAt(LocalDateTime.of(MealDay.today() , LocalTime.of(9 , 46 , 59 , 999_000_000)));
        verify(pushSender , times(1)).send(to(earlyEndpoint) , any() , any());

        // 09:47 회차를 놓쳤다(앱이 다시 켜지는 중): 09:55 회차가 지난 10분을 다시 보고 보낸다
        Member missed = member("jmremsch02b" , "알림일정둘둘");
        MealReminder reminder = new MealReminder(missed.getId());
        reminder.change(true , false , LocalTime.of(10 , 18) , null , null , Instant.now());
        mealReminderRepository.saveAndFlush(reminder);
        String missedEndpoint = device(missed , "sch-2b");
        scheduler.remindAt(today(9 , 55));
        verify(pushSender , times(1)).send(to(missedEndpoint) , any() , any());
    }

    @Test
    void 그_끼니의_글을_이미_올렸으면_보내지_않는다(){
        Member member = member("jmremsch03" , "알림일정셋");
        remind(member , false);
        String endpoint = device(member , "sch-3");
        postRepository.saveAndFlush(Post.byMember(member.getId() , member.getNickname() , PostVisibility.PUBLIC ,
                new MealDay(Meal.BREAKFAST , MealDay.today()) , null , "sch-3.jpg" , "sch-3-t.jpg" , null));

        scheduler.remindAt(today(9 , 47));

        verify(pushSender , never()).send(to(endpoint) , any() , any());
    }

    @Test
    void 숫자를_숨기면_칼로리_없이_보낸다(){
        Member member = member("jmremsch04" , "알림일정넷");
        remind(member , true);
        String endpoint = device(member , "sch-4");

        scheduler.remindAt(today(9 , 47));

        ArgumentCaptor<ReminderMessage> message = ArgumentCaptor.forClass(ReminderMessage.class);
        verify(pushSender).send(to(endpoint) , message.capture() , any());
        assertThat(message.getValue().body()).isEqualTo(ReminderMessage.HIDDEN_BODY);
    }

    @Test
    void 없는_자리는_바로_지우고_이어서_세_번_못_보낸_기기도_지운다(){
        Member gone = member("jmremsch05" , "알림일정다섯");
        remind(gone , false);
        String goneEndpoint = device(gone , "sch-5");
        when(pushSender.send(to(goneEndpoint) , any() , any())).thenReturn(CompletableFuture.completedFuture(PushSender.Outcome.GONE));
        scheduler.remindAt(today(9 , 47));
        assertThat(pushSubscriptionRepository.countByMemberId(gone.getId())).isZero();

        Member failing = member("jmremsch05b" , "알림일정다섯둘");
        String failingEndpoint = device(failing , "sch-5b");
        when(pushSender.send(to(failingEndpoint) , any() , any())).thenReturn(CompletableFuture.completedFuture(PushSender.Outcome.FAILED));
        MealReminder reminder = new MealReminder(failing.getId());
        // 아침, 점심, 저녁을 모두 같은 분으로 두면 한 회차에 세 번 보낸다
        reminder.change(true , false , MEAL , MEAL , MEAL , Instant.now());
        mealReminderRepository.saveAndFlush(reminder);
        scheduler.remindAt(today(9 , 48));
        entityManager.clear();
        assertThat(pushSubscriptionRepository.countByMemberId(failing.getId())).isZero();
    }

    @Test
    void 기기를_켠_로그인이_끝났으면_보내지_않고_지운다(){
        Member member = member("jmremsch06" , "알림일정여섯");
        remind(member , false);
        String endpoint = device(member , "sch-6");
        // 로그아웃, 다른 기기 로그아웃, 비밀번호 바꾸기는 로그인 줄을 지운다
        memberLoginRepository.deleteByMemberId(member.getId());

        scheduler.remindAt(today(9 , 47));

        verify(pushSender , never()).send(to(endpoint) , any() , any());
        entityManager.clear();
        assertThat(pushSubscriptionRepository.countByMemberId(member.getId())).isZero();
    }

    @Test
    void 끈_설정과_열쇠가_없는_서버는_보내지_않는다(){
        Member off = member("jmremsch07" , "알림일정일곱");
        MealReminder reminder = new MealReminder(off.getId());
        reminder.change(false , false , MEAL , null , null , Instant.now());
        mealReminderRepository.saveAndFlush(reminder);
        String offEndpoint = device(off , "sch-7");
        scheduler.remindAt(today(9 , 47));
        verify(pushSender , never()).send(to(offEndpoint) , any() , any());

        when(pushSender.isReady()).thenReturn(false);
        Member noKeys = member("jmremsch07b" , "알림일정일곱둘");
        remind(noKeys , false);
        String noKeysEndpoint = device(noKeys , "sch-7b");
        scheduler.remindAt(today(9 , 47));
        verify(pushSender , never()).send(to(noKeysEndpoint) , any() , any());
    }

    private Member member(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode("jjikmuk-1234") , nickname));
    }

    // 아침만 MEAL 시각으로 켠 설정
    private void remind(Member member , boolean hideNumbers){
        MealReminder reminder = new MealReminder(member.getId());
        reminder.change(true , hideNumbers , MEAL , null , null , Instant.now());
        mealReminderRepository.saveAndFlush(reminder);
    }

    // 로그인 하나를 만들고 그 로그인으로 켠 기기. 주소를 돌려준다
    private String device(Member member , String name){
        String token = loginService.start(member.getId() , true , REQUESTER);
        Long loginId = memberLoginRepository.findByTokenHash(MemberTokens.sha256(token)).orElseThrow().getId();
        String endpoint = "https://fcm.googleapis.com/fcm/send/" + name;
        pushSubscriptionRepository.saveAndFlush(new PushSubscription(member.getId() , loginId , endpoint , "p" , "a" , "시험 기기" , Instant.now()));
        return endpoint;
    }

    private static PushSubscription to(String endpoint){
        return argThat(subscription -> subscription != null && endpoint.equals(subscription.getEndpoint()));
    }

    private static LocalDateTime today(int hour , int minute){
        LocalDate day = MealDay.today();
        return LocalDateTime.of(day , LocalTime.of(hour , minute));
    }
}
