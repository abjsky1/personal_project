package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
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

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.MemberMailer;
import backend.member.service.MemberTokens;
import tools.jackson.databind.json.JsonMapper;

// 앱의 가입에서 코드를 넣는 사이 다른 사람이 같은 아이디로 가입한 때 (JM-155, AppSignupApiController)
// 이 갈래는 DB의 유일 조건(members)이 막는 것이라 테스트 트랜잭션 안에서는 볼 수 없다 (위반이 테스트의 트랜잭션까지 되돌릴 것으로 표시한다).
// 그래서 MemberRaceTest처럼 실제로 커밋하고 끝에 지운다. 아이디는 jmappr로 시작한다
@SpringBootTest
@AutoConfigureMockMvc
class AppSignupRaceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @MockitoBean
    private MemberMailer mailer;

    @AfterEach
    void clean(){
        jdbcTemplate.update("DELETE e FROM user_events e JOIN members m ON m.id = e.member_id WHERE m.login_id LIKE 'jmappr%'");
        jdbcTemplate.update("DELETE l FROM member_logins l JOIN members m ON m.id = l.member_id WHERE m.login_id LIKE 'jmappr%'");
        jdbcTemplate.update("DELETE FROM members WHERE login_id LIKE 'jmappr%'");
        jdbcTemplate.update("DELETE FROM pending_signups WHERE login_id LIKE 'jmappr%'");
        jdbcTemplate.update("DELETE FROM email_code_tries WHERE email LIKE 'jmappr%'");
    }

    @Test
    void 코드를_넣는_사이_다른_사람이_같은_아이디로_가입했으면_410에_웹의_문구이고_가입_줄은_지워진다() throws Exception{
        MvcResult started = postJson("/api/signup" , Map.of("loginId" , "jmappr01" , "email" , "jmappr01@example.com" , "password" , "jjikmuk-1234" ,
                "nickname" , "앱경주하나" , "over14" , true)).andExpect(status().isOk()).andReturn();
        String ticket = json(started).read("$.ticket");
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendSignupCode(eq("jmappr01@example.com") , code.capture());
        memberRepository.save(new Member("jmappr01" , "jmappr01b@example.com" , passwordEncoder.encode("jjikmuk-5678") , "앱경주하나남"));

        MvcResult taken = postJson("/api/signup/code" , Map.of("ticket" , ticket , "code" , code.getValue())).andExpect(status().isGone())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        assertThat((String) json(taken).read("$.code")).isEqualTo("SIGNUP_GONE");
        assertThat((String) json(taken).read("$.message")).isEqualTo("그사이 다른 사람이 같은 아이디나 닉네임으로 가입했어요. 다시 해 주세요.");
        // 진 쪽의 가입 줄은 지워져서 다시 받기도 가입 없음이다. 회원은 먼저 가입한 사람 하나다
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM pending_signups WHERE ticket_hash = ?" , Integer.class , MemberTokens.sha256(ticket)))
                .isZero();
        postJson("/api/signup/code/resend" , Map.of("ticket" , ticket)).andExpect(status().isGone());
        assertThat(memberRepository.findByLoginId("jmappr01").orElseThrow().getEmail()).isEqualTo("jmappr01b@example.com");
    }

    private ResultActions postJson(String path , Object body) throws Exception{
        return mockMvc.perform(post(path).with(request -> {
            request.setRemoteAddr("192.0.2.200");
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
