package backend.member.model.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 비밀번호 찾기 화면의 form에서 보낸 값 (기획서 20.7)
// 아이디는 모양을 보지 않는다 (로그인 화면과 같다): 맞는 회원이 없으면 그냥 맞는 계정이 없는 것이다
public class FindPasswordForm {

    @NotBlank(message = "아이디를 입력해 주세요.")
    @Size(max = 20 , message = "아이디는 20자까지예요.")
    private String loginId;

    @NotNull(message = "이메일을 입력해 주세요.")
    @Size(max = 254 , message = "이메일이 너무 길어요.")
    @Pattern(regexp = SignupForm.EMAIL , message = "이메일 주소를 확인해 주세요.")
    private String email;

    public String getLoginId(){
        return loginId;
    }

    public void setLoginId(String loginId){
        this.loginId = loginId;
    }

    public String getEmail(){
        return email;
    }

    public void setEmail(String email){
        this.email = email;
    }
}
