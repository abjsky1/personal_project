package backend.analysis.service;

import java.io.IOException;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.web.client.RestClient;

// Gemini API를 부를 때 쓰는 RestClient를 등록한다.
// 시간 제한을 꼭 정한다. 기본값은 제한이 없어서, 응답이 안 오면 분석 일꾼이 계속 기다리며 멈춰 있게 된다.
@Configuration
public class GeminiConfig {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    // 모델 비교에서 5초를 넘은 적이 없어서 30초면 충분하다. (docs/ai-model-comparison.md)
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    // RestClient: 다른 서버에 HTTP 요청을 보내는 도구. WebClient와 쓰는 모양이 거의 같은데, 라이브러리를 더 넣지 않아도 된다.
    @Bean
    public RestClient geminiRestClient(){
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);

        return RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com/v1beta")
                .requestFactory(requestFactory)
                .build();
    }

    // 사진을 보내는 중에 연결이 끊긴 것인지 본다 (JM-148)
    // 이 RestClient는 요청 본문(JSON)을 만들면서 바로 보낸다. 그래서 보내다 끊기면 RestClientException이 아니라
    // "JSON을 쓰지 못했다"(HttpMessageNotWritableException)로 오고, 그 원인을 따라가면 IOException이 있다.
    // 원인에 IOException이 없으면 JSON을 만들지 못한 코드 문제라서 false (그대로 던져 에러 메일이 가게 둔다)
    public static boolean cutWhileSending(HttpMessageNotWritableException e){
        for(Throwable cause = e.getCause(); cause != null; cause = cause.getCause()){
            if(cause instanceof IOException){
                return true;
            }
        }
        return false;
    }
}
