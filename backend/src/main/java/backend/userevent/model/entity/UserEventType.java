package backend.userevent.model.entity;

// 기록의 종류. 지금은 회원의 가입, 로그인, 비밀번호 찾기, 계정 화면의 일이고, 글, 댓글, 좋아요 같은 쓰기는 로그를 다 남기는 일(다음 이슈)에서 더한다
// failure: 남이 얼마든지 만들 수 있는 종류라 하루에 받는 줄 수를 막는다 (UserEventRecorder)
// label: 마이페이지의 로그인 기록(계정 화면)에 보이는 이름
public enum UserEventType {

    // 코드를 확인해 회원이 됐다 (바로 뒤에 LOGIN이 한 줄 더 생긴다)
    SIGNUP(false , "가입"),
    // 로그인했다 (가입을 마친 바로 뒤의 로그인도)
    LOGIN(false , "로그인"),
    // 비밀번호가 틀렸거나 없는 아이디다 (없는 아이디면 회원 번호가 비어 있다).
    // 비밀번호를 맞춰 보는 사이 비밀번호 찾기로 새 비밀번호가 정해진 때도 이것이다 (옛 비밀번호가 됐다)
    LOGIN_WRONG(true , "로그인 비밀번호 틀림"),
    // 10번째로 틀려서 이 요청이 로그인을 막았다 (안내 메일을 보낸 요청). 계정 화면에서 10번째로 틀려도 이것이다
    LOGIN_BLOCKED(false , "10번 틀려 로그인 막힘"),
    // 이미 막힌 회원이 로그인하려 했다 (비밀번호를 대 보지 않았다). 막힌 뒤 계정 화면에서 비밀번호를 넣어도 이것이다
    LOGIN_REFUSED(true , "막힌 뒤 비밀번호를 넣음"),
    // 로그아웃했다
    LOGOUT(false , "로그아웃"),
    // 비밀번호 찾기를 시작했다 (코드 메일을 보냈다). 아이디와 이메일이 맞는 회원이 없으면 회원 번호가 비어 있다
    PASSWORD_FIND(true , "비밀번호 찾기 메일"),
    // 비밀번호 찾기로 새 비밀번호를 정했다. 그 회원의 로그인을 모두 끊고, 바로 뒤에 이 브라우저의 LOGIN이 한 줄 더 생긴다
    PASSWORD_RESET(false , "비밀번호 찾기로 새 비밀번호"),
    // 계정 화면 (12-07, JM-114 넷째 조각). 바꾼 값(닉네임, 번호)은 남기지 않는다: 회원 줄에 있고, 탈퇴하면 함께 지워진다
    NICKNAME_CHANGE(false , "닉네임 바꿈"),
    PHONE_CHANGE(false , "휴대폰 번호 바꿈"),
    // 지금 비밀번호를 넣고 새 비밀번호로 바꿨다. 이 브라우저만 남기고 다른 로그인을 모두 끊는다
    PASSWORD_CHANGE(false , "비밀번호 바꿈"),
    // 계정 화면(비밀번호 바꾸기, 탈퇴)에서 넣은 지금 비밀번호가 틀렸다. 로그인과 같이 센다 (10번째면 LOGIN_BLOCKED)
    PASSWORD_CHECK_WRONG(true , "계정 화면에서 비밀번호 틀림"),
    // 이 브라우저만 남기고 다른 기기의 로그인을 모두 끊었다
    LOGOUT_OTHERS(false , "다른 기기 모두 로그아웃"),
    // 탈퇴했다. 회원 줄은 지워지고 이 기록들은 회원 번호와 함께 남는다 (운영자 결정 12-07: 기록은 지우지 않는다)
    WITHDRAW(false , "탈퇴");

    private final boolean failure;
    private final String label;

    UserEventType(boolean failure , String label){
        this.failure = failure;
        this.label = label;
    }

    public boolean isFailure(){
        return failure;
    }

    public String getLabel(){
        return label;
    }
}
