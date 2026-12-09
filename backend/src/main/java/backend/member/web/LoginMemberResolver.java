package backend.member.web;

import org.springframework.stereotype.Component;

import backend.member.model.dto.LoginMember;
import backend.member.service.LoginService;
import backend.member.service.MemberFeature;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 로그인한 회원 번호를 쓸 때가 되어서야 찾는다 (JM-115)
// /images와 /api 아래 주소는 LoginMemberInterceptor가 돌지 않는다 (요청마다 DB를 보지 않게, VisitConfig.EXCLUDED)
// 그런 주소에서 나만 보기 글을 만났을 때만 로그인 쿠키로 회원을 찾는다. 공개 글의 사진과 분석 상태는 지금처럼 DB를 더 보지 않는다
@Component
@RequiredArgsConstructor
public class LoginMemberResolver {

    private final MemberFeature memberFeature;
    private final LoginService loginService;

    // 로그인하지 않았거나 회원 기능이 꺼져 있으면 null
    // 화면 주소처럼 LoginMemberInterceptor가 이미 찾아 둔 요청이면 그 값을 쓴다
    public Long memberIdOf(HttpServletRequest request){
        LoginMember found = LoginMemberInterceptor.loginMemberOf(request);
        if(found != null){
            return found.id();
        }
        if(!memberFeature.isOn()){
            return null;
        }
        return loginService.find(MemberCookies.read(request , MemberCookies.LOGIN)).map(LoginMember::id).orElse(null);
    }
}
