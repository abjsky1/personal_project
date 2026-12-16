package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;

import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.repository.FeedbackRepository;
import backend.image.TestImages;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;

// 켜라고 했어도 메일을 보낼 수 없으면(mailer=none) 회원 기능이 꺼진다 (MemberFeature). 운영은 12-07부터 mailer=ses이고 회원 기능은 app.member.enabled로 꺼 둔다
// 올린 사진은 uploads/ 대신 build/test-uploads/에 둔다 (비회원 앱 올리기, PostCreateApiTest와 같다)
@SpringBootTest(properties = {"app.member.enabled=true", "app.member.mailer=none", "app.upload-dir=build/test-uploads"})
@AutoConfigureMockMvc
class MemberFeatureOffTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 꺼져 있어도 로그인 서비스는 있다 (켜 둔 동안 만든 로그인 값이 DB에 남아 있는 상황을 만든다)
    @Autowired
    private LoginService loginService;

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

    // 앱의 로그인 주소도 없는 주소다 (JM-136). 꺼진 동안 앱이 실어 보낸 로그인 값은 끝난 로그인으로 보고 글을 받지 않는다
    // (앱은 401을 받으면 기기의 값을 지우고 로그인 전으로 돌아간다)
    @Test
    void 꺼져_있으면_앱의_로그인_주소도_없고_실어_보낸_로그인_값은_끝난_것이다() throws Exception{
        String token = "a".repeat(64);
        mockMvc.perform(post("/api/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\"jmoff02\",\"password\":\"jjikmuk-pass\"}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/logout").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        // 앱의 내 글과 내 기록도 없는 주소다 (JM-140)
        mockMvc.perform(get("/api/me/posts").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/me/days").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        // 앱의 몸 탭도 없는 주소다 (JM-144)
        mockMvc.perform(get("/api/me/body").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/me/body").header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sex\":\"MALE\",\"consent\":true}")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/me/body/delete").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        // 앱의 체성분도 없는 주소다 (JM-147). 넣기와 고치기는 칸 검사에 걸릴 값, 모두 지우기는 confirm이 false인 값을 보낸다:
        // 꺼짐을 보기 전에 칸이나 confirm을 먼저 보면 400이 되어 걸린다 (PR 전 검토. 본문이 JSON으로 읽혀야 처리기까지 온다)
        mockMvc.perform(get("/api/me/body/compositions/1").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        for(String path : new String[] {"/api/me/body/compositions" , "/api/me/body/compositions/1"}){
            mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"measuredDate\":\"\",\"weightKg\":\"abc\"}")).andExpect(status().isNotFound());
        }
        mockMvc.perform(post("/api/me/body/compositions/1/delete").header(HttpHeaders.AUTHORIZATION , "Bearer " + token))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/me/body/compositions/delete-all").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":false}")).andExpect(status().isNotFound());
        // 앱의 결과지 사진도 없는 주소다 (JM-149, JM-147과 같은 까닭). 읽기는 사진 없이, 저장은 칸 검사에 걸릴 값을 보낸다
        mockMvc.perform(multipart("/api/me/body/sheet/read").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/me/body/sheet/save").header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"measuredDate\":\"\",\"weightKg\":\"abc\",\"read\":\"x\",\"history\":true}")).andExpect(status().isNotFound());
        // 앱의 계정 설정도 없는 주소다 (JM-154). 쓰기 셋은 칸 검사에 걸릴 빈 값을 보낸다 (JM-147과 같은 까닭)
        mockMvc.perform(get("/api/me/account").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        for(String path : new String[] {"/api/me/account/nickname" , "/api/me/account/password" , "/api/me/account/withdraw"}){
            mockMvc.perform(post(path).header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"nickname\":\"\",\"password\":\"\"}")).andExpect(status().isNotFound());
        }
        // 앱의 가입과 찾기도 없는 주소다 (JM-155). 칸 검사에 걸릴 빈 값을 보낸다: 칸의 문구(400)가 아니라 404여야 한다
        for(String path : new String[] {"/api/signup" , "/api/signup/code" , "/api/signup/code/resend" , "/api/find/id" , "/api/find/password" ,
                "/api/find/password/code" , "/api/find/password/code/resend" , "/api/find/password/new"}){
            mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\"\",\"email\":\"\",\"ticket\":\"\"}"))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(multipart("/api/posts").header(HttpHeaders.AUTHORIZATION , "Bearer " + token))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_EXPIRED"));
    }

    // 켜 둔 동안 앱이 받은 진짜 로그인 값(member_logins에 줄이 있다)도, 꺼진 동안에는 끝난 로그인이다 (JM-136 검토)
    // 위 테스트의 값은 DB에 없는 값이라 꺼짐을 보지 않아도 401이 된다. 여기서는 꺼짐을 보는 곳(AppLoginReader)이 빠지면 걸린다
    // - 쓰기(올리기, 메모, 삭제, 확정): 401 LOGIN_EXPIRED, 아무것도 바꾸지 않는다
    // - 읽기(글 상세): 비회원으로 본다. 내 글이 아니고, 나만 보기 글은 없는 글이다
    // - 로그인하지 않은 앱은 그대로 올린다
    @Test
    @Transactional
    void 꺼져_있으면_진짜_로그인_값도_쓰기는_401이고_읽기는_비회원이며_비회원은_그대로_올린다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmoff03" , "jmoff03@example.com" , passwordEncoder.encode("jjikmuk-pass") , "꺼짐시험삼"));
        String token = loginService.start(member.getId() , true , new Requester("203.0.113.131" , "JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)"));
        Post open = postRepository.save(Post.byMember(member.getId() , "꺼짐시험삼" , PostVisibility.PUBLIC , MealDay.guess(Instant.now()) , null ,
                "test.jpg" , "test-thumb.jpg" , null));
        Post hidden = postRepository.save(Post.byMember(member.getId() , "꺼짐시험삼" , PostVisibility.PRIVATE , MealDay.guess(Instant.now()) , null ,
                "test.jpg" , "test-thumb.jpg" , null));
        MockMultipartFile photo = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200));
        long before = postRepository.count();

        expired(mockMvc.perform(multipart("/api/posts").file(photo).header(HttpHeaders.AUTHORIZATION , "Bearer " + token)));
        expired(edit(open , "memo" , "{\"memo\":\"꺼진 동안 고침\"}" , token));
        expired(edit(open , "delete" , "{}" , token));
        expired(edit(open , "confirm" , "{\"foods\":[{\"pick\":\"0\",\"amount\":\"100\"}]}" , token));
        mockMvc.perform(get("/api/posts/" + open.getId()).header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.mine").value(false)).andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL));
        mockMvc.perform(get("/api/posts/" + hidden.getId()).header(HttpHeaders.AUTHORIZATION , "Bearer " + token)).andExpect(status().isNotFound());
        // 앱의 댓글과 피드백도 같다 (JM-142): 로그인 값을 실은 쓰기는 401이고, 댓글 목록은 비회원의 답 (mine 없음, 캐시를 막지 않음)
        expired(mockMvc.perform(post("/api/posts/" + open.getId() + "/comments").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"꺼진 동안 댓글\"}")));
        expired(mockMvc.perform(post("/api/feedbacks").header(HttpHeaders.AUTHORIZATION , "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"꺼진 동안\",\"content\":\"내용\"}")));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Integer.class , open.getId())).isZero();
        // 켜 둔 동안 그 회원이 단 댓글과 남긴 피드백: 꺼진 동안 답글, 지우기는 401이고 바뀌지 않는다 (PR 전 검토)
        Comment mine = commentRepository.saveAndFlush(Comment.byMember(open.getId() , null , member.getId() , "꺼짐시험삼" , "켜 둔 동안 단 댓글"));
        Feedback feedback = feedbackRepository.saveAndFlush(Feedback.byMember(member.getId() , "꺼짐시험삼" , "켜 둔 동안" , "내용"));
        long feedbacks = feedbackRepository.count();
        expired(mockMvc.perform(post("/api/posts/" + open.getId() + "/comments/" + mine.getId() + "/replies")
                .header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"꺼진 동안 답글\"}")));
        expired(mockMvc.perform(post("/api/posts/" + open.getId() + "/comments/" + mine.getId() + "/delete")
                .header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{}")));
        expired(mockMvc.perform(post("/api/feedbacks/" + feedback.getId() + "/delete")
                .header(HttpHeaders.AUTHORIZATION , "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{}")));
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Integer.class , open.getId())).isEqualTo(1);
        assertThat(feedbackRepository.count()).isEqualTo(feedbacks);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM comments WHERE id = ?" , String.class , mine.getId())).isEqualTo("ACTIVE");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM feedbacks WHERE id = ?" , String.class , feedback.getId())).isEqualTo("ACTIVE");
        // 읽기는 비회원의 답: 자기 댓글과 피드백도 mine이 아니고, 캐시를 막지 않는다
        mockMvc.perform(get("/api/posts/" + open.getId() + "/comments").header(HttpHeaders.AUTHORIZATION , "Bearer " + token))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL))
                .andExpect(jsonPath("$.comments[0].mine").value(false));
        mockMvc.perform(get("/api/feedbacks/" + feedback.getId()).header(HttpHeaders.AUTHORIZATION , "Bearer " + token))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL))
                .andExpect(jsonPath("$.mine").value(false));
        assertThat(postRepository.count()).isEqualTo(before);
        Post after = postRepository.findById(open.getId()).orElseThrow();
        assertThat(after.getMemo()).isNull();
        assertThat(after.getStatus()).isEqualTo(PostStatus.ACTIVE);

        mockMvc.perform(multipart("/api/posts").file(photo).param("nickname" , "꺼짐손님").param("password" , "1234")).andExpect(status().isCreated());
        assertThat(postRepository.count()).isEqualTo(before + 1);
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

    // 앱이 고치기 API에 로그인 값을 싣고 보낸 요청
    private ResultActions edit(Post post , String action , String body , String token) throws Exception{
        return mockMvc.perform(post("/api/posts/" + post.getId() + "/" + action).header(HttpHeaders.AUTHORIZATION , "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static void expired(ResultActions result) throws Exception{
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_EXPIRED"));
    }
}
