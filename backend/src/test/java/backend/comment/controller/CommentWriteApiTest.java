package backend.comment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.common.web.ApiBodyLimitInterceptor;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.web.MemberCookies;
import backend.member.web.MemberNicknames;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

// 앱의 댓글 쓰기 API(JM-129)를 실제로 불러 보는 테스트: 댓글 달기, 답글 달기, 지우기
// 웹 폼과 같은 규칙(칸 검사와 문구, 회원이 쓰는 닉네임, 답글 한 단계, 비밀번호)으로 저장하고 지우는지,
// 실패마다 어떤 상태와 코드로 답하고 아무것도 바꾸지 않는지 본다
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CommentWriteApiTest {

    private static final String PASSWORD = "1234";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private LoginService loginService;

    // 저장한 것을 DB에서 다시 읽게 할 때 쓴다 (테스트의 트랜잭션 안이라 그대로 두면 같은 객체가 돌아온다)
    @Autowired
    private EntityManager entityManager;

    @Test
    void 댓글을_달면_201과_단_댓글을_주고_목록의_끝에_보인다() throws Exception{
        Post post = savePost();
        Comment old = saveComment(post , "먼저 단 댓글");

        DocumentContext created = json(write(post , form("  앱러  " , PASSWORD , "  앱에서 단 댓글\n둘째 줄  "))
                .andExpect(status().isCreated()));

        // 목록의 댓글과 같은 모양이다. 앞뒤 빈칸은 웹처럼 떼고 저장한다 (가운데 줄바꿈은 그대로)
        Map<String,Object> comment = created.read("$");
        // passwordComment: 비회원의 댓글이라 비밀번호로 지운다 (회원이 웹에서 단 댓글은 false, JM-137)
        assertThat(comment).containsOnlyKeys("id" , "nickname" , "content" , "createdAt" , "deletedMessage" , "replies" , "passwordComment" ,
                "mine");
        assertThat(comment).containsEntry("nickname" , "앱러").containsEntry("content" , "앱에서 단 댓글\n둘째 줄")
                .containsEntry("deletedMessage" , null).containsEntry("passwordComment" , true);
        assertThat(list(created , "$.replies")).isEmpty();

        // 아래는 DB에서 다시 읽는다 (그대로 두면 테스트의 트랜잭션 안이라 저장할 때의 객체가 돌아와, 시각을 견줘도 뜻이 없다)
        entityManager.flush();
        entityManager.clear();

        // DB: 이 글의 일반 댓글이고, 비밀번호는 해시로만 남는다
        Comment saved = commentRepository.findById(number(created , "$.id")).orElseThrow();
        assertThat(saved.getPostId()).isEqualTo(post.getId());
        assertThat(saved.getParentId()).isNull();
        assertThat(saved.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(saved.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD , saved.getPasswordHash())).isTrue();

        // 목록: 오래된 순이라 맨 끝에 보이고, 시각도 목록과 같은 값이다. "댓글 N개"가 하나 는다
        DocumentContext page = comments(post);
        assertThat(ids(page , "$.comments[*].id")).containsExactly(old.getId() , saved.getId());
        assertThat((String) page.read("$.comments[1].createdAt")).isEqualTo(created.read("$.createdAt"));
        assertThat(number(page , "$.totalCount")).isEqualTo(2);
    }

    @Test
    void 답글을_달면_201과_단_답글을_주고_달린_댓글의_답글_끝에_보인다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        Comment firstReply = saveReply(post , parent , "먼저 단 답글");
        Comment other = saveComment(post , "다른 댓글");

        DocumentContext created = json(reply(post , parent , form("답글러" , PASSWORD , "앱에서 단 답글"))
                .andExpect(status().isCreated()));

        Map<String,Object> reply = created.read("$");
        assertThat(reply).containsOnlyKeys("id" , "nickname" , "content" , "createdAt" , "deletedMessage" , "replies" , "passwordComment" ,
                "mine");
        assertThat(reply).containsEntry("nickname" , "답글러").containsEntry("content" , "앱에서 단 답글")
                .containsEntry("deletedMessage" , null);
        assertThat(list(created , "$.replies")).isEmpty();
        Comment saved = commentRepository.findById(number(created , "$.id")).orElseThrow();
        assertThat(saved.getParentId()).isEqualTo(parent.getId());
        assertThat(passwordEncoder.matches(PASSWORD , saved.getPasswordHash())).isTrue();

        // 목록: 일반 댓글의 순서는 그대로이고, 답글은 달린 댓글 안의 끝에 붙는다
        DocumentContext page = comments(post);
        assertThat(ids(page , "$.comments[*].id")).containsExactly(parent.getId() , other.getId());
        assertThat(ids(page , "$.comments[0].replies[*].id")).containsExactly(firstReply.getId() , saved.getId());
        assertThat(number(page , "$.totalCount")).isEqualTo(4);
    }

    @Test
    void 칸_검사에_걸리면_400과_웹_폼과_같은_문구를_칸마다_주고_아무것도_저장하지_않는다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        long before = commentRepository.count();

        // 칸이 모두 없을 때
        DocumentContext empty = json(write(post , "{}").andExpect(status().isBadRequest()));
        Map<String,Object> emptyRoot = empty.read("$");
        assertThat(emptyRoot).containsOnlyKeys("code" , "message" , "traceId" , "fieldErrors");
        assertThat((String) empty.read("$.code")).isEqualTo("INVALID_REQUEST");
        assertThat(fieldErrors(empty)).containsExactlyInAnyOrder(
                tuple("nickname" , "닉네임을 입력해 주세요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요.") ,
                tuple("content" , "댓글 내용을 입력해 주세요."));

        // 길이가 넘거나 모자랄 때 (닉네임 21자, 비밀번호 3자, 내용 501자)
        DocumentContext tooLong = json(write(post , form("가".repeat(21) , "123" , "나".repeat(501)))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(tooLong)).containsExactlyInAnyOrder(
                tuple("nickname" , "닉네임은 20자까지 쓸 수 있어요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요.") ,
                tuple("content" , "댓글은 500자까지 쓸 수 있어요."));

        // 빈칸만 있는 내용, 21자 비밀번호
        DocumentContext blank = json(write(post , form("앱러" , "a".repeat(21) , "   ")).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(blank)).containsExactlyInAnyOrder(
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요.") ,
                tuple("content" , "댓글 내용을 입력해 주세요."));

        // 한 칸에 문구가 둘: 빈칸만 21개인 닉네임은 "입력해 주세요"와 "20자까지"에 함께 걸린다 (웹도 둘을 보인다)
        DocumentContext twoMessages = json(write(post , form(" ".repeat(21) , PASSWORD , "내용"))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(twoMessages)).containsExactlyInAnyOrder(
                tuple("nickname" , "닉네임을 입력해 주세요.") ,
                tuple("nickname" , "닉네임은 20자까지 쓸 수 있어요."));

        // 답글도 같은 검사다
        DocumentContext replyEmpty = json(reply(post , parent , "{}").andExpect(status().isBadRequest()));
        assertThat(fieldErrors(replyEmpty)).containsExactlyInAnyOrder(
                tuple("nickname" , "닉네임을 입력해 주세요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요.") ,
                tuple("content" , "댓글 내용을 입력해 주세요."));

        assertThat(commentRepository.count()).isEqualTo(before);
    }

    @Test
    void 보이는_글자가_없는_댓글과_답글은_400이고_CR_LF로_보내도_한_글자로_센다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        long before = commentRepository.count();

        // 폭 없는 빈칸, 한글 채움 글자, 줄이 안 바뀌는 빈칸, 점자 빈칸만 든 내용 (JM-139, 전에는 201로 달렸다)
        DocumentContext invisible = json(write(post , form("앱러" , PASSWORD , "\u200b\u3164\u00a0")).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(invisible)).containsExactly(tuple("content" , "댓글 내용을 입력해 주세요."));
        DocumentContext invisibleReply = json(reply(post , parent , form("앱러" , PASSWORD , "\u2800")).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(invisibleReply)).containsExactly(tuple("content" , "댓글 내용을 입력해 주세요."));
        assertThat(commentRepository.count()).isEqualTo(before);

        // 앱은 줄바꿈을 LF로 보내지만, CR LF로 보내도 웹과 같이 한 글자로 센다: 글자 490과 줄바꿈 10은 500자라 달린다
        DocumentContext created = json(write(post , form("앱러" , PASSWORD , ("a".repeat(49) + "\r\n").repeat(10)))
                .andExpect(status().isCreated()));
        entityManager.flush();
        entityManager.clear();
        // CR은 남지 않는다. 마지막 줄바꿈은 앞뒤 빈칸을 떼며 빠진다 (499자)
        assertThat(commentRepository.findById(number(created , "$.id")).orElseThrow().getContent()).doesNotContain("\r").hasSize(499);
    }

    @Test
    void 회원이_쓰는_닉네임은_400과_웹과_같은_문구이고_저장하지_않는다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        memberRepository.saveAndFlush(new Member("jmapp129" , "jmapp129@example.com" , passwordEncoder.encode("jjikmuk-pass") , "앱회원"));
        long before = commentRepository.count();

        // 앞뒤 빈칸이 있어도 같은 닉네임이다 (웹과 같은 MemberNicknames)
        DocumentContext comment = json(write(post , form("  앱회원 " , PASSWORD , "회원 닉네임으로 단 댓글"))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(comment)).containsExactly(tuple("nickname" , MemberNicknames.MESSAGE));

        DocumentContext reply = json(reply(post , parent , form("앱회원" , PASSWORD , "회원 닉네임으로 단 답글"))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(reply)).containsExactly(tuple("nickname" , MemberNicknames.MESSAGE));

        assertThat(commentRepository.count()).isEqualTo(before);
    }

    @Test
    void 없는_글이나_지운_글에_달면_404_POST_NOT_FOUND다() throws Exception{
        Post deleted = savePost();
        Comment parent = saveComment(deleted , "지운 글의 댓글");
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);
        long before = commentRepository.count();

        mockMvc.perform(post("/api/posts/999999999/comments").contentType(MediaType.APPLICATION_JSON)
                .content(form("앱러" , PASSWORD , "없는 글에 단 댓글")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        write(deleted , form("앱러" , PASSWORD , "지운 글에 단 댓글"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        reply(deleted , parent , form("앱러" , PASSWORD , "지운 글의 댓글에 단 답글"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));

        assertThat(commentRepository.count()).isEqualTo(before);
    }

    @Test
    void 답글이나_지운_댓글이나_다른_글의_댓글에_답글을_달면_404_COMMENT_NOT_FOUND다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        Comment reply = saveReply(post , parent , "답글");
        Comment deleted = saveComment(post , "지운 댓글");
        deleted.deleteByAuthor();
        commentRepository.saveAndFlush(deleted);
        Comment otherPosts = saveComment(savePost() , "다른 글의 댓글");
        long before = commentRepository.count();

        for(Comment target : List.of(reply , deleted , otherPosts)){
            reply(post , target , form("앱러" , PASSWORD , "달 수 없는 답글"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COMMENT_NOT_FOUND"));
        }
        mockMvc.perform(post("/api/posts/" + post.getId() + "/comments/999999999/replies").contentType(MediaType.APPLICATION_JSON)
                .content(form("앱러" , PASSWORD , "없는 댓글에 단 답글")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMENT_NOT_FOUND"));

        assertThat(commentRepository.count()).isEqualTo(before);
    }

    @Test
    void 비밀번호가_맞으면_지우고_204다() throws Exception{
        Post post = savePost();
        Comment kept = saveComment(post , "남는 댓글");
        Comment target = saveComment(post , "지울 댓글");

        String body = delete(post , target , password(PASSWORD))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).isEmpty();

        // 지운 것은 작성자 삭제로 남고(웹과 같다), 목록과 수에서 빠진다
        assertThat(commentRepository.findById(target.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
        DocumentContext page = comments(post);
        assertThat(ids(page , "$.comments[*].id")).containsExactly(kept.getId());
        assertThat(number(page , "$.totalCount")).isEqualTo(1);
    }

    @Test
    void 답글이_남은_댓글을_지우면_안내_글로_자리를_지키고_답글도_비밀번호로_지운다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        Comment reply = saveReply(post , parent , "답글");
        Comment secondReply = saveReply(post , parent , "둘째 답글");

        delete(post , parent , password(PASSWORD)).andExpect(status().isNoContent());
        delete(post , reply , password(PASSWORD)).andExpect(status().isNoContent());

        DocumentContext page = comments(post);
        assertThat(ids(page , "$.comments[*].id")).containsExactly(parent.getId());
        assertThat((String) page.read("$.comments[0].deletedMessage")).isEqualTo("작성자에 의해 삭제된 댓글입니다.");
        assertThat(ids(page , "$.comments[0].replies[*].id")).containsExactly(secondReply.getId());
        assertThat(number(page , "$.totalCount")).isEqualTo(1);
    }

    @Test
    void 비밀번호가_틀리거나_비었거나_길면_403_INVALID_PASSWORD이고_지우지_않는다() throws Exception{
        Post post = savePost();
        Comment target = saveComment(post , "지울 수 없는 댓글");

        // 101자: 단 때의 규칙(20자)을 넘고 BCrypt가 보는 72바이트도 넘는다. 500이 아니라 틀린 비밀번호다
        for(String wrong : List.of("4321" , "" , "1234 " , "가".repeat(101))){
            delete(post , target , password(wrong))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"))
                    .andExpect(jsonPath("$.message").value("비밀번호가 맞지 않습니다."));
        }

        assertThat(commentRepository.findById(target.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // 같은 댓글에 다섯 번 틀린 뒤로는 맞춰 보지 않고 429 (JM-141). 맞는 비밀번호도 잠시 막힌다 (12분에 1번씩 돌아온다)
    @Test
    void 같은_댓글에_다섯_번_틀린_뒤로는_429_TOO_MANY_PASSWORD_TRIES이고_지우지_않는다() throws Exception{
        Post post = savePost();
        Comment target = saveComment(post , "지울 수 없는 댓글");

        for(int i = 0; i < 5; i++){
            delete(post , target , password("4321")).andExpect(status().isForbidden());
        }
        for(String password : List.of("4321" , PASSWORD)){
            delete(post , target , password(password))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("TOO_MANY_PASSWORD_TRIES"))
                    .andExpect(jsonPath("$.message").value("비밀번호를 여러 번 틀렸습니다. 잠시 후 다시 해 주세요."));
        }

        assertThat(commentRepository.findById(target.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void 없거나_이미_지운_댓글이나_주소와_다른_글의_댓글을_지우면_404_COMMENT_NOT_FOUND다() throws Exception{
        Post post = savePost();
        Comment deleted = saveComment(post , "이미 지운 댓글");
        deleted.deleteByAuthor();
        commentRepository.saveAndFlush(deleted);
        Comment otherPosts = saveComment(savePost() , "다른 글의 댓글");

        for(Comment target : List.of(deleted , otherPosts)){
            delete(post , target , password(PASSWORD))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COMMENT_NOT_FOUND"));
        }
        mockMvc.perform(post("/api/posts/" + post.getId() + "/comments/999999999/delete").contentType(MediaType.APPLICATION_JSON)
                .content(password(PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMENT_NOT_FOUND"));

        assertThat(commentRepository.findById(otherPosts.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void 본문이_JSON이_아니거나_비밀번호_칸이_없으면_400_INVALID_REQUEST이고_칸_문구는_없다() throws Exception{
        Post post = savePost();
        Comment target = saveComment(post , "댓글");
        long before = commentRepository.count();

        DocumentContext notJson = json(write(post , "nickname=앱러").andExpect(status().isBadRequest()));
        Map<String,Object> notJsonRoot = notJson.read("$");
        assertThat(notJsonRoot).containsOnlyKeys("code" , "message" , "traceId");
        assertThat((String) notJson.read("$.code")).isEqualTo("INVALID_REQUEST");

        delete(post , target , "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(commentRepository.count()).isEqualTo(before);
        assertThat(commentRepository.findById(target.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void JSON이_아니라고_적힌_본문은_415_INVALID_REQUEST이고_저장하지_않는다() throws Exception{
        Post post = savePost();
        long before = commentRepository.count();

        // 웹 폼처럼 보낸 것과 글자라고 적어 보낸 것 (앱은 늘 application/json으로 보낸다)
        mockMvc.perform(post("/api/posts/" + post.getId() + "/comments").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("nickname" , "앱러").param("password" , PASSWORD).param("content" , "폼으로 보낸 댓글"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mockMvc.perform(post("/api/posts/" + post.getId() + "/comments").contentType(MediaType.TEXT_PLAIN)
                .content(form("앱러" , PASSWORD , "글자라고 적어 보낸 댓글")))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(commentRepository.count()).isEqualTo(before);
    }

    @Test
    void 본문이_64KB를_넘으면_읽기_전에_413_REQUEST_TOO_LARGE이고_아무것도_바꾸지_않는다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        long before = commentRepository.count();
        int max = (int) ApiBodyLimitInterceptor.MAX_BODY_BYTES;

        // 꼭 한도인 본문은 읽어서 칸 검사로 간다 (내용이 500자를 넘어 400과 칸 문구)
        String atMax = sizedForm(max);
        assertThat(atMax.getBytes(StandardCharsets.UTF_8)).hasSize(max);
        DocumentContext read = json(write(post , atMax).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(read)).containsExactly(tuple("content" , "댓글은 500자까지 쓸 수 있어요."));

        // 1바이트 넘으면 셋 모두 본문을 읽지 않고 413 (칸 문구 없음)
        String overMax = sizedForm(max + 1);
        String bigPassword = sizedPassword(max + 1);
        assertThat(bigPassword.getBytes(StandardCharsets.UTF_8)).hasSize(max + 1);
        for(ResultActions result : List.of(write(post , overMax) , reply(post , parent , overMax) , delete(post , parent , bigPassword))){
            DocumentContext error = json(result.andExpect(status().is(413)));
            Map<String,Object> root = error.read("$");
            assertThat(root).containsOnlyKeys("code" , "message" , "traceId");
            assertThat((String) error.read("$.code")).isEqualTo("REQUEST_TOO_LARGE");
        }

        assertThat(commentRepository.count()).isEqualTo(before);
        assertThat(commentRepository.findById(parent.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void JSON을_받지_않는다고_한_요청도_단_댓글과_답글을_JSON으로_받고_하나씩만_달린다() throws Exception{
        // 답의 형식을 정해 두지 않으면, Accept에 JSON이 없는 요청은 댓글을 저장한 뒤에 406이 된다 (찾은 문제 2026-12-08).
        // 그 요청을 406을 보고 다시 보내면 같은 댓글이 둘 달린다. 글 올리기 API(PostCreateApiTest)처럼 형식을 정해 둔다 (JM-135)
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        long before = commentRepository.count();

        ResultActions comment = mockMvc.perform(post("/api/posts/" + post.getId() + "/comments")
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_HTML)
                .content(form("앱러" , PASSWORD , "HTML만 받는다고 한 댓글")));
        ResultActions reply = mockMvc.perform(post("/api/posts/" + post.getId() + "/comments/" + parent.getId() + "/replies")
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_HTML)
                .content(form("답글러" , PASSWORD , "HTML만 받는다고 한 답글")));

        // 1. 하나씩 달렸다 (고치기 전에도 저장은 됐다)
        assertThat(commentRepository.count()).isEqualTo(before + 2);
        // 2. 답은 201과 단 댓글의 JSON이다 (고치기 전에는 저장한 뒤 406)
        comment.andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content").value("HTML만 받는다고 한 댓글"));
        reply.andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.content").value("HTML만 받는다고 한 답글"));
    }

    @Test
    void 로그인한_회원이라도_앱_API에서는_자기_닉네임이_막히고_웹_폼은_받는다() throws Exception{
        Post post = savePost();
        Member member = memberRepository.saveAndFlush(new Member("jmapp129b" , "jmapp129b@example.com" , passwordEncoder.encode("jjikmuk-pass") , "앱회원둘"));
        Cookie login = new Cookie(MemberCookies.LOGIN , loginService.start(member.getId() , true , new Requester("198.51.100.129" , "JmTest/1.0")));
        long before = commentRepository.count();

        // 앱 API는 웹의 로그인 쿠키를 보지 않는다 (LoginMemberInterceptor가 /api/**를 건너뛴다). 앱의 로그인은 머리글의 로그인 값으로만 한다
        // (JM-136, 댓글은 JM-142). 그래서 쿠키만 실은 요청은 비회원이고, 비회원에게 회원의 닉네임은 막힌다
        DocumentContext api = json(mockMvc.perform(post("/api/posts/" + post.getId() + "/comments").cookie(login)
                .contentType(MediaType.APPLICATION_JSON).content(form("앱회원둘" , PASSWORD , "앱에서 단 댓글")))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(api)).containsExactly(tuple("nickname" , MemberNicknames.MESSAGE));
        assertThat(commentRepository.count()).isEqualTo(before);

        // 같은 로그인으로 웹 폼은 받는다. 회원의 댓글이 된다 (JM-137: 닉네임과 비밀번호 칸은 보지 않고, 우리 화면의 form 값이 있어야 한다)
        String formToken = "d".repeat(64);
        mockMvc.perform(post("/posts/" + post.getId() + "/comments").cookie(login , new Cookie(MemberCookies.FORM , formToken))
                .param("_csrf" , formToken).param("nickname" , "앱회원둘").param("password" , PASSWORD).param("content" , "웹에서 단 댓글"))
                .andExpect(status().is3xxRedirection());
        assertThat(commentRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void 지운_글의_댓글도_비밀번호가_맞으면_지운다_웹과_같다() throws Exception{
        Post post = savePost();
        Comment target = saveComment(post , "지운 글의 댓글");
        post.deleteByAuthor();
        postRepository.saveAndFlush(post);

        // 목록과 쓰기는 404인데, 지우기는 웹처럼 글을 보지 않는다 (같은 deleteByAuthor). 앱에서는 목록이 404라 보이지 않는 댓글이다
        mockMvc.perform(get("/api/posts/" + post.getId() + "/comments")).andExpect(status().isNotFound());
        delete(post , target , password(PASSWORD)).andExpect(status().isNoContent());
        assertThat(commentRepository.findById(target.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
    }

    // 꼭 bytes 바이트인 댓글 본문 (내용 칸을 a로 채운다)
    private String sizedForm(int bytes){
        int rest = form("앱러" , PASSWORD , "").getBytes(StandardCharsets.UTF_8).length;
        return form("앱러" , PASSWORD , "a".repeat(bytes - rest));
    }

    // 꼭 bytes 바이트인 지우기 본문 (비밀번호 칸을 a로 채운다)
    private String sizedPassword(int bytes){
        int rest = password("").getBytes(StandardCharsets.UTF_8).length;
        return password("a".repeat(bytes - rest));
    }

    private ResultActions write(Post post , String body) throws Exception{
        return mockMvc.perform(post("/api/posts/" + post.getId() + "/comments")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions reply(Post post , Comment parent , String body) throws Exception{
        return mockMvc.perform(post("/api/posts/" + post.getId() + "/comments/" + parent.getId() + "/replies")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions delete(Post post , Comment comment , String body) throws Exception{
        return mockMvc.perform(post("/api/posts/" + post.getId() + "/comments/" + comment.getId() + "/delete")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // 앱이 보내는 본문. 따옴표와 줄바꿈이 섞여도 바른 JSON이 되게 JsonMapper로 만든다
    private String form(String nickname , String password , String content){
        Map<String,String> body = new LinkedHashMap<>();
        body.put("nickname" , nickname);
        body.put("password" , password);
        body.put("content" , content);
        return jsonMapper.writeValueAsString(body);
    }

    private String password(String password){
        return jsonMapper.writeValueAsString(Map.of("password" , password));
    }

    private DocumentContext comments(Post post) throws Exception{
        return json(mockMvc.perform(get("/api/posts/" + post.getId() + "/comments")).andExpect(status().isOk()));
    }

    private DocumentContext json(ResultActions result) throws Exception{
        return JsonPath.parse(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // 칸 문구들을 (칸 이름, 문구) 짝으로
    private List<Tuple> fieldErrors(DocumentContext page){
        List<Map<String,String>> errors = page.read("$.fieldErrors");
        return errors.stream().map(error -> tuple(error.get("field") , error.get("message"))).toList();
    }

    // JSON의 작은 수는 Integer로 읽혀서 저장한 번호(Long)와 바로 비교할 수 없다. Long으로 바꿔 비교한다
    private List<Long> ids(DocumentContext page , String path){
        List<Number> numbers = page.read(path);
        return numbers.stream().map(Number::longValue).toList();
    }

    private List<Object> list(DocumentContext page , String path){
        return page.read(path);
    }

    private Long number(DocumentContext page , String path){
        Number value = page.read(path);
        return value.longValue();
    }

    private Post savePost(){
        return postRepository.save(new Post("테스터" , "hash" , null , "test.jpg" , "test-thumb.jpg" , null));
    }

    // 지우기 테스트를 위해 비밀번호를 진짜 해시로 저장한다
    private Comment saveComment(Post post , String content){
        return commentRepository.save(new Comment(post.getId() , "댓글러" , passwordEncoder.encode(PASSWORD) , content));
    }

    private Comment saveReply(Post post , Comment parent , String content){
        return commentRepository.save(new Comment(post.getId() , parent.getId() , "답글러" , passwordEncoder.encode(PASSWORD) , content));
    }
}
