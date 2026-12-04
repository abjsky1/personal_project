package backend.member.service;

// 회원에게 메일을 보낸다 (ImageStorage처럼 쓰는 곳에 따라 구현을 바꾼다)
// - LogMemberMailer: 보내지 않고 로그에 적는다 (내 PC, 테스트)
// - 운영의 Amazon SES는 다음 조각에서 만든다
public interface MemberMailer {

    // 가입할 때 쓰는 6자리 코드
    void sendSignupCode(String email , String code);

    // 이미 가입한 이메일로 누가 다시 가입하려 할 때. 화면에는 가입한 이메일인지 알려 주지 않고, 메일로만 알린다
    void sendAlreadyMember(String email);
}
