package backend.comment.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import backend.comment.model.dto.AppComment;
import backend.comment.model.dto.AppCommentDeleteForm;
import backend.comment.model.dto.AppCommentPage;
import backend.comment.model.dto.CommentCreateForm;
import backend.comment.service.CommentService;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.member.model.dto.LoginMember;
import backend.member.web.AppLoginReader;
import backend.member.web.MemberNicknames;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 앱의 댓글 API (JM-128 보기, JM-129 쓰기, 기획서 19.2). 웹 상세의 댓글과 같은 댓글을 같은 규칙으로 JSON으로 주고받는다
// 쓰기 셋(달기, 답글, 지우기)은 웹 폼(CommentController)과 같은 검사와 같은 CommentService 처리를 쓰고, 화면 대신 결과를 JSON으로 준다
// 회원 (JM-142): 앱에 로그인한 회원은 머리글 Authorization: Bearer로 로그인 값을 싣는다 (AppLoginReader, JM-136).
//   그러면 웹에서 로그인한 회원과 같다 (JM-137): 닉네임과 비밀번호 없이 회원의 닉네임으로 달고, 자기 댓글은 비밀번호 없이 지운다.
//   쓰기에 실은 로그인 값이 끝났거나 틀리면 401 LOGIN_EXPIRED이고 아무것도 바꾸지 않는다 (앱은 기기의 로그인을 지우고 비회원 칸을 다시 보인다)
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler. 예: 없는 글은 404 POST_NOT_FOUND, 숫자가 아닌 cursor는 400 INVALID_REQUEST)
// 쓰기의 횟수 제한은 웹처럼 두지 않는다 (기획서 18절: 도배가 생기면 웹과 함께 더한다)
// JSON 본문은 64KB까지만 읽는다. 넘으면 읽기 전에 413 REQUEST_TOO_LARGE (ApiBodyLimitInterceptor. multipart로 보내면 읽은 뒤에 413. 웹의 form은 Tomcat이 2MB에서 끊는다)
@RestController
@RequiredArgsConstructor
public class CommentApiController {

    private final CommentService commentService;
    private final MemberNicknames memberNicknames;
    private final Validator validator;
    private final AppLoginReader appLoginReader;

    // 한 글의 댓글 한 쪽. cursor가 없으면 처음부터, 있으면 그 번호 다음 댓글부터 (앞 쪽의 nextCursor를 그대로 보낸다)
    // 로그인 값을 실으면 그 회원이 단 댓글과 답글에 mine을 true로 준다 (JM-142). 끝난 로그인 값은 막지 않고 비회원으로 본다 (읽기라서, AppLoginReader.viewerIdOf)
    // 로그인한 회원이 받은 답은 no-store: 그 회원에게만 맞는 답(mine)이 중간의 캐시나 기기에 남지 않게 (앱의 글 상세와 같다, JM-136)
    @GetMapping("/api/posts/{id}/comments")
    public ResponseEntity<AppCommentPage> comments(@PathVariable Long id , @RequestParam(required = false) Long cursor ,
            HttpServletRequest request){
        Long viewerId = appLoginReader.viewerIdOf(request);
        AppCommentPage page = commentService.getAppComments(id , cursor , viewerId);
        if(viewerId != null){
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(page);
        }
        return ResponseEntity.ok(page);
    }

    // 댓글 달기. 보내는 값은 웹 폼과 같은 셋: {"nickname":"닉네임","password":"비밀번호","content":"내용"}
    // 로그인한 회원은 내용만 보낸다: {"content":"내용"}. 닉네임과 비밀번호는 보내도 보지 않는다 (웹의 회원 댓글과 같다, JM-137)
    // 비회원만 닉네임과 비밀번호 칸을 본다 (같은 규칙을 CommentCreateForm.Guest로 나눠 두었다)
    // 성공: 201과 단 댓글 (목록의 댓글과 같은 모양. 회원이 단 것이면 mine이 true). 지금의 앱은 이 값을 쓰지 않고 댓글 목록을 다시 받아 보인다
    // 칸 검사(웹 폼과 같은 규칙과 문구. 비회원은 회원이 쓰는 닉네임도 막는다)에 걸리면 400과 칸마다의 문구 (FieldErrorResponse)
    // 로그인 값이 끝났거나 틀리면 칸 검사보다 먼저 401 LOGIN_EXPIRED (회원으로 쓴 내용을 비회원의 칸 문구로 막지 않게)
    // 칸 검사를 지나면 없는 글이나 지운 글은 404 POST_NOT_FOUND (검사가 먼저인 것은 웹과 같다).
    // 비밀번호의 해시를 만들 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141, 답글 달기도 같다)
    // 본문이 깨진 JSON이면 400, JSON이 아니라고 적힌 본문(Content-Type이 form이나 글자)이면 415. 둘 다 INVALID_REQUEST이고 칸 문구는 없다
    @PostMapping("/api/posts/{id}/comments")
    public ResponseEntity<Object> create(@PathVariable Long id , @Valid @RequestBody CommentCreateForm form ,
            BindingResult bindingResult , HttpServletRequest request){
        LoginMember member = appLoginReader.memberOf(request);
        rejectGuestFields(member , form , request , bindingResult);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        AppComment saved;
        try{
            saved = commentService.createForApp(id , form , member);
        }catch(BusinessException e){
            throw loginEndedIfMemberGone(member , e);
        }
        // contentType(JSON): 답의 형식을 미리 정해, 요청의 Accept에 JSON이 없어도 JSON으로 답한다 (글 올리기 API와 같다, JM-135).
        // 정해 두지 않으면 그런 요청은 댓글을 저장한 뒤에 406이 되고, 406을 보고 다시 보내면 같은 댓글이 둘 달린다 (찾은 문제 2026-12-08)
        return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saved);
    }

    // 답글 달기 (commentId: 답글이 달릴 댓글). 보내는 값, 검사, 응답은 댓글 달기와 같다
    // 답글은 한 단계만이라, 답글이나 지운 댓글이나 다른 글의 댓글에 달면 404 COMMENT_NOT_FOUND (웹과 같다)
    @PostMapping("/api/posts/{id}/comments/{commentId}/replies")
    public ResponseEntity<Object> reply(@PathVariable Long id , @PathVariable Long commentId ,
            @Valid @RequestBody CommentCreateForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember member = appLoginReader.memberOf(request);
        rejectGuestFields(member , form , request , bindingResult);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        AppComment saved;
        try{
            saved = commentService.createReplyForApp(id , commentId , form , member);
        }catch(BusinessException e){
            throw loginEndedIfMemberGone(member , e);
        }
        // 답의 형식을 정해 두는 까닭은 댓글 달기와 같다 (JM-135)
        return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body(saved);
    }

    // 댓글이나 답글 지우기. 보내는 값: {"password":"단 때의 비밀번호"}
    // 로그인한 회원의 자기 댓글(목록의 mine)은 비밀번호 없이 지운다: {}만 보내도 된다 (웹과 같다, JM-137)
    // 남의 회원 댓글(목록의 passwordComment도 mine도 false)은 비밀번호를 맞춰 보지 않고 403 NOT_COMMENT_OWNER
    // (비밀번호를 넣어도, 다른 회원의 로그인 값이어도. 다만 로그인 값 없이 password 칸도 없으면 400, 끝난 로그인 값이면 401이 먼저다)
    // 로그인한 회원도 비회원의 댓글은 비밀번호로 지운다 (비밀번호를 빼면 틀린 비밀번호와 같다)
    // 성공: 204 (내용 없음). 비밀번호가 틀리면 403 INVALID_PASSWORD, 없거나 이미 지운 댓글이면 404 COMMENT_NOT_FOUND,
    // 로그인하지 않았는데 password 칸이 없으면 400 INVALID_REQUEST, 실은 로그인 값이 끝났으면 401 LOGIN_EXPIRED (지우지 않는다).
    // 지운 댓글에 답글이 남아 있으면 목록에서 안내 글로 자리를 지킨다 (웹과 같다)
    // 같은 댓글에 너무 많이 틀렸으면 429 TOO_MANY_PASSWORD_TRIES (맞는 비밀번호도), 맞춰 볼 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141)
    // 글이 지워졌어도 댓글이 살아 있으면 지운다 (웹과 같은 deleteByAuthor. 목록은 404라 앱에서는 보이지 않는다)
    // 웹의 삭제 주소와 같은 모양으로 POST에 /delete를 붙인다 (HTTP의 DELETE는 본문의 뜻이 정해져 있지 않아 비밀번호를 싣지 않는다)
    @PostMapping("/api/posts/{id}/comments/{commentId}/delete")
    public ResponseEntity<Void> delete(@PathVariable Long id , @PathVariable Long commentId ,
            @Valid @RequestBody AppCommentDeleteForm form , HttpServletRequest request){
        LoginMember member = appLoginReader.memberOf(request);
        Long viewerId = (member == null) ? null : member.id();
        // 로그인하지 않은 요청은 password 칸이 있어야 한다 (JM-129부터의 약속 그대로: 칸이 아예 없으면 400 INVALID_REQUEST, 글 삭제 API와 같다)
        if(viewerId == null && form.password() == null){
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        commentService.deleteByAuthor(id , commentId , form.password() , viewerId);
        return ResponseEntity.noContent().build();
    }

    // 비회원이면 닉네임과 비밀번호 칸의 규칙 (CommentCreateForm.Guest, 웹의 비회원과 같은 문구)과 회원이 쓰는 닉네임인지 (JM-114)를 본다.
    // 이 주소는 쿠키로 로그인을 보지 않아서(LoginMemberInterceptor가 /api/**를 건너뛴다) 비회원에게 회원의 닉네임은 늘 막힌다
    // 칸 문구는 웹처럼 내용, 닉네임, 비밀번호 차례로 쌓인다 (@Valid가 먼저 내용을 본다). 회원은 두 칸을 보내지 않으므로 보지 않는다 (웹과 같다)
    private void rejectGuestFields(LoginMember member , CommentCreateForm form , HttpServletRequest request , BindingResult bindingResult){
        if(member != null){
            return;
        }
        new SpringValidatorAdapter(validator).validate(form , bindingResult , CommentCreateForm.Guest.class);
        memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
    }

    // 회원으로 다는 사이 다른 기기에서 탈퇴했으면 댓글을 저장하지 않고 FORM_EXPIRED가 난다 (CommentService.memberNickname).
    // 그 문구는 웹 화면(쿠키)에 맞춘 말이라, 앱에는 로그인이 끝났다고 답한다: 앱은 기기에 둔 로그인 값을 지운다 (글 올리기 API와 같다, JM-136 검토)
    // 다른 오류(없는 글, 비회원의 비밀번호 해시 차례 등)는 그대로 던진다
    private static BusinessException loginEndedIfMemberGone(LoginMember member , BusinessException e){
        if(member != null && e.getErrorCode() == ErrorCode.FORM_EXPIRED){
            return new BusinessException(ErrorCode.LOGIN_EXPIRED);
        }
        return e;
    }
}
