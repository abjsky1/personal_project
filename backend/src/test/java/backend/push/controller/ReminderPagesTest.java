package backend.push.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.AccountService;
import backend.member.service.LoginService;
import backend.member.service.MemberMailer;
import backend.post.model.entity.Meal;
import backend.push.model.dto.ReminderForm;
import backend.push.model.dto.ReminderPage;
import backend.push.model.entity.MealReminder;
import backend.push.model.entity.MealReminderSend;
import backend.push.model.entity.PushSubscription;
import backend.push.model.repository.MealReminderRepository;
import backend.push.model.repository.MealReminderSendRepository;
import backend.push.model.repository.PushSubscriptionRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 끼니 알림 설정 화면 (JM-120): 설정 저장, 이 기기에서 알림 받기, 탈퇴하면 지우기
// 푸시 열쇠는 시험용 한 쌍이다 (운영 열쇠와 다르다. 이 테스트는 실제로 알림을 보내지 않는다)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.push.vapid-public-key=BE27g2A3INJcdbcNcNA1D8Q618C3qW-IzP9Hhnf0BydOZ3KxxMbIQuQG3VNLhD9xl6Aa1sWD6-E__gfeI38DWQk",
        "app.push.vapid-private-key=Mnkv_zUZppzu9Ra0SWCsEKggzeBHFKMDmZqkNf9FHj8"})
class ReminderPagesTest {

    private static final String FORM_TOKEN = "a".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    private static final Requester REQUESTER = new Requester("198.51.100.61" , "JmTest/1.0");
    // 기기의 열쇠 모양만 맞춘 값 (65바이트로 0x04로 시작하는 점, 16바이트)
    private static final String P256DH = Base64.getUrlEncoder().withoutPadding().encodeToString(point());
    private static final String AUTH = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MealReminderRepository mealReminderRepository;

    @Autowired
    private PushSubscriptionRepository pushSubscriptionRepository;

    @Autowired
    private MealReminderSendRepository mealReminderSendRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 로그인해야_열리고_처음에는_꺼짐과_미리_정한_시각이다() throws Exception{
        mockMvc.perform(get("/me/account/reminders")).andExpect(redirectedUrl("/login"));
        Member member = save("jmremind01" , "알림시험하나");

        MvcResult page = mockMvc.perform(get("/me/account/reminders").cookie(login(member))).andExpect(status().isOk())
                .andExpect(view().name("member/account-reminders")).andReturn();

        ReminderForm form = (ReminderForm) page.getModelAndView().getModel().get("form");
        assertThat(form.isEnabled()).isFalse();
        assertThat(form.getBreakfastAt()).isEqualTo("08:00");
        assertThat(form.getLunchAt()).isEqualTo("12:00");
        assertThat(form.getDinnerAt()).isEqualTo("18:30");
        ReminderPage info = (ReminderPage) page.getModelAndView().getModel().get("page");
        assertThat(info.ready()).isTrue();
        assertThat(info.publicKey()).isEqualTo("BE27g2A3INJcdbcNcNA1D8Q618C3qW-IzP9Hhnf0BydOZ3KxxMbIQuQG3VNLhD9xl6Aa1sWD6-E__gfeI38DWQk");
        assertThat(info.devices()).isEmpty();
    }

    @Test
    void 저장하면_그대로_남고_끈_끼니는_시각을_비운다() throws Exception{
        Member member = save("jmremind02" , "알림시험둘");

        save(login(member) , "true" , "true" , false , "08:00" , true , "11:50" , true , "19:00")
                .andExpect(redirectedUrl("/me/account/reminders")).andExpect(flash().attributeExists("remindersNotice"));

        // 테스트는 요청과 한 트랜잭션이라, 저장한 줄을 DB에 먼저 내보낸 뒤 비운다 (운영은 요청이 끝날 때 내보낸다)
        entityManager.flush();
        entityManager.clear();
        MealReminder saved = mealReminderRepository.findById(member.getId()).orElseThrow();
        assertThat(saved.isEnabled()).isTrue();
        assertThat(saved.isHideNumbers()).isTrue();
        assertThat(saved.getBreakfastAt()).isNull();
        assertThat(saved.getLunchAt()).isEqualTo(LocalTime.of(11 , 50));
        assertThat(saved.getDinnerAt()).isEqualTo(LocalTime.of(19 , 0));
        // 다시 열면 끈 아침은 미리 정한 시각을 보이고 받기는 꺼져 있다
        MvcResult page = mockMvc.perform(get("/me/account/reminders").cookie(login(member))).andReturn();
        ReminderForm form = (ReminderForm) page.getModelAndView().getModel().get("form");
        assertThat(form.isBreakfastOn()).isFalse();
        assertThat(form.getBreakfastAt()).isEqualTo("08:00");
        assertThat(form.getLunchAt()).isEqualTo("11:50");
    }

    @Test
    void 틀린_시각은_저장하지_않고_칸에_알린다() throws Exception{
        Member member = save("jmremind03" , "알림시험셋");

        save(login(member) , "true" , "false" , true , "25:00" , true , "12:00" , true , "18:30")
                .andExpect(view().name("member/account-reminders"))
                .andExpect(model().attributeHasFieldErrors("form" , "breakfastAt"));

        assertThat(mealReminderRepository.findById(member.getId())).isEmpty();
    }

    @Test
    void 기기는_브라우저_회사의_푸시_서버만_받는다() throws Exception{
        Member member = save("jmremind04" , "알림시험넷");
        Cookie login = login(member);

        device(login , "https://fcm.googleapis.com/fcm/send/jm-one" , P256DH , AUTH).andExpect(status().isOk());
        device(login , "http://169.254.169.254/latest/meta-data/" , P256DH , AUTH).andExpect(status().isBadRequest());
        device(login , "https://push.example.com/x" , P256DH , AUTH).andExpect(status().isBadRequest());
        // 열쇠의 길이가 틀리다
        device(login , "https://fcm.googleapis.com/fcm/send/jm-two" , AUTH , AUTH).andExpect(status().isBadRequest());

        List<PushSubscription> mine = pushSubscriptionRepository.findByMemberIdOrderByIdAsc(member.getId());
        assertThat(mine).extracting(PushSubscription::getEndpoint).containsExactly("https://fcm.googleapis.com/fcm/send/jm-one");
    }

    @Test
    void 같은_기기를_다른_회원이_켜면_그_회원으로_옮기고_다섯_대를_넘으면_오래된_기기를_끊는다() throws Exception{
        Member first = save("jmremind05" , "알림시험다섯");
        Member second = save("jmremind05b" , "알림시험다섯둘");
        device(login(first) , "https://fcm.googleapis.com/fcm/send/jm-shared" , P256DH , AUTH).andExpect(status().isOk());
        device(login(second) , "https://fcm.googleapis.com/fcm/send/jm-shared" , P256DH , AUTH).andExpect(status().isOk());

        assertThat(pushSubscriptionRepository.countByMemberId(first.getId())).isZero();
        assertThat(pushSubscriptionRepository.countByMemberId(second.getId())).isEqualTo(1);

        Cookie login = login(second);
        for(int i = 1; i <= PushSubscription.MAX_PER_MEMBER; i++){
            device(login , "https://web.push.apple.com/jm-" + i , P256DH , AUTH).andExpect(status().isOk());
        }
        List<PushSubscription> mine = pushSubscriptionRepository.findByMemberIdOrderByIdAsc(second.getId());
        assertThat(mine).hasSize(PushSubscription.MAX_PER_MEMBER);
        assertThat(mine).extracting(PushSubscription::getEndpoint).doesNotContain("https://fcm.googleapis.com/fcm/send/jm-shared");
        assertThat(mine.get(0).getDevice()).isNotBlank();

        // 이 기기 끊기
        mockMvc.perform(csrf(post("/me/account/reminders/devices/remove")).cookie(login).param("endpoint" , "https://web.push.apple.com/jm-1"))
                .andExpect(status().isOk());
        assertThat(pushSubscriptionRepository.countByMemberId(second.getId())).isEqualTo(PushSubscription.MAX_PER_MEMBER - 1);
    }

    @Test
    void 숨긴_값이_없는_form은_받지_않는다() throws Exception{
        Cookie login = login(save("jmremind06" , "알림시험여섯"));
        for(String path : new String[] {"/me/account/reminders", "/me/account/reminders/devices", "/me/account/reminders/devices/remove",
                "/me/account/reminders/test"}){
            mockMvc.perform(post(path).cookie(login)).andExpect(status().isForbidden());
        }
    }

    @Test
    void 기기가_없으면_시험_알림을_보내지_않고_알린다() throws Exception{
        Cookie login = login(save("jmremind07" , "알림시험일곱"));

        mockMvc.perform(csrf(post("/me/account/reminders/test")).cookie(login))
                .andExpect(redirectedUrl("/me/account/reminders"))
                .andExpect(flash().attribute("remindersNotice" , "알림을 받을 기기가 없어요. 먼저 \"이 기기에서 알림 받기\"를 눌러 주세요."));
    }

    @Test
    void 탈퇴하면_알림_설정과_기기를_지운다() throws Exception{
        Member member = save("jmremind08" , "알림시험여덟");
        Cookie login = login(member);
        save(login , "true" , "false" , true , "08:00" , true , "12:00" , true , "18:30").andExpect(redirectedUrl("/me/account/reminders"));
        device(login , "https://fcm.googleapis.com/fcm/send/jm-gone" , P256DH , AUTH).andExpect(status().isOk());

        mealReminderSendRepository.saveAndFlush(new MealReminderSend(member.getId() , Meal.LUNCH , LocalDate.now() , Instant.now()));

        accountService.withdraw(member.getId() , PASSWORD , REQUESTER);

        entityManager.clear();
        assertThat(mealReminderRepository.findById(member.getId())).isEmpty();
        assertThat(pushSubscriptionRepository.countByMemberId(member.getId())).isZero();
        assertThat(mealReminderSendRepository.findAll()).noneMatch(send -> send.getMemberId().equals(member.getId()));
    }

    private Member save(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    private Cookie login(Member member){
        return new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
    }

    private ResultActions save(Cookie login , String enabled , String hide , boolean breakfastOn , String breakfastAt , boolean lunchOn ,
            String lunchAt , boolean dinnerOn , String dinnerAt) throws Exception{
        MockHttpServletRequestBuilder request = csrf(post("/me/account/reminders")).cookie(login)
                .param("enabled" , enabled).param("hideNumbers" , hide)
                .param("breakfastAt" , breakfastAt).param("lunchAt" , lunchAt).param("dinnerAt" , dinnerAt);
        if(breakfastOn){
            request.param("breakfastOn" , "true");
        }
        if(lunchOn){
            request.param("lunchOn" , "true");
        }
        if(dinnerOn){
            request.param("dinnerOn" , "true");
        }
        return mockMvc.perform(request);
    }

    private ResultActions device(Cookie login , String endpoint , String p256dh , String auth) throws Exception{
        return mockMvc.perform(csrf(post("/me/account/reminders/devices")).cookie(login).header("User-Agent" , "Mozilla/5.0 (Linux; Android 14)")
                .param("endpoint" , endpoint).param("p256dh" , p256dh).param("auth" , auth));
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }

    private static byte[] point(){
        byte[] point = new byte[65];
        point[0] = 0x04;
        return point;
    }
}
