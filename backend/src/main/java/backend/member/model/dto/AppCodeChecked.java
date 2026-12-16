package backend.member.model.dto;

// 앱의 비밀번호 찾기에서 코드를 맞힌 답 (POST /api/find/password/code, JM-155)
// 예: {"ticket":"0~9와 a~f로 된 64글자","loginId":"jjikmuk"}
// ticket: 새 찾기표. 코드를 맞히면 표를 새것으로 바꾼다 (웹과 같다, FindAccountService.confirm). 새 비밀번호를 정할 때 이 값을 보낸다
// loginId: 새 비밀번호를 정할 아이디 (웹의 새 비밀번호 화면처럼 "아이디 ...의 새 비밀번호를 정해요."에 쓴다)
public record AppCodeChecked(String ticket , String loginId) {

    // 어디선가 이 값을 로그에 남겨도 표가 보이지 않게 가린다
    @Override
    public String toString(){
        return "AppCodeChecked[ticket=(가림), loginId=" + loginId + "]";
    }
}
