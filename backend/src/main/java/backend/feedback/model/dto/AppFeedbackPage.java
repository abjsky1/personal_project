package backend.feedback.model.dto;

import java.util.List;

// 앱의 피드백 목록 한 쪽 (GET /api/feedbacks?page=N, JM-134, 기획서 19.2)
// feedbacks: 이 쪽의 글 (웹 목록과 같은 글, 같은 순서, 20개까지. 지운 글의 자리 포함). 마지막 쪽 뒤의 번호면 빈 목록이다
//   → 앱은 빈 목록을 보고 그만 받는다
// page: 이 쪽의 번호 (1부터), totalPages: 전체 쪽 수 (글이 하나도 없으면 0)
public record AppFeedbackPage(List<AppFeedbackSummary> feedbacks , int page , int totalPages) {
}
