package backend.body.model.dto;

import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;

import backend.body.model.vo.BodyCompCheck;
import backend.common.error.FieldErrorResponse;

// 앱의 결과지 저장(POST /api/me/body/sheet/save)이 400일 때의 답 (JM-149): AppCompError의 다섯에 결과지에서 온 것(sheet)을 더한다
// sheet는 웹이 저장하지 못해 확인 화면을 다시 보일 때처럼 지금 다시 구한 것이다 (BodySheetController.review와 같은 값):
// 보낸 검사일로 다시 본 신체변화의 줄과 가져올 수 (검사일을 고쳤으면 "지금 측정"인 날이 바뀐다),
// 그사이 다른 곳에서 체성분을 모두 지웠으면 hasComps가 false (앱은 동의 칸을 보인다),
// 읽은 값이 사라졌으면 token이 null이고 줄이 없다 (앱은 사진과 신체변화를 지우고 "읽은 지 오래되어" 안내를 보인다)
// check: 칸을 채우고 맞춰 본 결과. 칸 검사에 걸려 맞춰 보기 전에 멈췄으면 null (AppCompError와 같다)
public record AppSheetError(String code , String message , String traceId , List<FieldErrorResponse.FieldMessage> fieldErrors , AppComp.Check check ,
        AppSheet.Info sheet) {

    // 400과 칸마다의 문구, 맞춰 본 결과, 결과지에서 온 것 (형식은 FieldErrorResponse.badRequest처럼 JSON으로 정해 둔다)
    public static ResponseEntity<Object> badRequest(BindingResult bindingResult , BodyCompCheck.Result checked , AppSheet.Info sheet){
        FieldErrorResponse base = FieldErrorResponse.of(bindingResult);
        AppSheetError body = new AppSheetError(base.code() , base.message() , base.traceId() , base.fieldErrors() ,
                checked == null ? null : AppComp.Check.of(checked) , sheet);
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
