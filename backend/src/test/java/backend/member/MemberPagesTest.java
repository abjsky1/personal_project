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

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.PendingSignupRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @Autowired
    private PendingSignupRepository pendingSignupRepository;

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
        String token = loginService.start(member.getId() , true);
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
        String kept = loginService.start(member.getId() , true);

        for(int i = 1; i <= 6; i++){
            login("jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
        }
        for(int left = 3; left >= 1; left--){
            login("jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요. " + left + "번 더 틀리면 로그인이 막혀요."));
        }
        verify(mailer , never()).sendLoginBlocked(any());
        login("jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , blocked));
        // 시간이 지나도 풀리지 않고, 맞는 비밀번호도 받지 않는다
        login("jmtest14" , PASSWORD , true).andExpect(model().attribute("loginError" , blocked));
        login("jmtest14" , "wrong" , true).andExpect(model().attribute("loginError" , blocked));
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
        login("jmtest14" , PASSWORD , true).andExpect(redirectedUrl("/"));
    }

    @Test
    void 열_번_안에_맞추면_센_것을_지운다() throws Exception{
        save("jmtest16" , "jmtest16@example.com" , "찍먹시험열여섯");

        for(int i = 1; i <= 9; i++){
            login("jmtest16" , "wrong" , true);
        }
        // 열 번째에 맞추면 들어간다
        login("jmtest16" , PASSWORD , true).andExpect(redirectedUrl("/"));
        entityManager.clear();
        Member after = memberRepository.findByLoginId("jmtest16").orElseThrow();
        assertThat(after.getFailedLogins()).isZero();
        assertThat(after.getLockedAt()).isNull();
        assertThat(after.getLastLoginAt()).isNotNull();
        login("jmtest16" , "wrong" , true).andExpect(model().attribute("loginError" , "아이디나 비밀번호가 맞지 않아요."));
        verify(mailer , never()).sendLoginBlocked(any());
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

    // 이 가입의 시각 칸 하나를 과거로 옮긴다
    private void movePending(Cookie ticket , String column , Duration back){
        jdbcTemplate.update("UPDATE pending_signups SET " + column + " = " + column + " - INTERVAL ? SECOND WHERE ticket_hash = ?" ,
                back.toSeconds() , MemberTokens.sha256(ticket.getValue()));
        entityManager.clear();
    }
}
