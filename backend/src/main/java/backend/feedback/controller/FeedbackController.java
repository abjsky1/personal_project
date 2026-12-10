package backend.feedback.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.common.GuestPasswords;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.feedback.model.dto.FeedbackCreateForm;
import backend.feedback.service.FeedbackService;
import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.MemberFormToken;
import backend.member.web.MemberNicknames;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 피드백 게시판 화면을 담당하는 Controller (PostController와 같은 구조: 목록 / 작성 화면 / 저장 / 상세 / 삭제)
// 로그인한 회원(JM-137)은 닉네임과 비밀번호 없이 회원의 닉네임으로 남기고, 자기 피드백은 비밀번호 없이 지운다 (회원의 글, 댓글과 같다)
@Controller
@RequiredArgsConstructor
public class FeedbackController {

    private final FeedbackService feedbackService;
    private final MemberNicknames memberNicknames;
    private final Validator validator;

    // 목록 (최신순, 쪽 번호 방식 ?page=2. 없으면 1쪽)
    @GetMapping("/feedback")
    public String list(@RequestParam(defaultValue = "1") int page , Model model){
        model.addAttribute("page" , feedbackService.getPage(page));
        return "feedback/list";
    }

    // 작성 화면. 회원이면 form에 넣을 CSRF 값을 준비한다 (${csrf})
    @GetMapping("/feedback/new")
    public String newForm(Model model , HttpServletRequest request , HttpServletResponse response){
        model.addAttribute("form" , new FeedbackCreateForm());
        issueFormTokenIfMember(request , response);
        return "feedback/new";
    }

    // 저장. 검사에 걸리면 작성 화면을 다시 보여 준다 (입력값은 남고 칸 아래에 메시지)
    // @Valid: 묶음 없는 규칙(제목, 내용)만 검사한다. 비회원 규칙(닉네임과 비밀번호)은 비회원일 때만 아래에서 검사한다
    @PostMapping("/feedback")
    public String create(@Valid @ModelAttribute("form") FeedbackCreateForm form , BindingResult bindingResult , HttpServletRequest request ,
            HttpServletResponse response){
        LoginMember member = MemberFormToken.memberOf(request);
        if(member == null){
            // 닉네임과 비밀번호 칸의 규칙 (FeedbackCreateForm.Guest). SpringValidatorAdapter: 검사 결과를 BindingResult에 담아 주는 어댑터
            new SpringValidatorAdapter(validator).validate(form , bindingResult , FeedbackCreateForm.Guest.class);
            // 비회원은 회원이 쓰는 닉네임을 쓰지 못한다 (JM-114)
            memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
        }
        if(bindingResult.hasErrors()){
            issueFormTokenIfMember(request , response);
            return "feedback/new";
        }
        Long id;
        try{
            id = feedbackService.create(form , member);
        }catch(BusinessException e){
            // 비회원의 비밀번호 해시를 만들 차례가 오지 않았으면(요청이 몰림, JM-141) 에러 화면 대신 검사에 걸린 때처럼 폼을 다시 보여
            // 비밀번호 칸 아래에 문구를 보이고 쓴 내용을 살린다 (비밀번호는 다시 넣는다). 다른 에러는 에러 화면으로
            if(e.getErrorCode() != ErrorCode.PASSWORD_CHECK_BUSY){
                throw e;
            }
            bindingResult.rejectValue("password" , "busy" , e.getErrorCode().getMessage());
            issueFormTokenIfMember(request , response);
            return "feedback/new";
        }
        // 저장 뒤 상세로 이동 (새로고침해도 다시 저장되지 않게)
        return "redirect:/feedback/" + id;
    }

    // 상세. 보는 회원이 남긴 피드백이면 비밀번호 없는 삭제를 보인다 (JM-137)
    @GetMapping("/feedback/{id}")
    public String detail(@PathVariable Long id , Model model , HttpServletRequest request , HttpServletResponse response){
        LoginMember viewer = LoginMemberInterceptor.loginMemberOf(request);
        model.addAttribute("feedback" , feedbackService.getDetail(id , viewer == null ? null : viewer.id()));
        issueFormTokenIfMember(request , response);
        return "feedback/detail";
    }

    // 삭제 (POST). 비밀번호가 틀리면 상세로 돌아가 메시지, 맞으면 목록으로
    // 너무 많이 틀렸거나(429) 차례가 오지 않은 것(503)도 틀린 비밀번호처럼 삭제 칸 아래에 문구로 보여 준다 (JM-141)
    // 회원의 피드백(JM-137)은 비밀번호 칸이 없다 (required = false). 남긴 회원인지는 로그인으로 본다. 다른 사람이면 403 화면 (NOT_FEEDBACK_OWNER)
    @PostMapping("/feedback/{id}/delete")
    public String delete(@PathVariable Long id , @RequestParam(required = false) String password , HttpServletRequest request ,
            RedirectAttributes redirectAttributes){
        LoginMember member = MemberFormToken.memberOf(request);
        try{
            feedbackService.deleteByAuthor(id , password , member == null ? null : member.id());
        }catch(BusinessException e){
            if(!GuestPasswords.PASSWORD_ERRORS.contains(e.getErrorCode())){
                throw e;
            }
            redirectAttributes.addFlashAttribute("deleteError" , e.getErrorCode().getMessage());
            return "redirect:/feedback/" + id;
        }
        return "redirect:/feedback";
    }

    // 로그인한 회원이 보는 화면이면 form에 넣을 CSRF 값을 준비한다 (${csrf}). 비회원에게는 쿠키를 더 주지 않는다 (PostController와 같다)
    private void issueFormTokenIfMember(HttpServletRequest request , HttpServletResponse response){
        if(LoginMemberInterceptor.loginMemberOf(request) != null){
            MemberFormToken.issue(request , response);
        }
    }
}
