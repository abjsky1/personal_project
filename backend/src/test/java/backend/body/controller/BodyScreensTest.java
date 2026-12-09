package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;

// 몸 정보와 권장량의 화면(JSP)을 실제 Tomcat으로 끝까지 그려 본다 (JM-116, 목표는 JM-117, 체성분은 JM-118)
// BodyPagesTest는 MockMvc라 JSP를 그리지 않는다. 새 화면과 새 EL 식은 여기서 200과 보이는 글자를 본다 (JM-51에서 정한 방법)
// 실제 서버가 받은 요청은 테스트와 다른 트랜잭션이라 만든 회원, 몸 정보, 글은 @AfterEach에서 지운다
// @TestPropertySource를 MealScreensTest와 똑같이 두어 같은 서버(스프링 컨텍스트)를 같이 쓴다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.admin.token=test-admin-token")
class BodyScreensTest {

    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.65" , "JmTest/1.0");

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private ImageStorage imageStorage;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final HttpClient client = HttpClient.newHttpClient();

    private Long memberId;
    private final List<Long> postIds = new ArrayList<>();

    @AfterEach
    void cleanUp(){
        for(Long postId : postIds){
            jdbcTemplate.update("delete from post_tags where post_id = ?" , postId);
            jdbcTemplate.update("delete from food_analyses where post_id = ?" , postId);
            jdbcTemplate.update("delete from posts where id = ?" , postId);
        }
        if(memberId != null){
            jdbcTemplate.update("delete from member_bodies where member_id = ?" , memberId);
            jdbcTemplate.update("delete from body_compositions where member_id = ?" , memberId);
            jdbcTemplate.update("delete from member_logins where member_id = ?" , memberId);
            jdbcTemplate.update("delete from user_events where member_id = ?" , memberId);
            jdbcTemplate.update("delete from members where id = ?" , memberId);
        }
    }

    @Test
    void 몸_화면과_권장량을_견준_내_기록과_피드의_오늘_한_줄이_끝까지_그려진다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmbodyscr1" , "jmbodyscr1@example.com" , passwordEncoder.encode("jjikmuk-1234") ,
                "화면몸"));
        memberId = member.getId();
        String login = "jm_login=" + loginService.start(memberId , true , REQUESTER);

        // 몸 정보가 없을 때: 권장량 없음, 동의 칸, 탭 넷
        Response empty = get("/me/body" , login);
        assertThat(empty.status()).isEqualTo(200);
        assertThat(empty.body()).contains("아직 권장량이 없어요" , "name=\"consent\"" , "하루 대부분 앉아서 지내요" , "주 150 ~ 300분" ,
                "href=\"/me/body\" class=\"active\"" , ">계정</a>");
        assertThat(get("/me/days" , login).body()).contains("몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요" , "몸 정보 넣기");

        // 성별과 출생 연도 (40세 여자): 표의 값 1,900 kcal
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, consented_at, updated_at) values (?, 'FEMALE', ?, ?, ?)" ,
                memberId , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        Response table = get("/me/body" , login);
        assertThat(table.status()).isEqualTo(200);
        assertThat(table.body()).contains("1,900" , "30 ~ 49세 여자" , "키와 몸무게를 넣으면 내 몸에 맞춰져요" , "몸 정보 지우기" , "몸 정보에 동의했어요")
                .doesNotContain("name=\"consent\"");

        // 지난 날의 점심 1,000 kcal: 1,000 / 1,900 kcal, 적어요, 탄수화물 120 g은 130 g보다 적어 부족해요
        LocalDate day = MealDay.today().minusDays(2);
        Post lunch = savePost(member , Meal.LUNCH , day);
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = 1000, carbs_g = 120, protein_g = 40, fat_g = 30 where post_id = ?" ,
                lunch.getId());
        Response myDay = get("/me/days?date=" + day , login);
        assertThat(myDay.status()).isEqualTo(200);
        assertThat(myDay.body()).contains("1,000" , "/ 1,900 kcal" , "적어요" , "부족해요" , "macro-range" , "(50 ~ 65%)" , "키와 몸무게를 넣으면");

        // 오늘의 글이 있으면 내 기록은 남은 칼로리, 피드 맨 위에는 오늘 한 줄
        Post today = savePost(member , Meal.DINNER , MealDay.currentDay());
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = 700, carbs_g = 90, protein_g = 20, fat_g = 25 where post_id = ?" ,
                today.getId());
        assertThat(get("/me/days" , login).body()).contains("목표까지 1,200 kcal 남았어요" , "단백질이 지금까지 20 g");
        Response feed = get("/" , login);
        assertThat(feed.status()).isEqualTo(200);
        assertThat(feed.body()).contains("오늘 지금까지 <strong>700 kcal</strong> / 권장 1,900 kcal");
        assertThat(feed.cacheControl()).contains("no-store");
    }

    @Test
    void 목표를_고르면_몸_화면과_내_기록과_피드가_목표의_값으로_그려진다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmbodyscr2" , "jmbodyscr2@example.com" , passwordEncoder.encode("jjikmuk-1234") ,
                "화면목표"));
        memberId = member.getId();
        String login = "jm_login=" + loginService.start(memberId , true , REQUESTER);

        // 40세 남 173.4 cm 68.0 kg, 근력운동 주 2회 이상, 감량: 유지 2,500에서 2,000 kcal, 단백질 109 g은 21.8%라 위 끝 22%
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, strength_training, goal, consented_at, updated_at)"
                + " values (?, 'MALE', ?, 173.4, 68.0, true, 'LOSE', ?, ?)" , memberId , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) ,
                Timestamp.from(Instant.now()));
        Response body = get("/me/body" , login);
        assertThat(body.status()).isEqualTo(200);
        assertThat(body.body()).contains("<strong>2,000</strong> kcal <span class=\"body-goal\">감량</span>" , "단백질 109 g 이상" , "단백질 10 ~ 22%" ,
                "2,500 kcal에서 500 kcal 줄였어요" , "22%까지" , "value=\"LOSE\" checked=\"checked\"" , "근육 늘리기")
                .doesNotContain("0.9125 g이에요.</p>");

        // 내 기록: 글이 없는 날은 목표만, 오늘 글이 있으면 목표까지 남은 칼로리와 넓힌 단백질 띠
        assertThat(get("/me/days" , login).body()).contains("하루 감량 목표 2,000 kcal");
        Post today = savePost(member , Meal.LUNCH , MealDay.currentDay());
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = 500, carbs_g = 60, protein_g = 30, fat_g = 15 where post_id = ?" ,
                today.getId());
        assertThat(get("/me/days" , login).body()).contains("/ 2,000 kcal" , "목표까지 1,500 kcal 남았어요" , "(10 ~ 22%)");
        assertThat(get("/" , login).body()).contains("오늘 지금까지 <strong>500 kcal</strong> / 감량 목표 2,000 kcal");
    }

    @Test
    void 체성분의_입력_화면과_몸_화면의_그래프와_목록과_내_기록의_둘째_줄이_끝까지_그려진다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmbodyscr3" , "jmbodyscr3@example.com" , passwordEncoder.encode("jjikmuk-1234") ,
                "화면체성분"));
        memberId = member.getId();
        String login = "jm_login=" + loginService.start(memberId , true , REQUESTER);
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, consented_at, updated_at)"
                + " values (?, 'MALE', ?, 173.4, 68.0, ?, ?)" , memberId , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) ,
                Timestamp.from(Instant.now()));

        // 측정이 없을 때: 입력 화면에 동의 칸, 접어 둔 묶음 둘
        Response empty = get("/me/body/compositions/new" , login);
        assertThat(empty.status()).isEqualTo(200);
        assertThat(empty.body()).contains("체성분 직접 입력" , "name=\"consent\"" , "type=\"date\"" , "type=\"time\"" , "연구항목 (제지방량" , "더 보기 (체수분")
                .doesNotContain("<details class=\"comp-more\" open");
        assertThat(get("/me/body" , login).body()).contains("아직 넣은 측정이 없어요" , "href=\"/me/body/compositions/new\"");

        // 측정 둘: 11월 1일 (기종 칸에 꺾쇠가 든 값, 화면은 글자로 보여야 한다), 12월 1일 (체수분 합이 어긋난 채 "이대로 저장"한 줄)
        // 최근 측정의 제지방량 54.5 kg → (370 + 21.6 × 54.5) × 1.5 = 2,320.8 → 2,321 kcal
        insertComp("2026-11-01 00:00:00" , "<i>x</i>" , "70.0" , "30.0" , null , "22.0" , "54.6" , null , null , null , "fatFreeMassKg" , null);
        insertComp("2026-12-01 09:30:00" , "InBody270S" , "69.0" , "30.8" , "14.5" , "21.0" , "54.5" , "41.0" , "10.7" , "3.77" , "fatFreeMassKg,bodyFatPct" , "1");
        Response body = get("/me/body" , login);
        assertThat(body.status()).isEqualTo(200);
        assertThat(body.body()).contains("체성분 기준 하루 <strong>2,321</strong> kcal" , "제지방량 54.5 kg으로 구함" , "PAL 1.5를 곱했어요" , "<polyline points=\"" ,
                "체중</span> <strong>69.0 kg</strong>" , "보다 -1.0 kg" , "comp-flag-tag\">확인" , "InBody270S" , "&lt;i&gt;x&lt;/i&gt;" ,
                "체성분 측정 2개를 모두 지울게요" , "체성분 모두 지우기").doesNotContain("<i>x</i>");

        // 고치기 화면: 저장한 값으로 다시 맞춰 본 노란 칸, 계산한 칸, 이대로 저장, 측정 지우기
        Long id = jdbcTemplate.queryForObject("select id from body_compositions where member_id = ? and device_model = 'InBody270S'" , Long.class , memberId);
        Response edit = get("/me/body/compositions/" + id , login);
        assertThat(edit.status()).isEqualTo(200);
        assertThat(edit.body()).contains("결과지와 한 번 더 확인해 주세요" , "(합 69.97 kg)이 체중(69 kg)과" , "comp-field comp-flag" , "확인</span>" ,
                "비워 두어 계산한 값: 54.5 kg" , "비워 두어 계산한 값: 21.0%" , "이대로 저장" , "측정 지우기" , "<details class=\"comp-more\" open")
                .doesNotContain("name=\"consent\"");

        // 틀린 값을 보내면 칸마다 문구 (양식 토큰은 쿠키와 칸에 같은 값)
        Response wrong = post("/me/body/compositions" , login , "measuredDate=2026-12-02&bodyFatPct=80&waistHipRatio=3");
        assertThat(wrong.status()).isEqualTo(200);
        assertThat(wrong.body()).contains("체지방률은 3 ~ 70% 사이로, 소수 첫째 자리까지 적어 주세요." , "복부지방률은 0.5 ~ 1.5 사이로, 소수 둘째 자리까지 적어 주세요.");

        // 내 기록: 오늘 1,500 kcal → 권장 2,500의 60%, 체성분 기준 2,321의 65%
        Post today = savePost(member , Meal.LUNCH , MealDay.currentDay());
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = 1500, carbs_g = 200, protein_g = 60, fat_g = 50 where post_id = ?" ,
                today.getId());
        Response myDay = get("/me/days" , login);
        assertThat(myDay.status()).isEqualTo(200);
        assertThat(myDay.body()).contains("/ 2,500 kcal" , "체성분 기준 2,321 kcal의 <strong>65%</strong>" , "kcal-bar kcal-bar-comp");

        // 몸무게를 11월 15일에 넣은 것으로 두면, 그 뒤에 잰 12월 1일 측정의 69.0 kg을 권장량에 넣는다 (기획서 20.3). 몸무게 칸은 몸 정보의 68 그대로
        jdbcTemplate.update("update member_bodies set updated_at = '2026-11-15 00:00:00', weight_updated_at = '2026-11-15 00:00:00' where member_id = ?" ,
                memberId);
        Response latest = get("/me/body" , login);
        assertThat(latest.body()).contains("몸무게는 12월 1일 체성분 측정의 69.0 kg을 넣었어요. 몸 정보에 넣은 몸무게(68.0 kg)보다 최근이라서예요." ,
                "권장량에는 더 최근인 12월 1일 체성분 측정의 체중(69.0 kg)을 넣고 있어요").containsPattern("name=\"weightKg\"[^>]*value=\"68\"");
    }

    private void insertComp(String measuredAt , String device , String weight , String muscle , String fatKg , String fatPct , String fatFree , String water ,
            String protein , String mineral , String computed , String flags){
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, device_model, weight_kg, skeletal_muscle_kg, body_fat_kg, body_fat_pct,"
                + " fat_free_mass_kg, total_body_water_l, protein_kg, mineral_kg, computed_fields, check_flags, source, created_at, updated_at)"
                + " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'MANUAL', ?, ?)" , memberId , Timestamp.valueOf(measuredAt) , device , weight , muscle , fatKg ,
                fatPct , fatFree , water , protein , mineral , computed , flags , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
    }

    private Response post(String path , String cookie , String form) throws IOException, InterruptedException{
        String token = "f".repeat(64);
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Cookie" , cookie + "; jm_form=" + token)
                .header("Content-Type" , "application/x-www-form-urlencoded")
                .header("Accept" , "text/html")
                .POST(HttpRequest.BodyPublishers.ofString(form + "&_csrf=" + token))
                .build();
        HttpResponse<String> response = client.send(request , HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode() , response.body() , response.headers().firstValue("Cache-Control").orElse(""));
    }

    private Post savePost(Member member , Meal meal , LocalDate eatenOn){
        Post post = Post.byMember(member.getId() , member.getNickname() , PostVisibility.PUBLIC , new MealDay(meal , eatenOn) , null ,
                imageStorage.saveJpeg(TestImages.jpeg(40 , 40)) , imageStorage.saveJpeg(TestImages.jpeg(20 , 20)) , null);
        Post saved = postRepository.saveAndFlush(post);
        postIds.add(saved.getId());
        foodAnalysisRepository.saveAndFlush(new FoodAnalysis(saved));
        return saved;
    }

    private Response get(String path , String cookie) throws IOException, InterruptedException{
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Cookie" , cookie)
                .header("Accept" , "text/html")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request , HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode() , response.body() , response.headers().firstValue("Cache-Control").orElse(""));
    }

    private record Response(int status , String body , String cacheControl) {
    }
}
