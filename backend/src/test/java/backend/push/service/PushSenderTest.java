package backend.push.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

// 푸시 서버의 답을 보냄, 없는 자리, 실패로 나눈다 (JM-120)
class PushSenderTest {

    @Test
    void 푸시_서버의_답을_나눈다(){
        assertThat(PushSender.outcomeOf(201)).isEqualTo(PushSender.Outcome.SENT);
        assertThat(PushSender.outcomeOf(200)).isEqualTo(PushSender.Outcome.SENT);
        assertThat(PushSender.outcomeOf(404)).isEqualTo(PushSender.Outcome.GONE);
        assertThat(PushSender.outcomeOf(410)).isEqualTo(PushSender.Outcome.GONE);
        assertThat(PushSender.outcomeOf(403)).isEqualTo(PushSender.Outcome.FAILED);
        assertThat(PushSender.outcomeOf(400)).isEqualTo(PushSender.Outcome.FAILED);
        assertThat(PushSender.outcomeOf(429)).isEqualTo(PushSender.Outcome.FAILED);
        assertThat(PushSender.outcomeOf(500)).isEqualTo(PushSender.Outcome.FAILED);
        assertThat(PushSender.outcomeOf(301)).isEqualTo(PushSender.Outcome.FAILED);
    }
}
