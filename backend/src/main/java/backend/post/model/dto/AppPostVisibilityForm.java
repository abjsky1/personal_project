package backend.post.model.dto;

// 앱의 공개 바꾸기에서 보내는 값 (POST /api/posts/{id}/visibility, JM-143)
// 예: {"visibility":"PRIVATE"} (나만 보기로), {"visibility":"PUBLIC"} (모두에게 공개로)
// 웹 글 화면의 "공개 바꾸기" 단추가 보내는 칸과 같다. 칸이 없거나 PUBLIC과 PRIVATE가 아니면 400 INVALID_REQUEST (PostEditApiController)
// 보낸 글자 그대로 받는다 (AppPostMealForm과 같다): enum으로 받으면 숫자 1이나 "1"도 그 차례의 값(PRIVATE)으로 읽혀
// 웹의 같은 칸(틀린 값이면 400)과 달랐다 (JM-143 PR 전 검토). 맞는지는 PostVisibility.parse가 이름을 그대로 견주어 본다
public record AppPostVisibilityForm(String visibility) {
}
