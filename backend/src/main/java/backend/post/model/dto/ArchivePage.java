package backend.post.model.dto;

import java.util.List;

import backend.common.web.PageNav;

// 관리자 보관함(JM-132) 한 쪽: 지운 글 목록 + 쪽 번호 줄 재료(FeedPage와 같은 PageNav) + 보관함에 든 글 수 전체
public record ArchivePage(List<ArchivedPost> posts , PageNav nav , long total) {
}
