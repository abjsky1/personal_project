package backend.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;

import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

// 우편함 읽기 (JM-114). 진짜 SQS 대신 가짜 SqsClient로 꺼내기, 적기, 지우기의 차례를 본다
class MailEventReaderTest {

    private static final String URL = "https://sqs.ap-northeast-2.amazonaws.com/000000000000/macros-mail-events";

    private final SqsClient sqs = mock(SqsClient.class);
    private final MailEventRecorder recorder = mock(MailEventRecorder.class);
    private final MailEventReader reader = new MailEventReader(sqs , recorder , "macros-mail-events" , 20 , Duration.ofMillis(10));

    @Test
    void 우편함에서_꺼낸_알림을_하나씩_적고_지운다(){
        when(sqs.getQueueUrl(any(GetQueueUrlRequest.class))).thenReturn(GetQueueUrlResponse.builder().queueUrl(URL).build());
        when(sqs.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(
                ReceiveMessageResponse.builder().messages(message("b-1" , "r-1") , message("b-2" , "r-2")).build() ,
                ReceiveMessageResponse.builder().build());

        assertThat(reader.pollOnce()).isEqualTo(2);
        // 두 번째는 20초 동안 아무것도 오지 않은 것
        assertThat(reader.pollOnce()).isZero();

        verify(recorder).record("b-1");
        verify(recorder).record("b-2");
        ArgumentCaptor<DeleteMessageRequest> deleted = ArgumentCaptor.forClass(DeleteMessageRequest.class);
        verify(sqs , times(2)).deleteMessage(deleted.capture());
        assertThat(deleted.getAllValues()).extracting(DeleteMessageRequest::receiptHandle).containsExactly("r-1" , "r-2");
        assertThat(deleted.getAllValues()).extracting(DeleteMessageRequest::queueUrl).containsOnly(URL);
        // 우편함 주소는 처음 한 번만 이름으로 찾는다
        verify(sqs , times(1)).getQueueUrl(any(GetQueueUrlRequest.class));
        // 오래 기다리기(20초)로, 한 번에 10개까지
        ArgumentCaptor<ReceiveMessageRequest> received = ArgumentCaptor.forClass(ReceiveMessageRequest.class);
        verify(sqs , times(2)).receiveMessage(received.capture());
        assertThat(received.getValue().waitTimeSeconds()).isEqualTo(20);
        assertThat(received.getValue().maxNumberOfMessages()).isEqualTo(10);
    }

    // 적지 못한 알림은 우편함에 남겨 두어 30초 뒤 다시 읽는다
    @Test
    void 적지_못하면_지우지_않는다(){
        when(sqs.getQueueUrl(any(GetQueueUrlRequest.class))).thenReturn(GetQueueUrlResponse.builder().queueUrl(URL).build());
        when(sqs.receiveMessage(any(ReceiveMessageRequest.class))).thenReturn(
                ReceiveMessageResponse.builder().messages(message("b-1" , "r-1")).build());
        doThrow(new DataAccessResourceFailureException("DB down")).when(recorder).record("b-1");

        assertThatThrownBy(reader::pollOnce).isInstanceOf(DataAccessResourceFailureException.class);

        verify(sqs , never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    // 우편함에 닿지 않으면(권한이 없음 등) 쉬었다가 다시 열고, 끄면 스레드가 끝난다
    // 쉬지 않고 다시 열면(SQS 요청이 쌓여 요금이 나는 쪽) 300 ms에 수천 번이 되어 위 한도에 걸린다. 10 ms씩 쉬면 30번 안팎
    @Test
    void 실패해도_멈추지_않고_쉬었다가_다시_열며_끄면_끝난다() throws InterruptedException{
        when(sqs.getQueueUrl(any(GetQueueUrlRequest.class))).thenThrow(SdkClientException.create("no permission"));

        reader.start();
        assertThat(reader.isRunning()).isTrue();
        Thread.sleep(300);

        reader.stop();
        reader.worker.join(2000);
        assertThat(reader.worker.isAlive()).isFalse();
        assertThat(reader.isRunning()).isFalse();
        verify(sqs , atLeast(MailEventReader.ALERT_AFTER)).getQueueUrl(any(GetQueueUrlRequest.class));
        verify(sqs , atMost(60)).getQueueUrl(any(GetQueueUrlRequest.class));
    }

    private static Message message(String body , String receiptHandle){
        return Message.builder().messageId("id-" + body).body(body).receiptHandle(receiptHandle).build();
    }
}
