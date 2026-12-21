package backend.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpServer;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

// S3에서 사진 꺼내기: 없는 사진과 고장을 가르는지 (JM-101)
// 진짜 S3 대신, 정해 둔 답을 주는 작은 HTTP 서버(JDK의 HttpServer)를 내 PC에 띄우고 진짜 S3Client를 거기에 연결한다.
// → S3의 XML 오류 답이 SDK의 어떤 예외가 되는지까지 실제와 같은 길로 본다 (Mockito로 예외를 지어내지 않는다)
class S3ImageStorageTest {

    private static final String KEY = "00000000-0000-0000-0000-000000000000.jpg";
    private static final String USER = "User: arn:aws:sts::000000000000:assumed-role/test-role/i-0 ";

    private HttpServer server;
    private S3ImageStorage storage;

    // 가짜 S3가 줄 답
    private int status;
    private String contentType;
    private byte[] body;
    // 가짜 S3가 마지막으로 받은 주소
    private String requestedPath;

    @BeforeEach
    void 가짜_S3를_띄운다() throws IOException{
        // 포트 0: 비어 있는 포트를 알아서 고른다
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress() , 0) , 0);
        server.createContext("/" , exchange -> {
            requestedPath = exchange.getRequestURI().getPath();
            exchange.getResponseHeaders().add("Content-Type" , contentType);
            exchange.getResponseHeaders().add("x-amz-request-id" , "TESTREQUEST");
            exchange.sendResponseHeaders(status , body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        S3Client s3 = S3Client.builder()
                .region(Region.AP_NORTHEAST_2)
                .endpointOverride(URI.create("http://127.0.0.1:" + server.getAddress().getPort()))
                // 버킷 이름을 주소 앞(버킷.호스트)이 아니라 경로(/버킷/파일)에 넣는다: 127.0.0.1에는 앞에 이름을 붙일 수 없다
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test" , "test")))
                .build();
        storage = new S3ImageStorage(s3 , "test-bucket");
    }

    @AfterEach
    void 가짜_S3를_끈다(){
        storage.destroy();
        server.stop(0);
    }

    @Test
    void 있는_사진은_내용을_꺼낸다(){
        status = 200;
        contentType = "image/jpeg";
        body = new byte[] {1, 2, 3};

        assertThat(storage.load(KEY)).hasValueSatisfying(bytes -> assertThat(bytes).containsExactly(1 , 2 , 3));
        assertThat(requestedPath).isEqualTo("/test-bucket/images/" + KEY);
    }

    // 역할에 목록 권한이 있을 때 S3의 답
    @Test
    void 없는_사진에_404가_오면_비어_있다(){
        answerError(404 , "NoSuchKey" , "The specified key does not exist.");

        assertThat(storage.load(KEY)).isEmpty();
    }

    // 역할에 목록 권한이 없을 때 S3의 답. 막힌 권한으로 목록을 적어 주거나, 까닭 없이 "Access Denied"만 준다
    @ParameterizedTest
    @ValueSource(strings = {
            USER + "is not authorized to perform: s3:ListBucket on resource: \"arn:aws:s3:::test-bucket\""
                    + " because no identity-based policy allows the s3:ListBucket action",
            "Access Denied"})
    void 없는_사진에_403이_와도_비어_있다(String message){
        answerError(403 , "AccessDenied" , message);

        assertThat(storage.load(KEY)).isEmpty();
    }

    // 읽기 권한이나 암호화 키가 막힌 것은 고장이다: 없는 사진으로 숨기지 않고 던져서 에러 경보가 울리게 한다
    @ParameterizedTest
    @ValueSource(strings = {
            USER + "is not authorized to perform: s3:GetObject on resource: \"arn:aws:s3:::test-bucket/images/" + KEY + "\""
                    + " because no identity-based policy allows the s3:GetObject action",
            USER + "is not authorized to perform: s3:GetObject on resource: \"arn:aws:s3:::test-bucket/images/" + KEY + "\""
                    + " with an explicit deny in a resource-based policy",
            USER + "is not authorized to perform: kms:Decrypt on the resource associated with this ciphertext"
                    + " because no identity-based policy allows the kms:Decrypt action",
            "The ciphertext refers to a customer master key that does not exist, does not exist in this region,"
                    + " or you are not allowed to access."})
    void 읽기나_암호화_키가_막힌_403은_던진다(String message){
        answerError(403 , "AccessDenied" , message);

        assertThatThrownBy(() -> storage.load(KEY)).isInstanceOfSatisfying(S3Exception.class ,
                e -> assertThat(e.statusCode()).isEqualTo(403));
    }

    // 403이지만 권한 문제가 아닌 것 (서버 시계가 15분 넘게 어긋남)
    @Test
    void AccessDenied가_아닌_403은_던진다(){
        answerError(403 , "RequestTimeTooSkewed" , "The difference between the request time and the current time is too large.");

        assertThatThrownBy(() -> storage.load(KEY)).isInstanceOf(S3Exception.class);
    }

    // S3의 오류 답은 XML이다
    private void answerError(int status , String code , String message){
        this.status = status;
        this.contentType = "application/xml";
        this.body = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>" + code + "</Code><Message>"
                + message.replace("\"" , "&quot;") + "</Message><RequestId>TESTREQUEST</RequestId></Error>")
                .getBytes(StandardCharsets.UTF_8);
    }
}
