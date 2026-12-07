package backend.member.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.service.MemberFeature;
import backend.member.service.MemberTokens;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

// 회원 화면(가입, 로그인, 로그아웃, 아이디와 비밀번호 찾기, 마이페이지)의 문지기
// - 회원 기능이 꺼져 있으면 없는 주소(404)
// - form(POST)은 우리 화면에서 보낸 것만 받는다 (CSRF 방지): form에 숨긴 값 _csrf가 쿠키 jm_form의 값과 같아야 한다.
//   다른 사이트는 이 쿠키를 읽지 못해서 같은 값을 form에 넣을 수 없다. 세션에 두지 않아서 화면을 열어 둔 사이에 배포가 되어도 통과한다
// - 화면을 저장해 두지 않게 한다 (no-store): 로그아웃한 뒤 뒤로 가기로 마이페이지가 다시 보이지 않게
@Component
@RequiredArgsConstructor
public class MemberPageInterceptor implements HandlerInterceptor {

    private final MemberFeature memberFeature;

    @Override
    public boolean preHandle(HttpServletRequest request , HttpServletResponse response , Object handler){
        memberFeature.requireOn();
        response.setHeader(HttpHeaders.CACHE_CONTROL , CacheControl.noStore().getHeaderValue());

        String token = MemberCookies.read(request , MemberCookies.FORM);
        if("POST".equals(request.getMethod()) && !(MemberTokens.isToken(token) && MemberTokens.same(request.getParameter("_csrf") , token))){
            throw new BusinessException(ErrorCode.FORM_EXPIRED);
        }
        if(!MemberTokens.isToken(token)){
            token = MemberTokens.newToken();
            MemberCookies.write(request , response , MemberCookies.FORM , token , null);
        }
        request.setAttribute("csrf" , token);
        return true;
    }
}
