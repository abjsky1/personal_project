package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.dto.FoodCandidates;
import backend.analysis.model.dto.FoodCandidates.Candidate;
import backend.analysis.model.dto.FoodCandidates.CandidateItem;
import backend.analysis.model.dto.TypedEstimates;
import backend.analysis.model.dto.TypedEstimates.TypedEstimate;
import backend.analysis.model.dto.TypedEstimatesResponse;
import backend.analysis.model.entity.ConfirmMode;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.analysis.service.FoodAnalysisException;
import backend.analysis.service.FoodAnalyzer;
import backend.common.error.ErrorCode;
import backend.image.TestImages;
import backend.location.model.entity.PostLocation;
import backend.location.model.repository.PostLocationRepository;
import backend.location.model.vo.GeoPoint;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import jakarta.persistence.EntityManager;
import tools.jackson.databind.json.JsonMapper;

// 앱의 글 고치기 API(JM-135)를 실제 요청과 실제 DB로 확인하는 테스트: 메모 수정, 글 삭제, 칼로리 확정, 글 상세의 확정 칸 재료
// 웹 상세의 세 칸과 같은 규칙(메모 300자, 비밀번호, 확정은 한 번, 직접 적기도 한 번, 양과 이름의 검사)과 같은 문구로 답하는지,
// 실패마다 어떤 상태와 코드로 답하고 아무것도 바꾸지 않는지 본다
// 글은 앱처럼 POST /api/posts로 올린다 (확정 방식을 보내고, 사진 파일이 저장돼야 직접 적기가 AI에게 사진을 보낼 수 있다)
// @MockitoBean: 직접 적은 음식을 계산하는 호출이 실제 Gemini로 나가지 않고, AI의 답을 테스트가 정한다 (PostConfirmTest와 같다)
// @TestPropertySource: 올린 사진은 build/test-uploads/에 두고, 업로드 횟수 제한은 넉넉하게 푼다 (PostCreateApiTest와 같다)
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.upload-dir=build/test-uploads",
        "app.rate-limit.upload-per-browser-per-minute=1000",
        "app.rate-limit.upload-per-browser-per-day=1000",
        "app.rate-limit.upload-per-ip-per-day=1000",
        "app.rate-limit.upload-total-per-day=1000000"})
class PostEditApiTest {

    private static final String PASSWORD = "1234";

    // 음식 둘(찌개 400g, 밥 210g)에 후보 셋씩 (PostConfirmTest와 같은 값). AI의 첫 답은 김치찌개 220 + 공기밥 310.8 = 530.8kcal
    private static final List<CandidateItem> TWO_FOODS = List.of(
            new CandidateItem(400 , List.of(
                    new Candidate("김치찌개" , 55 , 3 , 4.5 , 2.5) ,
                    new Candidate("부대찌개" , 85 , 5 , 5 , 5) ,
                    new Candidate("순두부찌개" , 48 , 2 , 4.3 , 2.5))) ,
            new CandidateItem(210 , List.of(
                    new Candidate("공기밥" , 148 , 32.4 , 2.7 , 0.3) ,
                    new Candidate("잡곡밥" , 150 , 31.8 , 3.5 , 0.6) ,
                    new Candidate("볶음밥" , 185 , 27 , 4.2 , 6.4))));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private PostLocationRepository postLocationRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper jsonMapper;

    // 저장한 것을 DB에서 다시 읽게 할 때 쓴다 (테스트의 트랜잭션 안이라 그대로 두면 같은 객체가 돌아온다)
    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private FoodAnalyzer foodAnalyzer;

    private final MockMultipartFile photo = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200));

    // ---- 메모 수정 ----

    @Test
    void 메모를_고치면_200과_고친_뒤의_글을_주고_앞뒤_빈칸을_떼어_저장한다() throws Exception{
        Post post = upload("AUTO" , "처음 메모");

        DocumentContext detail = json(memo(post , memoForm("  고친 메모\n둘째 줄  " , PASSWORD))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON)));

        // 답은 글 상세(GET /api/posts/{id})와 같은 모양이다. 앱은 이 값으로 화면을 바꾼다
        Map<String,Object> root = detail.read("$");
        assertThat(root).containsOnlyKeys("id" , "nickname" , "memo" , "imagePath" , "imagePaths" , "photoHeld" , "createdAt" , "viewCount" , "likeCount" ,
                "passwordPost" , "mine" , "mealLabel" , "privatePost" , "meal" , "eatenOn" , "analysis");
        // 앞뒤 빈칸은 웹처럼 떼고 저장한다 (가운데 줄바꿈은 그대로)
        assertThat(root).containsEntry("memo" , "고친 메모\n둘째 줄").containsEntry("passwordPost" , true)
                // 비회원의 글이라 끼니가 없고, 공개 글이다 (JM-140). 끼니의 이름표와 먹은 날도 없다 (JM-143)
                .containsEntry("mealLabel" , null)
                .containsEntry("privatePost" , false)
                .containsEntry("meal" , null)
                .containsEntry("eatenOn" , null);
        assertThat(memoOf(post)).isEqualTo("고친 메모\n둘째 줄");
        // 앱의 상세도 고친 메모를 준다
        assertThat(json(mockMvc.perform(get("/api/posts/" + post.getId()))).read("$.memo" , String.class)).isEqualTo("고친 메모\n둘째 줄");
    }

    @Test
    void 메모를_비우거나_빼고_보내면_메모가_없어진다() throws Exception{
        Post blank = upload("AUTO" , "지울 메모");
        Post missing = upload("AUTO" , "지울 메모");

        memo(blank , memoForm("   " , PASSWORD)).andExpect(status().isOk()).andExpect(jsonPath("$.memo").doesNotExist());
        memo(missing , jsonMapper.writeValueAsString(Map.of("password" , PASSWORD))).andExpect(status().isOk());

        // 빈 메모는 null로 저장한다 (웹과 같다)
        assertThat(memoOf(blank)).isNull();
        assertThat(memoOf(missing)).isNull();
    }

    @Test
    void 메모_칸_검사에_걸리면_400과_웹과_같은_문구를_칸마다_주고_바꾸지_않는다() throws Exception{
        Post post = upload("AUTO" , "처음 메모");

        // 1. 301자 메모 (웹과 같은 300자 제한과 문구)
        DocumentContext tooLong = json(memo(post , memoForm("가".repeat(301) , PASSWORD)).andExpect(status().isBadRequest()));
        assertThat(tooLong.read("$.code" , String.class)).isEqualTo("INVALID_REQUEST");
        assertThat(fieldMessages(tooLong)).containsExactly(Map.of("field" , "memo" , "message" , "메모는 300자까지 쓸 수 있어요."));

        // 2. 빈 비밀번호와 빠진 비밀번호 (웹의 "비밀번호를 입력해 주세요."). 글의 비밀번호를 대 보기 전에 걸러진다
        DocumentContext blank = json(memo(post , memoForm("새 메모" , " ")).andExpect(status().isBadRequest()));
        assertThat(fieldMessages(blank)).containsExactly(Map.of("field" , "password" , "message" , "비밀번호를 입력해 주세요."));
        DocumentContext missing = json(memo(post , jsonMapper.writeValueAsString(Map.of("memo" , "새 메모"))).andExpect(status().isBadRequest()));
        assertThat(fieldMessages(missing)).containsExactly(Map.of("field" , "password" , "message" , "비밀번호를 입력해 주세요."));

        assertThat(memoOf(post)).isEqualTo("처음 메모");
    }

    // ---- 글 삭제 ----

    @Test
    void 글을_지우면_204이고_피드와_상세에서_빠지고_위치는_보관함의_완전_삭제까지_남긴다() throws Exception{
        Post post = upload("AUTO" , null);
        postLocationRepository.saveAndFlush(new PostLocation(post , GeoPoint.of(37.5 , 127.0) , Instant.now()));

        delete(post , passwordForm(PASSWORD)).andExpect(status().isNoContent());

        entityManager.flush();
        entityManager.clear();
        // 지운 글은 DB에서 지우지 않고 상태만 바꾼다 (웹과 같다). 위치도 관리자 보관함에서 완전히 지울 때까지 남긴다 (JM-132)
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
        assertThat(postLocationRepository.findById(post.getId())).isPresent();
        // 앱의 상세는 404, 피드에는 없다
        mockMvc.perform(get("/api/posts/" + post.getId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        List<Number> feedIds = json(mockMvc.perform(get("/api/posts"))).read("$.posts[*].id");
        assertThat(feedIds.stream().map(Number::longValue)).doesNotContain(post.getId());
        // 이미 지운 글을 다시 지우면 404
        delete(post , passwordForm(PASSWORD))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
    }

    // ---- 칼로리 확정 ----

    @Test
    void 후보에서_골라_확정하면_200과_REAL_줄이_든_글을_주고_다시는_확정할_수_없다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);

        // 첫 음식은 둘째 후보(부대찌개) 300g, 둘째 음식은 첫 후보(공기밥) 105g → 255 + 155.4 = 410.4
        DocumentContext detail = json(confirm(post , confirmForm(PASSWORD , food("1" , "300" , null) , food("0" , "105" , null)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON)));

        // 답은 확정한 뒤의 글: AI 줄은 그대로, REAL 줄이 생기고, 확정 칸의 재료는 비었다 (확정은 한 번뿐)
        assertThat(decimal(detail.read("$.analysis.aiTotals.kcal"))).isEqualByComparingTo("530.8");
        assertThat(decimal(detail.read("$.analysis.confirmedTotals.kcal"))).isEqualByComparingTo("410.4");
        assertThat(detail.read("$.analysis.foods[0].change" , String.class)).isEqualTo("CHANGED");
        assertThat(detail.read("$.analysis.foods[0].confirmed.name" , String.class)).isEqualTo("부대찌개");
        assertThat(detail.read("$.analysis.foods[1].change" , String.class)).isEqualTo("CHANGED");
        List<Object> confirmRows = detail.read("$.analysis.confirmRows");
        assertThat(confirmRows).isEmpty();
        // 후보에서만 골랐으므로 AI를 다시 부르지 않았다
        verify(foodAnalyzer , never()).estimateTyped(any() , any());

        // 다른 값으로 한 번 더 보내도 받지 않는다 (409, 웹과 같은 문구). 값은 그대로다
        confirm(post , confirmForm(PASSWORD , food("0" , "400" , null) , food("2" , "210" , null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_CONFIRMED"))
                .andExpect(jsonPath("$.message").value(ErrorCode.ALREADY_CONFIRMED.getMessage()));
        assertThat(analysisOf(post).getConfirmedTotalKcal()).isEqualByComparingTo("410.4");
    }

    @Test
    void 직접_적은_음식은_AI가_계산한_값으로_확정되고_뺀_음식은_합계에서_빠진다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        aiEstimates(List.of("마라샹궈") , new TypedEstimate(true , true , 150 , 8 , 9 , 9));

        // 첫 음식은 직접 적은 마라샹궈 300g (100g당 150kcal → 450), 둘째 음식(밥)은 이 음식 아님 (양은 보지 않는다)
        DocumentContext detail = json(confirm(post , confirmForm(PASSWORD , food("typed" , "300" , "마라샹궈") , food("-1" , null , null)))
                .andExpect(status().isOk()));

        assertThat(decimal(detail.read("$.analysis.confirmedTotals.kcal"))).isEqualByComparingTo("450");
        assertThat(detail.read("$.analysis.foods[0].confirmed.name" , String.class)).isEqualTo("마라샹궈");
        assertThat(detail.read("$.analysis.foods[1].change" , String.class)).isEqualTo("REMOVED");
        verify(foodAnalyzer , times(1)).estimateTyped(any() , eq(List.of("마라샹궈")));
    }

    @Test
    void 직접_적은_글자가_음식이_아니면_400_TYPED_NOT_FOOD이고_그_뒤로는_후보에서만_확정할_수_있다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        aiEstimates(List.of("자동차") , new TypedEstimate(false , false , 0 , 0 , 0 , 0));

        confirm(post , confirmForm(PASSWORD , food("typed" , "300" , "자동차") , food("0" , "210" , null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TYPED_NOT_FOOD"))
                .andExpect(jsonPath("$.message").value(ErrorCode.TYPED_NOT_FOOD.getMessage()));

        // 확정되지 않았고, 직접 적기 한 번은 쓴 것으로 남는다. 상세의 확정 칸은 그대로 있고 직접 적기만 닫힌다
        assertThat(analysisOf(post).isConfirmed()).isFalse();
        DocumentContext detail = json(mockMvc.perform(get("/api/posts/" + post.getId())));
        assertThat(detail.read("$.analysis.typedAllowed" , Boolean.class)).isFalse();
        List<Object> confirmRows = detail.read("$.analysis.confirmRows");
        assertThat(confirmRows).hasSize(2);

        // 다시 직접 적어 보내도 AI를 또 부르지 않는다 (409)
        confirm(post , confirmForm(PASSWORD , food("typed" , "300" , "마라샹궈") , food("0" , "210" , null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TYPED_ALREADY_USED"));
        verify(foodAnalyzer , times(1)).estimateTyped(any() , any());

        // 후보에서 골라서는 확정할 수 있다
        confirm(post , confirmForm(PASSWORD , food("1" , "300" , null) , food("0" , "105" , null))).andExpect(status().isOk());
        assertThat(analysisOf(post).getConfirmedTotalKcal()).isEqualByComparingTo("410.4");
    }

    @Test
    void AI에게서_답을_받지_못하면_503_TYPED_AI_UNAVAILABLE이고_직접_적기를_다시_쓸_수_있다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        // AI 서버가 혼잡해서 오류로 답했다 (분석이 이루어지지 않았다)
        when(foodAnalyzer.estimateTyped(any() , any())).thenThrow(new FoodAnalysisException("HTTP_503"));

        confirm(post , confirmForm(PASSWORD , food("typed" , "300" , "마라샹궈") , food("0" , "210" , null)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("TYPED_AI_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value(ErrorCode.TYPED_AI_UNAVAILABLE.getMessage()));

        // 한 번을 돌려받아, 상세는 직접 적기를 그대로 열어 둔다 (앱은 이 값으로 직접 적기 선택을 남긴다)
        assertThat(analysisOf(post).isConfirmed()).isFalse();
        DocumentContext detail = json(mockMvc.perform(get("/api/posts/" + post.getId())));
        assertThat(detail.read("$.analysis.typedAllowed" , Boolean.class)).isTrue();
    }

    @Test
    void AI가_쓸_수_없는_답을_주면_502_TYPED_AI_FAILED이고_바로_후보에서_골라_확정할_수_있다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        when(foodAnalyzer.estimateTyped(any() , any())).thenThrow(new FoodAnalysisException("BAD_RESPONSE"));

        confirm(post , confirmForm(PASSWORD , food("typed" , "300" , "마라샹궈") , food("0" , "210" , null)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("TYPED_AI_FAILED"))
                .andExpect(jsonPath("$.message").value(ErrorCode.TYPED_AI_FAILED.getMessage()));

        DocumentContext detail = json(mockMvc.perform(get("/api/posts/" + post.getId())));
        assertThat(detail.read("$.analysis.typedAllowed" , Boolean.class)).isFalse();
        // 답은 받았으니 "AI가 계산하는 중"이 아니다: 1분을 기다리지 않고 후보로 바로 확정된다 (JM-135 검토)
        confirm(post , confirmForm(PASSWORD , food("1" , "300" , null) , food("0" , "105" , null))).andExpect(status().isOk());
        assertThat(analysisOf(post).getConfirmedTotalKcal()).isEqualByComparingTo("410.4");
    }

    @Test
    void 직접_적은_음식을_AI가_계산하는_중이면_409_TYPED_IN_PROGRESS이고_후보로도_확정하지_않는다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        // 앞선 확정이 방금 직접 적기 한 번을 차지하고 AI의 답을 기다리는 중이다 (부른 시각만 있고 걸린 시간은 없다)
        foodAnalysisRepository.claimTyped(post.getId() , Instant.now());

        confirm(post , confirmForm(PASSWORD , food("1" , "300" , null) , food("0" , "105" , null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TYPED_IN_PROGRESS"))
                .andExpect(jsonPath("$.message").value(ErrorCode.TYPED_IN_PROGRESS.getMessage()));

        assertThat(analysisOf(post).isConfirmed()).isFalse();
        verify(foodAnalyzer , never()).estimateTyped(any() , any());
    }

    @Test
    void 확정_값이_맞지_않으면_400_INVALID_CONFIRMATION과_웹과_같은_문구이고_확정되지_않는다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        List<String> bad = new ArrayList<>();
        // 양: 0, 5,000 넘음, 숫자 아님, 빈 칸
        bad.add(confirmForm(PASSWORD , food("0" , "0" , null) , food("0" , "210" , null)));
        bad.add(confirmForm(PASSWORD , food("0" , "5001" , null) , food("0" , "210" , null)));
        bad.add(confirmForm(PASSWORD , food("0" , "많이" , null) , food("0" , "210" , null)));
        bad.add(confirmForm(PASSWORD , food("0" , "" , null) , food("0" , "210" , null)));
        // 모두 뺌 (음식은 하나 이상 남겨야 한다)
        bad.add(confirmForm(PASSWORD , food("-1" , null , null) , food("-1" , null , null)));
        // 줄 수가 확정 칸과 다름, 없는 후보, 31자 이름, 빈 이름
        bad.add(confirmForm(PASSWORD , food("0" , "400" , null)));
        bad.add(confirmForm(PASSWORD , food("3" , "400" , null) , food("0" , "210" , null)));
        bad.add(confirmForm(PASSWORD , food("typed" , "400" , "가".repeat(31)) , food("0" , "210" , null)));
        bad.add(confirmForm(PASSWORD , food("typed" , "400" , "  ") , food("0" , "210" , null)));

        for(String body : bad){
            confirm(post , body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_CONFIRMATION"))
                    .andExpect(jsonPath("$.message").value(ErrorCode.INVALID_CONFIRMATION.getMessage()));
        }

        assertThat(analysisOf(post).isConfirmed()).isFalse();
        // 값이 틀린 요청에서는 AI를 부르지 않고, 직접 적기도 쓰지 않은 채로 남는다
        verify(foodAnalyzer , never()).estimateTyped(any() , any());
        assertThat(analysisOf(post).isTypedUsed()).isFalse();
    }

    @Test
    void AI가_바로_확정한_글은_400_NOT_CONFIRMABLE이다() throws Exception{
        Post post = upload("AUTO" , null);
        FoodAnalysis analysis = analysisOf(post);
        FoodAnalysisResult result = new FoodCandidates(true , TWO_FOODS , "HIGH" , "찌개와 밥").firstAnswer();
        analysis.markDone(new FoodAnalyzerResponse(result , "test-model" , 1400 , 300) , jsonMapper.writeValueAsString(result.items()) , 3000);
        foodAnalysisRepository.save(analysis);

        confirm(post , confirmForm(PASSWORD , food("0" , "400" , null) , food("0" , "210" , null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NOT_CONFIRMABLE"));
        // 상세에도 확정 칸의 재료가 없다
        List<Object> confirmRows = json(mockMvc.perform(get("/api/posts/" + post.getId()))).read("$.analysis.confirmRows");
        assertThat(confirmRows).isEmpty();
    }

    // ---- 세 API에 함께 걸리는 것 ----

    @Test
    void 비밀번호가_틀리면_세_API_모두_403_INVALID_PASSWORD이고_아무것도_바꾸지_않는다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);

        memo(post , memoForm("남이 고친 메모" , "9999"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"))
                .andExpect(jsonPath("$.message").value("비밀번호가 맞지 않습니다."));
        // 이 테스트는 같은 글에 다섯 번 틀린다 (메모 1, 지우기 3, 확정 1). 1시간에 5번이 한도라 하나를 더 하면 마지막이 429다 (JM-141).
        // 더 넣으려면 글을 하나 더 올린다
        // 지우기는 빈 비밀번호도 웹처럼 틀린 비밀번호다
        for(String password : List.of("9999" , "" , "1".repeat(21))){
            delete(post , passwordForm(password))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        }
        // 확정은 비밀번호를 먼저 본다: 직접 적은 이름이 있어도 AI를 부르지 않는다
        confirm(post , confirmForm("9999" , food("typed" , "300" , "마라샹궈") , food("0" , "210" , null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));

        assertThat(memoOf(post)).isNull();
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(analysisOf(post).isConfirmed()).isFalse();
        assertThat(analysisOf(post).isTypedUsed()).isFalse();
    }

    // 같은 글에 다섯 번 틀린 뒤로는 세 API 모두 맞춰 보지 않고 429 (JM-141, 셋이 같은 글의 횟수를 함께 쓴다). 맞는 비밀번호도 잠시 막힌다
    @Test
    void 같은_글에_다섯_번_틀린_뒤로는_세_API_모두_429_TOO_MANY_PASSWORD_TRIES이고_아무것도_바꾸지_않는다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);
        for(int i = 0; i < 5; i++){
            delete(post , passwordForm("9999")).andExpect(status().isForbidden());
        }

        memo(post , memoForm("고친 메모" , PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_PASSWORD_TRIES"))
                .andExpect(jsonPath("$.message").value("비밀번호를 여러 번 틀렸습니다. 잠시 후 다시 해 주세요."));
        delete(post , passwordForm(PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_PASSWORD_TRIES"));
        confirm(post , confirmForm(PASSWORD , food("0" , "300" , null) , food("0" , "210" , null)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_PASSWORD_TRIES"));

        assertThat(memoOf(post)).isNull();
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(analysisOf(post).isConfirmed()).isFalse();
        verify(foodAnalyzer , never()).estimateTyped(any() , any());
    }

    @Test
    void 회원의_글은_세_API_모두_403_NOT_POST_OWNER이고_상세에_고치는_칸의_재료가_없다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("appedit" , "appedit@example.com" , passwordEncoder.encode(PASSWORD) , "회원앱"));
        Post post = postRepository.saveAndFlush(Post.byMember(member.getId() , member.getNickname() , PostVisibility.PUBLIC ,
                MealDay.guess(Instant.now()) , "회원 메모" , "test.jpg" , "test-thumb.jpg" , null));
        // "내가 보고 확정"으로 올려 후보까지 있는 글이다: 확정 칸의 재료가 없는 까닭은 회원의 글이라는 것 하나뿐이다
        FoodAnalysis analysis = new FoodAnalysis(post , ConfirmMode.USER);
        FoodAnalysisResult first = new FoodCandidates(true , TWO_FOODS , "MEDIUM" , "1인분 기준").firstAnswer();
        analysis.markDone(new FoodAnalyzerResponse(first , "test-model" , 1400 , 300) , jsonMapper.writeValueAsString(first.items()) , 3000);
        analysis.keepCandidates(jsonMapper.writeValueAsString(TWO_FOODS));
        foodAnalysisRepository.saveAndFlush(analysis);

        // 회원의 글에는 비밀번호가 없어서, 어떤 비밀번호를 보내도 글쓴 회원이 아니라고 답한다 (웹에서 로그인해 고친다)
        memo(post , memoForm("고친 메모" , PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_POST_OWNER"));
        delete(post , passwordForm(PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_POST_OWNER"));
        confirm(post , confirmForm(PASSWORD , food("0" , "400" , null) , food("0" , "210" , null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_POST_OWNER"));

        // 상세: 비밀번호로 고칠 수 없는 글이고, 후보가 있어도 확정 칸의 재료를 보내지 않는다 (웹도 로그인하지 않은 사람에게는 칸이 없다)
        DocumentContext detail = json(mockMvc.perform(get("/api/posts/" + post.getId())));
        assertThat(detail.read("$.passwordPost" , Boolean.class)).isFalse();
        List<Object> confirmRows = detail.read("$.analysis.confirmRows");
        assertThat(confirmRows).isEmpty();
        assertThat(memoOf(post)).isEqualTo("회원 메모");
        assertThat(analysisOf(post).isConfirmed()).isFalse();

        // 회원의 비공개 글은 로그인하지 않은 앱에게 없는 글이다 (상세와 같이 404, 있는지도 알리지 않는다. JM-135 검토)
        Post hidden = postRepository.saveAndFlush(Post.byMember(member.getId() , member.getNickname() , PostVisibility.PRIVATE ,
                MealDay.guess(Instant.now()) , "비공개 메모" , "test.jpg" , "test-thumb.jpg" , null));
        String url = "/api/posts/" + hidden.getId();
        send(url + "/memo" , memoForm("고친 메모" , PASSWORD)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        send(url + "/delete" , passwordForm(PASSWORD)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        send(url + "/confirm" , confirmForm(PASSWORD , food("0" , "400" , null)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        assertThat(memoOf(hidden)).isEqualTo("비공개 메모");
    }

    @Test
    void 없거나_지운_글은_세_API_모두_404_POST_NOT_FOUND다() throws Exception{
        Post deleted = upload("AUTO" , "지운 글");
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);

        for(String url : List.of("/api/posts/999999999" , "/api/posts/" + deleted.getId())){
            send(url + "/memo" , memoForm("메모" , PASSWORD)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
            send(url + "/delete" , passwordForm(PASSWORD)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
            send(url + "/confirm" , confirmForm(PASSWORD , food("0" , "400" , null)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        }
    }

    @Test
    void 칸이_없거나_모양이_다른_본문은_400_INVALID_REQUEST이고_칸_문구는_없다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);

        // 빈 JSON: 지우기와 확정은 비밀번호 칸이 없다 (배포 뒤 운영 확인에서 보내는 요청이다. 글을 찾거나 비밀번호를 대 보지 않는다)
        for(ResultActions result : List.of(delete(post , "{}") , confirm(post , "{}") ,
                // 확정 칸의 줄이 빠짐, 빈 줄, 줄 목록이 아님, 깨진 JSON
                confirm(post , "{\"password\":\"1234\"}") ,
                confirm(post , "{\"password\":\"1234\",\"foods\":[null]}") ,
                confirm(post , "{\"password\":\"1234\",\"foods\":\"0\"}") ,
                memo(post , "{\"memo\":"))){
            result.andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.fieldErrors").doesNotExist());
        }
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(analysisOf(post).isConfirmed()).isFalse();
    }

    @Test
    void JSON을_받지_않는다고_한_요청도_고친_뒤의_글을_JSON으로_받는다() throws Exception{
        // 답의 형식을 정해 두지 않으면 고친 뒤에 406이 되고, 다시 보내면 확정은 409가 된다 (찾은 문제 2026-12-08과 같은 모양)
        Post post = uploadAndAnalyze(TWO_FOODS);

        mockMvc.perform(post("/api/posts/" + post.getId() + "/memo").contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_HTML)
                .content(memoForm("HTML만 받는다고 한 메모" , PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.memo").value("HTML만 받는다고 한 메모"));
        mockMvc.perform(post("/api/posts/" + post.getId() + "/confirm").contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_HTML)
                .content(confirmForm(PASSWORD , food("0" , "400" , null) , food("0" , "210" , null))))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
        assertThat(analysisOf(post).isConfirmed()).isTrue();
    }

    // ---- 글 상세의 확정 칸 재료 ----

    @Test
    void 확정_전인_비회원의_내가_보고_확정_글은_웹의_확정_칸과_같은_재료를_준다() throws Exception{
        Post post = uploadAndAnalyze(TWO_FOODS);

        DocumentContext detail = json(mockMvc.perform(get("/api/posts/" + post.getId())));

        assertThat(detail.read("$.passwordPost" , Boolean.class)).isTrue();
        assertThat(detail.read("$.analysis.confirmMode" , String.class)).isEqualTo("USER");
        assertThat(detail.read("$.analysis.typedAllowed" , Boolean.class)).isTrue();
        // 음식마다 몇 번째인지, 후보 셋(value "0"이 AI의 첫 답), AI가 추정한 양
        Map<String,Object> row = detail.read("$.analysis.confirmRows[0]");
        assertThat(row).containsOnlyKeys("index" , "options" , "amountG");
        Map<String,Object> option = detail.read("$.analysis.confirmRows[0].options[1]");
        assertThat(option).containsOnlyKeys("value" , "name" , "kcalPer100g");
        assertThat(option).containsEntry("value" , "1").containsEntry("name" , "부대찌개");
        assertThat(decimal(option.get("kcalPer100g"))).isEqualByComparingTo("85");
        List<String> names = detail.read("$.analysis.confirmRows[1].options[*].name");
        assertThat(names).containsExactly("공기밥" , "잡곡밥" , "볶음밥");
        assertThat(detail.read("$.analysis.confirmRows[1].index" , Integer.class)).isEqualTo(1);
        assertThat(decimal(detail.read("$.analysis.confirmRows[1].amountG"))).isEqualByComparingTo("210");
    }

    // ---- 도움 메서드 ----

    // 앱처럼 글을 올린다 (확정 방식과 메모를 보낸다). 올린 글을 DB에서 꺼내 준다
    private Post upload(String confirmMode , String memo) throws Exception{
        MockMultipartHttpServletRequestBuilder request = multipart("/api/posts").file(photo)
                .param("nickname" , "앱고치기")
                .param("password" , PASSWORD)
                .param("confirmMode" , confirmMode);
        if(memo != null){
            request.param("memo" , memo);
        }
        mockMvc.perform(request).andExpect(status().isCreated());
        return postRepository.findAll(Sort.by(Sort.Direction.DESC , "id")).get(0);
    }

    // "내가 보고 확정"으로 올리고, 분석이 끝나 후보가 있는 상태로 만든다 (PostConfirmTest.uploadAndAnalyze와 같다.
    // 테스트에서는 뒤에서 도는 분석이 아직 확정되지 않은 이 글을 보지 못해 PENDING으로 남으므로 직접 끝난 상태로 만든다)
    private Post uploadAndAnalyze(List<CandidateItem> items) throws Exception{
        Post post = upload("USER" , null);
        FoodAnalysis analysis = analysisOf(post);
        FoodAnalysisResult first = new FoodCandidates(true , items , "MEDIUM" , "1인분 기준").firstAnswer();
        analysis.markDone(new FoodAnalyzerResponse(first , "test-model" , 1400 , 300) , jsonMapper.writeValueAsString(first.items()) , 3000);
        analysis.keepCandidates(jsonMapper.writeValueAsString(items));
        foodAnalysisRepository.save(analysis);
        return post;
    }

    private ResultActions memo(Post post , String body) throws Exception{
        return send("/api/posts/" + post.getId() + "/memo" , body);
    }

    private ResultActions delete(Post post , String body) throws Exception{
        return send("/api/posts/" + post.getId() + "/delete" , body);
    }

    private ResultActions confirm(Post post , String body) throws Exception{
        return send("/api/posts/" + post.getId() + "/confirm" , body);
    }

    private ResultActions send(String url , String body) throws Exception{
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // 앱이 보내는 본문들. 따옴표와 줄바꿈이 섞여도 바른 JSON이 되게 JsonMapper로 만든다
    private String memoForm(String memo , String password){
        Map<String,String> body = new LinkedHashMap<>();
        body.put("memo" , memo);
        body.put("password" , password);
        return jsonMapper.writeValueAsString(body);
    }

    private String passwordForm(String password){
        return jsonMapper.writeValueAsString(Map.of("password" , password));
    }

    // 확정 칸의 한 줄. null인 값은 보내지 않는다 (앱도 뺀 음식에는 양과 이름을 보내지 않아도 된다)
    private Map<String,String> food(String pick , String amount , String name){
        Map<String,String> food = new LinkedHashMap<>();
        food.put("pick" , pick);
        if(amount != null){
            food.put("amount" , amount);
        }
        if(name != null){
            food.put("name" , name);
        }
        return food;
    }

    @SafeVarargs
    private String confirmForm(String password , Map<String,String>... foods){
        Map<String,Object> body = new LinkedHashMap<>();
        body.put("password" , password);
        body.put("foods" , List.of(foods));
        return jsonMapper.writeValueAsString(body);
    }

    // names를 물으면 AI가 estimates로 답하게 한다 (사진은 무엇이 오든)
    private void aiEstimates(List<String> names , TypedEstimate... estimates){
        when(foodAnalyzer.estimateTyped(any() , eq(names)))
                .thenReturn(new TypedEstimatesResponse(new TypedEstimates(List.of(estimates)) , "test-model" , 1500 , 40));
    }

    // DB에 저장된 메모 (고친 값을 다시 읽는다)
    private String memoOf(Post post){
        entityManager.flush();
        entityManager.clear();
        return postRepository.findById(post.getId()).orElseThrow().getMemo();
    }

    private FoodAnalysis analysisOf(Post post){
        return foodAnalysisRepository.findById(post.getId()).orElseThrow();
    }

    private DocumentContext json(ResultActions result) throws Exception{
        return JsonPath.parse(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // 칸 문구들 [{"field":..., "message":...}]
    private List<Map<String,String>> fieldMessages(DocumentContext page){
        return page.read("$.fieldErrors");
    }

    private static BigDecimal decimal(Object number){
        return new BigDecimal(number.toString());
    }
}
