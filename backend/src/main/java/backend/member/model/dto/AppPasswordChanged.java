package backend.member.model.dto;

// 앱의 비밀번호 바꾸기의 답 (POST /api/me/account/password, JM-154)
// 예: {"token":"0~9와 a~f로 된 64글자","nickname":"찍먹러","notice":"비밀번호를 바꿨어요. 다른 기기의 로그인은 모두 끊었어요."}
// 비밀번호를 바꾸면 이 회원의 로그인이 모두 끝난다 (앱이 보낸 로그인 값도). 서버는 이 앱에 새 로그인을 하나 만들어 그 값을 준다 (웹은 새 쿠키를 준다)
// token: 새 로그인 값 (30일. 앱은 기기에 둔 값을 이것으로 바꾼다), nickname: 지금 닉네임, notice: 웹 계정 화면의 알림과 같은 문구
public record AppPasswordChanged(String token , String nickname , String notice) {

    // 어디선가 이 값을 로그에 남겨도 로그인 값이 보이지 않게 가린다 (AppLoggedIn과 같다)
    @Override
    public String toString(){
        return "AppPasswordChanged[token=(가림), nickname=" + nickname + ", notice=" + notice + "]";
    }
}
