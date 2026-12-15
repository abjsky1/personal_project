package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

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

import backend.body.model.dto.CompChart;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 앱의 몸 탭 API (JM-144)를 실제 요청과 실제 DB로 확인한다
// - 앱의 로그인 값(Authorization: Bearer)으로만 회원을 알아보고, 없거나 끝났으면 401 LOGIN_EXPIRED (웹의 로그인 쿠키로는 열리지 않는다)
// - 웹의 몸 화면과 같은 칸 검사와 문구 (빈 폼은 폼 전체의 문구, 처음 저장은 동의, 칸마다의 문구), 같은 저장과 지우기, 같은 권장량 계산
// - 상자의 문장이 같은 회원의 웹 화면과 같은 글자인지는 실제 Tomcat으로 그리는 BodyScreensTest가 본다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppBodyApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.66" , "JmTest/1.0");
    private static final String ENDED = "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.";
    private static final String BLANK = "한 칸 이상 넣어 주세요. 몸 정보를 모두 지우려면 아래의 \"몸 정보 지우기\"를 눌러 주세요.";
    private static final DateTimeFormatter CONSENTED = DateTimeFormatter.ofPattern("yyyy년 M월 d일").withZone(ZoneId.of("Asia/Seoul"));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 앱의_로그인_값이_없거나_끝났으면_401이고_웹의_로그인_쿠키로는_열리지_않는다() throws Exception{
        Member member = saveMember("jmappbody00" , "앱몸영");
        String web = loginService.start(member.getId() , true , REQUESTER);

        for(String path : new String[] {"/api/me/body", "/api/me/body/save", "/api/me/body/delete"}){
            expired(mockMvc.perform(call(path)));
            expired(mockMvc.perform(call(path).header(HttpHeaders.AUTHORIZATION , "Bearer " + "0".repeat(64))));
            // 쿠키는 브라우저가 저절로 싣는다: 앱의 주소는 머리글로만 회원을 알아본다 (AppLoginReader)
            expired(mockMvc.perform(call(path).cookie(new Cookie("jm_login" , web))));
        }
        // 같은 로그인 값을 머리글에 실으면 열린다 (앱의 로그인 값은 웹의 로그인과 같은 값이다)
        mockMvc.perform(get("/api/me/body").header(HttpHeaders.AUTHORIZATION , "Bearer " + web)).andExpect(status().isOk());
        // 저장도 지우기도 하지 않았다
        assertThat(bodies(member)).isZero();
    }

    @Test
    void 몸_정보가_없으면_권장량_없이_빈_칸과_고르는_칸의_목록을_준다() throws Exception{
        Member member = saveMember("jmappbody01" , "앱몸하나");
        int thisYear = MealDay.today().getYear();

        MvcResult result = me(get("/api/me/body") , member)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(result);

        // 칸 이름이 바뀌면 앱도 바꿔야 해서 이름을 본다
        Map<String,Object> root = json.read("$");
        assertThat(root).containsOnlyKeys("target" , "nextHint" , "form" , "hasBody" , "consentedOn" , "weightCompHint" , "hasComps" , "compHint" ,
                "yearFrom" , "yearTo" , "adultAge" , "choices" , "notice" , "comps" , "compChart" , "compNotice");
        assertThat(root).containsEntry("target" , null).containsEntry("nextHint" , "몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요.")
                .containsEntry("hasBody" , false).containsEntry("consentedOn" , null).containsEntry("weightCompHint" , null)
                .containsEntry("hasComps" , false).containsEntry("compHint" , "아직 넣은 측정이 없어요.").containsEntry("notice" , null)
                // 체성분 (JM-147): 측정이 없으면 빈 목록, 그래프 없음, 결과 문구 없음
                .containsEntry("comps" , List.of()).containsEntry("compChart" , null).containsEntry("compNotice" , null)
                // 출생 연도 칸은 만 14세부터 120년 전까지, 권장량은 19세부터 (웹 화면의 안내와 같은 숫자)
                .containsEntry("yearFrom" , thisYear - 120).containsEntry("yearTo" , thisYear - 14).containsEntry("adultAge" , 19);
        Map<String,Object> form = json.read("$.form");
        assertThat(form).containsOnlyKeys("sex" , "birthYear" , "heightCm" , "weightKg" , "workStyle" , "exerciseBand" , "strengthTraining" , "goal");
        assertThat(form.values()).containsOnlyNulls();

        // 고르는 칸은 웹 화면과 같은 차례, 같은 값과 이름
        assertThat(json.<Map<String,Object>>read("$.choices")).containsOnlyKeys("sex" , "workStyle" , "exerciseBand" , "strengthTraining" , "goal");
        assertThat(json.<List<String>>read("$.choices.sex[*].value")).containsExactly("MALE" , "FEMALE");
        assertThat(json.<List<String>>read("$.choices.sex[*].label")).containsExactly("남자" , "여자");
        assertThat(json.<List<String>>read("$.choices.workStyle[*].value")).containsExactly("SITTING" , "MOVING");
        assertThat(json.<List<String>>read("$.choices.workStyle[*].label")).containsExactly("하루 대부분 앉아서 지내요" ,
                "하루 대부분 서서 움직이거나 몸을 쓰는 일을 해요");
        assertThat(json.<List<String>>read("$.choices.exerciseBand[*].value")).containsExactly("NONE" , "UNDER_150" , "FROM_150_TO_300" , "OVER_300");
        assertThat(json.<List<String>>read("$.choices.exerciseBand[*].label")).containsExactly("거의 안 해요" , "주 150분 미만" , "주 150 ~ 300분" ,
                "주 300분 넘게");
        assertThat(json.<List<String>>read("$.choices.strengthTraining[*].value")).containsExactly("YES" , "NO");
        assertThat(json.<List<String>>read("$.choices.strengthTraining[*].label")).containsExactly("네" , "아니요");
        assertThat(json.<List<String>>read("$.choices.goal[*].value")).containsExactly("MAINTAIN" , "LOSE" , "MUSCLE");
        assertThat(json.<List<String>>read("$.choices.goal[*].label")).containsExactly("건강 유지" , "감량" , "근육 늘리기");
    }

    @Test
    void 빈_폼과_틀린_칸과_동의_없는_처음_저장에는_웹과_같은_문구를_주고_저장하지_않는다() throws Exception{
        Member member = saveMember("jmappbody02" , "앱몸둘");
        int thisYear = MealDay.today().getYear();

        // 모든 칸이 비었으면 폼 전체의 문구 (웹은 폼 맨 위에 보인다). 빈칸만 든 칸도 빈 칸이다
        assertThat(fieldErrors(save(member , "{}"))).containsExactly(List.of("form" , BLANK));
        assertThat(fieldErrors(save(member , "{\"sex\":\" \",\"heightCm\":\"\",\"consent\":true}"))).containsExactly(List.of("form" , BLANK));

        // 칸마다 웹과 같은 문구 (검사하는 차례대로)
        String wrong = "{\"sex\":\"X\",\"birthYear\":\"" + (thisYear - 10) + "\",\"heightCm\":\"170.55\",\"weightKg\":\"300\",\"workStyle\":\"X\","
                + "\"exerciseBand\":\"X\",\"strengthTraining\":\"maybe\",\"goal\":\"X\",\"consent\":true}";
        assertThat(fieldErrors(save(member , wrong))).containsExactly(
                List.of("sex" , "성별을 다시 골라 주세요.") ,
                List.of("birthYear" , "출생 연도는 " + (thisYear - 120) + " ~ " + (thisYear - 14) + " 사이의 네 자리 숫자로 적어 주세요.") ,
                List.of("heightCm" , "키는 100 ~ 230 cm 사이로, 소수 첫째 자리까지 적어 주세요.") ,
                List.of("weightKg" , "몸무게는 25 ~ 250 kg 사이로, 소수 첫째 자리까지 적어 주세요.") ,
                List.of("workStyle" , "하루를 어떻게 보내는지 다시 골라 주세요.") ,
                List.of("exerciseBand" , "운동 시간을 다시 골라 주세요.") ,
                List.of("strengthTraining" , "근력운동을 다시 골라 주세요.") ,
                List.of("goal" , "목표를 다시 골라 주세요."));

        // 처음 저장인데 동의하지 않았으면 동의 칸의 문구 (consent를 빼도, false로 보내도)
        assertThat(fieldErrors(save(member , "{\"sex\":\"MALE\"}"))).containsExactly(List.of("consent" , "몸 정보를 저장하려면 동의가 필요해요."));
        assertThat(fieldErrors(save(member , "{\"sex\":\"MALE\",\"consent\":false}")))
                .containsExactly(List.of("consent" , "몸 정보를 저장하려면 동의가 필요해요."));

        // 본문이 JSON이 아니면 400 INVALID_REQUEST (칸 문구 없이)
        DocumentContext broken = json(me(post("/api/me/body").contentType(MediaType.APPLICATION_JSON).content("not json") , member)
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(broken.<Map<String,Object>>read("$")).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , "INVALID_REQUEST");
        assertThat(bodies(member)).isZero();
    }

    @Test
    void 동의하고_저장하면_권장량과_칸의_값과_동의한_날을_주고_다음부터는_동의를_묻지_않는다() throws Exception{
        Member member = saveMember("jmappbody03" , "앱몸셋");
        int year = MealDay.today().getYear() - 40;

        // 40세 남 173.4 cm 68.0 kg, 근력운동 주 2회 이상, 감량: 유지 2,500에서 2,000 kcal, 단백질 109 g은 21.8%라 위 끝 22% (BodyScreensTest와 같은 값)
        String first = "{\"sex\":\"MALE\",\"birthYear\":\"" + year + "\",\"heightCm\":\"173.4\",\"weightKg\":\"68.0\",\"strengthTraining\":\"YES\","
                + "\"goal\":\"LOSE\",\"consent\":true}";
        MvcResult saved = save(member , first)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(saved);
        assertThat(bodies(member)).isOne();
        assertThat(json.<String>read("$.notice")).isEqualTo("몸 정보를 저장했어요.");
        assertThat(json.<Boolean>read("$.hasBody")).isTrue();
        assertThat(json.<String>read("$.consentedOn")).isEqualTo(CONSENTED.format(Instant.now()));

        // 칸은 웹처럼 저장한 값 (68.0은 68로, 비운 칸은 null)
        Map<String,Object> form = json.read("$.form");
        assertThat(form).containsEntry("sex" , "MALE").containsEntry("birthYear" , String.valueOf(year)).containsEntry("heightCm" , "173.4")
                .containsEntry("weightKg" , "68").containsEntry("workStyle" , null).containsEntry("exerciseBand" , null)
                .containsEntry("strengthTraining" , "YES").containsEntry("goal" , "LOSE");

        Map<String,Object> target = json.read("$.target");
        assertThat(target).containsOnlyKeys("kcal" , "goalLabel" , "lines" , "hints" , "goalNotes" , "comp");
        assertThat(target).containsEntry("kcal" , 2000).containsEntry("goalLabel" , "감량").containsEntry("comp" , null);
        assertThat(json.<List<String>>read("$.target.lines")).containsExactly("단백질 109 g 이상, 탄수화물 130 g 이상" ,
                "에너지 비율: 탄수화물 50 ~ 65%, 단백질 10 ~ 22%, 지방 15 ~ 30%");
        // 활동 질문에 답하지 않으면 섭취기준의 기본인 저활동적. 감량이라 단백질 0.9125 g의 문장은 없다 (목표의 문구가 단백질을 말한다)
        assertThat(json.<List<String>>read("$.target.hints"))
                .containsExactly("2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(저활동적)을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요.");
        assertThat(json.<List<String>>read("$.target.goalNotes")).contains("감량: 유지 칼로리 2,500 kcal에서 500 kcal 줄였어요.");
        assertThat(json.<String>read("$.nextHint")).isNull();

        // 두 번째 저장은 동의를 보내지 않아도 된다 (몸 정보가 있으면 다시 묻지 않는다, 웹과 같다). 보내지 않은 칸은 비운다
        DocumentContext second = json(save(member , "{\"sex\":\"MALE\",\"birthYear\":\"" + year + "\"}").andExpect(status().isOk()).andReturn());
        assertThat(second.<String>read("$.notice")).isEqualTo("몸 정보를 저장했어요.");
        assertThat(second.<String>read("$.form.heightCm")).isNull();
        assertThat(second.<String>read("$.form.goal")).isNull();
        // 성별과 출생 연도만이면 섭취기준 표의 값
        assertThat(second.<List<String>>read("$.target.hints"))
                .containsExactly("2025 한국인 영양소 섭취기준 표의 값이에요 (30 ~ 49세 남자의 기준 키와 몸무게, 저활동적).");
        assertThat(second.<String>read("$.target.goalLabel")).isNull();
        assertThat(second.<List<String>>read("$.target.goalNotes")).isEmpty();
        assertThat(second.<String>read("$.nextHint")).isEqualTo("키와 몸무게를 넣으면 내 몸에 맞춰져요.");
        // 동의한 날은 처음 저장한 날 그대로
        assertThat(second.<String>read("$.consentedOn")).isEqualTo(json.<String>read("$.consentedOn"));
        assertThat(bodies(member)).isOne();
    }

    @Test
    void 체성분_측정이_있으면_체성분_기준_줄과_몸무게를_가져온_측정을_알려_준다() throws Exception{
        Member member = saveMember("jmappbody04" , "앱몸넷");
        // 40세 남 173.4 cm 68.0 kg. 몸무게를 11월 15일에 넣은 것으로 둔다
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, consented_at, updated_at, weight_updated_at)"
                + " values (?, 'MALE', ?, 173.4, 68.0, ?, '2026-11-15 00:00:00', '2026-11-15 00:00:00')" , member.getId() ,
                MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()));
        // 그 뒤에 잰 측정: 체중 69.0 kg, 제지방량 54.5 kg → (370 + 21.6 × 54.5) × 1.5 = 2,320.8 → 2,321 kcal (BodyScreensTest와 같은 값)
        LocalDate measured = MealDay.today().minusDays(3);
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, device_model, weight_kg, skeletal_muscle_kg, body_fat_kg, body_fat_pct,"
                + " fat_free_mass_kg, source, created_at, updated_at) values (?, ?, 'InBody270S', 69.0, 30.8, 14.5, 21.0, 54.5, 'MANUAL', ?, ?)" ,
                member.getId() , Timestamp.valueOf(measured.atTime(9 , 30)) , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        String day = CompChart.dayLabel(measured , MealDay.today().getYear());

        DocumentContext json = json(me(get("/api/me/body") , member).andExpect(status().isOk()).andReturn());
        assertThat(json.<Boolean>read("$.hasComps")).isTrue();
        // 권장량은 측정의 체중 69.0 kg으로 구한 유지 칼로리 (몸 정보의 68.0 kg이어도 2,500이라 체중은 아래의 문장으로 본다)
        assertThat(json.<Integer>read("$.target.kcal")).isEqualTo(2500);
        // 상자에 체성분 기준 줄이 있으면 체성분 칸의 안내는 없다
        assertThat(json.<String>read("$.compHint")).isNull();
        Map<String,Object> comp = json.read("$.target.comp");
        assertThat(comp).containsOnlyKeys("kcal" , "hint");
        assertThat(comp).containsEntry("kcal" , 2321).containsEntry("hint" , day + " 측정의 기초대사량 1,547 kcal(제지방량 54.5 kg으로 구함)에 활동(저활동적)의 PAL 1.5를"
                + " 곱했어요. 근육이 많으면 높게, 체지방이 많으면 낮게 나와요. 위의 권장량이 기준이고, 이 값은 내 체성분으로 본 참고 값이에요.");
        // 권장량에는 더 최근인 측정의 체중을 넣었다 (건강 유지라 단백질 0.9125 g의 문장이 붙는다)
        assertThat(json.<List<String>>read("$.target.hints")).containsExactly(
                "2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(저활동적)을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요. 단백질은 몸무게 1 kg에 0.9125 g이에요." ,
                "몸무게는 " + day + " 체성분 측정의 69.0 kg을 넣었어요. 몸 정보에 넣은 몸무게(68.0 kg)보다 최근이라서예요.");
        assertThat(json.<String>read("$.weightCompHint"))
                .isEqualTo("권장량에는 더 최근인 " + day + " 체성분 측정의 체중(69.0 kg)을 넣고 있어요. 몸무게를 새로 넣어 저장하면 그 값을 써요.");
        // 몸무게 칸은 몸 정보의 값 그대로
        assertThat(json.<String>read("$.form.weightKg")).isEqualTo("68");
    }

    @Test
    void 지우면_몸_정보만_없어지고_다시_지우면_지울_것이_없다고_한다() throws Exception{
        Member member = saveMember("jmappbody05" , "앱몸다섯");
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, consented_at, updated_at) values (?, 'FEMALE', ?, ?, ?)" ,
                member.getId() , MealDay.today().getYear() - 40 , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, weight_kg, source, created_at, updated_at)"
                + " values (?, ?, 60.0, 'MANUAL', ?, ?)" , member.getId() , Timestamp.valueOf(MealDay.today().minusDays(1).atStartOfDay()) ,
                Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));

        MvcResult deleted = me(post("/api/me/body/delete") , member)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(deleted);
        assertThat(json.<String>read("$.notice")).isEqualTo("몸 정보를 지웠어요.");
        assertThat(json.<Boolean>read("$.hasBody")).isFalse();
        assertThat(json.<Object>read("$.target")).isNull();
        assertThat(json.<String>read("$.consentedOn")).isNull();
        assertThat(bodies(member)).isZero();
        // 체성분 측정은 따로 동의했으므로 남는다 (웹과 같다)
        assertThat(json.<Boolean>read("$.hasComps")).isTrue();
        assertThat(jdbcTemplate.queryForObject("select count(*) from body_compositions where member_id = ?" , Integer.class , member.getId())).isOne();

        // 다시 지우면 지울 것이 없다 (웹과 같은 문구)
        DocumentContext again = json(me(post("/api/me/body/delete") , member).andExpect(status().isOk()).andReturn());
        assertThat(again.<String>read("$.notice")).isEqualTo("지울 몸 정보가 없어요.");
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 세 주소를 로그인 값 없이 부를 요청 (저장은 맞는 본문을 싣는다: 칸 검사가 아니라 로그인으로 막혀야 한다)
    private static MockHttpServletRequestBuilder call(String path){
        if(path.endsWith("/save")){
            return post("/api/me/body").contentType(MediaType.APPLICATION_JSON).content("{\"sex\":\"MALE\",\"consent\":true}");
        }
        if(path.endsWith("/delete")){
            return post(path);
        }
        return get(path);
    }

    // 앱처럼 로그인 값을 머리글에 실어 부른다
    private ResultActions me(MockHttpServletRequestBuilder request , Member member) throws Exception{
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION , "Bearer " + loginService.start(member.getId() , true , REQUESTER)));
    }

    private ResultActions save(Member member , String body) throws Exception{
        return me(post("/api/me/body").contentType(MediaType.APPLICATION_JSON).content(body) , member);
    }

    // 400과 INVALID_REQUEST의 칸 문구들을 [칸 이름, 문구]로
    private static List<List<String>> fieldErrors(ResultActions result) throws Exception{
        MvcResult done = result.andExpect(status().isBadRequest()).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        DocumentContext json = json(done);
        assertThat(json.<String>read("$.code")).isEqualTo("INVALID_REQUEST");
        List<Map<String,String>> errors = json.read("$.fieldErrors");
        return errors.stream().map(error -> List.of(error.get("field") , error.get("message"))).toList();
    }

    // 저장한 몸 정보 줄 수. 테스트와 요청이 한 트랜잭션이라, 미뤄 둔 INSERT를 먼저 DB로 보낸다 (flush)
    private int bodies(Member member){
        entityManager.flush();
        return jdbcTemplate.queryForObject("select count(*) from member_bodies where member_id = ?" , Integer.class , member.getId());
    }

    // 오류 JSON: 401과 LOGIN_EXPIRED, 문구 (모양은 다른 오류와 같다: code, message, traceId)
    private void expired(ResultActions result) throws Exception{
        MvcResult done = result.andExpect(status().isUnauthorized()).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , "LOGIN_EXPIRED").containsEntry("message" , ENDED);
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
