package backend.member.web;

import backend.common.error.ErrorCode;
import backend.member.service.LoginService;

// 로그인에 실패했을 때의 문구 (JM-136): 웹 로그인 화면(LoginController)과 앱 로그인 API(AppLoginApiController)가 함께 써서 늘 같은 말을 한다
// 틀림과 너무 잦음의 문구는 오류 코드(ErrorCode의 LOGIN_FAILED, TOO_MANY_LOGINS)에 한 번만 적고, 여기서는 남은 횟수만 붙인다.
// 막힘의 문구는 횟수(LoginService.MAX_FAILURES)를 넣어 여기서 만든다 (횟수를 바꿔도 웹, 앱, 계정 화면이 같은 수를 말하게)
// final class와 private 생성자: static 메서드만 부르는 도구 모음 (MemberFormToken과 같다)
public final class LoginMessages {

    private LoginMessages(){
    }

    // 아이디나 비밀번호가 틀렸을 때. 막히기 3번 전부터 남은 횟수를 붙인다 (LoginService.WARN_LEFT)
    // 남은 횟수를 알리면 그 아이디가 있다는 것이 드러난다. 그래도 알린다: 한 아이디에 7번을 틀려야 하고(IP마다 1분 30번) 그 계정에 틀린 횟수가 남는다.
    // 가입 화면도 IP마다 정한 횟수 안에서 "쓰는 아이디"를 알려 준다 (JM-156, MemberLimiter.trySignupStart)
    // left: 막히기까지 남은 횟수. 없는 아이디이거나 맞춰 보는 사이 비밀번호가 바뀐 경우는 -1이라 붙이지 않는다
    public static String wrong(int left){
        String message = ErrorCode.LOGIN_FAILED.getMessage();
        if(left > 0 && left <= LoginService.WARN_LEFT){
            return message + " " + left + "번 더 틀리면 로그인이 막혀요.";
        }
        return message;
    }

    // 이어서 틀려 로그인이 막혔을 때 (LoginService.MAX_FAILURES번)
    public static String locked(){
        return "비밀번호를 " + LoginService.MAX_FAILURES
                + "번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요.";
    }
}
