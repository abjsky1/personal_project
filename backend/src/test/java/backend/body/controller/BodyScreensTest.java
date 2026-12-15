package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.body.model.dto.AppComp;
import backend.body.model.dto.BodyForm;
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
import tools.jackson.databind.json.JsonMapper;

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

    @Autowired
    private JsonMapper jsonMapper;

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

    // 앱의 몸 탭 API (JM-144)가 보내는 문장은 같은 회원의 웹 몸 화면과 같은 글자, 같은 차례다 (앱은 받은 문장을 그대로 그린다)
    // 몸 정보가 없을 때, 표의 값, 식의 값(건강 유지, 감량과 근력운동), 체성분 기준 줄(결과지의 기초대사량과 감량)과 측정의 체중,
    // 몸무게를 비운 몸 정보, 체성분 기준이 하루 800 kcal 이하인 측정, 기준을 구할 칸이 없는 측정, 몸 정보를 지워 권장량이 없는 때를 차례로 만들어 견준다.
    // 로그인 값 하나를 웹은 쿠키로, 앱은 머리글로 싣는다. 감량과 근력운동은 앱 API로 저장해 실제 서버의 트랜잭션(저장한 뒤 새로 읽기)도 지나게 한다
    @Test
    void 앱의_몸_탭이_받는_문장은_같은_회원의_웹_몸_화면과_같은_글자다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmbodyscr4" , "jmbodyscr4@example.com" , passwordEncoder.encode("jjikmuk-1234") ,
                "화면앱몸"));
        memberId = member.getId();
        String token = loginService.start(memberId , true , REQUESTER);

        // 몸 정보가 없을 때 (체성분 칸은 "아직 넣은 측정이 없어요.")
        sameAsWeb(token , appGet(token));

        // 성별과 출생 연도 (40세 여자): 표의 값
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, consented_at, updated_at) values (?, 'FEMALE', ?, ?, ?)" ,
                memberId , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        sameAsWeb(token , appGet(token));

        // 40세 남 173.4 cm 68.0 kg, 앉아서 지내고 운동은 거의 안 함 (비활동적), 건강 유지: 단백질 0.9125 g의 문장
        jdbcTemplate.update("update member_bodies set sex = 'MALE', height_cm = 173.4, weight_kg = 68.0, work_style = 'SITTING', exercise_band = 'NONE',"
                + " updated_at = '2026-11-15 00:00:00', weight_updated_at = '2026-11-15 00:00:00' where member_id = ?" , memberId);
        DocumentContext male = appGet(token);
        sameAsWeb(token , male);

        // 근력운동 주 2회 이상, 감량: 앱 API로 저장한다 (지금 칸의 값 그대로에 두 칸만 바꿔). 저장의 답이 곧 웹 화면과 같아야 한다
        Map<String,Object> form = new LinkedHashMap<>(male.<Map<String,Object>>read("$.form"));
        form.put("strengthTraining" , "YES");
        form.put("goal" , "LOSE");
        form.put("consent" , false);
        HttpResponse<String> saved = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/me/body"))
                .header("Authorization" , "Bearer " + token)
                .header("Content-Type" , "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(form)))
                .build() , HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(saved.statusCode()).isEqualTo(200);
        DocumentContext afterSave = JsonPath.parse(saved.body());
        assertThat(afterSave.<String>read("$.notice")).isEqualTo(BodyForm.SAVED_NOTICE);
        assertThat(afterSave.<String>read("$.target.goalLabel")).isEqualTo("감량");
        assertThat(afterSave.<String>read("$.form.strengthTraining")).isEqualTo("YES");
        sameAsWeb(token , afterSave);

        // 몸무게를 넣은 뒤에 잰 결과지의 측정 (기초대사량이 있다): 체성분 기준 줄에 결과지의 값과 감량, 권장량에는 측정의 체중
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, device_model, weight_kg, skeletal_muscle_kg, body_fat_pct, fat_free_mass_kg,"
                + " bmr_kcal, source, created_at, updated_at) values (?, ?, 'InBody270S', 69.0, 30.8, 21.0, 54.5, 1580, 'MANUAL', ?, ?)" , memberId ,
                Timestamp.valueOf(MealDay.today().minusDays(2).atTime(9 , 30)) , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        DocumentContext withComp = appGet(token);
        assertThat(withComp.<Object>read("$.target.comp")).isNotNull();
        assertThat(withComp.<String>read("$.compHint")).isNull();
        assertThat(withComp.<String>read("$.weightCompHint")).isNotNull();
        sameAsWeb(token , withComp);

        // 몸 정보의 몸무게를 비우면 측정의 체중을 쓰는 까닭이 바뀐다
        jdbcTemplate.update("update member_bodies set weight_kg = null where member_id = ?" , memberId);
        sameAsWeb(token , appGet(token));

        // 체성분 기준이 하루 800 kcal 이하인 측정 (기초대사량 600): 기준 줄 대신 결과지를 확인해 달라는 안내
        jdbcTemplate.update("update body_compositions set bmr_kcal = 600, fat_free_mass_kg = null where member_id = ?" , memberId);
        DocumentContext small = appGet(token);
        assertThat(small.<Object>read("$.target.comp")).isNull();
        assertThat(small.<String>read("$.compHint")).contains("800 kcal 이하");
        sameAsWeb(token , small);

        // 기준을 구할 칸(제지방량, 기초대사량, 체지방률)이 없는 측정: 넣으면 나온다는 안내
        jdbcTemplate.update("update body_compositions set bmr_kcal = null, body_fat_pct = null where member_id = ?" , memberId);
        DocumentContext noBase = appGet(token);
        assertThat(noBase.<String>read("$.compHint")).startsWith("제지방량이나 기초대사량");
        sameAsWeb(token , noBase);

        // 몸 정보를 지우면 (측정은 남는다) 권장량이 없어 체성분 기준도 함께 나온다는 안내
        jdbcTemplate.update("delete from member_bodies where member_id = ?" , memberId);
        DocumentContext noTarget = appGet(token);
        assertThat(noTarget.<Object>read("$.target")).isNull();
        assertThat(noTarget.<String>read("$.compHint")).startsWith("위의 하루 권장량이 나오면");
        sameAsWeb(token , noTarget);

        // 체성분 칸 (JM-147): 측정 셋 (기종에 꺾쇠가 든 값, 시각을 넣은 측정, 확인 표시) → 그래프 셋, 가로축, 목록 셋
        insertComp(MealDay.today().minusDays(30) + " 00:00:00" , "<i>x</i>" , "70.4" , "30.0" , null , "22.0" , null , null , null , null , null , null);
        insertComp(MealDay.today().minusDays(10) + " 07:15:00" , null , "69.6" , null , "14.5" , "21.0" , "55.1" , "41.0" , "10.7" , "3.77" , null , "1");
        DocumentContext three = appGet(token);
        assertThat(three.<List<Object>>read("$.comps")).hasSize(3);
        assertThat(three.<List<Object>>read("$.compChart.series")).hasSize(3);
        sameAsWeb(token , three);
    }

    // 앱의 체성분 측정 하나 (JM-147)는 같은 회원의 웹 측정 화면(고치기)과 같은 값이다: 칸의 값, 어긋난 검사의 문구, 노란 칸, 비워 두어 계산한 값
    // 키를 넣은 회원의 결과지 측정: 서버가 채운 제지방량과 체지방률, 지금의 키로 채울 BMI, 어긋난 검사 1번(체수분 합)과 5번(기초대사량)
    @Test
    void 앱의_체성분_측정_하나는_같은_회원의_웹_측정_화면과_같은_값이다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmbodyscr5" , "jmbodyscr5@example.com" , passwordEncoder.encode("jjikmuk-1234") ,
                "화면앱측정"));
        memberId = member.getId();
        String token = loginService.start(memberId , true , REQUESTER);
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, consented_at, updated_at) values (?, 'MALE', ?, 173.4, ?, ?)" ,
                memberId , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, device_model, weight_kg, skeletal_muscle_kg, body_fat_kg, body_fat_pct,"
                + " fat_free_mass_kg, bmr_kcal, visceral_fat_level, waist_cm, waist_hip_ratio, total_body_water_l, protein_kg, mineral_kg, inbody_score,"
                + " phase_angle_deg, computed_fields, check_flags, source, created_at, updated_at) values (?, ?, 'InBody270S', 70.0, 31.5, 15.0, 21.4, 55.0,"
                + " 1600, 6, 82.5, 0.88, 40.0, 10.0, 3.5, 78, 5.8, 'fatFreeMassKg,bodyFatPct', '1,5', 'MANUAL', ?, ?)" , memberId ,
                Timestamp.valueOf(MealDay.today().minusDays(1).atTime(7 , 30)) , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        Long id = jdbcTemplate.queryForObject("select id from body_compositions where member_id = ?" , Long.class , memberId);

        HttpResponse<String> app = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/me/body/compositions/" + id))
                .header("Authorization" , "Bearer " + token)
                .GET()
                .build() , HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(app.statusCode()).isEqualTo(200);
        DocumentContext json = JsonPath.parse(app.body());
        Response web = get("/me/body/compositions/" + id , "jm_login=" + token);
        assertThat(web.status()).isEqualTo(200);
        String html = web.body();

        // 1. 칸의 값: 웹의 칸(value)과 앱의 칸이 같은 글자 (웹은 빈 칸을 value=""로 그린다)
        Map<String,String> form = json.read("$.form");
        assertThat(form.keySet()).containsExactlyInAnyOrderElementsOf(AppComp.FIELDS);
        for(String field : AppComp.FIELDS){
            Matcher input = Pattern.compile("<input[^>]*\\sid=\"" + field + "\"[^>]*>").matcher(html);
            assertThat(input.find()).as(field + " 칸").isTrue();
            assertThat(attribute(input.group() , "value")).as(field).isEqualTo(form.get(field) == null ? "" : form.get(field));
        }
        assertThat(form.get("weightKg")).isEqualTo("70");
        assertThat(form.get("bodyFatPct")).isNull();

        // 2. 어긋난 검사의 문구: 웹의 상자 안 목록과 같은 차례
        List<String> mismatches = new ArrayList<>();
        Matcher li = Pattern.compile("<li>([\\s\\S]*?)</li>").matcher(between(html , "<div class=\"comp-mismatch\"" , "</div>"));
        while(li.find()){
            mismatches.add(plain(li.group(1)));
        }
        assertThat(mismatches).hasSize(2).containsExactlyElementsOf(json.<List<String>>read("$.check.mismatches[*].message"));

        // 3. 노란 칸: 웹의 comp-flag 칸과 앱이 노랗게 할 칸(어긋난 검사들의 칸을 모은 것)이 같다
        List<String> flagged = new ArrayList<>();
        Matcher flag = Pattern.compile("<div class=\"comp-field comp-flag\">\\s*<label for=\"([A-Za-z]+)\"").matcher(html);
        while(flag.find()){
            flagged.add(flag.group(1));
        }
        List<String> appFlagged = new ArrayList<>();
        for(List<String> fields : json.<List<List<String>>>read("$.check.mismatches[*].fields")){
            for(String field : fields){
                if(!appFlagged.contains(field)){
                    appFlagged.add(field);
                }
            }
        }
        assertThat(flagged).isNotEmpty().containsExactlyInAnyOrderElementsOf(appFlagged);

        // 4. 비워 두어 계산한 값: 웹의 칸 차례대로, 단위는 웹의 칸 이름과 같다 (%는 붙이고 다른 단위는 띄운다. 앱도 같은 모양으로 그린다)
        Map<String,String> units = Map.of("fatFreeMassKg" , " kg" , "bodyFatPct" , "%" , "bmi" , " kg/m²");
        Map<String,String> computed = json.read("$.check.computed");
        List<String> appComputed = new ArrayList<>();
        for(String field : AppComp.FIELDS){
            if(computed.containsKey(field)){
                appComputed.add("비워 두어 계산한 값: " + computed.get(field) + units.get(field));
            }
        }
        List<String> webComputed = new ArrayList<>();
        Matcher hint = Pattern.compile("<p class=\"hint comp-computed\">([\\s\\S]*?)</p>").matcher(html);
        while(hint.find()){
            webComputed.add(plain(hint.group(1)));
        }
        assertThat(webComputed).containsExactly("비워 두어 계산한 값: 21.4%" , "비워 두어 계산한 값: 55.0 kg" , "비워 두어 계산한 값: 23.3 kg/m²")
                .containsExactlyElementsOf(appComputed);
    }

    // 권장량 상자 맨 아래의 안내 (앱도 같은 글자를 쓴다. 앱이 가진 글자는 mobile/test/my_body_tab_test.dart가 같은 JSP 파일과 견준다)
    private static final String DISCLAIMER = "건강한 성인의 기준이며, 의료나 영양 상담을 대신하지 않아요. 임신 중이거나 수유 중, 질환으로 식사를 조절하고 있다면 이 값을 쓰지 말아 주세요.";

    // 앱 API의 답(json)을 같은 회원의 웹 몸 화면과 견준다 (JM-144 PR 전 검토에서 한쪽만 보던 것을 엄하게)
    // 1. 권장량 상자(section.body-target): 웹의 보이는 글자 전체가 앱이 그리는 차례대로 이은 문장과 똑같다 (빠지거나 더하거나 차례가 다르면 실패)
    // 2. 상자 밖의 문장 (몸무게 칸 아래, 동의한 날, 출생 연도 칸, 체성분 칸의 안내): 웹의 문단(<p>) 하나와 글자가 통째로 같다
    // 3. 고르는 칸: 칸마다 보내는 값과 이름의 짝이 웹의 라디오 단추와 같은 차례다
    // 앱이 받은 값으로 만드는 글자(칼로리 줄, 동의한 날, 출생 연도 칸의 안내)는 앱과 같은 모양으로 만들어 견준다
    private void sameAsWeb(String token , DocumentContext json) throws Exception{
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/me/body"))
                .header("Cookie" , "jm_login=" + token)
                .header("Accept" , "text/html")
                .header("Accept-Language" , "ko-KR")
                .GET()
                .build() , HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).isEqualTo(200);
        String html = response.body();

        // 1. 권장량 상자
        List<String> box = new ArrayList<>();
        Map<String,Object> target = json.read("$.target");
        if(target == null){
            box.add("아직 권장량이 없어요");
        }
        else{
            String goalLabel = json.read("$.target.goalLabel");
            box.add("하루 " + comma(json.read("$.target.kcal")) + " kcal" + (goalLabel == null ? "" : " " + goalLabel));
            box.addAll(json.<List<String>>read("$.target.lines"));
            box.addAll(json.<List<String>>read("$.target.hints"));
            box.addAll(json.<List<String>>read("$.target.goalNotes"));
            if(json.read("$.target.comp") != null){
                box.add("체성분 기준 하루 " + comma(json.read("$.target.comp.kcal")) + " kcal");
                box.add(json.read("$.target.comp.hint"));
            }
        }
        String nextHint = json.read("$.nextHint");
        if(nextHint != null){
            box.add(nextHint);
        }
        box.add(DISCLAIMER);
        String section = between(html , "<section class=\"body-target\"" , "</section>");
        assertThat(plain(section.substring(section.indexOf('>') + 1))).as("웹의 권장량 상자 전체와 앱의 문장들").isEqualTo(String.join(" " , box));

        // 2. 상자 밖의 문장
        List<String> paragraphs = new ArrayList<>();
        Matcher p = Pattern.compile("<p[ >][\\s\\S]*?</p>").matcher(html);
        while(p.find()){
            paragraphs.add(plain(p.group()));
        }
        List<String> outside = new ArrayList<>();
        outside.add(json.read("$.weightCompHint"));
        String consentedOn = json.read("$.consentedOn");
        outside.add(consentedOn == null ? null : consentedOn + "에 몸 정보에 동의했어요.");
        outside.add(json.read("$.yearFrom") + " ~ " + json.read("$.yearTo") + ". 섭취기준의 연령 구간을 고르는 데만 써요. 권장량은 " + json.read("$.adultAge")
                + "세 이상부터 나와요.");
        outside.add(json.read("$.compHint"));
        for(String sentence : outside){
            if(sentence != null){
                assertThat(paragraphs).as("웹의 문단 하나와 통째로 같아야 할 앱의 문장").contains(sentence);
            }
        }
        // 웹이 몸무게 칸 아래 안내를 보이면 앱도 받는다 (반대쪽: 앱만 빠뜨리지 않았는지)
        assertThat(paragraphs.stream().anyMatch(text -> text.startsWith("권장량에는 더 최근인"))).isEqualTo(json.read("$.weightCompHint") != null);
        assertThat(paragraphs.stream().anyMatch(text -> text.endsWith("에 몸 정보에 동의했어요."))).isEqualTo(consentedOn != null);

        // 3. 고르는 칸: 웹의 라디오 단추 (보내는 값과 그 옆의 이름)
        Map<String,List<String>> radios = new LinkedHashMap<>();
        Matcher r = Pattern.compile("<input[^>]*type=\"radio\"[^>]*>\\s*([^<]*)</label>").matcher(html);
        while(r.find()){
            String input = r.group();
            String name = attribute(input , "name");
            radios.computeIfAbsent(name , key -> new ArrayList<>()).add(attribute(input , "value") + " " + r.group(1).trim());
        }
        Map<String,List<Map<String,String>>> choices = json.read("$.choices");
        assertThat(radios.keySet()).containsExactlyElementsOf(choices.keySet());
        choices.forEach((name , list) -> assertThat(radios.get(name)).as("고르는 칸 " + name)
                .containsExactlyElementsOf(list.stream().map(choice -> choice.get("value") + " " + choice.get("label")).toList()));

        // 4. 체성분 칸 (JM-147): 그래프의 이름표(이름, 가장 최근 값, 견준 문구), 점의 자리와 날짜와 값, 가로축의 양 끝, 목록의 줄마다 보이는 글자
        // 앱이 받은 값으로 만드는 글자(목록 줄의 머리와 값)는 앱과 같은 모양으로 만들어 견준다
        List<String> captions = new ArrayList<>();
        Matcher caption = Pattern.compile("<figcaption>([\\s\\S]*?)</figcaption>").matcher(html);
        while(caption.find()){
            captions.add(plain(caption.group(1)));
        }
        List<String> dots = new ArrayList<>();
        Matcher dot = Pattern.compile("<span class=\"comp-dot\" style=\"left: ([0-9.]+)%; top: ([0-9.]+)%\" title=\"([^\"]*)\">").matcher(html);
        while(dot.find()){
            dots.add(Double.parseDouble(dot.group(1)) + " " + Double.parseDouble(dot.group(2)) + " " + dot.group(3));
        }
        List<String> appCaptions = new ArrayList<>();
        List<String> appDots = new ArrayList<>();
        if(json.read("$.compChart") != null){
            List<Map<String,Object>> series = json.read("$.compChart.series");
            for(int i = 0; i < series.size(); i++){
                appCaptions.add(series.get(i).get("name") + " " + series.get(i).get("latest") + " " + series.get(i).get("change"));
                for(Map<String,Object> one : json.<List<Map<String,Object>>>read("$.compChart.series[" + i + "].dots")){
                    appDots.add(((Number) one.get("x")).doubleValue() + " " + ((Number) one.get("y")).doubleValue() + " " + one.get("label"));
                }
            }
            assertThat(plain(between(html , "<p class=\"comp-axis\">" , "</p>"))).as("그래프의 가로축")
                    .isEqualTo(json.read("$.compChart.firstDay") + " " + json.read("$.compChart.lastDay"));
        }
        else{
            assertThat(html).doesNotContain("class=\"comp-charts\"");
        }
        assertThat(captions).as("그래프의 이름표").containsExactlyElementsOf(appCaptions);
        assertThat(dots).as("그래프의 점").containsExactlyElementsOf(appDots);

        List<String> rows = new ArrayList<>();
        List<String> rowIds = new ArrayList<>();
        if(html.contains("<ul class=\"comp-rows\">")){
            Matcher li = Pattern.compile("<li>\\s*<a href=\"/me/body/compositions/(\\d+)\">([\\s\\S]*?)</a>\\s*</li>")
                    .matcher(between(html , "<ul class=\"comp-rows\">" , "</ul>"));
            while(li.find()){
                rowIds.add(li.group(1));
                rows.add(plain(li.group(2)));
            }
        }
        List<String> appRows = new ArrayList<>();
        List<String> appRowIds = new ArrayList<>();
        for(Map<String,Object> row : json.<List<Map<String,Object>>>read("$.comps")){
            appRowIds.add(String.valueOf(row.get("id")));
            appRows.add(rowText(row));
        }
        assertThat(rowIds).as("목록 줄의 측정 번호").containsExactlyElementsOf(appRowIds);
        assertThat(rows).as("목록 줄의 글자").containsExactlyElementsOf(appRows);
    }

    // 목록 한 줄의 보이는 글자 (앱이 그리는 차례: 날짜, 시각, 기종, 넣은 방법, 확인 / 체중, 골격근량, 체지방률. 비운 값은 "-")
    private static String rowText(Map<String,Object> row){
        StringBuilder text = new StringBuilder((String) row.get("day"));
        if(row.get("time") != null){
            text.append(' ').append(row.get("time"));
        }
        if(row.get("device") != null){
            text.append(' ').append(row.get("device"));
        }
        text.append(' ').append(row.get("source"));
        if(Boolean.TRUE.equals(row.get("flagged"))){
            text.append(" 확인");
        }
        text.append(" 체중 ").append(row.get("weight") == null ? "-" : row.get("weight") + " kg");
        text.append(", 골격근량 ").append(row.get("muscle") == null ? "-" : row.get("muscle") + " kg");
        text.append(", 체지방률 ").append(row.get("fatPct") == null ? "-" : row.get("fatPct") + "%");
        return text.toString();
    }

    // 앱 API의 몸 탭 (머리글의 로그인 값)
    private DocumentContext appGet(String token) throws Exception{
        HttpResponse<String> app = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/me/body"))
                .header("Authorization" , "Bearer " + token)
                .GET()
                .build() , HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(app.statusCode()).isEqualTo(200);
        return JsonPath.parse(app.body());
    }

    // 보이는 글자: 스크립트를 빼고, 태그를 빈칸으로 바꾸고, c:out이 바꾼 글자를 되돌리고, 빈칸을 하나로
    private static String plain(String html){
        return html.replaceAll("<script[\\s\\S]*?</script>" , " ").replaceAll("<[^>]+>" , " ").replace("&#034;" , "\"").replace("&#039;" , "'")
                .replace("&lt;" , "<").replace("&gt;" , ">").replace("&amp;" , "&").replaceAll("\\s+" , " ").trim();
    }

    // html에서 시작 글자부터 끝 글자 앞까지 (시작 글자는 하나뿐이어야 한다)
    private static String between(String html , String start , String end){
        int from = html.indexOf(start);
        assertThat(from).as(start).isGreaterThanOrEqualTo(0);
        assertThat(html.indexOf(start , from + 1)).as(start + " 하나뿐").isEqualTo(-1);
        return html.substring(from , html.indexOf(end , from));
    }

    // 태그 안의 속성 값 (name="sex" → sex)
    private static String attribute(String tag , String name){
        Matcher m = Pattern.compile("\\s" + name + "=\"([^\"]*)\"").matcher(tag);
        assertThat(m.find()).as(name + " 속성").isTrue();
        return m.group(1);
    }

    // 세 자리마다 쉼표 (앱의 formatCount와 같은 글자)
    private static String comma(Object value){
        return String.format(Locale.ROOT , "%,d" , ((Number) value).intValue());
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
