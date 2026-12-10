package backend.feedback.controller;

import java.net.URI;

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

import backend.common.error.FieldErrorResponse;
import backend.feedback.model.dto.AppFeedbackCreated;
import backend.feedback.model.dto.AppFeedbackDeleteForm;
import backend.feedback.model.dto.AppFeedbackDetail;
import backend.feedback.model.dto.AppFeedbackPage;
import backend.feedback.model.dto.FeedbackCreateForm;
import backend.feedback.service.FeedbackService;
import backend.member.web.MemberNicknames;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 앱의 피드백 API (JM-134, 기획서 19.2). 웹의 피드백 게시판(FeedbackController)과 같은 글을 같은 규칙으로 JSON으로 주고받는다
// 쓰기 둘(남기기, 지우기)은 웹 폼과 같은 검사와 같은 FeedbackService 처리를 쓰고, 화면 대신 결과를 JSON으로 준다
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler. 예: 없거나 지운 피드백은 404 FEEDBACK_NOT_FOUND, 숫자가 아닌 page는 400)
// 쓰기의 횟수 제한은 웹처럼 두지 않는다 (기획서 18절. 앱의 댓글 쓰기와 같다: 도배가 생기면 웹과 함께 더한다)
// JSON 본문은 64KB까지만 읽는다. 넘으면 읽기 전에 413 REQUEST_TOO_LARGE (ApiBodyLimitInterceptor. multipart로 보내면 읽은 뒤에 413)
@RestController
@RequiredArgsConstructor
public class FeedbackApiController {

    private final FeedbackService feedbackService;
    private final MemberNicknames memberNicknames;
    private final Validator validator;

    // 피드백 목록 한 쪽. ?page=N (없으면 1쪽). 마지막 쪽 뒤의 번호는 빈 목록이다 (앱의 피드와 같다)
    // 지운 피드백도 번호만 남겨 자리를 지킨다 (웹의 "삭제된 피드백입니다." 줄과 같다)
    @GetMapping("/api/feedbacks")
    public AppFeedbackPage feedbacks(@RequestParam(defaultValue = "1") int page){
        return feedbackService.getAppPage(page);
    }

    // 피드백 하나와 운영자 답변(달린 순서대로). 없거나 지운 피드백이면 404 FEEDBACK_NOT_FOUND
    @GetMapping("/api/feedbacks/{id}")
    public AppFeedbackDetail feedback(@PathVariable Long id){
        return feedbackService.getAppDetail(id);
    }

    // 피드백 남기기. 보내는 값은 웹 폼과 같은 넷: {"title":"제목","content":"내용","nickname":"닉네임","password":"비밀번호"}
    // 성공: 201과 남긴 피드백의 번호 {"id":N}, Location 머리글에 그 피드백의 앱 주소. 앱은 이 번호로 상세를 연다
    // 칸 검사(웹 폼과 같은 규칙과 문구, 회원이 쓰는 닉네임 포함)에 걸리면 400과 칸마다의 문구 (FieldErrorResponse)
    // 본문이 깨진 JSON이면 400, JSON이 아니라고 적힌 본문(Content-Type이 form이나 글자)이면 415. 둘 다 INVALID_REQUEST이고 칸 문구는 없다
    // 비밀번호의 해시를 만들 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141)
    @PostMapping("/api/feedbacks")
    public ResponseEntity<Object> create(@Valid @RequestBody FeedbackCreateForm form , BindingResult bindingResult ,
            HttpServletRequest request){
        // 이 주소는 로그인을 보지 않아서(LoginMemberInterceptor가 /api/**를 건너뛴다) 회원의 닉네임은 늘 막힌다.
        // 앱의 피드백은 아직 비회원으로만 남긴다 (앱은 이 주소에 로그인 값을 싣지 않는다, JM-136). 그래서 닉네임과 비밀번호 칸을 늘 본다
        // (웹은 로그인한 회원이면 두 칸을 보지 않는다, JM-137. 같은 규칙을 FeedbackCreateForm.Guest로 나눠 두었다)
        new SpringValidatorAdapter(validator).validate(form , bindingResult , FeedbackCreateForm.Guest.class);
        memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        Long id = feedbackService.create(form , null);
        // created(주소): 201과 Location 머리글
        // contentType(JSON): 답의 형식을 미리 정해, 요청의 Accept에 JSON이 없어도 JSON으로 답한다 (글 올리기 API와 같다).
        // 정해 두지 않으면 그런 요청은 피드백을 저장한 뒤에 406이 되고, 다시 보내면 같은 피드백이 둘 남는다
        return ResponseEntity.created(URI.create("/api/feedbacks/" + id)).contentType(MediaType.APPLICATION_JSON)
                .body(new AppFeedbackCreated(id));
    }

    // 피드백 지우기. 보내는 값: {"password":"남길 때의 비밀번호"}
    // 성공: 204 (내용 없음). 비밀번호가 틀리면 403 INVALID_PASSWORD, 없거나 이미 지운 피드백이면 404 FEEDBACK_NOT_FOUND,
    // password 칸이 없으면 400 INVALID_REQUEST. 지운 피드백은 목록에 번호만 남는다 (웹과 같다)
    // 같은 피드백에 너무 많이 틀렸으면 429 TOO_MANY_PASSWORD_TRIES (맞는 비밀번호도), 맞춰 볼 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141)
    // 웹의 삭제 주소와 같은 모양으로 POST에 /delete를 붙인다 (앱의 댓글 지우기와 같다)
    // 회원이 웹에서 남긴 피드백(상세의 passwordFeedback이 false)은 403 NOT_FEEDBACK_OWNER (JM-137. 앱은 아직 로그인 값을 싣지 않는다)
    @PostMapping("/api/feedbacks/{id}/delete")
    public ResponseEntity<Void> delete(@PathVariable Long id , @Valid @RequestBody AppFeedbackDeleteForm form){
        feedbackService.deleteByAuthor(id , form.password() , null);
        return ResponseEntity.noContent().build();
    }
}
