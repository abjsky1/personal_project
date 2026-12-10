package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import backend.member.model.dto.LoginRecord;
import backend.member.model.entity.Member;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.service.FindAccountService;
import backend.member.service.LoginService;
import backend.member.service.MemberLimiter;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import backend.member.web.MemberNicknames;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 마이페이지의 계정을 실제로 보내 보는 테스트 (JM-114 넷째 조각):
// 닉네임, 휴대폰 번호, 비밀번호 바꾸기, 로그인 기록, 다른 기기 로그아웃, 탈퇴, 비회원의 회원 닉네임 막기
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AccountPagesTest {

    private static final String FORM_TOKEN = "a".repeat(64);
    // flash와 model에서 검사 결과를 찾는 이름의 앞부분
    private static final String BINDING = BindingResult.MODEL_KEY_PREFIX;
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.60" , "JmTest/1.0");
    private static final String IPHONE = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko)"
            + " Version/18.0 Mobile/15E148 Safari/604.1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private FindAccountService findAccountService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 계정_화면은_로그인해야_열리고_지금_닉네임과_번호가_칸에_들어_있다() throws Exception{
        Member member = save("jmacct01" , "jmacct01@example.com" , "계정시험하나");
        jdbcTemplate.update("UPDATE members SET phone = '01012345678' WHERE id = ?" , member.getId());
        entityManager.clear();

        for(String path : new String[] {"/me/account", "/me/account/password", "/me/account/logins", "/me/account/withdraw"}){
            mockMvc.perform(get(path)).andExpect(redirectedUrl("/login"));
        }
        MvcResult page = mockMvc.perform(get("/me/account").cookie(login(member))).andExpect(status().isOk())
                .andExpect(view().name("member/account")).andReturn();
        assertThat(page.getModelAndView().getModel().get("nicknameForm")).extracting("nickname").isEqualTo("계정시험하나");
        assertThat(page.getModelAndView().getModel().get("phoneForm")).extracting("phone").isEqualTo("010-1234-5678");
        // 탈퇴를 마친 화면은 탈퇴한 바로 뒤에만 보인다
        mockMvc.perform(get("/me/account/withdrawn")).andExpect(redirectedUrl("/"));
    }

    @Test
    void 닉네임은_하루에_한_번_바꾸고_앞_닉네임은_바로_다른_사람이_쓸_수_있다() throws Exception{
        Member member = save("jmacct02" , "jmacct02@example.com" , "계정시험둘");
        Cookie login = login(member);

        nickname(login , "  계정시험둘새이름 ").andExpect(redirectedUrl("/me/account")).andExpect(flash().attributeExists("accountNotice"));
        Member changed = reload(member);
        assertThat(changed.getNickname()).isEqualTo("계정시험둘새이름");
        assertThat(changed.getNicknameChangedAt()).isNotNull();
        // 앞의 닉네임은 바로 다른 회원이 쓸 수 있다
        save("jmacct02b" , "jmacct02b@example.com" , "계정시험둘");

        // 하루가 안 됐다: 바꾸지 않고, 다음에 바꿀 수 있는 때를 보여 준다
        nickname(login , "계정시험둘셋째").andExpect(view().name("member/account"))
                .andExpect(model().attributeHasFieldErrorCode("nicknameForm" , "nickname" , "tooSoon"))
                .andExpect(model().attributeExists("nextNickname"));
        assertThat(reload(member).getNickname()).isEqualTo("계정시험둘새이름");

        // 하루가 지나면 다시 바꾼다
        jdbcTemplate.update("UPDATE members SET nickname_changed_at = nickname_changed_at - INTERVAL 1 DAY WHERE id = ?" , member.getId());
        entityManager.clear();
        nickname(login , "계정시험둘셋째").andExpect(redirectedUrl("/me/account"));
        assertThat(reload(member).getNickname()).isEqualTo("계정시험둘셋째");
        assertThat(eventsOf(member.getId())).containsExactly("LOGIN" , "NICKNAME_CHANGE" , "NICKNAME_CHANGE");
    }

    @Test
    void 다른_회원의_닉네임으로는_바꿀_수_없고_영문_대소문자만_바꾸는_것은_된다() throws Exception{
        Member member = save("jmacct03" , "jmacct03@example.com" , "Jmacct-three");
        save("jmacct03b" , "jmacct03b@example.com" , "Jmacct-other");
        Cookie login = login(member);

        // 글자 규칙이 대소문자를 가리지 않아서 다른 회원의 닉네임과 같다
        nickname(login , "JMACCT-OTHER").andExpect(model().attributeHasFieldErrorCode("nicknameForm" , "nickname" , "taken"));
        nickname(login , "Jmacct-three").andExpect(model().attributeHasFieldErrorCode("nicknameForm" , "nickname" , "same"));
        nickname(login , " ").andExpect(model().attributeHasFieldErrors("nicknameForm" , "nickname"));
        nickname(login , "가".repeat(21)).andExpect(model().attributeHasFieldErrors("nicknameForm" , "nickname"));
        assertThat(reload(member).getNicknameChangedAt()).isNull();

        // 자기 닉네임의 대소문자만 바꾸기
        nickname(login , "jmacct-three").andExpect(redirectedUrl("/me/account"));
        assertThat(reload(member).getNickname()).isEqualTo("jmacct-three");
    }

    @Test
    void 휴대폰_번호는_숫자만_저장하고_비워서_보내면_지운다() throws Exception{
        Member member = save("jmacct04" , "jmacct04@example.com" , "계정시험넷");
        Cookie login = login(member);

        // 저장된 번호가 없는데 빈 칸으로 저장하면 지웠다고 하지 않는다
        phone(login , "").andExpect(flash().attribute("accountNotice" , "저장된 휴대폰 번호가 없어요."));
        phone(login , " 010 1234-5678 ").andExpect(redirectedUrl("/me/account"));
        assertThat(reload(member).getPhone()).isEqualTo("01012345678");
        // 같은 번호를 다시 저장하면 기록을 남기지 않는다
        phone(login , "01012345678").andExpect(redirectedUrl("/me/account"));

        for(String wrong : new String[] {"02-123-4567", "010-12-34", "010-abcd-5678", "+82 10 1234 5678", "010-123-4567"}){
            phone(login , wrong).andExpect(view().name("member/account")).andExpect(model().attributeHasErrors("phoneForm"));
        }
        assertThat(reload(member).getPhone()).isEqualTo("01012345678");

        phone(login , "").andExpect(redirectedUrl("/me/account")).andExpect(flash().attribute("accountNotice" , "휴대폰 번호를 지웠어요."));
        assertThat(reload(member).getPhone()).isNull();
        assertThat(eventsOf(member.getId())).containsExactly("LOGIN" , "PHONE_CHANGE" , "PHONE_CHANGE");
    }

    @Test
    void 비밀번호를_바꾸면_이_브라우저만_남고_다른_로그인과_비밀번호_찾기는_끊긴다() throws Exception{
        Member member = save("jmacct05" , "jmacct05@example.com" , "계정시험다섯");
        Cookie here = login(member);
        Cookie other = login(member);
        findAccountService.startPasswordFind("jmacct05" , "jmacct05@example.com" , REQUESTER);
        jdbcTemplate.update("UPDATE members SET failed_logins = 3 WHERE id = ?" , member.getId());
        entityManager.clear();

        // 새 비밀번호가 규칙에 맞지 않으면 지금 비밀번호를 보지도 않는다
        password(here , PASSWORD , "short" , "short").andExpect(model().attributeHasFieldErrors("form" , "password"));
        password(here , PASSWORD , "jjikmuk-new-1" , "jjikmuk-new-2").andExpect(model().attributeHasFieldErrors("form" , "passwordSame"));
        // 이 브라우저는 새 쿠키 값을 받는다 (30일 유지로 로그인했으므로 새 쿠키도 30일)
        String renewed = password(here , PASSWORD , "jjikmuk-new-1" , "jjikmuk-new-1").andExpect(redirectedUrl("/me/account"))
                .andExpect(flash().attribute("accountNotice" , "비밀번호를 바꿨어요. 다른 기기의 로그인은 모두 끊었어요."))
                .andExpect(cookie().maxAge("jm_login" , (int) LoginService.KEEP.toSeconds())).andReturn().getResponse().getCookie("jm_login")
                .getValue();

        Member changed = reload(member);
        assertThat(passwordEncoder.matches("jjikmuk-new-1" , changed.getPasswordHash())).isTrue();
        assertThat(changed.getFailedLogins()).isZero();
        // 옛 쿠키 값은 이 브라우저 것이어도 끊긴다: 값이 새어 나가 남이 같은 값으로 로그인해 있어도 비밀번호를 바꾸면 끝난다
        assertThat(loginService.find(here.getValue())).isEmpty();
        assertThat(loginService.find(renewed)).isPresent();
        assertThat(memberLoginRepository.countAlive(member.getId() , Instant.now())).isEqualTo(1);
        assertThat(loginService.find(other.getValue())).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM password_resets WHERE member_id = ?" , Integer.class , member.getId())).isZero();
        assertThat(loginService.login("jmacct05" , PASSWORD , REQUESTER).outcome()).isEqualTo(LoginService.Outcome.WRONG);
        assertThat(loginService.login("jmacct05" , "jjikmuk-new-1" , REQUESTER).outcome()).isEqualTo(LoginService.Outcome.OK);
        assertThat(eventsOf(member.getId())).startsWith("LOGIN" , "LOGIN" , "PASSWORD_FIND" , "PASSWORD_CHANGE");
    }

    // 로그인해 둔 기기를 쥔 남이 비밀번호 바꾸기나 탈퇴 화면에서 비밀번호를 끝없이 대 보지 못한다
    @Test
    void 계정_화면에서_틀린_비밀번호도_로그인과_같이_세고_열_번째에_막는다() throws Exception{
        Member member = save("jmacct06" , "jmacct06@example.com" , "계정시험여섯");
        Cookie login = login(member);
        jdbcTemplate.update("UPDATE members SET failed_logins = 8 WHERE id = ?" , member.getId());
        entityManager.clear();

        password(login , "wrong-pass" , "jjikmuk-new-1" , "jjikmuk-new-1")
                .andExpect(model().attributeHasFieldErrorCode("form" , "currentPassword" , "wrong"))
                .andExpect(content("1번 더 틀리면 로그인이 막혀요."));
        withdraw(login , "wrong-pass").andExpect(content("로그인이 막혀 있어요."));
        verify(mailer).sendLoginBlocked("jmacct06@example.com");
        // 막힌 뒤에는 맞는 비밀번호도 받지 않는다 (비밀번호 찾기로 새로 정해야 한다)
        withdraw(login , PASSWORD).andExpect(content("로그인이 막혀 있어요."));
        assertThat(memberRepository.findById(member.getId())).isPresent();
        // 이미 로그인한 이 기기는 그대로 쓴다
        mockMvc.perform(get("/me/account").cookie(login)).andExpect(status().isOk());
        assertThat(eventsOf(member.getId())).containsExactly("LOGIN" , "PASSWORD_CHECK_WRONG" , "LOGIN_BLOCKED" , "LOGIN_REFUSED");
    }

    @Test
    void 로그인_기록은_내_기록만_최근_것부터_보여_주고_다른_기기를_모두_로그아웃할_수_있다() throws Exception{
        Member member = save("jmacct07" , "jmacct07@example.com" , "계정시험일곱");
        Member someone = save("jmacct07b" , "jmacct07b@example.com" , "계정시험일곱남");
        Cookie here = login(member);
        Cookie phone = cookieOf(loginService.start(member.getId() , true , new Requester("198.51.100.61" , IPHONE)));
        login(member);
        login(someone);
        // 이미 끝났지만 아직 지워지지 않은 로그인 (MemberCleaner가 한 시간마다 지운다). 화면의 수에도, 끊은 수에도 들지 않는다
        Instant past = Instant.now().minus(Duration.ofDays(2));
        memberLoginRepository.save(new MemberLogin(member.getId() , MemberTokens.sha256(MemberTokens.newToken()) , past , past.plus(Duration.ofHours(12))));
        loginService.login("jmacct07" , "wrong-pass" , REQUESTER);

        MvcResult page = mockMvc.perform(get("/me/account/logins").cookie(here)).andExpect(status().isOk())
                .andExpect(view().name("member/account-logins")).andExpect(model().attribute("aliveLogins" , 3L)).andReturn();
        @SuppressWarnings("unchecked")
        List<LoginRecord> records = (List<LoginRecord>) page.getModelAndView().getModel().get("records");
        assertThat(records).extracting(LoginRecord::label).containsExactly("로그인 비밀번호 틀림" , "로그인" , "로그인" , "로그인");
        assertThat(records.get(0).warn()).isTrue();
        assertThat(records.get(2)).satisfies(record -> {
            assertThat(record.device()).isEqualTo("아이폰, 사파리");
            assertThat(record.ip()).isEqualTo("198.51.100.61");
            // 테스트에는 IP 위치 파일이 없어서 기록의 시/도는 "알 수 없음"이고, 화면에는 기기 칸과 헷갈리지 않게 "지역 모름"
            assertThat(record.sido()).isEqualTo("지역 모름");
            assertThat(record.when()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}");
        });

        mockMvc.perform(csrf(post("/me/account/logins/others")).cookie(here)).andExpect(redirectedUrl("/me/account/logins"))
                .andExpect(flash().attribute("loginsNotice" , "다른 기기 2곳의 로그인을 끊었어요."));
        assertThat(loginService.find(here.getValue())).isPresent();
        assertThat(loginService.find(phone.getValue())).isEmpty();
        // 다른 회원의 로그인은 그대로다
        assertThat(memberLoginRepository.countAlive(someone.getId() , Instant.now())).isEqualTo(1);
        mockMvc.perform(csrf(post("/me/account/logins/others")).cookie(here))
                .andExpect(flash().attribute("loginsNotice" , "끊을 다른 로그인이 없어요."));
        assertThat(eventsOf(member.getId())).endsWith("LOGIN_WRONG" , "LOGOUT_OTHERS");
    }

    @Test
    void 탈퇴하면_회원_줄과_로그인과_찾기를_지우고_기록은_남긴다() throws Exception{
        Member member = save("jmacct08" , "jmacct08@example.com" , "계정시험여덟");
        Cookie here = login(member);
        Cookie other = login(member);
        findAccountService.startPasswordFind("jmacct08" , "jmacct08@example.com" , REQUESTER);

        withdraw(here , "wrong-pass").andExpect(view().name("member/account-withdraw"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "password" , "wrong"));
        withdraw(here , "").andExpect(model().attributeHasFieldErrors("form" , "password"));
        assertThat(memberRepository.findById(member.getId())).isPresent();

        MvcResult done = withdraw(here , PASSWORD).andExpect(redirectedUrl("/me/account/withdrawn"))
                .andExpect(flash().attribute("withdrawn" , true)).andReturn();
        assertThat(done.getResponse().getCookie("jm_login").getMaxAge()).isZero();
        mockMvc.perform(get("/me/account/withdrawn").flashAttr("withdrawn" , true)).andExpect(view().name("member/account-withdrawn"));

        entityManager.clear();
        assertThat(memberRepository.findById(member.getId())).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM member_logins WHERE member_id = ?" , Integer.class , member.getId())).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM password_resets WHERE member_id = ?" , Integer.class , member.getId())).isZero();
        // 기록은 회원 번호와 함께 남는다 (운영자 결정 12-07)
        assertThat(eventsOf(member.getId())).containsExactly("LOGIN" , "LOGIN" , "PASSWORD_FIND" , "PASSWORD_CHECK_WRONG" , "WITHDRAW");
        // 다른 기기의 쿠키로도 들어갈 수 없다
        mockMvc.perform(get("/me/account").cookie(other)).andExpect(redirectedUrl("/login"));
        // 같은 아이디, 이메일, 닉네임으로 다시 가입할 수 있다
        assertThat(save("jmacct08" , "jmacct08@example.com" , "계정시험여덟").getId()).isNotEqualTo(member.getId());
    }

    // 맞춰 보는 0.1초 사이에 비밀번호 찾기로 비밀번호가 바뀌었으면, 옛 비밀번호로는 바꾸지도 지우지도 않는다
    @Test
    void 맞춰_본_해시가_그대로일_때만_비밀번호를_바꾸고_회원_줄을_지운다(){
        Member member = save("jmacct09" , "jmacct09@example.com" , "계정시험아홉");
        String checked = member.getPasswordHash();
        memberRepository.resetPassword(member.getId() , passwordEncoder.encode("jjikmuk-reset"));

        assertThat(memberRepository.changePassword(member.getId() , checked , passwordEncoder.encode("jjikmuk-new"))).isZero();
        assertThat(memberRepository.deleteIfPasswordIs(member.getId() , checked)).isZero();
        assertThat(passwordEncoder.matches("jjikmuk-reset" , reload(member).getPasswordHash())).isTrue();
    }

    @Test
    void 비회원은_회원_닉네임으로_글_댓글_답글_피드백을_쓸_수_없다() throws Exception{
        Member member = save("jmacct10" , "jmacct10@example.com" , "Jmacct-ten");
        Post post = postRepository.save(new Post("테스터" , passwordEncoder.encode("1234") , null , "test.jpg" , "test-thumb.jpg" , null));
        int comments = countComments(post);

        // 앞뒤 공백과 영문 대소문자가 달라도 같은 닉네임이다. 줄바꿈 없는 공백(U+00A0)을 끝에 붙인 것은 쓸 수 없는 글자로 막힌다 (12-08, NicknameCharactersTest)
        for(String nickname : new String[] {"Jmacct-ten", "  JMACCT-TEN ", "Jmacct-ten\u00A0"}){
            mockMvc.perform(post("/posts/" + post.getId() + "/comments").param("nickname" , nickname).param("password" , "1234")
                    .param("content" , "회원 닉네임 시험")).andExpect(flash().attributeExists(BINDING + "commentForm"));
        }
        mockMvc.perform(post("/posts/" + post.getId() + "/comments/1/replies").param("nickname" , "jmacct-ten").param("password" , "1234")
                .param("content" , "회원 닉네임 시험")).andExpect(flash().attribute("replyErrors" , List.of(MemberNicknames.MESSAGE)));
        mockMvc.perform(post("/feedback").param("title" , "회원 닉네임 시험").param("nickname" , "jmacct-ten").param("password" , "1234")
                .param("content" , "회원 닉네임 시험")).andExpect(model().attributeHasFieldErrorCode("form" , "nickname" , "memberNickname"));
        mockMvc.perform(multipart("/posts").param("nickname" , "jmacct-ten").param("password" , "1234"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "nickname" , "memberNickname"));
        assertThat(countComments(post)).isEqualTo(comments);

        // 로그인한 회원은 자기 닉네임으로 쓴다 (회원의 글은 JM-115, 댓글과 피드백은 JM-137에서 닉네임 칸이 없어진다)
        mockMvc.perform(csrf(post("/posts/" + post.getId() + "/comments")).cookie(login(member)).param("nickname" , "Jmacct-ten")
                .param("password" , "1234").param("content" , "회원 본인 시험")).andExpect(flash().attributeCount(0));
        assertThat(countComments(post)).isEqualTo(comments + 1);
        // 회원이 아닌 닉네임은 지금처럼 자유롭다
        mockMvc.perform(post("/posts/" + post.getId() + "/comments").param("nickname" , "Jmacct-eleven").param("password" , "1234")
                .param("content" , "비회원 시험")).andExpect(flash().attributeCount(0));
        assertThat(countComments(post)).isEqualTo(comments + 2);
    }

    // 바꿀 때마다 남는 기록은 지우지 않으므로, 번호를 넣었다 지웠다 하며 기록을 끝없이 늘리지 못한다
    @Test
    void 휴대폰_번호와_비밀번호는_회원마다_하루_20번까지_바꾼다() throws Exception{
        Member member = save("jmacct12" , "jmacct12@example.com" , "계정시험열둘");
        Cookie login = login(member);
        for(int i = 0; i < MemberLimiter.ACCOUNT_CHANGES_PER_DAY; i++){
            phone(login , i % 2 == 0 ? "010-1111-2222" : "").andExpect(redirectedUrl("/me/account"));
        }
        phone(login , "010-3333-4444").andExpect(view().name("member/account"))
                .andExpect(model().attributeHasFieldErrorCode("phoneForm" , "phone" , "limited"));
        password(login , PASSWORD , "jjikmuk-new-1" , "jjikmuk-new-1")
                .andExpect(model().attributeHasFieldErrorCode("form" , "currentPassword" , "limited"));
        assertThat(reload(member).getPhone()).isNull();
        assertThat(passwordEncoder.matches(PASSWORD , reload(member).getPasswordHash())).isTrue();
        assertThat(eventsOf(member.getId()).stream().filter("PHONE_CHANGE"::equals)).hasSize(MemberLimiter.ACCOUNT_CHANGES_PER_DAY);
    }

    // 다른 사이트가 보낸 form은 받지 않는다 (계정 화면의 form도)
    @Test
    void 숨긴_값이_없는_계정_form은_받지_않는다() throws Exception{
        Cookie login = login(save("jmacct11" , "jmacct11@example.com" , "계정시험열하나"));
        for(String path : new String[] {"/me/account/nickname", "/me/account/phone", "/me/account/password", "/me/account/logins/others",
                "/me/account/withdraw"}){
            mockMvc.perform(post(path).cookie(login)).andExpect(status().isForbidden());
        }
    }

    private Member save(String loginId , String email , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , email , passwordEncoder.encode(PASSWORD) , nickname));
    }

    private Member reload(Member member){
        entityManager.clear();
        return memberRepository.findById(member.getId()).orElseThrow();
    }

    // 로그인 하나를 만들고 그 쿠키 (로그인 유지)
    private Cookie login(Member member){
        return cookieOf(loginService.start(member.getId() , true , REQUESTER));
    }

    private static Cookie cookieOf(String token){
        return new Cookie("jm_login" , token);
    }

    private ResultActions nickname(Cookie login , String nickname) throws Exception{
        return mockMvc.perform(csrf(post("/me/account/nickname")).cookie(login).param("nickname" , nickname));
    }

    private ResultActions phone(Cookie login , String phone) throws Exception{
        return mockMvc.perform(csrf(post("/me/account/phone")).cookie(login).param("phone" , phone));
    }

    private ResultActions password(Cookie login , String current , String password , String again) throws Exception{
        return mockMvc.perform(csrf(post("/me/account/password")).cookie(login).param("currentPassword" , current).param("password" , password)
                .param("passwordAgain" , again));
    }

    private ResultActions withdraw(Cookie login , String password) throws Exception{
        return mockMvc.perform(csrf(post("/me/account/withdraw")).cookie(login).param("password" , password));
    }

    // 비밀번호 칸 아래의 오류 글에 이 말이 들어 있다
    private static ResultMatcher content(String part){
        return result -> {
            BindingResult errors = (BindingResult) result.getModelAndView().getModel().get(BINDING + "form");
            assertThat(errors.getFieldErrors()).extracting(FieldError::getDefaultMessage)
                    .anySatisfy(message -> assertThat(message).contains(part));
        };
    }

    private int countComments(Post post){
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Integer.class , post.getId());
    }

    private List<String> eventsOf(Long memberId){
        return jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? ORDER BY id" , String.class , memberId);
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
