package backend.member.model.dto;

import backend.member.service.PhoneNumbers;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Pattern;

// 계정 화면의 휴대폰 번호 (선택). 비워서 보내면 번호를 지운다
public class PhoneForm {

    @Pattern(regexp = PhoneNumbers.INPUT , message = "휴대폰 번호는 숫자와 하이픈(-)으로 적어 주세요.")
    private String phone;

    // 이름이 is로 시작해서 검사할 때 phoneValid라는 칸처럼 다뤄진다
    @AssertTrue(message = "휴대폰 번호를 확인해 주세요. 예: 010-1234-5678")
    public boolean isPhoneValid(){
        return phone == null || !phone.matches(PhoneNumbers.INPUT) || PhoneNumbers.valid(phone);
    }

    public String getPhone(){
        return phone;
    }

    public void setPhone(String phone){
        this.phone = phone;
    }
}
