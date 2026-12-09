package backend.post.model.dto;

// 앱의 글 삭제에서 보내는 값 (POST /api/posts/{id}/delete, JM-135)
// 예: {"password":"1234"}
// 웹 상세의 "글 삭제" 칸(비밀번호 하나)과 같다. 로그인하지 않았는데 칸이 아예 없으면 400 INVALID_REQUEST (PostEditApiController)
// 앱에 로그인한 회원의 자기 글은 비밀번호를 보지 않아서 {}만 보내도 된다 (JM-136)
// 길이는 보지 않고 맞는지만 본다 (웹의 삭제와 같다). 빈 비밀번호와 다른 길이는 늘 틀린 비밀번호(403 INVALID_PASSWORD)다 (앱의 댓글 지우기와 같다)
public record AppPostDeleteForm(String password) {
}
