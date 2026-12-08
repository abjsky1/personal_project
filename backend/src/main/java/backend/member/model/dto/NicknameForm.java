package backend.member.model.dto;

import backend.member.web.MemberNicknames;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 계정 화면의 닉네임 바꾸기. 글자 규칙은 가입(SignupForm)과 같다
public class NicknameForm {

    @NotBlank(message = "닉네임을 입력해 주세요.")
    @Size(max = 20 , message = "닉네임은 20자까지 쓸 수 있어요.")
    @Pattern(regexp = MemberNicknames.ALLOWED , message = MemberNicknames.ALLOWED_MESSAGE)
    private String nickname;

    public String getNickname(){
        return nickname;
    }

    public void setNickname(String nickname){
        this.nickname = nickname;
    }
}
