package backend.member.model.dto;

import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// 비밀번호 찾기의 둘째 화면(새 비밀번호)에서 보낸 값. 비밀번호 규칙은 가입(SignupForm)과 같다
public class NewPasswordForm {

    @NotNull(message = "비밀번호는 8자 이상으로 정해 주세요.")
    @Size(min = 8 , max = 64 , message = "비밀번호는 8~64자로 정해 주세요.")
    private String password;

    // 한 번 더 적은 새 비밀번호 (화면을 보지 않고 정하는 것이라 잘못 친 것을 잡는다)
    private String passwordAgain;

    // 바꾼 뒤 이 브라우저의 로그인 유지 (로그인 화면과 같이 켜 둔다)
    private boolean keep = true;

    // SignupForm.isPasswordFits와 같다 (BCrypt는 72바이트까지만 읽는다)
    @AssertTrue(message = "비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.")
    public boolean isPasswordFits(){
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    // 이름이 is로 시작해서 검사할 때 passwordSame이라는 칸처럼 다뤄진다
    @AssertTrue(message = "두 비밀번호가 달라요. 같게 적어 주세요.")
    public boolean isPasswordSame(){
        return password == null || password.equals(passwordAgain);
    }

    public String getPassword(){
        return password;
    }

    public void setPassword(String password){
        this.password = password;
    }

    public String getPasswordAgain(){
        return passwordAgain;
    }

    public void setPasswordAgain(String passwordAgain){
        this.passwordAgain = passwordAgain;
    }

    public boolean isKeep(){
        return keep;
    }

    public void setKeep(boolean keep){
        this.keep = keep;
    }
}
