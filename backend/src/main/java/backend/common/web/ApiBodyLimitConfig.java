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
        registry.addInterceptor(apiBodyLimitInterceptor).addPathPatterns("/api/**").excludePathPatterns("/api/admin/**");
    }
}
