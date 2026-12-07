package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;

// 켜라고 했어도 메일을 보낼 수 없으면(mailer=none) 회원 기능이 꺼진다 (MemberFeature). 운영은 12-07부터 mailer=ses이고 회원 기능은 app.member.enabled로 꺼 둔다
@SpringBootTest(properties = {"app.member.enabled=true", "app.member.mailer=none"})
@AutoConfigureMockMvc
class MemberFeatureOffTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void 꺼져_있으면_회원_화면은_없는_주소이고_피드는_그대로다() throws Exception{
        for(String path : new String[] {"/signup", "/signup/code", "/login", "/me/account", "/find/id", "/find/password",
                "/find/password/code", "/find/password/new", "/me/account/password", "/me/account/logins", "/me/account/withdraw",
                "/me/account/withdrawn"}){
            mockMvc.perform(get(path)).andExpect(status().isNotFound());
        }
        for(String path : new String[] {"/signup", "/signup/code", "/signup/code/resend", "/login", "/logout", "/find/id", "/find/password",
                "/find/password/code", "/find/password/code/resend", "/find/password/new", "/me/account/nickname", "/me/account/phone",
                "/me/account/password", "/me/account/logins/others", "/me/account/withdraw"}){
            mockMvc.perform(post(path)).andExpect(status().isNotFound());
        }
        mockMvc.perform(get("/")).andExpect(request().attribute("memberOn" , (Object) null)).andExpect(status().isOk());
    }

    // 꺼져 있어도 회원의 닉네임은 남이 쓰지 못한다 (켰다가 끈 뒤에도 회원의 닉네임을 지키게, 기획서 20.6)
    @Test
    @Transactional
    void 꺼져_있어도_회원_닉네임은_비회원이_쓰지_못한다() throws Exception{
        memberRepository.saveAndFlush(new Member("jmoff01" , "jmoff01@example.com" , passwordEncoder.encode("jjikmuk-pass") , "꺼짐시험회원"));
        Post post = postRepository.save(new Post("테스터" , passwordEncoder.encode("1234") , null , "test.jpg" , "test-thumb.jpg" , null));

        mockMvc.perform(post("/posts/" + post.getId() + "/comments").param("nickname" , "꺼짐시험회원").param("password" , "1234")
                .param("content" , "꺼짐 시험")).andExpect(flash().attributeExists(BindingResult.MODEL_KEY_PREFIX + "commentForm"));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Integer.class , post.getId())).isZero();
    }
}
