package backend.member.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

// 회원이 아닌 아이디를 세는 줄(unknown_login_ids)의 열쇠를 만든다 (JM-157)
// 넣은 아이디를 그대로 두지 않는다: 아이디 칸에 비밀번호를 잘못 넣는 일이 있다. 서버의 비밀 값으로 만든 HMAC-SHA256만 둔다
// 비밀 값이 DB 밖(서버 .env의 APP_MEMBER_LOGIN_ID_KEY)에 있어서, DB만 새어 나가면 열쇠로 넣은 값을 되짚어 맞혀 볼 수 없다
// 비밀 값이 비어 있으면(내 컴퓨터, CI, 테스트) 저장소에 적힌 개발용 값을 쓰고, 서버를 켤 때 경고를 남긴다.
// 운영(application-prod.properties의 app.member.login-id-key-required=true)에서는 비어 있으면 켜지지 않는다:
// 저장소의 값은 누구나 보므로 그 값으로 만든 열쇠는 되짚어 볼 수 있다. 켜지지 않으면 배포(deploy.sh)가 옛 자리를 그대로 둔다
// 운영의 비밀 값을 바꾸면 회원이 아닌 아이디의 틀린 횟수가 처음부터 다시 세진다 (바꿀 일이 없게 한 번 정한다)
@Slf4j
@Component
public class LoginIdKeys {

    private static final String ALGORITHM = "HmacSHA256";
    private static final String DEVELOPMENT_SECRET = "jjikmuk-development-login-id-key";

    private final SecretKeySpec secret;

    public LoginIdKeys(@Value("${app.member.login-id-key:}") String secret ,
            @Value("${app.member.login-id-key-required:false}") boolean required){
        if(secret == null || secret.isBlank()){
            if(required){
                throw new IllegalStateException("APP_MEMBER_LOGIN_ID_KEY is required (app.member.login-id-key)");
            }
            log.warn("Login id key not set: using the development key (APP_MEMBER_LOGIN_ID_KEY)");
            this.secret = new SecretKeySpec(DEVELOPMENT_SECRET.getBytes(StandardCharsets.UTF_8) , ALGORITHM);
        }
        else{
            log.info("Login id key set");
            this.secret = new SecretKeySpec(secret.strip().getBytes(StandardCharsets.UTF_8) , ALGORITHM);
        }
    }

    // 이 아이디의 열쇠 (16진수 64글자). 같은 아이디는 늘 같은 열쇠다
    // Mac은 여러 요청이 같이 쓰면 안 되는 객체라 부를 때마다 만든다
    public String of(String loginId){
        try{
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(secret);
            return HexFormat.of().formatHex(mac.doFinal(loginId.getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException e){
            // HmacSHA256은 모든 자바에 있다. 여기에 오면 자바가 잘못 깔린 것이다
            throw new IllegalStateException("HmacSHA256 is not available" , e);
        }
    }
}
