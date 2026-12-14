package backend.post.model.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import backend.analysis.model.entity.AnalysisStatus;
import backend.analysis.model.entity.FoodAnalysis;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;

// 목록 화면에 글 하나를 보여 줄 때 필요한 값만 담는 객체 (DTO)
// 엔티티(Post)를 화면에 그대로 넘기지 않는 이유: 비밀번호 해시처럼 화면에 나가면 안 되는 값이 실수로 노출될 수 있다.
//
// record: 값을 담기만 하는 클래스를 짧게 만드는 문법. JSP에서는 ${post.nickname}처럼 꺼내 쓴다.
// imageUrl: 상세 화면용 큰 사진 / thumbnailUrl: 목록용 정사각형 썸네일 (600)
// smallThumbnailUrl: 목록용 작은 썸네일 (400, JM-102). 아직 만들지 않은 예전 글은 null이고, 화면은 thumbnailUrl만 쓴다
// createdAt: 상세 화면의 "11월 11일 18:43" / createdDate: 목록 카드의 "2026.11.11" / createdShort: 휴대폰 카드의 짧은 날짜 (아래 shortWhen)
// analysisStatus, totalKcal: 목록 카드에 보여 줄 분석 상태와 칼로리. 분석 기록이 없으면 null
// commentCount: 목록 카드의 댓글 수 (상세 화면은 댓글 목록 쪽에서 따로 세므로 0으로 둔다)
// likeCount, viewCount: 좋아요 수와 조회수 (JM-59, JM-72)
// photoHeld: 사진을 가리고 "관리자가 사진을 검토 중입니다"를 보여 줄 글인지 (JM-80, Post.isPhotoHeld).
//   true면 피드와 글 화면은 사진 주소를 쓰지 않는다. 관리자 화면만 사진을 보여 준다
// memberId: 회원의 글이면 그 회원의 번호, 비회원의 글이면 null (JM-115). 글쓴 회원인지 Controller가 견준다. 화면에 적지 않는다
// privatePost: 나만 보기 글인지 (JM-115). 내 글 격자와 관리자 화면에 "나만 보기"로 보인다
// passwordPost: 글 비밀번호로 고치고 지우는 글인지 (비회원의 글, JM-115). 회원의 글과, 탈퇴로 회원 번호가 비워진 글은 false라 비밀번호 칸을 보이지 않는다
// meal: 끼니 (JM-51, 공개). 피드 카드와 글 화면에 작게 보인다. 비회원의 글은 null
// eatenOn: 먹은 날 (JM-51). 글쓴 회원만 본다: 글 화면의 끼니와 날짜 고치기 칸에만 쓴다 (남에게 보이는 화면에 적지 않는다)
// photoUrls: 글의 사진 모두의 큰 사진 주소, 올린 차례대로 (JM-56, 한 글에 4장까지). 첫 장은 imageUrl과 같다.
//   글 화면은 여러 장이면 넘겨 보기로 보여 주고, 피드 카드는 장수(photoCount)만 작게 적는다. 사진이 한 장인 글(예전 글 모두)은 한 장짜리 목록
public record PostSummary(
        Long id ,
        String nickname ,
        String memo ,
        String imageUrl ,
        String thumbnailUrl ,
        String smallThumbnailUrl ,
        String createdAt ,
        String createdDate ,
        String createdShort ,
        AnalysisStatus analysisStatus ,
        BigDecimal totalKcal ,
        long commentCount ,
        int likeCount ,
        int viewCount ,
        boolean photoHeld ,
        Long memberId ,
        boolean privatePost ,
        boolean passwordPost ,
        Meal meal ,
        LocalDate eatenOn ,
        List<String> photoUrls) {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    // 작성 시각을 한국 시간으로 바꿔 "10월 29일 14:05" 모양으로 보여 준다. (상세 화면)
    // 관리자 보관함의 지운 시각(ArchivedPost, JM-132)도 같은 모양이라 같은 패키지에서 함께 쓴다 (private을 뺐다)
    static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("M월 d일 HH:mm").withZone(KOREA);
    // 목록 카드의 날짜 (JM-72): 연도까지 넣은 "2026.11.11". 공지 목록의 날짜와 같은 모양이다.
    // "2026년 11월 11일"은 카드에 넣기에 길어서 점으로 줄였다. 해가 바뀌어도 어느 해 글인지 알 수 있다 (운영자 요청)
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(KOREA);
    private static final DateTimeFormatter THIS_YEAR_FORMAT = DateTimeFormatter.ofPattern("MM.dd").withZone(KOREA);
    private static final DateTimeFormatter OLDER_FORMAT = DateTimeFormatter.ofPattern("yy.MM.dd").withZone(KOREA);

    // Post 엔티티를 화면용 PostSummary로 바꾼다. analysis: 그 글의 분석 기록 (없으면 null), commentCount: 댓글 수
    // 둘째 장부터의 사진을 읽지 않는 곳(관리자 보관함)은 첫 장만 넣는다
    public static PostSummary from(Post post , FoodAnalysis analysis , long commentCount){
        return from(post , analysis , commentCount , List.of());
    }

    // extraImageKeys: 둘째 장부터의 사진 이름, 차례대로 (JM-56, PostPhoto). 한 장인 글이면 빈 목록
    public static PostSummary from(Post post , FoodAnalysis analysis , long commentCount , List<String> extraImageKeys){
        List<String> photoUrls = new ArrayList<>();
        photoUrls.add("/images/" + post.getImageKey());
        for(String extraImageKey : extraImageKeys){
            photoUrls.add("/images/" + extraImageKey);
        }
        return new PostSummary(
                post.getId() ,
                post.getNickname() ,
                post.getMemo() ,
                // 사진 주소: /images/파일이름 → ImageController가 저장소(폴더 또는 S3)에서 꺼내 보내 준다.
                "/images/" + post.getImageKey() ,
                "/images/" + post.getThumbnailKey() ,
                post.getSmallThumbnailKey() == null ? null : "/images/" + post.getSmallThumbnailKey() ,
                TIME_FORMAT.format(post.getCreatedAt()) ,
                DATE_FORMAT.format(post.getCreatedAt()) ,
                shortWhen(post.getCreatedAt() , LocalDate.now(KOREA)) ,
                analysis == null ? null : analysis.getStatus() ,
                // 사용자가 고쳐서 확정했으면 확정한 값, 아니면 AI의 첫 답 (JM-74)
                analysis == null ? null : analysis.getShownTotalKcal() ,
                commentCount ,
                post.getLikeCount() ,
                post.getViewCount() ,
                post.isPhotoHeld(analysis == null ? null : analysis.getStatus()) ,
                post.getMemberId() ,
                post.isPrivate() ,
                post.hasPassword() ,
                post.getMeal() ,
                post.getEatenOn() ,
                List.copyOf(photoUrls));
    }

    // 사진 수 (JSP에서 ${post.photoCount}). 피드 카드의 "+2" 같은 표시와 글 화면의 "1 / 3"에 쓴다
    public int photoCount(){
        return photoUrls.size();
    }

    // 회원의 글인지 (JSP에서 ${post.memberPost}). 이름을 record의 칸처럼 짓는다: JSP는 record에서 isXxx()를 찾지 않는다
    public boolean memberPost(){
        return memberId != null;
    }

    // 이 회원이 쓴 글인지 (memberId: 보는 사람, 로그인하지 않았으면 null)
    public boolean isOwnedBy(Long viewerId){
        return memberId != null && memberId.equals(viewerId);
    }

    // 휴대폰 카드처럼 좁은 자리에 넣는 짧은 날짜 (JM-72): "2026.11.11"이 들어가지 않는 자리에 쓴다.
    // 올해 글은 "11.02", 지난해까지의 글은 연도 두 자리를 붙여 "25.12.31". today: 한국 날짜 기준의 오늘
    // 월과 일은 두 자리로 맞춘다: "11.2"는 소수처럼 읽힌다
    static String shortWhen(Instant createdAt , LocalDate today){
        LocalDate day = createdAt.atZone(KOREA).toLocalDate();
        return (day.getYear() == today.getYear() ? THIS_YEAR_FORMAT : OLDER_FORMAT).format(createdAt);
    }
}
