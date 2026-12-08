package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.model.entity.AnalysisStatus;
import backend.analysis.model.entity.ConfirmMode;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.common.web.ApiBodyLimitInterceptor;
import backend.image.TestImages;
import backend.location.model.entity.PostLocation;
import backend.location.model.repository.PostLocationRepository;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.web.MemberNicknames;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;

// 앱의 글 올리기 API(POST /api/posts, JM-130)를 실제로 불러 보는 테스트
// 웹 글쓰기(PostControllerTest)와 같은 규칙(칸 검사와 문구, 사진 검사, 회원이 쓰는 닉네임, 위치 동의)으로 저장하는지,
// 실패마다 어떤 상태와 코드로 답하고 아무것도 저장하지 않는지 본다
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다
// @TestPropertySource: 올린 사진은 uploads/ 대신 build/test-uploads/에 저장하고, 업로드 횟수 제한은 넉넉하게 푼다 (제한 자체는 UploadRateLimitTest)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "app.upload-dir=build/test-uploads",
        "app.rate-limit.upload-per-browser-per-minute=1000",
        "app.rate-limit.upload-per-browser-per-day=1000",
        "app.rate-limit.upload-per-ip-per-day=1000",
        "app.rate-limit.upload-total-per-day=1000000"})
class PostCreateApiTest {

    private static final String PASSWORD = "1234";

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
    private PasswordEncoder passwordEncoder;

    // 코드로 만든 실제 JPEG(300 × 200). 서버가 파일 내용을 진짜 사진인지 검사하므로 진짜 사진을 넣는다
    private final MockMultipartFile photo = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200));

    // GPS(서울시청 근처)와 촬영 시각(한국 시간 2026-10-29 12:30)이 들어 있는 사진
    private final MockMultipartFile photoWithGps = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" ,
            TestImages.withGps(TestImages.jpeg(300 , 200) , 37.566535 , 126.977969 , "2026:10:29 12:30:00"));

    @Test
    void 글을_올리면_201과_글_번호를_주고_웹과_같이_저장한다() throws Exception{
        MockMultipartHttpServletRequestBuilder request = upload(photo , "앱러" , PASSWORD);
        request.param("memo" , "점심");
        ResultActions result = mockMvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));

        // 답에는 글 번호만 있다. Location은 그 글을 읽는 앱 API 주소다
        Post saved = latestPost();
        DocumentContext body = json(result);
        Map<String,Object> root = body.read("$");
        assertThat(root).containsOnlyKeys("id");
        assertThat(((Number) body.read("$.id")).longValue()).isEqualTo(saved.getId());
        result.andExpect(header().string(HttpHeaders.LOCATION , "/api/posts/" + saved.getId()));

        assertThat(saved.getNickname()).isEqualTo("앱러");
        assertThat(saved.getMemo()).isEqualTo("점심");
        assertThat(saved.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(passwordEncoder.matches(PASSWORD , saved.getPasswordHash())).isTrue();
        // 큰 사진과 썸네일 둘(600, 400)의 파일이 실제로 저장돼 있어야 한다
        assertThat(Files.exists(Path.of("build/test-uploads" , saved.getImageKey()))).isTrue();
        assertThat(Files.exists(Path.of("build/test-uploads" , saved.getThumbnailKey()))).isTrue();
        assertThat(Files.exists(Path.of("build/test-uploads" , saved.getSmallThumbnailKey()))).isTrue();

        // 분석 대기 기록도 함께 저장된다. 확정 방식을 보내지 않았으므로 AI가 바로 확정 (앱은 아직 고르는 칸이 없다)
        // @Transactional 테스트라 글이 확정되지 않아서, 뒤에서 도는 분석은 이 글을 보지 못하고 PENDING 그대로다
        FoodAnalysis analysis = foodAnalysisRepository.findById(saved.getId()).orElseThrow();
        assertThat(analysis.getStatus()).isEqualTo(AnalysisStatus.PENDING);
        assertThat(analysis.getConfirmMode()).isEqualTo(ConfirmMode.AUTO);
    }

    @Test
    void 위치_제공에_동의하면_위치와_촬영_시각을_저장하고_동의하지_않으면_저장하지_않는다() throws Exception{
        MockMultipartHttpServletRequestBuilder agree = upload(photoWithGps , "앱러" , PASSWORD);
        agree.param("locationConsent" , "true");
        mockMvc.perform(agree).andExpect(status().isCreated());

        Post agreed = latestPost();
        assertThat(agreed.getPhotoTakenAt()).isEqualTo(Instant.parse("2026-10-29T03:30:00Z"));
        PostLocation location = postLocationRepository.findById(agreed.getId()).orElseThrow();
        assertThat(location.getPoint().latitude()).isEqualByComparingTo("37.566535");
        assertThat(location.getPoint().longitude()).isEqualByComparingTo("126.977969");
        assertThat(location.getSource()).isEqualTo("EXIF");

        // 앱은 동의하지 않으면 false를 보낸다. 칸을 보내지 않은 것도 동의하지 않은 것이다
        MockMultipartHttpServletRequestBuilder disagree = upload(photoWithGps , "앱러" , PASSWORD);
        disagree.param("locationConsent" , "false");
        mockMvc.perform(disagree).andExpect(status().isCreated());
        Post disagreed = latestPost();
        mockMvc.perform(upload(photoWithGps , "앱러" , PASSWORD)).andExpect(status().isCreated());
        Post notSent = latestPost();

        for(Post post : List.of(disagreed , notSent)){
            assertThat(post.getPhotoTakenAt()).isNull();
            assertThat(postLocationRepository.findById(post.getId())).isEmpty();
        }
    }

    @Test
    void 확정_방식을_보내면_분석_기록에_저장된다() throws Exception{
        MockMultipartHttpServletRequestBuilder request = upload(photo , "앱러" , PASSWORD);
        request.param("confirmMode" , "USER");
        mockMvc.perform(request).andExpect(status().isCreated());

        assertThat(foodAnalysisRepository.findById(latestPost().getId()).orElseThrow().getConfirmMode())
                .isEqualTo(ConfirmMode.USER);
    }

    @Test
    void 칸_검사에_걸리면_400과_웹_폼과_같은_문구를_칸마다_주고_저장하지_않는다() throws Exception{
        long before = postRepository.count();

        // 칸이 모두 없을 때 (사진도 없음)
        DocumentContext empty = json(mockMvc.perform(upload(null , null , null)).andExpect(status().isBadRequest()));
        Map<String,Object> emptyRoot = empty.read("$");
        assertThat(emptyRoot).containsOnlyKeys("code" , "message" , "traceId" , "fieldErrors");
        assertThat((String) empty.read("$.code")).isEqualTo("INVALID_REQUEST");
        assertThat(fieldErrors(empty)).containsExactlyInAnyOrder(
                tuple("nickname" , "닉네임을 입력해 주세요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요.") ,
                tuple("image" , "사진을 골라 주세요."));

        // 길이가 넘거나 모자랄 때 (닉네임 21자, 비밀번호 3자, 메모 301자). 사진은 있다
        MockMultipartHttpServletRequestBuilder tooLongRequest = upload(photo , "가".repeat(21) , "123");
        tooLongRequest.param("memo" , "나".repeat(301));
        DocumentContext tooLong = json(mockMvc.perform(tooLongRequest).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(tooLong)).containsExactlyInAnyOrder(
                tuple("nickname" , "닉네임은 20자까지 쓸 수 있어요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요.") ,
                tuple("memo" , "메모는 300자까지 쓸 수 있어요."));

        // 빈 파일(0바이트)은 사진을 고르지 않은 것과 같다
        MockMultipartFile emptyFile = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , new byte[0]);
        DocumentContext noPhoto = json(mockMvc.perform(upload(emptyFile , "앱러" , PASSWORD)).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(noPhoto)).containsExactly(tuple("image" , "사진을 골라 주세요."));

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 사진_검사에_걸리면_400과_사진_칸의_문구이고_저장하지_않는다() throws Exception{
        long before = postRepository.count();

        // 이름과 형식은 JPEG처럼 꾸몄지만 내용은 사진이 아닌 파일 → 파일 내용 검사(매직 바이트)에서 걸린다
        MockMultipartFile fake = new MockMultipartFile("image" , "food.jpg" , "image/jpeg" ,
                "not an image".getBytes(StandardCharsets.US_ASCII));
        // 화소가 한도(5,000만)를 넘는 PNG: 8000 × 8000 = 6,400만 (머리만 있는 파일)
        MockMultipartFile tooManyPixels = new MockMultipartFile("image" , "big.png" , "image/png" ,
                TestImages.pngHeaderOnly(8000 , 8000 , 8 , 2));
        // 화소는 한도 안(4,999만)이지만 펼치면 약 2억 바이트인 투명 PNG (JM-105)
        MockMultipartFile tooBigDecoded = new MockMultipartFile("image" , "big.png" , "image/png" ,
                TestImages.pngHeaderOnly(7071 , 7071 , 8 , 6));

        // 웹의 글쓰기 화면이 사진 칸 아래에 보여 주는 것과 같은 문구 (PostImageField)
        assertThat(imageErrors(fake)).containsExactly(tuple("image" , ErrorCode.INVALID_IMAGE.getMessage()));
        assertThat(imageErrors(tooManyPixels)).containsExactly(tuple("image" , ErrorCode.IMAGE_TOO_LARGE.getMessage()));
        assertThat(imageErrors(tooBigDecoded)).containsExactly(tuple("image" , ErrorCode.IMAGE_DECODED_TOO_LARGE.getMessage()));

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 회원이_쓰는_닉네임은_400과_웹과_같은_문구이고_저장하지_않는다() throws Exception{
        memberRepository.saveAndFlush(new Member("jmapp130" , "jmapp130@example.com" , passwordEncoder.encode("jjikmuk-pass") , "앱회원"));
        long before = postRepository.count();

        // 앞뒤 빈칸이 있어도 같은 닉네임이다 (웹과 같은 MemberNicknames)
        DocumentContext result = json(mockMvc.perform(upload(photo , "  앱회원 " , PASSWORD)).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(result)).containsExactly(tuple("nickname" , MemberNicknames.MESSAGE));

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 확정_방식이나_동의_칸에_받지_않는_값이_오면_400과_정해진_문구이고_저장하지_않는다() throws Exception{
        long before = postRepository.count();

        MockMultipartHttpServletRequestBuilder request = upload(photo , "앱러" , PASSWORD);
        request.param("confirmMode" , "아무거나");
        request.param("locationConsent" , "maybe");
        DocumentContext result = json(mockMvc.perform(request).andExpect(status().isBadRequest()));

        // Spring의 기본 문구(서버 안의 클래스 이름이 든 영어 문장)는 내보내지 않는다
        assertThat(fieldErrors(result)).containsExactlyInAnyOrder(
                tuple("confirmMode" , FieldErrorResponse.BINDING_FAILURE_MESSAGE) ,
                tuple("locationConsent" , FieldErrorResponse.BINDING_FAILURE_MESSAGE));

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 칸_이름에_대괄호가_붙으면_400_INVALID_REQUEST_JSON이고_저장하지_않는다() throws Exception{
        long before = postRepository.count();

        // nickname[0]=a: Spring이 nickname을 목록처럼 다루려다 넣을 곳을 찾지 못한다 (InvalidPropertyException)
        // 웹 글쓰기는 400이다 (PageExceptionHandler, JM-107). 이 주소만 500과 ERROR(운영에서는 에러 알림 메일)였다
        MockMultipartHttpServletRequestBuilder textField = upload(photo , "앱러" , PASSWORD);
        textField.param("nickname[0]" , "a");
        // 사진 칸 이름에 붙은 것 (image[0]). 같은 예외를 이은 다른 예외(NullValueInNestedPathException)가 난다
        MockMultipartHttpServletRequestBuilder fileField = upload(null , "앱러" , PASSWORD);
        fileField.file(new MockMultipartFile("image[0]" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200)));

        for(MockMultipartHttpServletRequestBuilder request : List.of(textField , fileField)){
            mockMvc.perform(request)
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void JSON을_받지_않는다고_한_요청도_올린_글의_번호를_JSON으로_받는다() throws Exception{
        // 답의 형식을 정해 두지 않으면, Accept에 JSON이 없는 요청은 글을 저장하고 분석을 시작한 뒤에 406이 된다.
        // 그 요청을 다시 보내면 같은 글이 둘 올라간다. 오류 JSON(ApiExceptionHandler)처럼 형식을 정해 둔다
        long before = postRepository.count();
        MockMultipartHttpServletRequestBuilder request = upload(photo , "앱러" , PASSWORD);
        request.accept(MediaType.TEXT_HTML);

        ResultActions result = mockMvc.perform(request)
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));

        assertThat(((Number) json(result).read("$.id")).longValue()).isEqualTo(latestPost().getId());
        assertThat(postRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void 업로드가_아닌_본문은_415_INVALID_REQUEST_JSON이고_저장하지_않는다() throws Exception{
        long before = postRepository.count();

        // JSON으로 보낸 글 (앱은 늘 multipart로 보낸다). Controller를 찾기 전에 걸리지만 에러 화면이 아니라 오류 JSON이다
        // Accept 머리글: 이 주소가 받는 형식
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nickname\":\"앱러\",\"password\":\"1234\"}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.ACCEPT , MediaType.MULTIPART_FORM_DATA_VALUE))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        // 웹 폼처럼 보낸 것
        mockMvc.perform(post("/api/posts").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("nickname" , "앱러")
                .param("password" , PASSWORD))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(postRepository.count()).isEqualTo(before);
    }

    @Test
    void 본문이_64KB를_넘어도_다른_앱_API의_본문_한도에_걸리지_않는다() throws Exception{
        // 다른 앱 API의 본문 한도(64KB, ApiBodyLimitInterceptor)는 글 올리기에 걸지 않는다. 사진 한도(10MB)는 업로드 설정이 따로 본다
        // MockMvc의 업로드는 본문 길이를 적지 않으므로, 한도보다 1바이트 긴 본문을 따로 실어 요청의 본문 길이를 한도 넘게 만든다
        // (실제 서버로 보내 보는 것은 BrokenRequestValueTest)
        MockMultipartHttpServletRequestBuilder request = upload(photo , "앱러" , PASSWORD);
        request.content(new byte[(int) ApiBodyLimitInterceptor.MAX_BODY_BYTES + 1]);
        MvcResult result = mockMvc.perform(request).andExpect(status().isCreated()).andReturn();

        assertThat(result.getRequest().getContentLengthLong()).isGreaterThan(ApiBodyLimitInterceptor.MAX_BODY_BYTES);
    }

    // 앱이 보내는 것과 같은 글 올리기 요청: 사진(image)과 닉네임, 비밀번호. null인 칸은 보내지 않는다
    // 메모, 위치 동의, 확정 방식은 테스트마다 param()으로 더 붙인다
    private MockMultipartHttpServletRequestBuilder upload(MockMultipartFile image , String nickname , String password){
        MockMultipartHttpServletRequestBuilder request = multipart("/api/posts");
        if(image != null){
            request.file(image);
        }
        if(nickname != null){
            request.param("nickname" , nickname);
        }
        if(password != null){
            request.param("password" , password);
        }
        return request;
    }

    // 사진만 문제인 요청을 보내고 400의 칸 문구를 꺼낸다
    private List<Tuple> imageErrors(MockMultipartFile image) throws Exception{
        return fieldErrors(json(mockMvc.perform(upload(image , "앱러" , PASSWORD)).andExpect(status().isBadRequest())));
    }

    // 가장 최근에 저장된 글 (번호가 가장 큰 글)
    private Post latestPost(){
        return postRepository.findAll(Sort.by(Sort.Direction.DESC , "id")).get(0);
    }

    private DocumentContext json(ResultActions result) throws Exception{
        return JsonPath.parse(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // 칸 문구들을 (칸 이름, 문구) 짝으로
    private List<Tuple> fieldErrors(DocumentContext page){
        List<Map<String,String>> errors = page.read("$.fieldErrors");
        return errors.stream().map(error -> tuple(error.get("field") , error.get("message"))).toList();
    }
}
