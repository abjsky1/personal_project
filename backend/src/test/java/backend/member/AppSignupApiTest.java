package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.member.model.dto.AppCodeChecked;
import backend.member.model.dto.AppCodeSent;
import backend.member.model.dto.AppNewPasswordForm;
import backend.member.model.dto.AppTicketForm;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.PasswordResetRepository;
import backend.member.model.repository.PendingSignupRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

// 앱의 회원가입과 아이디, 비밀번호 찾기 API (JM-155)를 실제 요청과 실제 DB로 확인한다
// - 웹의 가입 화면과 찾기 화면(SignupController, FindAccountController)과 같은 처리, 같은 문구인지 (문구는 글자 그대로 적어, 한쪽만 바뀌면 걸린다)
// - 가입표와 찾기표를 쿠키 대신 JSON으로 주고받는지, 코드가 맞으면 로그인 값을 주는지, 새 비밀번호를 정하면 다른 로그인이 모두 끝나는지
// - 맞는 계정이 있든 없든 답이 같은지 (메일에서만 갈린다)
// 코드를 넣는 사이 다른 사람이 같은 아이디로 가입한 갈래는 AppSignupRaceTest가 본다 (DB의 유일 조건이 막는 것이라 테스트 트랜잭션 안에서는 볼 수 없다)
// 메일은 보내지 않고(MockitoBean) 보내려던 코드를 꺼내 쓴다
// IP는 192.0.2.0/24(문서용으로 남겨 둔 대역, 다른 회원 테스트가 쓰지 않는다)를 테스트마다 다르게 쓴다: 메일 한도와 가입 시작 한도(MemberLimiter)는 IP마다 센다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppSignupApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    // 웹의 가입 form에 함께 보내는 값 (MemberFormToken: 쿠키 jm_form과 _csrf가 같아야 한다, MemberPagesTest와 같다)
    private static final String FORM_TOKEN = "a".repeat(64);
    private static final String NEW_PASSWORD = "jjikmuk-5678";
    private static final Requester REQUESTER = new Requester("192.0.2.250" , "JmTest/1.0");
    // 웹의 가입 화면, 코드 화면, 찾기 화면과 같은 문구
    private static final String ID_IN_USE = "이미 쓰고 있는 아이디예요.";
    private static final String NICKNAME_IN_USE = "다른 회원이 쓰고 있는 닉네임이에요.";
    private static final String CODE_MAIL_LIMITED = "지금은 코드를 보낼 수 없어요. 잠시 후 다시 해 주세요.";
    private static final String CODE_USED_UP = "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요.";
    private static final String CODE_RESENT = "코드를 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.";
    private static final String MAIL_RESENT = "메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.";
    private static final String RESEND_WAIT = "코드를 보낸 지 얼마 안 됐어요. 1분 뒤에 다시 받아 주세요.";
    private static final String VERIFIED_EXPIRED = "코드를 확인한 지 10분이 지났어요. 처음부터 다시 해 주세요.";
    private static final String ALREADY_RESET = "비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.";
    private static final String PASSWORD_RESET = "새 비밀번호를 정했어요. 다른 기기의 로그인은 모두 끊었어요.";
    private static final String SIGNUP_GONE = "진행 중인 가입이 없어요. 처음부터 다시 해 주세요.";
    private static final String FIND_GONE = "진행 중인 비밀번호 찾기가 없어요. 처음부터 다시 해 주세요.";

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
    private LoginService loginService;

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
    void 가입은_칸을_보내면_가입표를_받고_코드를_넣으면_회원이_되어_로그인_값을_받는다() throws Exception{
        String ip = "192.0.2.1";
        // 1. 가입 시작: 가입표와 코드를 보낸 이메일(소문자로 맞춘 값). 캐시에 남기지 않는다
        MvcResult started = signup(ip , "jmappsu01" , "JmAppSu01@Example.com" , "앱가입하나" , true).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> root = json(started).read("$");
        assertThat(root).containsOnlyKeys("ticket" , "email");
        assertThat(root.get("email")).isEqualTo("jmappsu01@example.com");
        String ticket = (String) root.get("ticket");
        assertThat(MemberTokens.isToken(ticket)).isTrue();
        String code = sentSignupCode("jmappsu01@example.com" , 1);
        // 가입표는 해시로만 남는다 (웹의 쿠키와 같다)
        assertThat(pendingSignupRepository.findByTicketHash(MemberTokens.sha256(ticket))).isPresent();

        // 2. 틀린 코드: 400과 code의 문구 (남은 횟수, 웹과 같다)
        fieldError(signupCode(ip , ticket , wrong(code)) , "code" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요.");
        // 3. 맞는 코드: 회원이 되고 로그인 값과 닉네임을 받는다 (앱의 로그인과 같은 모양)
        MvcResult done = signupCode(ip , ticket , " " + code + " ").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> loggedIn = json(done).read("$");
        assertThat(loggedIn).containsOnlyKeys("token" , "nickname");
        assertThat(loggedIn.get("nickname")).isEqualTo("앱가입하나");
        String token = (String) loggedIn.get("token");
        Member member = memberRepository.findByLoginId("jmappsu01").orElseThrow();
        assertThat(member.getEmail()).isEqualTo("jmappsu01@example.com");
        assertThat(passwordEncoder.matches(PASSWORD , member.getPasswordHash())).isTrue();
        // 받은 값으로 앱의 내 정보가 열린다. 로그인은 앱의 로그인처럼 30일이다
        mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isOk());
        assertThat(memberLoginRepository.findAll().stream().filter(row -> row.getTokenHash().equals(MemberTokens.sha256(token)))
                .findFirst().orElseThrow().getExpiresAt()).isAfter(Instant.now().plus(Duration.ofDays(29)));
        // 가입 줄은 지워지고, 같은 가입표는 다시 쓸 수 없다
        assertThat(pendingSignupRepository.findByTicketHash(MemberTokens.sha256(ticket))).isEmpty();
        gone(signupCode(ip , ticket , code) , "SIGNUP_GONE" , SIGNUP_GONE);
        assertThat(eventsOf(member.getId())).containsExactly("SIGNUP" , "LOGIN");
    }

    @Test
    void 가입_칸이_틀리거나_아이디와_닉네임을_다른_회원이_쓰면_웹과_같은_칸의_문구다() throws Exception{
        String ip = "192.0.2.2";
        save("jmappsu02" , "jmappsu02@example.com" , "앱가입둘");
        fieldError(signup(ip , "jmappsu02" , "new02@example.com" , "앱가입둘새" , true) , "loginId" , ID_IN_USE);
        fieldError(signup(ip , "jmappsu02b" , "new02@example.com" , "앱가입둘" , true) , "nickname" , NICKNAME_IN_USE);
        fieldError(signup(ip , "jmappsu02b" , "new02@example.com" , "앱가입둘새" , false) , "over14" , "만 14세 이상만 가입할 수 있어요.");
        fieldError(signup(ip , "JM" , "new02@example.com" , "앱가입둘새" , true) , "loginId" , "아이디는 영문 소문자와 숫자 4~20자로 정해 주세요.");
        fieldError(signup(ip , "jmappsu02b" , "not-an-email" , "앱가입둘새" , true) , "email" , "이메일 주소를 확인해 주세요.");
        // 비밀번호는 72바이트까지 (한글 25자 = 75바이트)
        Map<String,Object> body = signupBody("jmappsu02b" , "new02@example.com" , "앱가입둘새" , true);
        body.put("password" , "가".repeat(25));
        fieldError(mockMvc.perform(post("/api/signup").with(from(ip)).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body))) ,
                "passwordFits" , "비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.");
        verify(mailer , never()).sendSignupCode(any() , any());
        verify(mailer , never()).sendAlreadyMember(any());
    }

    @Test
    void 이미_가입한_이메일이어도_같은_답이고_그_메일함에는_코드_대신_안내가_간다() throws Exception{
        String ip = "192.0.2.3";
        save("jmappsu03" , "jmappsu03@example.com" , "앱가입셋");
        MvcResult started = signup(ip , "jmappsu03b" , "jmappsu03@example.com" , "앱가입셋새" , true).andExpect(status().isOk()).andReturn();
        Map<String,Object> root = json(started).read("$");
        assertThat(root).containsOnlyKeys("ticket" , "email");
        verify(mailer).sendAlreadyMember("jmappsu03@example.com");
        verify(mailer , never()).sendSignupCode(any() , any());
    }

    // 가입 시작은 아이디와 닉네임이 있는지 보기 전에 IP마다 한 시간 60번까지 센다 (JM-156). 웹과 앱이 한 몫을 함께 쓴다
    // 다른 회원이 쓰는 아이디로 거듭 보내면 60번째까지는 아이디 칸의 문구이고, 61번째부터는 이메일 칸의 한도 문구다
    @Test
    void 가입_시작은_IP마다_웹과_합쳐_한_시간_60번이고_넘으면_아이디가_있는지_알려_주지_않는다() throws Exception{
        String ip = "192.0.2.11";
        save("jmappsu11" , "jmappsu11@example.com" , "앱가입한도");
        long before = pendingSignupRepository.count();
        // 웹의 가입 시작 10번과 앱의 50번
        for(int i = 0; i < 10; i++){
            mockMvc.perform(post("/signup").with(from(ip)).cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN)
                    .param("loginId" , "jmappsu11").param("email" , "jmapplw" + i + "@example.com").param("password" , PASSWORD)
                    .param("nickname" , "앱가입한도새").param("over14" , "true"))
                    .andExpect(model().attributeHasFieldErrorCode("form" , "loginId" , "taken"));
        }
        for(int i = 0; i < 50; i++){
            fieldError(signup(ip , "jmappsu11" , "jmappla" + i + "@example.com" , "앱가입한도새" , true) , "loginId" , ID_IN_USE);
        }
        // 61번째는 같은 아이디여도 loginId가 아니라 email의 한도 문구 하나다 (웹의 가입 화면과 같다)
        fieldError(signup(ip , "jmappsu11" , "jmappsu11b@example.com" , "앱가입한도새" , true) , "email" , CODE_MAIL_LIMITED);
        // 아이디와 닉네임이 모두 새것인 가입도 이 IP에서는 같은 답이다
        fieldError(signup(ip , "jmappsu11c" , "jmappsu11c@example.com" , "앱가입한도새" , true) , "email" , CODE_MAIL_LIMITED);
        // 같은 때 다른 IP에서는 그대로 알려 준다
        fieldError(signup("192.0.2.12" , "jmappsu11" , "jmappsu11b@example.com" , "앱가입한도새" , true) , "loginId" , ID_IN_USE);
        verify(mailer , never()).sendSignupCode(any() , any());
        verify(mailer , never()).sendAlreadyMember(any());
        assertThat(pendingSignupRepository.count()).isEqualTo(before);
    }

    @Test
    void 코드를_다섯_번_틀리면_더_넣을_수_없고_다시_받기는_1분_뒤에_새_코드를_보낸다() throws Exception{
        String ip = "192.0.2.4";
        String ticket = startedTicket(signup(ip , "jmappsu04" , "jmappsu04@example.com" , "앱가입넷" , true));
        String first = sentSignupCode("jmappsu04@example.com" , 1);
        // 1분이 안 됐다: 400과 code의 문구
        fieldError(signupResend(ip , ticket) , "code" , RESEND_WAIT);
        movePending(ticket , "code_sent_at" , Duration.ofSeconds(61));
        MvcResult resent = signupResend(ip , ticket).andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        assertThat((String) json(resent).read("$.notice")).isEqualTo(CODE_RESENT);
        String second = sentSignupCode("jmappsu04@example.com" , 2);
        // 앞의 코드는 쓸 수 없다
        if(!first.equals(second)){
            fieldError(signupCode(ip , ticket , first) , "code" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요.");
        }
        // 틀린 코드 다섯 번째에는 더 넣을 수 없다는 문구, 그 뒤로는 맞는 코드도 받지 않는다
        for(int i = 0; i < 3; i++){
            signupCode(ip , ticket , wrong(second)).andExpect(status().isBadRequest());
        }
        if(first.equals(second)){
            signupCode(ip , ticket , wrong(second)).andExpect(status().isBadRequest());
        }
        fieldError(signupCode(ip , ticket , wrong(second)) , "code" , CODE_USED_UP);
        fieldError(signupCode(ip , ticket , second) , "code" , CODE_USED_UP);
        assertThat(memberRepository.findByLoginId("jmappsu04")).isEmpty();
    }

    @Test
    void 가입표가_없거나_틀리면_410이다() throws Exception{
        String ip = "192.0.2.6";
        for(String ticket : new String[] {null , "" , "a".repeat(64) , "모양이 다른 값"}){
            gone(signupCode(ip , ticket , "123456") , "SIGNUP_GONE" , SIGNUP_GONE);
            gone(signupResend(ip , ticket) , "SIGNUP_GONE" , SIGNUP_GONE);
        }
        gone(mockMvc.perform(post("/api/signup/code").with(from(ip)).contentType(MediaType.APPLICATION_JSON).content("{}")) , "SIGNUP_GONE" ,
                SIGNUP_GONE);
    }

    @Test
    void 여덟_주소_모두_JSON으로_보낸_POST만_받는다() throws Exception{
        for(String path : List.of("/api/signup" , "/api/signup/code" , "/api/signup/code/resend" , "/api/find/id" , "/api/find/password" ,
                "/api/find/password/code" , "/api/find/password/code/resend" , "/api/find/password/new")){
            mockMvc.perform(get(path)).andExpect(status().isMethodNotAllowed());
            // 다른 사이트의 form은 JSON을 보낼 수 없다: 본문을 읽기 전에 415
            mockMvc.perform(post(path).contentType(MediaType.APPLICATION_FORM_URLENCODED).content("email=jm%40example.com"))
                    .andExpect(status().isUnsupportedMediaType());
        }
    }

    @Test
    void 아이디_찾기는_가입한_이메일이든_아니든_같은_답이고_메일에서만_갈린다() throws Exception{
        String ip = "192.0.2.7";
        save("jmappsu07" , "jmappsu07@example.com" , "앱찾기일곱");
        // 이메일은 대소문자를 가리지 않는다. 답은 넣은 그대로다 (웹의 "...로 메일을 보냈어요."와 같다)
        // 앞뒤 빈칸은 앱이 떼고 보낸다 (웹은 브라우저의 이메일 칸이 뗀다. 서버의 칸 검사는 웹과 같아 빈칸이 있으면 이메일 모양이 아니다)
        MvcResult found = findId(ip , "JmAppSu07@Example.com").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> foundRoot = json(found).read("$");
        assertThat(foundRoot).containsExactly(Map.entry("email" , "JmAppSu07@Example.com"));
        verify(mailer).sendLoginId("jmappsu07@example.com" , "jmappsu07");
        MvcResult none = findId(ip , "nobody07@example.com").andExpect(status().isOk()).andReturn();
        Map<String,Object> noneRoot = json(none).read("$");
        assertThat(noneRoot).containsExactly(Map.entry("email" , "nobody07@example.com"));
        verify(mailer).sendNoAccountForId("nobody07@example.com");
        fieldError(findId(ip , "not-an-email") , "email" , "이메일 주소를 확인해 주세요.");
    }

    @Test
    void 비밀번호_찾기는_코드를_맞히면_새_찾기표를_받고_새_비밀번호를_정하면_다른_로그인이_모두_끝나고_이_앱만_로그인한다() throws Exception{
        String ip = "192.0.2.8";
        Member member = save("jmappsu08" , "jmappsu08@example.com" , "앱찾기여덟");
        String web = loginService.start(member.getId() , true , REQUESTER);
        String otherApp = loginService.start(member.getId() , true , REQUESTER);

        // 1. 시작: 찾기표와 메일을 보낸 이메일
        MvcResult started = findPassword(ip , " JmAppSu08 " , "JmAppSu08@Example.com").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> root = json(started).read("$");
        assertThat(root).containsOnlyKeys("ticket" , "email");
        assertThat(root.get("email")).isEqualTo("jmappsu08@example.com");
        String ticket = (String) root.get("ticket");
        String code = sentPasswordCode("jmappsu08@example.com" , 1);

        // 2. 코드를 맞히기 전에는 새 비밀번호를 정할 수 없다 (칸을 보기 전에 410)
        gone(newPassword(ip , ticket , NEW_PASSWORD , NEW_PASSWORD) , "FIND_GONE" , FIND_GONE);
        fieldError(passwordCode(ip , ticket , wrong(code)) , "code" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요.");
        MvcResult checked = passwordCode(ip , ticket , code).andExpect(status().isOk()).andReturn();
        Map<String,Object> verified = json(checked).read("$");
        assertThat(verified).containsOnlyKeys("ticket" , "loginId");
        assertThat(verified.get("loginId")).isEqualTo("jmappsu08");
        String renewed = (String) verified.get("ticket");
        // 맞히면 찾기표가 새것으로 바뀐다: 앞의 표로는 다음 차례로 갈 수 없다
        assertThat(renewed).isNotEqualTo(ticket);
        gone(passwordCode(ip , ticket , code) , "FIND_GONE" , FIND_GONE);
        // 맞힌 표로 다시 보내도(앱이 새 비밀번호 화면에서 돌아와 [확인]을 다시 누름) 같은 표와 아이디를 준다.
        // 맞힌 답을 받지 못한 앱은 앞의 표만 있어 바로 위처럼 410이다
        MvcResult again = passwordCode(ip , renewed , code).andExpect(status().isOk()).andReturn();
        assertThat((String) json(again).read("$.ticket")).isEqualTo(renewed);
        // 맞힌 뒤에는 코드를 다시 받을 차례가 아니다
        gone(passwordResend(ip , renewed) , "FIND_GONE" , FIND_GONE);

        // 3. 새 비밀번호: 칸이 틀리면 400과 웹과 같은 칸의 문구
        fieldError(newPassword(ip , renewed , NEW_PASSWORD , NEW_PASSWORD + "x") , "passwordSame" , "두 비밀번호가 달라요. 같게 적어 주세요.");
        fieldError(newPassword(ip , renewed , "짧음" , "짧음") , "password" , "비밀번호는 8~64자로 정해 주세요.");
        MvcResult done = newPassword(ip , renewed , NEW_PASSWORD , NEW_PASSWORD).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        Map<String,Object> changed = json(done).read("$");
        assertThat(changed).containsOnlyKeys("token" , "nickname" , "notice");
        assertThat(changed.get("nickname")).isEqualTo("앱찾기여덟");
        assertThat(changed.get("notice")).isEqualTo(PASSWORD_RESET);
        String token = (String) changed.get("token");

        // 비밀번호가 바뀌고, 앞의 로그인(웹, 다른 앱)은 모두 끝나고 새 로그인만 남는다
        entityManager.clear();
        assertThat(passwordEncoder.matches(NEW_PASSWORD , memberRepository.findById(member.getId()).orElseThrow().getPasswordHash())).isTrue();
        assertThat(loginService.find(web)).isEmpty();
        assertThat(loginService.find(otherApp)).isEmpty();
        mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isOk());
        assertThat(eventsOf(member.getId())).containsSubsequence("PASSWORD_FIND" , "PASSWORD_RESET" , "LOGIN");
        // 같은 표를 다시 보내면(두 번 누름, 답을 받지 못하고 다시 보냄) 이미 바뀌었다는 409. 비밀번호는 먼저 정한 그대로다
        gone(newPassword(ip , renewed , PASSWORD , PASSWORD) , "PASSWORD_ALREADY_RESET" , ALREADY_RESET);
        entityManager.clear();
        assertThat(passwordEncoder.matches(NEW_PASSWORD , memberRepository.findById(member.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    @Test
    void 아이디와_이메일이_맞지_않아도_같은_답이고_코드는_늘_틀린다() throws Exception{
        String ip = "192.0.2.9";
        save("jmappsu09" , "jmappsu09@example.com" , "앱찾기아홉");
        MvcResult started = findPassword(ip , "jmappsu09" , "other09@example.com").andExpect(status().isOk()).andReturn();
        Map<String,Object> root = json(started).read("$");
        assertThat(root).containsOnlyKeys("ticket" , "email");
        verify(mailer).sendNoAccountForPassword("other09@example.com");
        verify(mailer , never()).sendPasswordCode(any() , any());
        String ticket = json(started).read("$.ticket");
        fieldError(passwordCode(ip , ticket , "000000") , "code" , "코드가 달라요. 앞으로 4번 더 넣을 수 있어요.");
        // 다시 받기는 1분 뒤에 안내를 다시 보낸다 (문구는 "코드를"이 아니라 "메일을")
        fieldError(passwordResend(ip , ticket) , "code" , RESEND_WAIT);
        moveReset(ticket , "code_sent_at" , Duration.ofSeconds(61));
        MvcResult resent = passwordResend(ip , ticket).andExpect(status().isOk()).andReturn();
        assertThat((String) json(resent).read("$.notice")).isEqualTo(MAIL_RESENT);
        verify(mailer , times(2)).sendNoAccountForPassword("other09@example.com");
    }

    @Test
    void 코드를_맞힌_지_10분이_지나면_새_비밀번호는_410에_웹의_문구이고_찾기는_지워진다() throws Exception{
        String ip = "192.0.2.10";
        save("jmappsu10" , "jmappsu10@example.com" , "앱찾기열");
        String ticket = json(findPassword(ip , "jmappsu10" , "jmappsu10@example.com").andExpect(status().isOk()).andReturn()).read("$.ticket");
        String code = sentPasswordCode("jmappsu10@example.com" , 1);
        String renewed = json(passwordCode(ip , ticket , code).andExpect(status().isOk()).andReturn()).read("$.ticket");
        moveReset(renewed , "verified_at" , Duration.ofMinutes(10).plusSeconds(1));
        gone(newPassword(ip , renewed , NEW_PASSWORD , NEW_PASSWORD) , "FIND_GONE" , VERIFIED_EXPIRED);
        assertThat(passwordResetRepository.findByTicketHash(MemberTokens.sha256(renewed))).isEmpty();
        // 지운 뒤에는 이미 바뀌었을 수 있다는 409 (웹도 같은 갈래다)
        gone(newPassword(ip , renewed , NEW_PASSWORD , NEW_PASSWORD) , "PASSWORD_ALREADY_RESET" , ALREADY_RESET);
    }

    @Test
    void 표와_코드는_로그에_남겨도_가려진다(){
        AppTicketForm form = new AppTicketForm();
        form.setTicket("a".repeat(64));
        form.setCode("123456");
        assertThat(form.toString()).doesNotContain("a".repeat(64)).doesNotContain("123456");
        AppNewPasswordForm next = new AppNewPasswordForm();
        next.setTicket("b".repeat(64));
        next.setPassword(NEW_PASSWORD);
        assertThat(next.toString()).doesNotContain("b".repeat(64)).doesNotContain(NEW_PASSWORD);
        assertThat(new AppCodeSent("c".repeat(64) , "jm@example.com").toString()).doesNotContain("c".repeat(64));
        assertThat(new AppCodeChecked("d".repeat(64) , "jmapp").toString()).doesNotContain("d".repeat(64));
    }

    private Member save(String loginId , String email , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , email , passwordEncoder.encode(PASSWORD) , nickname));
    }

    private Map<String,Object> signupBody(String loginId , String email , String nickname , boolean over14){
        Map<String,Object> body = new HashMap<>();
        body.put("loginId" , loginId);
        body.put("email" , email);
        body.put("password" , PASSWORD);
        body.put("nickname" , nickname);
        body.put("over14" , over14);
        return body;
    }

    private ResultActions signup(String ip , String loginId , String email , String nickname , boolean over14) throws Exception{
        return postJson(ip , "/api/signup" , signupBody(loginId , email , nickname , over14));
    }

    private ResultActions signupCode(String ip , String ticket , String code) throws Exception{
        return postJson(ip , "/api/signup/code" , ticketBody(ticket , code));
    }

    private ResultActions signupResend(String ip , String ticket) throws Exception{
        return postJson(ip , "/api/signup/code/resend" , ticketBody(ticket , null));
    }

    private ResultActions findId(String ip , String email) throws Exception{
        return postJson(ip , "/api/find/id" , Map.of("email" , email));
    }

    private ResultActions findPassword(String ip , String loginId , String email) throws Exception{
        return postJson(ip , "/api/find/password" , Map.of("loginId" , loginId , "email" , email));
    }

    private ResultActions passwordCode(String ip , String ticket , String code) throws Exception{
        return postJson(ip , "/api/find/password/code" , ticketBody(ticket , code));
    }

    private ResultActions passwordResend(String ip , String ticket) throws Exception{
        return postJson(ip , "/api/find/password/code/resend" , ticketBody(ticket , null));
    }

    private ResultActions newPassword(String ip , String ticket , String password , String again) throws Exception{
        return postJson(ip , "/api/find/password/new" , Map.of("ticket" , ticket , "password" , password , "passwordAgain" , again));
    }

    // 표와 코드 (null은 보내지 않는다)
    private static Map<String,Object> ticketBody(String ticket , String code){
        Map<String,Object> body = new HashMap<>();
        if(ticket != null){
            body.put("ticket" , ticket);
        }
        if(code != null){
            body.put("code" , code);
        }
        return body;
    }

    private ResultActions postJson(String ip , String path , Object body) throws Exception{
        return mockMvc.perform(post(path).with(from(ip)).header(HttpHeaders.USER_AGENT , "JjikmukApp/1.0").contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(body)));
    }

    private String startedTicket(ResultActions started) throws Exception{
        return json(started.andExpect(status().isOk()).andReturn()).read("$.ticket");
    }

    // 이 이메일로 times번 보낸 가입 코드의 마지막 것
    private String sentSignupCode(String email , int times) throws Exception{
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer , times(times)).sendSignupCode(eq(email) , code.capture());
        return code.getValue();
    }

    private String sentPasswordCode(String email , int times) throws Exception{
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer , times(times)).sendPasswordCode(eq(email) , code.capture());
        return code.getValue();
    }

    // 맞는 코드와 한 자리가 다른 코드
    private static String wrong(String code){
        char last = code.charAt(5);
        return code.substring(0 , 5) + (last == '9' ? '0' : (char) (last + 1));
    }

    private void movePending(String ticket , String column , Duration back){
        int moved = jdbcTemplate.update("UPDATE pending_signups SET " + column + " = " + column + " - INTERVAL ? SECOND WHERE ticket_hash = ?" ,
                back.toSeconds() , MemberTokens.sha256(ticket));
        assertThat(moved).isOne();
        entityManager.clear();
    }

    private void moveReset(String ticket , String column , Duration back){
        int moved = jdbcTemplate.update("UPDATE password_resets SET " + column + " = " + column + " - INTERVAL ? SECOND WHERE ticket_hash = ?" ,
                back.toSeconds() , MemberTokens.sha256(ticket));
        assertThat(moved).isOne();
        entityManager.clear();
    }

    private List<String> eventsOf(Long memberId){
        return jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ? ORDER BY id" , String.class , memberId);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor from(String ip){
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // 400과 그 칸의 문구 하나 (FieldErrorResponse, 코드는 INVALID_REQUEST)
    private static void fieldError(ResultActions result , String field , String message) throws Exception{
        MvcResult done = result.andExpect(status().isBadRequest()).andReturn();
        DocumentContext root = json(done);
        assertThat((String) root.read("$.code")).isEqualTo("INVALID_REQUEST");
        List<Map<String,String>> errors = root.read("$.fieldErrors");
        assertThat(errors).containsExactly(Map.of("field" , field , "message" , message));
    }

    // 오류 코드와 문구 (410 가입이나 찾기 없음, 409 이미 바뀜). 캐시에 남기지 않는다
    private static void gone(ResultActions result , String code , String message) throws Exception{
        MvcResult done = result.andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        assertThat(done.getResponse().getStatus()).isEqualTo("PASSWORD_ALREADY_RESET".equals(code) ? 409 : 410);
        DocumentContext root = json(done);
        assertThat((String) root.read("$.code")).isEqualTo(code);
        assertThat((String) root.read("$.message")).isEqualTo(message);
    }
}
