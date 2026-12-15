package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Sort;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.image.ImageProcessor;
import backend.image.TestImages;
import backend.post.model.dto.FeedPage;
import backend.post.model.dto.PostSummary;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostPhoto;
import backend.post.model.repository.PostPhotoRepository;
import backend.post.model.repository.PostRepository;

// 사진 여러 장 (JM-56): 한 글에 4장까지 올리고, 피드 카드에는 장수, 글 화면과 앱 상세에는 모든 장의 주소가 가는지 본다 (앱 피드 카드의 장수는 JM-152)
// 웹 글쓰기와 앱의 글 올리기 API는 같은 칸 이름(image)으로 여러 장을 보낸다
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다
// @TestPropertySource: 올린 사진은 build/test-uploads/에 저장하고, 업로드 횟수 제한은 넉넉하게 푼다 (PostControllerTest와 같다)
// @MockitoSpyBean: 진짜 사진 처리(ImageProcessor)를 그대로 쓰면서, 어느 처리를 몇 번 불렀는지 엿본다 (JM-146)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.upload-dir=build/test-uploads",
        "app.rate-limit.upload-per-browser-per-minute=1000",
        "app.rate-limit.upload-per-browser-per-day=1000",
        "app.rate-limit.upload-per-ip-per-day=1000",
        "app.rate-limit.upload-total-per-day=1000000"})
class MultiPhotoTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private PostPhotoRepository postPhotoRepository;

    @MockitoSpyBean
    private ImageProcessor imageProcessor;

    @Test
    void 사진_세_장을_올리면_첫_장은_글에_둘째_장부터는_차례대로_저장된다() throws Exception{
        // 크기가 서로 다른 사진 셋: 저장된 파일의 폭으로 차례가 지켜졌는지 본다 (큰 사진은 원본 크기 그대로다, 1280보다 작아서)
        mockMvc.perform(multipart("/posts").file(photo(300 , 200)).file(photo(320 , 200)).file(photo(340 , 200))
                .param("nickname" , "여러장러")
                .param("password" , "1234"))
                .andExpect(status().is3xxRedirection());

        Post saved = latestPost();
        assertThat(widthOf(saved.getImageKey())).isEqualTo(300);
        List<PostPhoto> extras = postPhotoRepository.findByPostIdOrderBySeq(saved.getId());
        assertThat(extras).extracting(PostPhoto::getSeq).containsExactly(2 , 3);
        assertThat(widthOf(extras.get(0).getImageKey())).isEqualTo(320);
        assertThat(widthOf(extras.get(1).getImageKey())).isEqualTo(340);
    }

    // 올리기 로그 (JM-98): 장마다 한 줄로 원본 바이트, 가로 세로, 방향, 단계별 시간, 저장한 바이트를 남긴다
    // 위치에 동의해 위치를 저장해도 로그에는 좌표와 파일 이름이 남지 않는다
    // @ExtendWith(OutputCaptureExtension.class): 이 테스트 동안 콘솔에 찍힌 로그를 output으로 받는다
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 올린_사진마다_원본_크기와_단계별_시간을_로그_한_줄로_남기고_위치는_남기지_않는다(CapturedOutput output) throws Exception{
        byte[] first = TestImages.withGps(TestImages.jpeg(300 , 200) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");
        mockMvc.perform(multipart("/posts").file(new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , first)).file(photo(320 , 200))
                .param("nickname" , "여러장러")
                .param("password" , "1234")
                .param("locationConsent" , "true"))
                .andExpect(status().is3xxRedirection());

        Long postId = latestPost().getId();
        List<String> lines = output.getOut().lines()
                .filter(line -> line.contains("Photo uploaded: postId=" + postId + ","))
                .toList();
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).contains("photo=1/2" , "format=JPEG" , "bytes=" + first.length + "," , "size=300x200" , "orientation=0" ,
                "readMs=" , "resizeMs=" , "saveMs=" , "savedBytes=" , "sinceStart=");
        assertThat(lines.get(1)).contains("photo=2/2" , "size=320x200");
        // 촬영 시각(2026:10:29 12:30:00)도 남지 않는다. 시각만 찾으면 로그 줄 앞의 지금 시각과 겹칠 수 있어 날짜로 찾는다
        assertThat(String.join("\n" , lines)).doesNotContain("37.56" , "126.97" , "food.jpg" , "2026:10:29" , "2026-10-29");
    }

    // 사진 처리는 서버 전체에서 한 번에 한 장이라, 쓰지 않는 썸네일을 만들면 그만큼 다른 사람의 올리기가 늦어진다 (JM-146)
    // 썸네일은 피드 카드에 쓰는 첫 장만 만든다
    @Test
    void 썸네일은_첫_장만_만들고_둘째_장부터는_큰_사진만_만든다() throws Exception{
        mockMvc.perform(multipart("/posts").file(photo(300 , 200)).file(photo(320 , 200)).file(photo(340 , 200))
                .param("nickname" , "여러장러")
                .param("password" , "1234"))
                .andExpect(status().is3xxRedirection());

        verify(imageProcessor , times(1)).process(any());
        verify(imageProcessor , times(2)).processExtra(any());
    }

    @Test
    void 사진이_4장을_넘으면_저장하지_않고_글쓰기_화면의_사진_칸에_문구가_나온다() throws Exception{
        long before = postRepository.count();

        mockMvc.perform(multipart("/posts").file(photo(300 , 200)).file(photo(300 , 200)).file(photo(300 , 200))
                .file(photo(300 , 200)).file(photo(300 , 200))
                .param("nickname" , "여러장러")
                .param("password" , "1234"))
                .andExpect(status().isOk())
                .andExpect(view().name("posts/new"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "image" , "tooMany"));

        assertThat(postRepository.count()).isEqualTo(before);
    }

    // 모든 장을 검사한 뒤에 저장한다: 셋째 장이 사진이 아니면 글도, 앞의 두 장의 파일도 남지 않는다 (PostService.create)
    @Test
    void 셋째_장이_사진이_아니면_글도_앞의_장의_파일도_저장하지_않는다() throws Exception{
        long before = postRepository.count();
        long filesBefore = uploadedFileCount();
        MockMultipartFile notPhoto = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , "사진이 아닌 글자".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/posts").file(photo(300 , 200)).file(photo(320 , 200)).file(notPhoto)
                .param("nickname" , "여러장러")
                .param("password" , "1234"))
                .andExpect(status().isOk())
                .andExpect(view().name("posts/new"))
                .andExpect(model().attributeHasFieldErrors("form" , "image"));

        assertThat(postRepository.count()).isEqualTo(before);
        assertThat(uploadedFileCount()).isEqualTo(filesBefore);
    }

    @Test
    void 사진을_고르지_않고_보낸_빈_파일은_사진으로_세지_않는다() throws Exception{
        // 브라우저는 사진 칸이 비어 있어도 이름 없는 빈 파일 하나를 보낸다
        MockMultipartFile empty = new MockMultipartFile("image" , "" , "application/octet-stream" , new byte[0]);

        mockMvc.perform(multipart("/posts").file(empty)
                .param("nickname" , "여러장러")
                .param("password" , "1234"))
                .andExpect(view().name("posts/new"))
                .andExpect(model().attributeHasFieldErrorCode("form" , "image" , "required"));
    }

    @Test
    void 피드는_장수를_글_화면은_모든_장의_주소를_차례대로_넘긴다() throws Exception{
        mockMvc.perform(multipart("/posts").file(photo(300 , 200)).file(photo(320 , 200))
                .param("nickname" , "여러장러")
                .param("password" , "1234"))
                .andExpect(status().is3xxRedirection());
        Post saved = latestPost();
        String extraKey = postPhotoRepository.findByPostIdOrderBySeq(saved.getId()).get(0).getImageKey();

        MvcResult feed = mockMvc.perform(get("/")).andExpect(status().isOk()).andReturn();
        PostSummary card = ((FeedPage) feed.getModelAndView().getModel().get("feed")).posts().stream()
                .filter(summary -> summary.id().equals(saved.getId())).findFirst().orElseThrow();
        assertThat(card.photoCount()).isEqualTo(2);
        assertThat(card.thumbnailUrl()).isEqualTo("/images/" + saved.getThumbnailKey());

        MvcResult detail = mockMvc.perform(get("/posts/" + saved.getId())).andExpect(status().isOk()).andReturn();
        PostSummary post = (PostSummary) detail.getModelAndView().getModel().get("post");
        assertThat(post.photoUrls()).containsExactly("/images/" + saved.getImageKey() , "/images/" + extraKey);

        // 둘째 장도 사진 주소로 열린다 (그 글이 보이는 동안. 지운 글과 가린 글은 PhotoVisibilityTest)
        mockMvc.perform(get("/images/" + extraKey)).andExpect(status().isOk());
    }

    @Test
    void 앱도_같은_칸_이름으로_여러_장을_올리고_앱_상세는_모든_장의_경로를_준다() throws Exception{
        MockMultipartHttpServletRequestBuilder request = multipart("/api/posts");
        request.file(photo(300 , 200)).file(photo(320 , 200));
        request.param("nickname" , "앱여러장");
        request.param("password" , "1234");
        mockMvc.perform(request).andExpect(status().isCreated());
        Post saved = latestPost();
        String extraKey = postPhotoRepository.findByPostIdOrderBySeq(saved.getId()).get(0).getImageKey();

        String body = mockMvc.perform(get("/api/posts/" + saved.getId())).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        DocumentContext detail = JsonPath.parse(body);
        assertThat(detail.read("$.imagePath" , String.class)).isEqualTo("/images/" + saved.getImageKey());
        List<String> imagePaths = detail.read("$.imagePaths");
        assertThat(imagePaths).containsExactly("/images/" + saved.getImageKey() , "/images/" + extraKey);
    }

    // 앱 피드 카드의 사진 수 (JM-152): 웹 피드 카드의 photoCount와 같은 값이다. 한 장인 글은 1
    // 앱은 2장 이상이면 카드에 여러 장 그림을 얹는다 (앱의 내 글 카드도 같은 값, AppMyApiTest)
    @Test
    void 앱_피드_카드는_글의_사진_수를_준다() throws Exception{
        MockMultipartHttpServletRequestBuilder three = multipart("/api/posts");
        three.file(photo(300 , 200)).file(photo(320 , 200)).file(photo(340 , 200));
        three.param("nickname" , "앱여러장");
        three.param("password" , "1234");
        mockMvc.perform(three).andExpect(status().isCreated());
        Post threePhotos = latestPost();
        MockMultipartHttpServletRequestBuilder one = multipart("/api/posts");
        one.file(photo(300 , 200));
        one.param("nickname" , "앱한장");
        one.param("password" , "1234");
        mockMvc.perform(one).andExpect(status().isCreated());
        Post onePhoto = latestPost();

        String body = mockMvc.perform(get("/api/posts")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        DocumentContext feed = JsonPath.parse(body);
        assertThat(feed.<List<Integer>>read("$.posts[?(@.id == " + threePhotos.getId() + ")].photoCount")).containsExactly(3);
        assertThat(feed.<List<Integer>>read("$.posts[?(@.id == " + onePhoto.getId() + ")].photoCount")).containsExactly(1);
    }

    // 폭이 다른 진짜 JPEG. 서버가 파일 내용을 진짜 사진인지 검사하므로 코드로 만든 사진을 넣는다
    // 올린 사진이 저장되는 폴더(build/test-uploads)의 파일 수. 폴더가 아직 없으면 0
    private long uploadedFileCount() throws Exception{
        Path folder = Path.of("build/test-uploads");
        if(!Files.isDirectory(folder)){
            return 0;
        }
        try(Stream<Path> files = Files.list(folder)){
            return files.count();
        }
    }

    private MockMultipartFile photo(int width , int height){
        return new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(width , height));
    }

    private Post latestPost(){
        return postRepository.findAll(Sort.by(Sort.Direction.DESC , "id")).get(0);
    }

    // 저장된 큰 사진의 폭
    private int widthOf(String imageKey) throws Exception{
        assertThat(Files.exists(Path.of("build/test-uploads" , imageKey))).isTrue();
        return ImageIO.read(Path.of("build/test-uploads" , imageKey).toFile()).getWidth();
    }
}
