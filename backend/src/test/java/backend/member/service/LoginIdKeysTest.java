package backend.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

// 회원이 아닌 아이디를 세는 줄의 열쇠 (JM-157). 넣은 비밀 값을 정말 쓰는지, 운영에서 비밀 값이 없으면 켜지지 않는지 본다
class LoginIdKeysTest {

    @Test
    void 열쇠는_HMAC_SHA256이다(){
        // 널리 쓰는 확인 값: 비밀 값 "key"로 만든 "The quick brown fox jumps over the lazy dog"의 HMAC-SHA256 (openssl dgst -sha256 -hmac key와 같다)
        assertThat(new LoginIdKeys("key" , true).of("The quick brown fox jumps over the lazy dog"))
                .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }

    @Test
    void 비밀_값이_다르면_열쇠가_다르다(){
        String key = new LoginIdKeys("secret-a" , true).of("nobody1");

        assertThat(key).matches("[0-9a-f]{64}");
        assertThat(new LoginIdKeys("secret-a" , true).of("nobody1")).isEqualTo(key);
        assertThat(new LoginIdKeys("secret-a" , true).of("nobody2")).isNotEqualTo(key);
        assertThat(new LoginIdKeys("secret-b" , true).of("nobody1")).isNotEqualTo(key);
        // .env를 고칠 때 붙기 쉬운 앞뒤 빈칸과 줄 바꿈은 뺀다
        assertThat(new LoginIdKeys(" secret-a\n" , true).of("nobody1")).isEqualTo(key);
        // 비어 있으면 개발용 값을 쓴다 (내 PC, CI, 테스트)
        assertThat(new LoginIdKeys("" , false).of("nobody1")).isNotEqualTo(key).isEqualTo(new LoginIdKeys(null , false).of("nobody1"));
    }

    // 운영(application-prod.properties의 app.member.login-id-key-required=true)에서는 비밀 값이 없으면 켜지지 않는다
    @Test
    void 비밀_값이_꼭_있어야_하면_없을_때_켜지지_않는다(){
        assertThatThrownBy(() -> new LoginIdKeys("" , true)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new LoginIdKeys("   " , true)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new LoginIdKeys(null , true)).isInstanceOf(IllegalStateException.class);
    }
}
