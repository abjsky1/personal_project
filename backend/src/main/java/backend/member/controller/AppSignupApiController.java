package backend.member.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.ErrorResponse;
import backend.common.error.FieldErrorResponse;
import backend.member.model.dto.AppCodeSent;
import backend.member.model.dto.AppLoggedIn;
import backend.member.model.dto.AppNotice;
import backend.member.model.dto.AppTicketForm;
import backend.member.model.dto.LoginMember;
import backend.member.model.dto.SignupForm;
import backend.member.model.entity.PendingSignup;
import backend.member.service.LoginService;
import backend.member.service.MemberFeature;
import backend.member.service.SignupService;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 앱의 회원가입 (JM-155, 기획서 20.7, 20.10의 2): 가입 칸 → 메일로 온 코드 → 회원이 되고 바로 로그인
// 웹의 가입 화면과 코드 화면(SignupController)과 같은 처리(SignupService), 같은 칸 검사(SignupForm), 같은 문구,
// 같은 횟수 제한(가입 시작은 MemberLimiter의 IP 한도(JM-156), 메일은 MemberLimiter의 IP와 이메일 한도, 코드를 넣는 것은 가입표마다 5번과 EmailCodeTries의 하루 한도)이고, 화면 대신 JSON으로 답한다
// 다른 점 둘:
// - 가입표를 쿠키(jm_signup)에 넣지 않고 답(JSON)으로 준다. 앱은 그 값을 화면에만 두고, 코드를 넣을 때와 다시 받을 때 본문에 실어 보낸다
// - 코드가 맞으면 로그인 쿠키 대신 로그인 값을 준다. 앱의 로그인(AppLoginApiController)처럼 늘 30일이다
// 회원 기능이 꺼져 있으면 없는 주소다 (404, 웹의 가입 화면과 같다)
// 셋 모두 JSON으로 보낸 요청만 받는다 (consumes: 다른 사이트의 form은 JSON을 보낼 수 없다, /api/login과 같다). 본문은 64KB까지 (ApiBodyLimitInterceptor)
// 답에는 가입표나 로그인 값이 들어 있어 중간의 캐시나 기기의 캐시에 남기지 않는다 (no-store)
@RestController
@RequiredArgsConstructor
public class AppSignupApiController {

    private final MemberFeature memberFeature;
    private final SignupService signupService;
    private final LoginService loginService;

    // 가입 시작 (웹의 POST /signup). 보내는 값: {"loginId":"아이디","email":"이메일","password":"비밀번호","nickname":"닉네임","over14":true} (SignupForm)
    // 성공: 200과 {"ticket":"가입표","email":"코드를 보낸 이메일"} (AppCodeSent)
    // 이미 가입한 이메일이어도 같은 답이다: 그 메일함에는 코드 대신 이미 가입했다는 안내가 간다 (어떤 이메일이 가입했는지 알아내지 못하게, 웹과 같다)
    // 칸이 틀리면 400과 칸의 문구 (비밀번호의 72바이트는 passwordFits, 만 14세는 over14). 아이디나 닉네임을 다른 회원이 쓰면 loginId나 nickname,
    // 이 IP의 가입 시작 한도나 메일 한도에 걸리면 email의 문구 (웹의 가입 화면과 같다)
    @PostMapping(value = "/api/signup" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> start(@Valid @RequestBody SignupForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        SignupService.Start start = signupService.start(form , request.getRemoteAddr());
        switch(start.outcome()){
            case TAKEN_ID -> bindingResult.rejectValue("loginId" , "taken" , SignupController.ID_IN_USE);
            case TAKEN_NICKNAME -> bindingResult.rejectValue("nickname" , "taken" , SignupController.NICKNAME_IN_USE);
            case TOO_MANY -> bindingResult.rejectValue("email" , "limited" , SignupController.CODE_MAIL_LIMITED);
            case STARTED -> {
                // 코드를 보낸 이메일은 방금 만든 가입 줄에서 읽는다 (웹의 코드 화면과 같은 값: 서비스가 소문자로 맞춘 이메일)
                String email = signupService.find(start.ticket()).map(PendingSignup::getEmail)
                        .orElseThrow(() -> new BusinessException(ErrorCode.SIGNUP_GONE));
                return noStore(new AppCodeSent(start.ticket() , email));
            }
        }
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 코드 넣기 (웹의 POST /signup/code). 보내는 값: {"ticket":"가입표","code":"6자리"} (AppTicketForm)
    // 맞으면 회원이 되고 이 앱에 로그인한다: 200과 {"token":"로그인 값","nickname":"닉네임"} (AppLoggedIn, 앱의 로그인과 같은 답)
    // 코드가 다르면(남은 횟수를 붙인다), 5번 틀렸거나 10분이 지났으면, 이 이메일로 오늘 넣을 수 있는 횟수를 다 썼으면 400과 code의 문구 (웹과 같다)
    // 그사이 다른 사람이 같은 아이디나 닉네임으로 가입했으면 410 SIGNUP_GONE에 웹의 문구, 진행 중인 가입이 없으면 410 SIGNUP_GONE
    @PostMapping(value = "/api/signup/code" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> confirm(@Valid @RequestBody AppTicketForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        Requester requester = Requester.of(request);
        SignupService.Confirm confirm = signupService.confirm(form.getTicket() , form.getCode() , requester);
        switch(confirm.outcome()){
            case DONE -> {
                return loggedIn(confirm.memberId() , requester);
            }
            case WRONG -> bindingResult.rejectValue("code" , "wrong" , SignupController.wrongCode(confirm.triesLeft()));
            case USED_UP -> bindingResult.rejectValue("code" , "usedUp" , SignupController.CODE_USED_UP);
            case LIMITED -> bindingResult.rejectValue("code" , "limited" , SignupController.CODE_LIMITED);
            case TAKEN -> {
                return failed(ErrorCode.SIGNUP_GONE , SignupController.TAKEN_MEANWHILE);
            }
            case NONE -> {
                return failed(ErrorCode.SIGNUP_GONE , ErrorCode.SIGNUP_GONE.getMessage());
            }
        }
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 코드 다시 받기 (웹의 POST /signup/code/resend). 보내는 값: {"ticket":"가입표"} (AppTicketForm, code는 보지 않는다)
    // 보냈으면 200과 {"notice":"코드를 다시 보냈어요. ..."} (AppNotice). 앞에 받은 코드는 쓸 수 없다
    // 1분이 안 됐거나 다섯 통을 다 보냈으면(메일 한도에 걸려도) 400과 code의 문구 (웹의 코드 화면이 코드 칸 아래에 보이는 것과 같다)
    // 진행 중인 가입이 없으면 410 SIGNUP_GONE
    @PostMapping(value = "/api/signup/code/resend" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> resend(@Valid @RequestBody AppTicketForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        switch(signupService.resend(form.getTicket() , request.getRemoteAddr())){
            case SENT -> {
                return noStore(new AppNotice(SignupController.CODE_RESENT));
            }
            case WAIT -> bindingResult.rejectValue("code" , "wait" , SignupController.RESEND_WAIT);
            case TOO_MANY -> bindingResult.rejectValue("code" , "limited" , SignupController.RESEND_TOO_MANY);
            case NONE -> {
                return failed(ErrorCode.SIGNUP_GONE , ErrorCode.SIGNUP_GONE.getMessage());
            }
        }
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 가입을 마친 회원을 이 앱에 로그인시킨다 (늘 30일, 앱의 로그인과 같다). 닉네임은 방금 만든 로그인으로 찾는다 (/api/me와 같은 값)
    private ResponseEntity<Object> loggedIn(Long memberId , Requester requester){
        String token = loginService.start(memberId , true , requester);
        LoginMember member = loginService.find(token).orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_EXPIRED));
        return noStore(new AppLoggedIn(token , member.nickname()));
    }

    // 오류 코드의 상태와 이름에 문구를 붙인 답 (모양은 다른 오류 JSON과 같다, ErrorResponse. 앱의 찾기 API도 쓴다)
    static ResponseEntity<Object> failed(ErrorCode errorCode , String message){
        return ResponseEntity.status(errorCode.getStatus()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                .body(ErrorResponse.of(errorCode , message));
    }

    // 200과 JSON, 캐시에 남기지 않기
    static ResponseEntity<Object> noStore(Object body){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
