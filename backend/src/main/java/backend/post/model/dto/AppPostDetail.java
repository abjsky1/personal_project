package backend.post.model.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import backend.analysis.model.dto.FoodAnalysisView;
import backend.analysis.model.dto.FoodAnalysisView.ConfirmRow;
import backend.analysis.model.dto.FoodAnalysisView.FoodRow;
import backend.analysis.model.dto.FoodAnalysisView.Totals;
import backend.analysis.model.entity.AnalysisStatus;
import backend.analysis.model.entity.ConfirmMode;
import backend.post.model.entity.Post;

// 앱의 글 상세 (GET /api/posts/{id}, JM-90, 기획서 19.2). 웹 상세 화면에 보이는 값 가운데 앱의 첫 조각이 쓰는 것을 JSON으로 보낸다
// imagePath: 큰 사진의 경로 (/images/파일이름). 사진을 가린 글(JM-80)은 null이고 photoHeld가 true다
// imagePaths: 글의 사진 모두의 큰 사진 경로, 올린 차례대로 (JM-56, 한 글에 4장까지). 첫 칸은 imagePath와 같다. 사진을 가린 글은 빈 목록이다.
//   앱과 웹의 글 화면은 이 목록으로 넘겨 본다 (앱은 JM-152). 이 칸이 없는 옛 서버면 앱은 imagePath 한 장을 그린다
// createdAt: 올린 시각 (AppPostCard와 같다: UTC의 ISO-8601, 초까지)
// viewCount: 웹 조회수 (JM-72). 앱에서 연 것은 여기에 더하지 않고 따로 센다 (app_post_views, 기획서 19.3)
// likeCount: 좋아요 수 (JM-59, 웹 상세의 "좋아요 N"과 같은 값). 앱 상세의 좋아요 단추에 보인다 (JM-127). 누르는 것은 웹과 같은 POST /api/posts/{id}/like
// passwordPost: 글 비밀번호로 고치고 지우는 글인지 (비회원의 글, 웹의 PostSummary.passwordPost와 같은 값, JM-135).
//   앱은 이 글에만 메모 수정, 글 삭제, 칼로리 확정 칸을 보인다 (PostEditApiController). 회원의 글과 탈퇴로 회원 번호가 비워진 글은 false다
//   (회원의 글은 웹에서 로그인해 고치고, 비워진 글은 누구도 고칠 수 없다. 웹 상세도 이 글들에는 비밀번호 칸을 보이지 않는다)
// mine: 앱에 로그인한 회원이 보는 자기 글인지 (JM-136. 앱이 머리글 Authorization: Bearer로 로그인 값을 실었을 때만 true).
//   앱은 이 글에 메모 수정, 글 삭제, 칼로리 확정 칸을 비밀번호 칸 없이 보인다 (웹 상세에서 로그인한 글쓴이가 보는 것과 같다)
// mealLabel: 끼니 이름 ("저녁", JM-140). 회원의 글에만 있고 비회원의 글은 null이다 (웹 상세의 닉네임 줄에 있는 끼니와 같은 값)
// privatePost: 나만 보기 글인지 (JM-140). 글쓴 회원에게만 오는 값이다 (남에게는 404). 웹 상세처럼 앱도 이 글에는 좋아요와 댓글을 두지 않는다
//   (서버도 나만 보기 글의 좋아요, 댓글, 앱 조회 기록에 404로 답한다)
// meal, eatenOn: 끼니의 이름표("LUNCH")와 먹은 날("2026-12-09") (JM-143). 앱의 "끼니와 날짜" 칸이 처음에 골라 둘 값이다.
//   글쓴 회원(mine)에게만 온다. 남과 비회원의 글에는 null이다 (먹은 날은 내 기록에만 쓰는 값이다. 웹도 이 칸은 글쓴 회원에게만 그린다)
//   끼니를 채우기 전의 예전 회원 글도 null이다 (웹처럼 아무것도 골라 두지 않는다)
// analysis: 분석 결과. 분석 기록이 없는 옛날 글은 null
// 보내지 않는 값 (기획서 19.2): 비밀번호 해시, 위치(글과 다른 표에 있다), 사진의 촬영 시각, 분석의 내부 값(모델, 토큰, 걸린 시간, 오류 내용)
public record AppPostDetail(
        Long id ,
        String nickname ,
        String memo ,
        String imagePath ,
        List<String> imagePaths ,
        boolean photoHeld ,
        Instant createdAt ,
        int viewCount ,
        int likeCount ,
        boolean passwordPost ,
        boolean mine ,
        String mealLabel ,
        boolean privatePost ,
        String meal ,
        String eatenOn ,
        Analysis analysis) {

    // 분석 결과: 웹 상세 화면과 같은 값이다 (FoodAnalysisService.getView)
    // status: 분석 상태
    // confirmMode: 올릴 때 고른 칼로리 확정 방식 (AUTO: AI가 바로 확정, USER: 내가 보고 확정, JM-74)
    //   웹은 USER 글에만 REAL 줄을 그리고, 아직 확정하지 않았으면 그 자리에 "확정 전"을 둔다. 앱도 이 값으로 같게 그린다
    // aiTotals: AI의 첫 답의 합계 (웹의 AI 줄). 분석이 끝난 글에만 있고, 그 밖에는 null
    // confirmedTotals: 확정한 합계 (웹의 REAL 줄). 확정하지 않았으면 null
    // foods: 음식 표의 줄. 음식마다 AI의 답(ai), 확정한 값(confirmed), 어떻게 했는지(change: NONE 확정 전, SAME AI와 같음,
    //   CHANGED 바꿈, REMOVED 이 음식 아님. REMOVED는 confirmed가 null)
    // confidenceLabel: AI가 얼마나 확신하는지 (높음, 보통, 낮음. 웹 화면과 같은 말이라 앱이 그대로 보여 준다)
    // comment: AI의 설명
    // confirmRows: 확정 칸의 줄 (JM-135, 웹 상세의 확정 칸과 같은 재료). 음식마다 몇 번째인지(index), 후보(options: value, name, kcalPer100g.
    //   value "0"이 AI의 첫 답), AI가 추정한 양(amountG). 앱은 이 목록이 있을 때만 확정 칸을 그린다.
    //   비어 있는 글: 확정한 글(확정은 한 번뿐), 후보가 없는 글("AI가 바로 확정"으로 올린 글, 옛날 글, 분석이 끝나지 않은 글),
    //   앱이 고칠 수 없는 글(passwordPost와 mine이 모두 false: 남의 회원 글, 비워진 글)
    // typedAllowed: 후보에 없는 음식의 이름을 직접 적을 수 있는지 (직접 적기는 AI를 한 번 더 부르므로 글마다 한 번뿐이다, 웹과 같다)
    public record Analysis(
            AnalysisStatus status ,
            ConfirmMode confirmMode ,
            Totals aiTotals ,
            Totals confirmedTotals ,
            List<FoodRow> foods ,
            String confidenceLabel ,
            String comment ,
            List<ConfirmRow> confirmRows ,
            boolean typedAllowed) {

        // editable: 앱이 고칠 수 있는 글인지 (비밀번호로 고치는 비회원의 글이거나, 로그인한 회원의 자기 글).
        // 아니면 확정 칸의 재료를 보내지 않는다 (웹도 그런 글에는 확정 칸을 그리지 않는다)
        static Analysis of(FoodAnalysisView view , boolean editable){
            // 분석이 끝나지 않은 글도 웹의 분석 결과에는 빈 합계(값이 모두 null)가 들어 있다. 앱에는 합계가 없다는 뜻으로 null을 보낸다
            Totals aiTotals = view.aiTotals() == null || view.aiTotals().kcal() == null ? null : view.aiTotals();
            // 확정 방식을 고르기 전(JM-74 전)에 올린 글은 AUTO로 본다 (웹과 같다: FoodAnalysisView.userMode)
            ConfirmMode confirmMode = view.userMode() ? ConfirmMode.USER : ConfirmMode.AUTO;
            List<ConfirmRow> confirmRows = editable ? view.confirmRows() : List.of();
            return new Analysis(view.status() , confirmMode , aiTotals , view.confirmedTotals() , view.rows() , view.confidenceLabel() ,
                    view.comment() , confirmRows , view.typedAllowed());
        }
    }

    // analysis: 그 글의 분석 결과 (FoodAnalysisService.getView, 기록이 없으면 null)
    // viewerId: 앱에 로그인해 보는 회원의 번호 (JM-136). 로그인하지 않았으면 null
    // extraImageKeys: 둘째 장부터의 사진 이름, 차례대로 (JM-56, PostPhoto). 한 장인 글이면 빈 목록
    public static AppPostDetail from(Post post , FoodAnalysisView analysis , Long viewerId , List<String> extraImageKeys){
        boolean photoHeld = post.isPhotoHeld(analysis == null ? null : analysis.status());
        boolean mine = post.isOwnedBy(viewerId);
        List<String> imagePaths = new ArrayList<>();
        if(!photoHeld){
            imagePaths.add("/images/" + post.getImageKey());
            for(String extraImageKey : extraImageKeys){
                imagePaths.add("/images/" + extraImageKey);
            }
        }
        return new AppPostDetail(
                post.getId() ,
                post.getNickname() ,
                post.getMemo() ,
                photoHeld ? null : "/images/" + post.getImageKey() ,
                List.copyOf(imagePaths) ,
                photoHeld ,
                post.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) ,
                post.getViewCount() ,
                post.getLikeCount() ,
                post.hasPassword() ,
                mine ,
                post.getMeal() == null ? null : post.getMeal().getLabel() ,
                post.isPrivate() ,
                mine && post.getMeal() != null ? post.getMeal().name() : null ,
                mine && post.getEatenOn() != null ? post.getEatenOn().toString() : null ,
                analysis == null ? null : Analysis.of(analysis , post.hasPassword() || mine));
    }
}
