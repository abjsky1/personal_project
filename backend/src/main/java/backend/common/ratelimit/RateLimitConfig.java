package backend.common.ratelimit;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import lombok.RequiredArgsConstructor;

// 업로드 횟수 제한을 어느 주소에 적용할지 Spring MVC에 등록한다.
@Configuration
@RequiredArgsConstructor
public class RateLimitConfig implements WebMvcConfigurer {

    private final UploadRateLimitInterceptor uploadRateLimitInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry){
        // 웹의 글쓰기(/posts)와 앱의 글 올리기(/api/posts, JM-130)에 적용한다. 둘이 같은 한도를 나눠 쓴다
        // GET/POST 구분은 인터셉터 안에서 한다: 글쓰기 화면(GET /posts)과 앱의 피드(GET /api/posts)는 세지 않는다
        registry.addInterceptor(uploadRateLimitInterceptor).addPathPatterns("/posts" , "/api/posts");
    }
}
