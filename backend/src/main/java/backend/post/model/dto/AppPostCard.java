package backend.post.model.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import backend.analysis.model.entity.AnalysisStatus;
import backend.analysis.model.entity.FoodAnalysis;
import backend.post.model.entity.Post;

// 앱의 피드 카드 하나 (JM-90, 기획서 19.2). 웹 피드 카드(PostSummary)와 같은 기준의 값을 JSON으로 보낸다
// thumbnailPath: 썸네일의 경로 (/images/파일이름). 앱이 자기가 부른 서버 주소를 앞에 붙인다.
//   앱은 휴대폰 화면(한 줄에 세 장)이라 작은 썸네일(400, JM-102)을 보낸다. 아직 만들지 않은 예전 글은 600을 보낸다
//   사진을 가린 글(JM-80)은 null이고 photoHeld가 true다 → 앱은 사진 대신 "관리자가 사진을 검토 중입니다"를 보여 준다
// analysisStatus, totalKcal: 분석 상태와 보여 줄 칼로리 (확정했으면 확정한 값, 아니면 AI의 첫 답). 분석 기록이 없는 옛날 글은 둘 다 null
// likeCount, commentCount, viewCount: 카드 둘째 줄의 좋아요 수, 댓글 수, 조회수 (JM-124). 웹 카드와 같은 값이다.
//   조회수는 웹 조회수다 (앱 상세의 viewCount와 같은 값. 앱에서 연 횟수는 app_post_views에 따로 센다, 기획서 19.3)
// createdAt: 올린 시각. JSON에는 UTC의 ISO-8601 글자로 나간다 (예: 2026-11-28T08:24:58Z). 앱이 휴대폰의 시간대로 바꿔 보여 준다.
//   화면에는 분까지만 보이므로 초 아래는 버린다
// mealLabel: 끼니 이름 ("저녁", JM-140). 웹 카드의 끼니 표시와 같은 값이라 회원의 글에만 있고, 비회원의 글은 null이다 (끼니는 공개 값)
// privatePost: 나만 보기 글인지 (JM-140). 피드와 검색에는 나만 보기 글이 없어서 내 글(GET /api/me/posts)에서만 true가 온다
// photoCount: 글의 사진 수 (JM-152, 한 글에 4장까지, 예전 글은 모두 1). 웹 피드 카드의 photoCount와 같은 값이다.
//   앱은 2장 이상이면 카드 사진 위에 여러 장 그림을 얹는다 (사진을 가린 글은 그리지 않는다, 웹과 같다)
public record AppPostCard(
        Long id ,
        String nickname ,
        String thumbnailPath ,
        boolean photoHeld ,
        AnalysisStatus analysisStatus ,
        BigDecimal totalKcal ,
        int likeCount ,
        long commentCount ,
        int viewCount ,
        Instant createdAt ,
        String mealLabel ,
        boolean privatePost ,
        int photoCount) {

    // analysis: 그 글의 분석 기록 (없으면 null), commentCount: 그 글의 댓글 수 (웹 피드처럼 한 쪽의 글을 한 번에 센 값)
    // photoCount: 그 글의 사진 수 (첫 장 하나에 둘째 장부터의 수를 더한 값, 이것도 한 쪽의 글을 한 번에 읽어 센다)
    public static AppPostCard from(Post post , FoodAnalysis analysis , long commentCount , int photoCount){
        AnalysisStatus status = analysis == null ? null : analysis.getStatus();
        boolean photoHeld = post.isPhotoHeld(status);
        return new AppPostCard(
                post.getId() ,
                post.getNickname() ,
                photoHeld ? null : "/images/" + (post.getSmallThumbnailKey() == null ? post.getThumbnailKey() : post.getSmallThumbnailKey()) ,
                photoHeld ,
                status ,
                analysis == null ? null : analysis.getShownTotalKcal() ,
                post.getLikeCount() ,
                commentCount ,
                post.getViewCount() ,
                post.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) ,
                post.getMeal() == null ? null : post.getMeal().getLabel() ,
                post.isPrivate() ,
                photoCount);
    }
}
