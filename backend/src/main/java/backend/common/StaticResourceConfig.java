package backend.common;

import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.ResourceUrlEncodingFilter;

// CSS 주소에 파일 내용의 지문을 붙이는 필터를 등록한다. (배포 서버 설정: application-prod.properties)
// JSP의 <c:url value="/css/app.css" />가 주소를 만들 때 이 필터가 끼어들어 /css/app-3f2a….css로 바꿔 준다.
// Spring Boot는 이 필터를 Thymeleaf 같은 다른 화면 기술에만 자동으로 등록하고, JSP는 직접 등록해야 한다.
// (개발 PC에서는 지문 기능이 꺼져 있어서 주소가 그대로 나온다)
@Configuration
public class StaticResourceConfig implements WebMvcConfigurer {

    // Filter 객체를 @Bean으로 돌려주면 Spring Boot가 모든 요청에 이 필터를 건다.
    @Bean
    public ResourceUrlEncodingFilter resourceUrlEncodingFilter(){
        return new ResourceUrlEncodingFilter();
    }

    // 탭 아이콘 /favicon.ico (JM-133)는 브라우저가 하루만 저장해 두게 한다.
    // 배포 서버는 파일을 모두 1년 저장해 두게 하는데(application-prod.properties), 다른 파일은 내용이 바뀌면 주소의 지문도 바뀌어서 괜찮다.
    // 이 파일만은 지문 없는 이 주소로 불린다 (아이콘 태그가 없는 운영자 화면에서 브라우저가 알아서 부른다).
    // 1년 저장해 두면 나중에 로고를 바꿔도 그 브라우저에는 1년 동안 예전 아이콘이 남는다.
    // 주소 모양이 더 구체적인 이 등록이 Spring Boot가 모든 파일에 거는 기본 등록(/**)보다 먼저 골라진다.
    // "/": src/main/webapp 폴더 (배포 파일에서는 war의 맨 위)
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry){
        registry.addResourceHandler("/favicon.ico").addResourceLocations("/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(1)));
        // 서비스 워커 /sw.js (JM-120)는 브라우저가 언제나 서버에 바뀌었는지 묻게 한다 (no-cache). 서비스 워커는 지문 없는 이 주소로만 등록되어서,
        // 1년 저장해 두면 고쳐도 그 브라우저의 알림 처리가 오래 예전 그대로다. 웹 앱 정보 /manifest.json도 지문 없는 주소라 하루만
        registry.addResourceHandler("/sw.js").addResourceLocations("/").setCacheControl(CacheControl.noCache());
        registry.addResourceHandler("/manifest.json").addResourceLocations("/")
                .setCacheControl(CacheControl.maxAge(Duration.ofDays(1)));
    }
}
