package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.dto.MyDay;
import backend.post.model.dto.PostCreateForm;
import backend.post.model.dto.PostSummary;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.post.service.MemberMealFiller;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 끼니와 내 기록 (JM-51, 기획서 20.5, 20.6, 20.10)
// - 회원의 글에는 끼니(공개)와 먹은 날(내 기록에만)이 있다. 올릴 때 고르고 글쓴 회원만 고친다
// - 내 기록은 그날 먹은 내 글을 끼니별로 묶고, 분석이 끝난 글의 칼로리와 탄단지를 더한다 (확정했으면 확정한 값)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.upload-dir=build/test-uploads",
        "app.rate-limit.upload-per-browser-per-minute=1000",
        "app.rate-limit.upload-per-browser-per-day=1000",
        "app.rate-limit.upload-per-ip-per-day=1000",
        "app.rate-limit.upload-total-per-day=1000000"})
class MemberMealsTest {

    private static final String FORM_TOKEN = "c".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.62" , "JmTest/1.0");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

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

    private final MockMultipartFile photo = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200));

    @Test
    void 회원이_고른_끼니와_먹은_날로_저장된다() throws Exception{
        Member member = saveMember("jmmeal01" , "끼니하나");
        LocalDate yesterday = MealDay.today().minusDays(1);

        mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member)).param("meal" , "DINNER")
                .param("eatenOn" , yesterday.toString())).andExpect(status().is3xxRedirection());

        Post saved = latestPost();
        assertThat(saved.getMeal()).isEqualTo(Meal.DINNER);
        assertThat(saved.getEatenOn()).isEqualTo(yesterday);
    }

    @Test
    void 끼니와_먹은_날을_보내지_않으면_지금_시각으로_고른다() throws Exception{
        Member member = saveMember("jmmeal02" , "끼니둘");
        MealDay before = MealDay.guess(Instant.now());

        mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member))).andExpect(status().is3xxRedirection());

        MealDay after = MealDay.guess(Instant.now());
        Post saved = latestPost();
        // 요청 사이에 끼니의 경계(예: 10:59 → 11:00)를 지날 수 있어서 앞뒤 둘 중 하나면 맞다
        assertThat(new MealDay(saved.getMeal() , saved.getEatenOn())).isIn(before , after);
    }

    @Test
    void 틀린_끼니나_먹은_날이면_글쓰기_화면에_문구를_보이고_저장하지_않는다() throws Exception{
        Member member = saveMember("jmmeal03" , "끼니셋");
        long before = postRepository.count();

        mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member)).param("meal" , "BRUNCH"))
                .andExpect(view().name("posts/new")).andExpect(model().attributeHasFieldErrors("form" , "meal"));
        mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member))
                .param("eatenOn" , MealDay.today().plusDays(1).toString()))
                .andExpect(view().name("posts/new")).andExpect(model().attributeHasFieldErrors("form" , "eatenOn"));
        MvcResult wrongShape = mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member)).param("eatenOn" , "12/09"))
                .andExpect(view().name("posts/new")).andReturn();
        assertThat(wrongShape.getModelAndView().getModel().get("today")).isEqualTo(MealDay.today().toString());

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 비회원의_글은_끼니와_먹은_날이_없다() throws Exception{
        mockMvc.perform(multipart("/posts").file(photo).param("nickname" , "비회원끼니").param("password" , "1234").param("meal" , "LUNCH")
                .param("eatenOn" , MealDay.today().toString())).andExpect(status().is3xxRedirection());

        Post saved = latestPost();
        assertThat(saved.getMemberId()).isNull();
        assertThat(saved.getMeal()).isNull();
        assertThat(saved.getEatenOn()).isNull();
    }

    @Test
    void 글쓰기_화면은_회원에게만_끼니와_먹은_날을_미리_골라_둔다() throws Exception{
        Member member = saveMember("jmmeal05" , "끼니다섯");

        MvcResult mine = mockMvc.perform(csrf(get("/posts/new")).cookie(login(member))).andExpect(status().isOk()).andReturn();
        PostCreateForm form = (PostCreateForm) mine.getModelAndView().getModel().get("form");
        assertThat(Meal.parse(form.getMeal())).isNotNull();
        assertThat(MealDay.parseDay(form.getEatenOn())).isNotNull();

        MvcResult guest = mockMvc.perform(get("/posts/new")).andExpect(status().isOk()).andReturn();
        PostCreateForm guestForm = (PostCreateForm) guest.getModelAndView().getModel().get("form");
        assertThat(guestForm.getMeal()).isNull();
        assertThat(guest.getModelAndView().getModel()).doesNotContainKey("meals");
    }

    @Test
    void 끼니와_날짜는_글쓴_회원만_고친다() throws Exception{
        Member owner = saveMember("jmmeal06" , "끼니여섯");
        Member other = saveMember("jmmeal06b" , "남의끼니여섯");
        Post mine = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        Post guest = postRepository.saveAndFlush(new Post("비회원여섯" , passwordEncoder.encode("1234") , null , "g6.jpg" , "g6-t.jpg" , null));
        LocalDate twoDaysAgo = MealDay.today().minusDays(2);

        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/meal")).cookie(login(other)).param("meal" , "SNACK")
                .param("eatenOn" , twoDaysAgo.toString())).andExpect(status().isForbidden());
        mockMvc.perform(post("/posts/" + mine.getId() + "/meal").param("meal" , "SNACK").param("eatenOn" , twoDaysAgo.toString()))
                .andExpect(status().isForbidden());
        mockMvc.perform(csrf(post("/posts/" + guest.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , twoDaysAgo.toString())).andExpect(status().isForbidden());
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , MealDay.today().minusDays(400).toString()))
                .andExpect(flash().attribute("mealError" , MealFields.DAY_RANGE_MESSAGE))
                .andExpect(redirectedUrl("/posts/" + mine.getId() + "#post-meal"));
        assertThat(reload(mine).getMeal()).isEqualTo(Meal.LUNCH);
        assertThat(reload(guest).getMeal()).isNull();

        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , twoDaysAgo.toString())).andExpect(redirectedUrl("/posts/" + mine.getId()));

        Post changed = reload(mine);
        assertThat(changed.getMeal()).isEqualTo(Meal.SNACK);
        assertThat(changed.getEatenOn()).isEqualTo(twoDaysAgo);
    }

    @Test
    void 끼니는_남에게도_보이고_고치는_칸은_글쓴_회원에게만_있다() throws Exception{
        Member owner = saveMember("jmmeal07" , "끼니일곱");
        Post mine = saveMemberPost(owner , Meal.DINNER , MealDay.today() , PostVisibility.PUBLIC);

        MvcResult others = mockMvc.perform(get("/posts/" + mine.getId())).andExpect(status().isOk()).andReturn();
        assertThat(((PostSummary) others.getModelAndView().getModel().get("post")).meal()).isEqualTo(Meal.DINNER);
        assertThat(others.getModelAndView().getModel()).doesNotContainKey("meals");

        MvcResult own = mockMvc.perform(get("/posts/" + mine.getId()).cookie(login(owner))).andExpect(status().isOk()).andReturn();
        assertThat(own.getModelAndView().getModel()).containsKey("meals");
        // 글쓴이의 화면에는 먹은 날이 있어서 브라우저에 남기지 않는다 (함께 쓰는 PC에서 로그아웃한 뒤 뒤로 가기). 남의 화면은 그대로
        assertThat(own.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
        String othersCache = others.getResponse().getHeader(HttpHeaders.CACHE_CONTROL);
        assertThat(othersCache == null || !othersCache.contains("no-store")).isTrue();
    }

    @Test
    void 끼니_고치기는_양식_토큰과_살아_있는_내_글이_있어야_하고_틀린_값은_문구로_돌려준다() throws Exception{
        Member owner = saveMember("jmmeal11" , "끼니열하나");
        Member other = saveMember("jmmeal11b" , "남의끼니열하나");
        Post mine = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        Post othersPrivate = saveMemberPost(other , Meal.LUNCH , MealDay.today() , PostVisibility.PRIVATE);
        Post deleted = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);
        String day = MealDay.today().toString();

        // 로그인했어도 우리 화면의 양식 토큰(_csrf)이 없으면 403 (FORM_EXPIRED)
        mockMvc.perform(post("/posts/" + mine.getId() + "/meal").cookie(login(owner)).param("meal" , "SNACK").param("eatenOn" , day))
                .andExpect(status().isForbidden());
        // 남의 나만 보기 글과 지운 글은 없는 글 (404)
        mockMvc.perform(csrf(post("/posts/" + othersPrivate.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , day)).andExpect(status().isNotFound());
        mockMvc.perform(csrf(post("/posts/" + deleted.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , day)).andExpect(status().isNotFound());
        // 소문자 끼니와 없는 날짜(2월 30일)는 문구로 돌려준다
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/meal")).cookie(login(owner)).param("meal" , "snack").param("eatenOn" , day))
                .andExpect(flash().attribute("mealError" , MealFields.MEAL_MESSAGE));
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , "2026-02-30")).andExpect(flash().attribute("mealError" , MealFields.DAY_MESSAGE));

        assertThat(reload(mine).getMeal()).isEqualTo(Meal.LUNCH);
        assertThat(reload(othersPrivate).getMeal()).isEqualTo(Meal.LUNCH);
    }

    @Test
    void 일년이_지난_글도_날짜를_그대로_두면_끼니를_고친다() throws Exception{
        Member owner = saveMember("jmmeal12" , "끼니열둘");
        Post old = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        LocalDate longAgo = MealDay.today().minusDays(400);
        jdbcTemplate.update("update posts set eaten_on = ? where id = ?" , java.sql.Date.valueOf(longAgo) , old.getId());
        entityManager.clear();

        mockMvc.perform(csrf(post("/posts/" + old.getId() + "/meal")).cookie(login(owner)).param("meal" , "DINNER")
                .param("eatenOn" , longAgo.toString())).andExpect(redirectedUrl("/posts/" + old.getId()));
        Post changed = reload(old);
        assertThat(changed.getMeal()).isEqualTo(Meal.DINNER);
        assertThat(changed.getEatenOn()).isEqualTo(longAgo);

        // 1년 밖의 다른 날로는 바꾸지 않는다
        mockMvc.perform(csrf(post("/posts/" + old.getId() + "/meal")).cookie(login(owner)).param("meal" , "SNACK")
                .param("eatenOn" , longAgo.minusDays(1).toString())).andExpect(flash().attribute("mealError" , MealFields.DAY_RANGE_MESSAGE));
        assertThat(reload(old).getMeal()).isEqualTo(Meal.DINNER);
        assertThat(reload(old).getEatenOn()).isEqualTo(longAgo);
    }

    @Test
    void 내_기록은_그날의_내_글을_끼니별로_더한다() throws Exception{
        Member owner = saveMember("jmmeal08" , "끼니여덟");
        Member other = saveMember("jmmeal08b" , "남의끼니여덟");
        LocalDate day = MealDay.today().minusDays(3);
        Post lunchAi = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        Post lunchReal = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        Post dinnerPending = saveMemberPost(owner , Meal.DINNER , day , PostVisibility.PUBLIC);
        Post breakfastPrivate = saveMemberPost(owner , Meal.BREAKFAST , day , PostVisibility.PRIVATE);
        Post othersPost = saveMemberPost(other , Meal.LUNCH , day , PostVisibility.PUBLIC);
        Post dayBefore = saveMemberPost(owner , Meal.LUNCH , day.minusDays(1) , PostVisibility.PUBLIC);
        Post deleted = saveMemberPost(owner , Meal.LUNCH , day , PostVisibility.PUBLIC);
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);
        done(lunchAi , "500" , "60" , "20" , "15");
        done(lunchReal , "800" , "90" , "40" , "30");
        confirm(lunchReal , "400" , "50" , "30" , "10");
        done(breakfastPrivate , "300" , "40" , "10" , "10");
        done(othersPost , "1000" , "100" , "50" , "40");
        done(dayBefore , "700" , "80" , "30" , "20");
        done(deleted , "600" , "70" , "30" , "20");
        entityManager.clear();

        mockMvc.perform(get("/me/days")).andExpect(redirectedUrl("/login"));
        MvcResult page = mockMvc.perform(get("/me/days").param("date" , day.toString()).cookie(login(owner))).andExpect(status().isOk())
                .andExpect(view().name("member/my-days")).andReturn();
        MyDay myDay = (MyDay) page.getModelAndView().getModel().get("day");

        // 500(AI) + 400(확정한 값, AI의 800이 아니라) + 300(나만 보기도 내 기록에는 들어간다)
        assertThat(myDay.totalKcal()).isEqualByComparingTo("1200");
        assertThat(myDay.carbsG()).isEqualByComparingTo("150");
        assertThat(myDay.proteinG()).isEqualByComparingTo("60");
        assertThat(myDay.fatG()).isEqualByComparingTo("35");
        // 에너지로: 탄수화물 600, 단백질 240, 지방 315 kcal (합 1,155)
        assertThat(List.of(myDay.carbsPercent() , myDay.proteinPercent() , myDay.fatPercent())).containsExactly(52 , 21 , 27);
        assertThat(myDay.countedCount()).isEqualTo(3);
        assertThat(myDay.aiCount()).isEqualTo(2);
        assertThat(myDay.uncountedCount()).isEqualTo(1);
        assertThat(myDay.meals()).extracting(MyDay.MealGroup::meal).containsExactly(Meal.BREAKFAST , Meal.LUNCH , Meal.DINNER);
        MyDay.MealGroup lunch = myDay.meals().get(1);
        assertThat(lunch.kcal()).isEqualByComparingTo("900");
        assertThat(lunch.items()).extracting(MyDay.DayItem::postId).containsExactly(lunchAi.getId() , lunchReal.getId());
        assertThat(lunch.items()).extracting(MyDay.DayItem::shownBy).containsExactly("AI" , "REAL");
        MyDay.DayItem pending = myDay.meals().get(2).items().get(0);
        assertThat(pending.postId()).isEqualTo(dinnerPending.getId());
        assertThat(pending.kcal()).isNull();
        assertThat(pending.note()).isEqualTo("분석 중");
        assertThat(myDay.meals().get(0).items().get(0).privatePost()).isTrue();
        assertThat(myDay.previousDay()).isEqualTo(day.minusDays(1).toString());
        assertThat(myDay.nextDay()).isEqualTo(day.plusDays(1).toString());
    }

    @Test
    void 내_기록의_날짜가_없거나_틀리거나_앞날이면_오늘이다() throws Exception{
        Member owner = saveMember("jmmeal09" , "끼니아홉");

        // 아주 먼 옛날(LocalDate.MIN과 2000년 전)도 500이 아니라 오늘로
        for(String date : new String[] {null, "abc", MealDay.today().plusDays(5).toString(), "-999999999-01-01", "1999-12-31"}){
            MockHttpServletRequestBuilder request = get("/me/days").cookie(login(owner));
            if(date != null){
                request = request.param("date" , date);
            }
            MyDay myDay = (MyDay) mockMvc.perform(request).andExpect(status().isOk()).andReturn().getModelAndView().getModel().get("day");
            // 먹은 날로 치는 오늘: 새벽 5시 전이면 어제 (방금 올린 야식이 있는 날)
            assertThat(myDay.day()).isEqualTo(MealDay.currentDay());
            assertThat(myDay.today()).isTrue();
            assertThat(myDay.nextDay()).isNull();
            assertThat(myDay.meals()).isEmpty();
        }
    }

    @Test
    void 끼니가_생기기_전의_회원_글은_올린_시각으로_채운다(){
        Member owner = saveMember("jmmeal10" , "끼니열");
        Post old = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        Post guest = postRepository.saveAndFlush(new Post("비회원열끼니" , passwordEncoder.encode("1234") , null , "g10m.jpg" , "g10m-t.jpg" , null));
        jdbcTemplate.update("update posts set meal = null, eaten_on = null where id = ?" , old.getId());
        entityManager.clear();

        new MemberMealFiller(postRepository).fill();

        Post filled = reload(old);
        MealDay expected = MealDay.guess(filled.getCreatedAt());
        assertThat(filled.getMeal()).isEqualTo(expected.meal());
        assertThat(filled.getEatenOn()).isEqualTo(expected.eatenOn());
        assertThat(reload(guest).getMeal()).isNull();
        assertThat(reload(guest).getEatenOn()).isNull();
    }

    @Test
    void 지난_글의_찍은_시각이_1년_밖이면_올린_시각으로_채운다(){
        Member owner = saveMember("jmmeal13" , "끼니열셋");
        Post old = saveMemberPost(owner , Meal.LUNCH , MealDay.today() , PostVisibility.PUBLIC);
        // 찍은 시각은 1988년부터 받는다 (JM-112). 2020년에 찍은 사진을 올린 글
        jdbcTemplate.update("update posts set meal = null, eaten_on = null, photo_taken_at = ? where id = ?" ,
                java.sql.Timestamp.from(Instant.parse("2020-05-05T03:00:00Z")) , old.getId());
        entityManager.clear();

        new MemberMealFiller(postRepository).fill();

        Post filled = reload(old);
        MealDay expected = MealDay.guess(filled.getCreatedAt());
        assertThat(filled.getMeal()).isEqualTo(expected.meal());
        assertThat(filled.getEatenOn()).isEqualTo(expected.eatenOn());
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
                new BigDecimal(fat) , java.sql.Timestamp.from(Instant.now()) , post.getId());
    }

    private Post latestPost(){
        return postRepository.findAll().stream().max((a , b) -> Long.compare(a.getId() , b.getId())).orElseThrow();
    }

    private Post reload(Post post){
        entityManager.flush();
        entityManager.clear();
        return postRepository.findById(post.getId()).orElseThrow();
    }

    private Cookie login(Member member){
        return new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
    }

    // 우리 화면에서 보낸 form처럼: 쿠키 jm_form과 같은 값을 _csrf로 (MemberFormToken)
    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }

    private static MockMultipartHttpServletRequestBuilder csrf(MockMultipartHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
