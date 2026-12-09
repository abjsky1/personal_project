package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;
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

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.body.model.dto.BodyForm;
import backend.body.model.dto.DailyTarget;
import backend.body.model.dto.DayCompare;
import backend.body.model.dto.MyTarget;
import backend.body.model.dto.TodayLine;
import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Goal;
import backend.body.model.entity.MemberBody;
import backend.body.model.entity.Sex;
import backend.body.model.entity.WorkStyle;
import backend.body.model.repository.MemberBodyRepository;
import backend.body.model.vo.ActivityLevel;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.AccountService;
import backend.member.service.LoginService;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 마이페이지의 몸과 권장량 (JM-116, 기획서 20.3, 20.10의 5, 6, 12, 20.11)
// - 몸 정보는 필수 칸 없이 넣은 만큼 저장하고, 처음 저장할 때 따로 동의를 받는다. 지우면 DB에서 바로 지운다
// - 내 기록은 권장량과 견주고, 피드 맨 위에는 오늘 지금까지의 칼로리 한 줄 (본인에게만)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BodyPagesTest {

    private static final String FORM_TOKEN = "d".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.64" , "JmTest/1.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private MemberBodyRepository memberBodyRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private ImageStorage imageStorage;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 로그인하지_않으면_로그인_화면으로_보낸다() throws Exception{
        mockMvc.perform(get("/me/body")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(csrf(post("/me/body")).param("sex" , "MALE").param("consent" , "true")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(csrf(post("/me/body/delete"))).andExpect(redirectedUrl("/login"));
    }

    @Test
    void 처음_저장할_때는_동의해야_하고_동의하면_넣은_칸만_저장한다() throws Exception{
        Member member = saveMember("jmbody01" , "몸하나");

        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "FEMALE").param("birthYear" , "1990"))
                .andExpect(view().name("member/my-body")).andExpect(model().attributeHasFieldErrors("bodyForm" , "consent"));
        assertThat(memberBodyRepository.findById(member.getId())).isEmpty();

        Instant before = Instant.now().minusSeconds(1);
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "FEMALE").param("birthYear" , "1990").param("heightCm" , "")
                .param("weightKg" , " 54.5 ").param("workStyle" , "MOVING").param("consent" , "true"))
                .andExpect(redirectedUrl("/me/body")).andExpect(flash().attribute("bodyNotice" , "몸 정보를 저장했어요."));

        MemberBody saved = reload(member);
        assertThat(saved.getSex()).isEqualTo(Sex.FEMALE);
        assertThat(saved.getBirthYear()).isEqualTo((short) 1990);
        assertThat(saved.getHeightCm()).isNull();
        assertThat(saved.getWeightKg()).isEqualByComparingTo("54.5");
        assertThat(saved.getWorkStyle()).isEqualTo(WorkStyle.MOVING);
        assertThat(saved.getExerciseBand()).isNull();
        assertThat(saved.getStrengthTraining()).isNull();
        assertThat(saved.getConsentedAt()).isAfter(before);
    }

    @Test
    void 저장한_뒤에는_동의_칸_없이_고치고_동의한_때는_그대로다() throws Exception{
        Member member = saveMember("jmbody02" , "몸둘");
        saveBody(member);
        Instant consented = reload(member).getConsentedAt();

        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE").param("birthYear" , "1986").param("heightCm" , "173.4")
                .param("weightKg" , "68").param("exerciseBand" , "OVER_300").param("strengthTraining" , "YES"))
                .andExpect(redirectedUrl("/me/body"));

        MemberBody changed = reload(member);
        assertThat(changed.getHeightCm()).isEqualByComparingTo("173.4");
        assertThat(changed.getExerciseBand()).isEqualTo(ExerciseBand.OVER_300);
        assertThat(changed.getStrengthTraining()).isTrue();
        // 비운 칸은 비운다 (활동의 첫 질문)
        assertThat(changed.getWorkStyle()).isNull();
        assertThat(changed.getConsentedAt()).isEqualTo(consented);
    }

    @Test
    void 틀린_값은_칸마다_문구를_보이고_저장하지_않는다() throws Exception{
        Member member = saveMember("jmbody03" , "몸셋");
        int thisYear = MealDay.today().getYear();

        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "OTHER").param("birthYear" , String.valueOf(thisYear - 13))
                .param("heightCm" , "99.9").param("weightKg" , "60.25").param("workStyle" , "RUNNING").param("exerciseBand" , "ALWAYS")
                .param("strengthTraining" , "MAYBE").param("goal" , "BULK").param("consent" , "true"))
                .andExpect(view().name("member/my-body"))
                .andExpect(model().attributeHasFieldErrors("bodyForm" , "sex" , "birthYear" , "heightCm" , "weightKg" , "workStyle" ,
                        "exerciseBand" , "strengthTraining" , "goal"));
        // 숫자가 아닌 값과 범위 밖 (몸무게 251, 출생 연도 120년보다 전)
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("birthYear" , String.valueOf(thisYear - 121)).param("heightCm" , "abc")
                .param("weightKg" , "251").param("consent" , "true"))
                .andExpect(model().attributeHasFieldErrors("bodyForm" , "birthYear" , "heightCm" , "weightKg"));
        // 한 칸도 넣지 않으면 지우기로 안내한다
        MvcResult blank = mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("consent" , "true"))
                .andExpect(view().name("member/my-body")).andReturn();
        assertThat(blank.getModelAndView().getModel().toString()).contains("한 칸 이상 넣어 주세요");
        assertThat(memberBodyRepository.findById(member.getId())).isEmpty();
        // 경계의 값은 받는다: 만 14세가 되는 해, 키 230, 몸무게 25
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("birthYear" , String.valueOf(thisYear - 14)).param("heightCm" , "230")
                .param("weightKg" , "25").param("consent" , "true")).andExpect(redirectedUrl("/me/body"));
    }

    @Test
    void 양식_토큰이_없으면_저장하지도_지우지도_않는다() throws Exception{
        Member member = saveMember("jmbody04" , "몸넷");
        saveBody(member);

        mockMvc.perform(post("/me/body").cookie(login(member)).param("sex" , "MALE")).andExpect(status().isForbidden());
        mockMvc.perform(post("/me/body/delete").cookie(login(member))).andExpect(status().isForbidden());

        assertThat(reload(member).getSex()).isEqualTo(Sex.FEMALE);
    }

    @Test
    void 몸_정보를_지우면_DB에서_바로_지운다() throws Exception{
        Member member = saveMember("jmbody05" , "몸다섯");
        saveBody(member);

        mockMvc.perform(csrf(post("/me/body/delete")).cookie(login(member)))
                .andExpect(redirectedUrl("/me/body")).andExpect(flash().attribute("bodyNotice" , "몸 정보를 지웠어요."));
        assertThat(memberBodyRepository.findById(member.getId())).isEmpty();
        mockMvc.perform(csrf(post("/me/body/delete")).cookie(login(member))).andExpect(flash().attribute("bodyNotice" , "지울 몸 정보가 없어요."));
        // 지운 뒤에 다시 저장하려면 다시 동의해야 한다
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE"))
                .andExpect(model().attributeHasFieldErrors("bodyForm" , "consent"));
    }

    @Test
    void 몸_화면과_내_기록에_단계별_권장량이_나온다() throws Exception{
        Member member = saveMember("jmbody06" , "몸여섯");

        // 몸 정보가 없으면 권장량 없이 넣으라는 안내, 내 기록은 견주지 않는다
        MyTarget none = (MyTarget) mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(status().isOk())
                .andExpect(model().attribute("hasBody" , false)).andReturn().getModelAndView().getModel().get("myTarget");
        assertThat(none.target()).isNull();
        mockMvc.perform(get("/me/days").cookie(login(member))).andExpect(model().attributeDoesNotExist("compare"))
                .andExpect(model().attributeExists("myTarget"));

        // 성별과 출생 연도만: 표의 값 (40세 여 1,900 kcal)
        saveBody(member);
        MyTarget table = (MyTarget) mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(model().attribute("hasBody" , true))
                .andReturn().getModelAndView().getModel().get("myTarget");
        assertThat(table.target().basis()).isEqualTo(DailyTarget.Basis.TABLE);

        // 그날의 글과 견준다: 지난 날 점심 1,000 kcal는 권장량의 53% → 적어요
        LocalDate day = MealDay.today().minusDays(2);
        Post lunch = saveMemberPost(member , Meal.LUNCH , day);
        done(lunch , "1000" , "120" , "40" , "30");
        DayCompare compare = (DayCompare) mockMvc.perform(get("/me/days?date=" + day).cookie(login(member))).andExpect(status().isOk())
                .andReturn().getModelAndView().getModel().get("compare");
        assertThat(compare.targetKcal()).isEqualTo(table.target().kcal());
        assertThat(compare.eatenKcal()).isEqualTo(1000);
        assertThat(compare.kcalStatus()).isEqualTo("적어요");
        assertThat(compare.counted()).isTrue();
    }

    @Test
    void 피드_맨_위의_오늘_한_줄은_로그인한_회원에게만_첫_쪽에_보이고_브라우저에_남기지_않는다() throws Exception{
        Member member = saveMember("jmbody07" , "몸일곱");
        // 먹은 날로 치는 오늘의 글 둘 (하나는 분석 중이라 더하지 않는다)
        Post done = saveMemberPost(member , Meal.LUNCH , MealDay.currentDay());
        done(done , "650.5" , "80" , "20" , "25");
        saveMemberPost(member , Meal.DINNER , MealDay.currentDay());

        MvcResult noBody = mockMvc.perform(get("/").cookie(login(member))).andExpect(status().isOk()).andReturn();
        // 650.5는 화면의 fmt:formatNumber처럼 650 (0.5는 짝수 쪽, 내 기록과 피드 카드의 숫자와 같게)
        assertThat(noBody.getModelAndView().getModel().get("todayLine")).isEqualTo(new TodayLine(650 , null , null));
        assertThat(noBody.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");

        saveBody(member);
        TodayLine withTarget = (TodayLine) mockMvc.perform(get("/").cookie(login(member))).andReturn().getModelAndView().getModel().get("todayLine");
        assertThat(withTarget.targetKcal()).isNotNull();

        // 둘째 쪽과 비회원에게는 없다. 비회원의 피드는 전처럼 no-store를 붙이지 않는다
        mockMvc.perform(get("/?page=2").cookie(login(member))).andExpect(model().attributeDoesNotExist("todayLine"));
        MvcResult guest = mockMvc.perform(get("/")).andExpect(model().attributeDoesNotExist("todayLine")).andReturn();
        assertThat(guest.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isNull();
    }

    @Test
    void 탈퇴하면_몸_정보도_지운다(){
        Member member = saveMember("jmbody08" , "몸여덟");
        saveBody(member);

        assertThat(accountService.withdraw(member.getId() , PASSWORD , REQUESTER).outcome()).isEqualTo(AccountService.CheckedOutcome.DONE);

        entityManager.flush();
        entityManager.clear();
        assertThat(memberBodyRepository.findById(member.getId())).isEmpty();
    }

    @Test
    void 활동을_답하면_그_단계의_식으로_구한다() throws Exception{
        Member member = saveMember("jmbody09" , "몸아홉");
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE").param("birthYear" , String.valueOf(MealDay.today().getYear() - 40))
                .param("heightCm" , "173.4").param("weightKg" , "68.0").param("workStyle" , "SITTING").param("exerciseBand" , "FROM_150_TO_300")
                .param("consent" , "true")).andExpect(redirectedUrl("/me/body"));

        MyTarget target = (MyTarget) mockMvc.perform(get("/me/body").cookie(login(member))).andReturn().getModelAndView().getModel().get("myTarget");
        assertThat(target.target().basis()).isEqualTo(DailyTarget.Basis.FORMULA);
        assertThat(target.target().level()).isEqualTo(ActivityLevel.ACTIVE);
        // 662 - 9.53 × 40 + 1.25 × (15.91 × 68 + 539.6 × 1.734) = 2,803 → 2,800, 단백질 68 × 0.9125 = 62.05 → 62
        assertThat(target.target().kcal()).isEqualTo(2800);
        assertThat(target.target().proteinG()).isEqualTo(62);
    }

    @Test
    void 목표를_저장하면_몸_화면과_내_기록과_피드의_권장량이_목표대로_바뀐다() throws Exception{
        Member member = saveMember("jmbody10" , "몸열");
        String birthYear = String.valueOf(MealDay.today().getYear() - 40);
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE").param("birthYear" , birthYear).param("heightCm" , "173.4")
                .param("weightKg" , "68.0").param("strengthTraining" , "YES").param("goal" , "LOSE").param("consent" , "true"))
                .andExpect(redirectedUrl("/me/body"));
        assertThat(reload(member).getGoal()).isEqualTo(Goal.LOSE);

        // 몸 화면: 유지 2,500에서 500을 던 2,000 kcal, 근력운동을 해서 단백질 68 × 1.6 = 109 g. 칸에는 고른 목표가 남는다
        MvcResult body = mockMvc.perform(get("/me/body").cookie(login(member))).andExpect(status().isOk()).andReturn();
        MyTarget target = (MyTarget) body.getModelAndView().getModel().get("myTarget");
        assertThat(target.target().kcal()).isEqualTo(2000);
        assertThat(target.target().proteinG()).isEqualTo(109);
        assertThat(target.goalNotes()).isNotEmpty();
        assertThat(((BodyForm) body.getModelAndView().getModel().get("bodyForm")).getGoal()).isEqualTo("LOSE");

        // 내 기록과 피드도 같은 목표로 견준다
        Post post = saveMemberPost(member , Meal.LUNCH , MealDay.currentDay());
        done(post , "500" , "60" , "30" , "15");
        DayCompare compare = (DayCompare) mockMvc.perform(get("/me/days").cookie(login(member))).andReturn().getModelAndView().getModel()
                .get("compare");
        assertThat(compare.targetKcal()).isEqualTo(2000);
        TodayLine line = (TodayLine) mockMvc.perform(get("/").cookie(login(member))).andReturn().getModelAndView().getModel().get("todayLine");
        assertThat(line).isEqualTo(new TodayLine(500 , 2000 , "감량 목표"));

        // 목표를 건강 유지로 바꾸면 섭취기준의 값으로 돌아온다 (고르지 않고 저장해도 건강 유지)
        mockMvc.perform(csrf(post("/me/body")).cookie(login(member)).param("sex" , "MALE").param("birthYear" , birthYear).param("heightCm" , "173.4")
                .param("weightKg" , "68.0").param("strengthTraining" , "YES")).andExpect(redirectedUrl("/me/body"));
        assertThat(reload(member).getGoal()).isNull();
        TodayLine back = (TodayLine) mockMvc.perform(get("/").cookie(login(member))).andReturn().getModelAndView().getModel().get("todayLine");
        assertThat(back).isEqualTo(new TodayLine(500 , 2500 , "권장"));
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 성별과 출생 연도만 넣은 몸 정보 (40세 여자, 단계 1)
    private void saveBody(Member member){
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, consented_at, updated_at) values (?, 'FEMALE', ?, ?, ?)" ,
                member.getId() , MealDay.today().getYear() - 40 , java.sql.Timestamp.from(Instant.now()) , java.sql.Timestamp.from(Instant.now()));
    }

    private MemberBody reload(Member member){
        entityManager.flush();
        entityManager.clear();
        return memberBodyRepository.findById(member.getId()).orElseThrow();
    }

    private Post saveMemberPost(Member member , Meal meal , LocalDate eatenOn){
        Post post = Post.byMember(member.getId() , member.getNickname() , PostVisibility.PUBLIC , new MealDay(meal , eatenOn) , null ,
                imageStorage.saveJpeg(TestImages.jpeg(40 , 40)) , imageStorage.saveJpeg(TestImages.jpeg(20 , 20)) , null);
        Post saved = postRepository.saveAndFlush(post);
        foodAnalysisRepository.saveAndFlush(new FoodAnalysis(saved));
        return saved;
    }

    private void done(Post post , String kcal , String carbs , String protein , String fat){
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = ?, carbs_g = ?, protein_g = ?, fat_g = ? where post_id = ?" ,
                new BigDecimal(kcal) , new BigDecimal(carbs) , new BigDecimal(protein) , new BigDecimal(fat) , post.getId());
        // JPA가 들고 있는 분석 중의 FoodAnalysis를 버려야 화면이 SQL로 바꾼 값을 읽는다
        entityManager.flush();
        entityManager.clear();
    }

    private Cookie login(Member member){
        return new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
    }

    // 우리 화면에서 보낸 form처럼: 쿠키 jm_form과 같은 값을 _csrf로 (MemberFormToken)
    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
