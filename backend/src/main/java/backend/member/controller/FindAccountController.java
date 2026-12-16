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

import backend.member.model.dto.FindIdForm;
import backend.member.model.dto.FindPasswordForm;
import backend.member.model.dto.NewPasswordForm;
import backend.member.model.entity.PasswordReset;
import backend.member.service.FindAccountService;
import backend.member.service.LoginService;
import backend.member.service.MemberTokens;
import backend.member.web.MemberCookies;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 아이디 찾기와 비밀번호 찾기 화면 (기획서 20.10의 2)
// 비밀번호 찾기는 세 화면이다: 아이디와 이메일 → 메일로 온 코드 → 새 비밀번호 (운영자 결정 12-07: 코드와 새 비밀번호를 두 화면으로)
@Controller
@RequiredArgsConstructor
public class FindAccountController {

    // 찾기표 쿠키의 길이 (가입표와 같다)
    private static final Duration TICKET_LIFE = Duration.ofHours(1);

    // 찾기의 문구: 웹의 찾기 화면들과 앱의 찾기 API(AppFindAccountApiController, JM-155)가 함께 쓴다
    // 코드를 넣을 때의 문구 셋과 다시 받기의 1분은 가입과 같다 (SignupController)
    public static final String MAIL_LIMITED = "지금은 메일을 보낼 수 없어요. 잠시 후 다시 해 주세요.";
    // "코드를"이 아니라 "메일을": 아이디와 이메일이 맞지 않으면 코드 대신 맞는 계정이 없다는 안내가 다시 간다
    public static final String MAIL_RESENT = "메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.";
    public static final String RESEND_TOO_MANY = "코드를 여러 번 보내서 더 보낼 수 없어요. 나중에 비밀번호 찾기를 다시 해 주세요.";
    public static final String VERIFIED_EXPIRED = "코드를 확인한 지 10분이 지났어요. 처음부터 다시 해 주세요.";
    public static final String ALREADY_RESET = "비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.";
    public static final String PASSWORD_RESET = "새 비밀번호를 정했어요. 다른 기기의 로그인은 모두 끊었어요.";

    private final FindAccountService findAccountService;
    private final LoginService loginService;

    @GetMapping("/find/id")
    public String idForm(Model model){
        model.addAttribute("form" , new FindIdForm());
        return "member/find-id";
    }

    // 맞는 계정이 있든 없든 같은 화면으로 간다 (메일에서만 갈린다)
    @PostMapping("/find/id")
    public String findId(@Valid @ModelAttribute("form") FindIdForm form , BindingResult bindingResult , HttpServletRequest request ,
            RedirectAttributes redirectAttributes){
        if(bindingResult.hasErrors()){
            return "member/find-id";
        }
        if(!findAccountService.findId(form.getEmail() , request.getRemoteAddr())){
            bindingResult.rejectValue("email" , "limited" , MAIL_LIMITED);
            return "member/find-id";
        }
        redirectAttributes.addFlashAttribute("sentTo" , form.getEmail().strip());
        return "redirect:/find/id";
    }

    @GetMapping("/find/password")
    public String passwordForm(Model model){
        model.addAttribute("form" , new FindPasswordForm());
        return "member/find-password";
    }

    @PostMapping("/find/password")
    public String startPasswordFind(@Valid @ModelAttribute("form") FindPasswordForm form , BindingResult bindingResult ,
            HttpServletRequest request , HttpServletResponse response){
        if(bindingResult.hasErrors()){
            return "member/find-password";
        }
        FindAccountService.Start start = findAccountService.startPasswordFind(form.getLoginId() , form.getEmail() , Requester.of(request));
        if(start.outcome() == FindAccountService.StartOutcome.TOO_MANY){
            bindingResult.rejectValue("email" , "limited" , MAIL_LIMITED);
            return "member/find-password";
        }
        MemberCookies.write(request , response , MemberCookies.RESET , start.ticket() , TICKET_LIFE);
        return "redirect:/find/password/code";
    }

    @GetMapping("/find/password/code")
    public String codeForm(HttpServletRequest request , Model model){
        Optional<PasswordReset> reset = findAccountService.find(ticketOf(request));
        if(reset.isEmpty()){
            return "redirect:/find/password";
        }
        if(reset.get().getVerifiedAt() != null){
            return "redirect:/find/password/new";
        }
        model.addAttribute("email" , reset.get().getEmail());
        return "member/find-password-code";
    }

    // 코드가 맞으면 찾기표를 새것으로 바꾸고 새 비밀번호 화면으로
    @PostMapping("/find/password/code")
    public String confirm(@RequestParam(required = false) String code , HttpServletRequest request , HttpServletResponse response ,
            RedirectAttributes redirectAttributes){
        FindAccountService.Confirm confirm = findAccountService.confirm(ticketOf(request) , code , request.getRemoteAddr());
        switch(confirm.outcome()){
            case DONE -> {
                if(confirm.ticket() != null){
                    MemberCookies.write(request , response , MemberCookies.RESET , confirm.ticket() , TICKET_LIFE);
                }
                return "redirect:/find/password/new";
            }
            case WRONG -> redirectAttributes.addFlashAttribute("codeError" , SignupController.wrongCode(confirm.triesLeft()));
            case USED_UP -> redirectAttributes.addFlashAttribute("codeError" , SignupController.CODE_USED_UP);
            case LIMITED -> redirectAttributes.addFlashAttribute("codeError" , SignupController.CODE_LIMITED);
            case NONE -> {
                return "redirect:/find/password";
            }
        }
        return "redirect:/find/password/code";
    }

    // NONE이면 코드 화면이 알맞은 곳(처음 화면이나 새 비밀번호 화면)으로 다시 보낸다
    @PostMapping("/find/password/code/resend")
    public String resend(HttpServletRequest request , RedirectAttributes redirectAttributes){
        switch(findAccountService.resend(ticketOf(request) , request.getRemoteAddr())){
            case SENT -> redirectAttributes.addFlashAttribute("codeNotice" , MAIL_RESENT);
            case WAIT -> redirectAttributes.addFlashAttribute("codeError" , SignupController.RESEND_WAIT);
            case TOO_MANY -> redirectAttributes.addFlashAttribute("codeError" , RESEND_TOO_MANY);
            case NONE -> {
            }
        }
        return "redirect:/find/password/code";
    }

    @GetMapping("/find/password/new")
    public String newPasswordForm(HttpServletRequest request , HttpServletResponse response , Model model ,
            RedirectAttributes redirectAttributes){
        String notReady = notReady(request , response , redirectAttributes , false);
        if(notReady != null){
            return notReady;
        }
        model.addAttribute("form" , new NewPasswordForm());
        addLoginId(request , model);
        return "member/find-password-new";
    }

    // 새 비밀번호를 정하면 그 계정의 로그인을 모두 끊고, 이 브라우저만 새로 로그인한 채 마이페이지로 간다
    @PostMapping("/find/password/new")
    public String reset(@Valid @ModelAttribute("form") NewPasswordForm form , BindingResult bindingResult , HttpServletRequest request ,
            HttpServletResponse response , Model model , RedirectAttributes redirectAttributes){
        String notReady = notReady(request , response , redirectAttributes , true);
        if(notReady != null){
            return notReady;
        }
        if(bindingResult.hasErrors()){
            addLoginId(request , model);
            return "member/find-password-new";
        }
        Requester requester = Requester.of(request);
        Optional<Long> memberId = findAccountService.reset(ticketOf(request) , form.getPassword() , requester);
        if(memberId.isEmpty()){
            // 그사이 다른 요청(두 번 누름이나 다른 브라우저의 찾기)이 먼저 바꿨다. 이 찾기는 지워졌으니 로그인 화면으로 간다
            String after = notReady(request , response , redirectAttributes , true);
            return after != null ? after : "redirect:/find/password";
        }
        MemberCookies.remove(request , response , MemberCookies.RESET);
        // 이 브라우저에 다른 회원의 로그인이 남아 있으면 먼저 끝낸다 (이 회원의 로그인은 위에서 모두 지웠다)
        loginService.logout(MemberCookies.read(request , MemberCookies.LOGIN) , requester);
        MemberCookies.write(request , response , MemberCookies.LOGIN , loginService.start(memberId.get() , form.isKeep() , requester) ,
                form.isKeep() ? LoginService.KEEP : null);
        redirectAttributes.addFlashAttribute("accountNotice" , PASSWORD_RESET);
        return "redirect:/me/account";
    }

    // 새 비밀번호를 정할 차례가 아니면 보낼 곳, 차례이면 null. submitted: 새 비밀번호 form을 보낸 요청이다
    private String notReady(HttpServletRequest request , HttpServletResponse response , RedirectAttributes redirectAttributes ,
            boolean submitted){
        String ticket = ticketOf(request);
        FindAccountService.Step step = findAccountService.stepOf(ticket);
        if(step == FindAccountService.Step.NEW_PASSWORD){
            return null;
        }
        if(step == FindAccountService.Step.CODE){
            return "redirect:/find/password/code";
        }
        if(step == FindAccountService.Step.EXPIRED){
            findAccountService.forget(ticket);
            MemberCookies.remove(request , response , MemberCookies.RESET);
            redirectAttributes.addFlashAttribute("findError" , VERIFIED_EXPIRED);
            return "redirect:/find/password";
        }
        // 새 비밀번호를 보냈는데 찾기표의 찾기 줄이 없다: 이 찾기나 같은 계정의 다른 찾기(두 번 누름, 다른 브라우저)가
        // 먼저 새 비밀번호를 정해서 지워졌다. 처음 화면 대신 로그인 화면으로 보내고 까닭을 알린다.
        // 화면을 열 때(GET)는 알리지 않는다: 코드를 맞힌 뒤 바뀐 찾기표를 받지 못한 경우에도 줄이 없어서, 그때 이 말은 틀린 말이다
        if(submitted && MemberTokens.isToken(ticket)){
            MemberCookies.remove(request , response , MemberCookies.RESET);
            redirectAttributes.addFlashAttribute("loginNotice" , ALREADY_RESET);
            return "redirect:/login";
        }
        return "redirect:/find/password";
    }

    // 새 비밀번호 화면 맨 위에 어느 아이디의 비밀번호인지 보여 준다 (숨은 username 칸으로 비밀번호 관리자도 알게)
    private void addLoginId(HttpServletRequest request , Model model){
        findAccountService.loginIdOf(ticketOf(request)).ifPresent(loginId -> model.addAttribute("loginId" , loginId));
    }

    private static String ticketOf(HttpServletRequest request){
        return MemberCookies.read(request , MemberCookies.RESET);
    }
}
