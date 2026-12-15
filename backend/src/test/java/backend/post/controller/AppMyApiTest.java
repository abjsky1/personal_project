package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.body.model.dto.CompChart;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostPhoto;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostPhotoRepository;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 앱의 내 글과 내 기록 API (JM-140)를 실제 요청과 실제 DB로 확인한다
// - 앱의 로그인 값(Authorization: Bearer)으로만 회원을 알아보고, 없거나 끝났으면 401 LOGIN_EXPIRED (웹의 로그인 쿠키로는 열리지 않는다)
// - 내 글은 웹의 내 글과 같은 글(지우지 않은 내 글, 공개와 나만 보기, 최신순)이고, 카드는 앱 피드와 같은 모양에 끼니와 나만 보기가 붙는다
// - 내 기록은 웹의 내 기록과 같은 계산(MyDay, DayCompare, CompTarget)을 웹 화면처럼 반올림한 정수로 준다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppMyApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.64" , "JmTest/1.0");
    private static final String ENDED = "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private PostPhotoRepository postPhotoRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private ImageStorage imageStorage;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 앱의_로그인_값이_없거나_끝났으면_401이고_웹의_로그인_쿠키로는_열리지_않는다() throws Exception{
        Member member = saveMember("jmappmy00" , "앱내것영");
        String web = loginService.start(member.getId() , true , REQUESTER);

        for(String path : new String[] {"/api/me/posts", "/api/me/days"}){
            expired(mockMvc.perform(get(path)));
            expired(mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION , "Bearer " + "0".repeat(64))));
            // 쿠키는 브라우저가 저절로 싣는다: 앱의 주소는 머리글로만 회원을 알아본다 (AppLoginReader)
            expired(mockMvc.perform(get(path).cookie(new Cookie("jm_login" , web))));
            // 같은 로그인 값을 머리글에 실으면 열린다 (앱의 로그인 값은 웹의 로그인과 같은 값이다)
            mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION , "Bearer " + web)).andExpect(status().isOk());
        }
    }

    @Test
    void 내_글은_나만_보기를_넣은_내_글만_최신순으로_주고_카드에_끼니가_붙는다() throws Exception{
        Member owner = saveMember("jmappmy01" , "앱내글하나");
        Member other = saveMember("jmappmy01b" , "남의앱내글");
        LocalDate day = MealDay.today().minusDays(1);
        Post lunch = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        Post dinner = saveMemberPost(owner , Meal.DINNER , day , PostVisibility.PRIVATE);
        Post deleted = saveMemberPost(owner , Meal.SNACK , day , PostVisibility.PUBLIC);
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);
        saveMemberPost(other , Meal.LUNCH , day , PostVisibility.PUBLIC);
        done(lunch , "512.5" , "60" , "20" , "15");
        // 점심 글은 사진 세 장 (JM-152): 둘째, 셋째 장은 post_photos에 있다
        postPhotoRepository.save(new PostPhoto(lunch.getId() , 2 , "jmappmy01-2.jpg"));
        postPhotoRepository.save(new PostPhoto(lunch.getId() , 3 , "jmappmy01-3.jpg"));
        entityManager.flush();
        entityManager.clear();

        MvcResult result = me("/api/me/posts" , owner)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(result);

        // 지운 글과 남의 글은 없고, 나만 보기 글은 있다 (최신순)
        assertThat(ids(json)).containsExactly(dinner.getId() , lunch.getId());
        assertThat(json.<Integer>read("$.page")).isEqualTo(1);
        assertThat(json.<Integer>read("$.totalPages")).isEqualTo(1);
        assertThat(json.<Integer>read("$.total")).isEqualTo(2);

        // 카드는 앱 피드와 같은 칸에 끼니와 나만 보기 (JM-140)
        Map<String,Object> dinnerCard = json.read("$.posts[0]");
        assertThat(dinnerCard).containsOnlyKeys("id" , "nickname" , "thumbnailPath" , "photoHeld" , "analysisStatus" , "totalKcal" ,
                "likeCount" , "commentCount" , "viewCount" , "createdAt" , "mealLabel" , "privatePost" , "photoCount");
        assertThat(dinnerCard).containsEntry("nickname" , "앱내글하나").containsEntry("mealLabel" , "저녁").containsEntry("privatePost" , true)
                .containsEntry("analysisStatus" , "PENDING").containsEntry("totalKcal" , null)
                .containsEntry("thumbnailPath" , "/images/" + dinner.getThumbnailKey())
                .containsEntry("photoCount" , 1);
        Map<String,Object> lunchCard = json.read("$.posts[1]");
        assertThat(lunchCard).containsEntry("mealLabel" , "점심").containsEntry("privatePost" , false).containsEntry("analysisStatus" , "DONE")
                .containsEntry("photoCount" , 3);
        assertThat(new BigDecimal(lunchCard.get("totalKcal").toString())).isEqualByComparingTo("512.5");

        // 마지막 쪽 뒤의 번호는 빈 목록 (앱 피드와 같다: 마지막 쪽을 다시 주지 않는다)
        DocumentContext after = json(me("/api/me/posts?page=2" , owner).andExpect(status().isOk()).andReturn());
        assertThat(after.<List<Object>>read("$.posts")).isEmpty();
        assertThat(after.<Integer>read("$.page")).isEqualTo(2);
        assertThat(after.<Integer>read("$.total")).isEqualTo(2);

        // 피드에는 공개 글만 있고, 같은 카드에 끼니가 붙는다 (웹 피드의 끼니 표시와 같다)
        DocumentContext feed = json(mockMvc.perform(get("/api/posts")).andExpect(status().isOk()).andReturn());
        assertThat(ids(feed)).contains(lunch.getId()).doesNotContain(dinner.getId());
        List<Map<String,Object>> lunchInFeed = feed.read("$.posts[?(@.id == " + lunch.getId() + ")]");
        assertThat(lunchInFeed.get(0)).containsEntry("mealLabel" , "점심").containsEntry("privatePost" , false);
    }

    @Test
    void 내_기록은_웹의_내_기록과_같은_계산을_반올림한_정수로_준다() throws Exception{
        Member owner = saveMember("jmappmy02" , "앱내기록둘");
        LocalDate day = MealDay.today().minusDays(3);
        Post lunchAi = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        Post lunchReal = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        Post dinnerPending = saveMemberPost(owner , Meal.DINNER , day , PostVisibility.PUBLIC);
        Post breakfastPrivate = saveMemberPost(owner , Meal.BREAKFAST , day , PostVisibility.PRIVATE);
        // 500.5는 웹 화면처럼 0.5를 짝수 쪽으로 반올림해 500이다 (HALF_UP이면 501)
        done(lunchAi , "500.5" , "60" , "20" , "15");
        done(lunchReal , "800" , "90" , "40" , "30");
        confirm(lunchReal , "400" , "50" , "30" , "10");
        done(breakfastPrivate , "300" , "40" , "10" , "10");
        entityManager.clear();

        MvcResult result = me("/api/me/days?date=" + day , owner)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(result);

        // 보내는 칸은 이것뿐이다
        Map<String,Object> root = json.read("$");
        assertThat(root).containsOnlyKeys("day" , "dayLabel" , "today" , "previousDay" , "nextDay" , "totalKcal" , "carbsG" , "proteinG" , "fatG" ,
                "carbsPercent" , "proteinPercent" , "fatPercent" , "countedCount" , "aiCount" , "uncountedCount" , "meals" , "compare" , "targetName" ,
                "comp" , "bodyHint" , "hasBody");
        assertThat(root).containsEntry("day" , day.toString()).containsEntry("today" , false)
                .containsEntry("previousDay" , day.minusDays(1).toString()).containsEntry("nextDay" , day.plusDays(1).toString());
        assertThat((String) root.get("dayLabel")).matches("\\d{1,2}월 \\d{1,2}일 \\(.\\)");

        // 500.5(AI) + 400(확정한 값, AI의 800이 아니라) + 300(나만 보기도 내 기록에는 들어간다) = 1,200.5 → 1,200
        assertThat(root).containsEntry("totalKcal" , 1200).containsEntry("carbsG" , 150).containsEntry("proteinG" , 60).containsEntry("fatG" , 35);
        // 에너지로: 탄수화물 600, 단백질 240, 지방 315 kcal (합 1,155)
        assertThat(root).containsEntry("carbsPercent" , 52).containsEntry("proteinPercent" , 21).containsEntry("fatPercent" , 27);
        assertThat(root).containsEntry("countedCount" , 3).containsEntry("aiCount" , 2).containsEntry("uncountedCount" , 1);

        // 끼니 차례와 끼니별 칼로리 (점심 900.5 → 900, 분석 중인 저녁은 0)
        assertThat(json.<List<String>>read("$.meals[*].label")).containsExactly("아침" , "점심" , "저녁");
        assertThat(json.<List<Integer>>read("$.meals[*].kcal")).containsExactly(300 , 900 , 0);
        Map<String,Object> ai = json.read("$.meals[1].items[0]");
        assertThat(ai).containsOnlyKeys("postId" , "thumbnailPath" , "photoHeld" , "kcal" , "shownBy" , "note" , "privatePost");
        assertThat(((Number) ai.get("postId")).longValue()).isEqualTo(lunchAi.getId());
        assertThat(ai).containsEntry("kcal" , 500).containsEntry("shownBy" , "AI").containsEntry("note" , null).containsEntry("photoHeld" , false)
                .containsEntry("thumbnailPath" , "/images/" + lunchAi.getThumbnailKey());
        assertThat(json.<Map<String,Object>>read("$.meals[1].items[1]")).containsEntry("kcal" , 400).containsEntry("shownBy" , "REAL");
        Map<String,Object> pending = json.read("$.meals[2].items[0]");
        assertThat(((Number) pending.get("postId")).longValue()).isEqualTo(dinnerPending.getId());
        assertThat(pending).containsEntry("kcal" , null).containsEntry("shownBy" , null).containsEntry("note" , "분석 중");
        assertThat(json.<Boolean>read("$.meals[0].items[0].privatePost")).isTrue();

        // 몸 정보가 없으면 견주지 않고, 무엇을 넣으면 되는지 안내한다
        assertThat(root).containsEntry("compare" , null).containsEntry("targetName" , null).containsEntry("comp" , null).containsEntry("hasBody" , false);
        assertThat((String) root.get("bodyHint")).isNotBlank();
    }

    @Test
    void 몸_정보가_있으면_오늘을_권장량과_견준다() throws Exception{
        Member owner = saveMember("jmappmy03" , "앱견주기셋");
        // 40세 남 173.4 cm 68.0 kg, 근력운동 주 2회 이상, 감량: 유지 2,500에서 2,000 kcal, 단백질 109 g은 21.8%라 위 끝 22% (BodyScreensTest와 같은 값)
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, strength_training, goal, consented_at, updated_at)"
                + " values (?, 'MALE', ?, 173.4, 68.0, true, 'LOSE', ?, ?)" , owner.getId() , MealDay.today().getYear() - 40 ,
                Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        Post lunch = saveMemberPost(owner , Meal.LUNCH , MealDay.currentDay() , PostVisibility.PUBLIC);
        done(lunch , "500" , "60" , "30" , "15");
        entityManager.clear();

        // 날짜가 없으면 먹은 날로 치는 오늘
        DocumentContext json = json(me("/api/me/days" , owner).andExpect(status().isOk()).andReturn());
        assertThat(json.<Boolean>read("$.today")).isTrue();
        assertThat(json.<String>read("$.nextDay")).isNull();
        assertThat(json.<String>read("$.targetName")).isEqualTo("감량 목표");
        assertThat(json.<Boolean>read("$.hasBody")).isTrue();
        // 측정이 없으면 체성분 기준 줄이 없다
        assertThat(json.<Object>read("$.comp")).isNull();

        // 견주기는 웹의 DayCompare 그대로다 (칸 이름이 바뀌면 앱도 바꿔야 해서 이름을 본다)
        Map<String,Object> compare = json.read("$.compare");
        assertThat(compare).containsOnlyKeys("counted" , "eatenKcal" , "targetKcal" , "kcalPercent" , "kcalBar" , "kcalStatus" , "kcalLine" , "macros" ,
                "lackLine");
        assertThat(compare).containsEntry("counted" , true).containsEntry("eatenKcal" , 500).containsEntry("targetKcal" , 2000)
                .containsEntry("kcalPercent" , 25).containsEntry("kcalBar" , 25)
                // 오늘은 하루가 끝나지 않아서 한 마디가 없고, 남은 칼로리를 알려 준다
                .containsEntry("kcalStatus" , null).containsEntry("kcalLine" , "목표까지 1,500 kcal 남았어요")
                // 단백질은 권장 109 g의 28%, 탄수화물은 130 g의 46%라 단백질 하나만
                .containsEntry("lackLine" , "단백질이 지금까지 30 g, 권장 109 g까지 79 g 남았어요");
        Map<String,Object> protein = json.read("$.compare.macros[1]");
        assertThat(protein).containsOnlyKeys("name" , "grams" , "percent" , "from" , "to" , "dot" , "status" , "gramTarget" , "lacking");
        // 에너지로: 탄수화물 240, 단백질 120, 지방 135 kcal (합 495) → 단백질 24%
        assertThat(protein).containsEntry("name" , "단백질").containsEntry("grams" , 30).containsEntry("percent" , 24).containsEntry("dot" , 24)
                .containsEntry("from" , 10).containsEntry("to" , 22).containsEntry("gramTarget" , "109 g 이상")
                .containsEntry("status" , null).containsEntry("lacking" , false);
        assertThat(json.<List<String>>read("$.compare.macros[*].name")).containsExactly("탄수화물" , "단백질" , "지방");
        assertThat(json.<String>read("$.compare.macros[2].gramTarget")).isNull();
    }

    @Test
    void 체성분_측정이_있으면_체성분_기준_줄을_준다() throws Exception{
        Member owner = saveMember("jmappmy04" , "앱체성분넷");
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, consented_at, updated_at)"
                + " values (?, 'MALE', ?, 173.4, 68.0, ?, ?)" , owner.getId() , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) ,
                Timestamp.from(Instant.now()));
        // 제지방량 54.5 kg → (370 + 21.6 × 54.5) × 1.5 = 2,320.8 → 2,321 kcal (BodyScreensTest와 같은 값)
        LocalDate measured = MealDay.today().minusDays(3);
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, device_model, weight_kg, skeletal_muscle_kg, body_fat_kg, body_fat_pct,"
                + " fat_free_mass_kg, source, created_at, updated_at) values (?, ?, 'InBody270S', 69.0, 30.8, 14.5, 21.0, 54.5, 'MANUAL', ?, ?)" ,
                owner.getId() , Timestamp.valueOf(measured.atTime(9 , 30)) , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        Post lunch = saveMemberPost(owner , Meal.LUNCH , MealDay.currentDay() , PostVisibility.PUBLIC);
        done(lunch , "500" , "60" , "30" , "15");
        entityManager.clear();

        DocumentContext json = json(me("/api/me/days" , owner).andExpect(status().isOk()).andReturn());
        Map<String,Object> comp = json.read("$.comp");
        assertThat(comp).containsOnlyKeys("kcal" , "percent" , "bar" , "measuredLabel");
        // 500 / 2,321 = 21.5% → 22
        assertThat(comp).containsEntry("kcal" , 2321).containsEntry("percent" , 22).containsEntry("bar" , 22)
                .containsEntry("measuredLabel" , CompChart.dayLabel(measured , MealDay.today().getYear()));
        // 감량하지 않으면 권장량의 이름은 "권장량"
        assertThat(json.<String>read("$.targetName")).isEqualTo("권장량");
    }

    @Test
    void 내_기록의_날짜가_없거나_틀리거나_앞날이면_오늘이다() throws Exception{
        Member owner = saveMember("jmappmy05" , "앱날짜다섯");

        // 아주 먼 옛날(LocalDate.MIN과 2000년 전)도 500이 아니라 오늘로 (웹의 내 기록과 같은 규칙)
        for(String date : new String[] {null, "abc", MealDay.today().plusDays(5).toString(), "-999999999-01-01", "1999-12-31"}){
            MockHttpServletRequestBuilder request = get("/api/me/days").header(HttpHeaders.AUTHORIZATION , bearer(owner));
            if(date != null){
                request = request.param("date" , date);
            }
            DocumentContext json = json(mockMvc.perform(request).andExpect(status().isOk()).andReturn());
            // 먹은 날로 치는 오늘: 새벽 5시 전이면 어제 (방금 올린 야식이 있는 날)
            assertThat(json.<String>read("$.day")).isEqualTo(MealDay.currentDay().toString());
            assertThat(json.<Boolean>read("$.today")).isTrue();
            assertThat(json.<String>read("$.nextDay")).isNull();
            assertThat(json.<List<Object>>read("$.meals")).isEmpty();
        }
    }

    @Test
    void 나만_보기_글의_사진은_앱의_로그인_값으로_글쓴_회원에게만_보내고_남기지_않는다() throws Exception{
        Member owner = saveMember("jmappmy07" , "앱내것칠");
        Member other = saveMember("jmappmy07b" , "앱남의칠");
        Post mine = saveMemberPost(owner , Meal.DINNER , LocalDate.now() , PostVisibility.PRIVATE);
        Post open = saveMemberPost(owner , Meal.LUNCH , LocalDate.now() , PostVisibility.PUBLIC);
        String ownerToken = bearer(owner);

        // 글쓴 회원의 앱: 본 사진과 썸네일 모두 받고, 기기에 남기지 않게 no-store
        for(String key : List.of(mine.getImageKey() , mine.getThumbnailKey())){
            mockMvc.perform(get("/images/" + key).header(HttpHeaders.AUTHORIZATION , ownerToken))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                    .andExpect(header().string("Cache-Control" , Matchers.containsString("no-store")));
        }
        // 다른 회원의 앱, 끝난 로그인 값, Bearer가 아닌 머리글, 머리글 없음: 모두 없는 사진 (401이 아니라 404)
        for(String who : new String[] {bearer(other) , "Bearer " + "0".repeat(64) , "Basic abc"}){
            mockMvc.perform(get("/images/" + mine.getImageKey()).header(HttpHeaders.AUTHORIZATION , who)).andExpect(status().isNotFound());
        }
        mockMvc.perform(get("/images/" + mine.getImageKey())).andExpect(status().isNotFound());
        // 로그아웃한 앱의 값으로는 받지 못한다
        loginService.logout(ownerToken.substring("Bearer ".length()) , REQUESTER);
        mockMvc.perform(get("/images/" + mine.getImageKey()).header(HttpHeaders.AUTHORIZATION , ownerToken)).andExpect(status().isNotFound());
        // 공개 글의 사진은 머리글이 있어도 전과 같이 1년 저장
        mockMvc.perform(get("/images/" + open.getImageKey()).header(HttpHeaders.AUTHORIZATION , bearer(other)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control" , Matchers.containsString("immutable")));
    }

    @Test
    void 나만_보기_글의_분석_상태는_앱의_로그인_값으로_글쓴_회원에게만_알려_준다() throws Exception{
        Member owner = saveMember("jmappmy08" , "앱분석팔");
        Member other = saveMember("jmappmy08b" , "앱남의팔");
        Post mine = saveMemberPost(owner , Meal.DINNER , LocalDate.now() , PostVisibility.PRIVATE);
        Post open = saveMemberPost(owner , Meal.LUNCH , LocalDate.now() , PostVisibility.PUBLIC);
        String ownerToken = bearer(owner);
        String path = "/api/posts/" + mine.getId() + "/analysis";

        // 글쓴 회원의 앱은 분석 상태를 받는다 (앱의 글 상세는 분석 중인 글이면 2초마다 묻는다, JM-130)
        MvcResult result = mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION , ownerToken)).andExpect(status().isOk()).andReturn();
        assertThat(json(result).<String>read("$.status")).isEqualTo("PENDING");
        // 다른 회원의 앱, 틀린 로그인 값, 머리글 없음: 모두 없는 글과 같은 404 (401이 아니다)
        for(String who : new String[] {bearer(other) , "Bearer " + "0".repeat(64)}){
            mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION , who)).andExpect(status().isNotFound());
        }
        mockMvc.perform(get(path)).andExpect(status().isNotFound());
        // 로그아웃한 앱의 값으로는 받지 못한다
        loginService.logout(ownerToken.substring("Bearer ".length()) , REQUESTER);
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION , ownerToken)).andExpect(status().isNotFound());
        // 공개 글은 전처럼 누구나 받는다
        mockMvc.perform(get("/api/posts/" + open.getId() + "/analysis")).andExpect(status().isOk());
    }

    @Test
    void 사진을_가린_글은_내_기록과_내_글에서_썸네일_주소_없이_가렸다고만_준다() throws Exception{
        Member owner = saveMember("jmappmy06" , "앱가림여섯");
        LocalDate day = MealDay.today().minusDays(2);
        Post held = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        // AI가 음식이 아니라고 보았고 운영자가 아직 사진을 올리지 않은 글 (JM-80)
        jdbcTemplate.update("update food_analyses set status = 'NOT_FOOD' where post_id = ?" , held.getId());
        entityManager.clear();

        DocumentContext days = json(me("/api/me/days?date=" + day , owner).andExpect(status().isOk()).andReturn());
        Map<String,Object> item = days.read("$.meals[0].items[0]");
        assertThat(((Number) item.get("postId")).longValue()).isEqualTo(held.getId());
        assertThat(item).containsEntry("photoHeld" , true).containsEntry("thumbnailPath" , null).containsEntry("kcal" , null);
        DocumentContext posts = json(me("/api/me/posts" , owner).andExpect(status().isOk()).andReturn());
        assertThat(posts.<Map<String,Object>>read("$.posts[0]")).containsEntry("photoHeld" , true).containsEntry("thumbnailPath" , null);
    }

    @Test
    void 내_글의_쪽_번호가_0이나_음수면_1쪽이고_숫자가_아니면_400이다() throws Exception{
        Member owner = saveMember("jmappmy09" , "앱쪽번호구");
        Post post = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        entityManager.clear();
        String token = bearer(owner);

        for(String page : new String[] {"0" , "-3"}){
            MvcResult result = mockMvc.perform(get("/api/me/posts").param("page" , page).header(HttpHeaders.AUTHORIZATION , token))
                    .andExpect(status().isOk()).andReturn();
            assertThat(json(result).<Integer>read("$.page")).isEqualTo(1);
            assertThat(ids(json(result))).containsExactly(post.getId());
        }
        mockMvc.perform(get("/api/me/posts").param("page" , "abc").header(HttpHeaders.AUTHORIZATION , token)).andExpect(status().isBadRequest());
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 사진 파일까지 저장한 회원의 글과 분석 기록 (분석 중)
    private Post saveMemberPost(Member member , Meal meal , LocalDate eatenOn , PostVisibility visibility){
        Post post = Post.byMember(member.getId() , member.getNickname() , visibility , new MealDay(meal , eatenOn) , null ,
                imageStorage.saveJpeg(TestImages.jpeg(40 , 40)) , imageStorage.saveJpeg(TestImages.jpeg(20 , 20)) , null);
        Post saved = postRepository.saveAndFlush(post);
        foodAnalysisRepository.saveAndFlush(new FoodAnalysis(saved));
        return saved;
    }

    // 분석이 끝난 것으로: AI의 첫 답 (칼로리, 탄수화물, 단백질, 지방)
    private void done(Post post , String kcal , String carbs , String protein , String fat){
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = ?, carbs_g = ?, protein_g = ?, fat_g = ? where post_id = ?" ,
                new BigDecimal(kcal) , new BigDecimal(carbs) , new BigDecimal(protein) , new BigDecimal(fat) , post.getId());
    }

    // 글쓴이가 고쳐서 확정한 값 (JM-74)
    private void confirm(Post post , String kcal , String carbs , String protein , String fat){
        jdbcTemplate.update("update food_analyses set confirmed_total_kcal = ?, confirmed_carbs_g = ?, confirmed_protein_g = ?,"
                + " confirmed_fat_g = ?, confirmed_at = ? where post_id = ?" , new BigDecimal(kcal) , new BigDecimal(carbs) , new BigDecimal(protein) ,
                new BigDecimal(fat) , Timestamp.from(Instant.now()) , post.getId());
    }

    // 앱처럼 로그인 값을 머리글에 실어 부른다
    private ResultActions me(String path , Member member) throws Exception{
        return mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION , bearer(member)));
    }

    private String bearer(Member member){
        return "Bearer " + loginService.start(member.getId() , true , REQUESTER);
    }

    // 오류 JSON: 401과 LOGIN_EXPIRED, 문구 (모양은 다른 오류와 같다: code, message, traceId)
    private void expired(ResultActions result) throws Exception{
        MvcResult done = result.andExpect(status().isUnauthorized()).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , "LOGIN_EXPIRED").containsEntry("message" , ENDED);
    }

    // 카드 목록의 글 번호 (JSON의 숫자는 Integer로 읽히므로 Long으로 맞춘다)
    private static List<Long> ids(DocumentContext json){
        List<Number> ids = json.read("$.posts[*].id");
        return ids.stream().map(Number::longValue).toList();
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
