package backend.body.model.dto;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;

import backend.body.model.vo.BodyCompCheck;
import backend.common.error.FieldErrorResponse;

// 앱의 체성분 저장이 400일 때의 답 (JM-147): FieldErrorResponse와 같은 넷에 맞춰 본 결과(check)를 더한다
// 예: {"code":"INVALID_REQUEST","message":"요청 내용이 올바르지 않습니다.","traceId":"64a1dee2",
//      "fieldErrors":[{"field":"form","message":"어긋난 칸이 있어요. ..."}],
//      "check":{"computed":{"fatFreeMassKg":"54.6"},"mismatches":[{"no":1,"message":"체수분 + 단백질 + ...","fields":["totalBodyWaterL", ...]}]}}
// check: 칸을 채우고 맞춰 본 결과. 칸 검사(범위, 모양)에 걸려 맞춰 보기 전에 멈췄으면 null (웹도 그때는 계산한 값과 노란 칸이 없다)
// 앱은 웹의 다시 보이는 화면처럼 check로 어긋난 검사의 상자, "이대로 저장" 단추, 노란 칸, "비워 두어 계산한 값"을 보인다
public record AppCompError(String code , String message , String traceId , List<FieldErrorResponse.FieldMessage> fieldErrors , AppComp.Check check) {

    // 400과 칸마다의 문구, 맞춰 본 결과 (형식은 FieldErrorResponse.badRequest처럼 JSON으로 정해 둔다)
    public static ResponseEntity<Object> badRequest(BindingResult bindingResult , BodyCompCheck.Result checked){
        FieldErrorResponse base = FieldErrorResponse.of(bindingResult);
        AppCompError body = new AppCompError(base.code() , base.message() , base.traceId() , base.fieldErrors() ,
                checked == null ? null : AppComp.Check.of(checked));
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
