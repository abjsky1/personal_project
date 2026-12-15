package backend.push.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

// 브라우저 회사의 푸시 서버 주소만 받는다 (JM-120). 서버가 회원이 보낸 주소로 요청을 보내므로, 서버 안쪽 주소로 보내게 하지 못하게 (SSRF)
class PushEndpointsTest {

    @Test
    void 크롬_사파리_파이어폭스_엣지의_푸시_서버는_받는다(){
        assertThat(PushEndpoints.isAllowed("https://fcm.googleapis.com/fcm/send/abc:def")).isTrue();
        assertThat(PushEndpoints.isAllowed("https://web.push.apple.com/QGz9xyz")).isTrue();
        assertThat(PushEndpoints.isAllowed("https://updates.push.services.mozilla.com/wpush/v2/gAAA")).isTrue();
        assertThat(PushEndpoints.isAllowed("https://wns2-pn1p.notify.windows.com/w/?token=abc")).isTrue();
        assertThat(PushEndpoints.isAllowed("https://FCM.googleapis.com:443/fcm/send/abc")).isTrue();
    }

    @Test
    void 서버_안쪽이나_다른_곳의_주소는_받지_않는다(){
        assertThat(PushEndpoints.isAllowed("http://169.254.169.254/latest/meta-data/")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://169.254.169.254/latest/meta-data/")).isFalse();
        assertThat(PushEndpoints.isAllowed("http://fcm.googleapis.com/fcm/send/abc")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://fcm.googleapis.com.evil.example/fcm/send/abc")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://evilpush.apple.com.example/x")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://notpush.apple.com/x")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://user@fcm.googleapis.com/fcm/send/abc")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://fcm.googleapis.com:8443/fcm/send/abc")).isFalse();
        assertThat(PushEndpoints.isAllowed("https://localhost/x")).isFalse();
        assertThat(PushEndpoints.isAllowed("not a url")).isFalse();
        assertThat(PushEndpoints.isAllowed("")).isFalse();
        assertThat(PushEndpoints.isAllowed(null)).isFalse();
        assertThat(PushEndpoints.isAllowed("https://fcm.googleapis.com/" + "a".repeat(500))).isFalse();
    }
}
