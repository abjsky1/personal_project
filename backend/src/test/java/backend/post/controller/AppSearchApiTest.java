package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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

import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalysisResult.FoodItem;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.entity.FoodTag;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.analysis.service.PostTagService;
import backend.post.model.dto.FeedFilter;
import backend.post.model.dto.PostSummary;
import backend.post.model.dto.SearchResult;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;
import backend.post.service.PostService;

// 앱의 피드 API에 검색어와 필터를 주면 웹의 검색, 필터와 같은 글을 같은 순서로 주는지 본다 (JM-123, 기획서 19.2)
// 개발 DB에 글이 이미 있어도 되도록, 기대값은 웹이 쓰는 PostService에서 가져오고, 이 테스트가 만든 글은 닉네임의 mark로 가려낸다
// @Transactional: 테스트마다 DB에 넣은 글과 태그를 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppSearchApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private PostTagService postTagService;

    @Autowired
    private PostService postService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 이 테스트가 만든 글의 닉네임에 넣는 표시 (a ~ f 여섯 글자. 개발 DB의 다른 글과 겹치지 않게)
    private final String mark = UUID.randomUUID().toString().replaceAll("[^a-f]" , "").concat("abcdef").substring(0 , 6);

    @Test
    void 검색은_웹_검색과_같은_글을_같은_순서로_주고_찾은_수도_같다() throws Exception{
        Long cheese = saveTagged("치즈 떡볶이" , 600);
        Long plain = saveTagged("떡볶이" , 500);
        saveTagged("김밥" , 300);

        // 1. 닉네임으로 찾기: 이 테스트의 글 셋
        assertSameAsWeb(mark);
        assertThat(total(json(get("/api/posts").param("q" , mark)))).isEqualTo(3);
        // 2. 음식 이름으로 찾기: 띄어쓰기를 보지 않는다 ("치즈떡볶이"로 "치즈 떡볶이"를 찾는다)
        DocumentContext found = assertSameAsWeb("치즈떡볶이");
        assertThat(idsOf(found)).contains(cheese).doesNotContain(plain);
        // 3. %와 _는 글자 그대로 찾는다 (LIKE의 "아무 글자"로 읽으면 모든 글이 나온다)
        assertSameAsWeb("%");
        assertSameAsWeb("_");
    }

    @Test
    void 필터는_웹_필터와_같은_글을_같은_순서로_준다() throws Exception{
        Long koreanSpicy = saveTagged("음식" , 500 , FoodTag.KOREAN , FoodTag.SPICY);
        Long chineseSpicy = saveTagged("음식" , 500 , FoodTag.CHINESE , FoodTag.SPICY);
        Long koreanMild = saveTagged("음식" , 500 , FoodTag.KOREAN , FoodTag.NOT_SPICY);

        // 같은 묶음 안은 "하나라도"(한식이나 중식), 묶음끼리는 "모두"(그리고 매움)
        DocumentContext app = json(get("/api/posts").param("tag" , "KOREAN" , "CHINESE" , "SPICY"));
        SearchResult web = postService.getFilteredFeed(FeedFilter.of(List.of("KOREAN" , "CHINESE" , "SPICY") , null , null) , 1);
        assertThat(idsOf(app)).isEqualTo(webIds(web));
        assertThat(total(app)).isEqualTo(web.total());
        assertThat(mine(app , koreanSpicy , chineseSpicy , koreanMild)).containsExactly(chineseSpicy , koreanSpicy);
    }

    @Test
    void 검색어와_필터를_함께_쓰면_둘_다_맞는_글이다() throws Exception{
        Long spicy = saveTagged("음식" , 500 , FoodTag.SPICY);
        saveTagged("음식" , 500 , FoodTag.NOT_SPICY);

        DocumentContext app = json(get("/api/posts").param("q" , mark).param("tag" , "SPICY"));

        assertSameAsWeb(app , mark , FeedFilter.of(List.of("SPICY") , null , null));
        assertThat(idsOf(app)).containsExactly(spicy);
        assertThat(total(app)).isEqualTo(1);
    }

    // 보이는 칼로리(확정한 글은 확정한 합계)가 최소 이상 최대 미만 (웹과 같다)
    @Test
    void 칼로리_범위는_최소_이상_최대_미만이고_확정한_글은_확정한_칼로리로_본다() throws Exception{
        Long at400 = saveTagged("음식" , 400);
        saveTagged("음식" , 800);
        Long confirmedDown = saveTagged("음식" , 1500);
        foodAnalysisRepository.confirmOnce(confirmedDown , "[]" , new BigDecimal("600") , BigDecimal.ONE , BigDecimal.ONE , BigDecimal.ONE ,
                false , Instant.now());

        DocumentContext app = json(get("/api/posts").param("q" , mark).param("kcalMin" , "400").param("kcalMax" , "800"));

        assertSameAsWeb(app , mark , FeedFilter.of(null , "400" , "800"));
        assertThat(idsOf(app)).containsExactly(confirmedDown , at400);
    }

    // 빈칸뿐인 검색어(NBSP 포함)와 모르는 값뿐인 필터는 조건이 없는 것과 같다 (웹은 피드로 보내고, 앱은 피드를 바로 준다)
    @Test
    void 빈칸뿐인_검색어와_모르는_필터는_조건_없는_피드와_같다() throws Exception{
        saveTagged("음식" , 500);
        DocumentContext feed = json(get("/api/posts"));

        DocumentContext blank = json(get("/api/posts").param("q" , " \u00A0 ").param("tag" , "PIZZA").param("kcalMin" , "450"));

        assertThat(idsOf(blank)).isEqualTo(idsOf(feed));
        assertThat(total(blank)).isEqualTo(total(feed));
    }

    // 조건이 없을 때 total은 피드의 글 수 (지운 글과 나만 보기 글(JM-115)은 빼고 센다)
    @Test
    void 조건이_없으면_total은_지우지_않은_글의_수다() throws Exception{
        Post deleted = postRepository.findById(saveTagged("음식" , 500)).orElseThrow();
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);

        Long active = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM posts WHERE status = 'ACTIVE' AND visibility = 'PUBLIC'" , Long.class);
        assertThat(total(json(get("/api/posts")))).isEqualTo(active);
    }

    // 검색 결과도 24개씩 나누고, 마지막 쪽 뒤의 번호는 빈 목록이다 (웹처럼 마지막 쪽으로 보내지 않는다. 앱은 빈 목록을 보고 그만 받는다)
    @Test
    void 검색_결과도_24개씩이고_마지막_쪽_뒤는_빈_목록이다() throws Exception{
        for(int i = 0; i < 25; i++){
            saveTagged("음식" , 500 , FoodTag.DRINK);
        }

        DocumentContext page1 = json(search(1));
        assertThat(idsOf(page1)).hasSize(24);
        assertThat(page1.read("$.totalPages" , Integer.class)).isEqualTo(2);
        assertThat(total(page1)).isEqualTo(25);
        assertThat(idsOf(json(search(2)))).hasSize(1);
        DocumentContext page3 = json(search(3));
        assertThat(idsOf(page3)).isEmpty();
        assertThat(page3.read("$.page" , Integer.class)).isEqualTo(3);
        assertThat(total(page3)).isEqualTo(25);
        // 검색어만 주면 필터 없는 검색 쿼리를 쓴다. 그쪽도 같다
        assertThat(idsOf(json(get("/api/posts").param("q" , mark).param("page" , "2")))).hasSize(1);
        DocumentContext queryOnly = json(get("/api/posts").param("q" , mark).param("page" , "3"));
        assertThat(idsOf(queryOnly)).isEmpty();
        assertThat(total(queryOnly)).isEqualTo(25);
    }

    @Test
    void 피드_한_쪽의_칸은_글_목록과_쪽_번호와_전체_쪽_수와_찾은_수다() throws Exception{
        Map<String,Object> root = json(get("/api/posts").param("q" , mark)).read("$");
        assertThat(root).containsOnlyKeys("posts" , "page" , "totalPages" , "total");
    }

    // 태그 목록은 웹의 필터 창과 같은 묶음, 같은 순서, 같은 이름이다. 모든 태그가 한 번씩 나온다
    @Test
    void 태그_목록은_웹_필터_창과_같은_묶음과_이름이고_모든_태그가_한_번씩_나온다() throws Exception{
        DocumentContext tags = json(get("/api/tags"));

        List<String> groups = tags.read("$.groups[*].label");
        assertThat(groups).containsExactly("종류" , "나라" , "주식" , "주재료" , "맵기" , "온도");
        List<String> values = tags.read("$.groups[*].tags[*].value");
        assertThat(values).containsExactlyInAnyOrderElementsOf(Arrays.stream(FoodTag.values()).map(FoodTag::name).toList());
        for(FoodTag tag : FoodTag.values()){
            List<String> labels = tags.read("$.groups[*].tags[?(@.value == '" + tag.name() + "')].label");
            assertThat(labels).containsExactly(tag.getLabel());
        }
        List<String> kind = tags.read("$.groups[0].tags[*].value");
        assertThat(kind).containsExactly("MEAL" , "SNACK" , "DRINK");
        assertThat(tags.read("$.kcalStep" , Integer.class)).isEqualTo(200);
        assertThat(tags.read("$.kcalTop" , Integer.class)).isEqualTo(3000);
    }

    // 같은 검색어로 앱 API와 웹 검색(PostService.search)을 불러 1쪽의 글과 찾은 수가 같은지 본다
    private DocumentContext assertSameAsWeb(String query) throws Exception{
        DocumentContext app = json(get("/api/posts").param("q" , query));
        assertSameAsWeb(app , query , FeedFilter.NONE);
        return app;
    }

    // 앱 API의 응답(app)이 같은 검색어와 필터의 웹 검색과 1쪽의 글, 찾은 수가 같은지 본다
    private void assertSameAsWeb(DocumentContext app , String query , FeedFilter filter){
        SearchResult web = postService.search(PostService.normalizeQuery(query) , filter , 1);
        assertThat(idsOf(app)).isEqualTo(webIds(web));
        assertThat(total(app)).isEqualTo(web.total());
    }

    // 이 테스트의 글을 음료 태그로 찾는 요청 (page쪽)
    private MockHttpServletRequestBuilder search(int page){
        return get("/api/posts").param("q" , mark).param("tag" , "DRINK").param("page" , String.valueOf(page));
    }

    // 닉네임에 mark, 분석은 DONE에 음식 하나(food, 칼로리 kcal), 태그 tags
    private Long saveTagged(String food , double kcal , FoodTag... tags){
        Post post = postRepository.save(new Post("앱검색" + mark , "hash" , null , "x.jpg" , "x-t.jpg" , null));
        FoodAnalysis analysis = new FoodAnalysis(post);
        FoodAnalysisResult result = new FoodAnalysisResult(true , List.of(new FoodItem(food , 100 , kcal , 10 , 10 , 10)) , "HIGH" , "");
        analysis.markDone(new FoodAnalyzerResponse(result , "test-model" , 100 , 10) , "[{\"name\":\"" + food + "\"}]" , 1000);
        foodAnalysisRepository.saveAndFlush(analysis);
        if(tags.length > 0){
            postTagService.replace(post.getId() , Set.of(tags));
        }
        return post.getId();
    }

    // 요청을 보내 200인지 본 뒤, 응답 JSON을 읽는다 (한글이 깨지지 않게 UTF-8로)
    private DocumentContext json(MockHttpServletRequestBuilder request) throws Exception{
        String body = mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.parse(body);
    }

    // 이 쪽의 글 번호를 순서대로
    private static List<Long> idsOf(DocumentContext feed){
        List<Number> ids = feed.read("$.posts[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    private static long total(DocumentContext feed){
        return feed.read("$.total" , Long.class);
    }

    private static List<Long> webIds(SearchResult web){
        return web.feed().posts().stream().map(PostSummary::id).toList();
    }

    // 찾은 글 가운데 이 테스트가 만든 글만, 찾은 순서대로 (개발 DB의 다른 글은 뺀다)
    private static List<Long> mine(DocumentContext feed , Long... ids){
        Set<Long> own = Set.of(ids);
        return idsOf(feed).stream().filter(own::contains).toList();
    }
}
