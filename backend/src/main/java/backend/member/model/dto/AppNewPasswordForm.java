package backend.member.model.dto;

// 앱의 비밀번호 찾기에서 새 비밀번호를 정할 때 보내는 값 (JM-155)
// 예: {"ticket":"코드를 맞힌 답으로 받은 찾기표","password":"새 비밀번호","passwordAgain":"새 비밀번호"}
// 칸 검사는 웹의 새 비밀번호 화면과 같다 (NewPasswordForm: 8~64자, 72바이트, 두 칸이 같은지). keep은 보내지 않는다 (앱의 로그인은 늘 30일)
public class AppNewPasswordForm extends NewPasswordForm {

    private String ticket;

    public String getTicket(){
        return ticket;
    }

    public void setTicket(String ticket){
        this.ticket = ticket;
    }

    // 어디선가 이 값을 로그에 남겨도 표와 비밀번호가 보이지 않게 가린다
    @Override
    public String toString(){
        return "AppNewPasswordForm[ticket=(가림), password=(가림)]";
    }
}
