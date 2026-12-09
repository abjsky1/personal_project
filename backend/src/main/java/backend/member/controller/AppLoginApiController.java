package backend.member.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.ErrorResponse;
import backend.member.model.dto.AppLoggedIn;
import backend.member.model.dto.AppLoginForm;
import backend.member.model.dto.AppMe;
import backend.member.model.dto.LoginMember;
import backend.member.service.LoginService;
import backend.member.service.MemberFeature;
import backend.member.service.MemberLimiter;
import backend.member.web.AppLoginReader;
import backend.member.web.LoginMessages;
import backend.userevent.model.vo.Requester;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 앱의 로그인, 로그아웃, 내 정보 (JM-136, 기획서 20.7)
// 웹의 로그인 화면(LoginController)과 같은 확인(LoginService), 같은 횟수 제한(MemberLimiter), 같은 문구(LoginMessages)다.
// 다른 점: 로그인 값을 쿠키에 넣지 않고 답(JSON)으로 준다. 앱은 그 값을 기기의 안전한 저장소에 두었다가 머리글로 싣는다 (AppLoginReader)
// 로그인 유지는 늘 켠다 (30일, LoginService.KEEP): 앱은 껐다 켜도 로그인이 남아 있어야 하고, 기기의 잠금이 이미 앞을 지킨다
// 로그인, 틀림, 막힘, 로그아웃은 웹처럼 user_events에 남는다. 계정 화면의 로그인 기록에는 "찍먹 앱"으로 보인다 (DeviceNames)
// 회원 기능이 꺼져 있으면 세 주소 모두 없는 주소다 (404, 웹의 회원 화면과 같다)
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler)
@RestController
@RequiredArgsConstructor
public class AppLoginApiController {

    private final MemberFeature memberFeature;
    private final LoginService loginService;
    private final MemberLimiter memberLimiter;
    private final AppLoginReader appLoginReader;

    // 로그인. 보내는 값: {"loginId":"아이디","password":"비밀번호"} (AppLoginForm)
    // 성공: 200과 {"token":"로그인 값","nickname":"닉네임"} (AppLoggedIn)
    // 실패: 아이디나 비밀번호가 틀리면 401 LOGIN_FAILED (막히기 3번 전부터 남은 횟수를 붙인 문구),
    //       이어서 10번(LoginService.MAX_FAILURES) 틀려 막혔으면 403 LOGIN_LOCKED, 같은 IP에서 1분에 30번을 넘으면 429 TOO_MANY_LOGINS (웹의 로그인과 함께 센다)
    // consumes: JSON으로 보낸 요청만 받는다. 다른 사이트의 form(JSON을 보낼 수 없다)이 이 주소를 부르면 본문을 읽기 전에 415
    @PostMapping(value = "/api/login" , consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> login(@RequestBody AppLoginForm form , HttpServletRequest request){
        memberFeature.requireOn();
        if(!memberLimiter.tryLogin(request.getRemoteAddr())){
            throw new BusinessException(ErrorCode.TOO_MANY_LOGINS);
        }
        Requester requester = Requester.of(request);
        LoginService.Result result = loginService.login(form.loginId() , form.password() , requester);
        return switch(result.outcome()){
            case OK -> started(result , requester);
            case WRONG -> failed(ErrorCode.LOGIN_FAILED , LoginMessages.wrong(result.left()));
            case LOCKED -> failed(ErrorCode.LOGIN_LOCKED , LoginMessages.locked());
        };
    }

    // 로그아웃: 이 앱의 로그인만 끝낸다 (다른 기기의 로그인은 그대로, 웹의 로그아웃과 같다)
    // 답은 늘 204다. 로그인 값이 없거나 이미 끝난 값이어도 같다: 앱은 답과 상관없이 기기에 둔 값을 지운다
    @PostMapping("/api/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request){
        memberFeature.requireOn();
        loginService.logout(AppLoginReader.tokenOf(request) , Requester.of(request));
        return ResponseEntity.noContent().build();
    }

    // 내 정보: 앱이 켜질 때와 앱으로 돌아올 때, 기기에 둔 로그인 값이 아직 살아 있는지 보고 지금 닉네임을 받는다
    // 성공: 200과 {"nickname":"닉네임"}. 로그인 값이 없거나 끝났으면 401 LOGIN_EXPIRED (앱은 기기의 값을 지운다)
    @GetMapping("/api/me")
    public ResponseEntity<AppMe> me(HttpServletRequest request){
        memberFeature.requireOn();
        LoginMember member = appLoginReader.memberOf(request);
        if(member == null){
            throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(new AppMe(member.nickname()));
    }

    // 비밀번호가 맞았을 때: 로그인을 만들고 그 값과 닉네임을 준다
    // 비밀번호를 맞춰 보는 사이 비밀번호 찾기로 비밀번호가 바뀌었으면 로그인을 만들지 않는다 (웹과 같다: 옛 비밀번호는 이제 틀린 비밀번호다)
    // 닉네임은 방금 만든 로그인으로 찾는다 (내 정보와 같은 값). 그사이 탈퇴해 찾지 못하면 끝난 로그인으로 답한다
    // no-store: 로그인 값이 든 답이 중간의 캐시나 기기의 캐시에 남지 않게
    private ResponseEntity<Object> started(LoginService.Result result , Requester requester){
        String token = loginService.start(result.memberId() , result.passwordHash() , true , requester).orElse(null);
        if(token == null){
            return failed(ErrorCode.LOGIN_FAILED , LoginMessages.wrong(-1));
        }
        LoginMember member = loginService.find(token).orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_EXPIRED));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
                .body(new AppLoggedIn(token , member.nickname()));
    }

    // 로그인 실패의 답: 오류 코드의 상태와 이름에, 남은 횟수 같은 말을 붙인 문구 (모양은 다른 오류 JSON과 같다, ErrorResponse)
    private static ResponseEntity<Object> failed(ErrorCode errorCode , String message){
        return ResponseEntity.status(errorCode.getStatus()).contentType(MediaType.APPLICATION_JSON).body(ErrorResponse.of(errorCode , message));
    }
}
