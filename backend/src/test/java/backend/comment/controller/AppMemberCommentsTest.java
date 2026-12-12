package backend.comment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.repository.FeedbackRepository;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberTokens;
import backend.member.web.MemberCookies;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 앱의 회원 댓글, 답글, 피드백 (JM-142): 앱이 로그인 값(머리글 Authorization: Bearer, JM-136)을 실으면 웹에서 로그인한 회원과 같다 (JM-137)
// - 닉네임과 비밀번호 없이 회원의 닉네임으로 쓰고, 자기 것은 로그인만으로 지운다. 남의 회원 것은 무엇을 보내도 지우지 못한다
// - 댓글 목록과 피드백 상세는 자기 것에 mine을 true로 주고, 로그인한 회원이 받은 답은 캐시에 남기지 않는다 (no-store)
// - 쓰기에 실은 로그인 값이 끝났으면 401 LOGIN_EXPIRED이고 아무것도 바꾸지 않는다. 읽기는 비회원으로 본다
// 로그인 값이 없는 앱(비회원)은 전과 같다 (CommentApiTest, CommentWriteApiTest, FeedbackApiTest가 그대로 본다)
// @MockitoSpyBean: 트랜잭션 도구를 엿본다. 회원으로 쓰는 사이(저장 트랜잭션을 열기 직전) 다른 기기에서 탈퇴한 것처럼 만든다
// (마지막 테스트. 다른 테스트에서는 진짜로 돈다. 이 도구를 쓰는 곳은 모두 요청 스레드에서 돈다, PostUploadKeyRaceTest와 같다)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppMemberCommentsTest {

    private static final String PASSWORD = "jjikmuk-1234";
    // 203.0.113.0/24는 문서용으로 남겨 둔 IP 대역. 이름표는 앱의 것 (AppMemberPostsTest와 같은 모양)
    private static final Requester APP = new Requester("203.0.113.142" , "JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)");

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @MockitoSpyBean
    private TransactionTemplate transactionTemplate;

    @Test
    void 회원은_로그인_값으로_닉네임과_비밀번호_없이_댓글과_답글을_단다() throws Exception{
        Member member = saveMember("jmac142a" , "앱댓글회원하나");
        Member other = saveMember("jmac142b" , "앱댓글회원둘");
        String token = loginService.start(member.getId() , true , APP);
        Post post = savePost();

        // 닉네임과 비밀번호 칸을 실어 와도 쓰지 않는다. 남의 회원 닉네임이어도 막지 않는다 (비회원의 칸 검사를 하지 않는다)
        mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"" + other.getNickname() + "\",\"password\":\"1\",\"content\":\"앱 회원의 댓글\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nickname").value("앱댓글회원하나"))
                .andExpect(jsonPath("$.content").value("앱 회원의 댓글"))
                .andExpect(jsonPath("$.passwordComment").value(false))
                .andExpect(jsonPath("$.mine").value(true));
        Comment comment = latestComment();
        assertThat(comment.getMemberId()).isEqualTo(member.getId());
        assertThat(comment.getNickname()).isEqualTo("앱댓글회원하나");
        assertThat(comment.getPasswordHash()).isEqualTo(Comment.MEMBER_PASSWORD);

        mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments/" + comment.getId() + "/replies") , token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"앱 회원의 답글\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nickname").value("앱댓글회원하나"))
                .andExpect(jsonPath("$.passwordComment").value(false))
                .andExpect(jsonPath("$.mine").value(true));
        Comment reply = latestComment();
        assertThat(reply.getParentId()).isEqualTo(comment.getId());
        assertThat(reply.getMemberId()).isEqualTo(member.getId());
        assertThat(reply.getPasswordHash()).isEqualTo(Comment.MEMBER_PASSWORD);

        // 내용만 검사한다: 빈 내용이면 내용 칸의 문구 하나 (닉네임, 비밀번호 문구 없음)
        mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("content")));
        mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments/" + comment.getId() + "/replies") , token)
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("content")));
        assertThat(latestComment().getId()).isEqualTo(reply.getId());
    }

    @Test
    void 댓글_목록은_자기_댓글과_답글에만_mine을_주고_로그인한_회원의_답은_캐시에_남기지_않는다() throws Exception{
        Member owner = saveMember("jmac142c" , "앱댓글회원셋");
        Member other = saveMember("jmac142d" , "앱댓글회원넷");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        String otherToken = loginService.start(other.getId() , true , APP);
        String expiredToken = loginService.start(owner.getId() , true , APP);
        expire(expiredToken);
        Post post = savePost();
        Comment guest = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "비회원 댓글"));
        commentRepository.saveAndFlush(Comment.byMember(post.getId() , guest.getId() , owner.getId() , "앱댓글회원셋" , "회원의 답글"));
        commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , owner.getId() , "앱댓글회원셋" , "회원의 댓글"));
        commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , other.getId() , "앱댓글회원넷" , "남의 회원 댓글"));
        String url = "/api/posts/" + post.getId() + "/comments";

        // 단 회원: 자기 댓글과 답글만 mine. 비회원의 댓글은 비밀번호로 지우는 댓글
        mockMvc.perform(bearer(get(url) , ownerToken)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andExpect(jsonPath("$.comments[*].mine").value(contains(false , true , false)))
                .andExpect(jsonPath("$.comments[*].passwordComment").value(contains(true , false , false)))
                .andExpect(jsonPath("$.comments[0].replies[0].mine").value(true))
                .andExpect(jsonPath("$.comments[0].replies[0].passwordComment").value(false));
        // 다른 회원: 그 회원의 댓글만 mine. 로그인한 회원이 받은 답이라 이것도 캐시에 남기지 않는다
        mockMvc.perform(bearer(get(url) , otherToken)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andExpect(jsonPath("$.comments[*].mine").value(contains(false , false , true)))
                .andExpect(jsonPath("$.comments[0].replies[0].mine").value(false));
        // 로그인 값이 없거나 끝났으면 비회원으로 본다: 어느 것도 mine이 아니고, 캐시를 막지 않는다 (전과 같은 답)
        for(String token : new String[] {null, expiredToken}){
            MockHttpServletRequestBuilder request = get(url);
            if(token != null){
                bearer(request , token);
            }
            mockMvc.perform(request).andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL))
                    .andExpect(jsonPath("$.comments[*].mine").value(contains(false , false , false)))
                    .andExpect(jsonPath("$.comments[0].replies[0].mine").value(false));
        }
    }

    @Test
    void 자기_댓글은_비밀번호_없이_지우고_남의_회원_댓글은_무엇을_보내도_지우지_못한다() throws Exception{
        Member owner = saveMember("jmac142e" , "앱댓글회원다섯");
        Member other = saveMember("jmac142f" , "앱댓글회원여섯");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        String otherToken = loginService.start(other.getId() , true , APP);
        Post post = savePost();
        Comment mine = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , owner.getId() , "앱댓글회원다섯" , "지울 댓글"));
        String deleteUrl = "/api/posts/" + post.getId() + "/comments/" + mine.getId() + "/delete";

        // 다른 회원은 비밀번호를 빼도, 회원 댓글의 표시 값(MEMBER)을 넣어도 403 NOT_COMMENT_OWNER
        deleteComment(deleteUrl , "{}" , otherToken).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_COMMENT_OWNER"));
        deleteComment(deleteUrl , "{\"password\":\"MEMBER\"}" , otherToken).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_COMMENT_OWNER"));
        // 로그인하지 않은 앱은 전과 같다: 비밀번호 칸이 없으면 400, 있으면 403 NOT_COMMENT_OWNER
        deleteComment(deleteUrl , "{}" , null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        deleteComment(deleteUrl , "{\"password\":\"MEMBER\"}" , null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_COMMENT_OWNER"));
        assertThat(statusOf("comments" , mine.getId())).isEqualTo("ACTIVE");

        // 단 회원은 {}만 보내도 지운다
        deleteComment(deleteUrl , "{}" , ownerToken).andExpect(status().isNoContent());
        assertThat(statusOf("comments" , mine.getId())).isEqualTo("DELETED_BY_AUTHOR");

        // 자기 답글도 같다: 남은 403, 단 회원은 {}로 지운다 (PR 전 검토)
        Comment guest = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "답글이 달린 비회원 댓글"));
        Comment myReply = commentRepository.saveAndFlush(Comment.byMember(post.getId() , guest.getId() , owner.getId() , "앱댓글회원다섯" , "지울 답글"));
        String replyUrl = "/api/posts/" + post.getId() + "/comments/" + myReply.getId() + "/delete";
        deleteComment(replyUrl , "{}" , otherToken).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_COMMENT_OWNER"));
        deleteComment(replyUrl , "{}" , ownerToken).andExpect(status().isNoContent());
        assertThat(statusOf("comments" , myReply.getId())).isEqualTo("DELETED_BY_AUTHOR");
        assertThat(statusOf("comments" , guest.getId())).isEqualTo("ACTIVE");

        // 단 회원이 비밀번호 칸을 실어 와도 맞춰 보지 않고 지운다 (회원의 댓글에는 비밀번호가 없다)
        Comment mineToo = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , owner.getId() , "앱댓글회원다섯" , "비밀번호를 실어 지울 댓글"));
        deleteComment("/api/posts/" + post.getId() + "/comments/" + mineToo.getId() + "/delete" , "{\"password\":\"9999\"}" , ownerToken)
                .andExpect(status().isNoContent());
        assertThat(statusOf("comments" , mineToo.getId())).isEqualTo("DELETED_BY_AUTHOR");
    }

    @Test
    void 로그인한_회원도_비회원의_댓글과_피드백은_비밀번호로_지운다() throws Exception{
        Member member = saveMember("jmac142g" , "앱댓글회원일곱");
        String token = loginService.start(member.getId() , true , APP);
        Post post = savePost();
        Comment guest = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "비회원 댓글"));
        Feedback guestFeedback = feedbackRepository.saveAndFlush(new Feedback("비회원" , passwordEncoder.encode("1234") , "비회원 제목" , "비회원 내용"));
        String deleteUrl = "/api/posts/" + post.getId() + "/comments/" + guest.getId() + "/delete";

        // 비밀번호를 빼거나 틀리면 403 INVALID_PASSWORD (빼면 틀린 비밀번호와 같다, 웹과 같다)
        deleteComment(deleteUrl , "{}" , token).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        deleteComment(deleteUrl , "{\"password\":\"9999\"}" , token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        assertThat(statusOf("comments" , guest.getId())).isEqualTo("ACTIVE");
        deleteComment(deleteUrl , "{\"password\":\"1234\"}" , token).andExpect(status().isNoContent());
        assertThat(statusOf("comments" , guest.getId())).isEqualTo("DELETED_BY_AUTHOR");

        deleteFeedback(guestFeedback , "{}" , token).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        deleteFeedback(guestFeedback , "{\"password\":\"1234\"}" , token).andExpect(status().isNoContent());
        assertThat(statusOf("feedbacks" , guestFeedback.getId())).isEqualTo("DELETED_BY_AUTHOR");
    }

    @Test
    void 회원은_로그인_값으로_피드백을_남기고_자기_것만_비밀번호_없이_지운다() throws Exception{
        Member owner = saveMember("jmac142h" , "앱피드백회원하나");
        Member other = saveMember("jmac142i" , "앱피드백회원둘");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        String otherToken = loginService.start(other.getId() , true , APP);
        String expiredToken = loginService.start(owner.getId() , true , APP);
        expire(expiredToken);

        // 닉네임과 비밀번호 칸을 실어 와도 쓰지 않는다
        mockMvc.perform(bearer(post("/api/feedbacks") , ownerToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"앱 회원의 피드백\",\"content\":\"내용\",\"nickname\":\"" + other.getNickname() + "\",\"password\":\"1\"}"))
                .andExpect(status().isCreated());
        Feedback feedback = latestFeedback();
        assertThat(feedback.getMemberId()).isEqualTo(owner.getId());
        assertThat(feedback.getNickname()).isEqualTo("앱피드백회원하나");
        assertThat(feedback.passwordFeedback()).isFalse();

        // 제목과 내용만 검사한다
        mockMvc.perform(bearer(post("/api/feedbacks") , ownerToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"\",\"content\":\"내용\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("title")));
        assertThat(latestFeedback().getId()).isEqualTo(feedback.getId());

        // 상세: 남긴 회원에게만 mine (그 답은 캐시에 남기지 않는다). 남과 비회원에게는 비밀번호 피드백도 자기 것도 아니다
        String detailUrl = "/api/feedbacks/" + feedback.getId();
        mockMvc.perform(bearer(get(detailUrl) , ownerToken)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andExpect(jsonPath("$.mine").value(true)).andExpect(jsonPath("$.passwordFeedback").value(false));
        mockMvc.perform(bearer(get(detailUrl) , otherToken)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andExpect(jsonPath("$.mine").value(false));
        mockMvc.perform(get(detailUrl)).andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL))
                .andExpect(jsonPath("$.mine").value(false));
        // 끝난 로그인 값은 비회원으로 본다 (읽기라서 401이 아니다, 댓글 목록과 같다. PR 전 검토)
        mockMvc.perform(bearer(get(detailUrl) , expiredToken)).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL)).andExpect(jsonPath("$.mine").value(false));

        // 지우기: 남은 403 NOT_FEEDBACK_OWNER, 로그인하지 않은 앱이 비밀번호 칸을 빼면 400, 남긴 회원은 {}로 지운다
        deleteFeedback(feedback , "{}" , otherToken).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_FEEDBACK_OWNER"));
        deleteFeedback(feedback , "{\"password\":\"MEMBER\"}" , otherToken).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_FEEDBACK_OWNER"));
        deleteFeedback(feedback , "{}" , null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        deleteFeedback(feedback , "{\"password\":\"MEMBER\"}" , null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_FEEDBACK_OWNER"));
        assertThat(statusOf("feedbacks" , feedback.getId())).isEqualTo("ACTIVE");
        deleteFeedback(feedback , "{}" , ownerToken).andExpect(status().isNoContent());
        assertThat(statusOf("feedbacks" , feedback.getId())).isEqualTo("DELETED_BY_AUTHOR");

        // 남긴 회원이 비밀번호 칸을 실어 와도 맞춰 보지 않고 지운다 (댓글과 같다)
        Feedback second = feedbackRepository.saveAndFlush(Feedback.byMember(owner.getId() , "앱피드백회원하나" , "둘째 피드백" , "내용"));
        deleteFeedback(second , "{\"password\":\"9999\"}" , ownerToken).andExpect(status().isNoContent());
        assertThat(statusOf("feedbacks" , second.getId())).isEqualTo("DELETED_BY_AUTHOR");
    }

    // 끝난 로그인 값을 실은 쓰기는 칸 검사보다 먼저 401이다: 앱은 회원으로 알고 칸을 숨긴 채 보냈으므로, 비회원의 칸 문구로 막지 않는다
    @Test
    void 쓰기에_실은_로그인_값이_끝났으면_401이고_아무것도_바꾸지_않는다() throws Exception{
        Member member = saveMember("jmac142j" , "앱댓글회원여덟");
        String token = loginService.start(member.getId() , true , APP);
        expire(token);
        Post post = savePost();
        Comment mine = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , member.getId() , "앱댓글회원여덟" , "회원 댓글"));
        Feedback feedback = feedbackRepository.saveAndFlush(Feedback.byMember(member.getId() , "앱댓글회원여덟" , "제목" , "내용"));
        long comments = commentRepository.count();
        long feedbacks = feedbackRepository.count();

        expired(mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"끝난 로그인의 댓글\"}")));
        // 빈 내용이어도 칸 문구(400)보다 401이 먼저다 (PR 전 검토)
        expired(mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\" \"}")));
        expired(mockMvc.perform(bearer(post("/api/feedbacks") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"\",\"content\":\"\"}")));
        expired(mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments/" + mine.getId() + "/replies") , token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"끝난 로그인의 답글\"}")));
        expired(deleteComment("/api/posts/" + post.getId() + "/comments/" + mine.getId() + "/delete" , "{}" , token));
        expired(mockMvc.perform(bearer(post("/api/feedbacks") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"끝난 로그인\",\"content\":\"내용\"}")));
        expired(deleteFeedback(feedback , "{}" , token));

        assertThat(commentRepository.count()).isEqualTo(comments);
        assertThat(feedbackRepository.count()).isEqualTo(feedbacks);
        assertThat(statusOf("comments" , mine.getId())).isEqualTo("ACTIVE");
        assertThat(statusOf("feedbacks" , feedback.getId())).isEqualTo("ACTIVE");
    }

    // 로그인과 상관없는 실패(지운 글, 지운 댓글, 없는 피드백)는 회원에게도 그대로다 (PR 전 검토).
    // 401로 바꾸지 않아서 앱이 기기의 로그인을 지우지 않는다: 탈퇴한 사이의 FORM_EXPIRED만 LOGIN_EXPIRED로 바꾼다 (아래 테스트)
    @Test
    void 회원의_쓰기도_로그인과_상관없는_실패는_그대로_답한다() throws Exception{
        Member member = saveMember("jmac142n" , "앱댓글회원아홉");
        String token = loginService.start(member.getId() , true , APP);
        Post post = savePost();
        Post gone = savePost();
        Comment deletedParent = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "지운 댓글"));
        Comment deletedMine = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , member.getId() , "앱댓글회원아홉" , "이미 지운 내 댓글"));
        deletedParent.deleteByAuthor();
        deletedMine.deleteByAuthor();
        gone.deleteByAuthor();
        entityManager.flush();

        mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments/" + deletedParent.getId() + "/replies") , token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"지운 댓글의 답글\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COMMENT_NOT_FOUND"));
        mockMvc.perform(bearer(post("/api/posts/" + gone.getId() + "/comments") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"지운 글의 댓글\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        deleteComment("/api/posts/" + post.getId() + "/comments/" + deletedMine.getId() + "/delete" , "{}" , token)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COMMENT_NOT_FOUND"));
        deleteComment("/api/feedbacks/" + Long.MAX_VALUE + "/delete" , "{}" , token)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("FEEDBACK_NOT_FOUND"));

        // 같은 로그인 값으로 그대로 단다
        mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments") , token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"로그인은 그대로\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.mine").value(true));
    }

    // 웹의 로그인 쿠키는 앱의 주소에서 로그인으로 보지 않는다 (JM-136: 머리글의 로그인 값만 본다). 다른 사이트가 쿠키를 실어 보내는
    // 요청(CSRF)으로 회원의 댓글과 피드백을 지우지 못한다. JM-142에서 {}만 보내는 지우기가 생겨서 따로 본다 (PR 전 검토, 글은 AppMemberPostsTest)
    @Test
    void 웹의_로그인_쿠키로는_앱의_지우기에서_회원으로_보지_않는다() throws Exception{
        Member member = saveMember("jmac142o" , "앱댓글회원열");
        Cookie login = new Cookie(MemberCookies.LOGIN , loginService.start(member.getId() , true , APP));
        Post post = savePost();
        Comment mine = commentRepository.saveAndFlush(Comment.byMember(post.getId() , null , member.getId() , "앱댓글회원열" , "쿠키로 지우려는 댓글"));
        Feedback feedback = feedbackRepository.saveAndFlush(Feedback.byMember(member.getId() , "앱댓글회원열" , "제목" , "내용"));
        String commentUrl = "/api/posts/" + post.getId() + "/comments/" + mine.getId() + "/delete";
        String feedbackUrl = "/api/feedbacks/" + feedback.getId() + "/delete";

        // 쿠키만 실으면 로그인하지 않은 앱이다: 비밀번호 칸이 없으면 400, 있으면 남의 회원 것이라 403
        mockMvc.perform(post(commentUrl).cookie(login).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mockMvc.perform(post(commentUrl).cookie(login).contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"x\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_COMMENT_OWNER"));
        mockMvc.perform(post(feedbackUrl).cookie(login).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mockMvc.perform(post(feedbackUrl).cookie(login).contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"x\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_FEEDBACK_OWNER"));
        assertThat(statusOf("comments" , mine.getId())).isEqualTo("ACTIVE");
        assertThat(statusOf("feedbacks" , feedback.getId())).isEqualTo("ACTIVE");
    }

    // 회원으로 쓰는 사이 다른 기기에서 탈퇴했으면 저장하지 않는다 (CommentService.memberNickname, FeedbackService.memberFeedback가 FORM_EXPIRED).
    // 웹 화면의 문구 대신 앱에는 로그인이 끝났다고 답한다: 앱은 기기의 로그인을 지우고 비회원 칸을 보인다 (글 올리기와 같다, JM-136 검토)
    // 회원과 로그인은 모두 먼저 만든다: 저장이 실패하면 테스트의 트랜잭션이 되돌릴 것으로 표시되어, 그 뒤에는 읽기와 JDBC 지우기만 한다
    @Test
    void 회원으로_쓰는_사이_탈퇴했으면_저장하지_않고_로그인이_끝났다고_답한다() throws Exception{
        Post post = savePost();
        Comment parent = commentRepository.saveAndFlush(new Comment(post.getId() , "비회원" , passwordEncoder.encode("1234") , "답글이 달릴 댓글"));
        Member commenter = saveMember("jmac142k" , "탈퇴할회원하나");
        Member replier = saveMember("jmac142l" , "탈퇴할회원둘");
        Member writer = saveMember("jmac142m" , "탈퇴할회원셋");
        String commentToken = loginService.start(commenter.getId() , true , APP);
        String replyToken = loginService.start(replier.getId() , true , APP);
        String feedbackToken = loginService.start(writer.getId() , true , APP);
        entityManager.flush();
        long comments = commentRepository.count();
        long feedbacks = feedbackRepository.count();

        goneWhileSaving(commenter);
        expired(mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments") , commentToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"탈퇴하는 사이의 댓글\"}")));
        goneWhileSaving(replier);
        expired(mockMvc.perform(bearer(post("/api/posts/" + post.getId() + "/comments/" + parent.getId() + "/replies") , replyToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"탈퇴하는 사이의 답글\"}")));
        goneWhileSaving(writer);
        expired(mockMvc.perform(bearer(post("/api/feedbacks") , feedbackToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"탈퇴하는 사이\",\"content\":\"내용\"}")));

        assertThat(commentRepository.count()).isEqualTo(comments);
        assertThat(feedbackRepository.count()).isEqualTo(feedbacks);
    }

    // 로그인 값을 읽은 뒤, 저장 트랜잭션을 열기 직전에 그 회원이 다른 기기에서 탈퇴한 것처럼 회원 줄과 로그인 줄을 지운다 (AppMemberPostsTest와 같은 방법)
    // 로그인 값을 읽는 곳(AppLoginReader)은 이 도구를 쓰지 않아서, 지우는 때는 늘 로그인을 확인한 뒤다
    private void goneWhileSaving(Member member){
        doAnswer(invocation -> {
            jdbcTemplate.update("DELETE FROM member_logins WHERE member_id = ?" , member.getId());
            jdbcTemplate.update("DELETE FROM members WHERE id = ?" , member.getId());
            return invocation.callRealMethod();
        }).when(transactionTemplate).execute(any());
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 비회원의 공개 글 (사진 파일은 만들지 않는다: 댓글은 파일을 읽지 않는다, MemberCommentsTest와 같다)
    private Post savePost(){
        Post saved = postRepository.saveAndFlush(new Post("글쓴비회원" , passwordEncoder.encode("1234") , null , "test/jm142.jpg" ,
                "test/jm142-thumb.jpg" , null));
        foodAnalysisRepository.saveAndFlush(new FoodAnalysis(saved));
        return saved;
    }

    private Comment latestComment(){
        return commentRepository.findAll().stream().max((a , b) -> Long.compare(a.getId() , b.getId())).orElseThrow();
    }

    private Feedback latestFeedback(){
        return feedbackRepository.findAll().stream().max((a , b) -> Long.compare(a.getId() , b.getId())).orElseThrow();
    }

    // 지우기는 UPDATE 한 문장이라 DB의 줄을 바로 읽는다. 앞의 저장은 flush로 먼저 보낸다
    private String statusOf(String table , Long id){
        entityManager.flush();
        return jdbcTemplate.queryForObject("select status from " + table + " where id = ?" , String.class , id);
    }

    // 30일이 지난 로그인 값으로 만든다 (끝나는 때를 30일 앞으로 당긴다, AppLoginApiTest와 같다)
    private void expire(String token){
        entityManager.flush();
        jdbcTemplate.update("UPDATE member_logins SET expires_at = expires_at - INTERVAL 30 DAY WHERE token_hash = ?" , MemberTokens.sha256(token));
        entityManager.clear();
    }

    // 앱의 댓글 지우기 (token이 null이면 로그인하지 않은 앱)
    private ResultActions deleteComment(String url , String body , String token) throws Exception{
        MockHttpServletRequestBuilder request = post(url).contentType(MediaType.APPLICATION_JSON).content(body);
        if(token != null){
            bearer(request , token);
        }
        return mockMvc.perform(request);
    }

    // 앱의 피드백 지우기 (token이 null이면 로그인하지 않은 앱)
    private ResultActions deleteFeedback(Feedback feedback , String body , String token) throws Exception{
        return deleteComment("/api/feedbacks/" + feedback.getId() + "/delete" , body , token);
    }

    // 로그인한 앱처럼 머리글에 로그인 값을 싣는다
    private static MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder request , String token){
        return request.header(HttpHeaders.AUTHORIZATION , "Bearer " + token);
    }

    private static void expired(ResultActions result) throws Exception{
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_EXPIRED"));
    }
}
