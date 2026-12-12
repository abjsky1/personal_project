package backend.comment.model.dto;

// 앱의 댓글 지우기에서 보내는 값 (POST /api/posts/{id}/comments/{commentId}/delete, JM-129)
// 예: {"password":"1234"}
// 웹의 삭제 칸(비밀번호 하나)과 같다. 로그인하지 않았는데 칸이 아예 없으면 400 INVALID_REQUEST (CommentApiController)
// 앱에 로그인한 회원의 자기 댓글은 비밀번호를 보지 않아서 {}만 보내도 된다 (JM-142, 앱의 글 삭제와 같다)
// 길이는 보지 않고 맞는지만 본다 (웹의 삭제와 같다). 단 때의 비밀번호가 4~20자라서 다른 길이는 늘 틀린 비밀번호(403)다
public record AppCommentDeleteForm(String password) {
}
