package backend.member.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import backend.visit.web.VisitConfig;
import lombok.RequiredArgsConstructor;

// 로그인한 회원 찾기는 사용자 화면 전체에(방문 세기와 같은 범위), 회원 화면의 문지기는 회원 화면에만 건다 (AdminConfig와 같은 방식)
@Configuration
@RequiredArgsConstructor
public class MemberConfig implements WebMvcConfigurer {

    private final LoginMemberInterceptor loginMemberInterceptor;
    private final MemberPageInterceptor memberPageInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry){
        registry.addInterceptor(loginMemberInterceptor).addPathPatterns("/**").excludePathPatterns(VisitConfig.EXCLUDED);
        registry.addInterceptor(memberPageInterceptor).addPathPatterns("/signup" , "/signup/**" , "/login" , "/logout" , "/find/**" , "/me" ,
                "/me/**");
    }
}
