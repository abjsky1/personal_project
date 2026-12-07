package backend.member.model.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 아이디 찾기 화면의 form에서 보낸 값 (기획서 20.7)
public class FindIdForm {

    @NotNull(message = "이메일을 입력해 주세요.")
    @Size(max = 254 , message = "이메일이 너무 길어요.")
    @Pattern(regexp = SignupForm.EMAIL , message = "이메일 주소를 확인해 주세요.")
    private String email;

    public String getEmail(){
        return email;
    }

    public void setEmail(String email){
        this.email = email;
    }
}
