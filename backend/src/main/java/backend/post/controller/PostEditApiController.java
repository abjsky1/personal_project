package backend.post.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.member.model.dto.LoginMember;
import backend.member.web.AppLoginReader;
import backend.post.model.dto.AppPostConfirmForm;
import backend.post.model.dto.AppPostDeleteForm;
import backend.post.model.dto.AppPostDetail;
import backend.post.model.dto.AppPostMealForm;
import backend.post.model.dto.AppPostVisibilityForm;
import backend.post.model.dto.PostMemoForm;
import backend.post.model.entity.Meal;
import backend.post.model.entity.PostVisibility;
import backend.post.model.vo.MealDay;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 앱의 글 고치기 API (JM-135, 기획서 19.2): 메모 수정, 글 삭제, 칼로리 확정, 그리고 회원의 글만의 끼니와 날짜, 공개 바꾸기 (JM-143)
// 웹 상세의 칸들(PostController의 updateMemo, delete, confirm, changeMeal, changeVisibility)과 같은 PostService 처리, 같은 검사와 문구를 쓰고,
// 화면 대신 결과를 JSON으로 준다
// 비회원의 글은 글 비밀번호로 확인한다. 회원의 글은 앱에 로그인한 그 회원만 고친다 (JM-136: 머리글 Authorization: Bearer, AppLoginReader).
// 로그인하지 않았거나 다른 회원이면 403 NOT_POST_OWNER, 실은 로그인 값이 끝났으면 401 LOGIN_EXPIRED다.
// 앱은 고칠 수 있는 글(AppPostDetail의 passwordPost나 mine)에만 칸을 보인다. 회원의 자기 글에는 비밀번호 칸이 없다
// 웹은 글을 방금 올린 브라우저면 비밀번호 없이 확정하지만(세션), 앱 API는 늘 비밀번호를 본다. 앱이 방금 올린 글이면 올릴 때 넣은 비밀번호를 싣는다
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler): 없거나 지운 글은 404 POST_NOT_FOUND, 비밀번호가 틀리면 403 INVALID_PASSWORD 등.
// 같은 글에 너무 많이 틀렸으면 세 API 모두 429 TOO_MANY_PASSWORD_TRIES (맞는 비밀번호도), 맞춰 볼 차례가 오지 않으면 503 PASSWORD_CHECK_BUSY (JM-141)
// 성공의 답은 형식을 JSON으로 정해 둔다 (contentType): Accept에 JSON이 없는 요청이 고친 뒤에 406이 되지 않게 (찾은 문제 2026-12-08)
// 쓰기의 횟수 제한은 웹처럼 두지 않는다 (기획서 18절). JSON 본문은 64KB까지만 읽는다 (ApiBodyLimitInterceptor)
// 주소는 웹과 같은 모양으로 POST에 /memo, /delete, /confirm, /meal, /visibility를 붙인다 (앱의 댓글 지우기와 같다)
@RestController
@RequiredArgsConstructor
public class PostEditApiController {

    private final PostService postService;
    private final AppLoginReader appLoginReader;

    // 메모 수정. 보내는 값: {"memo":"새 메모","password":"올릴 때의 비밀번호"}. 메모를 비우거나 빼면 메모가 없어진다 (웹과 같다)
    // 로그인한 회원은 비밀번호를 보내지 않아도 된다 (자기 글이면 보지 않는다. 비회원의 글이면 비밀번호가 맞아야 한다)
    // 성공: 200과 고친 뒤의 글 (GET /api/posts/{id}와 같은 모양). 앱은 이 값으로 화면을 바꾼다
    // 칸 검사(메모 300자, 비밀번호 빈칸, 웹과 같은 문구)에 걸리면 400과 칸마다의 문구 (FieldErrorResponse).
    // 글을 찾기 전에 걸러서, 빈 비밀번호로 글의 비밀번호를 대 보는 일이 없다
    @PostMapping("/api/posts/{id}/memo")
    public ResponseEntity<Object> updateMemo(@PathVariable Long id , @Valid @RequestBody PostMemoForm form , BindingResult bindingResult ,
            HttpServletRequest request){
        Long viewerId = viewerIdOf(appLoginReader.memberOf(request));
        // 로그인하지 않았으면 비밀번호가 있어야 한다 (웹도 로그인하지 않았을 때만 본다, 같은 문구)
        if(viewerId == null && (form.getPassword() == null || form.getPassword().isBlank())){
            bindingResult.rejectValue("password" , "blank" , PostMemoForm.PASSWORD_REQUIRED);
        }
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        postService.updateMemo(id , form.getMemo() , form.getPassword() , viewerId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(postService.getAppDetail(id , viewerId));
    }

    // 글 삭제. 보내는 값: {"password":"올릴 때의 비밀번호"}
    // 성공: 204 (내용 없음). 지운 글은 피드와 상세에서 빠지고(상세는 404) 관리자 보관함으로 간다. 위치는 보관함에서 완전 삭제할 때까지 남는다 (웹과 같은 deleteByAuthor, JM-132)
    // 비밀번호가 틀리면 403 INVALID_PASSWORD, 로그인하지 않았는데 password 칸이 없으면 400 INVALID_REQUEST
    // 로그인한 회원은 {}만 보내도 된다 (자기 글이면 비밀번호를 보지 않는다)
    @PostMapping("/api/posts/{id}/delete")
    public ResponseEntity<Void> delete(@PathVariable Long id , @Valid @RequestBody AppPostDeleteForm form , HttpServletRequest request){
        Long viewerId = viewerIdOf(appLoginReader.memberOf(request));
        requirePasswordIfGuest(viewerId , form.password());
        postService.deleteByAuthor(id , form.password() , viewerId);
        return ResponseEntity.noContent().build();
    }

    // 칼로리 확정 (고쳐 쓰는 AI, JM-74). 보내는 값은 AppPostConfirmForm (비밀번호와 확정 칸의 줄마다 고른 것, 양, 직접 적은 이름)
    // 성공: 200과 확정한 뒤의 글 (REAL 줄과 음식마다 어떻게 했는지가 들어 있고, 확정 칸의 재료는 비어 있다)
    // 실패의 상태와 문구는 웹 확정 칸의 것과 같다: 양, 이름, 음식 수 (400 INVALID_CONFIRMATION), 합계 (400 CONFIRMATION_TOO_LARGE),
    //   확정할 수 없는 글 (400 NOT_CONFIRMABLE), 확정은 글마다 한 번 (409 ALREADY_CONFIRMED), 직접 적기도 글마다 한 번 (409 TYPED_ALREADY_USED),
    //   같은 글의 직접 적은 음식을 AI가 아직 계산하는 중 (409 TYPED_IN_PROGRESS, JM-135 검토),
    //   직접 적은 이름을 AI가 음식으로 보지 않음 (400 TYPED_NOT_FOOD), AI가 쓸 수 없는 답 (502 TYPED_AI_FAILED), AI의 답을 받지 못함 (503 TYPED_AI_UNAVAILABLE)
    // 글쓴이를 먼저 본다 (웹과 같다): 비밀번호가 틀리거나 남의 회원 글이면 값이 맞아도 403이고 AI를 부르지 않는다
    // 로그인한 회원의 자기 글은 비밀번호 없이 확정한다 (password 칸을 빼도 된다)
    // 직접 적은 이름이 있으면 AI를 부르므로 길게는 35초쯤 걸린다 (GeminiConfig: 연결 5초, 읽기 30초)
    @PostMapping("/api/posts/{id}/confirm")
    public ResponseEntity<Object> confirm(@PathVariable Long id , @Valid @RequestBody AppPostConfirmForm form , HttpServletRequest request){
        Long viewerId = viewerIdOf(appLoginReader.memberOf(request));
        requirePasswordIfGuest(viewerId , form.password());
        postService.confirmAnalysis(id , form.password() , form.picks() , form.amounts() , form.names() , false , viewerId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(postService.getAppDetail(id , viewerId));
    }

    // 끼니와 먹은 날 고치기 (JM-143). 보내는 값: {"meal":"LUNCH","eatenOn":"2026-12-09"} (AppPostMealForm)
    // 웹 글 화면의 "끼니와 날짜"(PostController.changeMeal)와 같은 PostService.changeMealDay, 같은 검사와 문구다
    // 글쓴 회원만: 앱에 로그인한 그 회원이어야 한다. 로그인하지 않았거나 남의 글, 비회원의 글이면 403 NOT_POST_OWNER
    // (비회원의 글은 끼니가 없다), 로그인 값이 끝났으면 401 LOGIN_EXPIRED, 남의 나만 보기 글과 지운 글은 404 POST_NOT_FOUND
    // 칸이 비었거나 틀리면 400과 그 칸의 문구 ("끼니를 골라 주세요.", "먹은 날을 골라 주세요."). 글을 찾기 전에 거른다
    // 먹은 날이 오늘부터 1년 전까지가 아니면 바꾸지 않고 400과 먹은 날 칸의 "먹은 날은 오늘부터 1년 전까지 고를 수 있어요."
    // (다만 글의 지금 날짜 그대로면 받는다: 1년이 지난 글도 날짜는 두고 끼니만 고칠 수 있다, 웹과 같다)
    // 성공: 200과 고친 뒤의 글 (GET /api/posts/{id}와 같은 모양). 앱은 이 값으로 화면을 바꾼다
    // BindingResult: 칸 오류를 담는 그릇. @RequestBody 바로 뒤에 두면 Spring이 이 본문의 그릇을 넣어 준다 (규칙 표시가 없어 @Valid는 붙이지 않는다)
    @PostMapping("/api/posts/{id}/meal")
    public ResponseEntity<Object> changeMeal(@PathVariable Long id , @RequestBody AppPostMealForm form , BindingResult bindingResult ,
            HttpServletRequest request){
        Long viewerId = viewerIdOf(appLoginReader.memberOf(request));
        MealFields.rejectIfMissing(form.getMeal() , form.getEatenOn() , bindingResult);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        MealDay mealDay = new MealDay(Meal.parse(form.getMeal()) , MealDay.parseDay(form.getEatenOn()));
        if(!postService.changeMealDay(id , mealDay , viewerId)){
            bindingResult.rejectValue(MealFields.EATEN_ON , "range" , MealFields.DAY_RANGE_MESSAGE);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(postService.getAppDetail(id , viewerId));
    }

    // 공개와 나만 보기 바꾸기 (JM-143). 보내는 값: {"visibility":"PRIVATE"} 또는 {"visibility":"PUBLIC"} (AppPostVisibilityForm)
    // 웹 글 화면의 "공개 바꾸기"(PostController.changeVisibility)와 같은 PostService.changeVisibility다
    // 글쓴 회원만 (끼니 고치기와 같은 403, 401, 404). 칸이 없거나 PUBLIC, PRIVATE가 아니면(숫자 1이나 소문자도) 400 INVALID_REQUEST.
    // 이미 그 공개면 바꾸지 않고 200이다
    // 나만 보기로 바꾸면 피드와 검색에서 빠지고 좋아요와 댓글을 받지 않는다. 다시 공개하면 받은 좋아요와 댓글이 그대로 보이고, 올린 때의 자리에 나온다
    // 성공: 200과 바꾼 뒤의 글
    @PostMapping("/api/posts/{id}/visibility")
    public ResponseEntity<AppPostDetail> changeVisibility(@PathVariable Long id , @RequestBody AppPostVisibilityForm form ,
            HttpServletRequest request){
        Long viewerId = viewerIdOf(appLoginReader.memberOf(request));
        PostVisibility visibility = PostVisibility.parse(form.visibility());
        if(visibility == null){
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
        postService.changeVisibility(id , visibility , viewerId);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(postService.getAppDetail(id , viewerId));
    }

    private static Long viewerIdOf(LoginMember member){
        return member == null ? null : member.id();
    }

    // 로그인하지 않은 요청은 password 칸이 있어야 한다 (JM-135부터의 약속 그대로: 칸이 아예 없으면 400 INVALID_REQUEST).
    // 빈 비밀번호는 칸이 있는 것으로 보고, 맞춰 보아 틀린 비밀번호(403)가 된다 (웹과 같다)
    private static void requirePasswordIfGuest(Long viewerId , String password){
        if(viewerId == null && password == null){
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }
    }
}
