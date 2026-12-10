package backend.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;

import backend.comment.model.dto.CommentCreateForm;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.feedback.model.dto.FeedbackCreateForm;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.repository.FeedbackRepository;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import tools.jackson.databind.json.JsonMapper;

// 비회원 비밀번호의 해시를 만들거나 맞춰 볼 차례가 오지 않을 때(요청이 몰림, PASSWORD_CHECK_BUSY) 웹과 앱이 받는 것 (JM-141)
// 차례가 오지 않는 때를 진짜로 만들기는 어려워서, GuestPasswords를 엿보고(spy) 그 메서드가 PASSWORD_CHECK_BUSY를 던지게 심는다.
// 차례 자체(기다리기, 줄이 길면 바로 끝내기, 세지 않기)는 GuestPasswordsTest가 본다
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다. GuestPasswords는 뒤에서 도는 일꾼(@Async, @Scheduled)이 쓰지 않아서 심는 사이에 끼어들 스레드가 없다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PasswordCheckBusyTest {

    private static final String BUSY = ErrorCode.PASSWORD_CHECK_BUSY.getMessage();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper jsonMapper;

    // 테스트마다 처음처럼(진짜로 계산함) 되돌려진다
    @MockitoSpyBean
    private GuestPasswords guestPasswords;

    // 웹의 댓글과 답글: 에러 화면이 아니라 칸 검사에 걸린 때처럼 그 칸으로 돌아가고, 쓴 내용이 남는다. 저장하지 않는다
    @Test
    void 웹에서_댓글과_답글을_달다_차례가_오지_않으면_저장하지_않고_그_칸으로_돌아가_쓴_내용을_살린다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post);
        busyWhenHashing();

        MvcResult comment = mockMvc.perform(post("/posts/" + post.getId() + "/comments")
                .param("nickname" , "몰린요청")
                .param("password" , "1234")
                .param("content" , "몰린 때 쓴 댓글"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/posts/" + post.getId() + "#comments"))
                .andReturn();
        // 상세 화면이 이 값으로 칸을 채우고, 비밀번호 칸 아래에 문구를 보인다
        CommentCreateForm commentForm = (CommentCreateForm) comment.getFlashMap().get("commentForm");
        assertThat(commentForm.getContent()).isEqualTo("몰린 때 쓴 댓글");
        BindingResult errors = (BindingResult) comment.getFlashMap().get(BindingResult.MODEL_KEY_PREFIX + "commentForm");
        assertThat(errors.getFieldError("password").getDefaultMessage()).isEqualTo(BUSY);

        MvcResult reply = mockMvc.perform(post("/posts/" + post.getId() + "/comments/" + parent.getId() + "/replies")
                .param("nickname" , "몰린요청")
                .param("password" , "1234")
                .param("content" , "몰린 때 쓴 답글"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/posts/" + post.getId() + "#comment-" + parent.getId()))
                .andExpect(flash().attribute("replyErrorId" , parent.getId()))
                .andExpect(flash().attribute("replyErrors" , List.of(BUSY)))
                .andReturn();
        CommentCreateForm replyForm = (CommentCreateForm) reply.getFlashMap().get("replyForm");
        assertThat(replyForm.getContent()).isEqualTo("몰린 때 쓴 답글");

        // 처음부터 있던 댓글 하나뿐이다
        assertThat(commentRepository.countByPostIdAndStatus(post.getId() , PostStatus.ACTIVE)).isEqualTo(1);
    }

    // 웹의 피드백: 칸 검사에 걸린 때처럼 작성 화면을 다시 보이고, 쓴 제목과 내용이 남는다. 저장하지 않는다
    @Test
    void 웹에서_피드백을_남기다_차례가_오지_않으면_저장하지_않고_작성_화면을_다시_보이며_쓴_내용을_살린다() throws Exception{
        // 개발 DB에 이미 피드백이 있을 수 있어서 "늘지 않았다"로 본다
        long before = feedbackRepository.count();
        busyWhenHashing();

        MvcResult result = mockMvc.perform(post("/feedback")
                .param("title" , "몰린 때 쓴 제목")
                .param("content" , "몰린 때 쓴 내용")
                .param("nickname" , "몰린요청")
                .param("password" , "1234"))
                .andExpect(status().isOk())
                .andExpect(view().name("feedback/new"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "password" , "busy"))
                .andReturn();
        FeedbackCreateForm form = (FeedbackCreateForm) result.getModelAndView().getModel().get("form");
        assertThat(form.getTitle()).isEqualTo("몰린 때 쓴 제목");
        assertThat(form.getContent()).isEqualTo("몰린 때 쓴 내용");

        assertThat(feedbackRepository.count()).isEqualTo(before);
    }

    // 앱의 댓글, 답글, 피드백 남기기: 503과 PASSWORD_CHECK_BUSY. 앱이 문구를 보이고, 사용자는 쓴 내용을 그대로 두고 다시 보낸다
    @Test
    void 앱에서_댓글과_답글과_피드백을_남기다_차례가_오지_않으면_503_PASSWORD_CHECK_BUSY이고_저장하지_않는다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post);
        long feedbacks = feedbackRepository.count();
        busyWhenHashing();

        String comment = json(Map.of("nickname" , "몰린요청" , "password" , "1234" , "content" , "몰린 때 쓴 댓글"));
        for(String url : List.of("/api/posts/" + post.getId() + "/comments" , "/api/posts/" + post.getId() + "/comments/" + parent.getId() + "/replies")){
            mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(comment))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("PASSWORD_CHECK_BUSY"))
                    .andExpect(jsonPath("$.message").value(BUSY));
        }
        mockMvc.perform(post("/api/feedbacks").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("title" , "몰린 때 쓴 제목" , "content" , "몰린 때 쓴 내용" , "nickname" , "몰린요청" , "password" , "1234"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHECK_BUSY"));

        assertThat(commentRepository.countByPostIdAndStatus(post.getId() , PostStatus.ACTIVE)).isEqualTo(1);
        assertThat(feedbackRepository.count()).isEqualTo(feedbacks);
    }

    // 지우기: 웹은 틀렸을 때와 같은 자리(그 댓글 아래)에 문구, 앱은 503. 맞춰 보지 못했으니 지우지 않는다
    @Test
    void 지우다가_차례가_오지_않으면_웹은_그_자리에_문구이고_앱은_503이며_지우지_않는다() throws Exception{
        Post post = savePost();
        Comment comment = saveComment(post);
        Feedback feedback = feedbackRepository.save(new Feedback("사용자" , passwordEncoder.encode("1234") , "지우기 시험" , "내용"));
        busyWhenChecking();

        mockMvc.perform(post("/posts/" + post.getId() + "/comments/" + comment.getId() + "/delete").param("password" , "1234"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/posts/" + post.getId() + "#comment-" + comment.getId()))
                .andExpect(flash().attribute("commentDeleteError" , BUSY))
                .andExpect(flash().attribute("commentDeleteErrorId" , comment.getId()));

        String password = json(Map.of("password" , "1234"));
        for(String url : List.of("/api/posts/" + post.getId() + "/comments/" + comment.getId() + "/delete" ,
                "/api/feedbacks/" + feedback.getId() + "/delete" , "/api/posts/" + post.getId() + "/delete")){
            mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(password))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("PASSWORD_CHECK_BUSY"));
        }

        assertThat(commentRepository.findById(comment.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(feedbackRepository.findById(feedback.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // 남길 때 해시를 만들 차례가 오지 않는다
    private void busyWhenHashing(){
        doThrow(new BusinessException(ErrorCode.PASSWORD_CHECK_BUSY)).when(guestPasswords).encode(any());
    }

    // 지울 때 맞춰 볼 차례가 오지 않는다
    private void busyWhenChecking(){
        doThrow(new BusinessException(ErrorCode.PASSWORD_CHECK_BUSY)).when(guestPasswords).check(any() , any() , any() , any());
    }

    // 비회원의 공개 글 하나 (비밀번호 1234)
    private Post savePost(){
        return postRepository.save(new Post("테스터" , passwordEncoder.encode("1234") , null , "busy.jpg" , "busy-thumb.jpg" , null));
    }

    // 비밀번호 1234인 댓글 하나
    private Comment saveComment(Post post){
        return commentRepository.save(new Comment(post.getId() , "댓글러" , passwordEncoder.encode("1234") , "처음 댓글"));
    }

    private String json(Map<String,String> body){
        return jsonMapper.writeValueAsString(body);
    }
}
