package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.BindingResult;

import backend.body.model.dto.BodyBasis;
import backend.body.model.dto.BodyForm;
import backend.body.model.dto.CompChart;
import backend.body.model.dto.CompRow;
import backend.body.model.dto.CompTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.dto.TodayLine;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.Sex;
import backend.body.model.vo.Kdri2025;
import backend.body.model.vo.BodyCompCheck;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.AccountService;
import backend.member.service.LoginService;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 체성분 직접 입력 (JM-118, 기획서 20.9, 20.10의 7, 9, 20.11, 영양 기준 자료 6절)
// - 측정을 넣고 고치고 지운다 (모두 지우기, 탈퇴). 첫 측정에는 따로 동의를 받는다
// - 맞춰 보기에 걸리면 저장하지 않고 다시 보여 주고, "이대로 저장"을 누르면 걸린 검사 번호와 함께 저장한다. 비운 칸은 계산해 채운다
// - 몸 화면과 내 기록에 체성분 기준 하루 칼로리(둘째 줄)가 나온다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BodyCompPagesTest {

    private static final String FORM_TOKEN = "e".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.65" , "JmTest/1.0");
    private static final String BACK = "/me/body#body-comps";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 로그인하지_않으면_로그인_화면으로_보낸다() throws Exception{
        mockMvc.perform(get("/me/body/compositions/new")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/me/body/compositions/1")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(csrf(post("/me/body/compositions")).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0").param("consent" , "true"))
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(csrf(post("/me/body/compositions/1/delete"))).andExpect(redirectedUrl("/login"));
        mockMvc.perform(csrf(post("/me/body/compositions/delete-all")).param("confirm" , "true")).andExpect(redirectedUrl("/login"));
    }

    @Test
    void 첫_측정은_동의해야_하고_비운_칸을_계산해_채워_저장한다() throws Exception{
        Member member = saveMember("jmcomp01" , "체성분하나");
        saveBody(member);
        mockMvc.perform(get("/me/body/compositions/new").cookie(login(member))).andExpect(status().isOk()).andExpect(model().attribute("hasComps" , false));

        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("bodyFatKg" , "13.6")).andExpect(view().name("member/body-composition")).andExpect(model().attributeHasFieldErrors("bodyCompForm" , "consent"));
        assertThat(count(member)).isZero();

        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("bodyFatKg" , "13.6").param("skeletalMuscleKg" , "30.8").param("consent" , "true"))
                .andExpect(redirectedUrl(BACK)).andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요."));
        Map<String,Object> row = row(member);
        assertThat(row.get("measured_at").toString()).startsWith("2026-11-01T00:00");
        // 제지방량 = 68.0 - 13.6, 체지방률 = 13.6 ÷ 68.0, BMI = 68.0 ÷ 1.734² (몸 정보의 키)
        assertThat(row.get("fat_free_mass_kg").toString()).isEqualTo("54.4");
        assertThat(row.get("body_fat_pct").toString()).isEqualTo("20.0");
        assertThat(row.get("bmi").toString()).isEqualTo("22.6");
        assertThat(row.get("computed_fields")).isEqualTo("fatFreeMassKg,bodyFatPct,bmi");
        assertThat(row.get("check_flags")).isNull();
        assertThat(row.get("source")).isEqualTo("MANUAL");

        // 두 번째부터는 동의 칸 없이 넣는다
        mockMvc.perform(get("/me/body/compositions/new").cookie(login(member))).andExpect(model().attribute("hasComps" , true));
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-20").param("weightKg" , "67.5"))
                .andExpect(redirectedUrl(BACK));
        assertThat(count(member)).isEqualTo(2);
    }

    @Test
    void 맞춰_보기에_걸리면_다시_보여_주고_이대로_저장하면_걸린_검사와_함께_저장한다() throws Exception{
        Member member = saveMember("jmcomp02" , "체성분둘");
        saveBody(member);
        // 체수분 41.0 + 단백질 10.7 + 무기질 3.77 + 체지방량 14.5 = 69.97 kg (체중 69.0과 0.97 kg 차이)
        MockHttpServletRequestBuilder sheet = csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-20")
                .param("weightKg" , "69.0").param("bodyFatKg" , "14.5").param("totalBodyWaterL" , "41.0").param("proteinKg" , "10.7")
                .param("mineralKg" , "3.77").param("consent" , "true");
        BodyCompCheck.Result checked = (BodyCompCheck.Result) mockMvc.perform(sheet).andExpect(status().isOk())
                .andExpect(view().name("member/body-composition")).andReturn().getModelAndView().getModel().get("checked");
        assertThat(checked.flags()).containsExactly(1);
        assertThat(checked.flagged("totalBodyWaterL")).isTrue();
        assertThat(count(member)).isZero();

        mockMvc.perform(sheet.param("accept" , "true")).andExpect(redirectedUrl(BACK));
        assertThat(row(member).get("check_flags")).isEqualTo("1");

        // 고치기 화면은 저장한 값으로 다시 맞춰 봐서 같은 칸을 노랗게 한다
        Long id = idOf(member);
        BodyCompCheck.Result again = (BodyCompCheck.Result) mockMvc.perform(get("/me/body/compositions/" + id).cookie(login(member)))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("checked");
        assertThat(again.flags()).containsExactly(1);
    }

    @Test
    void 같은_검사일시나_앞날이나_범위_밖의_값은_저장하지_않는다() throws Exception{
        Member member = saveMember("jmcomp03" , "체성분셋");
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("consent" , "true")).andExpect(redirectedUrl(BACK));

        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "67.0"))
                .andExpect(model().attributeHasFieldErrors("bodyCompForm" , "measuredDate"));
        // 시각이 다르면 같은 날에 둘째 측정을 넣을 수 있다
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("measuredTime" , "18:30")
                .param("weightKg" , "67.0")).andExpect(redirectedUrl(BACK));

        String tomorrow = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(1).toString();
        BindingResult wrong = (BindingResult) mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , tomorrow)
                .param("weightKg" , "300").param("bodyFatPct" , "abc").param("bmrKcal" , "1,545").param("deviceModel" , "<script>"))
                .andExpect(model().attributeHasFieldErrors("bodyCompForm" , "measuredDate" , "weightKg" , "bodyFatPct" , "deviceModel")).andReturn()
                .getModelAndView().getModel().get(BindingResult.MODEL_KEY_PREFIX + "bodyCompForm");
        // 천 단위 쉼표는 지우고 본다
        assertThat(wrong.hasFieldErrors("bmrKcal")).isFalse();
        assertThat(wrong.getFieldError("bodyFatPct").getDefaultMessage()).isEqualTo("체지방률은 3 ~ 70% 사이로, 소수 첫째 자리까지 적어 주세요.");
        // 체중보다 무거운 체지방량, 검사일만 넣은 측정
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-10-01").param("weightKg" , "60.0")
                .param("bodyFatKg" , "60.0")).andExpect(model().attributeHasFieldErrors("bodyCompForm" , "bodyFatKg"));
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-10-01")).andExpect(model().hasErrors());
        assertThat(count(member)).isEqualTo(2);
    }

    @Test
    void 고치고_지우고_모두_지운다_다른_회원의_측정은_없는_것과_같다() throws Exception{
        Member member = saveMember("jmcomp04" , "체성분넷");
        Member other = saveMember("jmcomp05" , "체성분다섯");
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("bodyFatPct" , "20.0").param("consent" , "true")).andExpect(redirectedUrl(BACK));
        Long id = idOf(member);

        // 고치기 화면: 계산한 칸(제지방량)은 비워 두고 넣은 칸만 채운다
        mockMvc.perform(get("/me/body/compositions/" + id).cookie(login(member))).andExpect(status().isOk())
                .andExpect(model().attribute("compId" , id))
                .andExpect(model().attribute("bodyCompForm" , hasProperty("fatFreeMassKg" , nullValue())))
                .andExpect(model().attribute("bodyCompForm" , hasProperty("bodyFatPct" , is("20"))));
        mockMvc.perform(csrf(post("/me/body/compositions/" + id)).cookie(login(member)).param("measuredDate" , "2026-11-02").param("weightKg" , "67.0")
                .param("bodyFatPct" , "19.0")).andExpect(redirectedUrl(BACK)).andExpect(flash().attribute("compNotice" , "측정을 고쳤어요."));
        Map<String,Object> row = row(member);
        assertThat(row.get("measured_at").toString()).startsWith("2026-11-02");
        assertThat(row.get("fat_free_mass_kg").toString()).isEqualTo("54.3");

        // 다른 회원은 보지도 고치지도 지우지도 못한다
        mockMvc.perform(get("/me/body/compositions/" + id).cookie(login(other))).andExpect(status().isNotFound());
        mockMvc.perform(csrf(post("/me/body/compositions/" + id)).cookie(login(other)).param("measuredDate" , "2026-11-03").param("weightKg" , "50.0"))
                .andExpect(status().isNotFound());
        mockMvc.perform(csrf(post("/me/body/compositions/" + id + "/delete")).cookie(login(other)))
                .andExpect(flash().attribute("compNotice" , "지울 측정이 없어요."));
        assertThat(count(member)).isEqualTo(1);

        mockMvc.perform(csrf(post("/me/body/compositions/" + id + "/delete")).cookie(login(member))).andExpect(redirectedUrl(BACK))
                .andExpect(flash().attribute("compNotice" , "측정을 지웠어요."));
        assertThat(count(member)).isZero();

        for(String day : new String[] {"2026-11-01", "2026-11-08"}){
            mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , day).param("weightKg" , "68.0")
                    .param("consent" , "true")).andExpect(redirectedUrl(BACK));
        }
        // 확인 칸에 표시하지 않으면 지우지 않는다
        mockMvc.perform(csrf(post("/me/body/compositions/delete-all")).cookie(login(member)))
                .andExpect(flash().attribute("compNotice" , "모두 지우려면 확인 칸에 표시해 주세요."));
        assertThat(count(member)).isEqualTo(2);
        mockMvc.perform(csrf(post("/me/body/compositions/delete-all")).cookie(login(member)).param("confirm" , "true"))
                .andExpect(flash().attribute("compNotice" , "체성분 측정 2개를 모두 지웠어요."));
        assertThat(count(member)).isZero();
    }

    @Test
    void 양식_토큰이_없으면_넣지도_지우지도_않는다() throws Exception{
        Member member = saveMember("jmcomp06" , "체성분여섯");
        mockMvc.perform(post("/me/body/compositions").cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("consent" , "true")).andExpect(status().isForbidden());
        assertThat(count(member)).isZero();
    }

    @Test
    void 몸_화면과_내_기록에_체성분_기준_칼로리와_변화가_나온다() throws Exception{
        Member member = saveMember("jmcomp07" , "체성분일곱");
        // 측정만 있고 몸 정보가 없으면 체성분 줄은 없다 (권장량이 없어서)
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "70.0")
                .param("bodyFatPct" , "22.0").param("skeletalMuscleKg" , "30.0").param("consent" , "true")).andExpect(redirectedUrl(BACK));
        mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(model().attribute("compTarget" , nullValue()))
                .andExpect(model().attribute("compChart" , nullValue()));
        mockMvc.perform(get("/me/days").cookie(login(member))).andExpect(model().attribute("compTarget" , nullValue()));

        saveBody(member);
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-12-01").param("weightKg" , "68.0")
                .param("bodyFatPct" , "20.0").param("skeletalMuscleKg" , "30.8")).andExpect(redirectedUrl(BACK));

        // 40세 남 저활동적: 최근 측정의 제지방량 54.4 kg → (370 + 21.6 × 54.4) × 1.5 = 2,318 kcal
        Map<String,Object> body = mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(status().isOk()).andReturn().getModelAndView().getModel();
        CompTarget target = (CompTarget) body.get("compTarget");
        assertThat(target.kcal()).isEqualTo(2318);
        assertThat(target.measuredOn()).isEqualTo(LocalDate.of(2026 , 12 , 1));
        @SuppressWarnings("unchecked")
        List<CompRow> rows = (List<CompRow>) body.get("compRows");
        assertThat(rows).extracting(CompRow::weight).containsExactly("68.0" , "70.0");
        CompChart chart = (CompChart) body.get("compChart");
        assertThat(chart.series()).extracting(CompChart.Series::name).containsExactly("체중" , "골격근량" , "체지방률");
        assertThat(chart.series().get(0).latest()).isEqualTo("68.0 kg");
        assertThat(chart.series().get(0).change()).endsWith("보다 -2.0 kg");

        CompTarget days = (CompTarget) mockMvc.perform(get("/me/days").cookie(login(member))).andExpect(status().isOk()).andReturn().getModelAndView()
                .getModel().get("compTarget");
        assertThat(days.kcal()).isEqualTo(2318);

        // 결과지의 기초대사량 500 kcal × 1.5 = 750: 800 kcal 이하라 체성분 줄은 없고, 화면은 "넣을 칸"이 아니라 "값이 작아서"라고 안내한다
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-12-05").param("bmrKcal" , "500"))
                .andExpect(redirectedUrl(BACK));
        mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(model().attribute("compTarget" , nullValue()))
                .andExpect(model().attribute("hasCompBase" , true));
    }

    @Test
    void 몸_정보보다_뒤에_잰_측정의_체중으로_몸_화면과_내_기록과_피드의_권장량을_계산한다() throws Exception{
        Member member = saveMember("jmcomp10" , "체성분열");
        saveBody(member);
        // 몸 정보(68.0 kg, 권장 2,500 kcal)는 10월 1일에 저장한 것으로 둔다
        jdbcTemplate.update("update member_bodies set updated_at = '2026-10-01 00:00:00' where member_id = ?" , member.getId());
        entityManager.clear();
        int kcal60 = Kdri2025.of(new BodyValues(Sex.MALE , MealDay.today().getYear() - 40 , new BigDecimal("173.4") , new BigDecimal("60.0") , null , null , null ,
                null) , MealDay.today()).target().kcal();
        assertThat(kcal60).isLessThan(2500);

        // 앞서 잰 측정(9월 1일 60.0 kg)은 몸 정보의 몸무게를 덮지 않는다
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-09-01").param("weightKg" , "60.0")
                .param("consent" , "true")).andExpect(redirectedUrl(BACK));
        assertThat(targetOf(get("/me/body").cookie(login(member))).target().kcal()).isEqualTo(2500);

        // 뒤에 잰 측정(12월 1일 60.0 kg): 몸 화면, 내 기록, 피드가 모두 60.0 kg으로 계산한다
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-12-01").param("weightKg" , "60.0"))
                .andExpect(redirectedUrl(BACK));
        Map<String,Object> body = mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(status().isOk()).andReturn().getModelAndView().getModel();
        assertThat(((MyTarget) body.get("myTarget")).target().kcal()).isEqualTo(kcal60);
        BodyBasis basis = (BodyBasis) body.get("bodyBasis");
        assertThat(basis.weightDay()).isEqualTo(CompChart.dayLabel(LocalDate.of(2026 , 12 , 1) , MealDay.today().getYear()));
        assertThat(basis.bodyWeight()).isEqualByComparingTo("68.0");
        // 측정의 체중은 계산에만 넣고 몸 정보의 몸무게 칸은 그대로 (몸 정보에 옮겨 적지 않는다)
        assertThat(((BodyForm) body.get("bodyForm")).getWeightKg()).isEqualTo("68");
        assertThat(targetOf(get("/me/days").cookie(login(member))).target().kcal()).isEqualTo(kcal60);
        TodayLine line = (TodayLine) mockMvc.perform(get("/").cookie(login(member))).andReturn().getModelAndView().getModel().get("todayLine");
        assertThat(line.targetKcal()).isEqualTo(kcal60);

        // 몸무게는 그대로 두고 근력운동만 바꿔 저장해도 측정의 체중을 계속 쓴다 (몸무게를 넣은 때는 10월 1일 그대로)
        String birthYear = String.valueOf(MealDay.today().getYear() - 40);
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE").param("birthYear" , birthYear).param("heightCm" , "173.4")
                .param("weightKg" , "68.0").param("strengthTraining" , "YES")).andExpect(status().is3xxRedirection());
        entityManager.flush();
        entityManager.clear();
        assertThat(targetOf(get("/me/body").cookie(login(member))).target().kcal()).isEqualTo(kcal60);

        // 몸무게를 새로 넣어 저장하면 그 값을 쓴다
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE").param("birthYear" , birthYear).param("heightCm" , "173.4")
                .param("weightKg" , "68.5").param("strengthTraining" , "YES")).andExpect(status().is3xxRedirection());
        entityManager.flush();
        entityManager.clear();
        Map<String,Object> saved = mockMvc.perform(get("/me/body").cookie(login(member))).andReturn().getModelAndView().getModel();
        assertThat(((BodyBasis) saved.get("bodyBasis")).weightComp()).isNull();
        assertThat(((MyTarget) saved.get("myTarget")).target().kcal()).isGreaterThan(kcal60);
    }

    @Test
    void 고치기_화면은_저장할_때처럼_지금의_키로_다시_계산해_맞춰_본다() throws Exception{
        Member member = saveMember("jmcomp09" , "체성분아홉");
        saveBody(member);
        // 키 173.4 cm, 68.0 kg → BMI 22.6을 서버가 채운다
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("bodyFatPct" , "20.0").param("consent" , "true")).andExpect(redirectedUrl(BACK));
        assertThat(row(member).get("bmi").toString()).isEqualTo("22.6");
        Long id = idOf(member);

        // 키를 180.0 cm로 고친 뒤: 넣지도 않은 BMI가 노랗게 되지 않고, 저장하면 될 값(21.0)을 계산한 값으로 보인다
        // 테스트는 한 트랜잭션이라, SQL로 바꾼 뒤에는 이미 읽어 둔 몸 정보를 잊게 한다 (실제 요청은 요청마다 새로 읽는다)
        jdbcTemplate.update("update member_bodies set height_cm = 180.0 where member_id = ?" , member.getId());
        entityManager.clear();
        BodyCompCheck.Result taller = (BodyCompCheck.Result) mockMvc.perform(get("/me/body/compositions/" + id).cookie(login(member)))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("checked");
        assertThat(taller.flags()).isEmpty();
        assertThat(taller.computedValue("bmi")).isEqualTo("21.0");

        // 몸 정보를 지운 뒤: 키가 없어 BMI는 계산하지 않는다 (사라질 값을 보이지 않는다)
        jdbcTemplate.update("delete from member_bodies where member_id = ?" , member.getId());
        entityManager.clear();
        BodyCompCheck.Result noHeight = (BodyCompCheck.Result) mockMvc.perform(get("/me/body/compositions/" + id).cookie(login(member)))
                .andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("checked");
        assertThat(noHeight.isComputed("bmi")).isFalse();
        assertThat(noHeight.computedValue("fatFreeMassKg")).isEqualTo("54.4");
    }

    @Test
    void 탈퇴하면_체성분_측정도_지운다() throws Exception{
        Member member = saveMember("jmcomp08" , "체성분여덟");
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-11-01").param("weightKg" , "68.0")
                .param("consent" , "true")).andExpect(redirectedUrl(BACK));

        assertThat(accountService.withdraw(member.getId() , PASSWORD , REQUESTER).outcome()).isEqualTo(AccountService.CheckedOutcome.DONE);

        entityManager.flush();
        entityManager.clear();
        assertThat(count(member)).isZero();
    }

    private MyTarget targetOf(MockHttpServletRequestBuilder request) throws Exception{
        return (MyTarget) mockMvc.perform(request).andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("myTarget");
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 40세 남 173.4 cm 68.0 kg, 활동 질문은 답하지 않음 (저활동적) → 섭취기준의 권장량 2,500 kcal
    private void saveBody(Member member){
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, consented_at, updated_at) values (?, 'MALE', ?, 173.4, 68.0, ?, ?)" ,
                member.getId() , MealDay.today().getYear() - 40 , java.sql.Timestamp.from(Instant.now()) , java.sql.Timestamp.from(Instant.now()));
    }

    private int count(Member member){
        entityManager.flush();
        return jdbcTemplate.queryForObject("select count(*) from body_compositions where member_id = ?" , Integer.class , member.getId());
    }

    private Map<String,Object> row(Member member){
        entityManager.flush();
        return jdbcTemplate.queryForMap("select * from body_compositions where member_id = ? order by measured_at desc limit 1" , member.getId());
    }

    private Long idOf(Member member){
        return ((Number) row(member).get("id")).longValue();
    }

    private Cookie login(Member member){
        return new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
