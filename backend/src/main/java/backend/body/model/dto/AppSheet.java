package backend.body.model.dto;

import java.util.List;
import java.util.Map;

import org.springframework.validation.BindingResult;

import backend.body.model.vo.BodyCompCheck;
import backend.common.error.FieldErrorResponse;

// 앱의 결과지 확인 (JM-149): 결과지 읽기(POST /api/me/body/sheet/read)의 답
// 웹의 결과지 확인 화면(GET /me/body/compositions/photo?read=…)이 그리는 값과 같다. 앱은 이 값으로 확인 화면을 그린다
// form: 읽은 값으로 채운 칸 (칸 이름 → 글자. AppComp.form과 같은 칸과 차례. 읽지 못한 칸은 null)
// fieldErrors: 저장 단추를 눌렀을 때와 같은 칸 검사의 문구 (웹도 처음부터 보인다. 없으면 빈 목록)
// check: 맞춰 본 결과 (틀린 칸이 있으면 맞춰 보지 않아 null. AppCompError의 check와 같다)
// sheet: 결과지에서 온 것 (아래 Info)
// 예: {"form":{"measuredDate":"2026-12-04","measuredTime":"09:32","weightKg":"68.0", ... ,"deviceModel":"InBody270S"},"fieldErrors":[],
//      "check":{"computed":{},"mismatches":[]},
//      "sheet":{"token":"…","read":15,"heightCm":"173.4","history":[{"when":"2025년 6월 12일 18:40","values":"체중 70.8 kg, 골격근량 29.6 kg, 체지방률 22.3%",
//               "importable":true,"note":null}, …],"importable":5,"hasComps":false}}
public record AppSheet(Map<String,String> form , List<FieldErrorResponse.FieldMessage> fieldErrors , AppComp.Check check , Info sheet) {

    // token: 읽은 값의 열쇠 (저장할 때 read로 함께 보낸다). 저장하다 읽은 값이 사라진 것을 알면 null이다
    //        (그때 앱은 사진과 신체변화를 지우고 칸만 저장하게 한다. 웹의 다시 보이는 확인 화면과 같다)
    // read: AI가 읽은 숫자 칸의 수 / heightCm: 결과지의 신장 (읽지 못했으면 null. 맞춰 보기의 BMI를 이 신장으로 본다)
    // history: 결과지의 신체변화의 줄 / importable: 그 가운데 가져오기를 고르면 넣는 줄의 수
    // hasComps: 측정이 이미 있는지 (없으면 처음 넣는 것이라 동의 칸을 보인다)
    public record Info(String token , long read , String heightCm , List<History> history , long importable , boolean hasComps) {
    }

    // 신체변화의 줄 하나 (웹 BodySheetController.HistoryRow와 같다)
    // when: "2025년 6월 12일 18:40" / values: "체중 70.8 kg, 골격근량 29.6 kg, 체지방률 22.3%"
    // importable: 가져오기를 고르면 넣는 줄 / note: 넣지 않는 까닭 ("지금 측정", "검사일 뒤의 날", "이미 있는 날". 넣는 줄은 null)
    public record History(String when , String values , boolean importable , String note) {
    }

    // form: 읽은 값으로 채운 칸 / bindingResult: 그 칸을 검사한 결과 / checked: 맞춰 본 결과 (틀린 칸이 있으면 null)
    public static AppSheet of(BodyCompForm form , BindingResult bindingResult , BodyCompCheck.Result checked , Info sheet){
        return new AppSheet(AppComp.formOf(form) , FieldErrorResponse.of(bindingResult).fieldErrors() , checked == null ? null : AppComp.Check.of(checked) ,
                sheet);
    }
}
