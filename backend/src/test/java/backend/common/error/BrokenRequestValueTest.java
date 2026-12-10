package backend.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberTokens;
import backend.userevent.model.vo.Requester;

// 실제 Tomcat을 띄워 잘못된 요청 값을 보내고, 500이 아니라 400번대로 답하는지와 ERROR 로그가 없는지 검사한다 (JM-107)
// 운영에서는 ERROR 로그 한 줄이 운영자에게 에러 알림 메일로 간다. 누가 주소 하나를 잘못 보냈다고 메일이 가면 안 된다.
//
// MockMvc가 아니라 실제 서버를 쓰는 이유: MockMvc는 Tomcat의 값 읽기(%zz 같은 퍼센트 인코딩 풀기)와 JSP 엔진을 거치지 않아서 이 경우들이 재현되지 않는다.
// webEnvironment = RANDOM_PORT: 실제 Tomcat을 빈 포트로 띄운다. 포트 번호는 local.server.port로 받는다.
// 요청은 소켓에 요청 줄을 직접 써서 보낸다. Java의 URI와 HttpClient는 %zz처럼 깨진 주소를 보내기 전에 거절하기 때문이다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.admin.token=" + BrokenRequestValueTest.TOKEN)
class BrokenRequestValueTest {

    static final String TOKEN = "test-admin-token";

    // 업로드 본문의 경계 표시 (본문 안의 파일 내용에 나오지 않는 글자)
    private static final String BOUNDARY = "jjikmukBoundary130";
    private static final String MULTIPART = "multipart/form-data; boundary=" + BOUNDARY;

    @Value("${local.server.port}")
    private int port;

    // 회원의 글쓰기 화면을 그려 보는 테스트가 회원을 만들고 로그인한다 (JM-138)
    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 이 테스트가 만든 회원 (없으면 null)
    private Long memberId;

    // 테스트하는 동안 앱의 로그를 모아 두는 곳 (logback의 ListAppender: 로그 한 줄을 목록에 하나씩 쌓는다)
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);

    @BeforeEach
    void collectLogs(){
        logs.start();
        root.addAppender(logs);
    }

    @AfterEach
    void stopCollecting(){
        root.detachAppender(logs);
        logs.stop();
    }

    // 실제 서버가 받은 요청은 테스트와 다른 트랜잭션이라 되돌릴 수 없다. 만든 회원과 로그인 기록은 여기서 지운다 (MealScreensTest와 같다)
    @AfterEach
    void deleteMember(){
        if(memberId != null){
            jdbcTemplate.update("delete from member_logins where member_id = ?" , memberId);
            jdbcTemplate.update("delete from user_events where member_id = ?" , memberId);
            jdbcTemplate.update("delete from members where id = ?" , memberId);
        }
    }

    @Test
    void 글자가_깨진_쪽_번호는_400_에러_화면이고_ERROR가_없다() throws IOException{
        Response response = get("/?page=%zz" , "text/html");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains(ErrorCode.INVALID_REQUEST.getMessage());
        assertThat(errors()).isEmpty();
        // WARN 한 줄은 남기되, 보낸 값(%zz)은 적지 않는다
        assertThat(warnings()).contains("Invalid request parameter: status=400")
                .noneMatch(message -> message.contains("%zz"));
    }

    @Test
    void UTF_8로_풀리지_않는_값과_이름이_깨진_값도_400이다() throws IOException{
        // %ED%95: 한글 한 글자(3바이트)의 앞 2바이트만 있다
        assertThat(get("/feedback?page=%ED%95" , "text/html").status()).isEqualTo(400);
        // 읽는 값(page)이 아닌 다른 값이 깨져도 Tomcat은 값을 읽을 때 한꺼번에 실패한다
        assertThat(get("/?utm_source=%zz" , "text/html").status()).isEqualTo(400);
        assertThat(get("/?%zz=1" , "text/html").status()).isEqualTo(400);
        assertThat(errors()).isEmpty();
    }

    @Test
    void form으로_보낸_깨진_값도_400이다() throws IOException{
        Response response = postForm("/feedback" , "nickname=a&password=1234&title=t&content=%zz".getBytes(StandardCharsets.US_ASCII));

        assertThat(response.status()).isEqualTo(400);
        assertThat(errors()).isEmpty();
    }

    @Test
    void 값이_1000개를_넘으면_400이다() throws IOException{
        // Tomcat은 요청 하나의 값을 1,000개까지만 받는다 (maxParameterCount)
        String query = String.join("&" , Collections.nCopies(1001 , "a=1"));

        assertThat(get("/?" + query , "text/html").status()).isEqualTo(400);
        assertThat(errors()).isEmpty();
    }

    @Test
    void form이_2MB를_넘으면_413_에러_화면이고_ERROR가_없다() throws IOException{
        // Tomcat이 form을 읽는 한도는 2MB (Spring Boot 기본값 server.tomcat.max-http-form-post-size)
        // 주의: send()가 Connection: close를 보내고 서버가 넘친 본문을 끝까지 받아 주므로(max-swallow-size 20MB) 연결이 깨끗하게 닫힌다.
        // 연결을 이어 쓰자고(keep-alive) 보내면 Tomcat이 413 뒤에 남은 본문을 읽지 않고 끊어, 응답을 읽다 "Connection reset"이 날 수 있다
        byte[] body = ("content=" + "a".repeat(2 * 1024 * 1024 + 100)).getBytes(StandardCharsets.US_ASCII);

        Response response = postForm("/feedback" , body);

        assertThat(response.status()).isEqualTo(413);
        assertThat(response.body()).contains(ErrorCode.INVALID_REQUEST.getMessage());
        assertThat(errors()).isEmpty();
    }

    @Test
    void 아주_큰_쪽_번호는_마지막_쪽을_보여준다() throws IOException{
        // 전에는 건너뛸 글 수가 int를 넘어 500이었다
        assertThat(get("/?page=2147483647" , "text/html").status()).isEqualTo(200);
        assertThat(get("/feedback?page=2147483647" , "text/html").status()).isEqualTo(200);
        assertThat(errors()).isEmpty();
    }

    @Test
    void 주소에_jsp_precompile이_있어도_화면을_그대로_그린다() throws IOException{
        // 전에는 값이 있으면 JSP 엔진의 예외(500, ERROR 2줄), 값이 없으면 빈 화면이었다 (application.properties의 jspPrecompilationQueryParameter)
        Response withValue = get("/terms?jsp_precompile=abc" , "text/html");
        Response flagOnly = get("/terms?jsp_precompile" , "text/html");

        assertThat(withValue.status()).isEqualTo(200);
        assertThat(withValue.body()).contains("이용약관");
        assertThat(flagOnly.status()).isEqualTo(200);
        assertThat(flagOnly.body()).contains("이용약관");
        assertThat(errors()).isEmpty();
    }

    @Test
    void JSON을_받지_않는다고_한_요청에도_API_오류는_JSON이다() throws IOException{
        // Accept: text/html만 보낸다 (*/* 없음). 전에는 오류 JSON을 쓰지 못해 500과 ERROR였다
        Response noToken = get("/api/admin/stats" , "text/html");
        Response noPost = get("/api/posts/999999999/analysis" , "text/html");

        assertThat(noToken.status()).isEqualTo(401);
        assertThat(noToken.headers()).containsIgnoringCase("Content-Type: application/json");
        assertThat(noToken.body()).contains("ADMIN_UNAUTHORIZED");
        // 분석 기록이 없는 글 번호: 404 (코드 NOT_FOUND)
        assertThat(noPost.status()).isEqualTo(404);
        assertThat(noPost.headers()).containsIgnoringCase("Content-Type: application/json");
        assertThat(noPost.body()).contains("\"code\":\"NOT_FOUND\"");
        assertThat(errors()).isEmpty();
    }

    @Test
    void API에_보낸_깨진_값도_400_JSON이다() throws IOException{
        Response response = send("GET /api/admin/stats?days=%zz HTTP/1.1" , "application/json" , null , null ,
                "X-Admin-Token: " + TOKEN);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains("INVALID_REQUEST");
        assertThat(errors()).isEmpty();
    }

    @Test
    void PUT_PATCH_DELETE로_보낸_깨진_form도_ERROR가_없다() throws IOException{
        // 전에는 Spring의 FormContentFilter가 이 본문을 읽다가 예외를 냈고, Spring MVC보다 앞이라 500과 ERROR였다
        // (application.properties의 spring.mvc.formcontent.filter.enabled=false). 이런 방식을 받는 화면이 없으므로 405
        byte[] body = "a=%zz".getBytes(StandardCharsets.US_ASCII);

        assertThat(send("PUT / HTTP/1.1" , "text/html" , "application/x-www-form-urlencoded" , body).status()).isEqualTo(405);
        assertThat(send("PATCH /feedback HTTP/1.1" , "text/html" , "application/x-www-form-urlencoded" , body).status())
                .isEqualTo(405);
        assertThat(send("DELETE /feedback HTTP/1.1" , "text/html" , "application/x-www-form-urlencoded" , body).status())
                .isEqualTo(405);
        assertThat(errors()).isEmpty();
    }

    @Test
    void PUT_DELETE_PATCH로_웹_주소를_부르면_찍먹의_에러_화면이고_상태도_맞다() throws IOException{
        // 전에는 JSP가 GET, POST, HEAD가 아닌 요청을 그리지 않고 405를 보내, Spring Boot의 기본 오류 화면(Whitelabel, Accept가 text/html일 때)이나
        // 기본 JSON(Accept가 */*일 때)이 나왔다. 없는 주소의 404도 405로 바뀌었다 (JM-138)
        for(String method : List.of("PUT" , "DELETE" , "PATCH")){
            for(String accept : List.of("text/html" , "*/*")){
                Response wrongMethod = send(method + " /notice HTTP/1.1" , accept , null , null);
                Response noPage = send(method + " /no-such-page HTTP/1.1" , accept , null , null);

                assertThat(wrongMethod.status()).isEqualTo(405);
                assertThat(wrongMethod.headers()).containsIgnoringCase("Content-Type: text/html");
                assertThat(wrongMethod.body()).contains("문제가 생겼어요 - 찍먹")
                        .contains(ErrorCode.METHOD_NOT_ALLOWED.getMessage())
                        // 요청 번호도 그대로 나온다 (로그의 traceId)
                        .contains("문의할 때 이 번호를 알려 주세요")
                        .doesNotContain("Whitelabel");
                assertThat(noPage.status()).isEqualTo(404);
                assertThat(noPage.body()).contains(ErrorCode.NOT_FOUND.getMessage());
            }
        }
        // OPTIONS도 JSP가 그리지 않는 방식이다. 전에는 없는 주소에 404와 빈 본문이었다
        Response options = send("OPTIONS /no-such-page HTTP/1.1" , "text/html" , null , null);
        assertThat(options.status()).isEqualTo(404);
        assertThat(options.body()).contains(ErrorCode.NOT_FOUND.getMessage());
        assertThat(errors()).isEmpty();
    }

    @Test
    void 웹_글쓰기에_손으로_만든_값을_보내면_그_칸_아래에_한국어_문구가_나온다() throws IOException{
        // 화면의 단추와 칸으로는 보낼 수 없는 값 (JM-138). 전에는 확정 방식 칸 아래에 Spring의 영어 문장(서버 안의 클래스 이름과 보낸 값)이 나오고,
        // 동의 칸은 문구 자리가 없어 아무 말 없이 글쓰기 화면이 다시 나왔다. 검사에 걸려 사진을 읽기 전이라 아무것도 저장하지 않는다
        Response mode = send("POST /posts HTTP/1.1" , "text/html" , MULTIPART , multipartBody(guestFields("confirmMode" , "user") , new byte[10]));
        Response consent = send("POST /posts HTTP/1.1" , "text/html" , MULTIPART ,
                multipartBody(guestFields("locationConsent" , "maybe") , new byte[10]));

        // form:errors가 그리는 문구: <p id="칸이름.errors" class="error">문구</p>
        assertThat(mode.status()).isEqualTo(200);
        assertThat(mode.body()).contains("id=\"confirmMode.errors\" class=\"error\">" + FieldErrorResponse.BINDING_FAILURE_MESSAGE)
                .doesNotContain("Failed to convert")
                .doesNotContain("backend.analysis");
        assertThat(consent.status()).isEqualTo(200);
        assertThat(consent.body()).contains("id=\"locationConsent.errors\" class=\"error\">" + FieldErrorResponse.BINDING_FAILURE_MESSAGE)
                .doesNotContain("Failed to convert");
        assertThat(errors()).isEmpty();
    }

    @Test
    void 회원의_글쓰기에_모르는_공개_범위를_보내면_공개_범위_칸_아래에_한국어_문구가_나온다() throws IOException{
        // 공개 범위 칸은 회원의 글쓰기 화면에만 있다 (JM-115). 전에는 그 칸에 문구 자리가 없어 아무 말 없이 글쓰기 화면이 다시 나왔다 (JM-138)
        Member member = memberRepository.saveAndFlush(new Member("jm138vis" , "jm138vis@example.com" ,
                passwordEncoder.encode("jjikmuk-1234") , "공개범위"));
        memberId = member.getId();
        // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
        String login = loginService.start(memberId , false , new Requester("198.51.100.64" , "JmTest/1.0"));
        // 회원의 form은 우리 화면에서 보낸 것만 받는다 (MemberFormToken): 쿠키 jm_form과 같은 값을 _csrf 칸에 싣는다 (화면이 하는 대로)
        String formToken = MemberTokens.newToken();
        Map<String,String> fields = new LinkedHashMap<>();
        fields.put("_csrf" , formToken);
        fields.put("visibility" , "SECRET");

        Response page = send("POST /posts HTTP/1.1" , "text/html" , MULTIPART , multipartBody(fields , new byte[10]) ,
                "Cookie: jm_login=" + login + "; jm_form=" + formToken);

        assertThat(page.status()).isEqualTo(200);
        assertThat(page.body()).contains("id=\"visibility.errors\" class=\"error\">" + FieldErrorResponse.BINDING_FAILURE_MESSAGE)
                .doesNotContain("Failed to convert");
        assertThat(errors()).isEmpty();
    }

    // 비회원 글쓰기의 칸들 (닉네임, 비밀번호)에 손으로 만든 칸 하나를 더한다
    private static Map<String,String> guestFields(String name , String value){
        Map<String,String> fields = new LinkedHashMap<>();
        fields.put("nickname" , "jm138");
        fields.put("password" , "1234");
        fields.put(name , value);
        return fields;
    }

    @Test
    void 모양이_잘못된_업로드는_400이다() throws IOException{
        // 경계 표시(boundary)가 없는 업로드: 업로드 본문은 Controller를 찾기 전에 읽어서 어느 POST 주소든 같다. 전에는 500과 ERROR였다
        Response noBoundary = send("POST /posts HTTP/1.1" , "text/html" , "multipart/form-data" ,
                "x".getBytes(StandardCharsets.US_ASCII));
        // 마지막 경계 없이 끝난 본문
        Response cutShort = send("POST /feedback HTTP/1.1" , "text/html" , "multipart/form-data; boundary=zzz" ,
                "--zzz\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nvalue".getBytes(StandardCharsets.US_ASCII));

        // Tomcat은 받았지만 Spring이 칸의 머리말(Content-Disposition)을 읽지 못하는 업로드
        Response badHeader = send("POST /feedback HTTP/1.1" , "text/html" , "multipart/form-data; boundary=z" ,
                "--z\r\nContent-Disposition: form-data; name=\"a\"; x\r\n\r\nv\r\n--z--\r\n".getBytes(StandardCharsets.US_ASCII));

        assertThat(noBoundary.status()).isEqualTo(400);
        assertThat(noBoundary.body()).contains(ErrorCode.INVALID_REQUEST.getMessage());
        assertThat(cutShort.status()).isEqualTo(400);
        assertThat(badHeader.status()).isEqualTo(400);
        assertThat(errors()).isEmpty();
    }

    @Test
    void 앱의_글_올리기에_10MB가_넘는_사진은_413_오류_JSON이고_ERROR가_없다() throws IOException{
        // 사진 한도(spring.servlet.multipart.max-file-size=10MB)보다 1바이트 큰 파일. Controller를 찾기 전에 업로드 설정이 거절한다
        // 전에는 앱 API 주소로 와도 에러 화면(HTML)이었다 (JM-130)
        byte[] body = multipartBody(Map.of() , new byte[10 * 1024 * 1024 + 1]);

        Response response = send("POST /api/posts HTTP/1.1" , "application/json" , MULTIPART , body);

        assertThat(response.status()).isEqualTo(413);
        assertThat(response.headers()).containsIgnoringCase("Content-Type: application/json");
        assertThat(response.body()).contains("\"code\":\"FILE_TOO_LARGE\"")
                .contains(ErrorCode.FILE_TOO_LARGE.getMessage());
        assertThat(errors()).isEmpty();
    }

    @Test
    void 앱의_글_올리기에서_칸_이름에_대괄호가_붙어도_400_오류_JSON이고_ERROR가_없다() throws IOException{
        // 웹 form의 title[0]=a와 같은 경우 (아래 form_칸_이름에_대괄호나_점이_붙어도_400이다). 전에는 이 주소만 500과 ERROR였다
        byte[] body = multipartBody(Map.of("nickname[0]" , "a") , new byte[10]);

        Response response = send("POST /api/posts HTTP/1.1" , "application/json" , MULTIPART , body);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.headers()).containsIgnoringCase("Content-Type: application/json");
        assertThat(response.body()).contains("\"code\":\"INVALID_REQUEST\"");
        assertThat(errors()).isEmpty();
    }

    @Test
    void 주소에_세미콜론_값이나_퍼센트_글자가_있어도_앱_API의_오류는_JSON이다() throws IOException{
        // Spring은 /api;x=1/posts와 /%61pi/posts(%61은 a)를 /api/posts로 읽어 같은 Controller와 횟수 제한으로 보낸다.
        // Controller를 찾기 전에 난 오류(여기서는 10MB가 넘는 사진의 413)도 같은 주소로 보고 오류 JSON으로 답해야 한다
        byte[] body = multipartBody(Map.of() , new byte[10 * 1024 * 1024 + 1]);

        for(String path : List.of("/api;x=1/posts" , "/%61pi/posts")){
            Response response = send("POST " + path + " HTTP/1.1" , "application/json" , MULTIPART , body);

            assertThat(response.status()).isEqualTo(413);
            assertThat(response.headers()).containsIgnoringCase("Content-Type: application/json");
            assertThat(response.body()).contains("\"code\":\"FILE_TOO_LARGE\"");
        }
        assertThat(errors()).isEmpty();
    }

    @Test
    void 앱_API_주소로_온_모양이_잘못된_업로드는_400_오류_JSON이다() throws IOException{
        // 경계 표시(boundary)가 없는 업로드
        Response noBoundary = send("POST /api/posts HTTP/1.1" , "application/json" , "multipart/form-data" ,
                "x".getBytes(StandardCharsets.US_ASCII));
        // 마지막 경계 없이 끝난 본문
        Response cutShort = send("POST /api/posts HTTP/1.1" , "application/json" , MULTIPART ,
                ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nvalue").getBytes(StandardCharsets.US_ASCII));

        for(Response response : List.of(noBoundary , cutShort)){
            assertThat(response.status()).isEqualTo(400);
            assertThat(response.headers()).containsIgnoringCase("Content-Type: application/json");
            assertThat(response.body()).contains("\"code\":\"INVALID_REQUEST\"");
        }
        assertThat(errors()).isEmpty();
    }

    @Test
    void 앱의_글_올리기는_64KB가_넘어도_칸_검사로_가고_한글_칸은_UTF_8로_읽는다() throws IOException{
        // 70,000바이트 파일과 한글 닉네임 20자, 비밀번호 칸은 없음 → 칸 검사에 걸려 400 (사진을 읽기 전이라 아무것도 저장하지 않는다)
        // 다른 앱 API처럼 본문 한도(64KB)가 걸렸다면 413이다
        // 닉네임 20자는 UTF-8로 읽으면 한도 안이고, 다른 글자 규칙(ISO-8859-1)으로 읽으면 60자라서 닉네임 문구도 나온다
        Map<String,String> fields = new LinkedHashMap<>();
        fields.put("nickname" , "가".repeat(20));
        byte[] body = multipartBody(fields , new byte[70_000]);

        Response response = send("POST /api/posts HTTP/1.1" , "application/json" , MULTIPART , body);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.headers()).containsIgnoringCase("Content-Type: application/json");
        assertThat(response.body()).contains("\"fieldErrors\":[{\"field\":\"password\",\"message\":\"비밀번호는 4~20자로 입력해 주세요.\"}]");
        assertThat(errors()).isEmpty();
    }

    @Test
    void form_칸_이름에_대괄호나_점이_붙어도_400이다() throws IOException{
        // title[0]=a: Spring이 title을 목록처럼 다루려다 넣을 곳을 찾지 못한다. 전에는 500과 ERROR였다
        Response response = postForm("/feedback" ,
                "title[0]=a&content=b&nickname=c&password=1234".getBytes(StandardCharsets.US_ASCII));

        assertThat(response.status()).isEqualTo(400);
        assertThat(errors()).isEmpty();
    }

    @Test
    void 비밀번호_칸이_없는_form은_입력_화면으로_돌려보낸다() throws IOException{
        // 전에는 @Size가 칸이 없는 값(null)을 통과시켜, 비밀번호 없이 저장하다 DB 오류(500, ERROR)가 났다
        Response response = postForm("/feedback" , "title=a&content=b&nickname=c".getBytes(StandardCharsets.US_ASCII));

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("비밀번호는 4~20자로 입력해 주세요.");
        assertThat(errors()).isEmpty();
    }

    // 요청을 처리한 Tomcat 스레드(이름에 -exec-가 들어간다)가 남긴 로그 중 ERROR, WARN
    private List<String> errors(){
        return messagesAt(Level.ERROR);
    }

    private List<String> warnings(){
        return messagesAt(Level.WARN);
    }

    private List<String> messagesAt(Level level){
        List<ILoggingEvent> events;
        // ListAppender는 로그를 쌓을 때 자기 자신을 잠근다. 같은 잠금 안에서 복사해야 다른 스레드가 쌓은 줄이 빠짐없이 보인다
        synchronized(logs){
            events = new ArrayList<>(logs.list);
        }
        return events.stream()
                .filter(event -> event.getThreadName().contains("-exec-"))
                .filter(event -> event.getLevel() == level)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private Response get(String pathAndQuery , String accept) throws IOException{
        return send("GET " + pathAndQuery + " HTTP/1.1" , accept , null , null);
    }

    // 앱의 글 올리기 본문 (multipart): 글자 칸들과 사진 칸(image) 하나
    // 앱(Flutter의 http 패키지)처럼, 글자 칸에는 글자 형식과 UTF-8을 적는다
    private byte[] multipartBody(Map<String,String> fields , byte[] image){
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        fields.forEach((name , value) -> out.writeBytes(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n\r\n"
                + value + "\r\n").getBytes(StandardCharsets.UTF_8)));
        out.writeBytes(("--" + BOUNDARY + "\r\n"
                + "Content-Disposition: form-data; name=\"image\"; filename=\"food.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(image);
        out.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    private Response postForm(String path , byte[] body) throws IOException{
        return send("POST " + path + " HTTP/1.1" , "text/html" , "application/x-www-form-urlencoded" , body);
    }

    // 요청 줄과 머리를 소켓에 그대로 쓰고, 서버가 연결을 닫을 때까지(Connection: close) 응답을 읽는다.
    // 서버는 요청 처리를 다 마친 뒤에 연결을 닫으므로, 응답을 다 읽은 때에는 그 요청의 로그도 다 남아 있다
    private Response send(String requestLine , String accept , String contentType , byte[] body , String... headers)
            throws IOException{
        try(Socket socket = new Socket("localhost" , port)){
            socket.setSoTimeout(30_000);
            StringBuilder head = new StringBuilder()
                    .append(requestLine).append("\r\n")
                    .append("Host: localhost\r\n")
                    .append("User-Agent: jjikmuk-check-bot/1.0\r\n")
                    .append("Accept: ").append(accept).append("\r\n");
            for(String header : headers){
                head.append(header).append("\r\n");
            }
            if(body != null){
                head.append("Content-Type: ").append(contentType).append("\r\n")
                        .append("Content-Length: ").append(body.length).append("\r\n");
            }
            head.append("Connection: close\r\n\r\n");

            OutputStream out = socket.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.US_ASCII));
            if(body != null){
                out.write(body);
            }
            out.flush();

            byte[] raw = socket.getInputStream().readAllBytes();
            // 머리와 본문 사이의 빈 줄
            int headEnd = indexOf(raw , "\r\n\r\n".getBytes(StandardCharsets.US_ASCII) , 0);
            String headText = new String(raw , 0 , headEnd , StandardCharsets.UTF_8);
            byte[] bodyBytes = Arrays.copyOfRange(raw , headEnd + 4 , raw.length);
            if(headText.toLowerCase().contains("transfer-encoding: chunked")){
                bodyBytes = unchunk(bodyBytes);
            }
            // 첫 줄: "HTTP/1.1 400 " → 10번째 글자부터 3자리가 상태
            int status = Integer.parseInt(headText.substring(9 , 12));
            return new Response(status , headText , new String(bodyBytes , StandardCharsets.UTF_8));
        }
    }

    // 나눠 보낸 본문(Transfer-Encoding: chunked)을 이어 붙인다. 조각마다 "16진수 길이 줄, 내용, 빈 줄"이고 길이가 0인 조각이 끝이다 (JM-138)
    // 글쓰기 화면처럼 8KB가 넘는 화면은 조각이 둘 이상이다. 이어 붙이지 않으면 나뉜 자리에 길이 줄이 끼어,
    // 찾는 문구가 그 자리에 걸치면 없다고 나오고 한글 한 글자가 나뉘어 깨질 수도 있다 (그래서 글자로 바꾸기 전에 바이트로 잇는다)
    private static byte[] unchunk(byte[] body){
        byte[] lineEnd = "\r\n".getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int at = 0;
        while(at < body.length){
            int sizeEnd = indexOf(body , lineEnd , at);
            // 길이 뒤에 ";이름=값"이 붙을 수 있다 (조각 확장). 앞의 16진수만 읽는다
            String sizeText = new String(body , at , sizeEnd - at , StandardCharsets.US_ASCII).split(";")[0].trim();
            int size = Integer.parseInt(sizeText , 16);
            if(size == 0){
                break;
            }
            out.write(body , sizeEnd + 2 , size);
            // 내용 뒤의 줄바꿈(\r\n)까지 건너뛴다
            at = sizeEnd + 2 + size + 2;
        }
        return out.toByteArray();
    }

    // bytes 안에서 from 자리부터 찾는 바이트 줄(target)이 처음 나오는 자리. 없으면 테스트가 잘못된 응답을 받은 것이라 실패시킨다
    private static int indexOf(byte[] bytes , byte[] target , int from){
        for(int i = from; i <= bytes.length - target.length; i++){
            if(Arrays.equals(bytes , i , i + target.length , target , 0 , target.length)){
                return i;
            }
        }
        throw new IllegalStateException("응답에서 찾지 못함: " + new String(target , StandardCharsets.US_ASCII).replace("\r\n" , "\\r\\n"));
    }

    private record Response(int status , String headers , String body) {
    }
}
