package backend.post.controller;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.FieldErrorResponse;
import backend.post.model.dto.AppPostConfirmForm;
import backend.post.model.dto.AppPostDeleteForm;
import backend.post.model.dto.PostMemoForm;
import backend.post.service.PostService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 앱의 글 고치기 API (JM-135, 기획서 19.2): 메모 수정, 글 삭제, 칼로리 확정
// 웹 상세의 세 칸(PostController의 updateMemo, delete, confirm)과 같은 PostService 처리, 같은 검사와 문구를 쓰고, 화면 대신 결과를 JSON으로 준다
// 앱에는 로그인이 없어서 글 비밀번호로 확인한다. 회원의 글은 403 NOT_POST_OWNER다 (웹에서 로그인해 고친다. 앱은 칸을 보이지 않는다: AppPostDetail.passwordPost)
// 웹은 글을 방금 올린 브라우저면 비밀번호 없이 확정하지만(세션), 앱 API는 늘 비밀번호를 본다. 앱이 방금 올린 글이면 올릴 때 넣은 비밀번호를 싣는다
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler): 없거나 지운 글은 404 POST_NOT_FOUND, 비밀번호가 틀리면 403 INVALID_PASSWORD 등
// 성공의 답은 형식을 JSON으로 정해 둔다 (contentType): Accept에 JSON이 없는 요청이 고친 뒤에 406이 되지 않게 (찾은 문제 2026-12-08)
// 쓰기의 횟수 제한은 웹처럼 두지 않는다 (기획서 18절). JSON 본문은 64KB까지만 읽는다 (ApiBodyLimitInterceptor)
// 주소는 웹과 같은 모양으로 POST에 /memo, /delete, /confirm을 붙인다 (앱의 댓글 지우기와 같다)
@RestController
@RequiredArgsConstructor
public class PostEditApiController {

    private final PostService postService;

    // 메모 수정. 보내는 값: {"memo":"새 메모","password":"올릴 때의 비밀번호"}. 메모를 비우거나 빼면 메모가 없어진다 (웹과 같다)
    // 성공: 200과 고친 뒤의 글 (GET /api/posts/{id}와 같은 모양). 앱은 이 값으로 화면을 바꾼다
    // 칸 검사(메모 300자, 비밀번호 빈칸, 웹과 같은 문구)에 걸리면 400과 칸마다의 문구 (FieldErrorResponse).
    // 글을 찾기 전에 걸러서, 빈 비밀번호로 글의 비밀번호를 대 보는 일이 없다
    @PostMapping("/api/posts/{id}/memo")
    public ResponseEntity<Object> updateMemo(@PathVariable Long id , @Valid @RequestBody PostMemoForm form , BindingResult bindingResult){
        // 앱에는 로그인이 없어서 비밀번호가 늘 있어야 한다 (웹은 로그인하지 않았을 때만 본다, 같은 문구)
        if(form.getPassword() == null || form.getPassword().isBlank()){
            bindingResult.rejectValue("password" , "blank" , PostMemoForm.PASSWORD_REQUIRED);
        }
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        postService.updateMemo(id , form.getMemo() , form.getPassword() , null);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(postService.getAppDetail(id));
    }

    // 글 삭제. 보내는 값: {"password":"올릴 때의 비밀번호"}
    // 성공: 204 (내용 없음). 지운 글은 피드와 상세에서 빠지고(상세는 404) 관리자 보관함으로 간다. 위치는 보관함에서 완전 삭제할 때까지 남는다 (웹과 같은 deleteByAuthor, JM-132)
    // 비밀번호가 틀리면 403 INVALID_PASSWORD, password 칸이 없으면 400 INVALID_REQUEST
    @PostMapping("/api/posts/{id}/delete")
    public ResponseEntity<Void> delete(@PathVariable Long id , @Valid @RequestBody AppPostDeleteForm form){
        postService.deleteByAuthor(id , form.password() , null);
        return ResponseEntity.noContent().build();
    }

    // 칼로리 확정 (고쳐 쓰는 AI, JM-74). 보내는 값은 AppPostConfirmForm (비밀번호와 확정 칸의 줄마다 고른 것, 양, 직접 적은 이름)
    // 성공: 200과 확정한 뒤의 글 (REAL 줄과 음식마다 어떻게 했는지가 들어 있고, 확정 칸의 재료는 비어 있다)
    // 실패의 상태와 문구는 웹 확정 칸의 것과 같다: 양, 이름, 음식 수 (400 INVALID_CONFIRMATION), 합계 (400 CONFIRMATION_TOO_LARGE),
    //   확정할 수 없는 글 (400 NOT_CONFIRMABLE), 확정은 글마다 한 번 (409 ALREADY_CONFIRMED), 직접 적기도 글마다 한 번 (409 TYPED_ALREADY_USED),
    //   같은 글의 직접 적은 음식을 AI가 아직 계산하는 중 (409 TYPED_IN_PROGRESS, JM-135 검토),
    //   직접 적은 이름을 AI가 음식으로 보지 않음 (400 TYPED_NOT_FOOD), AI가 쓸 수 없는 답 (502 TYPED_AI_FAILED), AI의 답을 받지 못함 (503 TYPED_AI_UNAVAILABLE)
    // 비밀번호를 먼저 본다 (웹과 같다): 틀리면 값이 맞아도 403 INVALID_PASSWORD이고 AI를 부르지 않는다
    // 직접 적은 이름이 있으면 AI를 부르므로 길게는 35초쯤 걸린다 (GeminiConfig: 연결 5초, 읽기 30초)
    @PostMapping("/api/posts/{id}/confirm")
    public ResponseEntity<Object> confirm(@PathVariable Long id , @Valid @RequestBody AppPostConfirmForm form){
        postService.confirmAnalysis(id , form.password() , form.picks() , form.amounts() , form.names() , false , null);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(postService.getAppDetail(id));
    }
}
