package backend.member.controller;

import java.util.Optional;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.member.model.dto.AppCodeChecked;
import backend.member.model.dto.AppCodeSent;
import backend.member.model.dto.AppMailSent;
import backend.member.model.dto.AppNewPasswordForm;
import backend.member.model.dto.AppNotice;
import backend.member.model.dto.AppPasswordChanged;
import backend.member.model.dto.AppTicketForm;
import backend.member.model.dto.FindIdForm;
import backend.member.model.dto.FindPasswordForm;
import backend.member.model.dto.LoginMember;
import backend.member.model.entity.PasswordReset;
import backend.member.service.FindAccountService;
import backend.member.service.LoginService;
import backend.member.service.MemberFeature;
import backend.member.service.MemberTokens;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 앱의 아이디 찾기와 비밀번호 찾기 (JM-155, 기획서 20.7, 20.10의 2)
// 비밀번호 찾기는 웹처럼 셋이다: 아이디와 이메일 → 메일로 온 코드 → 새 비밀번호 (새 비밀번호를 정하면 이 앱에 로그인한다)
// 웹의 찾기 화면(FindAccountController)과 같은 처리(FindAccountService), 같은 칸 검사(FindIdForm, FindPasswordForm, NewPasswordForm), 같은 문구,
// 같은 횟수 제한(메일은 MemberLimiter의 한도, 코드를 넣는 것은 찾기표마다 5번과 EmailCodeTries의 하루 한도)이고, 화면 대신 JSON으로 답한다
// 어떤 이메일이나 아이디가 가입했는지 알아내지 못하게, 맞는 계정이 있든 없든 답은 같다 (메일에서만 갈린다, 웹과 같다)
// 다른 점: 찾기표를 쿠키(jm_reset)에 넣지 않고 답으로 주고, 앱은 다음 요청의 본문에 실어 보낸다. 새 비밀번호를 정하면 로그인 쿠키 대신 로그인 값을 준다
// 회원 기능이 꺼져 있으면 없는 주소다 (404). 모두 JSON으로 보낸 요청만 받고(consumes), 답은 캐시에 남기지 않는다 (AppSignupApiController와 같다)
@RestController
@RequiredArgsConstructor
public class AppFindAccountApiController {

    private final MemberFeature memberFeature;
    private final FindAccountService findAccountService;
    private final LoginService loginService;

    // 아이디 찾기 (웹의 POST /find/id). 보내는 값: {"email":"이메일"} (FindIdForm)
    // 200과 {"email":"넣은 이메일"} (AppMailSent). 가입한 이메일이면 아이디를, 아니면 가입한 계정이 없다는 안내를 보낸다
    // 이메일 모양이 아니거나 메일 한도에 걸리면 400과 email의 문구 (웹과 같다)
    @PostMapping(value = "/api/find/id" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> findId(@Valid @RequestBody FindIdForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        if(!findAccountService.findId(form.getEmail() , request.getRemoteAddr())){
            bindingResult.rejectValue("email" , "limited" , FindAccountController.MAIL_LIMITED);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        return AppSignupApiController.noStore(new AppMailSent(form.getEmail().strip()));
    }

    // 비밀번호 찾기 시작 (웹의 POST /find/password). 보내는 값: {"loginId":"아이디","email":"가입한 이메일"} (FindPasswordForm)
    // 200과 {"ticket":"찾기표","email":"메일을 보낸 이메일"} (AppCodeSent). 아이디와 이메일이 맞지 않아도 같은 답이다 (그 메일함에는 맞는 계정이 없다는 안내가 간다)
    // 칸이 틀리거나 메일 한도에 걸리면 400과 칸의 문구 (웹과 같다)
    @PostMapping(value = "/api/find/password" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> startPasswordFind(@Valid @RequestBody FindPasswordForm form , BindingResult bindingResult ,
            HttpServletRequest request){
        memberFeature.requireOn();
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        FindAccountService.Start start = findAccountService.startPasswordFind(form.getLoginId() , form.getEmail() , Requester.of(request));
        if(start.outcome() == FindAccountService.StartOutcome.TOO_MANY){
            bindingResult.rejectValue("email" , "limited" , FindAccountController.MAIL_LIMITED);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        // 메일을 보낸 이메일은 방금 만든 찾기 줄에서 읽는다 (웹의 코드 화면과 같은 값)
        String email = findAccountService.find(start.ticket()).map(PasswordReset::getEmail)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIND_GONE));
        return AppSignupApiController.noStore(new AppCodeSent(start.ticket() , email));
    }

    // 코드 넣기 (웹의 POST /find/password/code). 보내는 값: {"ticket":"찾기표","code":"6자리"} (AppTicketForm)
    // 맞으면 200과 {"ticket":"새 찾기표","loginId":"아이디"} (AppCodeChecked). 찾기표는 새것으로 바뀐다 (웹과 같다). 새 비밀번호는 10분 안에 정한다
    // 코드가 다르면(남은 횟수를 붙인다), 5번 틀렸거나 10분이 지났으면, 오늘 넣을 수 있는 횟수를 다 썼으면 400과 code의 문구 (웹과 같다)
    // 아이디와 이메일이 맞지 않은 찾기는 코드를 보내지 않았으므로 늘 코드가 다르다는 답이다 (웹과 같다)
    // 진행 중인 찾기가 없으면 410 FIND_GONE
    @PostMapping(value = "/api/find/password/code" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> confirm(@Valid @RequestBody AppTicketForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        FindAccountService.Confirm confirm = findAccountService.confirm(form.getTicket() , form.getCode() , request.getRemoteAddr());
        switch(confirm.outcome()){
            case DONE -> {
                // 새 찾기표를 받지 않은 DONE: 이 표의 찾기는 이미 코드를 맞혔다 (앱이 새 비밀번호 화면에서 돌아와 맞힌 뒤의 표로 [확인]을 다시 눌렀다). 받은 표를 그대로 쓴다.
                // 맞힌 답을 받지 못한 앱은 맞히기 전의 표만 가지고 있어 여기에 오지 않는다: 맞힐 때 표를 바꿔 NONE이고 410이다 (웹도 새 쿠키를 받지 못하면 같다)
                String ticket = confirm.ticket() != null ? confirm.ticket() : form.getTicket();
                Optional<String> loginId = findAccountService.loginIdOf(ticket);
                if(loginId.isEmpty()){
                    // 새 비밀번호를 정할 차례가 아니다: 맞힌 지 10분이 지났거나, 같이 온 다른 요청(두 번 누름)이 표를 바꿨다
                    if(findAccountService.stepOf(ticket) == FindAccountService.Step.EXPIRED){
                        findAccountService.forget(ticket);
                        return AppSignupApiController.failed(ErrorCode.FIND_GONE , FindAccountController.VERIFIED_EXPIRED);
                    }
                    return AppSignupApiController.failed(ErrorCode.FIND_GONE , ErrorCode.FIND_GONE.getMessage());
                }
                return AppSignupApiController.noStore(new AppCodeChecked(ticket , loginId.get()));
            }
            case WRONG -> bindingResult.rejectValue("code" , "wrong" , SignupController.wrongCode(confirm.triesLeft()));
            case USED_UP -> bindingResult.rejectValue("code" , "usedUp" , SignupController.CODE_USED_UP);
            case LIMITED -> bindingResult.rejectValue("code" , "limited" , SignupController.CODE_LIMITED);
            case NONE -> {
                return AppSignupApiController.failed(ErrorCode.FIND_GONE , ErrorCode.FIND_GONE.getMessage());
            }
        }
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 코드 다시 받기 (웹의 POST /find/password/code/resend). 보내는 값: {"ticket":"찾기표"} (AppTicketForm, code는 보지 않는다)
    // 보냈으면 200과 {"notice":"메일을 다시 보냈어요. ..."} (AppNotice). 1분이 안 됐거나 다섯 통을 다 보냈으면 400과 code의 문구 (웹과 같다)
    // 코드를 넣을 차례인 찾기가 없으면 410 FIND_GONE (웹은 코드 화면이 알맞은 곳으로 보낸다. 앱은 코드를 맞힌 뒤에는 다시 받기를 보이지 않는다)
    @PostMapping(value = "/api/find/password/code/resend" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> resend(@Valid @RequestBody AppTicketForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        switch(findAccountService.resend(form.getTicket() , request.getRemoteAddr())){
            case SENT -> {
                return AppSignupApiController.noStore(new AppNotice(FindAccountController.MAIL_RESENT));
            }
            case WAIT -> bindingResult.rejectValue("code" , "wait" , SignupController.RESEND_WAIT);
            case TOO_MANY -> bindingResult.rejectValue("code" , "limited" , FindAccountController.RESEND_TOO_MANY);
            case NONE -> {
                return AppSignupApiController.failed(ErrorCode.FIND_GONE , ErrorCode.FIND_GONE.getMessage());
            }
        }
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 새 비밀번호 (웹의 POST /find/password/new). 보내는 값: {"ticket":"코드를 맞혀 받은 찾기표","password":"새","passwordAgain":"새"} (AppNewPasswordForm)
    // 성공: 200과 {"token":"로그인 값","nickname":"닉네임","notice":"새 비밀번호를 정했어요. ..."} (AppPasswordChanged, 앱의 비밀번호 바꾸기와 같은 모양)
    // 그 계정의 로그인을 모두 끊고(웹, 다른 휴대폰, 이 앱의 옛 값도), 이 앱만 새로 로그인한다 (늘 30일). 같은 계정의 다른 찾기도 지운다
    // 차례가 아니면 칸을 보기 전에 답한다 (웹과 같은 차례): 맞힌 지 10분이 지났으면 410 FIND_GONE에 웹의 문구,
    // 그사이 이 찾기나 같은 계정의 다른 찾기가 먼저 새 비밀번호를 정했으면 409 PASSWORD_ALREADY_RESET, 그 밖에는 410 FIND_GONE
    // 칸이 틀리면 400과 칸의 문구 (길이는 password, 72바이트는 passwordFits, 두 칸이 다르면 passwordSame)
    @PostMapping(value = "/api/find/password/new" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> reset(@Valid @RequestBody AppNewPasswordForm form , BindingResult bindingResult , HttpServletRequest request){
        memberFeature.requireOn();
        ResponseEntity<Object> notReady = notReady(form.getTicket());
        if(notReady != null){
            return notReady;
        }
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        Requester requester = Requester.of(request);
        Optional<Long> memberId = findAccountService.reset(form.getTicket() , form.getPassword() , requester);
        if(memberId.isEmpty()){
            // 그사이 다른 요청(두 번 누름이나 다른 기기의 찾기)이 먼저 바꿨다. 지금 차례를 다시 보고 답한다 (웹과 같다)
            ResponseEntity<Object> after = notReady(form.getTicket());
            return after != null ? after : AppSignupApiController.failed(ErrorCode.FIND_GONE , ErrorCode.FIND_GONE.getMessage());
        }
        String token = loginService.start(memberId.get() , true , requester);
        LoginMember member = loginService.find(token).orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_EXPIRED));
        return AppSignupApiController.noStore(new AppPasswordChanged(token , member.nickname() , FindAccountController.PASSWORD_RESET));
    }

    // 새 비밀번호를 정할 차례가 아니면 그 답, 차례이면 null (웹의 FindAccountController.notReady에서 새 비밀번호를 보낸 요청의 갈래와 같다)
    private ResponseEntity<Object> notReady(String ticket){
        FindAccountService.Step step = findAccountService.stepOf(ticket);
        if(step == FindAccountService.Step.NEW_PASSWORD){
            return null;
        }
        if(step == FindAccountService.Step.EXPIRED){
            findAccountService.forget(ticket);
            return AppSignupApiController.failed(ErrorCode.FIND_GONE , FindAccountController.VERIFIED_EXPIRED);
        }
        // 표의 찾기 줄이 없다: 이 찾기나 같은 계정의 다른 찾기가 먼저 새 비밀번호를 정해서 지워졌다 (웹은 로그인 화면으로 보낸다)
        if(step == FindAccountService.Step.NONE && MemberTokens.isToken(ticket)){
            return AppSignupApiController.failed(ErrorCode.PASSWORD_ALREADY_RESET , FindAccountController.ALREADY_RESET);
        }
        // 코드를 아직 맞히지 않은 표이거나 모양이 틀린 표 (앱은 코드를 맞힌 답의 표만 보낸다)
        return AppSignupApiController.failed(ErrorCode.FIND_GONE , ErrorCode.FIND_GONE.getMessage());
    }
}
