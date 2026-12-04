package backend.member.model.dto;

// 지금 로그인한 회원. 화면에 필요한 것만 담는다 (아이디, 이메일은 담지 않는다)
// 요청마다 LoginMemberInterceptor가 쿠키로 찾아 request에 넣어 두고, JSP에서는 ${loginMember.nickname}으로 쓴다
public record LoginMember(Long id , String nickname) {
}
