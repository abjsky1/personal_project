package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Instant;
import java.util.List;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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
import backend.location.model.entity.PostLocation;
import backend.location.model.repository.PostLocationRepository;
import backend.location.model.vo.GeoPoint;
import backend.common.error.BusinessException;
import backend.member.model.dto.LoginMember;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.AccountService;
import backend.member.service.LoginService;
import backend.post.model.dto.FeedFilter;
import backend.post.model.dto.FeedPage;
import backend.post.model.dto.PostCreateForm;
import backend.post.model.dto.PostSummary;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import backend.post.model.vo.MealDay;
import backend.post.service.PostService;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 회원의 글과 나만 보기 (JM-115, 기획서 20.6)
// - 회원은 로그인한 닉네임으로 올리고 비밀번호가 없다. 고치고 지우고 공개를 바꾸는 것은 글쓴 회원의 로그인으로만
// - 나만 보기 글은 남에게 어디에서도 없는 글이다: 글 주소, 사진 주소, 분석 상태, 앱, 좋아요, 댓글, 피드, 검색, 필터
// - 탈퇴하면 나만 보기 글은 지우고 공개 글은 회원 번호만 비운다. 닉네임을 바꾸면 내 글의 닉네임도 바뀐다
// 사진 주소는 글을 JdbcTemplate으로 찾으므로 만든 글은 flush로 DB에 먼저 보낸다 (테스트가 끝나면 되돌아간다)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.upload-dir=build/test-uploads",
        "app.rate-limit.upload-per-browser-per-minute=1000",
        "app.rate-limit.upload-per-browser-per-day=1000",
        "app.rate-limit.upload-per-ip-per-day=1000",
        "app.rate-limit.upload-total-per-day=1000000"})
class MemberPostsTest {

    private static final String FORM_TOKEN = "b".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.61" , "JmTest/1.0");
    private static final String BROWSER =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private PostLocationRepository postLocationRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private PostService postService;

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
    void 회원이_올린_글은_로그인한_닉네임으로_저장되고_비밀번호가_없다() throws Exception{
        Member member = saveMember("jmpost01" , "회원글하나");

        MvcResult result = mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member))
                .param("memo" , "점심").param("visibility" , "PRIVATE"))
                .andExpect(status().is3xxRedirection()).andReturn();

        Post saved = latestPost();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/posts/" + saved.getId());
        assertThat(saved.getMemberId()).isEqualTo(member.getId());
        assertThat(saved.getNickname()).isEqualTo("회원글하나");
        assertThat(saved.getPasswordHash()).isEqualTo(Post.MEMBER_POST_PASSWORD);
        assertThat(saved.getVisibility()).isEqualTo(PostVisibility.PRIVATE);
        assertThat(saved.getMemo()).isEqualTo("점심");
    }

    @Test
    void 회원이_공개를_고르지_않으면_공개_글이고_닉네임_칸을_보내도_쓰지_않는다() throws Exception{
        Member member = saveMember("jmpost02" , "회원글둘");

        mockMvc.perform(csrf(multipart("/posts").file(photo)).cookie(login(member)).param("nickname" , "남의이름").param("password" , "1"))
                .andExpect(status().is3xxRedirection());

        Post saved = latestPost();
        assertThat(saved.getNickname()).isEqualTo("회원글둘");
        assertThat(saved.getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        assertThat(saved.getPasswordHash()).isEqualTo(Post.MEMBER_POST_PASSWORD);
    }

    @Test
    void 로그인했는데_우리_화면에서_보낸_form이_아니면_올리지_않는다() throws Exception{
        Member member = saveMember("jmpost03" , "회원글셋");
        long before = postRepository.count();

        mockMvc.perform(multipart("/posts").file(photo).cookie(login(member)).param("visibility" , "PRIVATE"))
                .andExpect(status().isForbidden());

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 비회원의_글은_나만_보기를_보내도_공개다() throws Exception{
        mockMvc.perform(multipart("/posts").file(photo).param("nickname" , "비회원손님").param("password" , "1234").param("visibility" , "PRIVATE"))
                .andExpect(status().is3xxRedirection());

        Post saved = latestPost();
        assertThat(saved.getMemberId()).isNull();
        assertThat(saved.getVisibility()).isEqualTo(PostVisibility.PUBLIC);
        assertThat(passwordEncoder.matches("1234" , saved.getPasswordHash())).isTrue();
    }

    @Test
    void 나만_보기_글은_남에게_어디에서도_없는_글이다() throws Exception{
        Member owner = saveMember("jmpost04" , "나만보기주인");
        Member other = saveMember("jmpost04b" , "다른회원넷");
        Post mine = saveMemberPost(owner , PostVisibility.PRIVATE);
        Cookie otherLogin = login(other);

        // 로그인하지 않은 사람과 다른 회원
        for(Cookie[] who : new Cookie[][] {{}, {otherLogin}}){
            mockMvc.perform(withCookies(get("/posts/" + mine.getId()) , who)).andExpect(status().isNotFound());
            mockMvc.perform(withCookies(get("/images/" + mine.getImageKey()) , who)).andExpect(status().isNotFound());
            mockMvc.perform(withCookies(get("/images/" + mine.getThumbnailKey()) , who)).andExpect(status().isNotFound());
            mockMvc.perform(withCookies(get("/api/posts/" + mine.getId() + "/analysis") , who)).andExpect(status().isNotFound());
        }
        // 앱 (로그인이 없다)
        mockMvc.perform(get("/api/posts/" + mine.getId())).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/posts/" + mine.getId() + "/app-view").header("User-Agent" , "JjikmukApp/1.0.0+1 (IOS 27.2; DEBUG)"))
                .andExpect(status().isNotFound());
        // 좋아요와 댓글
        mockMvc.perform(post("/api/posts/" + mine.getId() + "/like")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/posts/" + mine.getId() + "/comments")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/posts/" + mine.getId() + "/comments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"댓글손님\",\"password\":\"1234\",\"content\":\"안녕\"}")).andExpect(status().isNotFound());
        mockMvc.perform(post("/posts/" + mine.getId() + "/comments").param("nickname" , "댓글손님").param("password" , "1234")
                .param("content" , "안녕")).andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Integer.class , mine.getId())).isZero();
        // 피드, 검색, 필터, 앱 피드
        assertThat(idsOf(postService.getFeed(1))).doesNotContain(mine.getId());
        assertThat(idsOf(postService.search("나만보기주인" , FeedFilter.of(null , null , null) , 1).feed()))
                .doesNotContain(mine.getId());
        // 필터: 같은 태그를 단 공개 글은 나오고 나만 보기 글은 나오지 않는다
        Post open = saveMemberPost(owner , PostVisibility.PUBLIC);
        jdbcTemplate.update("INSERT INTO post_tags (post_id, tag, created_at) VALUES (?, 'KOREAN', NOW(6)), (?, 'KOREAN', NOW(6))" , mine.getId() , open.getId());
        assertThat(idsOf(postService.getFilteredFeed(FeedFilter.of(List.of("KOREAN") , null , null) , 1).feed()))
                .contains(open.getId()).doesNotContain(mine.getId());
        assertThat(postService.getAppFeed(1 , null , FeedFilter.of(null , null , null)).posts())
                .noneMatch(card -> card.id().equals(mine.getId()));
        // 조회수와 좋아요는 그대로
        Post after = reload(mine);
        assertThat(after.getViewCount()).isZero();
        assertThat(after.getLikeCount()).isZero();
    }

    @Test
    void 나만_보기_글은_글쓴_회원에게만_보이고_브라우저에_남기지_않는다() throws Exception{
        Member owner = saveMember("jmpost05" , "나만보기다섯");
        Post mine = saveMemberPost(owner , PostVisibility.PRIVATE);
        Cookie login = login(owner);

        mockMvc.perform(get("/posts/" + mine.getId()).cookie(login).header("User-Agent" , BROWSER))
                .andExpect(status().isOk()).andExpect(view().name("posts/detail"))
                .andExpect(header().string("Cache-Control" , Matchers.containsString("no-store")));
        mockMvc.perform(get("/images/" + mine.getImageKey()).cookie(login))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control" , Matchers.containsString("no-store")));
        mockMvc.perform(get("/api/posts/" + mine.getId() + "/analysis").cookie(login)).andExpect(status().isOk());
        // 글쓴이가 봐도 조회수는 세지 않는다
        assertThat(reload(mine).getViewCount()).isZero();
    }

    @Test
    void 회원의_글은_글쓴_회원만_고치고_지운다() throws Exception{
        Member owner = saveMember("jmpost06" , "회원글여섯");
        Member other = saveMember("jmpost06b" , "다른회원여섯");
        Post mine = saveMemberPost(owner , PostVisibility.PUBLIC);

        // 로그인하지 않은 사람: 비밀번호를 무엇으로 넣어도 안 된다 (회원의 글에는 비밀번호가 없다)
        mockMvc.perform(post("/posts/" + mine.getId() + "/memo").param("memo" , "남이 고침").param("password" , Post.MEMBER_POST_PASSWORD))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/posts/" + mine.getId() + "/delete").param("password" , Post.MEMBER_POST_PASSWORD))
                .andExpect(status().isForbidden());
        // 다른 회원
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/memo")).cookie(login(other)).param("memo" , "남이 고침"))
                .andExpect(status().isForbidden());
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/visibility")).cookie(login(other)).param("visibility" , "PRIVATE"))
                .andExpect(status().isForbidden());
        // 글쓴 회원이라도 우리 화면에서 보낸 form이 아니면 안 된다
        Cookie login = login(owner);
        mockMvc.perform(post("/posts/" + mine.getId() + "/delete").cookie(login)).andExpect(status().isForbidden());
        assertThat(reload(mine).getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(reload(mine).getMemo()).isNull();

        // 글쓴 회원: 메모, 나만 보기, 다시 공개, 삭제
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/memo")).cookie(login).param("memo" , "내가 고침"))
                .andExpect(redirectedUrl("/posts/" + mine.getId()));
        assertThat(reload(mine).getMemo()).isEqualTo("내가 고침");
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/visibility")).cookie(login).param("visibility" , "PRIVATE"))
                .andExpect(redirectedUrl("/posts/" + mine.getId()));
        assertThat(reload(mine).getVisibility()).isEqualTo(PostVisibility.PRIVATE);
        mockMvc.perform(get("/posts/" + mine.getId())).andExpect(status().isNotFound());
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/visibility")).cookie(login).param("visibility" , "PUBLIC"))
                .andExpect(redirectedUrl("/posts/" + mine.getId()));
        mockMvc.perform(get("/posts/" + mine.getId())).andExpect(status().isOk());
        mockMvc.perform(csrf(post("/posts/" + mine.getId() + "/delete")).cookie(login)).andExpect(redirectedUrl("/me/posts"));
        assertThat(reload(mine).getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
    }

    @Test
    void 비회원의_글은_로그인해도_비밀번호로_고친다() throws Exception{
        Member member = saveMember("jmpost07" , "회원글일곱");
        Post guest = postRepository.saveAndFlush(new Post("비회원일곱" , passwordEncoder.encode("1234") , null , "g7.jpg" , "g7-t.jpg" , null));
        Cookie login = login(member);

        mockMvc.perform(csrf(post("/posts/" + guest.getId() + "/memo")).cookie(login).param("memo" , "고침").param("password" , "9999"))
                .andExpect(flash().attribute("memoError" , "비밀번호가 맞지 않습니다."));
        mockMvc.perform(csrf(post("/posts/" + guest.getId() + "/memo")).cookie(login).param("memo" , "고침").param("password" , "1234"))
                .andExpect(redirectedUrl("/posts/" + guest.getId()));
        assertThat(reload(guest).getMemo()).isEqualTo("고침");
        // 비회원의 글은 공개를 바꿀 수 없다
        mockMvc.perform(csrf(post("/posts/" + guest.getId() + "/visibility")).cookie(login).param("visibility" , "PRIVATE"))
                .andExpect(status().isForbidden());
        // 비회원의 글을 지우면 그 글이 없던 내 글 대신 목록으로 돌아간다
        mockMvc.perform(csrf(post("/posts/" + guest.getId() + "/delete")).cookie(login).param("password" , "1234"))
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void 회원의_글은_저장할_때의_닉네임을_쓰고_그_사이에_탈퇴했으면_저장하지_않는다(){
        Member member = saveMember("jmpost12" , "지금닉네임열둘");
        PostCreateForm form = new PostCreateForm();
        form.setImage(List.of(photo));

        // 요청을 받을 때 읽은 닉네임이 그 뒤에 바뀌었어도 저장할 때의 닉네임을 쓴다
        Long saved = postService.create(form , new LoginMember(member.getId() , "옛닉네임열둘"));
        assertThat(postRepository.findById(saved).orElseThrow().getNickname()).isEqualTo("지금닉네임열둘");

        // 회원 줄이 없으면 (사진을 처리하는 동안 탈퇴) 글을 남기지 않는다
        long before = postRepository.count();
        assertThatThrownBy(() -> postService.create(form , new LoginMember(member.getId() + 1000000 , "없는회원")))
                .isInstanceOf(BusinessException.class);
        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 내_글은_로그인해야_보이고_공개와_나만_보기를_최신순으로_보여_준다() throws Exception{
        Member owner = saveMember("jmpost08" , "내글여덟");
        Member other = saveMember("jmpost08b" , "남의글여덟");
        Post first = saveMemberPost(owner , PostVisibility.PUBLIC);
        Post second = saveMemberPost(owner , PostVisibility.PRIVATE);
        Post others = saveMemberPost(other , PostVisibility.PUBLIC);
        Post deleted = saveMemberPost(owner , PostVisibility.PUBLIC);
        deleted.deleteByAuthor();
        postRepository.saveAndFlush(deleted);

        mockMvc.perform(get("/me/posts")).andExpect(redirectedUrl("/login"));
        MvcResult page = mockMvc.perform(get("/me/posts").cookie(login(owner))).andExpect(status().isOk())
                .andExpect(view().name("member/my-posts")).andReturn();
        FeedPage feed = (FeedPage) page.getModelAndView().getModel().get("feed");
        assertThat(idsOf(feed)).containsExactly(second.getId() , first.getId());
        assertThat(feed.posts().get(0).privatePost()).isTrue();
        assertThat(idsOf(feed)).doesNotContain(others.getId() , deleted.getId());
    }

    @Test
    void 관리자_목록에는_나만_보기_글도_나온다(){
        Member owner = saveMember("jmpost09" , "관리자목록아홉");
        Post mine = saveMemberPost(owner , PostVisibility.PRIVATE);

        assertThat(idsOf(postService.getAdminFeed(1))).contains(mine.getId());
        assertThat(idsOf(postService.getFeed(1))).doesNotContain(mine.getId());
    }

    @Test
    void 탈퇴하면_나만_보기_글은_지우고_공개_글은_회원_번호만_비우고_위치는_모두_지운다() throws Exception{
        Member owner = saveMember("jmpost10" , "탈퇴할회원열");
        Post open = saveMemberPost(owner , PostVisibility.PUBLIC);
        Post closed = saveMemberPost(owner , PostVisibility.PRIVATE);
        Post guest = postRepository.saveAndFlush(new Post("비회원열" , passwordEncoder.encode("1234") , null , "g10.jpg" , "g10-t.jpg" , null));
        postLocationRepository.saveAndFlush(new PostLocation(closed , GeoPoint.of(37.5 , 127.0) , Instant.now()));
        postLocationRepository.saveAndFlush(new PostLocation(open , GeoPoint.of(37.5 , 127.0) , Instant.now()));
        postLocationRepository.saveAndFlush(new PostLocation(guest , GeoPoint.of(37.5 , 127.0) , Instant.now()));

        assertThat(accountService.withdraw(owner.getId() , PASSWORD , REQUESTER).outcome()).isEqualTo(AccountService.CheckedOutcome.DONE);

        Post closedAfter = reload(closed);
        assertThat(closedAfter.getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
        assertThat(closedAfter.getDeletedAt()).isNotNull();
        assertThat(postLocationRepository.findById(closed.getId())).isEmpty();
        Post openAfter = reload(open);
        assertThat(openAfter.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(openAfter.getMemberId()).isNull();
        // 먹은 날(그 회원만 보던 값)도 비우고, 공개였던 끼니는 남긴다 (JM-51)
        assertThat(openAfter.getEatenOn()).isNull();
        assertThat(openAfter.getMeal()).isNotNull();
        // 남는 공개 글은 탈퇴한 뒤에 아무도 지울 수 없어서 (동의를 거둘 길이 없어서) 위치를 같이 지운다. 남의 글 위치는 그대로
        assertThat(postLocationRepository.findById(open.getId())).isEmpty();
        assertThat(postLocationRepository.findById(guest.getId())).isPresent();
        // 남은 공개 글은 비밀번호가 없어서 누구도 고치거나 지울 수 없다 (운영자는 지운다)
        mockMvc.perform(post("/posts/" + open.getId() + "/delete").param("password" , Post.MEMBER_POST_PASSWORD))
                .andExpect(flash().attribute("deleteError" , "비밀번호가 맞지 않습니다."));
        assertThat(reload(open).getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void 닉네임을_바꾸면_내_글의_닉네임도_바뀐다(){
        Member owner = saveMember("jmpost11" , "바꿀닉네임열하나");
        Post mine = saveMemberPost(owner , PostVisibility.PUBLIC);
        Post guest = postRepository.saveAndFlush(new Post("바꿀닉네임열하나" , passwordEncoder.encode("1234") , null , "g11.jpg" , "g11-t.jpg" , null));

        assertThat(accountService.changeNickname(owner.getId() , "새닉네임열하나" , REQUESTER)).isEqualTo(AccountService.NicknameOutcome.CHANGED);

        assertThat(reload(mine).getNickname()).isEqualTo("새닉네임열하나");
        // 같은 닉네임을 쓴 비회원의 글은 그대로
        assertThat(reload(guest).getNickname()).isEqualTo("바꿀닉네임열하나");
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 사진 파일까지 저장한 회원의 글과 분석 기록 (분석 중)
    private Post saveMemberPost(Member member , PostVisibility visibility){
        Post post = Post.byMember(member.getId() , member.getNickname() , visibility , MealDay.guess(Instant.now()) , null , imageStorage.saveJpeg(TestImages.jpeg(40 , 40)) ,
                imageStorage.saveJpeg(TestImages.jpeg(20 , 20)) , null);
        Post saved = postRepository.saveAndFlush(post);
        foodAnalysisRepository.saveAndFlush(new FoodAnalysis(saved));
        return saved;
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

    private static List<Long> idsOf(FeedPage feed){
        return feed.posts().stream().map(PostSummary::id).toList();
    }

    private static MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder builder , Cookie[] cookies){
        return cookies.length == 0 ? builder : builder.cookie(cookies);
    }

    // 우리 화면에서 보낸 form처럼: 쿠키 jm_form과 같은 값을 _csrf로 (MemberFormToken)
    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }

    private static MockMultipartHttpServletRequestBuilder csrf(MockMultipartHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
