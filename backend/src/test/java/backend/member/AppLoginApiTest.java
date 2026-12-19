package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.member.model.dto.AppLoggedIn;
import backend.member.model.dto.AppLoginForm;
import backend.member.model.entity.Member;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.service.DeviceNames;
import backend.member.service.LoginService;
import backend.member.service.MemberLimiter;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

// 앱의 로그인, 로그아웃, 내 정보 API (JM-136)를 실제 요청과 실제 DB로 확인한다
// - 웹 로그인과 같은 확인(LoginService), 같은 문구, 같은 횟수 제한을 쓰는지
// - 로그인 값을 쿠키가 아니라 답(JSON)으로 주고, 앱이 그 값을 머리글(Authorization: Bearer)로 실어 내 정보를 보고 로그아웃하는지
// - 끝난 로그인 값은 401 LOGIN_EXPIRED로 알려 앱이 지우게 하는지
// 메일은 보내지 않는다 (MockitoBean): 열 번 틀려 막을 때 보내는 안내만 센다
// IP는 203.0.113.0/24(문서용으로 남겨 둔 대역)를 테스트마다 다르게 쓴다: 로그인 횟수 제한(MemberLimiter)은 IP마다 세고, 다른 테스트와 겹치지 않게
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppLoginApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    private static final String IOS_APP = "JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)";
    private static final String ANDROID_APP = "JjikmukApp/0.1.0+1 (ANDROID 17; RELEASE)";
    private static final String WRONG = "아이디나 비밀번호가 맞지 않아요.";
    private static final String BLOCKED = "비밀번호를 10번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요.";
    private static final String TOO_OFTEN = "로그인을 너무 자주 했어요. 잠시 후 다시 해 주세요.";
    private static final String FORM_TOKEN = "c".repeat(64);
    // 테스트가 서비스를 바로 부를 때의 요청한 쪽 (웹 브라우저로 한 로그인처럼)
    private static final Requester WEB = new Requester("203.0.113.199" , "JmTest/1.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberLoginRepository memberLoginRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private MemberLimiter memberLimiter;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 로그인하면_로그인_값과_닉네임을_답으로_주고_쿠키는_주지_않는다() throws Exception{
        Member member = save("jmapp01" , "앱로그인일");

        // 웹 로그인처럼 아이디의 앞뒤 빈칸과 대문자를 받는다
        MvcResult result = login("203.0.113.101" , " JMAPP01 " , PASSWORD , IOS_APP)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();

        DocumentContext json = json(result);
        Map<String,Object> root = json.read("$");
        assertThat(root).containsOnlyKeys("token" , "nickname").containsEntry("nickname" , "앱로그인일");
        String token = json.read("$.token");
        assertThat(token).matches("[0-9a-f]{64}");
        // 앱은 쿠키를 쓰지 않는다
        assertThat(result.getResponse().getCookies()).isEmpty();

        // DB에는 값이 아니라 해시가 있고, 늘 30일이다 (웹의 "로그인 유지"를 켠 것과 같다)
        MemberLogin row = loginRowOf(token);
        assertThat(row.getMemberId()).isEqualTo(member.getId());
        assertThat(Duration.between(row.getCreatedAt() , row.getExpiresAt())).isEqualTo(LoginService.KEEP);

        // 그 값을 머리글에 실어 내 정보를 본다. 방식 이름은 대소문자를 가리지 않는다
        me(token).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andExpect(jsonPath("$.nickname").value("앱로그인일"));
        mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "bearer " + token)).andExpect(status().isOk());
        // 웹에서 닉네임을 바꾸면 내 정보도 바뀐 닉네임이다
        jdbcTemplate.update("UPDATE members SET nickname = ? WHERE id = ?" , "앱로그인바뀜" , member.getId());
        me(token).andExpect(jsonPath("$.nickname").value("앱로그인바뀜"));
    }

    @Test
    void 로그인_값이_없거나_끝났거나_모양이_다르면_내_정보는_401이다() throws Exception{
        Member member = save("jmapp02" , "앱로그인이");
        String token = loginService.start(member.getId() , true , WEB);

        expired(mockMvc.perform(get("/api/me")));
        expired(mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer " + "0".repeat(64))));
        expired(mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer " + token.toUpperCase())));
        expired(mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Basic " + token)));
        expired(mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer")));
        // 쿠키로는 앱의 주소에서 회원을 알아보지 않는다
        expired(mockMvc.perform(get("/api/me").cookie(new Cookie("jm_login" , token))));
        me(token).andExpect(status().isOk());

        // 30일이 지난 값 (MemberPagesTest와 같은 방법으로 끝난 때를 앞으로 당긴다)
        jdbcTemplate.update("UPDATE member_logins SET expires_at = expires_at - INTERVAL 30 DAY WHERE token_hash = ?" , MemberTokens.sha256(token));
        expired(me(token));
    }

    @Test
    void 틀리면_401과_웹과_같은_문구이고_열_번째에_막혀_403이다() throws Exception{
        Member member = save("jmapp03" , "앱로그인삼");
        String ip = "203.0.113.103";
        // 이미 로그인해 둔 기기
        String kept = loginService.start(member.getId() , true , WEB);

        for(int i = 1; i <= 4; i++){
            failed(login(ip , "jmapp03" , "wrong" , IOS_APP) , 401 , "LOGIN_FAILED" , WRONG);
        }
        for(int left = 5; left >= 1; left--){
            failed(login(ip , "jmapp03" , "wrong" , IOS_APP) , 401 , "LOGIN_FAILED" , WRONG + " " + left + "번 더 틀리면 로그인이 막혀요.");
        }
        failed(login(ip , "jmapp03" , "wrong" , IOS_APP) , 403 , "LOGIN_LOCKED" , BLOCKED);
        // 막힌 뒤에는 맞는 비밀번호도 받지 않고, 안내 메일은 한 번만 보낸다
        failed(login(ip , "jmapp03" , PASSWORD , IOS_APP) , 403 , "LOGIN_LOCKED" , BLOCKED);
        verify(mailer , times(1)).sendLoginBlocked("jmapp03@example.com");
        // 이미 로그인한 기기는 그대로 쓴다 (남이 일부러 틀려도 주인이 쫓겨나지 않게, 웹과 같다)
        assertThat(loginService.find(kept)).isPresent();

        // 없는 아이디와 빈 칸도 같은 답이다 (앱은 빈 칸이면 보내기 전에 칸 아래에 알린다)
        failed(login(ip , "nobody03" , PASSWORD , IOS_APP) , 401 , "LOGIN_FAILED" , WRONG);
        failed(send(ip , "{}" , IOS_APP) , 401 , "LOGIN_FAILED" , WRONG);
        // JSON이 아니면 본문을 읽지 않는다 (다른 사이트의 form은 JSON을 보낼 수 없다)
        mockMvc.perform(post("/api/login").with(from(ip)).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("loginId=jmapp03&password=" + PASSWORD)).andExpect(status().isUnsupportedMediaType());
    }

    // 회원이 아닌 아이디도 같은 수를 세서 회원의 아이디와 같은 답이다 (JM-157, 웹은 MemberPagesTest): 상태, 코드, 문구가 모두 같다
    // 막힘 메일은 회원에게만 간다
    @Test
    void 회원이_아닌_아이디도_회원의_아이디와_같은_답이다() throws Exception{
        save("jmapp12" , "앱로그인십이");
        String ip = "203.0.113.112";
        for(int i = 1; i <= 11; i++){
            int status = i <= 9 ? 401 : 403;
            String code = i <= 9 ? "LOGIN_FAILED" : "LOGIN_LOCKED";
            String message = i <= 4 ? WRONG : i <= 9 ? WRONG + " " + (10 - i) + "번 더 틀리면 로그인이 막혀요." : BLOCKED;
            failed(login(ip , "jmapp12" , "wrong" , IOS_APP) , status , code , message);
            failed(login(ip , "nobody12" , "wrong" , IOS_APP) , status , code , message);
        }
        verify(mailer , times(1)).sendLoginBlocked(any());
        verify(mailer).sendLoginBlocked("jmapp12@example.com");
    }

    // 같은 IP의 로그인 한도(1분에 30번, MemberLimiter)는 웹과 앱이 함께 쓰고, 비밀번호를 맞춰 보기 전에 본다
    // 한도는 2초마다 한 번씩 다시 찬다. 서른 번을 모두 로그인 요청(번마다 비밀번호 해시를 맞춰 봄)으로 채우면
    // 느린 컴퓨터(GitHub Actions)에서는 그사이 한 번이 다시 차서 429가 나지 않을 수 있다.
    // 그래서 스물여덟 번은 한도를 바로 쓰고, 남은 두 번만 앱과 웹의 로그인으로 쓴다 (JM-136 검토)
    @Test
    void 같은_IP에서_1분에_30번을_넘으면_429이고_웹_로그인과_함께_세며_비밀번호를_맞춰_보기_전에_막는다() throws Exception{
        Member member = save("jmapp04" , "앱로그인사");
        String ip = "203.0.113.104";
        for(int i = 1; i <= 28; i++){
            assertThat(memberLimiter.tryLogin(ip)).isTrue();
        }
        // 스물아홉 번째는 앱, 서른 번째는 웹 로그인 화면으로 (둘 다 틀린 비밀번호라 틀린 횟수가 2)
        failed(login(ip , "jmapp04" , "wrong" , ANDROID_APP) , 401 , "LOGIN_FAILED" , WRONG);
        mockMvc.perform(webLogin(ip , "jmapp04" , "wrong")).andExpect(view().name("member/login")).andExpect(model().attribute("loginError" , WRONG));
        assertThat(failuresOf(member)).isEqualTo(2);
        int events = eventsOf(member).size();
        long logins = memberLoginRepository.count();

        // 서른한 번째부터: 틀린 비밀번호도 맞는 비밀번호도 맞춰 보지 않는다 (틀린 횟수와 기록이 늘지 않고, 로그인 값도 주지 않는다)
        failed(login(ip , "jmapp04" , "wrong" , ANDROID_APP) , 429 , "TOO_MANY_LOGINS" , TOO_OFTEN);
        failed(login(ip , "jmapp04" , PASSWORD , ANDROID_APP) , 429 , "TOO_MANY_LOGINS" , TOO_OFTEN);
        mockMvc.perform(webLogin(ip , "jmapp04" , PASSWORD)).andExpect(model().attribute("loginError" , TOO_OFTEN));
        assertThat(failuresOf(member)).isEqualTo(2);
        assertThat(eventsOf(member)).hasSize(events);
        assertThat(memberLoginRepository.count()).isEqualTo(logins);

        // 다른 IP는 그대로다
        tokenOf(login("203.0.113.105" , "jmapp04" , PASSWORD , ANDROID_APP));
    }

    // 열 번의 틀림은 웹과 앱을 합해 센다 (같은 회원의 같은 칸, members.failed_logins). 앱으로 한 시도의 기록에는 앱의 이름표가 남는다
    // 기록: 틀림 아홉 번(LOGIN_WRONG), 열 번째에 막힘(LOGIN_BLOCKED), 막힌 뒤의 시도(LOGIN_REFUSED)
    @Test
    void 웹과_앱에서_틀린_횟수를_합해_열_번째에_막는다() throws Exception{
        Member member = save("jmapp05" , "앱로그인오");
        String ip = "203.0.113.109";
        for(int i = 1; i <= 4; i++){
            failed(login(ip , "jmapp05" , "wrong" , IOS_APP) , 401 , "LOGIN_FAILED" , WRONG);
        }
        for(int left = 5; left >= 1; left--){
            mockMvc.perform(webLogin(ip , "jmapp05" , "wrong")).andExpect(model().attribute("loginError" , WRONG + " " + left + "번 더 틀리면 로그인이 막혀요."));
        }
        failed(login(ip , "jmapp05" , "wrong" , IOS_APP) , 403 , "LOGIN_LOCKED" , BLOCKED);
        // 막힌 뒤의 웹 로그인도 같은 문구다 (LoginMessages.locked)
        mockMvc.perform(webLogin(ip , "jmapp05" , PASSWORD)).andExpect(model().attribute("loginError" , BLOCKED));
        verify(mailer , times(1)).sendLoginBlocked("jmapp05@example.com");

        List<String> types = eventsOf(member);
        assertThat(types.subList(0 , 9)).containsOnly("LOGIN_WRONG");
        assertThat(types.subList(9 , types.size())).containsExactly("LOGIN_BLOCKED" , "LOGIN_REFUSED");
        List<String> agents = jdbcTemplate.queryForList("SELECT user_agent FROM user_events WHERE member_id = ? ORDER BY id" , String.class ,
                member.getId());
        assertThat(agents.subList(0 , 4)).containsOnly(IOS_APP);
        assertThat(agents.get(9)).isEqualTo(IOS_APP);
    }

    @Test
    void 로그아웃하면_이_앱의_로그인만_끝나고_답은_늘_204다() throws Exception{
        Member member = save("jmapp06" , "앱로그인육");
        String ip = "203.0.113.106";
        String app = tokenOf(login(ip , "jmapp06" , PASSWORD , IOS_APP));
        String web = loginService.start(member.getId() , true , WEB);

        mockMvc.perform(post("/api/logout").with(from(ip)).header("User-Agent" , IOS_APP).header(HttpHeaders.AUTHORIZATION , "Bearer " + app))
                .andExpect(status().isNoContent());
        expired(me(app));
        assertThat(memberLoginRepository.findAll()).noneMatch(row -> row.getTokenHash().equals(MemberTokens.sha256(app)));
        // 다른 기기(웹)의 로그인은 그대로다
        assertThat(loginService.find(web)).isPresent();

        // 이미 끝난 값이나 머리글 없이 보내도 204다 (앱은 답과 상관없이 기기의 값을 지운다)
        mockMvc.perform(post("/api/logout").with(from(ip)).header(HttpHeaders.AUTHORIZATION , "Bearer " + app)).andExpect(status().isNoContent());
        mockMvc.perform(post("/api/logout").with(from(ip))).andExpect(status().isNoContent());

        // 기록: 앱의 로그인, 웹의 로그인, 앱의 로그아웃 한 번 (끝난 값으로 한 로그아웃은 남기지 않는다)
        assertThat(jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? ORDER BY id" , String.class , member.getId()))
                .containsExactly("LOGIN" , "LOGIN" , "LOGOUT");
    }

    // 웹의 "다른 기기 모두 로그아웃"과 비밀번호 바꾸기는 같은 member_logins를 지워서 앱의 로그인도 끝난다
    @Test
    void 웹에서_다른_기기를_모두_로그아웃하면_앱의_로그인도_끝난다() throws Exception{
        Member member = save("jmapp07" , "앱로그인칠");
        String app = tokenOf(login("203.0.113.107" , "jmapp07" , PASSWORD , IOS_APP));
        String web = loginService.start(member.getId() , true , WEB);

        mockMvc.perform(post("/me/account/logins/others").cookie(new Cookie("jm_login" , web)).cookie(new Cookie("jm_form" , FORM_TOKEN))
                .param("_csrf" , FORM_TOKEN)).andExpect(status().is3xxRedirection());
        expired(me(app));
        assertThat(loginService.find(web)).isPresent();
    }

    // 웹에서 비밀번호를 바꾸거나 탈퇴하면 그 회원의 다른 로그인(member_logins의 줄)이 모두 끝나서 앱의 로그인도 끝난다 (JM-136 검토)
    // (비밀번호 찾기로 새 비밀번호를 정했을 때도 같은 줄을 모두 지운다: FindAccountPagesTest가 본다)
    @Test
    void 웹에서_비밀번호를_바꾸거나_탈퇴하면_앱의_로그인도_끝난다() throws Exception{
        Member member = save("jmapp10" , "앱로그인십");
        String ip = "203.0.113.110";
        String app = tokenOf(login(ip , "jmapp10" , PASSWORD , IOS_APP));
        String web = loginService.start(member.getId() , true , WEB);

        mockMvc.perform(post("/me/account/password").cookie(new Cookie("jm_login" , web)).cookie(new Cookie("jm_form" , FORM_TOKEN))
                .param("_csrf" , FORM_TOKEN).param("currentPassword" , PASSWORD).param("password" , "jjikmuk-5678").param("passwordAgain" , "jjikmuk-5678"))
                .andExpect(status().is3xxRedirection());
        expired(me(app));

        // 새 비밀번호로 앱에 다시 로그인한 뒤 웹에서 탈퇴한다
        String again = tokenOf(login(ip , "jmapp10" , "jjikmuk-5678" , IOS_APP));
        me(again).andExpect(status().isOk());
        String renewed = loginService.start(member.getId() , true , WEB);
        mockMvc.perform(post("/me/account/withdraw").cookie(new Cookie("jm_login" , renewed)).cookie(new Cookie("jm_form" , FORM_TOKEN))
                .param("_csrf" , FORM_TOKEN).param("password" , "jjikmuk-5678")).andExpect(status().is3xxRedirection());
        expired(me(again));
        assertThat(memberRepository.findById(member.getId())).isEmpty();
    }

    // 받은 값과 주는 값의 toString은 로그인 값, 아이디, 비밀번호를 적지 않는다 (디버그 로그에 본문이 찍혀도 보이지 않게, JM-136 검토)
    @Test
    void 로그인의_받는_값과_주는_값은_로그에_찍혀도_가려진다(){
        String token = "d".repeat(64);
        assertThat(new AppLoginForm("jmapp11" , PASSWORD).toString()).doesNotContain("jmapp11").doesNotContain(PASSWORD).contains("(가림)");
        assertThat(new AppLoggedIn(token , "앱로그인십일").toString()).doesNotContain(token).contains("앱로그인십일");
    }

    // 로그인 기록(계정 화면)에는 User-Agent 전체가 남고, 화면에는 "찍먹 앱"으로 보인다 (DeviceNames)
    @Test
    void 앱으로_한_로그인은_로그인_기록에_찍먹_앱으로_보인다() throws Exception{
        Member member = save("jmapp08" , "앱로그인팔");
        login("203.0.113.108" , "jmapp08" , PASSWORD , IOS_APP).andExpect(status().isOk());
        login("203.0.113.108" , "jmapp08" , PASSWORD , ANDROID_APP).andExpect(status().isOk());

        List<String> agents = jdbcTemplate.queryForList("SELECT user_agent FROM user_events WHERE member_id = ? AND type = 'LOGIN' ORDER BY id" ,
                String.class , member.getId());
        assertThat(agents).containsExactly(IOS_APP , ANDROID_APP);
        assertThat(agents.stream().map(DeviceNames::of)).containsExactly("아이폰 또는 아이패드, 찍먹 앱" , "안드로이드, 찍먹 앱");
    }

    private Member save(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 이어서 틀린 횟수 (DB의 값)
    private int failuresOf(Member member){
        return jdbcTemplate.queryForObject("SELECT failed_logins FROM members WHERE id = ?" , Integer.class , member.getId());
    }

    // 이 회원의 기록 종류 (오래된 순)
    private List<String> eventsOf(Member member){
        return jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? ORDER BY id" , String.class , member.getId());
    }

    private ResultActions login(String ip , String loginId , String password , String userAgent) throws Exception{
        return send(ip , jsonMapper.writeValueAsString(Map.of("loginId" , loginId , "password" , password)) , userAgent);
    }

    private ResultActions send(String ip , String body , String userAgent) throws Exception{
        return mockMvc.perform(post("/api/login").with(from(ip)).header("User-Agent" , userAgent)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions me(String token) throws Exception{
        return mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer " + token));
    }

    // 웹 로그인 화면의 form (회원 화면의 CSRF 값을 함께 보낸다, MemberPagesTest와 같다)
    private MockHttpServletRequestBuilder webLogin(String ip , String loginId , String password){
        return post("/login").with(from(ip)).cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN)
                .param("loginId" , loginId).param("password" , password);
    }

    // 요청을 보낸 IP를 바꾼다 (로그인 횟수 제한은 IP마다 센다)
    private static RequestPostProcessor from(String ip){
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private String tokenOf(ResultActions result) throws Exception{
        return json(result.andExpect(status().isOk()).andReturn()).read("$.token");
    }

    private MemberLogin loginRowOf(String token){
        return memberLoginRepository.findAll().stream().filter(row -> row.getTokenHash().equals(MemberTokens.sha256(token))).findFirst().orElseThrow();
    }

    private void expired(ResultActions result) throws Exception{
        failed(result , 401 , "LOGIN_EXPIRED" , "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.");
    }

    // 오류 JSON: 상태, 코드, 문구 (모양은 다른 오류와 같다: code, message, traceId)
    private void failed(ResultActions result , int status , String code , String message) throws Exception{
        MvcResult done = result.andExpect(status().is(status)).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , code).containsEntry("message" , message);
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
