package backend.member.controller;

import java.util.Optional;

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
import backend.userevent.model.vo.Requester;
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
        Requester requester = Requester.of(request);
        LoginService.Result result = loginService.login(form.getLoginId() , form.getPassword() , requester);
        switch(result.outcome()){
            case OK -> {
                // 이 브라우저에 남아 있던 로그인이 있으면 먼저 끝낸다 (열어 둔 예전 로그인 화면에서 다시 로그인한 경우)
                loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN) , requester);
                Optional<String> token = loginService.start(result.memberId() , result.passwordHash() , form.isKeep() , requester);
                // 비어 있으면 맞춰 보는 사이 비밀번호 찾기로 비밀번호가 바뀌었다: 옛 비밀번호는 이제 틀린 비밀번호다
                if(token.isEmpty()){
                    model.addAttribute("loginError" , "아이디나 비밀번호가 맞지 않아요.");
                    return "member/login";
                }
                MemberCookies.write(request , response , MemberCookies.LOGIN , token.get() , form.isKeep() ? LoginService.KEEP : null);
                return "redirect:/";
            }
            // 막히기 3번 전부터 남은 횟수를 알린다. 아이디가 있는지 드러나지만, 가입 화면이 이미 "쓰는 아이디"를 알려 준다
            case WRONG -> model.addAttribute("loginError" , result.left() > 0 && result.left() <= LoginService.WARN_LEFT
                    ? "아이디나 비밀번호가 맞지 않아요. " + result.left() + "번 더 틀리면 로그인이 막혀요."
                    : "아이디나 비밀번호가 맞지 않아요.");
            case LOCKED -> model.addAttribute("loginError" , "비밀번호를 " + LoginService.MAX_FAILURES
                    + "번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요.");
        }
        return "member/login";
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request , HttpServletResponse response){
        loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN) , Requester.of(request));
        MemberCookies.remove(request , response , MemberCookies.LOGIN);
        return "redirect:/";
    }

    // 계정: 지금은 닉네임과 로그아웃만. 닉네임 바꾸기와 탈퇴는 다음 조각
    @GetMapping("/me/account")
    public String account(HttpServletRequest request){
        return LoginMemberInterceptor.loginMemberOf(request) == null ? "redirect:/login" : "member/account";
    }
}
