package backend.comment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.comment.model.dto.CommentPage;
import backend.comment.model.dto.CommentView;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.common.error.ErrorCode;
import backend.feedback.model.dto.FeedbackDetail;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.repository.FeedbackRepository;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.AccountService;
import backend.member.service.LoginService;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 회원의 댓글, 답글, 피드백 (JM-137): 로그인한 회원은 닉네임과 비밀번호 없이 회원의 닉네임으로 쓰고, 자기 것은 로그인만으로 지운다 (운영자 결정 12-10)
// - 남(다른 회원, 비회원, 앱)은 회원이 쓴 것을 지우지 못한다. 비밀번호 칸에 무엇을 넣어도 비밀번호를 맞춰 보지 않는다
// - 닉네임을 바꾸면 그 회원의 댓글과 피드백의 닉네임도 바뀌고, 탈퇴하면 회원 번호만 비우고 남긴다
// 비회원의 댓글과 피드백은 지금처럼 닉네임과 비밀번호다 (CommentControllerTest, FeedbackControllerTest 등이 그대로 본다)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MemberCommentsTest {

    private static final String FORM_TOKEN = "c".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.137" , "JmTest/1.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 회원은_닉네임과_비밀번호_없이_회원의_닉네임으로_댓글과_답글을_단다() throws Exception{
        Member member = saveMember("jmc137a" , "댓글회원하나");
        Post post = savePost();

        // 닉네임과 비밀번호 칸을 실어 와도 쓰지 않는다 (화면에는 두 칸이 없다)
        mockMvc.perform(csrf(post("/posts/" + post.getId() + "/comments")).cookie(login(member))
                .param("nickname" , "남의이름").param("password" , "1").param("content" , "회원의 댓글"))
                .andExpect(redirectedUrl("/posts/" + post.getId() + "#comments"));
        Comment comment = latestComment();
        assertThat(comment.getNickname()).isEqualTo("댓글회원하나");
        assertThat(comment.getMemberId()).isEqualTo(member.getId());
        assertThat(comment.passwordComment()).isFalse();
        assertThat(comment.getPasswordHash()).isEqualTo(Comment.MEMBER_PASSWORD);

        mockMvc.perform(csrf(post("/posts/" + post.getId() + "/comments/" + comment.getId() + "/replies")).cookie(login(member))
                .param("content" , "회원의 답글")).andExpect(status().is3xxRedirection());
        Comment reply = latestComment();
        assertThat(reply.getParentId()).isEqualTo(comment.getId());
        assertThat(reply.getNickname()).isEqualTo("댓글회원하나");
        assertThat(reply.getMemberId()).isEqualTo(member.getId());

        // 내용만 검사한다: 빈 내용이면 내용 칸의 문구 하나 (닉네임, 비밀번호 문구 없음)
        BindingResult errors = (BindingResult) mockMvc.perform(csrf(post("/posts/" + post.getId() + "/comments")).cookie(login(member))
                .param("content" , " ")).andExpect(redirectedUrl("/posts/" + post.getId() + "#comments"))
                .andReturn().getFlashMap().get(BindingResult.MODEL_KEY_PREFIX + "commentForm");
        assertThat(errors.getFieldErrors()).extracting("field").containsExactly("content");
        mockMvc.perform(csrf(post("/posts/" + post.getId() + "/comments/" + comment.getId() + "/replies")).cookie(login(member))
                .param("content" , "")).andExpect(flash().attribute("replyErrors" , List.of("댓글 내용을 입력해 주세요.")));

        // 로그인했는데 우리 화면의 form 값이 없으면 받지 않는다 (다른 사이트가 보낸 요청)
        mockMvc.perform(post("/posts/" + post.getId() + "/comments").cookie(login(member)).param("content" , "다른 사이트"))
                .andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.FORM_EXPIRED.getMessage()));
        assertThat(latestComment().getId()).isEqualTo(reply.getId());
    }

    @Test
    void 회원의_댓글은_단_회원만_로그인으로_지우고_남은_비밀번호로도_지우지_못한다() throws Exception{
        Member owner = saveMember("jmc137b" , "댓글회원둘");
        Member other = saveMember("jmc137c" , "댓글회원셋");
        Post post = savePost();
        Comment mine = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , owner.getId() , "댓글회원둘" , "지울 댓글"));
        String deleteUrl = "/posts/" + post.getId() + "/comments/" + mine.getId() + "/delete";

        // 다른 회원, 비회원(표시 값 MEMBER를 비밀번호로), 앱은 403 NOT_COMMENT_OWNER. 비밀번호가 틀렸다는 화면으로 돌려보내지도 않는다
        // (403은 form 값이 없을 때의 FORM_EXPIRED도 같으므로 화면의 문구까지 본다)
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(other))).andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.NOT_COMMENT_OWNER.getMessage()));
        mockMvc.perform(post(deleteUrl).param("password" , Comment.MEMBER_PASSWORD)).andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.NOT_COMMENT_OWNER.getMessage()));
        mockMvc.perform(post("/api/posts/" + post.getId() + "/comments/" + mine.getId() + "/delete").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"MEMBER\"}")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_COMMENT_OWNER"));
        assertThat(statusOf(mine)).isEqualTo("ACTIVE");

        // 단 회원은 비밀번호 없이 지운다. 우리 화면의 form 값은 있어야 한다
        mockMvc.perform(post(deleteUrl).cookie(login(owner))).andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.FORM_EXPIRED.getMessage()));
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(owner))).andExpect(redirectedUrl("/posts/" + post.getId() + "#comments"));
        assertThat(statusOf(mine)).isEqualTo("DELETED_BY_AUTHOR");
    }

    @Test
    void 로그인한_회원도_비회원의_댓글은_지금처럼_비밀번호로_지운다() throws Exception{
        Member member = saveMember("jmc137d" , "댓글회원넷");
        Post post = savePost();
        Comment guest = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "비회원 댓글"));
        String deleteUrl = "/posts/" + post.getId() + "/comments/" + guest.getId() + "/delete";

        // 비밀번호 칸이 없거나 틀리면 그 댓글 아래에 "비밀번호가 맞지 않습니다."
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(member)))
                .andExpect(flash().attribute("commentDeleteError" , "비밀번호가 맞지 않습니다."));
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(member)).param("password" , "9999"))
                .andExpect(flash().attribute("commentDeleteErrorId" , guest.getId()));
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(member)).param("password" , "1234"))
                .andExpect(redirectedUrl("/posts/" + post.getId() + "#comments"));
        assertThat(statusOf(guest)).isEqualTo("DELETED_BY_AUTHOR");
    }

    @Test
    void 글_화면은_자기_댓글에만_비밀번호_없는_삭제를_보이고_앱에는_비밀번호_댓글인지_알린다() throws Exception{
        Member owner = saveMember("jmc137e" , "댓글회원다섯");
        Member other = saveMember("jmc137f" , "댓글회원여섯");
        Post post = savePost();
        Comment guest = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "비회원 댓글"));
        Comment mine = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , owner.getId() , "댓글회원다섯" , "회원 댓글"));
        commentRepository.saveAndFlush(Comment.byMember(post.getId() , guest.getId() , owner.getId() , "댓글회원다섯" , "회원 답글"));

        CommentPage asOwner = commentsOf(post , login(owner));
        assertThat(asOwner.comments()).extracting(CommentView::passwordComment , CommentView::mine)
                .containsExactly(tuple(true , false) , tuple(false , true));
        assertThat(asOwner.comments().get(0).replies().get(0).mine()).isTrue();
        // 남(다른 회원, 비회원)에게는 회원의 댓글이 비밀번호 댓글도 자기 댓글도 아니다 → 삭제 칸이 없다
        for(CommentPage page : List.of(commentsOf(post , login(other)) , commentsOf(post , null))){
            CommentView memberComment = page.comments().get(1);
            assertThat(memberComment.id()).isEqualTo(mine.getId());
            assertThat(memberComment.passwordComment()).isFalse();
            assertThat(memberComment.mine()).isFalse();
        }

        mockMvc.perform(get("/api/posts/" + post.getId() + "/comments")).andExpect(status().isOk())
                .andExpect(jsonPath("$.comments[0].passwordComment").value(true))
                .andExpect(jsonPath("$.comments[0].replies[0].passwordComment").value(false))
                .andExpect(jsonPath("$.comments[1].passwordComment").value(false));
    }

    @Test
    void 회원은_닉네임과_비밀번호_없이_피드백을_남기고_로그인으로만_지운다() throws Exception{
        Member owner = saveMember("jmc137g" , "피드백회원하나");
        Member other = saveMember("jmc137h" , "피드백회원둘");

        mockMvc.perform(csrf(post("/feedback")).cookie(login(owner)).param("title" , "회원의 피드백").param("content" , "내용")
                .param("nickname" , "남의이름").param("password" , "1")).andExpect(status().is3xxRedirection());
        Feedback feedback = feedbackRepository.findAll().stream().max((a , b) -> Long.compare(a.getId() , b.getId())).orElseThrow();
        assertThat(feedback.getNickname()).isEqualTo("피드백회원하나");
        assertThat(feedback.getMemberId()).isEqualTo(owner.getId());
        assertThat(feedback.passwordFeedback()).isFalse();

        // 제목과 내용만 검사한다
        BindingResult errors = (BindingResult) mockMvc.perform(csrf(post("/feedback")).cookie(login(owner)).param("title" , "").param("content" , "내용"))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get(BindingResult.MODEL_KEY_PREFIX + "form");
        assertThat(errors.getFieldErrors()).extracting("field").containsExactly("title");

        // 상세: 남긴 회원에게만 비밀번호 없는 삭제. 남에게는 삭제 칸이 없다
        assertThat(feedbackDetail(feedback , login(owner)).mine()).isTrue();
        assertThat(feedbackDetail(feedback , login(other)).mine()).isFalse();
        assertThat(feedbackDetail(feedback , null).passwordFeedback()).isFalse();
        mockMvc.perform(get("/api/feedbacks/" + feedback.getId())).andExpect(jsonPath("$.passwordFeedback").value(false));

        String deleteUrl = "/feedback/" + feedback.getId() + "/delete";
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(other))).andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.NOT_FEEDBACK_OWNER.getMessage()));
        mockMvc.perform(post(deleteUrl).param("password" , Feedback.MEMBER_PASSWORD)).andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.NOT_FEEDBACK_OWNER.getMessage()));
        mockMvc.perform(post("/api/feedbacks/" + feedback.getId() + "/delete").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"MEMBER\"}")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_FEEDBACK_OWNER"));
        mockMvc.perform(csrf(post(deleteUrl)).cookie(login(owner))).andExpect(redirectedUrl("/feedback"));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("select status from feedbacks where id = ?" , String.class , feedback.getId()))
                .isEqualTo("DELETED_BY_AUTHOR");
    }

    @Test
    void 닉네임을_바꾸면_댓글과_피드백의_닉네임도_바뀌고_탈퇴하면_회원_번호만_비운다() throws Exception{
        Member member = saveMember("jmc137i" , "바꿀회원하나");
        Post post = savePost();
        Comment comment = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , member.getId() , "바꿀회원하나" , "댓글"));
        Comment guest = commentRepository.saveAndFlush(new Comment(post.getId() , "바꿀회원하나" , passwordEncoder.encode("1234") , "같은 이름의 비회원"));
        Feedback feedback = feedbackRepository.saveAndFlush(Feedback.byMember(member.getId() , "바꿀회원하나" , "제목" , "내용"));

        assertThat(accountService.changeNickname(member.getId() , "바뀐회원하나" , REQUESTER)).isEqualTo(AccountService.NicknameOutcome.CHANGED);
        assertThat(nicknameOf("comments" , comment.getId())).isEqualTo("바뀐회원하나");
        assertThat(nicknameOf("feedbacks" , feedback.getId())).isEqualTo("바뀐회원하나");
        // 비회원이 같은 이름으로 단 댓글은 그대로
        assertThat(nicknameOf("comments" , guest.getId())).isEqualTo("바꿀회원하나");

        assertThat(accountService.withdraw(member.getId() , PASSWORD , REQUESTER).outcome()).isEqualTo(AccountService.CheckedOutcome.DONE);
        Map<String,Object> left = jdbcTemplate.queryForMap("select status, member_id, nickname from comments where id = ?" , comment.getId());
        assertThat(left.get("status")).isEqualTo("ACTIVE");
        assertThat(left.get("member_id")).isNull();
        assertThat(left.get("nickname")).isEqualTo("바뀐회원하나");
        assertThat(jdbcTemplate.queryForObject("select member_id from feedbacks where id = ?" , Long.class , feedback.getId())).isNull();
        // 회원 번호가 비어도 비밀번호로는 지우지 못한다 (운영자만 지운다)
        mockMvc.perform(post("/posts/" + post.getId() + "/comments/" + comment.getId() + "/delete").param("password" , Comment.MEMBER_PASSWORD))
                .andExpect(status().isForbidden()).andExpect(model().attribute("message" , ErrorCode.NOT_COMMENT_OWNER.getMessage()));
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 비회원의 공개 글 (사진 파일은 만들지 않는다: 글 화면과 댓글은 파일을 읽지 않는다)
    private Post savePost(){
        Post saved = postRepository.saveAndFlush(new Post("글쓴비회원" , passwordEncoder.encode("1234") , null , "test/jm137.jpg" ,
                "test/jm137-thumb.jpg" , null));
        foodAnalysisRepository.saveAndFlush(new FoodAnalysis(saved));
        return saved;
    }

    private Comment latestComment(){
        return commentRepository.findAll().stream().max((a , b) -> Long.compare(a.getId() , b.getId())).orElseThrow();
    }

    // 지우기는 상태만 바꾸고(변경 감지) 테스트의 트랜잭션 안이라 아직 DB에 보내지 않았다 → flush로 먼저 보낸다
    private String statusOf(Comment comment){
        entityManager.flush();
        return jdbcTemplate.queryForObject("select status from comments where id = ?" , String.class , comment.getId());
    }

    private String nicknameOf(String table , Long id){
        return jdbcTemplate.queryForObject("select nickname from " + table + " where id = ?" , String.class , id);
    }

    // 글 화면이 받은 댓글 목록 (login이 null이면 비회원)
    private CommentPage commentsOf(Post post , Cookie login) throws Exception{
        MockHttpServletRequestBuilder request = get("/posts/" + post.getId());
        if(login != null){
            request.cookie(login);
        }
        return (CommentPage) mockMvc.perform(request).andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("comments");
    }

    private FeedbackDetail feedbackDetail(Feedback feedback , Cookie login) throws Exception{
        MockHttpServletRequestBuilder request = get("/feedback/" + feedback.getId());
        if(login != null){
            request.cookie(login);
        }
        return (FeedbackDetail) mockMvc.perform(request).andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("feedback");
    }

    private Cookie login(Member member){
        return new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
