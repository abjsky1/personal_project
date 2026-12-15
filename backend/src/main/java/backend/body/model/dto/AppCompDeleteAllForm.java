package backend.body.model.dto;

import lombok.Getter;
import lombok.Setter;

// 앱의 체성분 모두 지우기에서 보내는 값 (POST /api/me/body/compositions/delete-all, JM-147)
// 예: {"confirm":true}. 웹 몸 화면의 "체성분 측정 N개를 모두 지울게요" 확인 칸과 같다. 빼거나 false면 지우지 않고 그 칸의 문구를 준다
// 레코드가 아니라 getter가 있는 클래스로 둔다: 칸의 문구를 BindingResult.rejectValue로 달 때 칸의 값을 getter로 읽는다
@Getter
@Setter
public class AppCompDeleteAllForm {

    private boolean confirm;
}
