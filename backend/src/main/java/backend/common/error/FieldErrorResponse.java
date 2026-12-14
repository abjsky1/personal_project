package backend.common.error;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

import backend.common.logging.TraceIdFilter;

// 칸 검사에 걸린 요청의 오류 응답 (앱의 댓글 쓰기 API JM-129, 글 올리기 API JM-130)
// 예: {"code":"INVALID_REQUEST","message":"요청 내용이 올바르지 않습니다.","traceId":"64a1dee2",
//      "fieldErrors":[{"field":"nickname","message":"닉네임을 입력해 주세요."}]}
// 앞의 셋은 ErrorResponse와 같고, fieldErrors에 웹 폼이 칸 아래에 보여 주는 문구를 칸 이름과 함께 담는다.
// 앱은 이 문구를 그 칸 아래에 그대로 보여 준다: 검사 규칙과 문구를 서버 한곳에서만 정해, 웹과 앱이 늘 같다
// 한 칸에 문구가 둘일 수 있다 (예: 빈칸만 21개인 닉네임은 "입력해 주세요"와 "20자까지"). 웹도 둘을 모두 보여 준다
public record FieldErrorResponse(String code , String message , String traceId , List<FieldMessage> fieldErrors) {

    // 값의 모양이 칸과 맞지 않아 칸에 넣지 못했을 때의 문구 (JM-130)
    // 예: 글 올리기의 confirmMode에 AUTO, USER가 아닌 값, locationConsent에 true, false가 아닌 값 (앱과 웹 폼은 보내지 않는 값)
    // Spring의 기본 문구는 서버 안의 클래스 이름이 든 영어 문장이라 그대로 내보내지 않는다
    public static final String BINDING_FAILURE_MESSAGE = "보낼 수 있는 값이 아니에요.";

    // 칸 하나가 아니라 폼 전체에 붙는 문구의 칸 이름 (JM-144). 예: 몸 정보의 모든 칸을 비우고 저장했을 때 (BindingResult.reject)
    // 웹 폼은 이런 문구를 폼 맨 위에 보여 주고, 앱도 칸 아래가 아닌 폼의 자리에 보여 준다
    public static final String FORM = "form";

    // 칸 하나의 문구. field는 보낸 칸의 이름 (nickname, password, content, image 등). 폼 전체의 문구는 FORM
    public record FieldMessage(String field , String message) {
    }

    // 검사 결과(BindingResult)에 쌓인 오류를 모두 담는다. 코드와 문구는 INVALID_REQUEST의 것이다
    // 폼 전체의 문구가 먼저이고(웹도 폼 맨 위에 보인다), 그다음이 칸마다의 문구다
    public static FieldErrorResponse of(BindingResult bindingResult){
        List<FieldMessage> fieldErrors = new ArrayList<>();
        for(ObjectError error : bindingResult.getGlobalErrors()){
            fieldErrors.add(new FieldMessage(FORM , formMessageOf(error)));
        }
        for(FieldError error : bindingResult.getFieldErrors()){
            fieldErrors.add(new FieldMessage(error.getField() , messageOf(error)));
        }
        ErrorCode errorCode = ErrorCode.INVALID_REQUEST;
        return new FieldErrorResponse(errorCode.name() , errorCode.getMessage() , MDC.get(TraceIdFilter.TRACE_ID_KEY) ,
                fieldErrors);
    }

    // 칸 검사에 걸린 요청의 응답: 400과 칸마다의 문구 (앱의 쓰기 API들이 함께 쓴다)
    // 형식을 JSON으로 정해 둔다 (ApiExceptionHandler.json과 같은 까닭: 요청의 Accept와 상관없이 내용을 보낸다)
    public static ResponseEntity<Object> badRequest(BindingResult bindingResult){
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(of(bindingResult));
    }

    // 폼 전체의 문구. 문구 없이 코드만 넣은 reject("code")면 null 대신 INVALID_REQUEST의 문구를 쓴다 (앱이 빈 문구를 그리지 않게)
    private static String formMessageOf(ObjectError error){
        return error.getDefaultMessage() != null ? error.getDefaultMessage() : ErrorCode.INVALID_REQUEST.getMessage();
    }

    // isBindingFailure(): 검사 규칙(@NotBlank 등)이 아니라, 값을 칸의 모양(true/false, 정해진 이름 등)으로 바꾸지 못해 생긴 오류인지
    private static String messageOf(FieldError error){
        return error.isBindingFailure() ? BINDING_FAILURE_MESSAGE : error.getDefaultMessage();
    }
}
