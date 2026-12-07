package backend.member.web;

import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// 회원 쿠키 셋. 모두 자바스크립트로 읽을 수 없고(HttpOnly), 다른 사이트가 보낸 form에는 실리지 않고(SameSite=Lax),
// 배포 서버에서는 https로만 간다(Secure. 내 PC는 http라서 끈다). 값은 서버가 만든 무작위 값이다
public final class MemberCookies {

    // 로그인 (LoginService)
    public static final String LOGIN = "jm_login";
    // 가입표: 코드를 기다리는 가입 (SignupService)
    public static final String SIGNUP = "jm_signup";
    // 찾기표: 진행 중인 비밀번호 찾기 (FindAccountService)
    public static final String RESET = "jm_reset";
    // form을 우리 화면에서 보냈는지 확인하는 값 (MemberPageInterceptor)
    public static final String FORM = "jm_form";

    private MemberCookies(){
    }

    public static String read(HttpServletRequest request , String name){
        Cookie[] cookies = request.getCookies();
        if(cookies == null){
            return null;
        }
        for(Cookie cookie : cookies){
            if(name.equals(cookie.getName())){
                return cookie.getValue();
            }
        }
        return null;
    }

    // life가 null이면 브라우저를 닫을 때 사라지는 쿠키
    public static void write(HttpServletRequest request , HttpServletResponse response , String name , String value , Duration life){
        ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(name , value)
                .httpOnly(true)
                .secure(request.isSecure())
                .path("/")
                .sameSite("Lax");
        if(life != null){
            cookie.maxAge(life);
        }
        response.addHeader(HttpHeaders.SET_COOKIE , cookie.build().toString());
    }

    public static void remove(HttpServletRequest request , HttpServletResponse response , String name){
        write(request , response , name , "" , Duration.ZERO);
    }
}
