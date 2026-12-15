package backend.member.controller;

import java.time.Instant;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.member.model.dto.AppAccount;
import backend.member.model.dto.AppPasswordChanged;
import backend.member.model.dto.ChangePasswordForm;
import backend.member.model.dto.LoginMember;
import backend.member.model.dto.NicknameForm;
import backend.member.model.dto.WithdrawForm;
import backend.member.model.entity.Member;
import backend.member.service.AccountService;
import backend.member.service.MemberFeature;
import backend.member.service.MemberLimiter;
import backend.member.web.AppLoginReader;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 앱의 계정 설정 (JM-154, 기획서 20.7, 20.10의 11): 계정 탭의 닉네임 바꾸기, 비밀번호 바꾸기, 탈퇴
// 웹의 계정 화면(AccountController)과 같은 처리(AccountService), 같은 칸 검사(NicknameForm, ChangePasswordForm, WithdrawForm), 같은 문구,
// 같은 횟수 제한(MemberLimiter: 비밀번호를 맞춰 보는 일은 로그인과 함께 IP마다 1분에 30번, 비밀번호 바꾸기는 회원마다 하루 20번)이고,
// 화면 대신 JSON으로 답한다. 휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹에만 있다 (앱의 계정 탭이 안내한다)
// 로그인한 회원만 쓴다: 앱의 로그인 값(Authorization: Bearer, AppLoginReader)이 없거나 끝났으면 401 LOGIN_EXPIRED (앱은 기기의 로그인을 지운다)
// 회원 기능이 꺼져 있으면 없는 주소다 (404, 웹의 회원 화면과 앱의 /api/me와 같다)
// 답은 회원 한 사람의 값이라 중간의 캐시나 기기의 캐시에 남기지 않는다 (no-store). 비밀번호 바꾸기의 답에는 새 로그인 값도 들어 있다
// 쓰기 셋은 JSON으로 보낸 요청만 받는다 (consumes, /api/login과 같다). JSON 본문은 64KB까지만 읽는다 (ApiBodyLimitInterceptor)
// 칸이 틀리면 400과 칸마다의 문구 (FieldErrorResponse, 웹 화면이 칸 아래에 보이는 문구와 같다)
// 본문은 회원 기능과 로그인을 보기 전에 읽고 검사한다 (@RequestBody는 메서드를 부르기 전에 읽는다). 칸의 문구보다 401이 먼저다
@RestController
@RequiredArgsConstructor
public class AppAccountApiController {

    private final MemberFeature memberFeature;
    private final AppLoginReader appLoginReader;
    private final AccountService accountService;
    private final MemberLimiter memberLimiter;

    // 계정 탭 열기: 지금 닉네임과 다음에 닉네임을 바꿀 수 있는 때 (AppAccount, notice는 null)
    @GetMapping("/api/me/account")
    public ResponseEntity<AppAccount> account(HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        return noStore(accountOf(me.id() , null));
    }

    // 닉네임 바꾸기 (웹의 POST /me/account/nickname). 보내는 값: {"nickname":"새 닉네임"} (NicknameForm, 글자 규칙은 가입과 같다)
    // 성공: 200과 바꾼 뒤의 계정 탭 (notice "닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요.")
    // 바꾸지 못하면 400과 nickname 칸의 문구: 칸 검사, 지금과 같음, 다른 회원이 씀, 하루가 안 됨 (웹과 같은 문구)
    @PostMapping(value = "/api/me/account/nickname" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> nickname(@Valid @RequestBody NicknameForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        if(!bindingResult.hasErrors()){
            AccountService.NicknameOutcome outcome = accountService.changeNickname(me.id() , form.getNickname() , Requester.of(request));
            if(outcome == AccountService.NicknameOutcome.CHANGED){
                return noStore(accountOf(me.id() , AccountController.NICKNAME_CHANGED));
            }
            AccountController.rejectNickname(outcome , bindingResult);
        }
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 비밀번호 바꾸기 (웹의 POST /me/account/password). 보내는 값: {"currentPassword":"지금","password":"새","passwordAgain":"새"} (ChangePasswordForm)
    // 성공: 200과 새 로그인 값 (AppPasswordChanged). 이 회원의 다른 로그인(웹, 다른 휴대폰, 이 앱의 옛 값)과 비밀번호 찾기는 모두 끝난다
    // 칸이 틀리면 400과 칸의 문구 (새 비밀번호의 길이는 password, 72바이트는 passwordFits, 두 칸이 다르면 passwordSame)
    // 지금 비밀번호가 틀렸거나, 막혔거나, 그사이 바뀌었거나, 너무 자주 했거나, 오늘 20번을 넘었으면 400과 currentPassword의 문구 (웹과 같다)
    @PostMapping(value = "/api/me/account/password" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> password(@Valid @RequestBody ChangePasswordForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        // 웹과 같은 차례: IP의 횟수(비밀번호를 맞춰 보기 전에), 회원의 하루 횟수
        if(!memberLimiter.tryLogin(request.getRemoteAddr())){
            bindingResult.rejectValue("currentPassword" , "limited" , AccountController.TOO_OFTEN);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        if(!memberLimiter.tryAccountChange(me.id())){
            bindingResult.rejectValue("currentPassword" , "limited" , AccountController.LIMITED_TODAY);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        // 지금 로그인 값을 넘겨 새 로그인의 길이를 맞춘다 (앱의 로그인은 늘 30일이라 새 로그인도 30일)
        AccountService.Checked checked = accountService.changePassword(me.id() , AppLoginReader.tokenOf(request) , form.getCurrentPassword() ,
                form.getPassword() , Requester.of(request));
        if(checked.outcome() == AccountService.CheckedOutcome.DONE){
            return noStore(new AppPasswordChanged(checked.loginToken() , me.nickname() , AccountController.PASSWORD_CHANGED));
        }
        bindingResult.rejectValue("currentPassword" , "wrong" , AccountController.wrongMessage(checked));
        return FieldErrorResponse.badRequest(bindingResult);
    }

    // 탈퇴 (웹의 POST /me/account/withdraw). 보내는 값: {"password":"지금 비밀번호"} (WithdrawForm)
    // 성공: 204. 회원 줄과 로그인(이 앱의 값도), 몸 정보, 체성분, 끼니 알림, 글 위치를 지우고 글, 댓글, 피드백을 떼어 낸다 (AccountService.withdraw)
    // 비밀번호가 비었거나, 틀렸거나, 막혔거나, 그사이 바뀌었거나, 너무 자주 했으면 400과 password의 문구 (웹과 같다)
    @PostMapping(value = "/api/me/account/withdraw" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> withdraw(@Valid @RequestBody WithdrawForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        if(!memberLimiter.tryLogin(request.getRemoteAddr())){
            bindingResult.rejectValue("password" , "limited" , AccountController.TOO_OFTEN);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        AccountService.Checked checked = accountService.withdraw(me.id() , form.getPassword() , Requester.of(request));
        if(checked.outcome() != AccountService.CheckedOutcome.DONE){
            bindingResult.rejectValue("password" , "wrong" , AccountController.wrongMessage(checked));
            return FieldErrorResponse.badRequest(bindingResult);
        }
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    // 계정 탭의 값: 회원 줄을 새로 읽는다 (닉네임을 바꾼 바로 뒤의 값). 그사이 탈퇴해 없으면 끝난 로그인으로 답한다
    private AppAccount accountOf(Long memberId , String notice){
        Member member = accountService.find(memberId).orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_EXPIRED));
        return new AppAccount(member.getNickname() , AccountController.nextNicknameText(member , Instant.now()) , notice);
    }

    // 로그인한 회원 (회원 기능이 꺼져 있으면 404, 로그인 값이 없거나 끝났으면 401 LOGIN_EXPIRED. AppBodyApiController와 같다)
    private LoginMember loginMemberOf(HttpServletRequest request){
        memberFeature.requireOn();
        LoginMember member = appLoginReader.memberOf(request);
        if(member == null){
            throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
        }
        return member;
    }

    // 200과 JSON, 캐시에 남기지 않기
    private static <T> ResponseEntity<T> noStore(T body){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
