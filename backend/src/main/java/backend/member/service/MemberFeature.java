// 회원가입과 로그인 (JM-114, 기획서 20.6, 20.7)
package backend.member.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;

// 회원 기능을 켤지 정하는 스위치 (app.member.enabled). 조각을 나눠 배포하는 동안 운영에서는 꺼 둔다
// 꺼져 있으면 머리 메뉴에 "로그인"이 없고, 회원 화면은 없는 주소(404)다
// 메일을 보내는 빈이 없어도 꺼진 것으로 본다: 코드를 보낼 수 없으면 가입할 수 없다 (app.member.mailer=none)
// ObjectProvider: 빈이 없을 수도 있을 때 쓰는 상자. 바로 주입받으면 빈이 없을 때 서버가 켜지지 않는다
@Component
public class MemberFeature {

    private final boolean on;

    public MemberFeature(@Value("${app.member.enabled:false}") boolean enabled , ObjectProvider<MemberMailer> mailer){
        this.on = enabled && mailer.getIfAvailable() != null;
    }

    public boolean isOn(){
        return on;
    }

    public void requireOn(){
        if(!on){
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
    }
}
