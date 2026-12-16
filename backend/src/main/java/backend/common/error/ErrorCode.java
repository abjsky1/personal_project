// 에러 응답과 관련된 공통 코드를 두는 패키지
package backend.common.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

// 에러 종류 목록
// 에러마다 "코드 이름 + HTTP 상태 + 사용자에게 보여 줄 기본 메시지"를 한곳에 모아 둔다.
// → 같은 에러는 어디서 나든 같은 상태, 메시지로 응답하고, 프론트는 코드 이름(NOT_FOUND 등)으로 에러를 구분한다.
//
// enum: 정해진 값 몇 개만 가질 수 있는 타입. 아래 이름 하나하나가 ErrorCode 객체다.
// 기능을 만들면서 필요한 에러를 여기에 추가한다. (예: 댓글이 생기면 COMMENT_NOT_FOUND)
public enum ErrorCode {

    // ---- 공통 ----
    // 400: 요청 형식이 잘못됨 (값 누락, 주소의 숫자 자리에 글자가 오는 경우 등)
    INVALID_REQUEST(HttpStatus.BAD_REQUEST , "요청 내용이 올바르지 않습니다."),
    // 404: 없는 주소로 요청함
    NOT_FOUND(HttpStatus.NOT_FOUND , "요청한 주소를 찾을 수 없습니다."),
    // 405: 주소는 있지만 그 방식(GET, POST 등)은 지원하지 않음
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED , "지원하지 않는 요청 방식입니다."),
    // 413: 업로드한 파일이 너무 큼 (application.properties의 max-file-size)
    FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE , "사진은 10MB까지 올릴 수 있습니다."),
    // 413: 앱 API의 요청 본문이 한도(64KB)를 넘음 (ApiBodyLimitInterceptor, JM-129)
    REQUEST_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE , "요청 내용이 너무 큽니다."),
    // 500: 서버 코드에서 예상하지 못한 예외가 남 (원인은 사용자에게 보내지 않고 로그로만 남긴다)
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR , "서버에 문제가 생겼습니다. 잠시 후 다시 시도해 주세요."),

    // ---- 게시글 ----
    // 404: 없는 글이거나 삭제된 글
    POST_NOT_FOUND(HttpStatus.NOT_FOUND , "게시글을 찾을 수 없습니다."),
    // 403: 삭제하거나 메모를 고치거나 분석을 확정할 때 입력한 비밀번호가 다름
    INVALID_PASSWORD(HttpStatus.FORBIDDEN , "비밀번호가 맞지 않습니다."),
    // 429: 같은 글(댓글, 피드백)에 틀린 비밀번호를 너무 많이 넣음 (JM-141, GuestPasswords). IP가 아니라 번호마다 센다
    // (한도 숫자는 설정으로 바뀔 수 있어서 메시지에 숫자를 넣지 않는다)
    TOO_MANY_PASSWORD_TRIES(HttpStatus.TOO_MANY_REQUESTS , "비밀번호를 여러 번 틀렸습니다. 잠시 후 다시 해 주세요."),
    // 503: 비회원 비밀번호의 해시 계산이 한꺼번에 몰려 차례가 오지 않음 (JM-141, GuestPasswords)
    PASSWORD_CHECK_BUSY(HttpStatus.SERVICE_UNAVAILABLE , "지금 요청이 많아 처리하지 못했습니다. 잠시 후 다시 해 주세요."),
    // 403: 회원의 글을 그 회원이 아닌 사람이 고치거나 지우려 함 (로그인하지 않았거나 다른 회원, JM-115)
    NOT_POST_OWNER(HttpStatus.FORBIDDEN , "이 글을 쓴 회원으로 로그인해야 할 수 있습니다."),
    // 409: 사진을 가린 글이 아닌데 올리려 함 (음식으로 본 글, 이미 올린 글. 관리자 화면과 운영자 API의 사진 올리기, JM-80)
    POST_NOT_HELD(HttpStatus.CONFLICT , "검토 중인 사진이 아닙니다."),
    // ---- 보관함 (JM-132, 관리자 화면) ----
    // 409: 작성자가 지운 글을 되돌리려 함. 되돌리기는 운영자가 지운 글만 된다
    POST_NOT_RESTORABLE(HttpStatus.CONFLICT , "작성자가 지운 글은 되돌릴 수 없습니다."),
    // 409: 주인이 탈퇴한 나만 보기 글을 되돌리려 함. 되돌려도 아무도 볼 수 없다 (JM-115의 탈퇴가 회원 번호를 비운 글)
    POST_OWNER_LEFT(HttpStatus.CONFLICT , "주인이 탈퇴한 나만 보기 글은 되돌리지 않습니다. 되돌려도 아무도 볼 수 없습니다."),
    // 409: 완전 삭제하려는 글을 AI가 아직 처리하고 있음 (분석, 태그 채우기, 직접 적기)
    POST_AI_WORKING(HttpStatus.CONFLICT , "AI가 아직 이 글을 처리하고 있습니다. 몇 분 뒤 다시 해 주세요."),
    // 502: 완전 삭제하다가 사진 파일을 지우지 못함 (S3 권한이 없거나 S3에 닿지 않음). DB를 되돌려서 글은 보관함에 그대로 있다
    PHOTO_DELETE_FAILED(HttpStatus.BAD_GATEWAY , "사진 파일을 지우지 못해 완전 삭제를 멈췄습니다. 글은 보관함에 그대로 있지만 사진 일부는 이미 지워졌을 수 있으니, 되돌리지 말고 다시 완전 삭제해 주세요."),
    // 429: 글을 너무 자주 올림 (application.properties의 app.rate-limit.upload-*, UploadLimiter, 기획서 7절)
    // (제한 숫자는 설정으로 바뀔 수 있어서 메시지에 숫자를 넣지 않는다)
    // 같은 브라우저에서 1분 동안 너무 자주
    TOO_MANY_UPLOADS(HttpStatus.TOO_MANY_REQUESTS , "업로드가 너무 잦습니다. 잠시 후 다시 올려 주세요."),
    // 같은 브라우저, 또는 같은 IP(와이파이)에서 오늘 올릴 수 있는 횟수를 다 씀 (JM-79)
    TOO_MANY_UPLOADS_TODAY(HttpStatus.TOO_MANY_REQUESTS , "오늘은 더 올릴 수 없습니다. 내일 다시 올려 주세요."),
    // 서비스 전체에서 오늘 받을 수 있는 글 수가 다 참 (JM-79)
    UPLOADS_FULL_TODAY(HttpStatus.TOO_MANY_REQUESTS , "오늘 찍먹에 올라온 사진이 많아 더 받을 수 없습니다. 내일 다시 올려 주세요."),
    // 429: 한 글에 좋아요가 짧은 시간 동안 너무 많이 눌림 (JM-59, app.rate-limit.like-per-post-*). IP가 아니라 글마다 센다
    TOO_MANY_LIKES(HttpStatus.TOO_MANY_REQUESTS , "이 글에 좋아요가 한꺼번에 너무 많이 눌렸습니다. 잠시 후 다시 눌러 주세요."),

    // ---- 분석 확정 (JM-74, 고쳐 쓰는 AI) ----
    // 400: 확정하려고 보낸 값이 맞지 않음 (없는 후보 번호, 범위를 벗어난 양, 비었거나 너무 긴 이름, 음식을 전부 뺌)
    INVALID_CONFIRMATION(HttpStatus.BAD_REQUEST , "확정할 수 없는 값이에요. 양은 1g부터 5,000g까지, 직접 적는 이름은 30자까지 적고, 음식은 하나 이상 남겨 주세요."),
    // 400: 확정하려는 합계가 터무니없이 큼 (칼로리나 영양소의 합계가 10,000을 넘음)
    CONFIRMATION_TOO_LARGE(HttpStatus.BAD_REQUEST , "합계가 너무 커서 확정할 수 없어요. 양을 다시 확인해 주세요."),
    // 400: 고를 후보가 없는 글 ("AI가 바로 확정"으로 올린 글, 분석이 끝나지 않았거나 실패한 글)
    NOT_CONFIRMABLE(HttpStatus.BAD_REQUEST , "이 글은 고쳐서 확정할 수 없습니다."),
    // 409: 이미 확정한 글. 확정은 글마다 한 번뿐이다
    ALREADY_CONFIRMED(HttpStatus.CONFLICT , "이미 확정한 글입니다. 확정은 한 번만 할 수 있습니다."),

    // ---- 직접 적기 (JM-74): 후보에 없는 음식의 이름을 적으면 AI가 한 번 더 계산한다. 글마다 한 번만 쓸 수 있다 ----
    // 409: 이 글은 직접 적기를 이미 씀
    TYPED_ALREADY_USED(HttpStatus.CONFLICT , "직접 적기는 글마다 한 번만 쓸 수 있어요. 후보에서 골라 확정해 주세요."),
    // 400: 직접 적은 글자를 AI가 음식 이름이 아니라고 봄 (AI가 답을 줬으므로 한 번을 쓴 것으로 센다)
    TYPED_NOT_FOOD(HttpStatus.BAD_REQUEST , "직접 적은 이름을 AI가 음식으로 보지 않아서 확정하지 못했어요. 직접 적기는 글마다 한 번이라, 이제 후보에서 골라 확정해 주세요."),
    // 502: AI가 쓸 수 없는 답을 줌 (개수가 다름, 범위를 벗어난 값. 이 경우도 한 번을 쓴 것으로 센다)
    TYPED_AI_FAILED(HttpStatus.BAD_GATEWAY , "AI가 직접 적은 음식을 계산하지 못했어요. 직접 적기는 글마다 한 번이라, 이제 후보에서 골라 확정해 주세요."),
    // 503: AI에게서 답을 받지 못함 (연결 실패, 시간 초과, AI 서버 오류, 오늘 분석 횟수가 다 참). 글의 한 번을 쓴 것으로 세지 않는다
    // (AI를 부른 뒤의 실패는 하루 분석 횟수에는 센다, JM-150)
    TYPED_AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE , "AI가 지금 직접 적은 음식을 계산할 수 없어요. 후보에서 골라 확정하거나, 나중에 다시 적어 주세요."),
    // 409: 같은 글의 앞선 확정이 직접 적은 음식으로 AI의 답을 기다리는 중 (JM-135 검토). 그동안은 다른 확정을 받지 않는다
    TYPED_IN_PROGRESS(HttpStatus.CONFLICT , "직접 적은 음식을 AI가 아직 계산하고 있어요. 잠시 뒤에 새로 고쳐서 확정됐는지 확인해 주세요."),

    // ---- 댓글 ----
    // 404: 없는 댓글이거나 삭제된 댓글 (또는 주소의 글 번호와 맞지 않는 댓글)
    COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND , "댓글을 찾을 수 없습니다."),
    // 403: 회원이 단 댓글을 그 회원이 아닌 사람이 지우려 함 (로그인하지 않았거나 다른 회원, JM-137. 회원의 글과 같다)
    NOT_COMMENT_OWNER(HttpStatus.FORBIDDEN , "이 댓글을 단 회원으로 로그인해야 지울 수 있습니다."),

    // ---- 피드백 ----
    // 404: 없는 피드백이거나 삭제된 피드백
    FEEDBACK_NOT_FOUND(HttpStatus.NOT_FOUND , "피드백을 찾을 수 없습니다."),
    // 403: 회원이 남긴 피드백을 그 회원이 아닌 사람이 지우려 함 (JM-137)
    NOT_FEEDBACK_OWNER(HttpStatus.FORBIDDEN , "이 피드백을 남긴 회원으로 로그인해야 지울 수 있습니다."),
    // 404: 없는 답변이거나 이미 지운 답변 (운영자 API의 답변 삭제, JM-77)
    FEEDBACK_REPLY_NOT_FOUND(HttpStatus.NOT_FOUND , "답변을 찾을 수 없습니다."),

    // ---- 공지 (JM-65) ----
    // 404: notices.json에 없는 공지 번호
    NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND , "공지를 찾을 수 없습니다."),

    // ---- 몸 (JM-147) ----
    // 404: 없는 체성분 측정이거나 다른 회원의 측정 (그사이 웹이나 다른 기기에서 지웠을 때도). 앱의 체성분 API가 쓴다
    // 앱이 이 문구를 그대로 보여 줘서 몸 화면의 다른 문구처럼 해요체로 쓴다 (회원 기능이 꺼진 404 NOT_FOUND와 이름으로 가른다)
    BODY_COMP_NOT_FOUND(HttpStatus.NOT_FOUND , "측정을 찾을 수 없어요. 그사이 지웠을 수 있어요."),
    // 앱의 결과지 사진 읽기 (JM-149). 문구는 웹의 결과지 사진 화면(BodySheetController.read)이 보이는 것과 같다
    // 웹은 화면의 스크립트가 늘 200의 문구를 받지만, 앱 API는 다른 실패처럼 상태와 코드로 가른다
    // 400: 사진이 없거나 4MB를 넘거나 JPEG가 아님 (앱은 회원번호를 가린 JPEG를 만들어 보낸다)
    BODY_SHEET_BAD_PHOTO(HttpStatus.BAD_REQUEST , "사진을 다시 골라 주세요."),
    // 400: AI가 체성분 결과지가 아니라고 답함 (음식 사진, 앱 화면 같은 것)
    BODY_SHEET_NOT_SHEET(HttpStatus.BAD_REQUEST , "체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요."),
    // 429: 오늘 결과지 읽기의 상한이나 AI 분석의 하루 상한에 닿음 (app.body-sheet.daily-limit, app.analysis.daily-limit)
    BODY_SHEET_LIMIT(HttpStatus.TOO_MANY_REQUESTS , "오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요."),
    // 502: AI에게서 쓸 수 있는 답을 받지 못함 (연결 실패, AI 서버 오류, 모양이 다른 답)
    BODY_SHEET_FAILED(HttpStatus.BAD_GATEWAY , "결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요."),
    // 503: 서버 전체에서 결과지를 셋까지만 한꺼번에 읽는데 자리가 없음 (BodySheetService.MAX_READING)
    BODY_SHEET_BUSY(HttpStatus.SERVICE_UNAVAILABLE , "지금 결과지를 읽는 사람이 많아요. 잠시 뒤 다시 해 주세요."),
    // 410: 방금 읽은 값이 서버 메모리에 없음 (읽자마자 다른 곳에서 체성분을 모두 지웠거나 서버가 가득 차 버렸을 때만. 웹의 확인 화면과 같은 문구)
    BODY_SHEET_EXPIRED(HttpStatus.GONE , "읽은 값이 오래되어 지웠어요. 사진을 다시 골라 주세요."),

    // ---- 회원 (JM-114) ----
    // 403: 회원 화면의 form에 숨긴 값이 쿠키와 다름 (오래 열어 둔 화면이거나, 쿠키를 막은 브라우저이거나, 다른 사이트가 보낸 요청)
    FORM_EXPIRED(HttpStatus.FORBIDDEN , "화면이 오래되어 보낼 수 없습니다. 앞 화면을 새로 연 뒤 다시 해 주세요. 쿠키를 막아 두었다면 허용해 주세요."),
    // 로그인의 실패 셋은 웹 로그인 화면(LoginController)과 앱 로그인 API(AppLoginApiController)가 같은 문구로 쓴다 (JM-136)
    // 401: 아이디나 비밀번호가 다름 (없는 아이디도 같은 답이다). 막히기 3번 전부터는 남은 횟수를 붙인다 (LoginMessages.wrong)
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED , "아이디나 비밀번호가 맞지 않아요."),
    // 403: 비밀번호를 이어서 틀려 로그인을 막음 (LoginService.MAX_FAILURES번). 새 비밀번호를 정하면 풀린다
    // 웹과 앱에 보이는 문구는 횟수를 넣어 LoginMessages.locked()가 만든다. 아래는 횟수를 모를 때의 문구다
    LOGIN_LOCKED(HttpStatus.FORBIDDEN , "비밀번호를 여러 번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요."),
    // 429: 같은 IP에서 로그인을 너무 자주 함 (MemberLimiter, app.member.login-per-ip-per-minute. 웹과 앱을 함께 센다)
    TOO_MANY_LOGINS(HttpStatus.TOO_MANY_REQUESTS , "로그인을 너무 자주 했어요. 잠시 후 다시 해 주세요."),
    // 401: 앱이 실어 보낸 로그인 값이 끝났거나 틀림 (30일이 지남, 로그아웃, 웹에서 비밀번호를 바꾸거나 다른 기기를 모두 로그아웃함, 탈퇴. JM-136)
    // 앱은 이 답을 받으면 기기에 둔 로그인 값을 지우고 로그인 전 화면으로 돌아간다
    LOGIN_EXPIRED(HttpStatus.UNAUTHORIZED , "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요."),
    // 앱의 가입과 비밀번호 찾기 (JM-155). 앱이 이 문구를 그대로 보여 줘서 해요체로 쓴다
    // 410: 앱이 보낸 가입표의 가입이 없음 (틀린 값이거나, 이미 가입을 마쳤거나, 그사이 다른 사람이 같은 아이디나 닉네임으로 가입해 지움)
    // 앱은 가입 칸으로 돌아가 이 문구를 보인다. 다른 사람이 먼저 가입한 때는 웹의 가입 화면과 같은 문구를 붙인다 (SignupController.TAKEN_MEANWHILE)
    SIGNUP_GONE(HttpStatus.GONE , "진행 중인 가입이 없어요. 처음부터 다시 해 주세요."),
    // 410: 앱이 보낸 찾기표의 비밀번호 찾기가 없거나, 코드를 맞힌 지 10분이 지남 (그때는 웹과 같은 문구, FindAccountController.VERIFIED_EXPIRED)
    // 앱은 비밀번호 찾기의 첫 칸으로 돌아가 이 문구를 보인다
    FIND_GONE(HttpStatus.GONE , "진행 중인 비밀번호 찾기가 없어요. 처음부터 다시 해 주세요."),
    // 409: 새 비밀번호를 보냈는데 이 찾기가 없음. 이 찾기나 같은 계정의 다른 찾기가 먼저 새 비밀번호를 정해 지워졌다 (두 번 누름, 다른 기기)
    // 웹의 새 비밀번호 화면과 같은 문구다 (FindAccountController.ALREADY_RESET). 앱은 로그인 칸으로 돌아가 이 문구를 보인다
    PASSWORD_ALREADY_RESET(HttpStatus.CONFLICT , "비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요."),

    // ---- 앱 (JM-90) ----
    // 400: 앱 조회 기록(POST /api/posts/{id}/app-view, POST /api/notices/{id}/app-view)에 앱 이름표(User-Agent)가 없거나 모양이 다름
    // (AppAgent, 기획서 19.3)
    INVALID_APP_AGENT(HttpStatus.BAD_REQUEST , "앱 정보(User-Agent)가 올바르지 않습니다."),

    // ---- 운영자 API ----
    // 401: X-Admin-Token 헤더가 없거나 서버의 토큰과 다름
    ADMIN_UNAUTHORIZED(HttpStatus.UNAUTHORIZED , "운영자 인증에 실패했습니다."),
    // 403: 서버에 운영자 토큰이 설정되어 있지 않아 운영자 기능이 꺼져 있음 (개발 PC 등)
    ADMIN_DISABLED(HttpStatus.FORBIDDEN , "운영자 기능이 꺼져 있습니다."),

    // ---- 사진 ----
    // 400: 파일 내용이 JPEG, PNG가 아니거나, 읽을 수 없는 사진 (확장자만 바꾼 파일, 아이폰 HEIC 등)
    INVALID_IMAGE(HttpStatus.BAD_REQUEST , "JPEG 또는 PNG 사진만 올릴 수 있습니다."),
    // 400: 화소 수가 너무 많은 사진 (서버 메모리를 지키기 위한 한도)
    IMAGE_TOO_LARGE(HttpStatus.BAD_REQUEST , "사진 해상도가 너무 큽니다. 5,000만 화소 이하의 사진을 올려 주세요."),
    // 400: 화소 수는 한도 안이지만 펼치면 너무 큰 사진 (큰 투명 PNG, 16비트 PNG, CMYK JPEG 등)이나 한 변이 65,535보다 긴 사진 (JM-105)
    // PNG는 보통 JPEG(화소 하나가 3바이트)로 바꾸면 5,000만 화소까지 올라간다. CMYK JPEG는 이미 JPEG라 크기를 줄이라고만 안내한다
    IMAGE_DECODED_TOO_LARGE(HttpStatus.BAD_REQUEST , "사진이 너무 큽니다. 가로, 세로 크기를 줄여서 올려 주세요. PNG는 JPEG로 바꿔 올려도 됩니다.");

    private final HttpStatus status;
    private final String message;

    // enum의 생성자: 위에서 INVALID_REQUEST(상태, 메시지)처럼 괄호 안에 쓴 값이 여기로 들어온다.
    ErrorCode(HttpStatus status , String message){
        this.status = status;
        this.message = message;
    }

    // Spring 기본 예외의 HTTP 상태에 맞는 ErrorCode를 고른다. (ApiExceptionHandler와 PageExceptionHandler가 함께 쓴다)
    // switch 식(Java 14+): case 값 -> 결과. 어느 case에도 맞지 않으면 default의 결과를 쓴다.
    public static ErrorCode fromStatus(HttpStatusCode status){
        return switch(status.value()){
            case 404 -> NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 413 -> FILE_TOO_LARGE;
            // 나머지 400번대(400, 415 등)는 "요청이 잘못됨", 500번대는 "서버 오류"로 묶는다.
            default -> status.is4xxClientError() ? INVALID_REQUEST : INTERNAL_ERROR;
        };
    }

    public HttpStatus getStatus(){
        return status;
    }

    public String getMessage(){
        return message;
    }
}
