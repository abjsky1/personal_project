package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.member.model.dto.AppPasswordChanged;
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
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

// 앱의 계정 설정 API (JM-154)를 실제 요청과 실제 DB로 확인한다
// - 웹 계정 화면(AccountController)과 같은 처리, 같은 문구, 같은 횟수 제한인지 (문구는 글자 그대로 적어, 한쪽만 바뀌면 걸린다)
// - 비밀번호를 바꾸면 새 로그인 값을 주고 다른 로그인(웹, 이 앱의 옛 값)은 끝나는지, 탈퇴하면 회원과 로그인이 지워지는지
// - 로그인 값이 없거나 끝났으면 칸의 문구보다 먼저 401 LOGIN_EXPIRED인지
// 메일은 보내지 않는다 (MockitoBean: 열 번 틀려 막을 때의 안내)
// IP는 203.0.113.0/24(문서용으로 남겨 둔 대역)를 테스트마다 다르게 쓴다: 비밀번호를 맞춰 보는 횟수 제한(MemberLimiter.tryLogin)은 IP마다 센다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppAccountApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    private static final Requester REQUESTER = new Requester("203.0.113.150" , "JmTest/1.0");
    private static final DateTimeFormatter NEXT = DateTimeFormatter.ofPattern("M월 d일 HH:mm").withZone(ZoneId.of("Asia/Seoul"));
    // 웹 계정 화면과 같은 문구 (AccountController, 폼의 검사)
    private static final String NICKNAME_CHANGED = "닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요.";
    private static final String PASSWORD_CHANGED = "비밀번호를 바꿨어요. 다른 기기의 로그인은 모두 끊었어요.";
    private static final String WRONG = "비밀번호가 맞지 않아요.";
    private static final String TOO_OFTEN = "너무 자주 했어요. 잠시 후 다시 해 주세요.";
    private static final String LIMITED_TODAY = "오늘은 더 바꿀 수 없어요. 내일 다시 해 주세요.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private FindAccountService findAccountService;

    @Autowired
    private MemberLimiter memberLimiter;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 계정_탭은_지금_닉네임과_다음에_바꿀_때를_캐시_없이_준다() throws Exception{
        Member member = save("jmappac01" , "앱계정하나");
        String token = login(member);
        MvcResult done = account(token).andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> root = json(done).read("$");
        // 아이디, 이메일, 휴대폰 번호는 보내지 않는다
        assertThat(root).containsOnlyKeys("nickname" , "nextNickname" , "notice");
        assertThat(root.get("nickname")).isEqualTo("앱계정하나");
        assertThat(root.get("nextNickname")).isNull();
        assertThat(root.get("notice")).isNull();

        // 닉네임을 바꾼 뒤에는 웹과 같은 글자로 다음에 바꿀 수 있는 때를 준다
        nickname(token , "앱계정바꿈").andExpect(status().isOk());
        Instant changedAt = reload(member).getNicknameChangedAt();
        DocumentContext after = json(account(token).andExpect(status().isOk()).andReturn());
        assertThat((String) after.read("$.nickname")).isEqualTo("앱계정바꿈");
        assertThat((String) after.read("$.nextNickname")).isEqualTo(NEXT.format(changedAt.plus(Duration.ofDays(1))));
    }

    @Test
    void 로그인_값이_없거나_끝났으면_네_주소_모두_칸의_문구보다_먼저_401이다() throws Exception{
        Member member = save("jmappac02" , "앱계정둘");
        String ended = login(member);
        loginService.logout(ended , REQUESTER);
        for(String token : new String[] {null , ended , "a".repeat(64) , "모양이 다른 값"}){
            expired(mockMvc.perform(withToken(get("/api/me/account") , token)));
            // 빈 칸을 보낸다: 칸의 문구(400)가 아니라 401이어야 한다
            expired(mockMvc.perform(withToken(post("/api/me/account/nickname") , token).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"\"}")));
            expired(mockMvc.perform(withToken(post("/api/me/account/password") , token).contentType(MediaType.APPLICATION_JSON).content("{}")));
            expired(mockMvc.perform(withToken(post("/api/me/account/withdraw") , token).contentType(MediaType.APPLICATION_JSON).content("{}")));
        }
        // 웹의 로그인 쿠키만으로는 앱 API가 열리지 않는다 (머리글의 로그인 값만 본다. 다른 사이트가 브라우저의 쿠키로 이 주소를 부르지 못하게, PR 전 검토)
        Cookie web = new Cookie("jm_login" , login(member));
        expired(mockMvc.perform(get("/api/me/account").cookie(web)));
        expired(mockMvc.perform(post("/api/me/account/nickname").cookie(web).contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"쿠키로바꿈\"}")));
        expired(mockMvc.perform(post("/api/me/account/password").cookie(web).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(Map.of("currentPassword" , PASSWORD , "password" , "new-pass-5678" , "passwordAgain" , "new-pass-5678")))));
        expired(mockMvc.perform(post("/api/me/account/withdraw").cookie(web).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(Map.of("password" , PASSWORD)))));
        assertThat(memberRepository.findById(member.getId())).isPresent();
        assertThat(reload(member).getNickname()).isEqualTo("앱계정둘");
        assertThat(passwordEncoder.matches(PASSWORD , reload(member).getPasswordHash())).isTrue();
    }

    @Test
    void 닉네임을_바꾸면_바꾼_뒤의_계정_탭을_주고_하루가_지나야_다시_바꾼다() throws Exception{
        Member member = save("jmappac03" , "앱계정셋");
        String token = login(member);
        MvcResult done = nickname(token , "  앱계정셋바꿈 ").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        DocumentContext root = json(done);
        // 앞뒤 빈칸은 뗀다 (웹과 같다)
        assertThat((String) root.read("$.nickname")).isEqualTo("앱계정셋바꿈");
        assertThat((String) root.read("$.notice")).isEqualTo(NICKNAME_CHANGED);
        assertThat((String) root.read("$.nextNickname")).isNotBlank();
        assertThat(reload(member).getNickname()).isEqualTo("앱계정셋바꿈");
        // 앱의 내 정보도 새 닉네임이다 (앱이 켜질 때와 돌아올 때 맞추는 값)
        assertThat((String) json(me(token).andExpect(status().isOk()).andReturn()).read("$.nickname")).isEqualTo("앱계정셋바꿈");

        fieldError(nickname(token , "또바꾼닉네임") , "nickname" , "닉네임은 하루에 한 번 바꿀 수 있어요.");
        assertThat(reload(member).getNickname()).isEqualTo("앱계정셋바꿈");
        assertThat(eventsOf(member)).containsExactly("NICKNAME_CHANGE");
    }

    @Test
    void 닉네임을_바꾸지_못하면_웹과_같은_문구다() throws Exception{
        Member member = save("jmappac04" , "앱계정넷");
        save("jmappac05" , "앱계정다섯");
        String token = login(member);
        fieldError(nickname(token , "") , "nickname" , "닉네임을 입력해 주세요.");
        fieldError(nickname(token , "가".repeat(21)) , "nickname" , "닉네임은 20자까지 쓸 수 있어요.");
        fieldError(nickname(token , "앱계정<b>") , "nickname" , MemberNicknames.ALLOWED_MESSAGE);
        fieldError(nickname(token , "앱계정넷") , "nickname" , "지금 닉네임과 같아요.");
        fieldError(nickname(token , "앱계정다섯") , "nickname" , "다른 회원이 쓰고 있는 닉네임이에요.");
        assertThat(reload(member).getNickname()).isEqualTo("앱계정넷");
        assertThat(eventsOf(member)).isEmpty();
    }

    @Test
    void 비밀번호를_바꾸면_새_로그인_값을_주고_웹과_이_앱의_옛_로그인은_끝난다() throws Exception{
        Member member = save("jmappac06" , "앱계정여섯");
        String app = login(member);
        String web = login(member);
        findAccountService.startPasswordFind("jmappac06" , "jmappac06@example.com" , REQUESTER);
        MvcResult done = password("203.0.113.151" , app , PASSWORD , "new-pass-5678" , "new-pass-5678").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("token" , "nickname" , "notice");
        assertThat(root.get("nickname")).isEqualTo("앱계정여섯");
        assertThat(root.get("notice")).isEqualTo(PASSWORD_CHANGED);
        String renewed = (String) root.get("token");
        assertThat(MemberTokens.isToken(renewed)).isTrue();
        assertThat(renewed).isNotEqualTo(app).isNotEqualTo(web);

        expired(me(app));
        expired(me(web));
        me(renewed).andExpect(status().isOk());
        // 살아 있는 로그인은 새 값 하나뿐이고, 진행 중이던 비밀번호 찾기도 끊긴다 (웹과 같다, PR 전 검토)
        assertThat(memberLoginRepository.countAlive(member.getId() , Instant.now())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM password_resets WHERE member_id = ?" , Integer.class , member.getId())).isZero();
        // 웹 쿠키의 로그인도 끝났다 (웹 화면은 로그인 화면으로 보낸다)
        mockMvc.perform(get("/me/account").cookie(new Cookie("jm_login" , web))).andExpect(status().is3xxRedirection());
        // 새 로그인은 앱의 로그인처럼 30일이다
        MemberLogin row = loginRowOf(renewed);
        assertThat(Duration.between(row.getCreatedAt() , row.getExpiresAt())).isEqualTo(LoginService.KEEP);
        assertThat(passwordEncoder.matches("new-pass-5678" , reload(member).getPasswordHash())).isTrue();
        assertThat(eventsOf(member)).containsExactly("PASSWORD_FIND" , "PASSWORD_CHANGE");
        // 어디선가 답을 로그에 남겨도 로그인 값은 보이지 않는다
        assertThat(new AppPasswordChanged(renewed , "앱계정여섯" , PASSWORD_CHANGED).toString()).doesNotContain(renewed);
    }

    @Test
    void 비밀번호를_바꾸지_못하면_웹과_같은_칸에_같은_문구이고_로그인은_그대로다() throws Exception{
        Member member = save("jmappac07" , "앱계정일곱");
        String token = login(member);
        String ip = "203.0.113.152";
        fieldError(password(ip , token , "" , "new-pass-5678" , "new-pass-5678") , "currentPassword" , "지금 비밀번호를 넣어 주세요.");
        fieldError(password(ip , token , PASSWORD , "short" , "short") , "password" , "비밀번호는 8~64자로 정해 주세요.");
        fieldError(password(ip , token , PASSWORD , "new-pass-5678" , "new-pass-0000") , "passwordSame" , "두 비밀번호가 달라요. 같게 적어 주세요.");
        // 한글 25자는 75바이트 (BCrypt는 72바이트까지 읽는다)
        fieldError(password(ip , token , PASSWORD , "가".repeat(25) , "가".repeat(25)) , "passwordFits" , "비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.");
        fieldError(password(ip , token , "wrong-pass" , "new-pass-5678" , "new-pass-5678") , "currentPassword" , WRONG);
        me(token).andExpect(status().isOk());
        assertThat(passwordEncoder.matches(PASSWORD , reload(member).getPasswordHash())).isTrue();
        // 틀린 지금 비밀번호는 로그인처럼 센다 (열 번이면 막힌다)
        assertThat(jdbcTemplate.queryForObject("SELECT failed_logins FROM members WHERE id = ?" , Integer.class , member.getId())).isEqualTo(1);
    }

    // 로그인해 둔 휴대폰을 쥔 남이 비밀번호 바꾸기나 탈퇴로 비밀번호를 끝없이 대 보지 못한다 (웹의 계정 화면과 같다, PR 전 검토)
    @Test
    void 앱에서_틀린_지금_비밀번호도_로그인과_같이_세고_열_번째에_막는다() throws Exception{
        Member member = save("jmappac13" , "앱계정열셋");
        String token = login(member);
        jdbcTemplate.update("UPDATE members SET failed_logins = 8 WHERE id = ?" , member.getId());
        entityManager.clear();
        String ip = "203.0.113.157";
        fieldError(password(ip , token , "wrong-pass" , "new-pass-5678" , "new-pass-5678") , "currentPassword" , "비밀번호가 맞지 않아요. 1번 더 틀리면 로그인이 막혀요.");
        String locked = "비밀번호를 10번 틀려서 로그인이 막혀 있어요. 이 기기의 로그인은 그대로예요. 비밀번호 찾기에서 새 비밀번호를 정한 뒤 다시 해 주세요.";
        fieldError(withdraw(ip , token , "wrong-pass") , "password" , locked);
        verify(mailer).sendLoginBlocked("jmappac13@example.com");
        // 막힌 뒤에는 맞는 비밀번호도 받지 않는다 (비밀번호 찾기로 새로 정해야 한다)
        fieldError(withdraw(ip , token , PASSWORD) , "password" , locked);
        fieldError(password(ip , token , PASSWORD , "new-pass-5678" , "new-pass-5678") , "currentPassword" , locked);
        assertThat(memberRepository.findById(member.getId())).isPresent();
        assertThat(passwordEncoder.matches(PASSWORD , reload(member).getPasswordHash())).isTrue();
        // 이미 로그인한 이 휴대폰은 그대로 쓴다
        me(token).andExpect(status().isOk());
        account(token).andExpect(status().isOk());
    }

    @Test
    void 비밀번호는_회원마다_하루_20번이고_넘으면_맞춰_보기_전에_막는다() throws Exception{
        Member member = save("jmappac08" , "앱계정여덟");
        String token = login(member);
        for(int i = 0; i < MemberLimiter.ACCOUNT_CHANGES_PER_DAY; i++){
            assertThat(memberLimiter.tryAccountChange(member.getId())).isTrue();
        }
        fieldError(password("203.0.113.153" , token , "wrong-pass" , "new-pass-5678" , "new-pass-5678") , "currentPassword" , LIMITED_TODAY);
        // 맞춰 보지 않아서 틀린 횟수가 늘지 않는다
        assertThat(jdbcTemplate.queryForObject("SELECT failed_logins FROM members WHERE id = ?" , Integer.class , member.getId())).isZero();
    }

    @Test
    void 같은_IP에서_너무_자주_하면_비밀번호_바꾸기와_탈퇴를_맞춰_보기_전에_막는다() throws Exception{
        Member member = save("jmappac09" , "앱계정아홉");
        String token = login(member);
        String ip = "203.0.113.154";
        while(memberLimiter.tryLogin(ip)){
            // 로그인과 함께 세는 IP의 횟수를 다 쓴다
        }
        fieldError(password(ip , token , PASSWORD , "new-pass-5678" , "new-pass-5678") , "currentPassword" , TOO_OFTEN);
        fieldError(withdraw(ip , token , PASSWORD) , "password" , TOO_OFTEN);
        assertThat(memberRepository.findById(member.getId())).isPresent();
        assertThat(passwordEncoder.matches(PASSWORD , reload(member).getPasswordHash())).isTrue();
    }

    @Test
    void 탈퇴하면_204이고_회원과_로그인이_지워지며_기록은_남는다() throws Exception{
        Member member = save("jmappac10" , "앱계정열");
        String token = login(member);
        String web = login(member);
        withdraw("203.0.113.155" , token , PASSWORD).andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"));
        entityManager.clear();
        assertThat(memberRepository.findById(member.getId())).isEmpty();
        expired(me(token));
        expired(me(web));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM member_logins WHERE member_id = ?" , Integer.class , member.getId())).isZero();
        assertThat(eventsOf(member)).containsExactly("WITHDRAW");
        // 탈퇴한 닉네임은 바로 다른 사람이 쓸 수 있다
        assertThat(memberRepository.findIdByNickname("앱계정열")).isEmpty();
    }

    @Test
    void 탈퇴_비밀번호가_비었거나_틀리면_웹과_같은_문구이고_회원은_남는다() throws Exception{
        Member member = save("jmappac11" , "앱계정열하나");
        String token = login(member);
        String ip = "203.0.113.156";
        fieldError(withdraw(ip , token , "") , "password" , "비밀번호를 넣어 주세요.");
        fieldError(withdraw(ip , token , "wrong-pass") , "password" , WRONG);
        assertThat(memberRepository.findById(member.getId())).isPresent();
        me(token).andExpect(status().isOk());
    }

    @Test
    void 쓰기_셋은_JSON으로_보낸_요청만_받는다() throws Exception{
        Member member = save("jmappac12" , "앱계정열둘");
        String token = login(member);
        // 다른 사이트의 form(JSON을 보낼 수 없다)은 본문을 읽기 전에 415다
        for(String path : new String[] {"/api/me/account/nickname" , "/api/me/account/password" , "/api/me/account/withdraw"}){
            mockMvc.perform(withToken(post(path) , token).contentType(MediaType.APPLICATION_FORM_URLENCODED).content("nickname=x&password=" + PASSWORD))
                    .andExpect(status().isUnsupportedMediaType());
        }
        assertThat(memberRepository.findById(member.getId())).isPresent();
        assertThat(reload(member).getNickname()).isEqualTo("앱계정열둘");
    }

    private Member save(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    private Member reload(Member member){
        entityManager.flush();
        entityManager.clear();
        return memberRepository.findById(member.getId()).orElseThrow();
    }

    // 로그인 하나 (로그인 유지, 앱의 로그인과 같은 30일)
    private String login(Member member){
        return loginService.start(member.getId() , true , REQUESTER);
    }

    private ResultActions account(String token) throws Exception{
        return mockMvc.perform(withToken(get("/api/me/account") , token));
    }

    private ResultActions me(String token) throws Exception{
        return mockMvc.perform(withToken(get("/api/me") , token));
    }

    private ResultActions nickname(String token , String nickname) throws Exception{
        return mockMvc.perform(withToken(post("/api/me/account/nickname") , token).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(Map.of("nickname" , nickname))));
    }

    private ResultActions password(String ip , String token , String current , String password , String again) throws Exception{
        return mockMvc.perform(withToken(post("/api/me/account/password") , token).with(from(ip)).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(Map.of("currentPassword" , current , "password" , password , "passwordAgain" , again))));
    }

    private ResultActions withdraw(String ip , String token , String password) throws Exception{
        return mockMvc.perform(withToken(post("/api/me/account/withdraw") , token).with(from(ip)).contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(Map.of("password" , password))));
    }

    // 로그인 값을 머리글에 싣는다 (null이면 싣지 않는다)
    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder withToken(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder , String token){
        return token == null ? builder : builder.header(HttpHeaders.AUTHORIZATION , "Bearer " + token);
    }

    // 요청을 보낸 IP를 바꾼다 (비밀번호를 맞춰 보는 횟수 제한은 IP마다 센다)
    private static RequestPostProcessor from(String ip){
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private MemberLogin loginRowOf(String token){
        return memberLoginRepository.findAll().stream().filter(row -> row.getTokenHash().equals(MemberTokens.sha256(token))).findFirst().orElseThrow();
    }

    // 이 회원의 기록 종류 (오래된 순). 테스트가 로그인을 만들 때 남는 LOGIN은 뺀다
    private List<String> eventsOf(Member member){
        return jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? AND type <> 'LOGIN' ORDER BY id" , String.class , member.getId());
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void expired(ResultActions result) throws Exception{
        MvcResult done = result.andExpect(status().isUnauthorized()).andReturn();
        assertThat((String) json(done).read("$.code")).isEqualTo("LOGIN_EXPIRED");
    }

    // 400과 그 칸의 문구 하나 (FieldErrorResponse, 코드는 INVALID_REQUEST)
    private static void fieldError(ResultActions result , String field , String message) throws Exception{
        MvcResult done = result.andExpect(status().isBadRequest()).andReturn();
        DocumentContext root = json(done);
        assertThat((String) root.read("$.code")).isEqualTo("INVALID_REQUEST");
        List<Map<String,String>> errors = root.read("$.fieldErrors");
        assertThat(errors).containsExactly(Map.of("field" , field , "message" , message));
    }
}
