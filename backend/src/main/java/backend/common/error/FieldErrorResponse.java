package backend.common.error;

import java.util.List;

import org.slf4j.MDC;
import org.springframework.validation.BindingResult;

import backend.common.logging.TraceIdFilter;

// 칸 검사에 걸린 요청의 오류 응답 (앱의 댓글 쓰기 API, JM-129)
// 예: {"code":"INVALID_REQUEST","message":"요청 내용이 올바르지 않습니다.","traceId":"64a1dee2",
//      "fieldErrors":[{"field":"nickname","message":"닉네임을 입력해 주세요."}]}
// 앞의 셋은 ErrorResponse와 같고, fieldErrors에 웹 폼이 칸 아래에 보여 주는 문구를 칸 이름과 함께 담는다.
// 앱은 이 문구를 그 칸 아래에 그대로 보여 준다: 검사 규칙과 문구를 서버 한곳에서만 정해, 웹과 앱이 늘 같다
// 한 칸에 문구가 둘일 수 있다 (예: 빈칸만 21개인 닉네임은 "입력해 주세요"와 "20자까지"). 웹도 둘을 모두 보여 준다
public record FieldErrorResponse(String code , String message , String traceId , List<FieldMessage> fieldErrors) {

    // 칸 하나의 문구. field는 보낸 JSON의 칸 이름 (nickname, password, content)
    public record FieldMessage(String field , String message) {
    }

    // 검사 결과(BindingResult)에 쌓인 칸 오류를 모두 담는다. 코드와 문구는 INVALID_REQUEST의 것이다
    public static FieldErrorResponse of(BindingResult bindingResult){
        List<FieldMessage> fieldErrors = bindingResult.getFieldErrors().stream()
                .map(error -> new FieldMessage(error.getField() , error.getDefaultMessage()))
                .toList();
        ErrorCode errorCode = ErrorCode.INVALID_REQUEST;
        return new FieldErrorResponse(errorCode.name() , errorCode.getMessage() , MDC.get(TraceIdFilter.TRACE_ID_KEY) ,
                fieldErrors);
    }
}
