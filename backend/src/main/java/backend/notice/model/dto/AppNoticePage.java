package backend.notice.model.dto;

import java.util.List;

// 앱의 공지 목록 한 쪽 (GET /api/notices?page=N, JM-134, 기획서 19.2)
// notices: 이 쪽의 줄 (웹 목록과 같은 줄, 같은 순서, 20줄까지). 마지막 쪽 뒤의 번호면 빈 목록이다 → 앱은 빈 목록을 보고 그만 받는다
// page: 이 쪽의 번호 (1부터), totalPages: 전체 쪽 수 (공지가 하나도 없으면 0)
public record AppNoticePage(List<AppNoticeSummary> notices , int page , int totalPages) {
}
