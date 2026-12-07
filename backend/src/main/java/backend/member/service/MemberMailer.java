package backend.member.service;

// 회원에게 메일을 보낸다 (ImageStorage처럼 쓰는 곳에 따라 구현을 바꾼다)
// - LogMemberMailer: 보내지 않고 로그에 적는다 (내 PC, 테스트)
// - SesMemberMailer: Amazon SES로 보낸다 (운영)
public interface MemberMailer {

    // 가입할 때 쓰는 6자리 코드
    void sendSignupCode(String email , String code);

    // 이미 가입한 이메일로 누가 다시 가입하려 할 때. 화면에는 가입한 이메일인지 알려 주지 않고, 메일로만 알린다
    void sendAlreadyMember(String email);

    // 비밀번호를 10번 틀려 비밀번호 로그인을 막았을 때. 코드는 넣지 않고 비밀번호 찾기로 가는 길만 알린다
    // (틀린 사람의 브라우저에서 시작된 일이라, 그 브라우저에 엮인 코드를 주인에게 보낼 수 없다)
    void sendLoginBlocked(String email);
}
