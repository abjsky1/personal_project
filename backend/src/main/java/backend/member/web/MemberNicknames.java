package backend.member.web;

import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;

import backend.member.model.dto.LoginMember;
import backend.member.model.repository.MemberRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 비회원은 회원이 쓰는 닉네임을 쓰지 못한다 (운영자 결정 11-28, 기획서 20.6): 글, 댓글, 답글, 피드백의 닉네임 칸
// 남의 회원 닉네임으로 글을 올리는 것을 막는다. 가입 전에 그 닉네임으로 올라간 지난 글은 그대로다
// 로그인한 회원이 자기 닉네임을 쓰는 것은 받는다 (회원의 글은 JM-115에서 닉네임 칸이 없어진다)
// 같은지는 앞뒤 공백을 빼고 DB의 글자 규칙으로 본다: 영문 대소문자를 가리지 않는다 ("Jjik"과 "jjik"은 같다)
// 모양만 같은 다른 글자로 흉내 내는 것은 닉네임에 쓸 수 있는 글자(ALLOWED)로 막는다: 이 검사 전에 폼의 @Pattern이 거른다
// 회원 기능이 꺼져 있어도 본다 (기획서 20.6): 켰다가 끈 뒤에도 회원의 닉네임을 남이 쓰지 못하게. 그동안은 주인도 로그인할 수 없어 자기 닉네임을 못 쓴다
@Component
@RequiredArgsConstructor
public class MemberNicknames {

    public static final String MESSAGE = "회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.";

    // 닉네임에 쓸 수 있는 글자 (운영자 결정 12-08): 한글(완성된 글자와 ㄱ ~ ㅣ), 영문, 숫자, 띄어쓰기와 기호 ! ~ . ? ^ _ -
    // 글, 댓글, 답글, 피드백, 가입, 닉네임 바꾸기의 닉네임 칸 모두 (폼의 @Pattern). 다른 나라 글자(키릴 문자 і, М 등)는 화면에서 영문과
    // 똑같아 보여 회원 닉네임을 흉내 낼 수 있었고, 줄바꿈 없는 공백(U+00A0)이나 한글 채움 문자(U+3164)처럼 보이지 않는 글자도 여기서 막힌다.
    // 12-08에 운영 사이트의 공개 글과 댓글에 보이는 닉네임 192개를 세어 보니 이 글자 밖의 것은 없었다. 영문 I와 l, 숫자 0과 영문 O처럼 이 안에서
    // 닮은 글자는 남는다 (글꼴에 따라 한글 ㅇ과 영문 O, ㅣ와 l도)
    // 글자 사이의 띄어쓰기는 한 칸씩만: 화면은 여러 칸을 한 칸으로 보여서 "먹 방"과 "먹  방"이 똑같아 보이는데 DB는 다른 닉네임으로 본다
    // (PR 전 검토 12-08). 앞뒤의 띄어쓰기는 저장하고 견주기 전에 지우므로 몇 칸이어도 받는다
    public static final String ALLOWED = "(?!.*[^ ] {2,}[^ ])[가-힣ㄱ-ㅣa-zA-Z0-9 !~.?^_-]*";
    public static final String ALLOWED_MESSAGE = "닉네임에는 한글, 영문, 숫자, 띄어쓰기(한 칸씩)와 기호 ! ~ . ? ^ _ - 만 쓸 수 있어요.";

    private final MemberRepository memberRepository;

    // 회원의 닉네임이면 닉네임 칸에 오류를 단다. 닉네임 칸에 이미 오류가 있으면(빈 칸, 20자 넘음, 쓸 수 없는 글자) 보지 않는다
    public void rejectIfMemberNickname(String nickname , HttpServletRequest request , BindingResult bindingResult){
        if(nickname == null || nickname.isBlank() || bindingResult.hasFieldErrors("nickname")){
            return;
        }
        Optional<Long> owner = memberRepository.findIdByNickname(nickname.strip());
        if(owner.isEmpty()){
            return;
        }
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null || !owner.get().equals(me.id())){
            bindingResult.rejectValue("nickname" , "memberNickname" , MESSAGE);
        }
    }
}
