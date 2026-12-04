package backend.member.web;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import backend.member.model.dto.LoginMember;
import backend.member.service.LoginService;
import backend.member.service.MemberFeature;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

// 사용자 화면마다 로그인한 회원을 찾아 request에 넣는다. JSP에서 ${memberOn}(회원 기능이 켜져 있는지), ${loginMember}로 쓴다
// 로그인 쿠키가 없는 사람(비회원, bot)은 DB를 찾아보지 않는다
@Component
@RequiredArgsConstructor
public class LoginMemberInterceptor implements HandlerInterceptor {

    static final String MEMBER_ON = "memberOn";
    static final String LOGIN_MEMBER = "loginMember";

    private final MemberFeature memberFeature;
    private final LoginService loginService;

    @Override
    public boolean preHandle(HttpServletRequest request , HttpServletResponse response , Object handler){
        if(!memberFeature.isOn()){
            return true;
        }
        request.setAttribute(MEMBER_ON , Boolean.TRUE);
        loginService.find(MemberCookies.read(request , MemberCookies.LOGIN))
                .ifPresent(member -> request.setAttribute(LOGIN_MEMBER , member));
        return true;
    }

    // Controller에서 쓴다. 로그인하지 않았으면 null
    public static LoginMember loginMemberOf(HttpServletRequest request){
        return (LoginMember) request.getAttribute(LOGIN_MEMBER);
    }
}
