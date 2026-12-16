package backend.member.model.dto;

// 앱의 가입이나 비밀번호 찾기를 시작한 답 (POST /api/signup, POST /api/find/password, JM-155)
// 예: {"ticket":"0~9와 a~f로 된 64글자","email":"jjikmuk@example.com"}
// ticket: 이 가입이나 찾기의 표. 웹의 쿠키(jm_signup, jm_reset)와 같은 값이고, 서버에는 SHA-256만 남는다.
//   앱은 화면에만 두고(휴대폰의 보관함에는 남기지 않는다) 코드를 넣을 때와 다시 받을 때 보낸다
// email: 메일을 보낸 주소 (서버가 소문자로 맞춘 값. 웹의 코드 화면처럼 "...로 6자리 코드를 보냈어요."에 쓴다)
public record AppCodeSent(String ticket , String email) {

    // 어디선가 이 값을 로그에 남겨도 표가 보이지 않게 가린다 (AppLoggedIn과 같다)
    @Override
    public String toString(){
        return "AppCodeSent[ticket=(가림), email=" + email + "]";
    }
}
