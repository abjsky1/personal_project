package backend.member.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

// 계정 화면에 보이는 값: 휴대폰 번호와 로그인 기록의 기기 이름 (JM-114 넷째 조각)
class AccountValuesTest {

    @Test
    void 휴대폰_번호는_숫자만_남기고_휴대폰_모양만_받는다(){
        assertThat(PhoneNumbers.digitsOf(" 010 1234-5678 ")).isEqualTo("01012345678");
        assertThat(PhoneNumbers.digitsOf("")).isNull();
        assertThat(PhoneNumbers.digitsOf(" - ")).isNull();
        assertThat(PhoneNumbers.digitsOf(null)).isNull();

        assertThat(PhoneNumbers.valid("010-1234-5678")).isTrue();
        assertThat(PhoneNumbers.valid("016-123-4567")).isTrue();
        assertThat(PhoneNumbers.valid("")).isTrue();
        assertThat(PhoneNumbers.valid("02-123-4567")).isFalse();
        assertThat(PhoneNumbers.valid("012-1234-5678")).isFalse();
        assertThat(PhoneNumbers.valid("010-1234-56789")).isFalse();
        // 010은 11자리뿐이고, 옛 번호는 10자리도 있다
        assertThat(PhoneNumbers.valid("010-123-4567")).isFalse();
        assertThat(PhoneNumbers.valid("011-123-4567")).isTrue();

        assertThat(PhoneNumbers.format("01012345678")).isEqualTo("010-1234-5678");
        assertThat(PhoneNumbers.format("0161234567")).isEqualTo("016-123-4567");
        assertThat(PhoneNumbers.format(null)).isEmpty();
    }

    @Test
    void 기기_이름은_기기와_브라우저를_읽는다(){
        assertThat(DeviceNames.of("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko)"
                + " Version/18.0 Mobile/15E148 Safari/604.1")).isEqualTo("아이폰, 사파리");
        assertThat(DeviceNames.of("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0"
                + " Safari/537.36")).isEqualTo("윈도우, 크롬");
        assertThat(DeviceNames.of("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0"
                + " Safari/537.36 Edg/143.0.0.0")).isEqualTo("윈도우, 엣지");
        assertThat(DeviceNames.of("Mozilla/5.0 (Linux; Android 15; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko)"
                + " SamsungBrowser/28.0 Chrome/130.0.0.0 Mobile Safari/537.36")).isEqualTo("안드로이드, 삼성 인터넷");
        assertThat(DeviceNames.of("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko)"
                + " Mobile/15E148 KAKAOTALK 25.1.0")).isEqualTo("아이폰, 카카오톡");
        assertThat(DeviceNames.of("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko)"
                + " Mobile/15E148 Instagram 400.0.0")).isEqualTo("아이폰, 인스타그램");
        assertThat(DeviceNames.of("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko)"
                + " Version/18.0 Safari/605.1.15")).isEqualTo("맥 또는 아이패드, 사파리");
        assertThat(DeviceNames.of("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0"
                + " Safari/537.36")).isEqualTo("맥, 크롬");
        // 찍먹 앱 (JM-136): 이름표의 IOS, ANDROID로 읽는다. 앱의 이름표는 아이폰과 아이패드를 가리지 않는다
        assertThat(DeviceNames.of("JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)")).isEqualTo("아이폰 또는 아이패드, 찍먹 앱");
        assertThat(DeviceNames.of("JjikmukApp/1.2.0+7 (ANDROID 17; RELEASE)")).isEqualTo("안드로이드, 찍먹 앱");
        // 모양이 조금이라도 다르면 앱으로 보지 않는다 (AppAgent.parse는 전체가 그 모양이어야 한다)
        assertThat(DeviceNames.of("JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG) extra")).isEqualTo("알 수 없는 기기");
        assertThat(DeviceNames.of("JmTest/1.0")).isEqualTo("알 수 없는 기기");
        assertThat(DeviceNames.of(null)).isEqualTo("알 수 없음");
    }
}
