package backend.member.model.dto;

import java.nio.charset.StandardCharsets;

import backend.member.web.MemberNicknames;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 가입 화면의 form에서 보낸 값 (기획서 20.7)
public class SignupForm {

    // 이메일 모양 (아이디 찾기와 비밀번호 찾기의 form도 쓴다)
    // 영문, 숫자와 몇 가지 기호만 받는다. 모양이 비슷한 다른 나라 글자로 남의 이메일처럼 보이게 만드는 것을 막는다
    // [^...]{1,64}@: 앞부분 / (이름.)+이름: 도메인은 점이 하나 이상
    public static final String EMAIL = "[A-Za-z0-9._%+\\-]{1,64}@([A-Za-z0-9]([A-Za-z0-9\\-]*[A-Za-z0-9])?\\.)+[A-Za-z]{2,}";

    // 아이디 모양 (로그인도 쓴다: 이 모양이 아닌 값은 회원일 수 없어서 틀린 횟수를 세지 않는다, LoginService)
    public static final String LOGIN_ID = "[a-z0-9]{4,20}";

    @NotNull(message = "아이디를 입력해 주세요.")
    @Pattern(regexp = LOGIN_ID , message = "아이디는 영문 소문자와 숫자 4~20자로 정해 주세요.")
    private String loginId;

    @NotNull(message = "이메일을 입력해 주세요.")
    @Size(max = 254 , message = "이메일이 너무 길어요.")
    @Pattern(regexp = EMAIL , message = "이메일 주소를 확인해 주세요.")
    private String email;

    @NotNull(message = "비밀번호는 8자 이상으로 정해 주세요.")
    @Size(min = 8 , max = 64 , message = "비밀번호는 8~64자로 정해 주세요.")
    private String password;

    @NotBlank(message = "닉네임을 입력해 주세요.")
    @Size(max = 20 , message = "닉네임은 20자까지 쓸 수 있어요.")
    @Pattern(regexp = MemberNicknames.ALLOWED , message = MemberNicknames.ALLOWED_MESSAGE)
    private String nickname;

    @AssertTrue(message = "만 14세 이상만 가입할 수 있어요.")
    private boolean over14;

    // BCrypt는 72바이트까지만 읽는다 (한글은 한 글자가 3바이트라 24자). 넘으면 뒤쪽 글자가 무시되므로 받지 않는다
    // 이름이 is로 시작하는 메서드라서 검사할 때 passwordFits라는 칸처럼 다뤄진다
    @AssertTrue(message = "비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.")
    public boolean isPasswordFits(){
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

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

    public String getPassword(){
        return password;
    }

    public void setPassword(String password){
        this.password = password;
    }

    public String getNickname(){
        return nickname;
    }

    public void setNickname(String nickname){
        this.nickname = nickname;
    }

    public boolean isOver14(){
        return over14;
    }

    public void setOver14(boolean over14){
        this.over14 = over14;
    }
}
