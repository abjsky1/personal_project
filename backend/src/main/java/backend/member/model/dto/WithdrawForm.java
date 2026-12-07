package backend.member.model.dto;

import jakarta.validation.constraints.NotBlank;

// 탈퇴: 지금 비밀번호를 한 번 더 넣는다 (운영자 결정 12-07: 로그인한 채 두고 간 기기에서 남이 탈퇴시키지 못하게)
public class WithdrawForm {

    @NotBlank(message = "비밀번호를 넣어 주세요.")
    private String password;

    public String getPassword(){
        return password;
    }

    public void setPassword(String password){
        this.password = password;
    }
}
