package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import backend.mail.model.repository.MailEventRepository;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.EmailCodeTryRepository;
import backend.member.model.repository.PasswordResetRepository;
import backend.member.model.repository.PendingSignupRepository;
import backend.member.service.FindAccountService;
import backend.member.service.LoginService;
import backend.member.service.MemberCleaner;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 아이디 찾기와 비밀번호 찾기를 실제로 보내 보는 테스트 (JM-114)
// 메일은 보내지 않고(MockitoBean) 보내려던 코드를 꺼내 쓴다.
// 메일 횟수 제한(IP마다 한 시간 30통, MemberLimiter)을 다른 테스트와 나눠 쓰지 않게 테스트마다 IP를 달리한다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FindAccountPagesTest {

    private static final String FORM_TOKEN = "a".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    private static final String NEW_PASSWORD = "jjikmuk-5678";
    private static final Requester REQUESTER = new Requester("198.51.100.99" , "JmTest/1.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @Autowired
    private PendingSignupRepository pendingSignupRepository;

    @Autowired
    private PasswordResetRepository passwordResetRepository;

    @Autowired
    private EmailCodeTryRepository emailCodeTryRepository;

    @Autowired
    private MailEventRepository mailEventRepository;

    @Autowired
    private FindAccountService findAccountService;

    @Autowired
    private LoginService loginService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 아이디_찾기는_가입한_이메일이면_아이디를_아니면_계정이_없다는_안내를_보내고_화면은_같다() throws Exception{
        String ip = "198.51.100.41";
        save("jmtest41" , "jmtest41@example.com" , "찍먹시험사십일");

        // 이메일은 가입 때처럼 대소문자를 가리지 않는다
        mockMvc.perform(from(ip , findId("JmTest41@Example.com"))).andExpect(redirectedUrl("/find/id"))
                .andExpect(flash().attribute("sentTo" , "JmTest41@Example.com"));
        verify(mailer).sendLoginId("jmtest41@example.com" , "jmtest41");
        mockMvc.perform(from(ip , findId("nobody41@example.com"))).andExpect(redirectedUrl("/find/id"))
                .andExpect(flash().attribute("sentTo" , "nobody41@example.com"));
        verify(mailer).sendNoAccountForId("nobody41@example.com");
        verify(mailer , never()).sendLoginId(eq("nobody41@example.com") , any());

        // 이메일 모양이 아니면 보내지 않는다
        mockMvc.perform(from(ip , findId("not-an-email"))).andExpect(view().name("member/find-id"))
                .andExpect(model().attributeHasFieldErrors("form" , "email"));
        mockMvc.perform(get("/find/id")).andExpect(status().isOk()).andExpect(view().name("member/find-id"));
    }

    // 남의 메일함을 채우지 못하게 가입 메일과 같은 한도를 쓴다: 같은 이메일로 IP마다 하루 10통, 이메일 전체로 30통
    // 남이 IP 하나로 10통을 다 써도 주인은 다른 IP에서 비밀번호 찾기 메일을 받는다 (12-08 전에는 이메일 전체 10통 하나라 막혔다)
    @Test
    void 같은_이메일로는_IP마다_하루_10통_모두_30통까지만_보낸다() throws Exception{
        for(int i = 1; i <= 10; i++){
            mockMvc.perform(from("198.51.100.142" , findId("jmtest42@example.com"))).andExpect(redirectedUrl("/find/id"));
        }
        mockMvc.perform(from("198.51.100.142" , findId("jmtest42@example.com"))).andExpect(view().name("member/find-id"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "email" , "limited"));
        // 다른 IP에서는 보낸다
        mockMvc.perform(from("198.51.100.143" , findPassword("jmtest42" , "jmtest42@example.com"))).andExpect(redirectedUrl("/find/password/code"));
        verify(mailer).sendNoAccountForPassword("jmtest42@example.com");

        // 이메일 전체로는 30통: 둘째 IP가 9통을 더 보내고 셋째 IP가 10통을 보내면 넷째 IP도 막힌다
        for(int i = 1; i <= 9; i++){
            mockMvc.perform(from("198.51.100.143" , findId("jmtest42@example.com"))).andExpect(redirectedUrl("/find/id"));
        }
        for(int i = 1; i <= 10; i++){
            mockMvc.perform(from("198.51.100.144" , findId("jmtest42@example.com"))).andExpect(redirectedUrl("/find/id"));
        }
        mockMvc.perform(from("198.51.100.145" , findPassword("jmtest42" , "jmtest42@example.com"))).andExpect(view().name("member/find-password"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "email" , "limited"));
        verify(mailer , times(29)).sendNoAccountForId("jmtest42@example.com");
        verify(mailer , times(1)).sendNoAccountForPassword(any());
    }

    // 같은 이메일의 코드는 IP마다 하루 10번까지 넣는다. 찾기를 새로 시작해 새 코드를 받아도 같이 센다 (12-08 전에는 하루 50번)
    // 남이 한 IP에서 다 써도 주인은 자기 IP에서 코드를 넣는다
    @Test
    void 같은_이메일의_코드는_IP마다_하루_10번까지_넣는다() throws Exception{
        save("jmtest52" , "jmtest52@example.com" , "찍먹시험오십이");
        String other = "198.51.100.152";
        for(int round = 1; round <= 2; round++){
            Cookie ticket = start(other , "jmtest52" , "jmtest52@example.com");
            for(int i = 1; i <= 5; i++){
                // 6자리가 아닌 값은 어떤 코드와도 맞지 않는다
                confirm(other , ticket , "x").andExpect(flash().attributeExists("codeError"));
            }
        }
        Cookie third = start(other , "jmtest52" , "jmtest52@example.com");
        confirm(other , third , "x").andExpect(flash().attribute("codeError" , "오늘은 코드를 여러 번 넣어서 더 넣을 수 없어요. 내일 다시 해 주세요."));
        // 맞는 코드라도 그 IP에서는 오늘 더 넣을 수 없다
        confirm(other , third , sentPasswordCodes("jmtest52@example.com" , 3))
                .andExpect(flash().attribute("codeError" , "오늘은 코드를 여러 번 넣어서 더 넣을 수 없어요. 내일 다시 해 주세요."));

        // 주인은 다른 IP에서 코드를 맞힌다
        Cookie mine = start("198.51.100.153" , "jmtest52" , "jmtest52@example.com");
        confirm("198.51.100.153" , mine , sentPasswordCodes("jmtest52@example.com" , 4)).andExpect(redirectedUrl("/find/password/new"));
        assertThat(triesOf("jmtest52@example.com" , other)).isEqualTo(12);
        assertThat(triesOf("jmtest52@example.com" , "198.51.100.153")).isEqualTo(1);
        // 이메일 전체는 IP 한도 안에서 넣은 것만 센다 (10번과 주인의 1번)
        assertThat(triesOf("jmtest52@example.com" , "")).isEqualTo(11);
    }

    // 이메일 전체로는 하루 30번. 맞는 계정이 없는 찾기도 똑같이 센다 (걸리는지로 아이디와 이메일이 맞는지 드러나지 않게)
    // 하루가 지나면 다시 1부터 센다
    @Test
    void 같은_이메일의_코드는_모두_하루_30번까지_넣고_맞는_계정이_없어도_같다() throws Exception{
        String email = "nobody53@example.com";
        for(String ip : new String[] {"198.51.100.154", "198.51.100.155", "198.51.100.156"}){
            for(int round = 1; round <= 2; round++){
                Cookie ticket = start(ip , "nobody53" , email);
                for(int i = 1; i <= 5; i++){
                    confirm(ip , ticket , "x").andExpect(flash().attributeExists("codeError"));
                }
            }
        }
        assertThat(triesOf(email , "")).isEqualTo(30);
        Cookie fourth = start("198.51.100.157" , "nobody53" , email);
        confirm("198.51.100.157" , fourth , "x")
                .andExpect(flash().attribute("codeError" , "오늘은 코드를 여러 번 넣어서 더 넣을 수 없어요. 내일 다시 해 주세요."));

        // 세기 시작한 지 하루가 지나면 다시 넣을 수 있다
        jdbcTemplate.update("UPDATE email_code_tries SET window_start = window_start - INTERVAL 1 DAY WHERE email = ?" , email);
        confirm("198.51.100.157" , fourth , "x").andExpect(flash().attribute("codeError" , "코드가 달라요. 앞으로 3번 더 넣을 수 있어요."));
        assertThat(triesOf(email , "")).isEqualTo(1);
    }

    @Test
    void 비밀번호_찾기는_코드를_맞히면_새_비밀번호를_정하고_그_계정의_로그인을_모두_끊는다() throws Exception{
        String ip = "198.51.100.44";
        Member member = save("jmtest44" , "jmtest44@example.com" , "찍먹시험사십사");
        // 10번 틀려 막힌 계정이고, 다른 기기 둘에 로그인해 둔 채다
        jdbcTemplate.update("UPDATE members SET failed_logins = 10, locked_at = UTC_TIMESTAMP(6) WHERE id = ?" , member.getId());
        String phone = loginService.start(member.getId() , true , REQUESTER);
        String laptop = loginService.start(member.getId() , true , REQUESTER);
        entityManager.clear();

        // 아이디는 로그인처럼 대문자와 앞뒤 빈칸을 가리지 않는다
        Cookie ticket = start(ip , " JmTest44 " , "jmtest44@example.com");
        String code = sentPasswordCode("jmtest44@example.com");
        // 코드를 넣기 전에는 새 비밀번호를 정할 수 없다
        mockMvc.perform(get("/find/password/new").cookie(ticket)).andExpect(redirectedUrl("/find/password/code"));
        mockMvc.perform(from(ip , newPassword(ticket , NEW_PASSWORD , NEW_PASSWORD , true))).andExpect(redirectedUrl("/find/password/code"));
        mockMvc.perform(get("/find/password/code").cookie(ticket)).andExpect(view().name("member/find-password-code"))
                .andExpect(model().attribute("email" , "jmtest44@example.com"));

        String wrong = code.equals("000000") ? "111111" : "000000";
        confirm(ticket , wrong).andExpect(redirectedUrl("/find/password/code"))
                .andExpect(flash().attribute("codeError" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요."));
        // 맞히면 찾기표가 새것으로 바뀐다. 앞의 찾기표로는 더 갈 수 없다 (남이 심어 둔 찾기표를 막는다)
        Cookie verified = confirmed(ticket , code);
        assertThat(verified.getValue()).isNotEqualTo(ticket.getValue());
        assertThat(verified.getMaxAge()).isEqualTo(3600);
        mockMvc.perform(get("/find/password/new").cookie(ticket)).andExpect(redirectedUrl("/find/password"));
        confirm(ticket , code).andExpect(redirectedUrl("/find/password"));
        // 맞힌 뒤에 코드 화면을 열거나 코드를 다시 넣으면 새 비밀번호 화면으로 보낸다 (찾기표는 그대로)
        mockMvc.perform(get("/find/password/code").cookie(verified)).andExpect(redirectedUrl("/find/password/new"));
        MvcResult again = confirm(verified , code).andExpect(redirectedUrl("/find/password/new")).andReturn();
        assertThat(again.getResponse().getCookie("jm_reset")).isNull();
        // 새 비밀번호 화면은 어느 아이디의 비밀번호인지 보여 준다
        mockMvc.perform(get("/find/password/new").cookie(verified)).andExpect(view().name("member/find-password-new"))
                .andExpect(model().attribute("loginId" , "jmtest44"));

        // 두 칸이 다르거나 짧으면 다시 적는다
        mockMvc.perform(from(ip , newPassword(verified , NEW_PASSWORD , "jjikmuk-0000" , false))).andExpect(view().name("member/find-password-new"))
                .andExpect(model().attributeHasFieldErrors("form" , "passwordSame")).andExpect(model().attribute("loginId" , "jmtest44"));
        mockMvc.perform(from(ip , newPassword(verified , "short" , "short" , false))).andExpect(model().attributeHasFieldErrors("form" , "password"));

        MvcResult done = mockMvc.perform(from(ip , newPassword(verified , NEW_PASSWORD , NEW_PASSWORD , false)))
                .andExpect(redirectedUrl("/me/account"))
                .andExpect(flash().attribute("accountNotice" , "새 비밀번호를 정했어요. 다른 기기의 로그인은 모두 끊었어요."))
                .andReturn();
        entityManager.clear();
        Member after = memberRepository.findById(member.getId()).orElseThrow();
        assertThat(passwordEncoder.matches(NEW_PASSWORD , after.getPasswordHash())).isTrue();
        assertThat(after.getFailedLogins()).isZero();
        assertThat(after.getLockedAt()).isNull();
        // 다른 기기의 로그인은 끊기고, 이 브라우저는 로그인 유지를 끈 채 로그인했다 (브라우저를 닫으면 사라지는 쿠키)
        assertThat(loginService.find(phone)).isEmpty();
        assertThat(loginService.find(laptop)).isEmpty();
        Cookie login = done.getResponse().getCookie("jm_login");
        assertThat(login.getMaxAge()).isEqualTo(-1);
        assertThat(loginService.find(login.getValue())).isPresent();
        assertThat(done.getResponse().getCookie("jm_reset").getMaxAge()).isZero();
        assertThat(passwordResetRepository.findAll()).noneMatch(reset -> member.getId().equals(reset.getMemberId()));
        assertThat(eventsOf(member.getId())).containsExactly("LOGIN" , "LOGIN" , "PASSWORD_FIND" , "PASSWORD_RESET" , "LOGIN");

        // 다 쓴 찾기표로는 다시 바꿀 수 없다. 단추를 또 누른 것이면 로그인 화면에서 까닭을 알린다
        MvcResult used = mockMvc.perform(from(ip , newPassword(verified , "jjikmuk-9999" , "jjikmuk-9999" , true)))
                .andExpect(redirectedUrl("/login"))
                .andExpect(flash().attribute("loginNotice" , "비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.")).andReturn();
        assertThat(used.getResponse().getCookie("jm_reset").getMaxAge()).isZero();
        mockMvc.perform(get("/find/password/new").cookie(verified)).andExpect(redirectedUrl("/find/password"));
        // 막혔던 계정이 새 비밀번호로 로그인된다
        mockMvc.perform(from(ip , csrf(post("/login")).param("loginId" , "jmtest44").param("password" , NEW_PASSWORD).param("keep" , "true")))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void 아이디와_이메일이_맞지_않으면_코드_대신_안내가_가고_어떤_코드도_맞지_않는다() throws Exception{
        String ip = "198.51.100.45";
        Member member = save("jmtest45" , "jmtest45@example.com" , "찍먹시험사십오");

        // 아이디는 맞고 이메일이 다르다: 넣은 이메일로 안내가 간다
        Cookie ticket = start(ip , "jmtest45" , "other45@example.com");
        verify(mailer).sendNoAccountForPassword("other45@example.com");
        // 이메일은 맞고 아이디가 다르다
        start(ip , "nobody45" , "jmtest45@example.com");
        verify(mailer).sendNoAccountForPassword("jmtest45@example.com");
        verify(mailer , never()).sendPasswordCode(any() , any());
        // 코드 화면도 같다
        mockMvc.perform(get("/find/password/code").cookie(ticket)).andExpect(view().name("member/find-password-code"))
                .andExpect(model().attribute("email" , "other45@example.com"));

        // 보내지 않은 코드를 맞혀도 틀린 것으로 한다 (새 비밀번호를 정할 회원이 없다)
        jdbcTemplate.update("UPDATE password_resets SET code_hash = ? WHERE ticket_hash = ?" ,
                MemberTokens.sha256(ticket.getValue() + ":123456") , MemberTokens.sha256(ticket.getValue()));
        entityManager.clear();
        confirm(ticket , "123456").andExpect(flash().attribute("codeError" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요."));
        mockMvc.perform(get("/find/password/new").cookie(ticket)).andExpect(redirectedUrl("/find/password/code"));
        // 다시 받기도 코드 대신 안내를 다시 보낸다. 화면의 말은 "코드를"이 아니라 "메일을"
        moveReset(ticket , "code_sent_at" , Duration.ofSeconds(61));
        resend(ip , ticket).andExpect(flash().attribute("codeNotice" , "메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요."));
        verify(mailer , times(2)).sendNoAccountForPassword("other45@example.com");
        // 기록에는 회원 번호 없이 남는다
        assertThat(eventsOf(member.getId())).isEmpty();
        assertThat(jdbcTemplate.queryForList("SELECT type FROM user_events WHERE ip = ? AND member_id IS NULL" , String.class , ip))
                .containsExactly("PASSWORD_FIND" , "PASSWORD_FIND");
    }

    @Test
    void 코드는_다섯_번_틀리면_쓸_수_없고_다시_받기는_1분_뒤에_하고_맞힌_뒤에는_다시_받지_않는다() throws Exception{
        String ip = "198.51.100.47";
        save("jmtest47" , "jmtest47@example.com" , "찍먹시험사십칠");
        Cookie ticket = start(ip , "jmtest47" , "jmtest47@example.com");
        String code = sentPasswordCode("jmtest47@example.com");
        String wrong = code.equals("000000") ? "111111" : "000000";

        for(int left = 4; left >= 1; left--){
            confirm(ticket , wrong).andExpect(flash().attribute("codeError" , "코드가 달라요. 앞으로 " + left + "번 더 넣을 수 있어요."));
        }
        confirm(ticket , wrong).andExpect(flash().attribute("codeError" , "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요."));
        confirm(ticket , code).andExpect(flash().attribute("codeError" , "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요."));

        resend(ip , ticket).andExpect(flash().attribute("codeError" , "코드를 보낸 지 얼마 안 됐어요. 1분 뒤에 다시 받아 주세요."));
        moveReset(ticket , "code_sent_at" , Duration.ofSeconds(61));
        resend(ip , ticket).andExpect(flash().attribute("codeNotice" , "메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요."));
        String again = sentPasswordCodes("jmtest47@example.com" , 2);
        Cookie verified = confirmed(ticket , again);

        // 맞힌 뒤에는 다시 받지 않고 코드 화면이 새 비밀번호 화면으로 보낸다
        moveReset(verified , "code_sent_at" , Duration.ofSeconds(61));
        resend(ip , verified).andExpect(redirectedUrl("/find/password/code")).andExpect(flash().attributeCount(0));
        verify(mailer , times(2)).sendPasswordCode(eq("jmtest47@example.com") , any());
    }

    // 다시 받기는 처음 것까지 다섯 통이다 (가입과 같다)
    @Test
    void 코드는_다섯_통까지만_보낸다() throws Exception{
        String ip = "198.51.100.49";
        save("jmtest49" , "jmtest49@example.com" , "찍먹시험사십구");
        Cookie ticket = start(ip , "jmtest49" , "jmtest49@example.com");
        jdbcTemplate.update("UPDATE password_resets SET sends = 5, code_sent_at = code_sent_at - INTERVAL 61 SECOND WHERE ticket_hash = ?" ,
                MemberTokens.sha256(ticket.getValue()));
        entityManager.clear();

        resend(ip , ticket).andExpect(flash().attribute("codeError" , "코드를 여러 번 보내서 더 보낼 수 없어요. 나중에 비밀번호 찾기를 다시 해 주세요."));
        verify(mailer , times(1)).sendPasswordCode(eq("jmtest49@example.com") , any());
    }

    @Test
    void 코드는_10분_안에_넣고_코드를_맞힌_지_10분이_지나면_처음부터_다시_한다() throws Exception{
        String ip = "198.51.100.46";
        save("jmtest46" , "jmtest46@example.com" , "찍먹시험사십육");
        Cookie ticket = start(ip , "jmtest46" , "jmtest46@example.com");
        // 10분이 지난 코드는 맞아도 쓸 수 없다
        moveReset(ticket , "code_expires_at" , Duration.ofMinutes(11));
        confirm(ticket , sentPasswordCode("jmtest46@example.com"))
                .andExpect(flash().attribute("codeError" , "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요."));
        moveReset(ticket , "code_sent_at" , Duration.ofSeconds(61));
        resend(ip , ticket).andExpect(flash().attribute("codeNotice" , "메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요."));
        Cookie verified = confirmed(ticket , sentPasswordCodes("jmtest46@example.com" , 2));
        // 꼭 10분이 아니라 10분 1초를 옮긴다: 다른 단계(61초, 11분)처럼 경계를 비켜 가서 작은 시계 흔들림에 갈리지 않게 (JM-139)
        // 찾은 문제 2026-12-10-find-password-test-failed-once: 꼭 10분을 옮겼을 때 전체 테스트에서 한 번 실패했다
        moveReset(verified , "verified_at" , Duration.ofMinutes(10).plusSeconds(1));

        MvcResult expired = mockMvc.perform(get("/find/password/new").cookie(verified)).andExpect(redirectedUrl("/find/password"))
                .andExpect(flash().attribute("findError" , "코드를 확인한 지 10분이 지났어요. 처음부터 다시 해 주세요.")).andReturn();
        assertThat(expired.getResponse().getCookie("jm_reset").getMaxAge()).isZero();
        assertThat(findAccountService.find(verified.getValue())).isEmpty();
        // 지운 뒤에 새 비밀번호를 보내면 로그인 화면으로 간다 (찾기표만 남은 경우와 같다)
        mockMvc.perform(from(ip , newPassword(verified , NEW_PASSWORD , NEW_PASSWORD , true))).andExpect(redirectedUrl("/login"));
    }

    // 다른 브라우저에서 같은 계정의 찾기를 하나 더 했어도, 한쪽에서 새 비밀번호를 정하면 다른 쪽은 지워진다.
    // 이 브라우저에 다른 회원의 로그인이 있었으면 그 로그인을 끝내고 이 회원으로 로그인한다
    @Test
    void 새_비밀번호를_정하면_같은_계정의_다른_찾기는_지우고_이_브라우저의_다른_로그인은_끝낸다() throws Exception{
        String ip = "198.51.100.50";
        Member member = save("jmtest50" , "jmtest50@example.com" , "찍먹시험오십");
        Member other = save("jmtest50b" , "jmtest50b@example.com" , "찍먹시험오십비");
        Cookie otherLogin = new Cookie("jm_login" , loginService.start(other.getId() , true , REQUESTER));

        Cookie first = start(ip , "jmtest50" , "jmtest50@example.com");
        Cookie second = start(ip , "jmtest50" , "jmtest50@example.com");
        ArgumentCaptor<String> codes = ArgumentCaptor.forClass(String.class);
        verify(mailer , times(2)).sendPasswordCode(eq("jmtest50@example.com") , codes.capture());
        Cookie firstVerified = confirmed(first , codes.getAllValues().get(0));
        Cookie secondVerified = confirmed(second , codes.getAllValues().get(1));

        MvcResult done = mockMvc.perform(from(ip , newPassword(firstVerified , NEW_PASSWORD , NEW_PASSWORD , true).cookie(otherLogin)))
                .andExpect(redirectedUrl("/me/account")).andReturn();
        // 로그인 유지를 켜서 30일짜리 쿠키
        Cookie login = done.getResponse().getCookie("jm_login");
        assertThat(login.getMaxAge()).isEqualTo(30 * 24 * 60 * 60);
        assertThat(loginService.find(login.getValue()).orElseThrow().id()).isEqualTo(member.getId());
        assertThat(loginService.find(otherLogin.getValue())).isEmpty();
        assertThat(eventsOf(other.getId())).containsExactly("LOGIN" , "LOGOUT");

        // 다른 브라우저의 찾기는 지워졌다: 새 비밀번호를 보내면 로그인 화면에서 까닭을 알리고, 비밀번호는 먼저 정한 것 그대로다
        assertThat(findAccountService.find(secondVerified.getValue())).isEmpty();
        mockMvc.perform(from(ip , newPassword(secondVerified , "jjikmuk-9999" , "jjikmuk-9999" , false))).andExpect(redirectedUrl("/login"))
                .andExpect(flash().attribute("loginNotice" , "비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요."));
        entityManager.clear();
        assertThat(passwordEncoder.matches(NEW_PASSWORD , memberRepository.findById(member.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    // 비밀번호를 맞춰 보는 0.1초쯤 사이에 비밀번호 찾기가 새 비밀번호를 정하면, 옛 비밀번호로 맞춘 로그인은 만들지 않는다
    // (새 비밀번호를 정할 때 지운 "모든 로그인"을 옛 비밀번호의 로그인이 뒤늦게 피해 가지 못하게. LoginService.start)
    @Test
    void 맞춰_본_뒤에_비밀번호가_바뀌었으면_로그인을_만들지_않는다(){
        Member member = save("jmtest51" , "jmtest51@example.com" , "찍먹시험오십일");
        LoginService.Result checked = loginService.login("jmtest51" , PASSWORD , REQUESTER);
        assertThat(checked.outcome()).isEqualTo(LoginService.Outcome.OK);

        jdbcTemplate.update("UPDATE members SET password_hash = ? WHERE id = ?" , passwordEncoder.encode(NEW_PASSWORD) , member.getId());
        assertThat(loginService.start(member.getId() , checked.passwordHash() , true , REQUESTER)).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM member_logins WHERE member_id = ?" , Integer.class , member.getId())).isZero();

        // 바뀌지 않았으면 만든다. 시각은 JPA로 저장한 줄처럼 UTC로 들어가고, 로그인 유지를 끄면 12시간이다
        LoginService.Result again = loginService.login("jmtest51" , NEW_PASSWORD , REQUESTER);
        String token = loginService.start(member.getId() , again.passwordHash() , false , REQUESTER).orElseThrow();
        assertThat(loginService.find(token).orElseThrow().id()).isEqualTo(member.getId());
        assertThat(jdbcTemplate.queryForObject("SELECT ABS(TIMESTAMPDIFF(SECOND, created_at, UTC_TIMESTAMP(6))) FROM member_logins WHERE token_hash = ?" ,
                Long.class , MemberTokens.sha256(token))).isLessThan(60);
        assertThat(jdbcTemplate.queryForObject("SELECT TIMESTAMPDIFF(MINUTE, created_at, expires_at) FROM member_logins WHERE token_hash = ?" ,
                Long.class , MemberTokens.sha256(token))).isEqualTo(12 * 60);
        assertThat(eventsOf(member.getId())).containsExactly("LOGIN_WRONG" , "LOGIN");
    }

    @Test
    void 찾기표가_없거나_엉뚱하면_처음_화면으로_간다() throws Exception{
        Cookie wrong = new Cookie("jm_reset" , "c".repeat(64));
        for(Cookie ticket : new Cookie[] {wrong, new Cookie("jm_reset" , "not-a-ticket")}){
            mockMvc.perform(get("/find/password/code").cookie(ticket)).andExpect(redirectedUrl("/find/password"));
            mockMvc.perform(get("/find/password/new").cookie(ticket)).andExpect(redirectedUrl("/find/password"));
            confirm(ticket , "123456").andExpect(redirectedUrl("/find/password"));
        }
        mockMvc.perform(get("/find/password/code")).andExpect(redirectedUrl("/find/password"));
        mockMvc.perform(get("/find/password")).andExpect(status().isOk()).andExpect(view().name("member/find-password"));
    }

    // 다른 사이트가 보낸 form에는 쿠키와 같은 값을 넣을 수 없다 (MemberPageInterceptor)
    @Test
    void 숨긴_값이_없거나_쿠키와_다른_form은_받지_않는다() throws Exception{
        for(String path : new String[] {"/find/id", "/find/password", "/find/password/code", "/find/password/code/resend", "/find/password/new"}){
            mockMvc.perform(post(path)).andExpect(status().isForbidden());
            mockMvc.perform(post(path).cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , "b".repeat(64))).andExpect(status().isForbidden());
        }
    }

    @Test
    void 하루가_지난_찾기는_지운다(){
        Requester requester = new Requester("198.51.100.48" , "JmTest/1.0");
        String old = findAccountService.startPasswordFind("nobody48" , "jmtest48a@example.com" , requester).ticket();
        String fresh = findAccountService.startPasswordFind("nobody48" , "jmtest48b@example.com" , requester).ticket();
        jdbcTemplate.update("UPDATE password_resets SET created_at = created_at - INTERVAL 1 DAY WHERE ticket_hash = ?" , MemberTokens.sha256(old));

        // 운영에서 한 시간마다 도는 지우기를 직접 부른다 (테스트에서는 일정이 꺼져 있다)
        new MemberCleaner(pendingSignupRepository , passwordResetRepository , emailCodeTryRepository , memberLoginRepository ,
                mailEventRepository)
                .clean();

        assertThat(findAccountService.find(old)).isEmpty();
        assertThat(findAccountService.find(fresh)).isPresent();
    }

    @Test
    void 하루가_지난_코드_횟수는_지운다(){
        // 하루 전 줄은 1분 더 앞으로 넣는다: 넣는 시각은 DB 시계, 지우는 기준은 앱 시계라 둘이 몇 ms만 어긋나도 경계에 걸린다
        // (12-08 전체 시험에서 한 번 실패, 두 시계의 어긋남으로 본다. 앱은 시각을 모두 앱 시계로 정해서 이 어긋남과 상관없다)
        jdbcTemplate.update("INSERT INTO email_code_tries (email, ip, window_start, tries) VALUES (?, '', UTC_TIMESTAMP(6) - INTERVAL 1 DAY - INTERVAL 1 MINUTE, 3)" ,
                "jmtest54a@example.com");
        jdbcTemplate.update("INSERT INTO email_code_tries (email, ip, window_start, tries) VALUES (?, '', UTC_TIMESTAMP(6), 3)" ,
                "jmtest54b@example.com");

        new MemberCleaner(pendingSignupRepository , passwordResetRepository , emailCodeTryRepository , memberLoginRepository ,
                mailEventRepository).clean();

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM email_code_tries WHERE email = ?" , Integer.class , "jmtest54a@example.com"))
                .isZero();
        assertThat(triesOf("jmtest54b@example.com" , "")).isEqualTo(3);
    }

    private Member save(String loginId , String email , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , email , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 비밀번호 찾기를 시작하고 찾기표 쿠키를 돌려준다
    private Cookie start(String ip , String loginId , String email) throws Exception{
        return mockMvc.perform(from(ip , findPassword(loginId , email))).andExpect(redirectedUrl("/find/password/code"))
                .andReturn().getResponse().getCookie("jm_reset");
    }

    private ResultActions confirm(Cookie ticket , String code) throws Exception{
        return mockMvc.perform(csrf(post("/find/password/code")).cookie(ticket).param("code" , code));
    }

    // 이 IP에서 코드를 넣는다
    private ResultActions confirm(String ip , Cookie ticket , String code) throws Exception{
        return mockMvc.perform(from(ip , csrf(post("/find/password/code")).cookie(ticket).param("code" , code)));
    }

    // 이 이메일과 IP의 코드를 넣어 본 횟수 (ip가 빈 값이면 이메일 전체)
    private int triesOf(String email , String ip){
        return jdbcTemplate.queryForObject("SELECT tries FROM email_code_tries WHERE email = ? AND ip = ?" , Integer.class , email , ip);
    }

    // 코드를 맞히고 새로 받은 찾기표 쿠키를 돌려준다
    private Cookie confirmed(Cookie ticket , String code) throws Exception{
        Cookie verified = confirm(ticket , code).andExpect(redirectedUrl("/find/password/new")).andReturn().getResponse().getCookie("jm_reset");
        assertThat(verified).isNotNull();
        return verified;
    }

    private ResultActions resend(String ip , Cookie ticket) throws Exception{
        return mockMvc.perform(from(ip , csrf(post("/find/password/code/resend")).cookie(ticket)));
    }

    private static MockHttpServletRequestBuilder findId(String email){
        return csrf(post("/find/id")).param("email" , email);
    }

    private static MockHttpServletRequestBuilder findPassword(String loginId , String email){
        return csrf(post("/find/password")).param("loginId" , loginId).param("email" , email);
    }

    private static MockHttpServletRequestBuilder newPassword(Cookie ticket , String password , String again , boolean keep){
        return csrf(post("/find/password/new")).cookie(ticket).param("password" , password).param("passwordAgain" , again)
                .param("keep" , String.valueOf(keep));
    }

    private String sentPasswordCode(String email){
        return sentPasswordCodes(email , 1);
    }

    // 이 이메일로 코드를 times번 보냈는지 보고 마지막 코드를 돌려준다
    private String sentPasswordCodes(String email , int times){
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer , times(times)).sendPasswordCode(eq(email) , code.capture());
        return code.getValue();
    }

    // 이 찾기의 시각 칸 하나를 과거로 옮긴다
    // 바뀐 줄이 꼭 1줄인지 본다: 옮길 줄을 찾지 못하면(0줄) 뒤의 단계가 아니라 여기서 실패하게 (JM-139)
    private void moveReset(Cookie ticket , String column , Duration back){
        int moved = jdbcTemplate.update("UPDATE password_resets SET " + column + " = " + column + " - INTERVAL ? SECOND WHERE ticket_hash = ?" ,
                back.toSeconds() , MemberTokens.sha256(ticket.getValue()));
        assertThat(moved).as("옮긴 줄 수 (" + column + ")").isOne();
        entityManager.clear();
    }

    // 이 회원의 기록 종류를 남긴 차례대로
    private List<String> eventsOf(Long memberId){
        return jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? ORDER BY id" , String.class , memberId);
    }

    // 이 IP와 User-Agent에서 보낸 요청으로 바꾼다
    private static MockHttpServletRequestBuilder from(String ip , MockHttpServletRequestBuilder builder){
        return builder.header("User-Agent" , "JmTest/44").with(request -> {
            request.setRemoteAddr(ip);
            return request;
        });
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
