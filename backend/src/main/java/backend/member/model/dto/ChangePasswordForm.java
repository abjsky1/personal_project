package backend.member.model.dto;

import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// 계정 화면의 비밀번호 바꾸기: 지금 비밀번호와 새 비밀번호 둘. 새 비밀번호의 규칙은 가입, 비밀번호 찾기(NewPasswordForm)와 같다
public class ChangePasswordForm {

    @NotBlank(message = "지금 비밀번호를 넣어 주세요.")
    private String currentPassword;

    @NotNull(message = "비밀번호는 8자 이상으로 정해 주세요.")
    @Size(min = 8 , max = 64 , message = "비밀번호는 8~64자로 정해 주세요.")
    private String password;

    // 한 번 더 적은 새 비밀번호
    private String passwordAgain;

    // BCrypt는 72바이트까지만 읽는다 (SignupForm.isPasswordFits와 같다)
    @AssertTrue(message = "비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.")
    public boolean isPasswordFits(){
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @AssertTrue(message = "두 비밀번호가 달라요. 같게 적어 주세요.")
    public boolean isPasswordSame(){
        return password == null || password.equals(passwordAgain);
    }

    public String getCurrentPassword(){
        return currentPassword;
    }

    public void setCurrentPassword(String currentPassword){
        this.currentPassword = currentPassword;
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
}
