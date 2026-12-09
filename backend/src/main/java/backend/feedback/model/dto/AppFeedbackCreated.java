package backend.feedback.model.dto;

// 앱의 피드백 남기기(POST /api/feedbacks)가 201과 함께 주는 값: 남긴 피드백의 번호 (JM-134)
// 예: {"id":17}. 앱은 이 번호로 피드백 상세(/api/feedbacks/{id})를 연다
public record AppFeedbackCreated(Long id) {
}
