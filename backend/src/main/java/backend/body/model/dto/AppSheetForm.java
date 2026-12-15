package backend.body.model.dto;

import lombok.Getter;
import lombok.Setter;

// 앱의 결과지 저장(POST /api/me/body/sheet/save, JM-149)이 보내는 값: 직접 입력과 같은 칸(BodyCompForm)에 둘을 더한다
// read: 읽은 값의 열쇠 (결과지 읽기의 답 sheet.token. 없거나 사라졌으면 칸만 저장한다)
// history: "결과지의 지난 측정도 가져오기"를 골랐는지
// 웹의 결과지 확인 화면이 form에 숨긴 값 read와 체크 칸 history를 함께 보내는 것과 같다 (BodySheetController.save)
// history는 true나 false로 보내거나 뺀다 (null이나 글자면 칸 문구 없이 400 INVALID_REQUEST. consent, accept와 같다. 앱은 늘 true나 false를 보낸다)
@Getter
@Setter
public class AppSheetForm extends BodyCompForm {

    private String read;
    private boolean history;
}
