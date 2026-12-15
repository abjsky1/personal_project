package backend.common.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import lombok.RequiredArgsConstructor;

// 앱 API의 본문 크기 한도(ApiBodyLimitInterceptor)를 어느 주소에 걸지 Spring MVC에 등록한다 (JM-129)
@Configuration
@RequiredArgsConstructor
public class ApiBodyLimitConfig implements WebMvcConfigurer {

    private final ApiBodyLimitInterceptor apiBodyLimitInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry){
        // 앱이 부르는 /api/** 전부. 운영자 API는 뺀다 (토큰이 있어야 부를 수 있고, 부르는 사람이 운영자뿐이다)
        // 앱의 글 올리기(POST /api/posts, JM-130)도 뺀다: 사진을 multipart로 받고, 사진 한 장 10MB와 요청 41MB의 한도가 따로 있다 (JM-56, 4장까지)
        // (application.properties의 spring.servlet.multipart. 이 주소의 GET은 피드라 본문이 없다)
        // 앱의 결과지 사진 읽기(POST /api/me/body/sheet/read, JM-149)도 뺀다: 회원번호를 가린 결과지 사진을 multipart로 받는다
        // (보통 0.3 ~ 1MB. 4MB를 넘으면 컨트롤러가 사진을 다시 고르라고 답한다. 웹의 같은 읽기와 같다)
        registry.addInterceptor(apiBodyLimitInterceptor).addPathPatterns("/api/**").excludePathPatterns("/api/admin/**" , "/api/posts" ,
                "/api/me/body/sheet/read");
    }
}
