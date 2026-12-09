package backend.member.model.dto;

// 앱 로그인에서 보내는 값 (POST /api/login, JM-136). 예: {"loginId":"jjikmuk1","password":"비밀번호"}
// 웹의 LoginForm처럼 검사 규칙을 두지 않는다: 빈 칸이나 규칙에 어긋난 값도 "아이디나 비밀번호가 맞지 않아요"로 똑같이 답한다
// (앱은 빈 칸이면 보내지 않고 칸 아래에 알린다). 로그인 유지 칸은 없다: 앱은 늘 30일 유지한다
public record AppLoginForm(String loginId , String password) {

    // record가 저절로 만드는 toString은 모든 칸을 그대로 적는다. 어디선가 이 값을 로그에 남겨도 보이지 않게 두 칸 모두 가린다
    // 아이디도 가리는 이유: 아이디 칸에 비밀번호를 잘못 넣는 사람이 있어서 넣은 아이디도 남기지 않는다 (LoginService와 같은 판단).
    // Spring은 디버그 로그를 켜면 받은 본문을 toString으로 적는다 (JM-136 검토)
    @Override
    public String toString(){
        return "AppLoginForm[loginId=(가림), password=(가림)]";
    }
}
