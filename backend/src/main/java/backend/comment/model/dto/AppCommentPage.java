package backend.comment.model.dto;

import java.util.List;

// 앱의 댓글 한 쪽 (GET /api/posts/{id}/comments?cursor=N, JM-128, 기획서 19.2). 웹 상세의 댓글 칸(CommentPage)과 같은 값이다
// comments: 이 쪽의 댓글 (오래된 순, 20개까지). 답글은 댓글마다 replies 안에 있다
//   지운 댓글은 답글이 남아 있을 때만 안내 글(deletedMessage)로 자리를 지킨다 (웹과 같다)
// nextCursor: 다음 쪽을 받을 때 cursor로 보낼 값 (이 쪽 마지막 댓글의 번호). 더 없으면 null이고, 앱은 "댓글 더 보기"를 감춘다
// totalCount: 이 글의 살아 있는 댓글 수 (답글 포함, 웹의 "댓글 N개"와 같다)
public record AppCommentPage(List<AppComment> comments , Long nextCursor , long totalCount) {
}
