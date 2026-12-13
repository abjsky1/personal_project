package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.dto.FoodCandidates;
import backend.analysis.model.dto.FoodCandidates.Candidate;
import backend.analysis.model.dto.FoodCandidates.CandidateItem;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.analysis.service.FoodAnalyzer;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberTokens;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

// 앱에 로그인한 회원의 글 (JM-136): 회원으로 올리기, 자기 글의 메모 수정과 확정과 삭제, 글 상세의 "내 글"
// 끼니와 먹은 날, 나만 보기를 골라 올리기와 자기 글의 끼니와 날짜, 공개 바꾸기 (JM-143)
// 앱은 로그인 값을 머리글 Authorization: Bearer로 싣는다 (AppLoginReader). 웹에서 로그인한 회원과 같은 규칙인지 본다:
// - 회원의 글은 닉네임과 비밀번호 없이 올리고, 고치고 지우는 것은 그 회원의 로그인으로만 (비밀번호를 보지 않는다)
// - 남의 회원 글은 403 NOT_POST_OWNER, 비회원의 글은 로그인했어도 글 비밀번호가 맞아야 한다
// - 끝난 로그인 값은 쓰기에서 401 LOGIN_EXPIRED (아무것도 바꾸지 않는다), 읽기에서는 비회원으로 본다
// @MockitoBean: 뒤에서 도는 분석이 실제 Gemini를 부르지 않게 (PostEditApiTest와 같다)
// @MockitoSpyBean: 사진 저장소를 엿본다. 올리는 사이(사진을 저장할 때) 다른 기기에서 탈퇴한 것처럼 만든다 (다른 테스트에서는 진짜로 저장한다)
// @TestPropertySource: 올린 사진은 build/test-uploads/에 두고, 업로드 횟수 제한은 넉넉하게 푼다 (PostEditApiTest와 같다)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.upload-dir=build/test-uploads",
        "app.rate-limit.upload-per-browser-per-minute=1000",
        "app.rate-limit.upload-per-browser-per-day=1000",
        "app.rate-limit.upload-per-ip-per-day=1000",
        "app.rate-limit.upload-total-per-day=1000000"})
class AppMemberPostsTest {

    private static final String PASSWORD = "jjikmuk-1234";
    private static final String GUEST_PASSWORD = "1234";
    private static final Requester APP = new Requester("203.0.113.120" , "JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)");
    private static final String EXPIRED_MESSAGE = "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.";

    // 음식 둘에 후보 둘씩. AI의 첫 답은 김치찌개 400g 220kcal + 공기밥 210g 310.8kcal
    private static final List<CandidateItem> TWO_FOODS = List.of(
            new CandidateItem(400 , List.of(
                    new Candidate("김치찌개" , 55 , 3 , 4.5 , 2.5) ,
                    new Candidate("부대찌개" , 85 , 5 , 5 , 5))) ,
            new CandidateItem(210 , List.of(
                    new Candidate("공기밥" , 148 , 32.4 , 2.7 , 0.3) ,
                    new Candidate("잡곡밥" , 150 , 31.8 , 3.5 , 0.6))));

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private FoodAnalyzer foodAnalyzer;

    @MockitoSpyBean
    private ImageStorage imageStorage;

    private final MockMultipartFile photo = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200));

    @Test
    void 로그인한_앱으로_올리면_닉네임과_비밀번호_없이_회원의_글이_된다() throws Exception{
        Member member = save("jmapost01" , "앱회원일");
        String token = loginService.start(member.getId() , true , APP);

        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("memo" , "앱에서 회원으로") , token)).andExpect(status().isCreated());

        Post post = latestPost();
        assertThat(post.getMemberId()).isEqualTo(member.getId());
        assertThat(post.getNickname()).isEqualTo("앱회원일");
        assertThat(post.hasPassword()).isFalse();
        assertThat(post.getMemo()).isEqualTo("앱에서 회원으로");
        assertThat(post.getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        // 끼니와 먹은 날을 보내지 않으면 (JM-143 전의 앱) 서버가 올린 때로 정한다
        assertThat(post.getMeal()).isNotNull();
        assertThat(post.getEatenOn()).isNotNull();

        // 닉네임과 비밀번호를 보내도 보지 않는다 (웹의 회원 글쓰기와 같다)
        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("nickname" , "다른이름").param("password" , GUEST_PASSWORD) , token))
                .andExpect(status().isCreated());
        Post second = latestPost();
        assertThat(second.getNickname()).isEqualTo("앱회원일");
        assertThat(second.hasPassword()).isFalse();
    }

    @Test
    void 회원이_보낸_끼니가_틀리면_400과_그_칸의_문구이고_사진이_없으면_사진_칸의_문구다() throws Exception{
        Member member = save("jmapost02" , "앱회원이");
        String token = loginService.start(member.getId() , true , APP);
        long before = postRepository.count();

        DocumentContext wrongMeal = json(mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("meal" , "BRUNCH") , token))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(wrongMeal)).containsExactly(Map.of("field" , "meal" , "message" , "끼니를 골라 주세요."));
        DocumentContext noPhoto = json(mockMvc.perform(bearer(multipart("/api/posts") , token)).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(noPhoto)).containsExactly(Map.of("field" , "image" , "message" , "사진을 골라 주세요."));
        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 끝난_로그인_값으로_올리거나_고치면_401이고_아무것도_바꾸지_않는다() throws Exception{
        Member member = save("jmapost03" , "앱회원삼");
        String token = loginService.start(member.getId() , true , APP);
        Post post = uploadAndAnalyze(token);
        loginService.logout(token , APP);
        long before = postRepository.count();

        expired(mockMvc.perform(bearer(multipart("/api/posts").file(photo) , token)));
        expired(send(post , "memo" , "{\"memo\":\"바꾸면 안 됨\"}" , token));
        expired(send(post , "confirm" , confirmAllFirst() , token));
        expired(send(post , "delete" , "{}" , token));
        expired(send(post , "meal" , "{\"meal\":\"DINNER\",\"eatenOn\":\"" + MealDay.today() + "\"}" , token));
        expired(send(post , "visibility" , "{\"visibility\":\"PRIVATE\"}" , token));
        // 모양이 틀린 값도 같다
        expired(send(post , "memo" , "{\"memo\":\"바꾸면 안 됨\"}" , "not-a-token"));

        assertThat(postRepository.count()).isEqualTo(before);
        Post after = reload(post);
        assertThat(after.getMemo()).isNull();
        assertThat(after.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(after.getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        assertThat(foodAnalysisRepository.findById(post.getId()).orElseThrow().getConfirmedAt()).isNull();
    }

    @Test
    void 글_상세는_자기_글이면_mine이고_확정_칸의_재료를_준다() throws Exception{
        Member owner = save("jmapost04" , "앱회원사");
        Member other = save("jmapost05" , "앱회원오");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        String otherToken = loginService.start(other.getId() , true , APP);
        Post post = uploadAndAnalyze(ownerToken);

        // 로그인한 회원이 받은 답은 그 회원에게만 맞는 답이라 어디에도 남기지 않게 한다 (no-store, JM-136 검토). 로그인하지 않은 앱의 답에는 붙이지 않는다
        DocumentContext mine = json(mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , ownerToken)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")));
        mockMvc.perform(get("/api/posts/" + post.getId())).andExpect(header().doesNotExist(HttpHeaders.CACHE_CONTROL));
        assertThat((Boolean) mine.read("$.mine")).isTrue();
        assertThat((Boolean) mine.read("$.passwordPost")).isFalse();
        assertThat((List<?>) mine.read("$.analysis.confirmRows")).hasSize(2);

        // 남의 회원, 로그인하지 않은 앱, 끝난 로그인 값: 내 글이 아니고 확정 칸의 재료도 없다 (끝난 값도 읽기는 막지 않는다)
        String expiredToken = loginService.start(owner.getId() , true , APP);
        loginService.logout(expiredToken , APP);
        for(ResultActions result : List.of(
                mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , otherToken)) ,
                mockMvc.perform(get("/api/posts/" + post.getId())) ,
                mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , expiredToken)))){
            DocumentContext detail = json(result.andExpect(status().isOk()));
            assertThat((Boolean) detail.read("$.mine")).isFalse();
            assertThat((List<?>) detail.read("$.analysis.confirmRows")).isEmpty();
        }
    }

    @Test
    void 자기_글은_비밀번호_없이_메모를_고치고_확정하고_지운다() throws Exception{
        Member member = save("jmapost06" , "앱회원육");
        String token = loginService.start(member.getId() , true , APP);
        Post post = uploadAndAnalyze(token);

        send(post , "memo" , "{\"memo\":\"  로그인으로 고친 메모  \"}" , token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memo").value("로그인으로 고친 메모"))
                .andExpect(jsonPath("$.mine").value(true));
        assertThat(reload(post).getMemo()).isEqualTo("로그인으로 고친 메모");

        // 찌개는 첫 후보 그대로, 밥은 빼기. 답은 확정한 뒤의 글이고 확정 칸의 재료는 비어 있다 (확정은 한 번뿐)
        DocumentContext confirmed = json(send(post , "confirm" , confirmForm(Map.of("pick" , "0" , "amount" , "400") , Map.of("pick" , "-1")) , token)
                .andExpect(status().isOk()));
        assertThat(((Number) confirmed.read("$.analysis.confirmedTotals.kcal")).doubleValue()).isEqualTo(220.0);
        assertThat((List<?>) confirmed.read("$.analysis.confirmRows")).isEmpty();

        send(post , "delete" , "{}" , token).andExpect(status().isNoContent());
        assertThat(reload(post).getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
    }

    @Test
    void 남의_회원_글은_로그인했어도_안_했어도_고칠_수_없다() throws Exception{
        Member owner = save("jmapost07" , "앱회원칠");
        Member other = save("jmapost08" , "앱회원팔");
        Post post = uploadAndAnalyze(loginService.start(owner.getId() , true , APP));
        String otherToken = loginService.start(other.getId() , true , APP);

        notOwner(send(post , "memo" , "{\"memo\":\"남이 고침\"}" , otherToken));
        notOwner(send(post , "confirm" , confirmAllFirst() , otherToken));
        notOwner(send(post , "delete" , "{}" , otherToken));
        // 직접 적은 음식이 있어도 AI를 부르기 전에 막는다 (남이 AI 비용을 쓰지 못하게, JM-136 검토)
        notOwner(send(post , "confirm" , confirmForm(Map.of("pick" , "typed" , "amount" , "300" , "name" , "마라샹궈") , Map.of("pick" , "-1")) ,
                otherToken));
        verify(foodAnalyzer , never()).estimateTyped(any() , any());
        // 로그인하지 않은 앱: 비밀번호 칸이 있어도 회원의 글은 고칠 수 없다. 칸이 없으면 전처럼 400이다
        notOwner(send(post , "memo" , "{\"memo\":\"남이 고침\",\"password\":\"" + GUEST_PASSWORD + "\"}" , null));
        notOwner(send(post , "delete" , "{\"password\":\"" + GUEST_PASSWORD + "\"}" , null));
        send(post , "delete" , "{}" , null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        send(post , "confirm" , confirmAllFirst() , null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        Post after = reload(post);
        assertThat(after.getMemo()).isNull();
        assertThat(after.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(foodAnalysisRepository.findById(post.getId()).orElseThrow().getConfirmedAt()).isNull();
    }

    @Test
    void 로그인한_회원도_비회원의_글은_글_비밀번호가_맞아야_고친다() throws Exception{
        Member member = save("jmapost09" , "앱회원구");
        String token = loginService.start(member.getId() , true , APP);
        mockMvc.perform(multipart("/api/posts").file(photo).param("nickname" , "앱비회원").param("password" , GUEST_PASSWORD))
                .andExpect(status().isCreated());
        Post guestPost = latestPost();

        send(guestPost , "memo" , "{\"memo\":\"비밀번호 없이\"}" , token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        send(guestPost , "delete" , "{}" , token).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        send(guestPost , "confirm" , confirmAllFirst() , token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
        send(guestPost , "memo" , "{\"memo\":\"비밀번호로\",\"password\":\"" + GUEST_PASSWORD + "\"}" , token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memo").value("비밀번호로"))
                .andExpect(jsonPath("$.passwordPost").value(true))
                .andExpect(jsonPath("$.mine").value(false));
        assertThat(reload(guestPost).getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void 나만_보기_글은_주인의_앱에만_보인다() throws Exception{
        Member owner = save("jmapost10" , "앱회원십");
        Member other = save("jmapost11" , "앱회원십일");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("visibility" , "PRIVATE") , ownerToken)).andExpect(status().isCreated());
        Post post = latestPost();
        assertThat(post.getVisibility()).isEqualTo(PostVisibility.PRIVATE);

        // 주인의 앱은 나만 보기 글인 것과 끼니를 안다 (JM-140: 웹 상세처럼 좋아요와 댓글을 두지 않는다)
        mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , ownerToken)).andExpect(status().isOk()).andExpect(jsonPath("$.mine").value(true))
                .andExpect(jsonPath("$.privatePost").value(true)).andExpect(jsonPath("$.mealLabel").value(post.getMeal().getLabel()));
        mockMvc.perform(get("/api/posts/" + post.getId())).andExpect(status().isNotFound());
        mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , loginService.start(other.getId() , true , APP))).andExpect(status().isNotFound());

        // 주인의 로그인 값이라도 끝났으면 비회원으로 보아 없는 글이다: 로그아웃한 값, 30일이 지난 값 (JM-136 검토)
        String loggedOut = loginService.start(owner.getId() , true , APP);
        loginService.logout(loggedOut , APP);
        mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , loggedOut)).andExpect(status().isNotFound());
        expire(ownerToken);
        mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , ownerToken)).andExpect(status().isNotFound());
    }

    // 앱의 쓰기는 머리글의 로그인 값만 본다. 웹의 로그인 쿠키(jm_login)를 실어 보내도 회원으로 보지 않는다:
    // 다른 사이트가 로그인한 사람의 브라우저로 보낸 요청(CSRF)이 회원의 글을 올리거나 고치지 못하게 (JM-136 검토)
    @Test
    void 웹의_로그인_쿠키로는_앱의_쓰기에서_회원으로_보지_않는다() throws Exception{
        Member member = save("jmapost12" , "앱회원십이");
        String token = loginService.start(member.getId() , true , APP);
        Post post = uploadAndAnalyze(token);
        Cookie login = new Cookie("jm_login" , token);
        long before = postRepository.count();

        for(String action : List.of("delete" , "memo" , "confirm")){
            String body = switch(action){
                case "memo" -> "{\"memo\":\"쿠키로 고침\"}";
                case "confirm" -> confirmAllFirst();
                default -> "{}";
            };
            mockMvc.perform(post("/api/posts/" + post.getId() + "/" + action).cookie(login).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        DocumentContext upload = json(mockMvc.perform(multipart("/api/posts").file(photo).cookie(login)).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(upload)).extracting(error -> error.get("field")).contains("nickname" , "password");

        assertThat(postRepository.count()).isEqualTo(before);
        Post after = reload(post);
        assertThat(after.getMemo()).isNull();
        assertThat(after.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(foodAnalysisRepository.findById(post.getId()).orElseThrow().getConfirmedAt()).isNull();
    }

    // 30일이 지난 로그인 값도 로그아웃한 값과 같다. 닉네임과 비밀번호를 함께 보내도 비회원의 글로 바꿔 올리지 않는다 (JM-136 검토)
    // (앱은 로그인이 끝난 것을 알고 닉네임과 비밀번호 칸을 다시 보인다. 몰래 비회원으로 올리면 회원은 자기 글을 고칠 수 없다)
    @Test
    void 삼십일이_지난_로그인_값으로_쓰면_401이고_비회원으로_바꿔_올리지_않는다() throws Exception{
        Member member = save("jmapost13" , "앱회원십삼");
        String token = loginService.start(member.getId() , true , APP);
        Post post = uploadAndAnalyze(token);
        expire(token);
        long before = postRepository.count();

        expired(mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("nickname" , "앱비회원").param("password" , GUEST_PASSWORD) , token)));
        expired(send(post , "memo" , "{\"memo\":\"바꾸면 안 됨\"}" , token));
        expired(send(post , "confirm" , confirmAllFirst() , token));
        expired(send(post , "delete" , "{}" , token));

        assertThat(postRepository.count()).isEqualTo(before);
        Post after = reload(post);
        assertThat(after.getMemo()).isNull();
        assertThat(after.getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // 탈퇴한 회원의 공개 글은 회원 번호가 비어 남는다 (AccountService). 누구의 글도 아니고 아무도 고칠 수 없다 (JM-136 검토)
    // 회원 번호가 없으니 비밀번호로 고치는 글처럼 비밀번호를 맞춰 보는데, 회원의 글 표시(MEMBER)는 어떤 비밀번호와도 맞지 않아 늘 403이다
    // (앱은 내 글도 비밀번호 글도 아니라서 고치는 칸을 보이지 않는다)
    @Test
    void 탈퇴한_회원의_글은_로그인한_누구도_고칠_수_없다() throws Exception{
        Member owner = save("jmapost14" , "앱회원십사");
        Member other = save("jmapost15" , "앱회원십오");
        Post post = uploadAndAnalyze(loginService.start(owner.getId() , true , APP));
        postRepository.detachMember(owner.getId());
        entityManager.clear();
        String otherToken = loginService.start(other.getId() , true , APP);

        DocumentContext detail = json(mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , otherToken)).andExpect(status().isOk()));
        assertThat((Boolean) detail.read("$.mine")).isFalse();
        assertThat((Boolean) detail.read("$.passwordPost")).isFalse();
        assertThat((List<?>) detail.read("$.analysis.confirmRows")).isEmpty();
        wrongPassword(send(post , "memo" , "{\"memo\":\"남이 고침\"}" , otherToken));
        wrongPassword(send(post , "confirm" , confirmAllFirst() , otherToken));
        wrongPassword(send(post , "delete" , "{}" , otherToken));
        // 로그인하지 않고 표시 글자를 비밀번호로 넣어도 같다
        wrongPassword(send(post , "memo" , "{\"memo\":\"남이 고침\",\"password\":\"MEMBER\"}" , null));
        wrongPassword(send(post , "delete" , "{\"password\":\"MEMBER\"}" , null));

        Post after = reload(post);
        assertThat(after.getMemo()).isNull();
        assertThat(after.getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // 회원으로 올리는 사이(사진을 줄여 저장하는 몇 초) 다른 기기에서 탈퇴했으면 글을 저장하지 않는다.
    // 웹 화면의 문구(FORM_EXPIRED) 대신 앱에는 로그인이 끝났다고 답한다: 앱은 기기의 로그인을 지우고 비회원 칸을 보인다 (JM-136 검토)
    @Test
    void 올리는_사이_탈퇴했으면_글을_저장하지_않고_로그인이_끝났다고_답한다() throws Exception{
        Member member = save("jmapost16" , "앱회원십육");
        String token = loginService.start(member.getId() , true , APP);
        long before = postRepository.count();
        doAnswer(invocation -> {
            jdbcTemplate.update("DELETE FROM member_logins WHERE member_id = ?" , member.getId());
            jdbcTemplate.update("DELETE FROM members WHERE id = ?" , member.getId());
            return invocation.callRealMethod();
        }).when(imageStorage).saveJpeg(any());

        expired(mockMvc.perform(bearer(multipart("/api/posts").file(photo) , token)));
        assertThat(postRepository.count()).isEqualTo(before);
    }

    // 같은 올리기 열쇠(JM-131)로 다시 보내면, 앞서 올라간 글이 누구의 글이든 그 번호를 준다 (글은 하나, 새로 만들지 않는다) (JM-136 검토)
    // 앱은 회원으로 보낸 답을 받지 못한 사이 로그인이 끝나면 같은 열쇠로 비회원 칸을 채워 다시 보낸다. 그때 앞의 것이 올라가 있었으면 그 글(회원의 글)이 열린다.
    // 열쇠는 그 앱이 만든 무작위 값이라 다른 사람이 알 수 없다. 이 동작을 바꾸면 이 테스트가 알려 준다
    @Test
    void 같은_올리기_열쇠로_비회원이_다시_보내면_앞서_회원으로_올라간_글의_번호를_준다() throws Exception{
        Member member = save("jmapost17" , "앱회원십칠");
        String token = loginService.start(member.getId() , true , APP);
        String key = "ab".repeat(16);

        DocumentContext first = json(mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("uploadKey" , key) , token))
                .andExpect(status().isCreated()));
        long before = postRepository.count();
        DocumentContext again = json(mockMvc.perform(multipart("/api/posts").file(photo).param("uploadKey" , key)
                .param("nickname" , "앱비회원").param("password" , GUEST_PASSWORD)).andExpect(status().isCreated()));

        assertThat(((Number) again.read("$.id")).longValue()).isEqualTo(((Number) first.read("$.id")).longValue());
        assertThat(postRepository.count()).isEqualTo(before);
        Post post = reload(postRepository.findById(((Number) first.read("$.id")).longValue()).orElseThrow());
        assertThat(post.getMemberId()).isEqualTo(member.getId());
        assertThat(post.getNickname()).isEqualTo("앱회원십칠");
    }

    // 앱이 고른 끼니와 먹은 날, 나만 보기로 올린다 (JM-143. 웹의 회원 글쓰기와 같은 칸이라 서버는 그대로다)
    // 글쓴 회원의 상세에는 끼니의 이름표(meal)와 먹은 날(eatenOn)이 온다 (앱의 "끼니와 날짜" 칸이 처음에 골라 둘 값). 남에게는 null이다
    @Test
    void 앱이_고른_끼니와_먹은_날과_나만_보기로_올리고_글쓴이만_그_값을_받는다() throws Exception{
        Member owner = save("jmapost18" , "앱회원십팔");
        Member other = save("jmapost19" , "앱회원십구");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        // 서버가 올린 때로 고르는 값(오늘이나 어제, 그 시각의 끼니)과 다르게 보낸다: 같으면 보낸 값을 버려도 통과한다 (JM-143 PR 전 검토)
        // 간식(15시 ~ 17시)이 골라질 때와 1분 뒤면 아침을 보낸다 (아침은 간식과 붙어 있지 않다)
        LocalDate threeDaysAgo = MealDay.today().minusDays(3);
        Instant now = Instant.now();
        Meal chosen = MealDay.guess(now).meal() == Meal.SNACK || MealDay.guess(now.plusSeconds(60)).meal() == Meal.SNACK
                ? Meal.BREAKFAST : Meal.SNACK;

        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("meal" , chosen.name()).param("eatenOn" , threeDaysAgo.toString())
                .param("visibility" , "PRIVATE") , ownerToken)).andExpect(status().isCreated());
        Post post = latestPost();
        assertThat(post.getMeal()).isEqualTo(chosen);
        assertThat(post.getEatenOn()).isEqualTo(threeDaysAgo);
        assertThat(post.getVisibility()).isEqualTo(PostVisibility.PRIVATE);
        mockMvc.perform(bearer(get("/api/posts/" + post.getId()) , ownerToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.meal").value(chosen.name())).andExpect(jsonPath("$.mealLabel").value(chosen.getLabel()))
                .andExpect(jsonPath("$.eatenOn").value(threeDaysAgo.toString())).andExpect(jsonPath("$.privatePost").value(true));

        // 공개 글이면 남도 끼니를 보지만(mealLabel) 끼니의 이름표와 먹은 날은 받지 않는다 (로그인한 남, 로그인하지 않은 앱)
        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("meal" , "LUNCH").param("eatenOn" , threeDaysAgo.toString()) , ownerToken))
                .andExpect(status().isCreated());
        Post open = latestPost();
        assertThat(open.getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        for(ResultActions result : List.of(
                mockMvc.perform(bearer(get("/api/posts/" + open.getId()) , loginService.start(other.getId() , true , APP))) ,
                mockMvc.perform(get("/api/posts/" + open.getId())))){
            DocumentContext detail = json(result.andExpect(status().isOk()));
            assertThat((String) detail.read("$.mealLabel")).isEqualTo("점심");
            assertThat((String) detail.read("$.meal")).isNull();
            assertThat((String) detail.read("$.eatenOn")).isNull();
        }
    }

    // 자기 글의 끼니와 날짜, 공개를 바꾼다 (JM-143, 웹 글 화면의 두 칸과 같은 처리). 답은 바꾼 뒤의 글이다
    @Test
    void 자기_글의_끼니와_날짜와_공개를_바꾼다() throws Exception{
        Member member = save("jmapost20" , "앱회원이십");
        String token = loginService.start(member.getId() , true , APP);
        Post post = uploadAndAnalyze(token);
        LocalDate twoDaysAgo = MealDay.today().minusDays(2);
        // 올린 때 서버가 고른 끼니와 다른 끼니로 바꾼다 (같으면 바꾸지 않아도 통과한다, JM-143 PR 전 검토)
        Meal target = post.getMeal() == Meal.LATE_NIGHT ? Meal.BREAKFAST : Meal.LATE_NIGHT;

        send(post , "meal" , "{\"meal\":\"" + target + "\",\"eatenOn\":\"" + twoDaysAgo + "\"}" , token)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.meal").value(target.name())).andExpect(jsonPath("$.mealLabel").value(target.getLabel()))
                .andExpect(jsonPath("$.eatenOn").value(twoDaysAgo.toString())).andExpect(jsonPath("$.mine").value(true));
        Post changed = reload(post);
        assertThat(changed.getMeal()).isEqualTo(target);
        assertThat(changed.getEatenOn()).isEqualTo(twoDaysAgo);

        send(post , "visibility" , "{\"visibility\":\"PRIVATE\"}" , token)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.privatePost").value(true));
        assertThat(reload(post).getVisibility()).isEqualTo(PostVisibility.PRIVATE);
        mockMvc.perform(get("/api/posts/" + post.getId())).andExpect(status().isNotFound());
        // 이미 나만 보기면 바꾸지 않고 200
        send(post , "visibility" , "{\"visibility\":\"PRIVATE\"}" , token).andExpect(status().isOk()).andExpect(jsonPath("$.privatePost").value(true));
        send(post , "visibility" , "{\"visibility\":\"PUBLIC\"}" , token).andExpect(status().isOk()).andExpect(jsonPath("$.privatePost").value(false));
        assertThat(reload(post).getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        mockMvc.perform(get("/api/posts/" + post.getId())).andExpect(status().isOk());
    }

    // 끼니와 날짜 칸이 비었거나 틀리면 400과 그 칸의 문구다 (웹 글 화면과 같은 문구). 고를 수 없는 날은 먹은 날 칸의 문구
    // 한 칸만 틀리면 그 칸의 문구만 온다. 고를 수 있는 끝 날(오늘, 365일 전)은 받는다
    // 1년이 지난 글은 날짜를 그대로 두고 끼니만 고칠 수 있다 (웹과 같다)
    // 오늘은 처음에 한 번만 읽는다: 읽는 사이에 한국의 밤 12시가 지나면 "내일"이 고를 수 있는 날이 된다 (JM-143 PR 전 검토)
    @Test
    void 끼니와_날짜가_틀리면_400과_그_칸의_문구이고_바꾸지_않는다() throws Exception{
        Member member = save("jmapost21" , "앱회원이십일");
        String token = loginService.start(member.getId() , true , APP);
        LocalDate today = MealDay.today();
        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("meal" , "LUNCH").param("eatenOn" , today.toString()) , token))
                .andExpect(status().isCreated());
        Post post = latestPost();
        Map<String,String> mealMessage = Map.of("field" , "meal" , "message" , "끼니를 골라 주세요.");
        Map<String,String> dayMessage = Map.of("field" , "eatenOn" , "message" , "먹은 날을 골라 주세요.");

        assertThat(fieldErrors(json(send(post , "meal" , "{}" , token).andExpect(status().isBadRequest()))))
                .containsExactly(mealMessage , dayMessage);
        assertThat(fieldErrors(json(send(post , "meal" , "{\"meal\":\"BRUNCH\",\"eatenOn\":\"2026-02-30\"}" , token).andExpect(status().isBadRequest()))))
                .containsExactly(mealMessage , dayMessage);
        // 한 칸만 틀림: 그 칸의 문구만 (끼니는 이름이 똑같아야 한다: 소문자는 없는 끼니)
        assertThat(fieldErrors(json(send(post , "meal" , "{\"meal\":\"LUNCH\"}" , token).andExpect(status().isBadRequest()))))
                .containsExactly(dayMessage);
        assertThat(fieldErrors(json(send(post , "meal" , "{\"meal\":\"lunch\",\"eatenOn\":\"" + today + "\"}" , token)
                .andExpect(status().isBadRequest())))).containsExactly(mealMessage);
        for(LocalDate day : List.of(today.plusDays(1) , today.minusDays(MealDay.MAX_DAYS_BACK + 1))){
            DocumentContext outside = json(send(post , "meal" , "{\"meal\":\"DINNER\",\"eatenOn\":\"" + day + "\"}" , token)
                    .andExpect(status().isBadRequest()));
            assertThat(fieldErrors(outside)).containsExactly(Map.of("field" , "eatenOn" , "message" , "먹은 날은 오늘부터 1년 전까지 고를 수 있어요."));
        }
        Post after = reload(post);
        assertThat(after.getMeal()).isEqualTo(Meal.LUNCH);
        assertThat(after.getEatenOn()).isEqualTo(today);

        // 고를 수 있는 끝 날: 365일 전과 오늘 (한국 날짜. 서버의 시간대나 "먹은 날로 치는 오늘"로 세면 새벽에 오늘을 막는다)
        LocalDate first = today.minusDays(MealDay.MAX_DAYS_BACK);
        send(post , "meal" , "{\"meal\":\"DINNER\",\"eatenOn\":\"" + first + "\"}" , token)
                .andExpect(status().isOk()).andExpect(jsonPath("$.eatenOn").value(first.toString()));
        assertThat(reload(post).getEatenOn()).isEqualTo(first);
        send(post , "meal" , "{\"meal\":\"BREAKFAST\",\"eatenOn\":\"" + today + "\"}" , token)
                .andExpect(status().isOk()).andExpect(jsonPath("$.meal").value("BREAKFAST")).andExpect(jsonPath("$.eatenOn").value(today.toString()));
        assertThat(reload(post).getEatenOn()).isEqualTo(today);

        // 1년이 지난 글: 그 날짜 그대로면 받고 끼니만 바뀐다
        LocalDate old = today.minusDays(MealDay.MAX_DAYS_BACK + 30);
        jdbcTemplate.update("UPDATE posts SET eaten_on = ? WHERE id = ?" , old , post.getId());
        entityManager.clear();
        send(post , "meal" , "{\"meal\":\"DINNER\",\"eatenOn\":\"" + old + "\"}" , token)
                .andExpect(status().isOk()).andExpect(jsonPath("$.meal").value("DINNER")).andExpect(jsonPath("$.eatenOn").value(old.toString()));
    }

    // 남의 글, 로그인하지 않은 앱, 비회원의 글은 끼니와 공개를 바꿀 수 없다 (403 NOT_POST_OWNER). 남의 나만 보기 글은 없는 글이다 (404)
    @Test
    void 남의_글과_비회원의_글은_끼니와_공개를_바꿀_수_없다() throws Exception{
        Member owner = save("jmapost22" , "앱회원이십이");
        Member other = save("jmapost23" , "앱회원이십삼");
        String ownerToken = loginService.start(owner.getId() , true , APP);
        String otherToken = loginService.start(other.getId() , true , APP);
        Post post = uploadAndAnalyze(ownerToken);
        Meal before = post.getMeal();
        Meal target = before == Meal.DINNER ? Meal.BREAKFAST : Meal.DINNER;
        String meal = "{\"meal\":\"" + target + "\",\"eatenOn\":\"" + MealDay.today() + "\"}";
        String toPrivate = "{\"visibility\":\"PRIVATE\"}";

        notOwner(send(post , "meal" , meal , otherToken));
        notOwner(send(post , "visibility" , toPrivate , otherToken));
        notOwner(send(post , "meal" , meal , null));
        notOwner(send(post , "visibility" , toPrivate , null));
        mockMvc.perform(multipart("/api/posts").file(photo).param("nickname" , "앱비회원").param("password" , GUEST_PASSWORD))
                .andExpect(status().isCreated());
        Post guestPost = latestPost();
        notOwner(send(guestPost , "meal" , meal , ownerToken));
        notOwner(send(guestPost , "visibility" , toPrivate , ownerToken));

        Post after = reload(post);
        assertThat(after.getMeal()).isEqualTo(before);
        assertThat(after.getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        assertThat(reload(guestPost).getVisibility()).isEqualTo(PostVisibility.PUBLIC);

        // 남의 나만 보기 글은 있는지도 알리지 않는다 (읽기와 같은 404)
        send(post , "visibility" , toPrivate , ownerToken).andExpect(status().isOk());
        send(post , "meal" , meal , otherToken).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        send(post , "visibility" , "{\"visibility\":\"PUBLIC\"}" , otherToken).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
        assertThat(reload(post).getVisibility()).isEqualTo(PostVisibility.PRIVATE);
    }

    // 공개 칸이 없거나 PUBLIC, PRIVATE가 아닌 이름이면 400 INVALID_REQUEST이고 바꾸지 않는다 (웹의 같은 칸도 400)
    // 숫자(1, "1")는 enum의 차례로 읽혀 나만 보기가 됐었다 (JM-143 PR 전 검토). 0은 공개라 바뀌지 않아도 200이었다
    @Test
    void 공개_칸이_없거나_모르는_이름이면_400이다() throws Exception{
        Member member = save("jmapost24" , "앱회원이십사");
        String token = loginService.start(member.getId() , true , APP);
        Post post = uploadAndAnalyze(token);

        for(String body : List.of("{}" , "{\"visibility\":null}" , "{\"visibility\":\"SECRET\"}" , "{\"visibility\":1}" ,
                "{\"visibility\":\"1\"}" , "{\"visibility\":0}" , "{\"visibility\":\"private\"}" , "{\"visibility\":true}")){
            send(post , "visibility" , body , token).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        assertThat(reload(post).getVisibility()).isEqualTo(PostVisibility.PUBLIC);
    }

    private Member save(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 30일이 지난 로그인 값으로 만든다 (끝나는 때를 30일 앞으로 당긴다, AppLoginApiTest와 같다)
    private void expire(String token){
        entityManager.flush();
        jdbcTemplate.update("UPDATE member_logins SET expires_at = expires_at - INTERVAL 30 DAY WHERE token_hash = ?" , MemberTokens.sha256(token));
        entityManager.clear();
    }

    // 로그인한 앱처럼 "내가 보고 확정"으로 올리고, 분석이 끝나 후보가 있는 상태로 만든다 (PostEditApiTest.uploadAndAnalyze와 같다)
    private Post uploadAndAnalyze(String token) throws Exception{
        mockMvc.perform(bearer(multipart("/api/posts").file(photo).param("confirmMode" , "USER") , token)).andExpect(status().isCreated());
        Post post = latestPost();
        FoodAnalysis analysis = foodAnalysisRepository.findById(post.getId()).orElseThrow();
        FoodAnalysisResult first = new FoodCandidates(true , TWO_FOODS , "MEDIUM" , "1인분 기준").firstAnswer();
        analysis.markDone(new FoodAnalyzerResponse(first , "test-model" , 1400 , 300) , jsonMapper.writeValueAsString(first.items()) , 3000);
        analysis.keepCandidates(jsonMapper.writeValueAsString(TWO_FOODS));
        // 바로 DB로 보낸다: 뒤의 로그아웃(member_logins를 지우는 쿼리)이 테스트의 영속성 컨텍스트를 비우면, 보내지 않은 분석 줄이 사라진다
        foodAnalysisRepository.saveAndFlush(analysis);
        return post;
    }

    // 앱이 고치기 API에 보내는 요청. token이 null이면 로그인하지 않은 앱이다
    private ResultActions send(Post post , String action , String body , String token) throws Exception{
        MockHttpServletRequestBuilder request = post("/api/posts/" + post.getId() + "/" + action).contentType(MediaType.APPLICATION_JSON).content(body);
        if(token != null){
            request.header(HttpHeaders.AUTHORIZATION , "Bearer " + token);
        }
        return mockMvc.perform(request);
    }

    // 로그인한 앱처럼 머리글에 로그인 값을 싣는다 (글 올리기의 multipart 요청과 보통 요청 모두)
    private static RequestBuilder bearer(AbstractMockHttpServletRequestBuilder<?> request , String token){
        request.header(HttpHeaders.AUTHORIZATION , "Bearer " + token);
        return request;
    }

    // 음식마다 첫 후보 그대로 (양은 AI가 추정한 양)
    private String confirmAllFirst(){
        return confirmForm(Map.of("pick" , "0" , "amount" , "400") , Map.of("pick" , "0" , "amount" , "210"));
    }

    @SafeVarargs
    private String confirmForm(Map<String,String>... foods){
        return jsonMapper.writeValueAsString(Map.of("foods" , List.of(foods)));
    }

    private Post latestPost(){
        return postRepository.findAll(Sort.by(Sort.Direction.DESC , "id")).get(0);
    }

    // 고친 값을 DB에서 다시 읽는다 (테스트의 트랜잭션 안이라 그대로 두면 같은 객체가 돌아온다)
    private Post reload(Post post){
        entityManager.flush();
        entityManager.clear();
        return postRepository.findById(post.getId()).orElseThrow();
    }

    private void expired(ResultActions result) throws Exception{
        result.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_EXPIRED"))
                .andExpect(jsonPath("$.message").value(EXPIRED_MESSAGE));
    }

    private void notOwner(ResultActions result) throws Exception{
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_POST_OWNER"));
    }

    private void wrongPassword(ResultActions result) throws Exception{
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
    }

    private static DocumentContext json(ResultActions result) throws Exception{
        return JsonPath.parse(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static List<Map<String,String>> fieldErrors(DocumentContext page){
        return page.read("$.fieldErrors");
    }
}
