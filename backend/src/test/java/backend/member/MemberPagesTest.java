package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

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
import backend.member.service.LoginIdKeys;
import backend.member.service.LoginService;
import backend.member.service.MemberCleaner;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import backend.userevent.model.repository.UserEventRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 가입, 코드 확인, 로그인, 로그아웃을 실제로 보내 보는 테스트 (JM-114)
// 메일은 보내지 않고(MockitoBean) 보내려던 코드를 꺼내 쓴다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberPagesTest {

    private static final String FORM_TOKEN = "a".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 테스트가 서비스를 바로 부를 때의 요청한 쪽 (198.51.100.0/24는 문서용으로 남겨 둔 IP 대역)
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
    private LoginService loginService;

    @Autowired
    private LoginIdKeys loginIdKeys;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private UserEventRepository userEventRepository;

    @Autowired
    private MailEventRepository mailEventRepository;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 가입하면_코드를_보내고_코드가_맞으면_회원이_되어_로그인한_채_피드로_간다() throws Exception{
        Cookie ticket = signup("jmtest01" , "JmTest01@Example.com" , "  찍먹시험일  ");

        // 코드를 넣기 전에는 회원이 아니다
        assertThat(memberRepository.findByLoginId("jmtest01")).isEmpty();
        String code = sentCode("jmtest01@example.com");
        assertThat(code).matches("[0-9]{6}");
        mockMvc.perform(get("/signup/code").cookie(ticket))
                .andExpect(status().isOk())
                .andExpect(view().name("member/signup-code"))
                .andExpect(model().attribute("email" , "jmtest01@example.com"));

        MvcResult done = confirm(ticket , code).andExpect(redirectedUrl("/")).andReturn();

        Member member = memberRepository.findByLoginId("jmtest01").orElseThrow();
        assertThat(member.getEmail()).isEqualTo("jmtest01@example.com");
        assertThat(member.getNickname()).isEqualTo("찍먹시험일");
        assertThat(passwordEncoder.matches(PASSWORD , member.getPasswordHash())).isTrue();
        assertThat(pendingSignupRepository.findByTicketHash(MemberTokens.sha256(ticket.getValue()))).isEmpty();

        // 30일짜리 쿠키이고 DB에는 값이 아니라 해시가 있다
        Cookie login = done.getResponse().getCookie("jm_login");
        assertThat(login.getMaxAge()).isEqualTo((int) Duration.ofDays(30).toSeconds());
        assertThat(login.isHttpOnly()).isTrue();
        assertThat(login.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(memberLoginRepository.findAll()).anySatisfy(row -> {
            assertThat(row.getMemberId()).isEqualTo(member.getId());
            assertThat(row.getTokenHash()).isEqualTo(MemberTokens.sha256(login.getValue()));
        });
        mockMvc.perform(get("/").cookie(login)).andExpect(request().attribute("loginMember" , loginService.find(login.getValue()).orElseThrow()));
        mockMvc.perform(get("/me/account").cookie(login)).andExpect(status().isOk()).andExpect(view().name("member/account"));
        // 로그인한 사람에게 가입과 로그인 화면은 필요 없다
        mockMvc.perform(get("/login").cookie(login)).andExpect(redirectedUrl("/"));
        mockMvc.perform(get("/signup").cookie(login)).andExpect(redirectedUrl("/"));
    }

    @Test
    void 잘못된_값으로는_가입할_수_없다() throws Exception{
        long before = pendingSignupRepository.count();

        mockMvc.perform(csrf(post("/signup")).param("loginId" , "Jm 1").param("email" , "메일@example.com").param("password" , "짧다").param("nickname" , " "))
                .andExpect(status().isOk())
                .andExpect(view().name("member/signup"))
                .andExpect(model().attributeHasFieldErrors("form" , "loginId" , "email" , "password" , "nickname" , "over14"));
        // 한글 25자는 75바이트라 BCrypt가 다 읽지 못한다
        mockMvc.perform(signupForm("jmtest02" , "jmtest02@example.com" , "가".repeat(25) , "찍먹시험이"))
                .andExpect(model().attributeHasFieldErrors("form" , "passwordFits"));
        // 칸이 아예 없는 요청도 500이 아니라 다시 보여 준다 (JM-107)
        mockMvc.perform(csrf(post("/signup"))).andExpect(status().isOk()).andExpect(view().name("member/signup"));

        assertThat(pendingSignupRepository.count()).isEqualTo(before);
        verify(mailer , never()).sendSignupCode(any() , any());
    }

    @Test
    void 회원이_쓰는_아이디와_닉네임으로는_가입할_수_없고_닉네임은_대소문자를_가리지_않는다() throws Exception{
        save("jmtest03" , "jmtest03@example.com" , "JjikTest");

        mockMvc.perform(signupForm("jmtest03" , "new03@example.com" , PASSWORD , "찍먹시험삼"))
                .andExpect(model().attributeHasFieldErrors("form" , "loginId"));
        mockMvc.perform(signupForm("jmtest04" , "new04@example.com" , PASSWORD , " jjiktest "))
                .andExpect(model().attributeHasFieldErrors("form" , "nickname"));
        verify(mailer , never()).sendSignupCode(any() , any());
    }

    // 가입 시작은 아이디와 닉네임이 있는지 보기 전에 IP마다 한 시간 60번까지 센다 (JM-156)
    // 다른 회원이 쓰는 아이디로 거듭 보내면 60번째까지는 아이디 칸의 문구이고, 61번째부터는 이메일 칸의 한도 문구다
    @Test
    void 가입_시작은_IP마다_한_시간_60번이고_넘으면_아이디가_있는지_알려_주지_않는다() throws Exception{
        String ip = "198.51.100.170";
        save("jmlimit01" , "jmlimit01@example.com" , "가입한도하나");
        long before = pendingSignupRepository.count();

        for(int i = 0; i < 60; i++){
            mockMvc.perform(from(ip , signupForm("jmlimit01" , "jmlimit" + i + "@example.com" , PASSWORD , "가입한도새")))
                    .andExpect(model().attributeHasFieldErrorCode("form" , "loginId" , "taken"))
                    .andExpect(model().attributeErrorCount("form" , 1));
        }
        // 61번째는 같은 아이디여도 아이디 칸이 아니라 이메일 칸의 한도 문구 하나다
        mockMvc.perform(from(ip , signupForm("jmlimit01" , "jmlimit61@example.com" , PASSWORD , "가입한도새")))
                .andExpect(view().name("member/signup"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "email" , "limited"))
                .andExpect(model().attributeErrorCount("form" , 1));
        // 같은 때 다른 IP에서는 그대로 알려 준다
        mockMvc.perform(from("198.51.100.171" , signupForm("jmlimit01" , "jmlimit62@example.com" , PASSWORD , "가입한도하나새")))
                .andExpect(model().attributeHasFieldErrorCode("form" , "loginId" , "taken"));
        verify(mailer , never()).sendSignupCode(any() , any());
        verify(mailer , never()).sendAlreadyMember(any());
        assertThat(pendingSignupRepository.count()).isEqualTo(before);
    }

    @Test
    void 이미_가입한_이메일이면_화면은_같고_메일로만_알린다() throws Exception{
        save("jmtest05" , "jmtest05@example.com" , "찍먹시험오");

        Cookie ticket = signup("jmtest06" , "JMTEST05@example.com" , "찍먹시험육");

        verify(mailer).sendAlreadyMember("jmtest05@example.com");
        verify(mailer , never()).sendSignupCode(any() , any());
        mockMvc.perform(get("/signup/code").cookie(ticket)).andExpect(status().isOk()).andExpect(view().name("member/signup-code"));
        mockMvc.perform(csrf(post("/signup/code")).cookie(ticket).param("code" , "000000")).andExpect(redirectedUrl("/signup/code"));
    }

    @Test
    void 코드를_다섯_번_틀리면_맞는_코드도_쓸_수_없고_다시_받으면_된다() throws Exception{
        Cookie ticket = signup("jmtest07" , "jmtest07@example.com" , "찍먹시험칠");
        String code = sentCode("jmtest07@example.com");
        String wrong = code.equals("000000") ? "111111" : "000000";

        for(int left = 4; left >= 1; left--){
            confirm(ticket , wrong).andExpect(redirectedUrl("/signup/code"))
                    .andExpect(flash().attribute("codeError" , "코드가 달라요. 앞으로 " + left + "번 더 넣을 수 있어요."));
        }
        confirm(ticket , wrong).andExpect(flash().attribute("codeError" , "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요."));
        confirm(ticket , code).andExpect(flash().attribute("codeError" , "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요."));
        assertThat(memberRepository.findByLoginId("jmtest07")).isEmpty();

        // 1분이 안 됐으면 다시 보내지 않는다
        mockMvc.perform(csrf(post("/signup/code/resend")).cookie(ticket))
                .andExpect(flash().attribute("codeError" , "코드를 보낸 지 얼마 안 됐어요. 1분 뒤에 다시 받아 주세요."));
        movePending(ticket , "code_sent_at" , Duration.ofSeconds(61));
        mockMvc.perform(csrf(post("/signup/code/resend")).cookie(ticket)).andExpect(flash().attributeExists("codeNotice"));

        // 새 코드만 된다
        String again = sentCodes("jmtest07@example.com" , 2);
        confirm(ticket , again).andExpect(redirectedUrl("/"));
        assertThat(memberRepository.findByLoginId("jmtest07")).isPresent();
    }

    @Test
    void 십_분이_지난_코드는_쓸_수_없고_코드를_다섯_번_보내면_더_보내지_않는다() throws Exception{
        Cookie ticket = signup("jmtest08" , "jmtest08@example.com" , "찍먹시험팔");
        String code = sentCode("jmtest08@example.com");
        movePending(ticket , "code_expires_at" , Duration.ofMinutes(10));

        confirm(ticket , code).andExpect(flash().attribute("codeError" , "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요."));
        assertThat(memberRepository.findByLoginId("jmtest08")).isEmpty();

        jdbcTemplate.update("UPDATE pending_signups SET sends = 5 WHERE ticket_hash = ?" , MemberTokens.sha256(ticket.getValue()));
        movePending(ticket , "code_sent_at" , Duration.ofMinutes(5));
        mockMvc.perform(csrf(post("/signup/code/resend")).cookie(ticket))
                .andExpect(flash().attribute("codeError" , "코드를 여러 번 보내서 더 보낼 수 없어요. 나중에 다시 가입해 주세요."));
    }

    // 가입 코드도 같은 이메일에 IP마다 하루 10번 (비밀번호 찾기 코드와 함께 센다, EmailCodeTries, PR 전 검토 12-08)
    // 코드를 다시 받아도 이어서 센다. 다른 IP의 주인은 맞는 코드로 가입한다
    @Test
    void 같은_이메일의_가입_코드는_IP마다_하루_10번까지_넣는다() throws Exception{
        String ip = "198.51.100.161";
        Cookie ticket = mockMvc.perform(from(ip , signupForm("jmtest62" , "jmtest62@example.com" , PASSWORD , "찍먹시험육이")))
                .andExpect(redirectedUrl("/signup/code")).andReturn().getResponse().getCookie("jm_signup");

        for(int round = 1; round <= 2; round++){
            String code = sentCodes("jmtest62@example.com" , round);
            String wrong = code.equals("000000") ? "111111" : "000000";
            for(int i = 0; i < 5; i++){
                mockMvc.perform(from(ip , csrf(post("/signup/code")).cookie(ticket).param("code" , wrong))).andExpect(redirectedUrl("/signup/code"));
            }
            movePending(ticket , "code_sent_at" , Duration.ofSeconds(61));
            mockMvc.perform(from(ip , csrf(post("/signup/code/resend")).cookie(ticket))).andExpect(flash().attributeExists("codeNotice"));
        }
        // 11번째는 맞는 코드여도 넣지 않는다
        String code = sentCodes("jmtest62@example.com" , 3);
        mockMvc.perform(from(ip , csrf(post("/signup/code")).cookie(ticket).param("code" , code))).andExpect(redirectedUrl("/signup/code"))
                .andExpect(flash().attribute("codeError" , "오늘은 코드를 여러 번 넣어서 더 넣을 수 없어요. 내일 다시 해 주세요."));
        assertThat(memberRepository.findByLoginId("jmtest62")).isEmpty();
        assertThat(triesOf("jmtest62@example.com" , ip)).isEqualTo(11);
        assertThat(triesOf("jmtest62@example.com" , "")).isEqualTo(10);

        mockMvc.perform(from("198.51.100.162" , csrf(post("/signup/code")).cookie(ticket).param("code" , code))).andExpect(redirectedUrl("/"));
        assertThat(memberRepository.findByLoginId("jmtest62")).isPresent();
    }

    // 이미 가입한 이메일의 가입(코드를 보내지 않은 것)도 똑같이 센다: 걸리는지로 가입 여부가 드러나지 않게
    @Test
    void 이미_가입한_이메일의_가입_코드도_같이_센다() throws Exception{
        save("jmtest63" , "jmtest63@example.com" , "찍먹시험육삼");
        String ip = "198.51.100.163";
        Cookie ticket = mockMvc.perform(from(ip , signupForm("jmtest64" , "jmtest63@example.com" , PASSWORD , "찍먹시험육사")))
                .andExpect(redirectedUrl("/signup/code")).andReturn().getResponse().getCookie("jm_signup");

        mockMvc.perform(from(ip , csrf(post("/signup/code")).cookie(ticket).param("code" , "000000")))
                .andExpect(flash().attribute("codeError" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요."));
        assertThat(triesOf("jmtest63@example.com" , ip)).isEqualTo(1);
        assertThat(triesOf("jmtest63@example.com" , "")).isEqualTo(1);
    }

    @Test
    void 남의_가입표나_엉뚱한_가입표로는_코드를_넣을_수_없다() throws Exception{
        signup("jmtest09" , "jmtest09@example.com" , "찍먹시험구");
        String code = sentCode("jmtest09@example.com");

        for(Cookie wrong : new Cookie[] {new Cookie("jm_signup" , "b".repeat(64)), new Cookie("jm_signup" , "' or 1=1")}){
            confirm(wrong , code).andExpect(redirectedUrl("/signup"));
            mockMvc.perform(get("/signup/code").cookie(wrong)).andExpect(redirectedUrl("/signup"));
        }
        mockMvc.perform(get("/signup/code")).andExpect(redirectedUrl("/signup"));
        assertThat(memberRepository.findByLoginId("jmtest09")).isEmpty();
    }

    @Test
    void 로그인하고_로그아웃한다() throws Exception{
        save("jmtest10" , "jmtest10@example.com" , "찍먹시험십");

        // 휴대폰이 첫 글자를 대문자로 바꿔도 된다
        Cookie login = login("Jmtest10 " , PASSWORD , true).andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("jm_login");
        assertThat(loginService.find(login.getValue())).isPresent();

        // 마이페이지는 저장해 두지 않는다
        String cache = mockMvc.perform(get("/me/account").cookie(login)).andReturn().getResponse().getHeader("Cache-Control");
        assertThat(cache).contains("no-store");

        Cookie after = mockMvc.perform(csrf(post("/logout")).cookie(login)).andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("jm_login");
        assertThat(after.getMaxAge()).isZero();
        // 쿠키를 베껴 두었어도 로그아웃하면 쓸 수 없다
        assertThat(loginService.find(login.getValue())).isEmpty();
        mockMvc.perform(get("/me/account").cookie(login)).andExpect(redirectedUrl("/login"));
    }

    @Test
    void 로그인_유지를_끄면_브라우저를_닫을_때_사라지는_쿠키이고_서버는_12시간만_인정한다() throws Exception{
        save("jmtest11" , "jmtest11@example.com" , "찍먹시험열하나");

        Cookie login = login("jmtest11" , PASSWORD , false).andReturn().getResponse().getCookie("jm_login");

        assertThat(login.getMaxAge()).isEqualTo(-1);
        assertThat(memberLoginRepository.findAll()).filteredOn(row -> row.getTokenHash().equals(MemberTokens.sha256(login.getValue())))
                .singleElement()
                .satisfies(row -> assertThat(Duration.between(row.getCreatedAt() , row.getExpiresAt())).isEqualTo(Duration.ofHours(12)));
    }

    @Test
    void 끝난_로그인은_인정하지_않고_지울_수_있다() throws Exception{
        Member member = save("jmtest12" , "jmtest12@example.com" , "찍먹시험열둘");
        String token = loginService.start(member.getId() , true , REQUESTER);
        memberLoginRepository.flush();
        jdbcTemplate.update("UPDATE member_logins SET expires_at = expires_at - INTERVAL 30 DAY WHERE token_hash = ?" , MemberTokens.sha256(token));

        assertThat(loginService.find(token)).isEmpty();
        assertThat(memberLoginRepository.deleteExpired(Instant.now())).isGreaterThanOrEqualTo(1);
    }

    @Test
    void 비밀번호가_틀리거나_없는_아이디면_같은_문구로_답한다() throws Exception{
        save("jmtest13" , "jmtest13@example.com" , "찍먹시험열셋");

        for(String[] wrong : new String[][] {{"jmtest13", "wrong-password"}, {"nobody13", PASSWORD}, {"", ""}}){
            login(wrong[0] , wrong[1] , true)
                    .andExpect(status().isOk())
                    .andExpect(view().name("member/login"))
                    .andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
        }
        mockMvc.perform(csrf(post("/login"))).andExpect(status().isOk()).andExpect(view().name("member/login"));
    }

    @Test
    void 열_번_틀리면_맞는_비밀번호도_막고_메일을_한_번_보낸다() throws Exception{
        Member member = save("jmtest14" , "jmtest14@example.com" , "찍먹시험열넷");
        String blocked = "비밀번호를 10번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요.";
        // 이미 로그인해 둔 기기
        String kept = loginService.start(member.getId() , true , REQUESTER);

        for(int i = 1; i <= 4; i++){
            login("198.51.100.14" , "jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
        }
        for(int left = 5; left >= 1; left--){
            login("198.51.100.14" , "jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요. " + left + "번 더 틀리면 로그인이 막혀요."));
        }
        verify(mailer , never()).sendLoginBlocked(any());
        login("198.51.100.14" , "jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , blocked));
        // 시간이 지나도 풀리지 않고, 맞는 비밀번호도 받지 않는다
        login("198.51.100.14" , "jmtest14" , PASSWORD , true).andExpect(model().attribute("loginError" , blocked));
        login("198.51.100.14" , "jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , blocked));
        verify(mailer , org.mockito.Mockito.times(1)).sendLoginBlocked("jmtest14@example.com");

        entityManager.clear();
        Member after = memberRepository.findByLoginId("jmtest14").orElseThrow();
        assertThat(after.getFailedLogins()).isEqualTo(10);
        assertThat(after.getLockedAt()).isNotNull();
        // 이미 로그인한 기기는 그대로 쓴다
        assertThat(loginService.find(kept)).isPresent();

        // 새 비밀번호를 정한 것처럼 풀면(비밀번호 찾기, 다음 조각) 다시 된다
        jdbcTemplate.update("UPDATE members SET failed_logins = 0, locked_at = NULL WHERE id = ?" , member.getId());
        entityManager.clear();
        login("198.51.100.14" , "jmtest14" , PASSWORD , true).andExpect(redirectedUrl("/"));

        // 기록: 미리 해 둔 로그인, 틀림 9번, 막음 1번, 막힌 뒤의 시도 2번, 푼 뒤의 로그인
        List<String> expected = new ArrayList<>();
        expected.add("LOGIN");
        expected.addAll(Collections.nCopies(9 , "LOGIN_WRONG"));
        expected.addAll(List.of("LOGIN_BLOCKED" , "LOGIN_REFUSED" , "LOGIN_REFUSED" , "LOGIN"));
        assertThat(eventsOf(member.getId())).isEqualTo(expected);
    }

    // 회원이 아닌 아이디도 같은 수를 세서 회원의 아이디와 같은 문구다 (JM-157): 5번 틀린 뒤부터 남은 횟수, 10번째부터 막힘.
    // 막힘 메일은 회원에게만 간다. 세는 줄에는 넣은 아이디가 아니라 열쇠(LoginIdKeys)만 남는다
    @Test
    void 회원이_아닌_아이디도_회원의_아이디와_같은_문구다() throws Exception{
        save("jmtest21" , "jmtest21@example.com" , "찍먹시험스물하나");
        String ip = "198.51.100.172";
        String blocked = "비밀번호를 10번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요.";

        for(int i = 1; i <= 11; i++){
            String expected = i <= 4 ? "아이디나 비밀번호가 맞지 않아요."
                    : i <= 9 ? "아이디나 비밀번호가 맞지 않아요. " + (10 - i) + "번 더 틀리면 로그인이 막혀요." : blocked;
            login(ip , "jmtest21" , "wrong" , true).andExpect(model().attribute("loginError" , expected));
            login(ip , "nobody21" , "wrong" , true).andExpect(model().attribute("loginError" , expected));
        }
        // 대문자와 앞뒤 빈칸은 같은 아이디로 센다 (회원의 아이디와 같다)
        login(ip , " NOBODY21 " , PASSWORD , true).andExpect(model().attribute("loginError" , blocked));
        verify(mailer , org.mockito.Mockito.times(1)).sendLoginBlocked(any());
        verify(mailer).sendLoginBlocked("jmtest21@example.com");

        assertThat(jdbcTemplate.queryForObject("SELECT failures FROM unknown_login_ids WHERE id_key = ?" , Integer.class , loginIdKeys.of("nobody21")))
                .isEqualTo(10);
        assertThat(loginIdKeys.of("nobody21")).hasSize(64).isNotEqualTo(MemberTokens.sha256("nobody21"));
        // 열쇠 없는 해시(누구나 같은 값을 만들어 볼 수 있다)로는 세지 않는다
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM unknown_login_ids WHERE id_key = ?" , Integer.class , MemberTokens.sha256("nobody21")))
                .isZero();
    }

    // 아이디 모양(영문 소문자와 숫자 4~20자)이 아닌 값은 회원일 수 없어서 세지 않는다: 몇 번을 넣어도 남은 횟수가 붙지 않고 줄도 생기지 않는다
    @Test
    void 아이디_모양이_아닌_값은_세지_않는다() throws Exception{
        String ip = "198.51.100.173";
        int rows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM unknown_login_ids" , Integer.class);
        for(int i = 1; i <= 11; i++){
            for(String wrong : new String[] {"no!", "a".repeat(21)}){
                login(ip , wrong , PASSWORD , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
            }
        }
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM unknown_login_ids" , Integer.class)).isEqualTo(rows);
    }

    // 아이디 모양이 아닌 값은 DB의 글자 규칙이 회원의 아이디와 같은 글자로 보아도(악센트, 전각 글자, 보이지 않는 글자) 회원을 찾지 않는다 (JM-157 PR 전 검토)
    // 회원의 틀린 횟수로 세지 않고, 맞는 비밀번호로도 들어가지 못한다: 회원이 아닌 값과 같은 답이다
    @Test
    void 아이디_모양이_아닌_값으로는_회원을_찾지_않는다() throws Exception{
        Member member = save("jmtest22" , "jmtest22@example.com" , "찍먹시험스물둘");
        String ip = "198.51.100.174";
        // jmtest22의 e를 e에 악센트를 붙인 글자로, 모두 전각 글자로, 가운데에 보이지 않는 줄표(soft hyphen)를 넣은 것
        String fullWidth = "jmtest22".chars().mapToObj(c -> String.valueOf((char) (c + 0xFEE0))).collect(Collectors.joining());
        List<String> lookAlikes = List.of("jmt" + (char) 0xE9 + "st22" , fullWidth , "jm" + (char) 0xAD + "test22");

        for(int i = 1; i <= 7; i++){
            for(String id : lookAlikes){
                login(ip , id , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
            }
        }
        for(String id : lookAlikes){
            login(ip , id , PASSWORD , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
        }
        entityManager.clear();
        assertThat(memberRepository.findById(member.getId()).orElseThrow().getFailedLogins()).isZero();
        login(ip , "jmtest22" , PASSWORD , true).andExpect(redirectedUrl("/"));
        verify(mailer , never()).sendLoginBlocked(any());
    }

    @Test
    void 열_번_안에_맞추면_센_것을_지운다() throws Exception{
        save("jmtest16" , "jmtest16@example.com" , "찍먹시험열여섯");

        for(int i = 1; i <= 9; i++){
            login("198.51.100.16" , "jmtest16" , "wrong" , true);
        }
        // 열 번째에 맞추면 들어간다
        login("198.51.100.16" , "jmtest16" , PASSWORD , true).andExpect(redirectedUrl("/"));
        entityManager.clear();
        Member after = memberRepository.findByLoginId("jmtest16").orElseThrow();
        assertThat(after.getFailedLogins()).isZero();
        assertThat(after.getLockedAt()).isNull();
        assertThat(after.getLastLoginAt()).isNotNull();
        login("198.51.100.16" , "jmtest16" , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
        verify(mailer , never()).sendLoginBlocked(any());
    }

    // 기록(user_events)에는 IP, User-Agent, 시/도가 남는다. 없는 아이디는 회원 번호 없이 남고, 넣은 아이디는 어디에도 남지 않는다
    @Test
    void 가입과_로그인과_로그아웃을_IP와_함께_기록한다() throws Exception{
        String ip = "198.51.100.17";
        Cookie ticket = mockMvc.perform(from(ip , signupForm("jmtest17" , "jmtest17@example.com" , PASSWORD , "찍먹시험열일곱")))
                .andExpect(redirectedUrl("/signup/code")).andReturn().getResponse().getCookie("jm_signup");
        Cookie login = mockMvc.perform(from(ip , csrf(post("/signup/code")).cookie(ticket).param("code" , sentCode("jmtest17@example.com"))))
                .andExpect(redirectedUrl("/")).andReturn().getResponse().getCookie("jm_login");
        Long memberId = memberRepository.findByLoginId("jmtest17").orElseThrow().getId();
        mockMvc.perform(from(ip , csrf(post("/logout")).cookie(login))).andExpect(redirectedUrl("/"));
        // 이미 끝난 로그인으로 다시 로그아웃하면 남기지 않는다
        mockMvc.perform(from(ip , csrf(post("/logout")).cookie(login))).andExpect(redirectedUrl("/"));
        mockMvc.perform(from(ip , loginForm("jmtest17" , "wrong-password"))).andExpect(view().name("member/login"));
        mockMvc.perform(from(ip , loginForm("nobody17" , PASSWORD))).andExpect(view().name("member/login"));
        // 로그인한 채 열어 둔 예전 로그인 화면에서 다시 로그인하면 앞 로그인을 먼저 끝낸다
        Cookie again = mockMvc.perform(from(ip , loginForm("jmtest17" , PASSWORD))).andReturn().getResponse().getCookie("jm_login");
        mockMvc.perform(from(ip , loginForm("jmtest17" , PASSWORD)).cookie(again)).andExpect(redirectedUrl("/"));
        assertThat(loginService.find(again.getValue())).isEmpty();

        List<String> rows = jdbcTemplate.query("SELECT type, member_id, user_agent, sido FROM user_events WHERE ip = ? ORDER BY id" ,
                (rs , i) -> rs.getString("type") + " " + rs.getObject("member_id") + " " + rs.getString("user_agent") + " " + rs.getString("sido") ,
                ip);
        // 테스트에는 IP 위치 파일이 없어서 시/도는 모두 알 수 없음
        assertThat(rows).containsExactly(
                "SIGNUP " + memberId + " JmTest/17 알 수 없음" ,
                "LOGIN " + memberId + " JmTest/17 알 수 없음" ,
                "LOGOUT " + memberId + " JmTest/17 알 수 없음" ,
                "LOGIN_WRONG " + memberId + " JmTest/17 알 수 없음" ,
                "LOGIN_WRONG null JmTest/17 알 수 없음" ,
                "LOGIN " + memberId + " JmTest/17 알 수 없음" ,
                "LOGOUT " + memberId + " JmTest/17 알 수 없음" ,
                "LOGIN " + memberId + " JmTest/17 알 수 없음");
    }

    // 남의 열 번째 틀림과 주인의 맞는 비밀번호가 겹치면 틀린 쪽이 막은 때를 적은 뒤 맞는 쪽이 들어간다 (MemberRepository.loginSucceeded).
    // 그 끝 모습을 줄 하나로 만들어 본다: 들어가면 막은 때도 지워서, 다음에 정말 막힐 때 메일과 막음 기록이 빠지지 않는다
    @Test
    void 막은_때가_남은_채_로그인에_성공하면_막은_때도_지운다() throws Exception{
        String ip = "198.51.100.19";
        Member member = save("jmtest19" , "jmtest19@example.com" , "찍먹시험열아홉");
        jdbcTemplate.update("UPDATE members SET failed_logins = 9, locked_at = UTC_TIMESTAMP(6) WHERE id = ?" , member.getId());
        entityManager.clear();

        mockMvc.perform(from(ip , loginForm("jmtest19" , PASSWORD))).andExpect(redirectedUrl("/"));
        entityManager.clear();
        assertThat(memberRepository.findByLoginId("jmtest19").orElseThrow().getLockedAt()).isNull();

        for(int i = 1; i <= 10; i++){
            mockMvc.perform(from(ip , loginForm("jmtest19" , "wrong")));
        }
        verify(mailer , org.mockito.Mockito.times(1)).sendLoginBlocked("jmtest19@example.com");
        assertThat(eventsOf(member.getId())).endsWith("LOGIN_WRONG" , "LOGIN_BLOCKED");
    }

    // 가입과 로그인 기록은 지우지 않는다 (운영자 결정 12-07 "영원히 남겨놔". 처음에는 1년이 지나면 지웠다)
    @Test
    void 기록은_일_년이_지나도_지우지_않는다(){
        Member member = save("jmtest18" , "jmtest18@example.com" , "찍먹시험열여덟");
        loginService.start(member.getId() , true , REQUESTER);
        // JDBC로 넣은 때를 JPA가 같은 때로 읽는다: 넣을 때(UTC)와 지울 때의 시간대가 9시간 어긋나면 여기서 걸린다
        assertThat(userEventRepository.findByMemberIdOrderById(member.getId())).singleElement()
                .satisfies(event -> assertThat(Duration.between(event.getCreatedAt() , Instant.now()).abs()).isLessThan(Duration.ofMinutes(1)));
        jdbcTemplate.update("UPDATE user_events SET created_at = created_at - INTERVAL 366 DAY WHERE member_id = ?" , member.getId());
        loginService.start(member.getId() , true , REQUESTER);

        // 운영에서 한 시간마다 도는 지우기를 직접 부른다 (테스트에서는 일정이 꺼져 있다)
        new MemberCleaner(pendingSignupRepository , passwordResetRepository , emailCodeTryRepository , memberLoginRepository ,
                mailEventRepository)
                .clean();

        assertThat(eventsOf(member.getId())).containsExactly("LOGIN" , "LOGIN");
    }

    // 다른 사이트가 보낸 form에는 쿠키와 같은 값을 넣을 수 없다
    @Test
    void 숨긴_값이_없거나_쿠키와_다른_form은_받지_않는다() throws Exception{
        save("jmtest15" , "jmtest15@example.com" , "찍먹시험열다섯");
        for(String path : new String[] {"/signup", "/signup/code", "/signup/code/resend", "/login", "/logout"}){
            mockMvc.perform(post(path)).andExpect(status().isForbidden());
            mockMvc.perform(post(path).param("_csrf" , FORM_TOKEN)).andExpect(status().isForbidden());
            mockMvc.perform(post(path).cookie(new Cookie("jm_form" , FORM_TOKEN))).andExpect(status().isForbidden());
            mockMvc.perform(post(path).cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , "b".repeat(64))).andExpect(status().isForbidden());
            // 쿠키를 빈 값으로 심고 form도 빈 값으로 보내는 것
            mockMvc.perform(post(path).cookie(new Cookie("jm_form" , "")).param("_csrf" , "")).andExpect(status().isForbidden());
        }
        // 화면을 열면 쿠키와 같은 값이 form에 들어 있다
        MvcResult page = mockMvc.perform(get("/login")).andExpect(status().isOk()).andReturn();
        assertThat(page.getRequest().getAttribute("csrf")).isEqualTo(page.getResponse().getCookie("jm_form").getValue());
    }

    @Test
    void 로그인하지_않은_사람의_피드에는_로그인_정보가_없다() throws Exception{
        mockMvc.perform(get("/")).andExpect(request().attribute("memberOn" , true)).andExpect(request().attribute("loginMember" , (Object) null));
        mockMvc.perform(get("/me/account")).andExpect(redirectedUrl("/login"));
        // 엉뚱한 쿠키
        mockMvc.perform(get("/me/account").cookie(new Cookie("jm_login" , "c".repeat(64)))).andExpect(redirectedUrl("/login"));
    }

    private Member save(String loginId , String email , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , email , passwordEncoder.encode(PASSWORD) , nickname));
    }

    private Cookie signup(String loginId , String email , String nickname) throws Exception{
        return mockMvc.perform(signupForm(loginId , email , PASSWORD , nickname))
                .andExpect(redirectedUrl("/signup/code"))
                .andReturn().getResponse().getCookie("jm_signup");
    }

    private MockHttpServletRequestBuilder signupForm(String loginId , String email , String password , String nickname){
        return csrf(post("/signup")).param("loginId" , loginId).param("email" , email).param("password" , password)
                .param("nickname" , nickname).param("over14" , "true");
    }

    private ResultActions confirm(Cookie ticket , String code) throws Exception{
        return mockMvc.perform(csrf(post("/signup/code")).cookie(ticket).param("code" , code));
    }

    private ResultActions login(String loginId , String password , boolean keep) throws Exception{
        return mockMvc.perform(csrf(post("/login")).param("loginId" , loginId).param("password" , password).param("keep" , String.valueOf(keep)));
    }

    // 이 IP에서 보낸 로그인. 여러 번 보내는 테스트는 저마다 IP를 달리 써서 IP마다 1분 30번의 제한(MemberLimiter)을 나눠 쓰지 않는다
    private ResultActions login(String ip , String loginId , String password , boolean keep) throws Exception{
        return mockMvc.perform(from(ip , csrf(post("/login")).param("loginId" , loginId).param("password" , password)
                .param("keep" , String.valueOf(keep))));
    }

    private static MockHttpServletRequestBuilder loginForm(String loginId , String password){
        return csrf(post("/login")).param("loginId" , loginId).param("password" , password).param("keep" , "true");
    }

    // 이 IP와 User-Agent에서 보낸 요청으로 바꾼다
    private static MockHttpServletRequestBuilder from(String ip , MockHttpServletRequestBuilder builder){
        return builder.header("User-Agent" , "JmTest/17").with(request -> {
            request.setRemoteAddr(ip);
            return request;
        });
    }

    // 이 회원의 기록 종류를 남긴 차례대로
    private List<String> eventsOf(Long memberId){
        return jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? ORDER BY id" , String.class , memberId);
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }

    private String sentCode(String email){
        return sentCodes(email , 1);
    }

    // 이 이메일로 times번 보냈는지 보고 마지막 코드를 돌려준다
    private String sentCodes(String email , int times){
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer , org.mockito.Mockito.times(times)).sendSignupCode(eq(email) , code.capture());
        return code.getValue();
    }

    // 이 이메일의 코드를 이 IP에서 오늘 넣은 횟수 (ip가 빈 값이면 이메일 전체)
    private int triesOf(String email , String ip){
        return jdbcTemplate.queryForObject("SELECT tries FROM email_code_tries WHERE email = ? AND ip = ?" , Integer.class , email , ip);
    }

    // 이 가입의 시각 칸 하나를 과거로 옮긴다
    private void movePending(Cookie ticket , String column , Duration back){
        jdbcTemplate.update("UPDATE pending_signups SET " + column + " = " + column + " - INTERVAL ? SECOND WHERE ticket_hash = ?" ,
                back.toSeconds() , MemberTokens.sha256(ticket.getValue()));
        entityManager.clear();
    }
}
