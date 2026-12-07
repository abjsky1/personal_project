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
@Component
@RequiredArgsConstructor
public class MemberNicknames {

    public static final String MESSAGE = "회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.";

    private final MemberRepository memberRepository;

    // 회원의 닉네임이면 닉네임 칸에 오류를 단다. 닉네임 칸에 이미 오류가 있으면(빈 칸, 20자 넘음) 보지 않는다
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
