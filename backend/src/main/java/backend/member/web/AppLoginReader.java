package backend.member.web;

import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.model.dto.LoginMember;
import backend.member.service.LoginService;
import backend.member.service.MemberFeature;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 앱의 로그인 값을 읽는다 (JM-136, 기획서 20.7)
// 앱은 쿠키를 쓰지 않고, 요청마다 머리글 "Authorization: Bearer <로그인 값>"을 싣는다
// 로그인 값은 웹의 jm_login 쿠키와 같은 것이다: 같은 member_logins 표, 같은 30일이고, 웹에서 비밀번호를 바꾸거나
// "다른 기기 모두 로그아웃"을 누르면 앱의 로그인도 함께 끝난다
// 앱의 주소(/api/**)는 이 머리글로만 회원을 알아본다. 머리글은 브라우저가 저절로 싣지 않아서,
// 다른 사이트가 로그인한 사람 대신 보내는 요청(CSRF)으로 회원의 글을 고치지 못한다 (쿠키는 브라우저가 저절로 싣는다)
@Component
@RequiredArgsConstructor
public class AppLoginReader {

    private static final String BEARER = "Bearer ";

    private final MemberFeature memberFeature;
    private final LoginService loginService;

    // 머리글에 실린 로그인 값. 머리글이 없으면 null, Bearer 모양이 아니면 빈 글자("")
    // regionMatches(대소문자를 가리지 않음, ...): "bearer "로 보내도 받는다 (머리글의 방식 이름은 대소문자를 가리지 않는다)
    // 값이 64글자의 0 ~ 9, a ~ f인지는 LoginService.find와 logout이 본다 (MemberTokens.isToken)
    public static String tokenOf(HttpServletRequest request){
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if(header == null){
            return null;
        }
        if(!header.regionMatches(true , 0 , BEARER , 0 , BEARER.length())){
            return "";
        }
        return header.substring(BEARER.length()).strip();
    }

    // 쓰기(글 올리기, 메모 수정, 글 삭제, 칼로리 확정)와 내 정보에서 부른다
    // 머리글이 없으면 비회원이라 null. 머리글을 실었는데 끝났거나 틀린 값이면 401 LOGIN_EXPIRED:
    // 앱은 로그인한 줄 알고 닉네임과 비밀번호 칸을 숨긴 채 보냈으므로, 비회원으로 받으면 보이지 않는 칸의 오류가 난다.
    // 그래서 다시 로그인하라고 알리고, 앱은 기기에 둔 값을 지운다
    // 회원 기능이 꺼져 있을 때 실은 값도 끝난 로그인으로 본다 (꺼진 동안은 로그인할 수 없다)
    public LoginMember memberOf(HttpServletRequest request){
        String token = tokenOf(request);
        if(token == null){
            return null;
        }
        if(!memberFeature.isOn()){
            throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
        }
        return loginService.find(token).orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_EXPIRED));
    }

    // 읽기(글 상세)에서 부른다: 보는 회원의 번호. 머리글이 없거나 끝난 로그인이면 null (비회원으로 본다)
    // 읽는 데는 로그인이 없어도 되므로 끝난 로그인으로 막지 않는다. 앱은 다음 쓰기나 내 정보에서 끝난 것을 안다
    public Long viewerIdOf(HttpServletRequest request){
        String token = tokenOf(request);
        if(token == null || !memberFeature.isOn()){
            return null;
        }
        return loginService.find(token).map(LoginMember::id).orElse(null);
    }
}
