package backend.post.model.dto;

import backend.analysis.model.entity.FoodAnalysis;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;

import java.util.List;

// 관리자 보관함(JM-132)의 글 하나: 목록 줄의 값(PostSummary)에 누가, 언제 지웠는지를 더한다.
// summary: 관리자 글 목록과 같은 값 (사진 주소, 닉네임, 메모, AI 결과, 숫자). 화면은 사진을 관리자 주소(/admin/images/)로 연다
// byAdmin: 운영자가 지운 글이면 true, 작성자가 지운 글이면 false. 되돌리기는 운영자가 지운 글만 된다
// restorable: 되돌리기 단추를 둘지. 운영자가 지운 글 가운데 주인이 탈퇴한 나만 보기 글은 빼다 (PostService.restoreByAdmin과 같은 조건)
// deletedAt: 지운 시각 "12월 8일 14:05" (한국 시간). 지운 시각이 비어 있는 글이면 null
public record ArchivedPost(PostSummary summary , boolean byAdmin , boolean restorable , String deletedAt) {

    // analysis: 그 글의 분석 기록 (없으면 null), commentCount: 지우지 않은 댓글 수
    // extraImageKeys: 둘째 장부터의 사진 이름 (JM-56). 보관함에서도 모든 장을 보고 되돌리거나 완전 삭제한다
    public static ArchivedPost from(Post post , FoodAnalysis analysis , long commentCount , List<String> extraImageKeys){
        boolean byAdmin = post.getStatus() == PostStatus.DELETED_BY_ADMIN;
        return new ArchivedPost(
                PostSummary.from(post , analysis , commentCount , extraImageKeys) ,
                byAdmin ,
                byAdmin && !post.isPrivateWithoutOwner() ,
                post.getDeletedAt() == null ? null : PostSummary.TIME_FORMAT.format(post.getDeletedAt()));
    }
}
