package backend.member.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.service.MemberFeature;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

// 회원 화면(가입, 로그인, 로그아웃, 아이디와 비밀번호 찾기, 마이페이지)의 문지기
// - 회원 기능이 꺼져 있으면 없는 주소(404)
// - form(POST)은 우리 화면에서 보낸 것만 받는다 (CSRF 방지, MemberFormToken)
// - 화면을 저장해 두지 않게 한다 (no-store): 로그아웃한 뒤 뒤로 가기로 마이페이지가 다시 보이지 않게
@Component
@RequiredArgsConstructor
public class MemberPageInterceptor implements HandlerInterceptor {

    private final MemberFeature memberFeature;

    @Override
    public boolean preHandle(HttpServletRequest request , HttpServletResponse response , Object handler){
        memberFeature.requireOn();
        response.setHeader(HttpHeaders.CACHE_CONTROL , CacheControl.noStore().getHeaderValue());

        if("POST".equals(request.getMethod()) && !MemberFormToken.isValid(request)){
            throw new BusinessException(ErrorCode.FORM_EXPIRED);
        }
        MemberFormToken.issue(request , response);
        return true;
    }
}
