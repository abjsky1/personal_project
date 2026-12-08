package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberMailer;
import backend.member.web.MemberNicknames;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.Cookie;

// 닉네임에 쓸 수 있는 글자 (운영자 결정 12-08, MemberNicknames.ALLOWED): 한글, 영문, 숫자, 띄어쓰기와 기호 ! ~ . ? ^ _ -
// 모양만 같은 다른 나라 글자로 회원 닉네임을 흉내 내지 못한다. 글, 댓글, 답글, 피드백, 앱의 댓글과 답글, 가입, 닉네임 바꾸기 모두
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NicknameCharactersTest {

    private static final String FORM_TOKEN = "a".repeat(64);
    private static final String BINDING = BindingResult.MODEL_KEY_PREFIX;
    private static final Requester REQUESTER = new Requester("198.51.100.169" , "JmTest/1.0");

    // 회원 닉네임 Mukbang의 첫 글자를 키릴 문자 М(U+041C)으로 바꾼 것. 화면에서는 똑같아 보인다 (12-08 전에는 저장됐다)
    private static final String LOOKALIKE = "Мukbang";
    // 그 밖에 막히는 것: 끝에 줄바꿈 없는 공백(U+00A0), 한글 채움 문자(U+3164, 보이지 않는 글자), 전각 영문 М, 그림 문자,
    // 두 칸 띄어쓰기 (화면에서는 한 칸으로 보인다)
    private static final String[] NOT_ALLOWED = {LOOKALIKE, "Mukbang ", "ㅤ", "Ｍukbang", "먹방😀", "Muk  bang"};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private MemberMailer mailer;

    @Test
    void 쓸_수_없는_글자의_닉네임은_어느_칸에서도_받지_않는다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmnick01" , "jmnick01@example.com" , passwordEncoder.encode("jjikmuk-1234") ,
                "Mukbang"));
        Cookie login = new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
        Post post = postRepository.save(new Post("테스터" , passwordEncoder.encode("1234") , null , "test.jpg" , "test-thumb.jpg" , null));
        int comments = countComments(post);
        long feedbacks = count("feedbacks");
        long posts = count("posts");
        long signups = count("pending_signups");

        for(String nickname : NOT_ALLOWED){
            mockMvc.perform(post("/posts/" + post.getId() + "/comments").param("nickname" , nickname).param("password" , "1234")
                    .param("content" , "닮은 닉네임 시험")).andExpect(flashNicknameError("commentForm"));
            mockMvc.perform(post("/posts/" + post.getId() + "/comments/1/replies").param("nickname" , nickname).param("password" , "1234")
                    .param("content" , "닮은 닉네임 시험")).andExpect(flash().attribute("replyErrors" , List.of(MemberNicknames.ALLOWED_MESSAGE)));
            mockMvc.perform(post("/feedback").param("title" , "닮은 닉네임 시험").param("nickname" , nickname).param("password" , "1234")
                    .param("content" , "닮은 닉네임 시험")).andExpect(model().attributeHasFieldErrorCode("form" , "nickname" , "Pattern"));
            mockMvc.perform(multipart("/posts").param("nickname" , nickname).param("password" , "1234"))
                    .andExpect(model().attributeHasFieldErrorCode("form" , "nickname" , "Pattern"));
            // 앱의 댓글: 400과 같은 문구
            mockMvc.perform(post("/api/posts/" + post.getId() + "/comments").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"nickname\":\"" + nickname + "\",\"password\":\"1234\",\"content\":\"닮은 닉네임 시험\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors[0].field").value("nickname"))
                    .andExpect(jsonPath("$.fieldErrors[0].message").value(MemberNicknames.ALLOWED_MESSAGE));
            // 가입과 닉네임 바꾸기 (회원끼리도 흉내 내지 못한다)
            mockMvc.perform(csrf(post("/signup")).param("loginId" , "jmnick02").param("email" , "jmnick02@example.com")
                    .param("password" , "jjikmuk-1234").param("nickname" , nickname).param("over14" , "true"))
                    .andExpect(model().attributeHasFieldErrorCode("form" , "nickname" , "Pattern"));
            mockMvc.perform(csrf(post("/me/account/nickname")).cookie(login).param("nickname" , nickname))
                    .andExpect(model().attributeHasFieldErrorCode("nicknameForm" , "nickname" , "Pattern"));
        }

        assertThat(countComments(post)).isEqualTo(comments);
        assertThat(count("feedbacks")).isEqualTo(feedbacks);
        assertThat(count("posts")).isEqualTo(posts);
        assertThat(count("pending_signups")).isEqualTo(signups);
        assertThat(memberRepository.findById(member.getId()).orElseThrow().getNickname()).isEqualTo("Mukbang");
    }

    // 한글 낱자, 띄어쓰기, 받는 기호는 모두 쓸 수 있다 (12-08 운영의 공개 글과 댓글의 닉네임 192개가 모두 이 안이었다)
    @Test
    void 한글_영문_숫자_띄어쓰기와_받는_기호는_쓸_수_있다() throws Exception{
        Post post = postRepository.save(new Post("테스터" , passwordEncoder.encode("1234") , null , "test.jpg" , "test-thumb.jpg" , null));
        int comments = countComments(post);

        for(String nickname : new String[] {"ㅋㅋ 먹방왕", "Jjik_muk-01", "배고파!~", "점심.뭐먹지?", "^^"}){
            mockMvc.perform(post("/posts/" + post.getId() + "/comments").param("nickname" , nickname).param("password" , "1234")
                    .param("content" , "받는 닉네임 시험")).andExpect(flash().attributeCount(0));
        }
        assertThat(countComments(post)).isEqualTo(comments + 5);
    }

    // flash로 넘긴 검사 결과의 닉네임 칸이 글자 규칙(@Pattern)에 걸렸다
    private static ResultMatcher flashNicknameError(String formName){
        return result -> {
            BindingResult errors = (BindingResult) result.getFlashMap().get(BINDING + formName);
            assertThat(errors).isNotNull();
            assertThat(errors.getFieldError("nickname").getCode()).isEqualTo("Pattern");
        };
    }

    private int countComments(Post post){
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Integer.class , post.getId());
    }

    private long count(String table){
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table , Long.class);
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
