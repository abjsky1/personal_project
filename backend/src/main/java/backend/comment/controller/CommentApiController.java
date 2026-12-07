package backend.comment.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import backend.comment.model.dto.AppCommentPage;
import backend.comment.service.CommentService;
import lombok.RequiredArgsConstructor;

// 앱의 댓글 API (JM-128, 기획서 19.2). 웹 상세의 댓글과 같은 댓글을 같은 순서, 같은 쪽 크기로 JSON으로 준다
// 이번 조각은 보기만 한다. 댓글 달기, 답글, 지우기는 다음 조각이다
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler. 예: 없는 글은 404 POST_NOT_FOUND, 숫자가 아닌 cursor는 400 INVALID_REQUEST)
@RestController
@RequiredArgsConstructor
public class CommentApiController {

    private final CommentService commentService;

    // 한 글의 댓글 한 쪽. cursor가 없으면 처음부터, 있으면 그 번호 다음 댓글부터 (앞 쪽의 nextCursor를 그대로 보낸다)
    @GetMapping("/api/posts/{id}/comments")
    public AppCommentPage comments(@PathVariable Long id , @RequestParam(required = false) Long cursor){
        return commentService.getAppComments(id , cursor);
    }
}
