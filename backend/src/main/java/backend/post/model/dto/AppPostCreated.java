package backend.post.model.dto;

// 앱의 글 올리기(POST /api/posts)가 201과 함께 주는 값: 올린 글의 번호 (JM-130)
// 예: {"id":312}. 앱은 이 번호로 글 상세(/api/posts/{id})를 열고, 분석이 끝났는지 묻는다 (/api/posts/{id}/analysis)
public record AppPostCreated(Long id) {
}
