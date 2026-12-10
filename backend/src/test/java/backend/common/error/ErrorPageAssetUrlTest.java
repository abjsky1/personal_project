package backend.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

// 에러 화면도 운영처럼 지문 붙은 CSS와 그림 주소를 부르는지, 실제 Tomcat과 JSP로 그려서 본다 (JM-139, 찾은 문제 2026-12-10-error-page-plain-css-url)
// 운영의 지문 설정(application-prod.properties의 두 줄)을 이 테스트에서만 켠다.
// MockMvc는 JSP를 그리지 않아서 실제 서버를 빈 포트로 띄운다 (BrokenRequestValueTest와 같다)
// 전에는 Spring이 요청을 맡을 곳을 고르기 전에 난 오류(받지 않는 방식의 405, 업로드 본문의 오류)의 화면이 지문 없는 /css/app.css를 불렀다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT , properties = {
        "spring.web.resources.chain.strategy.content.enabled=true",
        "spring.web.resources.chain.strategy.content.paths=/**"})
class ErrorPageAssetUrlTest {

    // 화면이 부르는 CSS와 그림의 주소 (href나 src의 값 가운데 /css/, /brand/로 시작하는 것)
    private static final Pattern ASSET = Pattern.compile("(?:href|src)=\"(/(?:css|brand)/[^\"]+)\"");

    // 파일 이름 끝의 지문: - 뒤의 32글자 (0 ~ 9, a ~ f)와 확장자
    private static final Pattern FINGERPRINT = Pattern.compile("-[0-9a-f]{32}\\.[a-z0-9]+$");

    // 찍먹의 에러 화면인지 (common/error.jsp의 제목)
    private static final String ERROR_PAGE_TITLE = "문제가 생겼어요 - 찍먹";

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void 받지_않는_방식의_405_화면도_보통_화면과_같은_지문_주소를_부른다() throws Exception{
        List<String> normal = assetsOf(send("GET" , "/notice" , null , null));
        assertThat(normal).isNotEmpty().allMatch(url -> FINGERPRINT.matcher(url).find());

        for(String method : List.of("POST" , "PUT" , "DELETE" , "PATCH")){
            HttpResponse<String> response = send(method , "/notice" , "" , "application/x-www-form-urlencoded");
            assertThat(response.statusCode()).as(method).isEqualTo(405);
            assertThat(response.body()).as(method).contains(ERROR_PAGE_TITLE);
            // 보통 화면이 부르는 CSS 주소(지문 붙은 것)를 에러 화면도 그대로 부른다
            assertThat(assetsOf(response)).as(method).isNotEmpty()
                    .allMatch(url -> FINGERPRINT.matcher(url).find())
                    .contains(cssOf(normal));
        }
    }

    @Test
    void 업로드_본문이_깨진_400_화면도_지문_주소를_부른다() throws Exception{
        // 끝 표시(--x--)가 없는 업로드 본문: Controller를 고르기 전에 본문을 읽다가 실패한다
        HttpResponse<String> response = send("POST" , "/posts" ,
                "--x\r\nContent-Disposition: form-data; name=\"nickname\"\r\n\r\nabc" , "multipart/form-data; boundary=x");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains(ERROR_PAGE_TITLE);
        assertThat(assetsOf(response)).isNotEmpty().allMatch(url -> FINGERPRINT.matcher(url).find());
    }

    @Test
    void 없는_주소의_404_화면은_전처럼_지문_주소를_부른다() throws Exception{
        HttpResponse<String> response = send("GET" , "/no-such-page" , null , null);

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(assetsOf(response)).isNotEmpty().allMatch(url -> FINGERPRINT.matcher(url).find());
    }

    private HttpResponse<String> send(String method , String path , String body , String contentType)
            throws IOException, InterruptedException{
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept" , "text/html")
                .method(method , body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if(contentType != null){
            request.header("Content-Type" , contentType);
        }
        return client.send(request.build() , HttpResponse.BodyHandlers.ofString());
    }

    private List<String> assetsOf(HttpResponse<String> response){
        List<String> urls = new ArrayList<>();
        Matcher matcher = ASSET.matcher(response.body());
        while(matcher.find()){
            urls.add(matcher.group(1));
        }
        return urls;
    }

    private String cssOf(List<String> urls){
        return urls.stream().filter(url -> url.startsWith("/css/app")).findFirst().orElseThrow();
    }
}
