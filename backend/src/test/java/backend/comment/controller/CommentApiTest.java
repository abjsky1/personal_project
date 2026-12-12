package backend.comment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.comment.model.dto.CommentPage;
import backend.comment.model.dto.CommentView;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;

// 앱의 댓글 API(GET /api/posts/{id}/comments, JM-128)를 실제로 불러 보는 테스트
// 웹 상세의 댓글 칸과 같은 댓글을 같은 순서, 같은 쪽 크기로 주는지, 지운 댓글과 없는 글에는 어떻게 답하는지 본다
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CommentApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Test
    void 댓글을_오래된_순으로_주고_답글은_달린_댓글_안에_넣는다() throws Exception{
        Post post = savePost();
        Comment parent = saveComment(post , "부모 댓글");
        Comment other = saveComment(post , "다른 댓글");
        Comment firstReply = saveReply(post , parent , "첫 답글");
        Comment secondReply = saveReply(post , parent , "둘째 답글");

        DocumentContext page = json(commentsRequest(post));

        Map<String,Object> root = page.read("$");
        assertThat(root).containsOnlyKeys("comments" , "nextCursor" , "totalCount");
        assertThat(root).containsEntry("nextCursor" , null);
        assertThat(ids(page , "$.comments[*].id")).containsExactly(parent.getId() , other.getId());
        assertThat(ids(page , "$.comments[0].replies[*].id")).containsExactly(firstReply.getId() , secondReply.getId());
        assertThat(list(page , "$.comments[1].replies")).isEmpty();
        // "댓글 N개"에는 답글도 들어간다 (웹과 같다)
        assertThat(number(page , "$.totalCount")).isEqualTo(4);

        // 댓글 하나에 보내는 값. 비밀번호 해시, 글 번호는 보내지 않는다
        Map<String,Object> first = page.read("$.comments[0]");
        assertThat(first).containsOnlyKeys("id" , "nickname" , "content" , "createdAt" , "deletedMessage" , "replies" , "passwordComment" ,
                "mine");
        assertThat(first).containsEntry("nickname" , "댓글러").containsEntry("content" , "부모 댓글").containsEntry("deletedMessage" , null);
        // 비회원의 댓글이라 비밀번호로 지운다 (회원이 단 댓글은 false, JM-137)
        assertThat(first).containsEntry("passwordComment" , true);
        // 로그인 값을 싣지 않은 앱에는 어느 댓글도 자기 댓글이 아니다 (JM-142. 실은 회원의 것은 AppMemberCommentsTest가 본다)
        assertThat(first).containsEntry("mine" , false);
        assertUtcSeconds((String) first.get("createdAt") , parent.getCreatedAt());

        // 답글도 같은 모양이다. 답글에는 답글이 없다
        Map<String,Object> reply = page.read("$.comments[0].replies[0]");
        assertThat(reply).containsOnlyKeys("id" , "nickname" , "content" , "createdAt" , "deletedMessage" , "replies" , "passwordComment" ,
                "mine");
        assertThat(reply).containsEntry("nickname" , "답글러").containsEntry("content" , "첫 답글");
        assertThat(list(page , "$.comments[0].replies[0].replies")).isEmpty();
    }

    @Test
    void 댓글이_21개면_20개와_다음_위치를_주고_이어서_받을_수_있다() throws Exception{
        Post post = savePost();
        for(int i = 1; i <= 21; i++){
            saveComment(post , "댓글 " + i);
        }

        DocumentContext firstPage = json(commentsRequest(post));
        List<Long> firstIds = ids(firstPage , "$.comments[*].id");
        assertThat(firstIds).hasSize(20);
        assertThat(number(firstPage , "$.totalCount")).isEqualTo(21);
        // 다음에 이어서 받을 위치 = 이번 쪽의 마지막(20번째) 댓글 번호
        assertThat(number(firstPage , "$.nextCursor")).isEqualTo(firstIds.get(19));

        DocumentContext secondPage = json(commentsRequest(post).param("cursor" , String.valueOf(firstIds.get(19))));
        List<String> contents = secondPage.read("$.comments[*].content");
        assertThat(contents).containsExactly("댓글 21");
        assertThat(number(secondPage , "$.nextCursor")).isNull();
        assertThat(number(secondPage , "$.totalCount")).isEqualTo(21);
    }

    @Test
    void 지운_댓글은_답글이_남아_있을_때만_안내_글로_자리를_지킨다() throws Exception{
        Post post = savePost();
        Comment byAuthor = saveComment(post , "작성자가 지울 댓글");
        Comment leftReply = saveReply(post , byAuthor , "남은 답글 1");
        Comment byAdmin = saveComment(post , "운영자가 지울 댓글");
        saveReply(post , byAdmin , "남은 답글 2");
        Comment alone = saveComment(post , "답글 없이 지울 댓글");
        Comment alive = saveComment(post , "살아 있는 댓글");
        Comment deletedReply = saveReply(post , alive , "지울 답글");

        byAuthor.deleteByAuthor();
        byAdmin.deleteByAdmin();
        alone.deleteByAuthor();
        deletedReply.deleteByAuthor();
        commentRepository.saveAllAndFlush(List.of(byAuthor , byAdmin , alone , deletedReply));

        DocumentContext page = json(commentsRequest(post));

        // 답글 없이 지운 댓글은 빠지고, 답글이 남은 댓글은 자리를 지킨다
        assertThat(ids(page , "$.comments[*].id")).containsExactly(byAuthor.getId() , byAdmin.getId() , alive.getId());
        Map<String,Object> authorDeleted = page.read("$.comments[0]");
        assertThat(authorDeleted).containsEntry("deletedMessage" , "작성자에 의해 삭제된 댓글입니다.")
                .containsEntry("nickname" , null).containsEntry("content" , null).containsEntry("createdAt" , null);
        assertThat(ids(page , "$.comments[0].replies[*].id")).containsExactly(leftReply.getId());
        assertThat(page.read("$.comments[1].deletedMessage" , String.class)).isEqualTo("관리자에 의해 삭제된 댓글입니다.");
        // 지운 답글은 보내지 않는다
        assertThat(list(page , "$.comments[2].replies")).isEmpty();
        // 살아 있는 것만 센다: 남은 답글 2개와 살아 있는 댓글 1개
        assertThat(number(page , "$.totalCount")).isEqualTo(3);
    }

    @Test
    void 웹_상세의_댓글_칸과_쪽마다_같은_댓글을_같은_순서로_준다() throws Exception{
        Post post = savePost();
        for(int i = 1; i <= 25; i++){
            Comment comment = commentRepository.save(new Comment(post.getId() , "닉네임" + i , "hash" , "댓글 " + i));
            if(i % 5 == 0){
                commentRepository.save(new Comment(post.getId() , comment.getId() , "답글러" + i , "hash" , "답글 " + i));
            }
            // 2와 22: 답글이 남은 채 작성자와 운영자가 지운 댓글 (안내 글로 자리를 지킨다), 4: 답글 없이 지운 댓글 (빠진다)
            if(i == 2 || i == 22){
                commentRepository.save(new Comment(post.getId() , comment.getId() , "남은답글러" + i , "hash" , "지운 댓글에 남은 답글 " + i));
            }
            if(i == 2 || i == 4){
                comment.deleteByAuthor();
                commentRepository.saveAndFlush(comment);
            }
            if(i == 22){
                comment.deleteByAdmin();
                commentRepository.saveAndFlush(comment);
            }
        }

        // 웹의 "댓글 더 보기"(commentCursor)와 앱의 cursor로 끝까지 넘기며 쪽마다 견준다
        Long cursor = null;
        int pages = 0;
        do{
            MockHttpServletRequestBuilder webRequest = get("/posts/" + post.getId());
            MockHttpServletRequestBuilder appRequest = commentsRequest(post);
            if(cursor != null){
                webRequest.param("commentCursor" , String.valueOf(cursor));
                appRequest.param("cursor" , String.valueOf(cursor));
            }
            CommentPage web = (CommentPage) mockMvc.perform(webRequest).andExpect(status().isOk()).andReturn()
                    .getModelAndView().getModel().get("comments");
            DocumentContext app = json(appRequest);
            List<CommentView> webReplies = web.comments().stream().flatMap(view -> view.replies().stream()).toList();

            assertThat(ids(app , "$.comments[*].id")).isEqualTo(web.comments().stream().map(CommentView::id).toList());
            assertThat(texts(app , "$.comments[*].nickname")).isEqualTo(web.comments().stream().map(CommentView::nickname).toList());
            assertThat(texts(app , "$.comments[*].content")).isEqualTo(web.comments().stream().map(CommentView::content).toList());
            assertThat(texts(app , "$.comments[*].deletedMessage"))
                    .isEqualTo(web.comments().stream().map(CommentView::deletedMessage).toList());
            assertThat(ids(app , "$.comments[*].replies[*].id")).isEqualTo(webReplies.stream().map(CommentView::id).toList());
            assertThat(texts(app , "$.comments[*].replies[*].nickname"))
                    .isEqualTo(webReplies.stream().map(CommentView::nickname).toList());
            assertThat(texts(app , "$.comments[*].replies[*].content"))
                    .isEqualTo(webReplies.stream().map(CommentView::content).toList());
            assertThat(number(app , "$.nextCursor")).isEqualTo(web.nextCursor());
            assertThat(number(app , "$.totalCount")).isEqualTo(web.totalCount());

            cursor = web.nextCursor();
            pages++;
        }while(cursor != null);

        // 25개 가운데 답글 없이 지운 4가 빠져 24개: 첫 쪽 20개, 둘째 쪽 4개 (운영자가 지운 22는 둘째 쪽에 있다)
        assertThat(pages).isEqualTo(2);
    }

    @Test
    void 댓글이_없으면_빈_목록과_0을_준다() throws Exception{
        Post post = savePost();

        DocumentContext page = json(commentsRequest(post));

        assertThat(list(page , "$.comments")).isEmpty();
        assertThat(number(page , "$.nextCursor")).isNull();
        assertThat(number(page , "$.totalCount")).isZero();
    }

    @Test
    void 없는_글이나_작성자나_운영자가_지운_글은_404_POST_NOT_FOUND다() throws Exception{
        mockMvc.perform(get("/api/posts/999999999/comments"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));

        Post deletedByAuthor = savePost();
        saveComment(deletedByAuthor , "지운 글의 댓글");
        deletedByAuthor.deleteByAuthor();
        Post deletedByAdmin = savePost();
        saveComment(deletedByAdmin , "운영자가 지운 글의 댓글");
        deletedByAdmin.deleteByAdmin();
        postRepository.saveAllAndFlush(List.of(deletedByAuthor , deletedByAdmin));

        mockMvc.perform(commentsRequest(deletedByAuthor))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        mockMvc.perform(commentsRequest(deletedByAdmin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
    }

    @Test
    void cursor가_숫자가_아니면_400_INVALID_REQUEST다() throws Exception{
        Post post = savePost();

        mockMvc.perform(commentsRequest(post).param("cursor" , "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    private MockHttpServletRequestBuilder commentsRequest(Post post){
        return get("/api/posts/" + post.getId() + "/comments");
    }

    private DocumentContext json(MockHttpServletRequestBuilder request) throws Exception{
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.parse(body);
    }

    // JSON의 작은 수는 Integer로 읽혀서 저장한 번호(Long)와 바로 비교할 수 없다. Long으로 바꿔 비교한다
    private List<Long> ids(DocumentContext page , String path){
        List<Number> numbers = page.read(path);
        return numbers.stream().map(Number::longValue).toList();
    }

    private List<Object> list(DocumentContext page , String path){
        return page.read(path);
    }

    // 글자 칸들 (지운 댓글의 닉네임과 내용처럼 null도 그대로 담긴다)
    private List<String> texts(DocumentContext page , String path){
        return page.read(path);
    }

    private Long number(DocumentContext page , String path){
        Number value = page.read(path);
        return (value == null) ? null : value.longValue();
    }

    // UTC의 ISO-8601, 초까지 (AppPostDetail의 createdAt과 같은 모양)
    private static void assertUtcSeconds(String text , Instant saved){
        assertThat(text).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
        assertThat(Instant.parse(text)).isCloseTo(saved , within(1 , ChronoUnit.SECONDS));
    }

    private Post savePost(){
        return postRepository.save(new Post("테스터" , "hash" , null , "test.jpg" , "test-thumb.jpg" , null));
    }

    private Comment saveComment(Post post , String content){
        return commentRepository.save(new Comment(post.getId() , "댓글러" , "hash" , content));
    }

    private Comment saveReply(Post post , Comment parent , String content){
        return commentRepository.save(new Comment(post.getId() , parent.getId() , "답글러" , "hash" , content));
    }
}
