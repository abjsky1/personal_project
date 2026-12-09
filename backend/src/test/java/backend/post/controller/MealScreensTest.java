package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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

// 끼니와 내 기록의 화면(JSP)을 실제 Tomcat으로 끝까지 그려 본다 (JM-51)
// MemberMealsTest는 MockMvc라 JSP를 그리지 않고 화면 이름과 Model만 본다. 그래서 JSP 안의 틀린 식이 테스트를 지나
// 로컬 화면에서 처음 500으로 나왔다 (${day.empty}: empty는 EL의 예약어라 이름으로 쓸 수 없다). 여기서는 200과 보이는 글자를 본다
//
// 실제 서버가 받은 요청은 테스트와 다른 트랜잭션이라 @Transactional로 되돌릴 수 없다. 만든 회원과 글은 @AfterEach에서 지운다
// @TestPropertySource를 BrokenRequestValueTest와 똑같이 두어 그 테스트가 띄운 서버(스프링 컨텍스트)를 같이 쓴다 (다르면 서버를 한 번 더 띄운다)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.admin.token=test-admin-token")
class MealScreensTest {

    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.63" , "JmTest/1.0");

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
            jdbcTemplate.update("delete from member_logins where member_id = ?" , memberId);
            jdbcTemplate.update("delete from user_events where member_id = ?" , memberId);
            jdbcTemplate.update("delete from members where id = ?" , memberId);
        }
    }

    @Test
    void 글쓰기와_글과_내_기록_화면이_끝까지_그려진다() throws Exception{
        Member member = memberRepository.saveAndFlush(new Member("jmscreen01" , "jmscreen01@example.com" ,
                passwordEncoder.encode("jjikmuk-1234") , "화면끼니"));
        memberId = member.getId();
        LocalDate day = MealDay.today().minusDays(2);
        Post lunch = savePost(member , Meal.LUNCH , day);
        savePost(member , Meal.DINNER , day);
        jdbcTemplate.update("update food_analyses set status = 'DONE', total_kcal = 500, carbs_g = 60, protein_g = 20, fat_g = 15"
                + " where post_id = ?" , lunch.getId());
        String login = "jm_login=" + loginService.start(memberId , true , REQUESTER);

        // 글쓰기: 끼니 다섯과 먹은 날 칸. 지금 시각으로 고른 끼니와 날이 미리 골라져 있다
        MealDay now = MealDay.guess(Instant.now());
        Response write = get("/posts/new" , login);
        assertThat(write.status()).isEqualTo(200);
        assertThat(write.body()).contains("value=\"BREAKFAST\"" , "value=\"SNACK\"" , "먹은 날")
                .containsPattern("<input[^>]*value=\"" + now.meal() + "\"[^>]*checked")
                .containsPattern("<input[^>]*name=\"eatenOn\"[^>]*value=\"" + now.eatenOn() + "\"");

        // 글쓴 회원이 보는 글: 끼니와 날짜를 고치는 칸
        Response detail = get("/posts/" + lunch.getId() , login);
        assertThat(detail.status()).isEqualTo(200);
        assertThat(detail.body()).contains("끼니와 날짜" , "action=\"/posts/" + lunch.getId() + "/meal\"");

        // 글이 있는 날의 내 기록: 끼니 묶음과 분석이 끝난 글의 칼로리, 분석 중인 글
        Response myDay = get("/me/days?date=" + day , login);
        assertThat(myDay.status()).isEqualTo(200);
        assertThat(myDay.body()).contains("점심" , "저녁" , "500 kcal" , "분석 중");

        // 글이 없는 날(오늘)의 내 기록
        Response empty = get("/me/days" , login);
        assertThat(empty.status()).isEqualTo(200);
        assertThat(empty.body()).contains("이날 먹은 기록이 없어요");
    }

    // 사진 파일까지 저장한 회원의 글과 분석 기록 (분석 중)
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
        return new Response(response.statusCode() , response.body());
    }

    private record Response(int status , String body) {
    }
}
