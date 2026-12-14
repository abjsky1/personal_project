package backend.admin.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import backend.admin.auth.AdminAuthService;
import backend.admin.auth.AdminDevice;
import backend.admin.auth.AdminDeviceRepository;
import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.entity.FoodTag;
import backend.analysis.model.entity.PostTag;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.analysis.model.repository.PostTagRepository;
import backend.analysis.service.FoodAnalysisService;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.location.model.entity.PostLocation;
import backend.location.model.repository.PostLocationRepository;
import backend.location.model.vo.GeoPoint;
import backend.post.model.dto.ArchivePage;
import backend.post.model.dto.ArchivedPost;
import backend.post.model.dto.FeedPage;
import backend.post.model.dto.PostSummary;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostPhoto;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostPhotoRepository;
import backend.post.model.repository.PostRepository;
import backend.stats.model.dto.AdminStatsResponse;
import backend.visit.web.PageFlowInterceptor;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 관리자 화면(/admin)의 기기 등록, 로그인(등록한 브라우저와 비밀번호), 글 목록과 삭제를 확인하는 테스트 (JM-82)
// 보관함(JM-132)의 목록, 되돌리기, 완전 삭제도 여기서 본다. 실패한 완전 삭제의 되돌림과 동시에 누른 경우는 PostPurgeTest
// 틀린 횟수는 IP마다 세므로, 테스트끼리 섞이지 않게 테스트마다 다른 IP를 쓴다
// app.upload-dir: 관리자 사진 주소(JM-95) 테스트가 저장하는 사진을 개발 폴더(uploads)가 아니라 build 폴더에 둔다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {"app.admin.password=test-admin-password", "app.upload-dir=build/test-uploads"})
class AdminPageTest {

    private static final String PASSWORD = "test-admin-password";
    private static final String LAPTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0 Safari/537.36";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminDeviceRepository deviceRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private PageFlowInterceptor pageFlowInterceptor;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ImageStorage imageStorage;

    @Autowired
    private PostLocationRepository postLocationRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private PostTagRepository postTagRepository;

    @Autowired
    private PostPhotoRepository postPhotoRepository;

    @Autowired
    private EntityManager entityManager;

    // 개발 DB에 등록해 둔 기기가 있어도 테스트마다 비우고 시작한다 (테스트가 끝나면 되돌아간다)
    @BeforeEach
    void clearDevice(){
        deviceRepository.deleteAllInBatch();
    }

    @Test
    void 로그인하지_않으면_관리자_화면에서_로그인_화면으로_보낸다() throws Exception{
        mockMvc.perform(get("/admin/posts"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void 처음에는_비밀번호가_맞으면_이_브라우저를_관리자_기기로_등록하고_들어간다() throws Exception{
        MockHttpSession session = new MockHttpSession();

        mockMvc.perform(post("/admin/login").session(session).param("password" , PASSWORD).with(from("10.2.0.1")))
                .andExpect(redirectedUrl("/admin/setup"));
        mockMvc.perform(get("/admin/setup").session(session).header("User-Agent" , LAPTOP))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/setup"))
                .andExpect(model().attribute("deviceLabel" , "Windows, Chrome"));

        MvcResult registered = mockMvc.perform(post("/admin/setup").session(session).header("User-Agent" , LAPTOP).with(from("10.2.0.1")))
                .andExpect(redirectedUrl("/admin/posts"))
                .andReturn();

        // 브라우저에는 기기 쿠키(자바스크립트로 못 읽음, 관리자 주소에만), DB에는 그 값의 해시만
        Cookie cookie = registered.getResponse().getCookie(AdminAuthService.DEVICE_COOKIE);
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/admin");
        assertThat(cookie.getMaxAge()).isGreaterThan(0);
        AdminDevice device = deviceRepository.findById(AdminDevice.ID).orElseThrow();
        assertThat(device.getLabel()).isEqualTo("Windows, Chrome");
        assertThat(device.getTokenHash()).hasSize(64).isNotEqualTo(cookie.getValue());

        mockMvc.perform(get("/admin/posts").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/posts"));
    }

    @Test
    void 등록한_뒤에는_등록한_브라우저에서만_비밀번호로_들어간다() throws Exception{
        Cookie laptop = registerLaptop("10.2.0.2");

        // 등록한 브라우저 + 맞는 비밀번호
        mockMvc.perform(post("/admin/login").cookie(laptop).param("password" , PASSWORD).with(from("10.2.0.2")))
                .andExpect(redirectedUrl("/admin/posts"));
        // 등록한 브라우저 + 틀린 비밀번호
        mockMvc.perform(post("/admin/login").cookie(laptop).param("password" , "wrong-password").with(from("10.2.0.2")))
                .andExpect(view().name("admin/login"))
                .andExpect(model().attribute("error" , "비밀번호가 맞지 않습니다."));

        // 다른 브라우저(쿠키 없음, 또는 다른 값)는 맞는 비밀번호를 넣어도 들어가지 못한다
        mockMvc.perform(post("/admin/login").param("password" , PASSWORD).with(from("10.2.0.3")))
                .andExpect(status().isForbidden())
                .andExpect(model().attribute("unknownDevice" , true));
        mockMvc.perform(post("/admin/login").cookie(new Cookie(AdminAuthService.DEVICE_COOKIE , "guessed-value"))
                .param("password" , PASSWORD).with(from("10.2.0.3")))
                .andExpect(status().isForbidden());
        // 등록 화면도 다시 열리지 않는다 (이미 등록한 기기가 있다)
        MockHttpSession other = new MockHttpSession();
        mockMvc.perform(post("/admin/login").session(other).param("password" , PASSWORD).with(from("10.2.0.3")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/setup").session(other)).andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void 등록된_기기가_있으면_다른_브라우저에는_비밀번호_칸을_보여주지_않는다() throws Exception{
        Cookie laptop = registerLaptop("10.2.0.4");

        mockMvc.perform(get("/admin/login"))
                .andExpect(status().isForbidden())
                .andExpect(model().attribute("unknownDevice" , true));
        mockMvc.perform(get("/admin/login").cookie(laptop))
                .andExpect(status().isOk())
                .andExpect(model().attribute("unknownDevice" , false));
    }

    @Test
    void 같은_IP에서_비밀번호를_5번_틀리면_맞게_넣어도_15분_동안_막힌다() throws Exception{
        Cookie laptop = registerLaptop("10.2.0.5");
        for(int i = 0; i < 5; i++){
            mockMvc.perform(post("/admin/login").cookie(laptop).param("password" , "wrong-" + i).with(from("10.2.0.6")))
                    .andExpect(view().name("admin/login"));
        }

        mockMvc.perform(post("/admin/login").cookie(laptop).param("password" , PASSWORD).with(from("10.2.0.6")))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void 관리자는_글_목록에서_번호를_보고_글을_지운다_CSRF_값이_없으면_막힌다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.7");
        Post post = postRepository.save(new Post("관리자시험" , passwordEncoder.encode("1234") , "메모" , "admin-test.jpg" , "admin-test-thumb.jpg" , null));

        MvcResult list = mockMvc.perform(get("/admin/posts").session(session)).andExpect(status().isOk()).andReturn();
        FeedPage feed = (FeedPage) list.getModelAndView().getModel().get("feed");
        assertThat(feed.posts()).extracting(PostSummary::id).contains(post.getId());

        // 폼에 숨겨 둔 값이 없으면 (다른 사이트가 몰래 보낸 요청) 지우지 않는다
        mockMvc.perform(post("/admin/posts/" + post.getId() + "/delete").session(session))
                .andExpect(status().isUnauthorized());
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);

        mockMvc.perform(post("/admin/posts/" + post.getId() + "/delete").session(session)
                .param("_csrf" , (String) session.getAttribute("admin.csrf")).param("page" , "1"))
                .andExpect(redirectedUrl("/admin/posts?page=1"))
                .andExpect(flash().attribute("message" , post.getId() + "번 글을 지웠습니다. 보관함에서 되돌리거나 완전히 지울 수 있습니다."));
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_ADMIN);
    }

    // 사진 검토 (JM-80): AI가 음식이 아니라고 본 글은 첫 쪽 위 "검토할 사진"에 모이고, 올리기도 CSRF 값이 있어야 한다
    @Test
    void 검토할_사진을_첫_쪽_위에_모아_보여주고_올리면_가린_사진이_풀린다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.9");
        Post held = postRepository.save(new Post("검토시험" , passwordEncoder.encode("1234") , null , "held.jpg" , "held-thumb.jpg" , null));
        FoodAnalysis analysis = new FoodAnalysis(held);
        analysis.markNotFood(new FoodAnalyzerResponse(
                new FoodAnalysisResult(false , List.of() , "HIGH" , "음식이 아니에요") , "test-model" , 1300 , 50) , 1500);
        foodAnalysisRepository.save(analysis);

        MvcResult list = mockMvc.perform(get("/admin/posts").session(session)).andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        List<PostSummary> review = (List<PostSummary>) list.getModelAndView().getModel().get("held");
        assertThat(review).extracting(PostSummary::id).contains(held.getId());

        // 폼에 숨겨 둔 값이 없으면 올리지 않는다
        mockMvc.perform(post("/admin/posts/" + held.getId() + "/approve").session(session))
                .andExpect(status().isUnauthorized());
        assertThat(postRepository.findById(held.getId()).orElseThrow().getPhotoApprovedAt()).isNull();

        mockMvc.perform(post("/admin/posts/" + held.getId() + "/approve").session(session)
                .param("_csrf" , (String) session.getAttribute("admin.csrf")).param("page" , "1"))
                .andExpect(redirectedUrl("/admin/posts?page=1"))
                .andExpect(flash().attribute("message" , held.getId() + "번 글의 사진을 올렸습니다. 이제 피드에 사진이 보입니다."));
        assertThat(postRepository.findById(held.getId()).orElseThrow().getPhotoApprovedAt()).isNotNull();

        // 올린 글은 검토할 사진에서 빠진다
        MvcResult after = mockMvc.perform(get("/admin/posts").session(session)).andExpect(status().isOk()).andReturn();
        @SuppressWarnings("unchecked")
        List<PostSummary> reviewAfter = (List<PostSummary>) after.getModelAndView().getModel().get("held");
        assertThat(reviewAfter).extracting(PostSummary::id).doesNotContain(held.getId());
    }

    // 관리자 사진 주소 (JM-95): 공개 주소(/images/)가 내주지 않는 가린 글과 지운 글의 사진을 관리자 화면에서 본다.
    // 관리자 화면의 썸네일과 큰 사진 링크가 이 주소를 쓴다 (post-row.jspf). 브라우저에 남기지 않는다
    @Test
    void 관리자_사진_주소는_로그인한_관리자에게만_가린_글과_지운_글의_사진도_보낸다() throws Exception{
        byte[] photo = TestImages.jpeg(30 , 30);
        Post held = postRepository.save(new Post("검토시험" , passwordEncoder.encode("1234") , null ,
                imageStorage.saveJpeg(photo) , UUID.randomUUID() + ".jpg" , null));
        byte[] deletedPhoto = TestImages.jpeg(40 , 40);
        Post deleted = postRepository.save(new Post("삭제시험" , passwordEncoder.encode("1234") , null ,
                imageStorage.saveJpeg(deletedPhoto) , UUID.randomUUID() + ".jpg" , null));
        deleted.deleteByAdmin();
        postRepository.flush();
        FoodAnalysis analysis = new FoodAnalysis(held);
        analysis.markNotFood(new FoodAnalyzerResponse(
                new FoodAnalysisResult(false , List.of() , "HIGH" , "음식이 아니에요") , "test-model" , 1300 , 50) , 1500);
        foodAnalysisRepository.saveAndFlush(analysis);
        String key = held.getImageKey();

        // 로그인하지 않으면 사진 대신 로그인 화면으로 보낸다
        mockMvc.perform(get("/admin/images/" + key)).andExpect(redirectedUrl("/admin/login"));

        MockHttpSession session = loggedIn("10.2.0.12");
        mockMvc.perform(get("/admin/images/" + key).session(session))
                .andExpect(status().isOk())
                .andExpect(content().bytes(photo))
                .andExpect(header().string("Cache-Control" , "no-store, private"));
        mockMvc.perform(get("/admin/images/" + deleted.getImageKey()).session(session))
                .andExpect(status().isOk())
                .andExpect(content().bytes(deletedPhoto));
        // 관리자로 들어온 브라우저라도 공개 주소로는 열리지 않는다
        mockMvc.perform(get("/images/" + key).session(session)).andExpect(status().isNotFound());
        mockMvc.perform(get("/images/" + deleted.getImageKey()).session(session)).andExpect(status().isNotFound());
        // 이름 모양이 다르거나 저장소에 없는 사진은 404이고 브라우저가 기억하지 않는다
        mockMvc.perform(get("/admin/images/application.properties").session(session))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control" , "no-store"));
        mockMvc.perform(get("/admin/images/" + held.getThumbnailKey()).session(session))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control" , "no-store"));
    }

    // ---- 보관함 (JM-132) ----
    // 서비스가 이 테스트와 같은 트랜잭션, 같은 JPA 기억 공간(영속성 컨텍스트)에서 돈다. 테스트에서 바꾼 값을 서비스가 새로 읽게 하려고
    // 요청 앞뒤로 flushAndClear()를 부른다 (운영에서는 요청마다 새로 읽는다)

    // 지운 글(운영자, 작성자)은 지운 시각이 늦은 순으로 모이고, 살아 있는 글은 들어가지 않는다
    @Test
    void 보관함은_운영자와_작성자가_지운_글을_지운_시각이_늦은_순으로_보여준다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.31");
        Post active = savePost("보관시험");
        Post byAuthor = savePost("보관시험");
        byAuthor.deleteByAuthor();
        Post byAdmin = savePost("보관시험");
        byAdmin.deleteByAdmin();
        postRepository.flush();
        flushAndClear();

        MvcResult page = mockMvc.perform(get("/admin/archive").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/archive"))
                .andReturn();
        ArchivePage archive = (ArchivePage) page.getModelAndView().getModel().get("archive");
        // 운영자가 나중에 지웠다 (지운 시각이 같으면 번호 큰 순이라 그래도 운영자가 지운 글이 앞)
        assertThat(archive.posts()).extracting(item -> item.summary().id())
                .startsWith(byAdmin.getId() , byAuthor.getId())
                .doesNotContain(active.getId());
        ArchivedPost first = archive.posts().get(0);
        assertThat(first.byAdmin()).isTrue();
        assertThat(first.restorable()).isTrue();
        assertThat(first.deletedAt()).isNotNull();
        assertThat(first.summary().nickname()).isEqualTo("보관시험");
        assertThat(archive.posts().get(1).byAdmin()).isFalse();
        assertThat(archive.posts().get(1).restorable()).isFalse();
        assertThat(archive.total()).isGreaterThanOrEqualTo(2);
        assertThat(page.getModelAndView().getModel().get("csrf")).isEqualTo(session.getAttribute("admin.csrf"));
    }

    // 사진 여러 장 (JM-56): 관리자 글 목록, 검토할 사진, 보관함도 둘째 장부터의 사진 주소를 넘긴다 (화면은 admin/extra-photos.jspf가 작은 사진으로 그린다)
    // 운영자가 가린 글의 첫 장만 보고 올리지 않게 (PR 전 검토)
    @Test
    void 관리자_글_목록과_검토할_사진과_보관함도_둘째_장부터의_사진_주소를_넘긴다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.32");
        Post active = savePost("여러장관리");
        postPhotoRepository.save(new PostPhoto(active.getId() , 2 , "active-2.jpg"));
        Post held = savePost("여러장관리");
        postPhotoRepository.save(new PostPhoto(held.getId() , 2 , "held-2.jpg"));
        postPhotoRepository.save(new PostPhoto(held.getId() , 3 , "held-3.jpg"));
        foodAnalysisRepository.save(notFood(held));
        Post deleted = savePost("여러장관리");
        postPhotoRepository.save(new PostPhoto(deleted.getId() , 2 , "deleted-2.jpg"));
        deleted.deleteByAuthor();
        postRepository.flush();
        flushAndClear();

        MvcResult list = mockMvc.perform(get("/admin/posts").session(session)).andExpect(status().isOk()).andReturn();
        FeedPage feed = (FeedPage) list.getModelAndView().getModel().get("feed");
        PostSummary row = feed.posts().stream().filter(summary -> summary.id().equals(active.getId())).findFirst().orElseThrow();
        assertThat(row.photoUrls()).containsExactly("/images/" + active.getImageKey() , "/images/active-2.jpg");
        @SuppressWarnings("unchecked")
        List<PostSummary> review = (List<PostSummary>) list.getModelAndView().getModel().get("held");
        PostSummary heldRow = review.stream().filter(summary -> summary.id().equals(held.getId())).findFirst().orElseThrow();
        assertThat(heldRow.photoCount()).isEqualTo(3);
        assertThat(heldRow.photoUrls()).containsExactly("/images/" + held.getImageKey() , "/images/held-2.jpg" , "/images/held-3.jpg");

        MvcResult page = mockMvc.perform(get("/admin/archive").session(session)).andExpect(status().isOk()).andReturn();
        ArchivePage archive = (ArchivePage) page.getModelAndView().getModel().get("archive");
        ArchivedPost item = archive.posts().stream().filter(archived -> archived.summary().id().equals(deleted.getId())).findFirst().orElseThrow();
        assertThat(item.summary().photoUrls()).containsExactly("/images/" + deleted.getImageKey() , "/images/deleted-2.jpg");
    }

    @Test
    void 로그인하지_않으면_보관함도_로그인_화면으로_보낸다() throws Exception{
        mockMvc.perform(get("/admin/archive")).andExpect(redirectedUrl("/admin/login"));
    }

    // 운영자가 지운 글을 되돌리면 피드에 다시 보인다. 위치는 지울 때 남겨 두었으므로 그대로다. 되돌리기도 CSRF 값이 있어야 한다
    @Test
    void 운영자가_지운_글을_되돌리면_위치와_함께_다시_보인다_CSRF_값이_없으면_막힌다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.32");
        String csrf = (String) session.getAttribute("admin.csrf");
        Post post = savePost("되돌림시험");
        postLocationRepository.save(new PostLocation(post , GeoPoint.of(37.566535 , 126.977969) , Instant.now()));
        mockMvc.perform(post("/admin/posts/" + post.getId() + "/delete").session(session).param("_csrf" , csrf))
                .andExpect(redirectedUrl("/admin/posts?page=1"));
        flushAndClear();
        assertThat(postLocationRepository.findById(post.getId())).isPresent();
        mockMvc.perform(get("/posts/" + post.getId())).andExpect(status().isNotFound());

        // 폼에 숨겨 둔 값이 없으면 되돌리지 않는다
        mockMvc.perform(post("/admin/archive/" + post.getId() + "/restore").session(session))
                .andExpect(status().isUnauthorized());
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_ADMIN);

        mockMvc.perform(post("/admin/archive/" + post.getId() + "/restore").session(session).param("_csrf" , csrf).param("page" , "1"))
                .andExpect(redirectedUrl("/admin/archive?page=1"))
                .andExpect(flash().attribute("message" , post.getId() + "번 글을 되돌렸습니다. 지우기 전처럼 다시 보입니다."));
        flushAndClear();
        Post restored = postRepository.findById(post.getId()).orElseThrow();
        assertThat(restored.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(restored.getDeletedAt()).isNull();
        assertThat(postLocationRepository.findById(post.getId())).isPresent();
        mockMvc.perform(get("/posts/" + post.getId())).andExpect(status().isOk());
    }

    // 작성자가 지운 글은 되돌리지 않는다 (글쓴이가 스스로 내린 글). 살아 있는 글은 보관함에 없다.
    // 둘 다 에러 화면 대신 보관함 위의 붉은 알림으로 까닭을 보여 준다
    @Test
    void 작성자가_지운_글과_살아_있는_글은_되돌리지_못하고_알림으로_까닭을_보여준다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.33");
        String csrf = (String) session.getAttribute("admin.csrf");
        Post byAuthor = savePost("되돌림시험");
        byAuthor.deleteByAuthor();
        Post active = savePost("되돌림시험");
        postRepository.flush();
        flushAndClear();

        mockMvc.perform(post("/admin/archive/" + byAuthor.getId() + "/restore").session(session).param("_csrf" , csrf).param("page" , "2"))
                .andExpect(redirectedUrl("/admin/archive?page=2"))
                .andExpect(flash().attribute("error" , byAuthor.getId() + "번 글을 되돌리지 못했습니다. 작성자가 지운 글은 되돌릴 수 없습니다."));
        flushAndClear();
        assertThat(postRepository.findById(byAuthor.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);

        mockMvc.perform(post("/admin/archive/" + active.getId() + "/restore").session(session).param("_csrf" , csrf))
                .andExpect(redirectedUrl("/admin/archive?page=1"))
                .andExpect(flash().attribute("error" , active.getId() + "번 글을 되돌리지 못했습니다. 게시글을 찾을 수 없습니다."));
    }

    // 주인이 탈퇴한 나만 보기 글 (JM-115와 겹치는 곳): 운영자가 지운 뒤에 회원이 탈퇴하면 탈퇴가 회원 번호를 비운다.
    // 이런 글을 되돌리면 나만 보기인데 볼 사람이 없으므로, 보관함은 되돌리기 단추를 두지 않고 주소로 보내도 되돌리지 않는다
    @Test
    void 주인이_탈퇴한_나만_보기_글은_되돌리지_않는다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.38");
        String csrf = (String) session.getAttribute("admin.csrf");
        Post post = savePost("탈퇴시험");
        post.deleteByAdmin();
        postRepository.flush();
        // 탈퇴한 회원의 나만 보기 글과 같은 상태로 만든다 (탈퇴는 지운 글까지 회원 번호를 비운다, PostRepository.detachMember)
        jdbcTemplate.update("UPDATE posts SET visibility = 'PRIVATE' , member_id = NULL WHERE id = ?" , post.getId());
        flushAndClear();

        MvcResult page = mockMvc.perform(get("/admin/archive").session(session))
                .andExpect(status().isOk())
                .andReturn();
        ArchivePage archive = (ArchivePage) page.getModelAndView().getModel().get("archive");
        ArchivedPost item = archive.posts().stream()
                .filter(archived -> archived.summary().id().equals(post.getId()))
                .findFirst().orElseThrow();
        assertThat(item.byAdmin()).isTrue();
        assertThat(item.restorable()).isFalse();
        assertThat(item.summary().privatePost()).isTrue();

        mockMvc.perform(post("/admin/archive/" + post.getId() + "/restore").session(session).param("_csrf" , csrf))
                .andExpect(redirectedUrl("/admin/archive?page=1"))
                .andExpect(flash().attribute("error" , post.getId() + "번 글을 되돌리지 못했습니다. "
                        + "주인이 탈퇴한 나만 보기 글은 되돌리지 않습니다. 되돌려도 아무도 볼 수 없습니다."));
        flushAndClear();
        assertThat(postRepository.findById(post.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_ADMIN);
    }

    // 완전 삭제: 지운 글(여기서는 작성자가 지운 글)을 사진 파일 셋과 댓글, 답글, 태그, 위치, AI 기록까지 지운다. CSRF 값이 있어야 한다
    // 둘째 장부터의 사진(JM-56)도 줄과 파일을 함께 지운다
    @Test
    void 완전_삭제는_사진_파일과_댓글_태그_위치_AI_기록까지_지운다_CSRF_값이_없으면_막힌다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.34");
        String csrf = (String) session.getAttribute("admin.csrf");
        String imageKey = imageStorage.saveJpeg(TestImages.jpeg(30 , 30));
        String thumbnailKey = imageStorage.saveJpeg(TestImages.jpeg(20 , 20));
        String smallKey = imageStorage.saveJpeg(TestImages.jpeg(10 , 10));
        String secondKey = imageStorage.saveJpeg(TestImages.jpeg(40 , 30));
        Post post = postRepository.save(new Post("완전삭제시험" , passwordEncoder.encode("1234") , "메모" , imageKey , thumbnailKey , null));
        post.addSmallThumbnail(smallKey);
        postPhotoRepository.save(new PostPhoto(post.getId() , 2 , secondKey));
        foodAnalysisRepository.save(notFood(post));
        postLocationRepository.save(new PostLocation(post , GeoPoint.of(37.566535 , 126.977969) , Instant.now()));
        Comment comment = commentRepository.save(new Comment(post.getId() , "댓글러" , passwordEncoder.encode("1234") , "댓글"));
        commentRepository.save(new Comment(post.getId() , comment.getId() , "답글러" , passwordEncoder.encode("1234") , "답글"));
        postTagRepository.save(new PostTag(post.getId() , FoodTag.MEAL , Instant.now()));
        post.deleteByAuthor();
        postRepository.flush();
        flushAndClear();
        Long id = post.getId();

        // 폼에 숨겨 둔 값이 없으면 지우지 않는다
        mockMvc.perform(post("/admin/archive/" + id + "/purge").session(session))
                .andExpect(status().isUnauthorized());
        assertThat(postRepository.findById(id)).isPresent();
        assertThat(imageStorage.load(imageKey)).isPresent();

        mockMvc.perform(post("/admin/archive/" + id + "/purge").session(session).param("_csrf" , csrf).param("page" , "1"))
                .andExpect(redirectedUrl("/admin/archive?page=1"))
                .andExpect(flash().attribute("message" , id + "번 글을 완전히 지웠습니다. 사진, 댓글, 위치, AI 기록도 함께 지웠습니다."));
        flushAndClear();
        assertThat(postRepository.findById(id)).isEmpty();
        assertThat(foodAnalysisRepository.findById(id)).isEmpty();
        assertThat(postLocationRepository.findById(id)).isEmpty();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM comments WHERE post_id = ?" , Long.class , id)).isZero();
        assertThat(postTagRepository.findByPostIdOrderByTag(id)).isEmpty();
        assertThat(imageStorage.load(imageKey)).isEmpty();
        assertThat(imageStorage.load(thumbnailKey)).isEmpty();
        assertThat(imageStorage.load(smallKey)).isEmpty();
        assertThat(postPhotoRepository.findByPostIdOrderBySeq(id)).isEmpty();
        assertThat(imageStorage.load(secondKey)).isEmpty();
        mockMvc.perform(get("/admin/images/" + imageKey).session(session)).andExpect(status().isNotFound());

        // 다시 누르면(이미 없는 글) 알림으로 알려 준다
        mockMvc.perform(post("/admin/archive/" + id + "/purge").session(session).param("_csrf" , csrf))
                .andExpect(redirectedUrl("/admin/archive?page=1"))
                .andExpect(flash().attribute("error" , id + "번 글을 완전히 지우지 못했습니다. 게시글을 찾을 수 없습니다."));
    }

    // 살아 있는 글은 보관함의 완전 삭제로 지우지 못한다 (먼저 글 목록에서 지워 보관함으로 옮겨야 한다)
    @Test
    void 살아_있는_글은_완전_삭제하지_못한다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.36");
        Post active = savePost("완전삭제시험");
        flushAndClear();

        mockMvc.perform(post("/admin/archive/" + active.getId() + "/purge").session(session).param("_csrf" , (String) session.getAttribute("admin.csrf")))
                .andExpect(flash().attribute("error" , active.getId() + "번 글을 완전히 지우지 못했습니다. 게시글을 찾을 수 없습니다."));
        flushAndClear();
        assertThat(postRepository.findById(active.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // AI 일이 도는 중인 글은 완전 삭제를 멈춘다: 그 일이 결과를 저장하다가 없는 글에 부딪혀 에러를 내지 않게.
    // 분석을 일꾼이 방금 맡은 글, 태그 채우기가 방금 맡은 글 둘 다
    @Test
    void AI가_방금_맡은_글은_완전_삭제를_멈추고_알림으로_까닭을_보여준다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.35");
        String csrf = (String) session.getAttribute("admin.csrf");
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        Instant staleBefore = now.minus(FoodAnalysisService.CLAIM_STALE_AFTER);
        Post analyzing = savePost("AI처리시험");
        foodAnalysisRepository.save(new FoodAnalysis(analyzing));
        analyzing.deleteByAdmin();
        Post tagging = savePost("AI처리시험");
        foodAnalysisRepository.save(notFood(tagging));
        tagging.deleteByAdmin();
        postRepository.flush();
        assertThat(foodAnalysisRepository.claimAnalysis(analyzing.getId() , now , staleBefore)).isOne();
        assertThat(foodAnalysisRepository.claimTagging(tagging.getId() , now , staleBefore)).isOne();
        flushAndClear();

        for(Long id : List.of(analyzing.getId() , tagging.getId())){
            mockMvc.perform(post("/admin/archive/" + id + "/purge").session(session).param("_csrf" , csrf))
                    .andExpect(redirectedUrl("/admin/archive?page=1"))
                    .andExpect(flash().attribute("error" , id + "번 글을 완전히 지우지 못했습니다. AI가 아직 이 글을 처리하고 있습니다. 몇 분 뒤 다시 해 주세요."));
            flushAndClear();
            assertThat(postRepository.findById(id)).isPresent();
            assertThat(foodAnalysisRepository.findById(id)).isPresent();
        }
    }

    // 맡은 지 3분(FoodAnalysisService.CLAIM_STALE_AFTER)이 지난 일은 끝난(죽은) 일로 보고 지운다.
    // 지운 글은 다시 넣기가 맡지 않아서 PENDING으로 남을 수 있는데, 그런 글도 지울 수 있어야 한다
    @Test
    void AI가_맡은_지_오래된_글은_끝난_일로_보고_완전히_지운다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.37");
        Instant tenMinutesAgo = Instant.now().truncatedTo(ChronoUnit.MICROS).minus(Duration.ofMinutes(10));
        Post stuck = savePost("AI처리시험");
        foodAnalysisRepository.save(new FoodAnalysis(stuck));
        stuck.deleteByAdmin();
        postRepository.flush();
        assertThat(foodAnalysisRepository.claimAnalysis(stuck.getId() , tenMinutesAgo , tenMinutesAgo.minus(FoodAnalysisService.CLAIM_STALE_AFTER))).isOne();
        flushAndClear();

        mockMvc.perform(post("/admin/archive/" + stuck.getId() + "/purge").session(session).param("_csrf" , (String) session.getAttribute("admin.csrf")))
                .andExpect(flash().attribute("message" , stuck.getId() + "번 글을 완전히 지웠습니다. 사진, 댓글, 위치, AI 기록도 함께 지웠습니다."));
        flushAndClear();
        assertThat(postRepository.findById(stuck.getId())).isEmpty();
        assertThat(foodAnalysisRepository.findById(stuck.getId())).isEmpty();
    }

    // 운영 통계 화면 (JM-75): 운영자 API와 같은 값을 서버에서 그린다. 머리말의 로그아웃 폼에 CSRF 값이 들어간다
    @Test
    void 통계_화면은_로그인한_관리자에게_기간별_통계를_보여주고_기간이_틀리면_400이다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.10");

        MvcResult page = mockMvc.perform(get("/admin/stats").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/stats"))
                .andReturn();
        AdminStatsResponse stats = (AdminStatsResponse) page.getModelAndView().getModel().get("stats");
        assertThat(stats.days()).isEqualTo(7);
        assertThat(stats.confirm()).isNotNull();
        assertThat(stats.regions()).isNotNull();
        assertThat(page.getModelAndView().getModel().get("csrf")).isEqualTo(session.getAttribute("admin.csrf"));

        MvcResult month = mockMvc.perform(get("/admin/stats").session(session).param("days" , "30"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(((AdminStatsResponse) month.getModelAndView().getModel().get("stats")).days()).isEqualTo(30);

        mockMvc.perform(get("/admin/stats").session(session).param("days" , "0"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 로그인하지_않으면_통계_화면도_로그인_화면으로_보낸다() throws Exception{
        mockMvc.perform(get("/admin/stats"))
                .andExpect(redirectedUrl("/admin/login"));
    }

    @Test
    void 로그아웃하면_다시_로그인해야_한다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.8");

        mockMvc.perform(post("/admin/logout").session(session).param("_csrf" , (String) session.getAttribute("admin.csrf")))
                .andExpect(redirectedUrl("/admin/login"));
        mockMvc.perform(get("/admin/posts").session(session))
                .andExpect(redirectedUrl("/admin/login"));
    }

    // 관리자로 들어온 브라우저가 본 사용자 화면은 사용자 흐름(JM-92)에서 뺀다. 실제 로그인과 로그아웃으로:
    // 관리자 화면만 쓰고 로그아웃한 뒤 같은 브라우저(세션)로 사용자 화면을 봐도 그 세션이 끝날 때까지 줄이 남지 않는다
    @Test
    void 관리자로_들어온_세션은_로그아웃한_뒤에도_사용자_흐름에_남지_않는다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.11");
        assertThat(AdminAuthService.isAdminSession(session)).isTrue();
        assertThat(AdminAuthService.isAdminSession(new MockHttpSession())).isFalse();

        mockMvc.perform(post("/admin/logout").session(session).param("_csrf" , (String) session.getAttribute("admin.csrf")))
                .andExpect(redirectedUrl("/admin/login"));
        assertThat(AdminAuthService.isAdminSession(session)).isTrue();

        long before = pageViews();
        MockHttpServletRequest feed = new MockHttpServletRequest("GET" , "/");
        feed.addHeader("User-Agent" , LAPTOP);
        feed.setSession(session);
        MockHttpServletResponse page = new MockHttpServletResponse();
        page.setContentType("text/html;charset=UTF-8");
        pageFlowInterceptor.afterCompletion(feed , page , new Object() , null);
        assertThat(pageViews()).isEqualTo(before);
    }

    // 메일 쪽 (JM-114): 테스트에는 SES가 없다 (app.member.mailer=log). 알림 줄은 JDBC로 넣는다 (테스트가 끝나면 되돌아간다)
    // MockMvc는 JSP를 그리지 않아서 화면 글 대신 모델 값(sesOn)을 본다
    @Test
    void 메일_쪽은_최근_알림을_한국_시각과_우리말로_보여_주고_SES가_없으면_시험_단추를_끈다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.21");
        jdbcTemplate.update("INSERT INTO mail_events (type, detail, kind, recipient_domain, ses_message_id, sent_at, event_at, delivery_ms, created_at)"
                + " VALUES ('BOUNCE', 'Permanent/OnAccountSuppressionList', 'SIGNUP_CODE', 'naver.com', 'jmtest-admin-1',"
                + " '2026-12-07 03:47:16', '2026-12-07 03:47:16.688', NULL, UTC_TIMESTAMP(6))");
        jdbcTemplate.update("INSERT INTO mail_events (type, detail, kind, recipient_domain, ses_message_id, sent_at, event_at, delivery_ms, created_at)"
                + " VALUES ('DELIVERY', NULL, NULL, 'simulator.amazonses.com', 'jmtest-admin-2',"
                + " '2026-12-07 03:50:00', '2026-12-07 03:50:01', 612, UTC_TIMESTAMP(6))");

        MvcResult page = mockMvc.perform(get("/admin/mail").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/mail"))
                .andExpect(model().attribute("sesOn" , false))
                .andReturn();
        @SuppressWarnings("unchecked")
        List<AdminMailController.Row> events = (List<AdminMailController.Row>) page.getModelAndView().getModel().get("events");
        // 최근 것이 위. 꼬리표가 없으면 SES 콘솔에서 보낸 메일이다
        assertThat(events.get(0)).isEqualTo(new AdminMailController.Row("12-07 12:50:01" , "전달" , null , "콘솔" , "simulator.amazonses.com" , 612));
        assertThat(events.get(1)).isEqualTo(new AdminMailController.Row("12-07 12:47:16" , "반송" ,
                "우리 금지 목록이라 보내지 않음 (Permanent/OnAccountSuppressionList)" , "가입 코드" , "naver.com" , null));
    }

    @Test
    void 메일_시험은_SES가_없으면_안내만_하고_모르는_시뮬레이터는_받지_않는다() throws Exception{
        MockHttpSession session = loggedIn("10.2.0.22");
        String csrf = (String) session.getAttribute("admin.csrf");

        mockMvc.perform(post("/admin/mail/test").session(session).param("_csrf" , csrf).param("to" , "BOUNCE"))
                .andExpect(redirectedUrl("/admin/mail"))
                .andExpect(flash().attribute("message" , "이 서버는 SES로 메일을 보내지 않아 시험할 수 없습니다."));
        mockMvc.perform(post("/admin/mail/test").session(session).param("_csrf" , csrf).param("to" , "someone@example.com"))
                .andExpect(status().isBadRequest());
        // CSRF 값이 없으면 보내지 않는다
        mockMvc.perform(post("/admin/mail/test").session(session).param("to" , "BOUNCE"))
                .andExpect(status().isUnauthorized());
    }

    // 지금까지 바꾼 것을 DB로 내려보내고(flush) JPA의 기억을 비운다(clear). 서비스는 이 테스트의 트랜잭션에 함께 들어가서
    // 트랜잭션이 끝날 때까지 DB로 내려가지 않은 값이 있다. 내려보내지 않고 비우면 그 값을 잃는다
    private void flushAndClear(){
        entityManager.flush();
        entityManager.clear();
    }

    // 사진 파일이 없는 글 (사진 이름만 무작위로). 보관함 테스트가 쓴다
    private Post savePost(String nickname){
        return postRepository.save(new Post(nickname , passwordEncoder.encode("1234") , null ,
                UUID.randomUUID() + ".jpg" , UUID.randomUUID() + ".jpg" , null));
    }

    // AI가 음식이 아니라고 본 분석 기록 (분석이 끝난 글)
    private static FoodAnalysis notFood(Post post){
        FoodAnalysis analysis = new FoodAnalysis(post);
        analysis.markNotFood(new FoodAnalyzerResponse(
                new FoodAnalysisResult(false , List.of() , "HIGH" , "음식이 아니에요") , "test-model" , 1300 , 50) , 1500);
        return analysis;
    }

    // 이 테스트의 트랜잭션에서 보이는 사용자 흐름 줄 수 (테스트 설정은 요청 스레드에서 바로 저장한다)
    private long pageViews(){
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM page_views" , Long.class);
        return count == null ? 0 : count;
    }

    // 처음 등록을 거쳐 노트북 브라우저의 기기 쿠키를 받는다
    private Cookie registerLaptop(String address) throws Exception{
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post("/admin/login").session(session).param("password" , PASSWORD).with(from(address)))
                .andExpect(redirectedUrl("/admin/setup"));
        MvcResult result = mockMvc.perform(post("/admin/setup").session(session).header("User-Agent" , LAPTOP).with(from(address)))
                .andExpect(redirectedUrl("/admin/posts"))
                .andReturn();
        return result.getResponse().getCookie(AdminAuthService.DEVICE_COOKIE);
    }

    // 등록한 노트북 브라우저로 로그인한 세션
    private MockHttpSession loggedIn(String address) throws Exception{
        Cookie laptop = registerLaptop(address);
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post("/admin/login").session(session).cookie(laptop).param("password" , PASSWORD).with(from(address)))
                .andExpect(redirectedUrl("/admin/posts"));
        return session;
    }

    private static RequestPostProcessor from(String address){
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}
