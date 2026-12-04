package backend.member.model.dto;

// 로그인 화면의 form에서 보낸 값. 검사 규칙(@Size 등)을 두지 않는다: 규칙에 어긋난 값도 "아이디나 비밀번호가 맞지 않다"로 똑같이 답한다
public class LoginForm {

    private String loginId;

    private String password;

    // 로그인 유지 (처음부터 체크되어 있다). 끄면 브라우저를 닫을 때 풀린다
    private boolean keep = true;

    public String getLoginId(){
        return loginId;
    }

    public void setLoginId(String loginId){
        this.loginId = loginId;
    }

    public String getPassword(){
        return password;
    }

    public void setPassword(String password){
        this.password = password;
    }

    public boolean isKeep(){
        return keep;
    }

    public void setKeep(boolean keep){
        this.keep = keep;
    }
}
