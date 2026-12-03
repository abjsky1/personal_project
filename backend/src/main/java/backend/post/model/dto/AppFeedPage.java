package backend.post.model.dto;

import java.util.List;

// 앱의 피드 한 쪽 (GET /api/posts?page=N, JM-90, 기획서 19.2)
// posts: 이 쪽의 글 (웹 피드와 같은 글, 같은 순서). 마지막 쪽 뒤의 번호면 빈 목록이다 → 앱은 빈 목록을 보고 그만 받는다
// page: 이 쪽의 번호 (1부터), totalPages: 전체 쪽 수 (글이 하나도 없으면 0)
// 검색어와 필터를 주면 검색 결과의 한 쪽이다 (JM-123). 웹의 검색, 필터와 같은 글을 같은 순서로 준다
// total: 조건에 맞는 글의 수 (앱의 결과 줄 "검색 결과 N개"). 조건이 없으면 피드의 글 수다
public record AppFeedPage(List<AppPostCard> posts , int page , int totalPages , long total) {
}
