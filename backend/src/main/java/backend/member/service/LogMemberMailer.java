package backend.member.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

// 메일을 보내지 않고 로그에 적는다 (app.member.mailer=log, 내 PC와 테스트에서만)
// 코드와 이메일이 로그에 남으므로 운영에서는 쓰지 않는다 (application-prod.properties가 이 값을 바꾼다)
@Slf4j
@Component
@ConditionalOnProperty(name = "app.member.mailer" , havingValue = "log")
public class LogMemberMailer implements MemberMailer {

    @Override
    public void sendSignupCode(String email , String code){
        log.info("[개발용 메일] 받는 사람: {}, 가입 코드: {}" , email , code);
    }

    @Override
    public void sendAlreadyMember(String email){
        log.info("[개발용 메일] 받는 사람: {}, 이미 가입한 이메일입니다" , email);
    }

    @Override
    public void sendLoginBlocked(String email){
        log.info("[개발용 메일] 받는 사람: {}, 비밀번호를 10번 틀려 로그인을 막았습니다. 비밀번호 찾기에서 새 비밀번호를 정해 주세요" , email);
    }
}
