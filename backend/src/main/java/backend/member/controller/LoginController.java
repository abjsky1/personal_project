package backend.member.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import backend.member.model.dto.LoginForm;
import backend.member.service.LoginService;
import backend.member.service.MemberLimiter;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.MemberCookies;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

// 로그인, 로그아웃, 계정 화면 (기획서 20.10의 2와 11)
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
            model.addAttribute("loginError" , "로그인을 너무 자주 했어요. 잠시 후 다시 해 주세요.");
            return "member/login";
        }
        LoginService.Result result = loginService.login(form.getLoginId() , form.getPassword() , form.isKeep());
        switch(result.outcome()){
            case OK -> {
                // 이 브라우저에 남아 있던 로그인이 있으면 끝낸다
                loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN));
                MemberCookies.write(request , response , MemberCookies.LOGIN , result.token() , form.isKeep() ? LoginService.KEEP : null);
                return "redirect:/";
            }
            case WRONG -> model.addAttribute("loginError" , "아이디나 비밀번호가 맞지 않아요.");
            case LOCKED -> model.addAttribute("loginError" , "비밀번호를 5번 틀려서 잠겼어요. 15분 뒤에 다시 해 주세요.");
        }
        return "member/login";
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request , HttpServletResponse response){
        loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN));
        MemberCookies.remove(request , response , MemberCookies.LOGIN);
        return "redirect:/";
    }

    // 계정: 지금은 닉네임과 로그아웃만. 닉네임 바꾸기와 탈퇴는 다음 조각
    @GetMapping("/me/account")
    public String account(HttpServletRequest request){
        return LoginMemberInterceptor.loginMemberOf(request) == null ? "redirect:/login" : "member/account";
    }
}
