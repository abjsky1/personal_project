package backend.feedback.controller;

import java.net.URI;

import org.springframework.http.CacheControl;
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

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.feedback.model.dto.AppFeedbackCreated;
import backend.feedback.model.dto.AppFeedbackDeleteForm;
import backend.feedback.model.dto.AppFeedbackDetail;
import backend.feedback.model.dto.AppFeedbackPage;
import backend.feedback.model.dto.FeedbackCreateForm;
import backend.feedback.service.FeedbackService;
import backend.member.model.dto.LoginMember;
import backend.member.web.AppLoginReader;
import backend.member.web.MemberNicknames;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 앱의 피드백 API (JM-134, 기획서 19.2). 웹의 피드백 게시판(FeedbackController)과 같은 글을 같은 규칙으로 JSON으로 주고받는다
// 쓰기 둘(남기기, 지우기)은 웹 폼과 같은 검사와 같은 FeedbackService 처리를 쓰고, 화면 대신 결과를 JSON으로 준다
// 회원 (JM-142): 앱에 로그인한 회원은 머리글 Authorization: Bearer로 로그인 값을 싣는다 (AppLoginReader, JM-136).
//   그러면 웹에서 로그인한 회원과 같다 (JM-137): 닉네임과 비밀번호 없이 회원의 닉네임으로 남기고, 자기 피드백은 비밀번호 없이 지운다.
//   쓰기에 실은 로그인 값이 끝났거나 틀리면 401 LOGIN_EXPIRED이고 아무것도 바꾸지 않는다 (앱의 댓글 API와 같다)
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler. 예: 없거나 지운 피드백은 404 FEEDBACK_NOT_FOUND, 숫자가 아닌 page는 400)
// 쓰기의 횟수 제한은 웹처럼 두지 않는다 (기획서 18절. 앱의 댓글 쓰기와 같다: 도배가 생기면 웹과 함께 더한다)
// JSON 본문은 64KB까지만 읽는다. 넘으면 읽기 전에 413 REQUEST_TOO_LARGE (ApiBodyLimitInterceptor. multipart로 보내면 읽은 뒤에 413)
@RestController
@RequiredArgsConstructor
public class FeedbackApiController {

    private final FeedbackService feedbackService;
    private final MemberNicknames memberNicknames;
    private final Validator validator;
    private final AppLoginReader appLoginReader;

    // 피드백 목록 한 쪽. ?page=N (없으면 1쪽). 마지막 쪽 뒤의 번호는 빈 목록이다 (앱의 피드와 같다)
    // 지운 피드백도 번호만 남겨 자리를 지킨다 (웹의 "삭제된 피드백입니다." 줄과 같다)
    @GetMapping("/api/feedbacks")
    public AppFeedbackPage feedbacks(@RequestParam(defaultValue = "1") int page){
        return feedbackService.getAppPage(page);
    }

    // 피드백 하나와 운영자 답변(달린 순서대로). 없거나 지운 피드백이면 404 FEEDBACK_NOT_FOUND
    // 로그인 값을 실으면 그 회원이 남긴 것인지(mine) 알려 준다 (JM-142). 끝난 로그인 값은 막지 않고 비회원으로 본다 (읽기라서)
    // 로그인한 회원이 받은 답은 no-store: 그 회원에게만 맞는 답(mine)이 중간의 캐시나 기기에 남지 않게 (앱의 글 상세와 같다, JM-136)
    @GetMapping("/api/feedbacks/{id}")
    public ResponseEntity<AppFeedbackDetail> feedback(@PathVariable Long id , HttpServletRequest request){
        Long viewerId = appLoginReader.viewerIdOf(request);
        AppFeedbackDetail detail = feedbackService.getAppDetail(id , viewerId);
        if(viewerId != null){
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(detail);
        }
        return ResponseEntity.ok(detail);
    }

    // 피드백 남기기. 보내는 값은 웹 폼과 같은 넷: {"title":"제목","content":"내용","nickname":"닉네임","password":"비밀번호"}
    // 로그인한 회원은 제목과 내용만 보낸다. 닉네임과 비밀번호는 보내도 보지 않는다 (웹의 회원 피드백과 같다, JM-137)
    // 성공: 201과 남긴 피드백의 번호 {"id":N}, Location 머리글에 그 피드백의 앱 주소. 앱은 이 번호로 상세를 연다
    // 칸 검사(웹 폼과 같은 규칙과 문구. 비회원은 회원이 쓰는 닉네임도 막는다)에 걸리면 400과 칸마다의 문구 (FieldErrorResponse)
    // 로그인 값이 끝났거나 틀리면 칸 검사보다 먼저 401 LOGIN_EXPIRED (앱의 댓글 달기와 같다)
    // 본문이 깨진 JSON이면 400, JSON이 아니라고 적힌 본문(Content-Type이 form이나 글자)이면 415. 둘 다 INVALID_REQUEST이고 칸 문구는 없다
    // 비밀번호의 해시를 만들 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141)
    @PostMapping("/api/feedbacks")
    public ResponseEntity<Object> create(@Valid @RequestBody FeedbackCreateForm form , BindingResult bindingResult ,
            HttpServletRequest request){
        LoginMember member = appLoginReader.memberOf(request);
        if(member == null){
            // 비회원만 닉네임과 비밀번호 칸을 본다 (같은 규칙을 FeedbackCreateForm.Guest로 나눠 두었다, 웹과 같다)
            // 이 주소는 쿠키로 로그인을 보지 않아서(LoginMemberInterceptor가 /api/**를 건너뛴다) 비회원에게 회원의 닉네임은 늘 막힌다
            new SpringValidatorAdapter(validator).validate(form , bindingResult , FeedbackCreateForm.Guest.class);
            memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
        }
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        Long id;
        try{
            id = feedbackService.create(form , member);
        }catch(BusinessException e){
            // 회원으로 남기는 사이 다른 기기에서 탈퇴했으면 저장하지 않고 FORM_EXPIRED가 난다 (FeedbackService.memberFeedback).
            // 그 문구는 웹 화면에 맞춘 말이라, 앱에는 로그인이 끝났다고 답한다 (앱의 댓글 달기, 글 올리기와 같다)
            if(member != null && e.getErrorCode() == ErrorCode.FORM_EXPIRED){
                throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
            }
            throw e;
        }
        // created(주소): 201과 Location 머리글
        // contentType(JSON): 답의 형식을 미리 정해, 요청의 Accept에 JSON이 없어도 JSON으로 답한다 (글 올리기 API와 같다).
        // 정해 두지 않으면 그런 요청은 피드백을 저장한 뒤에 406이 되고, 다시 보내면 같은 피드백이 둘 남는다
        return ResponseEntity.created(URI.create("/api/feedbacks/" + id)).contentType(MediaType.APPLICATION_JSON)
                .body(new AppFeedbackCreated(id));
    }

    // 피드백 지우기. 보내는 값: {"password":"남길 때의 비밀번호"}
    // 로그인한 회원의 자기 피드백(상세의 mine)은 비밀번호 없이 지운다: {}만 보내도 된다 (웹과 같다, JM-137)
    // 남의 회원 피드백(상세의 passwordFeedback도 mine도 false)은 비밀번호를 맞춰 보지 않고 403 NOT_FEEDBACK_OWNER
    // (비밀번호를 넣어도, 다른 회원의 로그인 값이어도. 다만 로그인 값 없이 password 칸도 없으면 400, 끝난 로그인 값이면 401이 먼저다)
    // 성공: 204 (내용 없음). 비밀번호가 틀리면 403 INVALID_PASSWORD, 없거나 이미 지운 피드백이면 404 FEEDBACK_NOT_FOUND,
    // 로그인하지 않았는데 password 칸이 없으면 400 INVALID_REQUEST, 실은 로그인 값이 끝났으면 401 LOGIN_EXPIRED (지우지 않는다).
    // 지운 피드백은 목록에 번호만 남는다 (웹과 같다)
    // 같은 피드백에 너무 많이 틀렸으면 429 TOO_MANY_PASSWORD_TRIES (맞는 비밀번호도), 맞춰 볼 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141)
    // 웹의 삭제 주소와 같은 모양으로 POST에 /delete를 붙인다 (앱의 댓글 지우기와 같다)
    @PostMapping("/api/feedbacks/{id}/delete")
    public ResponseEntity<Void> delete(@PathVariable Long id , @Valid @RequestBody AppFeedbackDeleteForm form , HttpServletRequest request){
        LoginMember member = appLoginReader.memberOf(request);
        Long viewerId = (member == null) ? null : member.id();
        // 로그인하지 않은 요청은 password 칸이 있어야 한다 (JM-134부터의 약속 그대로: 칸이 아예 없으면 400 INVALID_REQUEST)
        if(viewerId == null && form.password() == null){
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        feedbackService.deleteByAuthor(id , form.password() , viewerId);
        return ResponseEntity.noContent().build();
    }
}
