package backend.member.controller;

import java.util.Optional;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import backend.common.error.ErrorCode;
import backend.member.model.dto.LoginForm;
import backend.member.service.LoginService;
import backend.member.service.MemberLimiter;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.LoginMessages;
import backend.member.web.MemberCookies;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

// 로그인, 로그아웃 (기획서 20.10의 2). 계정 화면은 AccountController
@Controller
@RequiredArgsConstructor
public class LoginController {

    private final LoginService loginService;
    private final MemberLimiter memberLimiter;

    @GetMapping("/login")
    public String form(HttpServletRequest request , Model model){
        if(LoginMemberInterceptor.loginMemberOf(request) != null){
            return "redirect:/";
        }
        model.addAttribute("form" , new LoginForm());
        return "member/login";
    }

    @PostMapping("/login")
    public String login(@ModelAttribute("form") LoginForm form , HttpServletRequest request , HttpServletResponse response , Model model){
        if(!memberLimiter.tryLogin(request.getRemoteAddr())){
            model.addAttribute("loginError" , ErrorCode.TOO_MANY_LOGINS.getMessage());
            return "member/login";
        }
        Requester requester = Requester.of(request);
        LoginService.Result result = loginService.login(form.getLoginId() , form.getPassword() , requester);
        switch(result.outcome()){
            case OK -> {
                // 이 브라우저에 남아 있던 로그인이 있으면 먼저 끝낸다 (열어 둔 예전 로그인 화면에서 다시 로그인한 경우)
                loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN) , requester);
                Optional<String> token = loginService.start(result.memberId() , result.passwordHash() , form.isKeep() , requester);
                // 비어 있으면 맞춰 보는 사이 비밀번호 찾기로 비밀번호가 바뀌었다: 옛 비밀번호는 이제 틀린 비밀번호다
                if(token.isEmpty()){
                    model.addAttribute("loginError" , LoginMessages.wrong(-1));
                    return "member/login";
                }
                MemberCookies.write(request , response , MemberCookies.LOGIN , token.get() , form.isKeep() ? LoginService.KEEP : null);
                return "redirect:/";
            }
            // 막히기 3번 전부터 남은 횟수를 알린다. 문구는 앱 로그인 API와 같다 (LoginMessages, JM-136)
            case WRONG -> model.addAttribute("loginError" , LoginMessages.wrong(result.left()));
            case LOCKED -> model.addAttribute("loginError" , LoginMessages.locked());
        }
        return "member/login";
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request , HttpServletResponse response){
        loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN) , Requester.of(request));
        MemberCookies.remove(request , response , MemberCookies.LOGIN);
        return "redirect:/";
    }
}
