package backend.member.model.dto;

// 앱의 가입과 비밀번호 찾기에서 코드를 넣거나 다시 받을 때 보내는 값 (JM-155)
// 예: {"ticket":"0~9와 a~f로 된 64글자","code":"123456"}. 다시 받을 때는 ticket만 보낸다
// ticket: 가입을 시작하거나 비밀번호 찾기를 시작한 답으로 받은 값 (웹은 쿠키 jm_signup, jm_reset에 두는 값). 모양은 서비스가 본다 (MemberTokens.isToken)
// code: 메일로 받은 6자리 코드 (앞뒤 빈칸은 서비스가 뗀다)
// 칸 검사는 없다: 빈 값이나 틀린 값은 웹과 같이 서비스가 코드 틀림이나 가입 없음으로 답한다
public class AppTicketForm {

    private String ticket;
    private String code;

    public String getTicket(){
        return ticket;
    }

    public void setTicket(String ticket){
        this.ticket = ticket;
    }

    public String getCode(){
        return code;
    }

    public void setCode(String code){
        this.code = code;
    }

    // 어디선가 이 값을 로그에 남겨도 표와 코드가 보이지 않게 가린다
    @Override
    public String toString(){
        return "AppTicketForm[ticket=(가림), code=(가림)]";
    }
}
