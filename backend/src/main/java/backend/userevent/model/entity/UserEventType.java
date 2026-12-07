// 서버에서 일어난 일의 기록(user_events, JM-114)을 두는 패키지
package backend.userevent.model.entity;

// 기록의 종류. 지금은 회원의 가입과 로그인과 비밀번호 찾기만이고, 글, 댓글, 좋아요 같은 쓰기는 로그를 다 남기는 일(다음 이슈)에서 더한다
// failure: 남이 얼마든지 만들 수 있는 종류라 하루에 받는 줄 수를 막는다 (UserEventRecorder)
public enum UserEventType {

    // 코드를 확인해 회원이 됐다 (바로 뒤에 LOGIN이 한 줄 더 생긴다)
    SIGNUP(false),
    // 로그인했다 (가입을 마친 바로 뒤의 로그인도)
    LOGIN(false),
    // 비밀번호가 틀렸거나 없는 아이디다 (없는 아이디면 회원 번호가 비어 있다).
    // 비밀번호를 맞춰 보는 사이 비밀번호 찾기로 새 비밀번호가 정해진 때도 이것이다 (옛 비밀번호가 됐다)
    LOGIN_WRONG(true),
    // 10번째로 틀려서 이 요청이 로그인을 막았다 (안내 메일을 보낸 요청)
    LOGIN_BLOCKED(false),
    // 이미 막힌 회원이 로그인하려 했다 (비밀번호를 대 보지 않았다)
    LOGIN_REFUSED(true),
    // 로그아웃했다
    LOGOUT(false),
    // 비밀번호 찾기를 시작했다 (코드 메일을 보냈다). 아이디와 이메일이 맞는 회원이 없으면 회원 번호가 비어 있다
    PASSWORD_FIND(true),
    // 비밀번호 찾기로 새 비밀번호를 정했다. 그 회원의 로그인을 모두 끊고, 바로 뒤에 이 브라우저의 LOGIN이 한 줄 더 생긴다
    PASSWORD_RESET(false);

    private final boolean failure;

    UserEventType(boolean failure){
        this.failure = failure;
    }

    public boolean isFailure(){
        return failure;
    }
}
