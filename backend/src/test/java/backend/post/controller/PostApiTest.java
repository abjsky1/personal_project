package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.model.dto.ConfirmedItem;
import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalysisResult.FoodItem;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.entity.ConfirmMode;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.post.model.dto.FeedPage;
import backend.post.model.dto.PostSummary;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import backend.post.service.PostService;
import tools.jackson.databind.json.JsonMapper;

// 앱이 부르는 글 API를 실제로 불러 보는 테스트 (JM-90, 기획서 19.2, 19.3)
// 개발 DB에 글이 이미 있어도 되도록, 피드의 기대값은 웹 피드(PostService.getFeed)에서 가져온다.
// @Transactional: 테스트마다 DB에 넣은 글과 기록을 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PostApiTest {

    // 앱 이름표의 예 (기획서 19.3)
    private static final String IOS_DEBUG = "JjikmukApp/1.0.0+1 (IOS 27.2; DEBUG)";
    private static final String ANDROID_RELEASE = "JjikmukApp/1.2.0 (ANDROID 17; RELEASE)";
    // 사람의 브라우저. 웹 상세 화면이라면 조회수가 오르는 이름표다 (JM-72)
    private static final String BROWSER =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1";

    // AI가 본 음식 둘. AI의 합계는 325kcal, 탄수화물 70g, 단백질 6g, 지방 1.5g
    private static final FoodItem RICE = new FoodItem("공기밥" , 210 , 310 , 68 , 5 , 1);
    private static final FoodItem KIMCHI = new FoodItem("김치" , 50 , 15 , 2 , 1 , 0.5);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private PostService postService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 분석 결과를 JSON 글자로 바꿔 저장할 때 쓴다 (서버가 쓰는 것과 같은 변환기)
    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void 피드는_웹_피드와_같은_글을_같은_순서로_24개씩_준다() throws Exception{
        Post newest = null;
        for(int i = 0; i < 25; i++){
            newest = savePost();
        }
        Post deleted = savePost();
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);

        for(int page = 1; page <= 2; page++){
            FeedPage web = postService.getFeed(page);
            DocumentContext app = json(get("/api/posts").param("page" , String.valueOf(page)));
            assertThat(idsOf(app)).isEqualTo(web.posts().stream().map(PostSummary::id).toList());
            assertThat(app.read("$.page" , Integer.class)).isEqualTo(page);
            assertThat(app.read("$.totalPages" , Integer.class)).isEqualTo(web.nav().totalPages());
        }

        // 쪽 번호가 없으면 첫 쪽: 24개, 지운 글을 빼고 가장 최신 글이 맨 앞
        List<Long> first = idsOf(json(get("/api/posts")));
        assertThat(first).hasSize(24).doesNotContain(deleted.getId());
        assertThat(first.get(0)).isEqualTo(newest.getId());
    }

    @Test
    void 마지막_쪽_뒤의_번호는_빈_목록이고_0과_음수는_첫_쪽이다() throws Exception{
        savePost();
        int totalPages = postService.getFeed(1).nav().totalPages();

        // 웹처럼 마지막 쪽으로 보내지 않는다: 앱은 빈 목록을 보고 그만 받는다
        DocumentContext after = json(get("/api/posts").param("page" , String.valueOf(totalPages + 1)));
        assertThat(idsOf(after)).isEmpty();
        assertThat(after.read("$.page" , Integer.class)).isEqualTo(totalPages + 1);
        assertThat(after.read("$.totalPages" , Integer.class)).isEqualTo(totalPages);
        // 아주 큰 번호도 500 없이 빈 목록 (JM-107의 쪽 번호 규칙)
        assertThat(idsOf(json(get("/api/posts").param("page" , String.valueOf(Integer.MAX_VALUE))))).isEmpty();

        assertThat(json(get("/api/posts").param("page" , "0")).read("$.page" , Integer.class)).isEqualTo(1);
        assertThat(json(get("/api/posts").param("page" , "-3")).read("$.page" , Integer.class)).isEqualTo(1);
    }

    @Test
    void 쪽_번호가_숫자가_아니면_400_JSON이다() throws Exception{
        mockMvc.perform(get("/api/posts").param("page" , "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void 피드_카드는_썸네일_경로와_닉네임과_웹_카드와_같은_칼로리를_준다() throws Exception{
        Post done = doneWithFoods(ConfirmMode.AUTO);
        Post confirmed = doneWithFoods(ConfirmMode.USER);
        confirm(confirmed , List.of(ConfirmedItem.candidate(0 , RICE) , ConfirmedItem.removed("김치")));
        Post pending = savePost();
        foodAnalysisRepository.save(new FoodAnalysis(pending));
        // 분석 기록이 없는 옛날 글
        Post old = savePost();

        DocumentContext feed = json(get("/api/posts"));

        Map<String,Object> doneCard = cardOf(feed , done);
        // 보내는 값은 이것뿐이다 (비밀번호 해시, 위치, 촬영 시각은 없다)
        assertThat(doneCard).containsOnlyKeys("id" , "nickname" , "thumbnailPath" , "photoHeld" , "analysisStatus" , "totalKcal" ,
                "likeCount" , "commentCount" , "viewCount" , "createdAt" , "mealLabel" , "privatePost" , "photoCount");
        assertThat(doneCard).containsEntry("nickname" , "앱시험")
                .containsEntry("thumbnailPath" , "/images/" + done.getThumbnailKey())
                .containsEntry("photoHeld" , false)
                .containsEntry("analysisStatus" , "DONE")
                // 비회원의 글에는 끼니가 없고, 피드에는 나만 보기 글이 없다 (JM-140)
                .containsEntry("mealLabel" , null)
                .containsEntry("privatePost" , false)
                // 사진이 한 장인 글 (JM-152. 여러 장은 MultiPhotoTest)
                .containsEntry("photoCount" , 1);
        assertThat(decimal(doneCard.get("totalKcal"))).isEqualByComparingTo("325");
        assertUtcSeconds((String) doneCard.get("createdAt") , done.getCreatedAt());

        // 확정한 글은 확정한 칼로리 (웹 카드와 같은 기준, JM-74)
        assertThat(decimal(cardOf(feed , confirmed).get("totalKcal"))).isEqualByComparingTo("310");
        assertThat(cardOf(feed , pending)).containsEntry("analysisStatus" , "PENDING").containsEntry("totalKcal" , null);
        assertThat(cardOf(feed , old)).containsEntry("analysisStatus" , null).containsEntry("totalKcal" , null);
    }

    // 카드 둘째 줄의 숫자 (JM-124): 좋아요, 댓글, 조회수는 같은 글의 웹 카드와 같다.
    // 댓글 수는 웹처럼 답글도 세고 지운 댓글은 세지 않는다. 숫자가 없는 글은 0이다
    @Test
    void 피드_카드의_좋아요_댓글_조회수는_웹_카드와_같다() throws Exception{
        // 숫자를 먼저 올린다 (올리는 쿼리가 JPA가 기억하던 글을 잊게 해서, 그 뒤에 바꾼 값은 저장되지 않을 수 있다)
        // 세 숫자를 모두 다르게 해서(좋아요 3, 댓글 2, 조회 1) 칸이 서로 바뀌면 틀린다
        Post busy = savePost();
        postRepository.incrementLikeCount(busy.getId() , PostStatus.ACTIVE);
        postRepository.incrementLikeCount(busy.getId() , PostStatus.ACTIVE);
        postRepository.incrementLikeCount(busy.getId() , PostStatus.ACTIVE);
        postRepository.incrementViewCount(busy.getId() , PostStatus.ACTIVE);
        Comment comment = commentRepository.save(new Comment(busy.getId() , "댓글러" , "hash" , "댓글"));
        commentRepository.save(new Comment(busy.getId() , comment.getId() , "답글러" , "hash" , "답글"));
        Comment deleted = commentRepository.save(new Comment(busy.getId() , "댓글러" , "hash" , "지울 댓글"));
        deleted.deleteByAuthor();
        commentRepository.saveAndFlush(deleted);
        Post quiet = savePost();

        DocumentContext app = json(get("/api/posts"));

        assertThat(cardOf(app , busy)).containsEntry("likeCount" , 3).containsEntry("commentCount" , 2).containsEntry("viewCount" , 1);
        assertThat(cardOf(app , quiet)).containsEntry("likeCount" , 0).containsEntry("commentCount" , 0).containsEntry("viewCount" , 0);
        // 첫 쪽의 모든 카드(개발 DB에 있던 글도)가 웹 카드와 같은 숫자다
        List<PostSummary> web = postService.getFeed(1).posts();
        assertThat(idsOf(app)).isEqualTo(web.stream().map(PostSummary::id).toList());
        // JSON의 작은 숫자는 Integer로 읽혀서, long인 웹 카드의 댓글 수는 int로 바꿔 견준다
        for(PostSummary summary : web){
            assertThat(cardOf(app , summary.id()))
                    .containsEntry("likeCount" , summary.likeCount())
                    .containsEntry("commentCount" , (int) summary.commentCount())
                    .containsEntry("viewCount" , summary.viewCount());
        }
    }

    // 작은 썸네일(400, JM-102)이 있으면 앱은 그것을 받는다. 아직 없는 글(위의 글들)은 600을 받는다
    @Test
    void 작은_썸네일이_있으면_피드_카드는_그_경로를_준다() throws Exception{
        Post post = savePost();
        post.addSmallThumbnail("test-small.jpg");
        postRepository.saveAndFlush(post);

        assertThat(cardOf(json(get("/api/posts")) , post)).containsEntry("thumbnailPath" , "/images/test-small.jpg");
    }

    @Test
    void 사진을_가린_글은_사진_경로를_비우고_검토_중_표시만_준다() throws Exception{
        Post held = notFoodPost();
        held.addSmallThumbnail("held-small.jpg");
        postRepository.saveAndFlush(held);

        assertThat(cardOf(json(get("/api/posts")) , held)).containsEntry("thumbnailPath" , null).containsEntry("photoHeld" , true);

        DocumentContext detail = json(get("/api/posts/" + held.getId()));
        Map<String,Object> root = detail.read("$");
        assertThat(root).containsEntry("imagePath" , null).containsEntry("imagePaths" , List.of()).containsEntry("photoHeld" , true);
        assertThat(detail.read("$.analysis.status" , String.class)).isEqualTo("NOT_FOOD");
    }

    @Test
    void 운영자가_사진을_올린_글은_사진_경로를_다시_준다() throws Exception{
        Post approved = notFoodPost();
        approved.approvePhoto();
        postRepository.saveAndFlush(approved);

        assertThat(cardOf(json(get("/api/posts")) , approved))
                .containsEntry("thumbnailPath" , "/images/" + approved.getThumbnailKey())
                .containsEntry("photoHeld" , false);
        Map<String,Object> detail = json(get("/api/posts/" + approved.getId())).read("$");
        assertThat(detail).containsEntry("imagePath" , "/images/" + approved.getImageKey()).containsEntry("photoHeld" , false);
    }

    @Test
    void 글_하나는_웹_상세_화면에_보이는_값을_준다() throws Exception{
        Post post = doneWithFoods(ConfirmMode.USER);
        confirm(post , List.of(ConfirmedItem.candidate(0 , RICE) , ConfirmedItem.removed("김치")));

        DocumentContext detail = json(get("/api/posts/" + post.getId()));

        Map<String,Object> root = detail.read("$");
        // 보내는 값은 이것뿐이다 (비밀번호 해시, 위치, 촬영 시각은 없다)
        assertThat(root).containsOnlyKeys("id" , "nickname" , "memo" , "imagePath" , "imagePaths" , "photoHeld" , "createdAt" , "viewCount" , "likeCount" ,
                "passwordPost" , "mine" , "mealLabel" , "privatePost" , "meal" , "eatenOn" , "analysis");
        assertThat(root).containsEntry("nickname" , "앱시험")
                .containsEntry("memo" , "앱으로 보는 글")
                .containsEntry("imagePath" , "/images/" + post.getImageKey())
                // 사진이 한 장인 글은 한 장짜리 목록 (JM-56)
                .containsEntry("imagePaths" , List.of("/images/" + post.getImageKey()))
                .containsEntry("photoHeld" , false)
                .containsEntry("viewCount" , 0)
                .containsEntry("likeCount" , 0)
                // 비회원의 글이라 비밀번호로 고칠 수 있다 (JM-135). 로그인하지 않고 봐서 내 글이 아니다 (JM-136)
                .containsEntry("passwordPost" , true)
                .containsEntry("mine" , false)
                // 비회원의 글이라 끼니가 없고, 공개 글이다 (JM-140). 끼니의 이름표와 먹은 날도 없다 (JM-143)
                .containsEntry("mealLabel" , null)
                .containsEntry("privatePost" , false)
                .containsEntry("meal" , null)
                .containsEntry("eatenOn" , null);
        assertThat(decimal(root.get("id")).longValue()).isEqualTo(post.getId());
        assertUtcSeconds((String) root.get("createdAt") , post.getCreatedAt());

        Map<String,Object> analysis = detail.read("$.analysis");
        // 분석의 내부 값(모델, 토큰, 걸린 시간, 오류 내용)은 없다. 확정 칸의 재료(confirmRows, typedAllowed)는 JM-135부터 보낸다
        assertThat(analysis).containsOnlyKeys("status" , "confirmMode" , "aiTotals" , "confirmedTotals" , "foods" , "confidenceLabel" ,
                "comment" , "confirmRows" , "typedAllowed");
        // 확정한 글이라 확정 칸의 줄이 없다 (이 글은 후보도 남기지 않았다. 확정 전 글의 줄은 PostEditApiTest가 본다)
        List<Object> confirmRows = detail.read("$.analysis.confirmRows");
        assertThat(confirmRows).isEmpty();
        assertThat(analysis).containsEntry("status" , "DONE")
                .containsEntry("confirmMode" , "USER")
                .containsEntry("confidenceLabel" , "높음")
                .containsEntry("comment" , "1공기와 김치");
        // 안쪽 칸도 이름을 못 박는다. 음식 칸은 AI가 답하는 모양(FoodItem)을 같이 써서, 거기에 칸이 늘면 앱에도 나간다
        Map<String,Object> aiTotals = detail.read("$.analysis.aiTotals");
        assertThat(aiTotals).containsOnlyKeys("kcal" , "carbsG" , "proteinG" , "fatG");
        Map<String,Object> food = detail.read("$.analysis.foods[0]");
        assertThat(food).containsOnlyKeys("ai" , "confirmed" , "change");
        Map<String,Object> foodAi = detail.read("$.analysis.foods[0].ai");
        assertThat(foodAi).containsOnlyKeys("name" , "amountG" , "kcal" , "carbsG" , "proteinG" , "fatG");

        // AI 줄(첫 답의 합계)과 REAL 줄(확정한 합계)
        assertThat(decimal(detail.read("$.analysis.aiTotals.kcal"))).isEqualByComparingTo("325");
        assertThat(decimal(detail.read("$.analysis.aiTotals.carbsG"))).isEqualByComparingTo("70");
        assertThat(decimal(detail.read("$.analysis.aiTotals.fatG"))).isEqualByComparingTo("1.5");
        assertThat(decimal(detail.read("$.analysis.confirmedTotals.kcal"))).isEqualByComparingTo("310");
        assertThat(decimal(detail.read("$.analysis.confirmedTotals.proteinG"))).isEqualByComparingTo("5");

        // 음식 표: 음식마다 AI 줄과 REAL 줄. 공기밥은 AI와 같음, 김치는 "이 음식 아님"으로 뺌
        assertThat(detail.read("$.analysis.foods[0].change" , String.class)).isEqualTo("SAME");
        assertThat(detail.read("$.analysis.foods[0].ai.name" , String.class)).isEqualTo("공기밥");
        assertThat(decimal(detail.read("$.analysis.foods[0].ai.amountG"))).isEqualByComparingTo("210");
        assertThat(detail.read("$.analysis.foods[0].confirmed.name" , String.class)).isEqualTo("공기밥");
        assertThat(detail.read("$.analysis.foods[1].change" , String.class)).isEqualTo("REMOVED");
        assertThat(detail.read("$.analysis.foods[1].ai.name" , String.class)).isEqualTo("김치");
        Map<String,Object> removed = detail.read("$.analysis.foods[1]");
        assertThat(removed).containsEntry("confirmed" , null);
    }

    // 상세의 좋아요 수 (JM-127): 웹 상세의 "좋아요 N"과 같은 값을 주고, 좋아요를 누른 뒤에는 오른 수를 준다.
    // 좋아요와 조회수를 다르게 해서(좋아요 2, 조회 1) 두 칸이 서로 바뀌면 틀린다
    @Test
    void 글_하나는_웹_상세와_같은_좋아요_수를_주고_누른_뒤에는_오른_수를_준다() throws Exception{
        Post post = savePost();
        postRepository.incrementLikeCount(post.getId() , PostStatus.ACTIVE);
        postRepository.incrementLikeCount(post.getId() , PostStatus.ACTIVE);
        postRepository.incrementViewCount(post.getId() , PostStatus.ACTIVE);

        Map<String,Object> detail = json(get("/api/posts/" + post.getId())).read("$");

        assertThat(detail).containsEntry("likeCount" , 2).containsEntry("viewCount" , 1);
        // 웹 상세 화면이 쓰는 값과 같다 (조회수는 올리지 않고 읽기만)
        assertThat(detail).containsEntry("likeCount" , postService.getDetail(post.getId() , false , null).likeCount());

        // 앱도 웹과 같은 API로 누른다 (JM-59): 누른 뒤의 수를 답하고, 다시 받은 상세도 그 수다
        mockMvc.perform(post("/api/posts/" + post.getId() + "/like"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.likeCount").value(3));
        assertThat(json(get("/api/posts/" + post.getId())).read("$.likeCount" , Integer.class)).isEqualTo(3);
    }

    @Test
    void 양을_고쳐_확정한_음식은_CHANGED이고_AI_줄과_REAL_줄을_둘_다_준다() throws Exception{
        Post post = doneWithFoods(ConfirmMode.USER);
        // 공기밥을 300g으로 고치고(칼로리도 그만큼), 김치는 AI의 답 그대로
        confirm(post , List.of(
                ConfirmedItem.candidate(0 , new FoodItem("공기밥" , 300 , 443 , 97 , 7 , 1.4)) , ConfirmedItem.candidate(0 , KIMCHI)));

        DocumentContext detail = json(get("/api/posts/" + post.getId()));

        assertThat(detail.read("$.analysis.foods[0].change" , String.class)).isEqualTo("CHANGED");
        assertThat(decimal(detail.read("$.analysis.foods[0].ai.amountG"))).isEqualByComparingTo("210");
        assertThat(decimal(detail.read("$.analysis.foods[0].confirmed.amountG"))).isEqualByComparingTo("300");
        assertThat(detail.read("$.analysis.foods[1].change" , String.class)).isEqualTo("SAME");
        assertThat(decimal(detail.read("$.analysis.confirmedTotals.kcal"))).isEqualByComparingTo("458");
    }

    @Test
    void 내가_보고_확정으로_올리고_아직_확정하지_않은_글은_REAL_줄이_비어_있다() throws Exception{
        Post waiting = doneWithFoods(ConfirmMode.USER);
        Post auto = doneWithFoods(ConfirmMode.AUTO);

        // 웹은 이 글의 REAL 줄 자리에 "확정 전"을 둔다: 앱은 confirmMode가 USER이고 confirmedTotals가 null인 것으로 안다
        DocumentContext detail = json(get("/api/posts/" + waiting.getId()));
        Map<String,Object> analysis = detail.read("$.analysis");
        assertThat(analysis).containsEntry("confirmMode" , "USER").containsEntry("confirmedTotals" , null);
        assertThat(decimal(detail.read("$.analysis.aiTotals.kcal"))).isEqualByComparingTo("325");
        List<String> changes = detail.read("$.analysis.foods[*].change");
        assertThat(changes).containsExactly("NONE" , "NONE");

        // AI가 바로 확정한 글은 REAL 줄이 없다
        assertThat(json(get("/api/posts/" + auto.getId())).read("$.analysis.confirmMode" , String.class)).isEqualTo("AUTO");
    }

    @Test
    void 분석_중이거나_실패한_글은_합계가_없고_분석_기록이_없는_옛날_글은_분석이_없다() throws Exception{
        Post pending = savePost();
        foodAnalysisRepository.save(new FoodAnalysis(pending));
        Post failed = savePost();
        FoodAnalysis failedAnalysis = new FoodAnalysis(failed);
        failedAnalysis.markFailed("시험용 실패 이유" , 1000);
        foodAnalysisRepository.save(failedAnalysis);
        Post old = savePost();

        DocumentContext pendingDetail = json(get("/api/posts/" + pending.getId()));
        Map<String,Object> pendingAnalysis = pendingDetail.read("$.analysis");
        assertThat(pendingAnalysis).containsEntry("status" , "PENDING").containsEntry("aiTotals" , null)
                .containsEntry("confirmedTotals" , null);
        List<?> foods = pendingDetail.read("$.analysis.foods");
        assertThat(foods).isEmpty();

        DocumentContext failedDetail = json(get("/api/posts/" + failed.getId()));
        Map<String,Object> failedAnalysisJson = failedDetail.read("$.analysis");
        assertThat(failedAnalysisJson).containsEntry("status" , "FAILED").containsEntry("aiTotals" , null);
        // 실패 이유(오류 내용)는 보내지 않는다
        assertThat(failedDetail.jsonString()).doesNotContain("시험용 실패 이유");

        Map<String,Object> oldDetail = json(get("/api/posts/" + old.getId())).read("$");
        assertThat(oldDetail).containsEntry("analysis" , null);
    }

    @Test
    void 없는_글이나_지운_글은_404이고_앱_조회도_남지_않는다() throws Exception{
        mockMvc.perform(get("/api/posts/999999999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        mockMvc.perform(post("/api/posts/999999999/app-view").header("User-Agent" , IOS_DEBUG))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));

        Post deleted = savePost();
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);

        mockMvc.perform(get("/api/posts/" + deleted.getId())).andExpect(status().isNotFound());
        mockMvc.perform(post(appViewUrl(deleted)).header("User-Agent" , IOS_DEBUG)).andExpect(status().isNotFound());
        assertThat(appViewsOf(deleted)).isEmpty();
    }

    @Test
    void 앱_조회_기록은_부를_때마다_한_줄을_남기고_남기는_값은_다섯뿐이다() throws Exception{
        Post post = savePost();

        mockMvc.perform(post(appViewUrl(post)).header("User-Agent" , IOS_DEBUG))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mockMvc.perform(post(appViewUrl(post)).header("User-Agent" , ANDROID_RELEASE))
                .andExpect(status().isNoContent());

        List<Map<String,Object>> rows = appViewsOf(post);
        assertThat(rows).hasSize(2);
        // 글 번호, 플랫폼, 빌드, 앱 버전, 시각 (그리고 줄 번호). IP와 기기 번호는 없다 (기획서 19.3)
        assertThat(rows.get(0).keySet()).containsExactlyInAnyOrder("id" , "post_id" , "platform" , "build" , "app_version" , "viewed_at");
        assertThat(rows.get(0)).containsEntry("platform" , "IOS").containsEntry("build" , "DEBUG").containsEntry("app_version" , "1.0.0+1");
        assertThat(rows.get(1)).containsEntry("platform" , "ANDROID").containsEntry("build" , "RELEASE")
                .containsEntry("app_version" , "1.2.0");
    }

    @Test
    void 앱_이름표가_없거나_모양이_다르면_400이고_기록하지_않는다() throws Exception{
        Post post = savePost();

        mockMvc.perform(post(appViewUrl(post)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_AGENT"));
        mockMvc.perform(post(appViewUrl(post)).header("User-Agent" , BROWSER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_AGENT"));
        assertThat(appViewsOf(post)).isEmpty();

        // 이름표를 먼저 본다: 이름표가 틀리면 글이 없어도 400
        mockMvc.perform(post("/api/posts/999999999/app-view").header("User-Agent" , BROWSER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_AGENT"));
    }

    @Test
    void 앱_API는_웹_조회수를_올리지_않고_상세를_읽기만_해서는_앱_조회도_남지_않는다() throws Exception{
        Post post = savePost();

        // 브라우저 이름표로 불러도 세지 않는다: 웹 조회수는 HTML 상세 화면에서만 오른다 (기획서 19.3)
        mockMvc.perform(get("/api/posts").header("User-Agent" , BROWSER)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + post.getId()).header("User-Agent" , BROWSER)).andExpect(status().isOk());
        mockMvc.perform(get("/api/posts/" + post.getId()).header("User-Agent" , IOS_DEBUG)).andExpect(status().isOk());
        assertThat(appViewsOf(post)).isEmpty();

        mockMvc.perform(post(appViewUrl(post)).header("User-Agent" , IOS_DEBUG)).andExpect(status().isNoContent());
        assertThat(appViewsOf(post)).hasSize(1);
        assertThat(viewCountOf(post)).isZero();
    }

    private Post savePost(){
        String key = UUID.randomUUID().toString();
        return postRepository.save(new Post("앱시험" , "hash" , "앱으로 보는 글" , key + ".jpg" , key + "-thumb.jpg" , null));
    }

    // AI가 음식 둘(공기밥, 김치)을 본 글. mode: 올릴 때 고른 칼로리 확정 방식
    private Post doneWithFoods(ConfirmMode mode) throws Exception{
        Post post = savePost();
        FoodAnalysisResult result = new FoodAnalysisResult(true , List.of(RICE , KIMCHI) , "HIGH" , "1공기와 김치");
        FoodAnalysis analysis = new FoodAnalysis(post , mode);
        analysis.markDone(new FoodAnalyzerResponse(result , "test-model" , 1300 , 100) , jsonMapper.writeValueAsString(result.items()) , 2000);
        foodAnalysisRepository.save(analysis);
        return post;
    }

    // 음식마다 고른 값으로 확정한다. 합계는 서버처럼 뺀 음식을 빼고 더한다 (운영에서 확정할 수 있는 글은 "내가 보고 확정"으로 올린 글뿐이다)
    private void confirm(Post post , List<ConfirmedItem> items) throws Exception{
        List<ConfirmedItem> kept = items.stream().filter(ConfirmedItem::kept).toList();
        int changed = foodAnalysisRepository.confirmOnce(post.getId() , jsonMapper.writeValueAsString(items) ,
                total(kept , ConfirmedItem::kcal) , total(kept , ConfirmedItem::carbsG) , total(kept , ConfirmedItem::proteinG) ,
                total(kept , ConfirmedItem::fatG) , false , Instant.now());
        assertThat(changed).isEqualTo(1);
    }

    private static BigDecimal total(List<ConfirmedItem> items , ToDoubleFunction<ConfirmedItem> value){
        return BigDecimal.valueOf(items.stream().mapToDouble(value).sum()).setScale(1 , RoundingMode.HALF_UP);
    }

    // AI가 음식이 아니라고 봐서 사진을 가린 글 (JM-80)
    private Post notFoodPost(){
        Post post = savePost();
        FoodAnalysis analysis = new FoodAnalysis(post);
        analysis.markNotFood(new FoodAnalyzerResponse(
                new FoodAnalysisResult(false , List.of() , "HIGH" , "음식이 아니에요") , "test-model" , 1300 , 50) , 1500);
        foodAnalysisRepository.save(analysis);
        return post;
    }

    // 요청을 보내 200인지 본 뒤, 응답 JSON을 읽는다 (한글이 깨지지 않게 UTF-8로)
    private DocumentContext json(MockHttpServletRequestBuilder request) throws Exception{
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.parse(body);
    }

    private List<Long> idsOf(DocumentContext feed){
        List<Number> ids = feed.read("$.posts[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    private Map<String,Object> cardOf(DocumentContext feed , Post post){
        return cardOf(feed , post.getId());
    }

    private Map<String,Object> cardOf(DocumentContext feed , Long id){
        List<Map<String,Object>> cards = feed.read("$.posts[?(@.id == " + id + ")]");
        assertThat(cards).hasSize(1);
        return cards.get(0);
    }

    private List<Map<String,Object>> appViewsOf(Post post){
        return jdbcTemplate.queryForList("SELECT * FROM app_post_views WHERE post_id = ? ORDER BY id" , post.getId());
    }

    private int viewCountOf(Post post){
        return jdbcTemplate.queryForObject("SELECT view_count FROM posts WHERE id = ?" , Integer.class , post.getId());
    }

    private static String appViewUrl(Post post){
        return "/api/posts/" + post.getId() + "/app-view";
    }

    // JSON의 숫자는 정수면 Integer, 소수면 Double로 읽혀서 BigDecimal로 맞춰 견준다
    private static BigDecimal decimal(Object number){
        return new BigDecimal(String.valueOf(number));
    }

    // UTC의 ISO-8601이고 초까지만이다 (예: 2026-11-28T08:24:58Z). 저장한 시각과는 1초 안에서 같다 (DB가 초 아래를 반올림할 수 있다)
    private static void assertUtcSeconds(String text , Instant saved){
        assertThat(text).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
        assertThat(Instant.parse(text)).isCloseTo(saved , within(1 , ChronoUnit.SECONDS));
    }
}
