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
import java.util.ArrayList;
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

// 앱의 체성분 API (JM-147)를 실제 요청과 실제 DB로 확인한다
// - 앱의 로그인 값(Authorization: Bearer)으로만 회원을 알아보고, 없거나 끝났으면 401 LOGIN_EXPIRED (웹의 로그인 쿠키로는 열리지 않는다)
// - 웹의 체성분 화면과 같은 칸 검사, 맞춰 보기, 동의, 같은 검사일시, 개수의 문구를 같은 칸에 주고, 맞춰 본 결과(check)를 함께 준다
// - 넣고 고치고 지우면 몸 탭(목록, 그래프, 결과 문구)을 돌려준다. 다른 회원의 측정은 없는 측정이다
// - 목록과 그래프와 측정 하나의 값이 같은 회원의 웹 화면과 같은 글자인지는 실제 Tomcat으로 그리는 BodyScreensTest가 본다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AppBodyCompApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.67" , "JmTest/1.0");
    private static final String ENDED = "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.";
    private static final String GONE = "측정을 찾을 수 없어요. 그사이 지웠을 수 있어요.";
    private static final String LOOK = "어긋난 칸이 있어요. 결과지와 한 번 더 확인해 주세요. 결과지와 같으면 \"이대로 저장\"을 눌러 주세요.";
    // 체수분 + 단백질 + 무기질 + 체지방량(40.0 + 10.0 + 3.5 + 15.0 = 68.5)이 체중 70.0과 1.5 kg 다르다 (맞춰 보기 1번)
    private static final String SUM_OFF = "\"weightKg\":\"70.0\",\"bodyFatKg\":\"15.0\",\"totalBodyWaterL\":\"40.0\",\"proteinKg\":\"10.0\",\"mineralKg\":\"3.5\"";
    private static final String SUM_MESSAGE = "체수분 + 단백질 + 무기질 + 체지방량(합 68.5 kg)이 체중(70 kg)과 0.3 kg 넘게 달라요.";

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
        Member member = saveMember("jmappcomp00" , "앱체성영");
        Long id = insertComp(member , MealDay.today().minusDays(1) , "70.0");
        String web = loginService.start(member.getId() , true , REQUESTER);

        String[] paths = {"/api/me/body/compositions/" + id , "/api/me/body/compositions" , "/api/me/body/compositions/" + id + "/save" ,
                "/api/me/body/compositions/" + id + "/delete" , "/api/me/body/compositions/delete-all"};
        for(String path : paths){
            expired(mockMvc.perform(call(path)));
            expired(mockMvc.perform(call(path).header(HttpHeaders.AUTHORIZATION , "Bearer " + "0".repeat(64))));
            // 쿠키는 브라우저가 저절로 싣는다: 앱의 주소는 머리글로만 회원을 알아본다 (AppLoginReader)
            expired(mockMvc.perform(call(path).cookie(new Cookie("jm_login" , web))));
        }
        // 넣기도 고치기도 지우기도 하지 않았다
        assertThat(comps(member)).isOne();
        assertThat(jdbcTemplate.queryForObject("select weight_kg from body_compositions where id = ?" , String.class , id)).isEqualTo("70.0");
    }

    @Test
    void 첫_측정은_동의해야_저장하고_저장하면_목록과_결과_문구가_든_몸_탭을_준다() throws Exception{
        Member member = saveMember("jmappcomp01" , "앱체성하나");
        String today = MealDay.today().toString();

        // 동의 없이: 400과 동의 칸의 문구. 칸을 채우고 맞춰 본 결과도 준다 (체지방률과 제지방량을 계산했다, 어긋난 검사는 없다)
        DocumentContext refused = json(saveComp(member , null , "{\"measuredDate\":\"" + today + "\",\"weightKg\":\"68.0\",\"bodyFatKg\":\"13.6\"}")
                .andExpect(status().isBadRequest()).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn());
        Map<String,Object> root = refused.read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId" , "fieldErrors" , "check").containsEntry("code" , "INVALID_REQUEST");
        assertThat(fields(refused)).containsExactly(List.of("consent" , "체성분을 저장하려면 동의가 필요해요."));
        assertThat(refused.<Map<String,Object>>read("$.check")).containsOnlyKeys("computed" , "mismatches");
        assertThat(refused.<Map<String,String>>read("$.check.computed")).containsOnly(Map.entry("fatFreeMassKg" , "54.4") ,
                Map.entry("bodyFatPct" , "20.0"));
        assertThat(refused.<List<Object>>read("$.check.mismatches")).isEmpty();
        assertThat(comps(member)).isZero();

        // 동의하고: 200과 몸 탭. 결과 문구는 체성분 칸의 것 (몸 정보의 notice는 비어 있다)
        // 시각을 넣은 측정은 어제로 넣는다 (오늘 07:30이면 아침 7시 반 전에 돌린 테스트가 "검사 시각이 지금보다 뒤예요."에 걸린다)
        LocalDate yesterday = MealDay.today().minusDays(1);
        MvcResult saved = saveComp(member , null , "{\"measuredDate\":\"" + yesterday + "\",\"measuredTime\":\"07:30\",\"weightKg\":\"68.0\","
                + "\"bodyFatKg\":\"13.6\",\"deviceModel\":\"InBody270S\",\"consent\":true}")
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(saved);
        assertThat(json.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요.");
        assertThat(json.<String>read("$.notice")).isNull();
        assertThat(json.<Boolean>read("$.hasComps")).isTrue();
        // 목록의 한 줄 (웹 목록과 같은 값). 측정이 하나라 그래프는 없다
        List<Map<String,Object>> rows = json.read("$.comps");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsOnlyKeys("id" , "day" , "time" , "weight" , "muscle" , "fatPct" , "device" , "source" , "flagged")
                .containsEntry("day" , CompChart.dayLabel(yesterday , MealDay.today().getYear())).containsEntry("time" , "07:30")
                .containsEntry("weight" , "68.0").containsEntry("muscle" , null).containsEntry("fatPct" , "20.0").containsEntry("device" , "InBody270S")
                .containsEntry("source" , "직접 입력").containsEntry("flagged" , false);
        assertThat(json.<Object>read("$.compChart")).isNull();
        assertThat(comps(member)).isOne();

        // 측정이 있으면 동의를 다시 묻지 않는다 (consent를 빼고 넣어도 저장한다)
        DocumentContext second = json(saveComp(member , null , "{\"measuredDate\":\"" + MealDay.today().minusDays(7) + "\",\"weightKg\":\"69.0\"}")
                .andExpect(status().isOk()).andReturn());
        assertThat(second.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요.");
        assertThat(comps(member)).isEqualTo(2);
    }

    @Test
    void 틀린_칸과_빈_폼과_같은_검사일시에는_웹과_같은_문구를_주고_저장하지_않는다() throws Exception{
        Member member = saveMember("jmappcomp02" , "앱체성둘");
        LocalDate day = MealDay.today().minusDays(2);
        insertComp(member , day , "70.0");

        // 칸 검사에 걸리면 맞춰 보기 전이라 check는 null (웹도 그때는 계산한 값과 노란 칸이 없다)
        DocumentContext wrong = json(saveComp(member , null , "{\"measuredDate\":\"1999-12-31\",\"measuredTime\":\"9:30\",\"weightKg\":\"abc\","
                + "\"bmrKcal\":\"1,545.5\",\"deviceModel\":\"<b>\"}").andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(wrong)).containsExactly(
                List.of("measuredDate" , "검사일은 2000년 1월 1일부터 오늘까지로 넣어 주세요.") ,
                List.of("measuredTime" , "검사 시각은 09:30처럼 넣어 주세요.") ,
                List.of("weightKg" , "체중은 25 ~ 250 kg 사이로, 소수 첫째 자리까지 적어 주세요.") ,
                List.of("bmrKcal" , "기초대사량은 500 ~ 4,000 kcal 사이로, 정수로 적어 주세요.") ,
                List.of("deviceModel" , "기종은 30자 안의 글자, 숫자, 띄어쓰기, 점, 괄호, 하이픈으로 적어 주세요."));
        assertThat(wrong.<Object>read("$.check")).isNull();

        // 검사일만 넣으면 폼 전체의 문구
        DocumentContext blank = json(saveComp(member , null , "{\"measuredDate\":\"" + MealDay.today() + "\",\"weightKg\":\"  \"}")
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(blank)).containsExactly(List.of("form" , "검사일 말고 한 칸 이상 넣어 주세요."));

        // 체중보다 큰 체지방량
        DocumentContext heavy = json(saveComp(member , null , "{\"measuredDate\":\"" + MealDay.today() + "\",\"weightKg\":\"60.0\",\"bodyFatKg\":\"60.0\"}")
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(heavy)).containsExactly(List.of("bodyFatKg" , "체지방량은 체중보다 작아야 해요."));

        // 같은 검사일시 (시각 없이 넣은 측정이 있는 날을 시각 없이)
        DocumentContext duplicate = json(saveComp(member , null , "{\"measuredDate\":\"" + day + "\",\"weightKg\":\"69.5\"}")
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(duplicate)).containsExactly(List.of("measuredDate" , "이 검사일시의 측정이 이미 있어요. 목록에서 그 측정을 고치거나, 검사 시각을 넣어 주세요."));
        assertThat(duplicate.<Object>read("$.check")).isNotNull();

        // 같은 날이어도 검사 시각을 넣으면 다른 측정이다
        saveComp(member , null , "{\"measuredDate\":\"" + day + "\",\"measuredTime\":\"18:00\",\"weightKg\":\"69.5\"}").andExpect(status().isOk());
        assertThat(comps(member)).isEqualTo(2);
    }

    @Test
    void 맞춰_보기에_걸리면_어긋난_검사를_주고_이대로_저장하면_확인_표시와_함께_저장한다() throws Exception{
        Member member = saveMember("jmappcomp03" , "앱체성셋");
        String body = "{\"measuredDate\":\"" + MealDay.today() + "\"," + SUM_OFF;

        // 첫 측정인데 동의하지 않았다: 동의의 문구가 먼저고, 어긋난 검사도 함께 준다 (웹은 상자와 동의 칸의 문구를 함께 보인다)
        DocumentContext consent = json(saveComp(member , null , body + "}").andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(consent)).containsExactly(List.of("consent" , "체성분을 저장하려면 동의가 필요해요."));
        assertThat(consent.<List<String>>read("$.check.mismatches[*].message")).containsExactly(SUM_MESSAGE);

        // 동의했지만 "이대로 저장"이 아니다: 폼 전체의 문구와 어긋난 검사 (번호, 문구, 노랗게 할 칸)
        DocumentContext look = json(saveComp(member , null , body + ",\"consent\":true}").andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(look)).containsExactly(List.of("form" , LOOK));
        List<Map<String,Object>> mismatches = look.read("$.check.mismatches");
        assertThat(mismatches).hasSize(1);
        assertThat(mismatches.get(0)).containsOnlyKeys("no" , "message" , "fields").containsEntry("no" , 1).containsEntry("message" , SUM_MESSAGE)
                .containsEntry("fields" , List.of("totalBodyWaterL" , "proteinKg" , "mineralKg" , "bodyFatKg" , "weightKg"));
        assertThat(look.<Map<String,String>>read("$.check.computed")).containsOnly(Map.entry("fatFreeMassKg" , "55.0") , Map.entry("bodyFatPct" , "21.4"));
        assertThat(comps(member)).isZero();

        // "이대로 저장": 저장하고 목록의 줄에 확인 표시
        DocumentContext accepted = json(saveComp(member , null , body + ",\"consent\":true,\"accept\":true}").andExpect(status().isOk()).andReturn());
        assertThat(accepted.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요.");
        assertThat(accepted.<Boolean>read("$.comps[0].flagged")).isTrue();
        assertThat(jdbcTemplate.queryForObject("select check_flags from body_compositions where member_id = ?" , String.class , member.getId())).isEqualTo("1");
    }

    @Test
    void 측정_하나는_웹의_고치기_화면과_같은_칸과_맞춰_본_결과를_주고_다른_회원의_측정은_없는_측정이다() throws Exception{
        Member member = saveMember("jmappcomp04" , "앱체성넷");
        Member other = saveMember("jmappcomp14" , "앱체성남");
        String body = "{\"measuredDate\":\"" + MealDay.today().minusDays(1) + "\",\"measuredTime\":\"07:30\"," + SUM_OFF
                + ",\"deviceModel\":\"InBody270S\",\"consent\":true,\"accept\":true}";
        saveComp(member , null , body).andExpect(status().isOk());
        Long id = jdbcTemplate.queryForObject("select id from body_compositions where member_id = ?" , Long.class , member.getId());

        MvcResult result = me(get("/api/me/body/compositions/" + id) , member)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(result);
        Map<String,Object> root = json.read("$");
        assertThat(root).containsOnlyKeys("id" , "form" , "check");
        assertThat(json.<Integer>read("$.id")).isEqualTo(id.intValue());
        // 칸은 웹 화면의 칸과 같은 글자 (끝의 0은 빼고), 서버가 채운 칸(제지방량, 체지방률)은 비운다
        Map<String,String> form = json.read("$.form");
        assertThat(form).containsOnlyKeys("measuredDate" , "measuredTime" , "weightKg" , "skeletalMuscleKg" , "bodyFatKg" , "bodyFatPct" , "fatFreeMassKg" ,
                "bmrKcal" , "visceralFatLevel" , "waistCm" , "waistHipRatio" , "totalBodyWaterL" , "proteinKg" , "mineralKg" , "bmi" , "inbodyScore" ,
                "phaseAngleDeg" , "deviceModel");
        assertThat(form).containsEntry("measuredDate" , MealDay.today().minusDays(1).toString()).containsEntry("measuredTime" , "07:30")
                .containsEntry("weightKg" , "70").containsEntry("bodyFatKg" , "15").containsEntry("totalBodyWaterL" , "40").containsEntry("proteinKg" , "10")
                .containsEntry("mineralKg" , "3.5").containsEntry("deviceModel" , "InBody270S").containsEntry("fatFreeMassKg" , null)
                .containsEntry("bodyFatPct" , null).containsEntry("bmi" , null);
        // 저장 단추를 눌렀을 때와 같은 맞춰 보기: 계산한 칸과 어긋난 검사
        assertThat(json.<Map<String,String>>read("$.check.computed")).containsOnly(Map.entry("fatFreeMassKg" , "55.0") , Map.entry("bodyFatPct" , "21.4"));
        assertThat(json.<List<String>>read("$.check.mismatches[*].message")).containsExactly(SUM_MESSAGE);

        // 다른 회원의 측정과 없는 측정: 404와 문구 (앱은 이 문구를 그대로 보인다)
        notFound(me(get("/api/me/body/compositions/" + id) , other));
        notFound(me(get("/api/me/body/compositions/" + (id + 100000)) , member));
    }

    @Test
    void 고치면_고친_뒤의_몸_탭을_주고_다른_회원의_측정은_고치지_않는다() throws Exception{
        Member member = saveMember("jmappcomp05" , "앱체성다섯");
        Member other = saveMember("jmappcomp15" , "앱체성남둘");
        Long id = insertComp(member , MealDay.today().minusDays(3) , "70.0");

        DocumentContext changed = json(saveComp(member , id , "{\"measuredDate\":\"" + MealDay.today().minusDays(3) + "\",\"weightKg\":\"68.4\","
                + "\"skeletalMuscleKg\":\"31.0\"}").andExpect(status().isOk()).andReturn());
        assertThat(changed.<String>read("$.compNotice")).isEqualTo("측정을 고쳤어요.");
        assertThat(changed.<String>read("$.comps[0].weight")).isEqualTo("68.4");
        assertThat(changed.<String>read("$.comps[0].muscle")).isEqualTo("31.0");
        assertThat(comps(member)).isOne();

        // 고치는 것도 웹과 같은 칸 검사
        DocumentContext wrong = json(saveComp(member , id , "{\"measuredDate\":\"" + MealDay.today().minusDays(3) + "\",\"weightKg\":\"300\"}")
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(wrong)).containsExactly(List.of("weightKg" , "체중은 25 ~ 250 kg 사이로, 소수 첫째 자리까지 적어 주세요."));

        // 다른 회원이 이 번호로 고치려 하면 없는 측정이다 (줄은 그대로)
        notFound(saveComp(other , id , "{\"measuredDate\":\"" + MealDay.today() + "\",\"weightKg\":\"50.0\",\"consent\":true}"));
        assertThat(jdbcTemplate.queryForObject("select weight_kg from body_compositions where id = ?" , String.class , id)).isEqualTo("68.4");
        assertThat(comps(other)).isZero();
    }

    @Test
    void 한_줄_지우기와_모두_지우기는_웹과_같은_결과_문구를_주고_모두_지우기는_확인_칸이_있어야_지운다() throws Exception{
        Member member = saveMember("jmappcomp06" , "앱체성여섯");
        Member other = saveMember("jmappcomp16" , "앱체성남셋");
        Long first = insertComp(member , MealDay.today().minusDays(14) , "71.0");
        insertComp(member , MealDay.today().minusDays(7) , "70.0");
        insertComp(member , MealDay.today().minusDays(1) , "69.0");
        Long others = insertComp(other , MealDay.today().minusDays(1) , "55.0");

        // 다른 회원의 측정은 지울 것이 없다 (그 줄은 그대로)
        DocumentContext notMine = json(me(post("/api/me/body/compositions/" + others + "/delete") , member).andExpect(status().isOk()).andReturn());
        assertThat(notMine.<String>read("$.compNotice")).isEqualTo("지울 측정이 없어요.");
        assertThat(comps(other)).isOne();

        MvcResult deleted = me(post("/api/me/body/compositions/" + first + "/delete") , member)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store"))
                .andReturn();
        DocumentContext json = json(deleted);
        assertThat(json.<String>read("$.compNotice")).isEqualTo("측정을 지웠어요.");
        assertThat(json.<List<Object>>read("$.comps")).hasSize(2);
        assertThat(comps(member)).isEqualTo(2);
        DocumentContext again = json(me(post("/api/me/body/compositions/" + first + "/delete") , member).andExpect(status().isOk()).andReturn());
        assertThat(again.<String>read("$.compNotice")).isEqualTo("지울 측정이 없어요.");

        // 확인 칸 없이: 400과 그 칸의 문구, 지우지 않는다 (빼도, false여도)
        for(String body : new String[] {"{}" , "{\"confirm\":false}"}){
            DocumentContext refused = json(me(post("/api/me/body/compositions/delete-all").contentType(MediaType.APPLICATION_JSON).content(body) , member)
                    .andExpect(status().isBadRequest()).andReturn());
            assertThat(fields(refused)).containsExactly(List.of("confirm" , "모두 지우려면 확인 칸에 표시해 주세요."));
        }
        assertThat(comps(member)).isEqualTo(2);

        // 확인하고 모두 지우면 이 회원의 측정만 지운다. 동의를 거둔 것과 같아서 다음 측정은 다시 동의를 묻는다
        DocumentContext all = json(me(post("/api/me/body/compositions/delete-all").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":true}") ,
                member).andExpect(status().isOk()).andReturn());
        assertThat(all.<String>read("$.compNotice")).isEqualTo("체성분 측정 2개를 모두 지웠어요.");
        assertThat(all.<List<Object>>read("$.comps")).isEmpty();
        assertThat(all.<Boolean>read("$.hasComps")).isFalse();
        assertThat(all.<Object>read("$.compChart")).isNull();
        assertThat(all.<String>read("$.compHint")).isEqualTo("아직 넣은 측정이 없어요.");
        assertThat(comps(member)).isZero();
        assertThat(comps(other)).isOne();
        DocumentContext nothing = json(me(post("/api/me/body/compositions/delete-all").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":true}") ,
                member).andExpect(status().isOk()).andReturn());
        assertThat(nothing.<String>read("$.compNotice")).isEqualTo("지울 측정이 없어요.");
        DocumentContext consent = json(saveComp(member , null , "{\"measuredDate\":\"" + MealDay.today() + "\",\"weightKg\":\"69.0\"}")
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(consent)).containsExactly(List.of("consent" , "체성분을 저장하려면 동의가 필요해요."));
    }

    @Test
    void 몸_탭의_그래프는_웹과_같은_점을_숫자로_주고_최근_측정_8번까지다() throws Exception{
        Member member = saveMember("jmappcomp07" , "앱체성일곱");
        int thisYear = MealDay.today().getYear();
        LocalDate oldest = MealDay.today().minusDays(10);
        // 열 번 잰다 (10일 전부터 하루에 하나): 그래프는 최근 8번 (8일 전부터), 목록은 열 줄 모두
        for(int i = 0; i < 10; i++){
            insertComp(member , oldest.plusDays(i) , i == 9 ? "68.0" : "70.0");
        }

        DocumentContext json = json(me(get("/api/me/body") , member).andExpect(status().isOk()).andReturn());
        assertThat(json.<List<Object>>read("$.comps")).hasSize(10);
        Map<String,Object> chart = json.read("$.compChart");
        assertThat(chart).containsOnlyKeys("firstDay" , "lastDay" , "series").containsEntry("firstDay" , CompChart.dayLabel(oldest.plusDays(2) , thisYear))
                .containsEntry("lastDay" , CompChart.dayLabel(oldest.plusDays(9) , thisYear));
        // 체중만 값이 있다 (골격근량과 체지방률은 비워 넣었다)
        List<Map<String,Object>> series = json.read("$.compChart.series");
        assertThat(series).hasSize(1);
        assertThat(series.get(0)).containsOnlyKeys("name" , "latest" , "change" , "dots").containsEntry("name" , "체중").containsEntry("latest" , "68.0 kg")
                .containsEntry("change" , CompChart.dayLabel(oldest.plusDays(2) , thisYear) + "보다 -2.0 kg");
        List<Map<String,Object>> dots = json.read("$.compChart.series[0].dots");
        assertThat(dots).hasSize(8);
        assertThat(dots.get(0)).containsOnlyKeys("x" , "y" , "label");
        // 가로는 양 끝이 4와 96 (여백 4%), 세로는 큰 값이 위(14), 작은 값이 아래(86)
        assertThat(((Number) dots.get(0).get("x")).doubleValue()).isEqualTo(4.0);
        assertThat(((Number) dots.get(7).get("x")).doubleValue()).isEqualTo(96.0);
        assertThat(((Number) dots.get(0).get("y")).doubleValue()).isEqualTo(14.0);
        assertThat(((Number) dots.get(7).get("y")).doubleValue()).isEqualTo(86.0);
        assertThat(dots.get(7)).containsEntry("label" , CompChart.dayLabel(oldest.plusDays(9) , thisYear) + " 68.0 kg");
    }

    @Test
    void 측정이_500개면_더_넣지_않고_웹과_같은_문구를_준다() throws Exception{
        Member member = saveMember("jmappcomp08" , "앱체성여덟");
        LocalDate oldest = MealDay.today().minusDays(600);
        List<Object[]> rows = new ArrayList<>();
        for(int i = 0; i < 500; i++){
            rows.add(new Object[] {member.getId() , Timestamp.valueOf(oldest.plusDays(i).atStartOfDay()) , Timestamp.from(Instant.now()) ,
                    Timestamp.from(Instant.now())});
        }
        jdbcTemplate.batchUpdate("insert into body_compositions (member_id, measured_at, weight_kg, source, created_at, updated_at)"
                + " values (?, ?, 70.0, 'MANUAL', ?, ?)" , rows);

        DocumentContext full = json(saveComp(member , null , "{\"measuredDate\":\"" + MealDay.today() + "\",\"weightKg\":\"69.0\"}")
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(full)).containsExactly(List.of("form" , "측정은 500개까지 넣을 수 있어요. 지난 측정을 지운 뒤에 넣어 주세요."));
        assertThat(comps(member)).isEqualTo(500);
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 다섯 주소를 로그인 값 없이 부를 요청 (넣기와 고치기는 맞는 본문을 싣는다: 칸 검사가 아니라 로그인으로 막혀야 한다)
    // "/save"로 끝나는 것은 고치기 (주소는 /api/me/body/compositions/{id})
    private static MockHttpServletRequestBuilder call(String path){
        String body = "{\"measuredDate\":\"" + MealDay.today() + "\",\"weightKg\":\"50.0\",\"consent\":true}";
        if(path.endsWith("/save")){
            return post(path.substring(0 , path.length() - "/save".length())).contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if(path.endsWith("/compositions")){
            return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if(path.endsWith("/delete-all")){
            return post(path).contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":true}");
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

    // 넣기(id가 null)와 고치기
    private ResultActions saveComp(Member member , Long id , String body) throws Exception{
        String path = id == null ? "/api/me/body/compositions" : "/api/me/body/compositions/" + id;
        return me(post(path).contentType(MediaType.APPLICATION_JSON).content(body) , member);
    }

    // 400 INVALID_REQUEST의 칸 문구들을 [칸 이름, 문구]로
    private static List<List<String>> fields(DocumentContext json){
        assertThat(json.<String>read("$.code")).isEqualTo("INVALID_REQUEST");
        List<Map<String,String>> errors = json.read("$.fieldErrors");
        return errors.stream().map(error -> List.of(error.get("field") , error.get("message"))).toList();
    }

    // 측정 한 줄을 넣는다 (그날 0시, 체중만). 넣은 줄의 번호
    private Long insertComp(Member member , LocalDate day , String weight){
        jdbcTemplate.update("insert into body_compositions (member_id, measured_at, weight_kg, source, created_at, updated_at) values (?, ?, ?, 'MANUAL', ?, ?)" ,
                member.getId() , Timestamp.valueOf(day.atStartOfDay()) , weight , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
        return jdbcTemplate.queryForObject("select id from body_compositions where member_id = ? and measured_at = ?" , Long.class , member.getId() ,
                Timestamp.valueOf(day.atStartOfDay()));
    }

    // 이 회원의 측정 줄 수. 테스트와 요청이 한 트랜잭션이라, 미뤄 둔 INSERT를 먼저 DB로 보낸다 (flush)
    private int comps(Member member){
        entityManager.flush();
        return jdbcTemplate.queryForObject("select count(*) from body_compositions where member_id = ?" , Integer.class , member.getId());
    }

    // 오류 JSON: 401과 LOGIN_EXPIRED, 문구 (모양은 다른 오류와 같다: code, message, traceId)
    private void expired(ResultActions result) throws Exception{
        MvcResult done = result.andExpect(status().isUnauthorized()).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , "LOGIN_EXPIRED").containsEntry("message" , ENDED);
    }

    // 오류 JSON: 404와 BODY_COMP_NOT_FOUND, 문구
    private void notFound(ResultActions result) throws Exception{
        MvcResult done = result.andExpect(status().isNotFound()).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , "BODY_COMP_NOT_FOUND").containsEntry("message" , GONE);
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
