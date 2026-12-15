package backend.visit.model.entity;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 사용자 흐름(JM-92)에 남기는 화면. 주소의 경로로 정한다 (Controller의 화면 주소와 같다, 기획서 13절)
// UPLOAD만 화면이 아니라 글 올리기다: POST /posts가 새 글로 넘어간 것. 올리기까지 간 방문을 세려고 남긴다
// 새 화면을 만들면 여기에 더한다. 더하지 않으면 PageFlowTest가 실패한다 (사용자 화면의 주소를 모두 훑어 본다)
public enum Screen {

    FEED("/"),
    // 검색 결과 (JM-52). 검색어는 남기지 않는다: 화면 이름과 쪽 번호만
    SEARCH("/search"),
    POST("/posts/(\\d{1,18})"),
    POST_NEW("/posts/new"),
    UPLOAD(null),
    NOTICE_LIST("/notice"),
    NOTICE("/notice/(\\d{1,18})"),
    FEEDBACK_LIST("/feedback"),
    FEEDBACK("/feedback/(\\d{1,18})"),
    FEEDBACK_NEW("/feedback/new"),
    // 회원 (JM-114). 누가 로그인했는지는 남기지 않는다: 화면 이름만
    SIGNUP("/signup"),
    SIGNUP_CODE("/signup/code"),
    LOGIN("/login"),
    FIND_ID("/find/id"),
    FIND_PASSWORD("/find/password"),
    FIND_PASSWORD_CODE("/find/password/code"),
    FIND_PASSWORD_NEW("/find/password/new"),
    ACCOUNT("/me/account"),
    // 계정 화면 (12-07, JM-114 넷째 조각)
    ACCOUNT_PASSWORD("/me/account/password"),
    ACCOUNT_LOGINS("/me/account/logins"),
    ACCOUNT_WITHDRAW("/me/account/withdraw"),
    // 끼니 알림 설정 (JM-120). 고른 시각과 기기는 남기지 않는다: 화면 이름만
    ACCOUNT_REMINDERS("/me/account/reminders"),
    WITHDRAWN("/me/account/withdrawn"),
    // 마이페이지의 내 글 (JM-115)
    MY_POSTS("/me/posts"),
    // 마이페이지의 내 기록 (JM-51). 보는 날(?date=)은 남기지 않는다: 경로만 본다
    MY_DAYS("/me/days"),
    // 마이페이지의 몸 (JM-116). 넣은 몸 정보는 남기지 않는다: 화면 이름만
    MY_BODY("/me/body"),
    // 체성분 직접 입력과 측정 하나 (JM-118). 측정 번호는 남기지 않는다: 괄호가 없어 화면 이름만 (글 번호 칸에 넣지 않게)
    MY_BODY_COMP_NEW("/me/body/compositions/new"),
    MY_BODY_COMP("/me/body/compositions/\\d{1,18}"),
    // 결과지 사진으로 넣기와 그 확인 화면 (JM-119). 확인 화면 주소의 읽기 열쇠(?read=)는 경로가 아니라서 남지 않는다
    MY_BODY_SHEET("/me/body/compositions/photo"),
    PRIVACY("/privacy"),
    TERMS("/terms");

    // 경로 전체가 이 모양이어야 그 화면이다. 괄호 안은 글 번호 (18자리까지: long에 들어가는 길이)
    private final Pattern path;

    Screen(String path){
        this.path = path == null ? null : Pattern.compile(path);
    }

    // 경로(예: /posts/7)가 어느 화면인지와 주소 안의 글 번호. 화면이 아니면 null
    // 지금 받은 화면과, Referer로 본 바로 앞 화면을 같은 규칙으로 찾는다
    public static Match match(String path){
        if(path == null){
            return null;
        }
        for(Screen screen : values()){
            if(screen.path == null){
                continue;
            }
            Matcher matcher = screen.path.matcher(path);
            if(matcher.matches()){
                return new Match(screen , matcher.groupCount() > 0 ? Long.valueOf(matcher.group(1)) : null);
            }
        }
        return null;
    }

    // 찾은 화면과 주소 안의 글 번호 (번호가 없는 화면이면 null)
    public record Match(Screen screen , Long id) {
    }
}
