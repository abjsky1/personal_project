package backend.member.controller;

import java.time.Duration;
import java.util.Optional;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.member.model.dto.SignupForm;
import backend.member.model.entity.PendingSignup;
import backend.member.service.LoginService;
import backend.member.service.SignupService;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.MemberCookies;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 가입 화면과 코드 화면 (기획서 20.10의 2)
@Controller
@RequiredArgsConstructor
public class SignupController {

    // 가입표 쿠키의 길이. 코드는 10분이지만 다시 받을 수 있게 넉넉히
    private static final Duration TICKET_LIFE = Duration.ofHours(1);

    // 가입의 문구: 웹의 가입 화면과 코드 화면, 앱의 가입 API(AppSignupApiController, JM-155)가 함께 쓴다
    // 코드를 넣을 때의 문구 셋과 다시 받기의 1분은 비밀번호 찾기(FindAccountController)도 같다
    public static final String ID_IN_USE = "이미 쓰고 있는 아이디예요.";
    public static final String NICKNAME_IN_USE = "다른 회원이 쓰고 있는 닉네임이에요.";
    // 메일 한도와 이 IP의 가입 시작 한도(JM-156)에 걸렸을 때 같은 문구
    public static final String CODE_MAIL_LIMITED = "지금은 코드를 보낼 수 없어요. 잠시 후 다시 해 주세요.";
    public static final String CODE_USED_UP = "이 코드는 더 쓸 수 없어요. 코드를 다시 받아 주세요.";
    public static final String CODE_LIMITED = "오늘은 코드를 여러 번 넣어서 더 넣을 수 없어요. 내일 다시 해 주세요.";
    public static final String TAKEN_MEANWHILE = "그사이 다른 사람이 같은 아이디나 닉네임으로 가입했어요. 다시 해 주세요.";
    public static final String CODE_RESENT = "코드를 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.";
    public static final String RESEND_WAIT = "코드를 보낸 지 얼마 안 됐어요. 1분 뒤에 다시 받아 주세요.";
    public static final String RESEND_TOO_MANY = "코드를 여러 번 보내서 더 보낼 수 없어요. 나중에 다시 가입해 주세요.";

    private final SignupService signupService;
    private final LoginService loginService;

    @GetMapping("/signup")
    public String form(HttpServletRequest request , Model model){
        if(LoginMemberInterceptor.loginMemberOf(request) != null){
            return "redirect:/";
        }
        model.addAttribute("form" , new SignupForm());
        return "member/signup";
    }

    // 검사에 걸리면 가입 화면을 다시 보여 준다 (입력값은 남고 칸 아래에 메시지. 비밀번호는 다시 적는다)
    @PostMapping("/signup")
    public String start(@Valid @ModelAttribute("form") SignupForm form , BindingResult bindingResult , HttpServletRequest request ,
            HttpServletResponse response){
        if(bindingResult.hasErrors()){
            return "member/signup";
        }
        SignupService.Start start = signupService.start(form , request.getRemoteAddr());
        switch(start.outcome()){
            case TAKEN_ID -> bindingResult.rejectValue("loginId" , "taken" , ID_IN_USE);
            case TAKEN_NICKNAME -> bindingResult.rejectValue("nickname" , "taken" , NICKNAME_IN_USE);
            case TOO_MANY -> bindingResult.rejectValue("email" , "limited" , CODE_MAIL_LIMITED);
            case STARTED -> MemberCookies.write(request , response , MemberCookies.SIGNUP , start.ticket() , TICKET_LIFE);
        }
        return bindingResult.hasErrors() ? "member/signup" : "redirect:/signup/code";
    }

    @GetMapping("/signup/code")
    public String codeForm(HttpServletRequest request , Model model){
        Optional<PendingSignup> pending = signupService.find(ticketOf(request));
        if(pending.isEmpty()){
            return "redirect:/signup";
        }
        model.addAttribute("email" , pending.get().getEmail());
        return "member/signup-code";
    }

    // 코드가 맞으면 회원이 되고, 바로 로그인한 채 피드로 간다
    @PostMapping("/signup/code")
    public String confirm(@RequestParam(required = false) String code , HttpServletRequest request , HttpServletResponse response ,
            RedirectAttributes redirectAttributes){
        Requester requester = Requester.of(request);
        SignupService.Confirm confirm = signupService.confirm(ticketOf(request) , code , requester);
        switch(confirm.outcome()){
            case DONE -> {
                MemberCookies.remove(request , response , MemberCookies.SIGNUP);
                // 이 브라우저에 다른 로그인이 남아 있으면 먼저 끝낸다 (로그인한 채 열어 둔 가입 화면에서 가입한 경우)
                loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN) , requester);
                MemberCookies.write(request , response , MemberCookies.LOGIN , loginService.start(confirm.memberId() , true , requester) ,
                        LoginService.KEEP);
                return "redirect:/";
            }
            case WRONG -> redirectAttributes.addFlashAttribute("codeError" , wrongCode(confirm.triesLeft()));
            case USED_UP -> redirectAttributes.addFlashAttribute("codeError" , CODE_USED_UP);
            case LIMITED -> redirectAttributes.addFlashAttribute("codeError" , CODE_LIMITED);
            case TAKEN -> {
                MemberCookies.remove(request , response , MemberCookies.SIGNUP);
                redirectAttributes.addFlashAttribute("signupError" , TAKEN_MEANWHILE);
                return "redirect:/signup";
            }
            case NONE -> {
                return "redirect:/signup";
            }
        }
        return "redirect:/signup/code";
    }

    @PostMapping("/signup/code/resend")
    public String resend(HttpServletRequest request , RedirectAttributes redirectAttributes){
        switch(signupService.resend(ticketOf(request) , request.getRemoteAddr())){
            case SENT -> redirectAttributes.addFlashAttribute("codeNotice" , CODE_RESENT);
            case WAIT -> redirectAttributes.addFlashAttribute("codeError" , RESEND_WAIT);
            case TOO_MANY -> redirectAttributes.addFlashAttribute("codeError" , RESEND_TOO_MANY);
            case NONE -> {
                return "redirect:/signup";
            }
        }
        return "redirect:/signup/code";
    }

    // 코드가 다를 때의 문구: 남은 횟수를 붙인다 (비밀번호 찾기와 앱의 API도 쓴다)
    public static String wrongCode(int triesLeft){
        return "코드가 달라요. 앞으로 " + triesLeft + "번 더 넣을 수 있어요.";
    }

    private static String ticketOf(HttpServletRequest request){
        return MemberCookies.read(request , MemberCookies.SIGNUP);
    }
}
