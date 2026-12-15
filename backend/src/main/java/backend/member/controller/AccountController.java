package backend.member.controller;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.member.model.dto.ChangePasswordForm;
import backend.member.model.dto.LoginMember;
import backend.member.model.dto.LoginRecord;
import backend.member.model.dto.NicknameForm;
import backend.member.model.dto.PhoneForm;
import backend.member.model.dto.WithdrawForm;
import backend.member.model.entity.Member;
import backend.member.service.AccountService;
import backend.member.service.LoginService;
import backend.member.service.MemberLimiter;
import backend.member.service.PhoneNumbers;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.MemberCookies;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 마이페이지의 계정 (기획서 20.10의 11, 12-07 JM-114 넷째 조각)
// /me/account: 닉네임, 휴대폰 번호, 비밀번호 바꾸기와 로그인 기록으로 가는 길, 로그아웃, 탈퇴로 가는 길
// 로그인하지 않았으면 로그인 화면으로 보낸다 (탈퇴를 마친 화면만 빼고)
@Controller
@RequiredArgsConstructor
public class AccountController {

    // "12월 8일 18:41" (다음에 닉네임을 바꿀 수 있는 때)
    private static final DateTimeFormatter NEXT = DateTimeFormatter.ofPattern("M월 d일 HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    // 휴대폰 번호와 비밀번호는 회원마다 하루 20번까지 바꾼다 (MemberLimiter.tryAccountChange)
    static final String LIMITED_TODAY = "오늘은 더 바꿀 수 없어요. 내일 다시 해 주세요.";
    // 비밀번호를 맞춰 보는 일(비밀번호 바꾸기, 탈퇴)이 로그인과 함께 센 IP의 횟수를 넘었을 때 (MemberLimiter.tryLogin)
    static final String TOO_OFTEN = "너무 자주 했어요. 잠시 후 다시 해 주세요.";
    // 바꾼 뒤의 알림. 앱의 계정 API(AppAccountApiController, JM-154)도 같은 문구를 쓴다
    static final String NICKNAME_CHANGED = "닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요.";
    static final String PASSWORD_CHANGED = "비밀번호를 바꿨어요. 다른 기기의 로그인은 모두 끊었어요.";

    private final AccountService accountService;
    private final MemberLimiter memberLimiter;

    @GetMapping("/me/account")
    public String account(HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        NicknameForm nicknameForm = new NicknameForm();
        PhoneForm phoneForm = new PhoneForm();
        Optional<Member> member = accountService.find(me.id());
        member.ifPresent(found -> {
            nicknameForm.setNickname(found.getNickname());
            phoneForm.setPhone(PhoneNumbers.format(found.getPhone()));
        });
        model.addAttribute("nicknameForm" , nicknameForm);
        model.addAttribute("phoneForm" , phoneForm);
        addNextNickname(member , model);
        return "member/account";
    }

    // 닉네임 바꾸기 (하루에 한 번)
    @PostMapping("/me/account/nickname")
    public String nickname(@Valid @ModelAttribute("nicknameForm") NicknameForm form , BindingResult bindingResult , HttpServletRequest request ,
            Model model , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(!bindingResult.hasErrors()){
            AccountService.NicknameOutcome outcome = accountService.changeNickname(me.id() , form.getNickname() , Requester.of(request));
            if(outcome == AccountService.NicknameOutcome.CHANGED){
                redirectAttributes.addFlashAttribute("accountNotice" , NICKNAME_CHANGED);
                return "redirect:/me/account";
            }
            rejectNickname(outcome , bindingResult);
        }
        Optional<Member> member = accountService.find(me.id());
        PhoneForm phoneForm = new PhoneForm();
        member.ifPresent(found -> phoneForm.setPhone(PhoneNumbers.format(found.getPhone())));
        model.addAttribute("phoneForm" , phoneForm);
        addNextNickname(member , model);
        return "member/account";
    }

    // 휴대폰 번호 (선택, 비우면 지운다)
    @PostMapping("/me/account/phone")
    public String phone(@Valid @ModelAttribute("phoneForm") PhoneForm form , BindingResult bindingResult , HttpServletRequest request ,
            Model model , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(!bindingResult.hasErrors() && !memberLimiter.tryAccountChange(me.id())){
            bindingResult.rejectValue("phone" , "limited" , LIMITED_TODAY);
        }
        if(bindingResult.hasErrors()){
            Optional<Member> member = accountService.find(me.id());
            NicknameForm nicknameForm = new NicknameForm();
            member.ifPresent(found -> nicknameForm.setNickname(found.getNickname()));
            model.addAttribute("nicknameForm" , nicknameForm);
            addNextNickname(member , model);
            return "member/account";
        }
        boolean changed = accountService.changePhone(me.id() , form.getPhone() , Requester.of(request));
        boolean empty = PhoneNumbers.digitsOf(form.getPhone()) == null;
        // 빈 칸으로 저장했는데 지울 번호가 없었으면 "지웠어요"라고 하지 않는다
        redirectAttributes.addFlashAttribute("accountNotice" ,
                !empty ? "휴대폰 번호를 저장했어요." : changed ? "휴대폰 번호를 지웠어요." : "저장된 휴대폰 번호가 없어요.");
        return "redirect:/me/account";
    }

    @GetMapping("/me/account/password")
    public String passwordForm(HttpServletRequest request , Model model){
        if(LoginMemberInterceptor.loginMemberOf(request) == null){
            return "redirect:/login";
        }
        model.addAttribute("form" , new ChangePasswordForm());
        return "member/account-password";
    }

    // 지금 비밀번호를 넣고 새 비밀번호로 바꾼다. 이 브라우저만 남기고 다른 기기의 로그인은 끊는다
    @PostMapping("/me/account/password")
    public String changePassword(@Valid @ModelAttribute("form") ChangePasswordForm form , BindingResult bindingResult ,
            HttpServletRequest request , HttpServletResponse response , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(bindingResult.hasErrors()){
            return "member/account-password";
        }
        if(!memberLimiter.tryLogin(request.getRemoteAddr())){
            bindingResult.rejectValue("currentPassword" , "limited" , TOO_OFTEN);
            return "member/account-password";
        }
        if(!memberLimiter.tryAccountChange(me.id())){
            bindingResult.rejectValue("currentPassword" , "limited" , LIMITED_TODAY);
            return "member/account-password";
        }
        AccountService.Checked checked = accountService.changePassword(me.id() , MemberCookies.read(request , MemberCookies.LOGIN) ,
                form.getCurrentPassword() , form.getPassword() , Requester.of(request));
        if(checked.outcome() == AccountService.CheckedOutcome.DONE){
            // 이 브라우저도 새 쿠키 값으로 바꾼다 (옛 값의 로그인은 지워졌다)
            MemberCookies.write(request , response , MemberCookies.LOGIN , checked.loginToken() , checked.keep() ? LoginService.KEEP : null);
            redirectAttributes.addFlashAttribute("accountNotice" , PASSWORD_CHANGED);
            return "redirect:/me/account";
        }
        bindingResult.rejectValue("currentPassword" , "wrong" , wrongMessage(checked));
        return "member/account-password";
    }

    // 내 로그인 기록 (최근 50줄)과 다른 기기 모두 로그아웃
    @GetMapping("/me/account/logins")
    public String logins(HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        model.addAttribute("aliveLogins" , accountService.aliveLogins(me.id()));
        model.addAttribute("records" , accountService.records(me.id()).stream().map(LoginRecord::of).toList());
        return "member/account-logins";
    }

    @PostMapping("/me/account/logins/others")
    public String logoutOthers(HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        int ended = accountService.logoutOthers(me.id() , MemberCookies.read(request , MemberCookies.LOGIN) , Requester.of(request));
        redirectAttributes.addFlashAttribute("loginsNotice" ,
                ended > 0 ? "다른 기기 " + ended + "곳의 로그인을 끊었어요." : "끊을 다른 로그인이 없어요.");
        return "redirect:/me/account/logins";
    }

    // 탈퇴: 지워지는 것과 남는 것을 한 번 더 보여 주고 비밀번호를 묻는다
    @GetMapping("/me/account/withdraw")
    public String withdrawForm(HttpServletRequest request , Model model){
        if(LoginMemberInterceptor.loginMemberOf(request) == null){
            return "redirect:/login";
        }
        model.addAttribute("form" , new WithdrawForm());
        return "member/account-withdraw";
    }

    @PostMapping("/me/account/withdraw")
    public String withdraw(@Valid @ModelAttribute("form") WithdrawForm form , BindingResult bindingResult , HttpServletRequest request ,
            HttpServletResponse response , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(bindingResult.hasErrors()){
            return "member/account-withdraw";
        }
        if(!memberLimiter.tryLogin(request.getRemoteAddr())){
            bindingResult.rejectValue("password" , "limited" , TOO_OFTEN);
            return "member/account-withdraw";
        }
        AccountService.Checked checked = accountService.withdraw(me.id() , form.getPassword() , Requester.of(request));
        if(checked.outcome() != AccountService.CheckedOutcome.DONE){
            bindingResult.rejectValue("password" , "wrong" , wrongMessage(checked));
            return "member/account-withdraw";
        }
        MemberCookies.remove(request , response , MemberCookies.LOGIN);
        redirectAttributes.addFlashAttribute("withdrawn" , true);
        return "redirect:/me/account/withdrawn";
    }

    // 탈퇴를 마친 화면. 탈퇴한 바로 뒤에만 보이고, 그냥 열면 목록으로 간다
    @GetMapping("/me/account/withdrawn")
    public String withdrawn(Model model){
        return Boolean.TRUE.equals(model.getAttribute("withdrawn")) ? "member/account-withdrawn" : "redirect:/";
    }

    // 닉네임을 바꾸지 못한 까닭을 닉네임 칸에 적는다 (CHANGED가 아닐 때. 앱의 계정 API도 같은 칸, 같은 문구)
    static void rejectNickname(AccountService.NicknameOutcome outcome , BindingResult bindingResult){
        switch(outcome){
            case SAME -> bindingResult.rejectValue("nickname" , "same" , "지금 닉네임과 같아요.");
            case TAKEN -> bindingResult.rejectValue("nickname" , "taken" , "다른 회원이 쓰고 있는 닉네임이에요.");
            case TOO_SOON -> bindingResult.rejectValue("nickname" , "tooSoon" , "닉네임은 하루에 한 번 바꿀 수 있어요.");
            default -> {
            }
        }
    }

    // 비밀번호 바꾸기와 탈퇴에서 지금 비밀번호가 맞지 않을 때 (로그인 화면과 같은 말. 앱의 계정 API도 같은 문구)
    static String wrongMessage(AccountService.Checked checked){
        return switch(checked.outcome()){
            case LOCKED -> "비밀번호를 " + LoginService.MAX_FAILURES
                    + "번 틀려서 로그인이 막혀 있어요. 이 기기의 로그인은 그대로예요. 비밀번호 찾기에서 새 비밀번호를 정한 뒤 다시 해 주세요.";
            case CHANGED_MEANWHILE -> "그사이 비밀번호가 바뀌었어요. 새 비밀번호로 다시 해 주세요.";
            default -> checked.left() > 0 && checked.left() <= LoginService.WARN_LEFT
                    ? "비밀번호가 맞지 않아요. " + checked.left() + "번 더 틀리면 로그인이 막혀요."
                    : "비밀번호가 맞지 않아요.";
        };
    }

    // 닉네임을 바꾼 지 하루가 안 됐으면 다음에 바꿀 수 있는 때를 보여 준다
    private static void addNextNickname(Optional<Member> member , Model model){
        member.map(found -> nextNicknameText(found , Instant.now())).ifPresent(next -> model.addAttribute("nextNickname" , next));
    }

    // 다음에 닉네임을 바꿀 수 있는 때의 글자 ("12월 8일 18:41"). 지금 바꿀 수 있으면 null (앱의 계정 API도 같은 글자)
    static String nextNicknameText(Member member , Instant now){
        return AccountService.nextNicknameChange(member , now).map(NEXT::format).orElse(null);
    }
}
