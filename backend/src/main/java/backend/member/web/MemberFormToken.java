package backend.member.web;

import backend.member.service.MemberTokens;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// 회원 form을 우리 화면에서 보냈는지 확인하는 값 (CSRF 방지). 회원 화면(MemberPageInterceptor)과 회원의 글(JM-115)이 같이 쓴다
// form에 숨긴 값 _csrf가 쿠키 jm_form의 값과 같아야 한다. 다른 사이트는 이 쿠키를 읽지 못해서 같은 값을 form에 넣을 수 없다.
// 세션에 두지 않아서 화면을 열어 둔 사이에 배포가 되어도 통과한다
public final class MemberFormToken {

    private MemberFormToken(){
    }

    // 이 브라우저의 값을 읽고, 없으면 새로 만들어 쿠키에 적는다. 화면에서 ${csrf}로 쓴다
    public static String issue(HttpServletRequest request , HttpServletResponse response){
        String token = MemberCookies.read(request , MemberCookies.FORM);
        if(!MemberTokens.isToken(token)){
            token = MemberTokens.newToken();
            MemberCookies.write(request , response , MemberCookies.FORM , token , null);
        }
        request.setAttribute("csrf" , token);
        return token;
    }

    // 이 요청이 우리 화면의 form에서 왔는지
    public static boolean isValid(HttpServletRequest request){
        String token = MemberCookies.read(request , MemberCookies.FORM);
        return MemberTokens.isToken(token) && MemberTokens.same(request.getParameter("_csrf") , token);
    }
}
