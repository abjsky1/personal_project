package backend.mail.model.entity;

// 우리가 보내는 메일의 종류 (JM-114). 보낼 때 SES 꼬리표(kind)로 붙여서, 반송과 스팸 신고 알림이 어느 메일의 것인지 mail_events에 남긴다
// 꼬리표 값은 영문, 숫자, 밑줄만 된다 (SES 규칙). 이름을 바꾸면 이미 남은 줄과 달라지므로 바꾸지 않는다
public enum MailKind {

    SIGNUP_CODE("가입 코드"),
    ALREADY_MEMBER("이미 가입"),
    LOGIN_BLOCKED("로그인 막힘"),
    // 아이디 찾기: 가입한 이메일이면 아이디를, 아니면 가입한 계정이 없다는 안내를 보낸다 (어느 쪽이든 한 통)
    FIND_ID("아이디 찾기"),
    FIND_ID_NONE("아이디 찾기, 계정 없음"),
    // 비밀번호 찾기: 아이디와 이메일이 맞으면 코드를, 아니면 맞는 계정이 없다는 안내를 보낸다
    PASSWORD_CODE("비밀번호 코드"),
    PASSWORD_NONE("비밀번호 찾기, 계정 없음"),
    // 관리자 화면에서 SES 시험 주소(메일박스 시뮬레이터)로 보낸 메일
    TEST("시험");

    // 관리자 화면에 보이는 이름
    private final String label;

    MailKind(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }
}
