package backend.comment.controller;

import java.util.List;

import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.comment.model.dto.CommentCreateForm;
import backend.comment.service.CommentService;
import backend.common.GuestPasswords;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.model.dto.LoginMember;
import backend.member.web.MemberFormToken;
import backend.member.web.MemberNicknames;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 댓글 저장, 삭제 요청을 받는 Controller
// 댓글은 따로 화면이 없고 글 상세 화면(PostController)에 붙어 있어서, 여기서는 처리한 뒤 항상 그 글의 상세로 돌려보낸다.
// 로그인한 회원(JM-137)은 닉네임과 비밀번호 없이 회원의 닉네임으로 달고, 자기 댓글은 비밀번호 없이 지운다 (회원의 글과 같다)
@Controller
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;
    private final MemberNicknames memberNicknames;
    private final Validator validator;

    // 댓글 저장. 글 번호는 주소에서 받는다 (/posts/12/comments → 12번 글의 댓글)
    // @Valid: 묶음 없는 규칙(내용)만 검사한다. 비회원 규칙(닉네임과 비밀번호)은 비회원일 때만 아래에서 검사한다
    @PostMapping("/posts/{postId}/comments")
    public String create(@PathVariable Long postId , @Valid @ModelAttribute("commentForm") CommentCreateForm form ,
            BindingResult bindingResult , HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember member = MemberFormToken.memberOf(request);
        rejectGuestFields(member , form , request , bindingResult);
        if(bindingResult.hasErrors()){
            // 검사에 걸리면 상세 화면으로 돌아가 댓글 칸 아래에 메시지를 보여 준다.
            // 상세 화면은 글, 분석, 댓글 목록을 모두 읽어서 그려야 하므로(PostController.detail) 여기서 직접 그리지 않고 redirect한다.
            // flash에 입력값(form)과 검사 결과를 실어 보내면, 상세 화면이 한 번만 그 값으로 칸을 채우고 메시지를 보여 준다.
            // MODEL_KEY_PREFIX + "commentForm": Spring의 form 태그가 "commentForm의 검사 결과"를 찾는 정해진 이름
            redirectAttributes.addFlashAttribute("commentForm" , form);
            redirectAttributes.addFlashAttribute(BindingResult.MODEL_KEY_PREFIX + "commentForm" , bindingResult);
            return "redirect:/posts/" + postId + "#comments";
        }

        try{
            commentService.create(postId , form , member);
        }catch(BusinessException e){
            // 비회원의 비밀번호 해시를 만들 차례가 오지 않았으면(요청이 몰림, JM-141) 에러 화면 대신 검사에 걸린 때처럼 댓글 칸으로 돌아가
            // 비밀번호 칸 아래에 문구를 보이고 쓴 내용을 살린다 (비밀번호는 다시 넣는다). 다른 에러(글 없음 등)는 에러 화면으로
            if(e.getErrorCode() != ErrorCode.PASSWORD_CHECK_BUSY){
                throw e;
            }
            bindingResult.rejectValue("password" , "busy" , e.getErrorCode().getMessage());
            redirectAttributes.addFlashAttribute("commentForm" , form);
            redirectAttributes.addFlashAttribute(BindingResult.MODEL_KEY_PREFIX + "commentForm" , bindingResult);
            return "redirect:/posts/" + postId + "#comments";
        }
        // #comments: 상세 화면이 열리면 댓글 부분으로 바로 내려가게 한다
        return "redirect:/posts/" + postId + "#comments";
    }

    // 답글 저장 (/posts/12/comments/5/replies → 12번 글의 5번 댓글에 다는 답글)
    // commentCursor: 댓글 "더 보기"로 넘어간 화면에서 달았을 때 그 화면으로 돌아오기 위한 위치
    @PostMapping("/posts/{postId}/comments/{commentId}/replies")
    public String reply(@PathVariable Long postId , @PathVariable Long commentId ,
            @RequestParam(required = false) Long commentCursor ,
            @Valid @ModelAttribute("replyForm") CommentCreateForm form , BindingResult bindingResult ,
            HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember member = MemberFormToken.memberOf(request);
        rejectGuestFields(member , form , request , bindingResult);
        String detail = "redirect:/posts/" + postId + (commentCursor == null ? "" : "?commentCursor=" + commentCursor);

        if(bindingResult.hasErrors()){
            // 답글 칸은 댓글마다 있어서 Spring의 form 태그로 잇지 않고, 어느 댓글의 칸인지와 메시지를 따로 넘긴다.
            redirectAttributes.addFlashAttribute("replyForm" , form);
            redirectAttributes.addFlashAttribute("replyErrorId" , commentId);
            redirectAttributes.addFlashAttribute("replyErrors" ,
                    bindingResult.getFieldErrors().stream().map(FieldError::getDefaultMessage).toList());
            return detail + "#comment-" + commentId;
        }

        Long replyId;
        try{
            replyId = commentService.createReply(postId , commentId , form , member);
        }catch(BusinessException e){
            // 댓글 달기와 같다: 차례가 오지 않았으면(JM-141) 그 답글 칸으로 돌아가 문구를 보이고 쓴 내용을 살린다
            if(e.getErrorCode() != ErrorCode.PASSWORD_CHECK_BUSY){
                throw e;
            }
            redirectAttributes.addFlashAttribute("replyForm" , form);
            redirectAttributes.addFlashAttribute("replyErrorId" , commentId);
            redirectAttributes.addFlashAttribute("replyErrors" , List.of(e.getErrorCode().getMessage()));
            return detail + "#comment-" + commentId;
        }
        return detail + "#comment-" + replyId;
    }

    // 댓글 삭제 (게시글 삭제와 같이 POST로 받는다)
    // 회원의 댓글(JM-137)은 비밀번호 칸이 없다 (required = false). 단 회원인지는 로그인으로 본다. 다른 사람이면 403 화면 (NOT_COMMENT_OWNER)
    @PostMapping("/posts/{postId}/comments/{commentId}/delete")
    public String delete(@PathVariable Long postId , @PathVariable Long commentId , @RequestParam(required = false) String password ,
            HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember member = MemberFormToken.memberOf(request);
        try{
            commentService.deleteByAuthor(postId , commentId , password , member == null ? null : member.id());
        }catch(BusinessException e){
            // 비밀번호를 맞춰 보다 난 에러(틀림, 너무 많이 틀림, 차례가 오지 않음, JM-141)만 상세 화면으로 돌아가 그 댓글 아래에 메시지를 보여 준다.
            // 다른 에러(댓글 없음 등)는 에러 화면으로.
            if(!GuestPasswords.PASSWORD_ERRORS.contains(e.getErrorCode())){
                throw e;
            }
            redirectAttributes.addFlashAttribute("commentDeleteError" , e.getErrorCode().getMessage());
            // 어느 댓글 아래에 메시지를 보여 줄지
            redirectAttributes.addFlashAttribute("commentDeleteErrorId" , commentId);
            return "redirect:/posts/" + postId + "#comment-" + commentId;
        }
        return "redirect:/posts/" + postId + "#comments";
    }

    // 비회원이면 닉네임과 비밀번호 칸의 규칙 (CommentCreateForm.Guest)과, 회원이 쓰는 닉네임인지 (JM-114)를 본다.
    // 회원은 두 칸을 보내지 않으므로 보지 않는다. SpringValidatorAdapter: 검사 결과를 BindingResult에 담아 주는 어댑터
    private void rejectGuestFields(LoginMember member , CommentCreateForm form , HttpServletRequest request , BindingResult bindingResult){
        if(member != null){
            return;
        }
        new SpringValidatorAdapter(validator).validate(form , bindingResult , CommentCreateForm.Guest.class);
        memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
    }
}
