package backend.member.model.dto;

// 앱 로그인의 답 (POST /api/login, JM-136). 예: {"token":"0~9와 a~f로 된 64글자","nickname":"찍먹러"}
// token: 로그인 값. 웹의 jm_login 쿠키 값과 같은 것이다. 앱은 기기의 안전한 저장소(iOS 키체인, 안드로이드 키스토어)에 두고,
//   요청마다 머리글 Authorization: Bearer로 싣는다 (AppLoginReader). 서버에는 이 값의 SHA-256만 남는다 (member_logins)
// nickname: 지금 닉네임 (앱의 마이페이지에 보인다)
public record AppLoggedIn(String token , String nickname) {

    // 어디선가 이 값을 로그에 남겨도 로그인 값이 보이지 않게 가린다 (record의 toString은 모든 칸을 그대로 적는다)
    @Override
    public String toString(){
        return "AppLoggedIn[token=(가림), nickname=" + nickname + "]";
    }
}
