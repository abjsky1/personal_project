package backend.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.MessageTag;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;

// SES로 보내는 메일 (JM-114 둘째 조각). 진짜 SES 대신 가짜 SesV2Client에 넘긴 요청을 본다
// 진짜 SES로는 운영에 배포한 뒤 관리자 화면의 시험(시뮬레이터 주소)으로 본다
class SesMemberMailerTest {

    private final SesV2Client ses = mock(SesV2Client.class);
    private final SesMemberMailer mailer = new SesMemberMailer(ses , "macros-mail");

    @Test
    void 가입_코드는_찍먹의_no_reply_주소에서_구성_세트와_꼬리표를_붙여_보낸다(){
        when(ses.sendEmail(any(SendEmailRequest.class))).thenReturn(SendEmailResponse.builder().messageId("m-1").build());

        mailer.sendSignupCode("someone@example.com" , "123456");

        SendEmailRequest request = sent();
        // 보낸 사람: 찍먹 <no-reply@jjikmuk.com> ("찍먹"을 UTF-8로 바꿔 Base64로 적은 것)
        assertThat(request.fromEmailAddress()).isEqualTo("=?UTF-8?B?7LCN66i5?= <no-reply@jjikmuk.com>");
        assertThat(request.destination().toAddresses()).containsExactly("someone@example.com");
        // 구성 세트가 있어야 반송과 스팸 신고 알림이 우편함으로 간다
        assertThat(request.configurationSetName()).isEqualTo("macros-mail");
        assertThat(request.emailTags()).containsExactly(MessageTag.builder().name("kind").value("SIGNUP_CODE").build());
        assertThat(request.content().simple().subject().data()).isEqualTo("[찍먹] 가입 코드 123456");
        assertThat(request.content().simple().subject().charset()).isEqualTo("UTF-8");
        assertThat(request.content().simple().body().text().data()).contains("찍먹 가입 코드: 123456" , "10분")
                .endsWith(SesMemberMailer.FOOTER);
        // 글자만 보낸다
        assertThat(request.content().simple().body().html()).isNull();
    }

    @Test
    void 이미_가입한_이메일과_로그인_막힘은_코드_없이_로그인_화면_주소를_넣는다(){
        mailer.sendAlreadyMember("member@example.com");
        SendEmailRequest already = sent();
        assertThat(already.emailTags()).containsExactly(MessageTag.builder().name("kind").value("ALREADY_MEMBER").build());
        assertThat(already.content().simple().body().text().data()).contains("https://jjikmuk.com/login");

        clearInvocations(ses);
        mailer.sendLoginBlocked("member@example.com");
        SendEmailRequest blocked = sent();
        assertThat(blocked.emailTags()).containsExactly(MessageTag.builder().name("kind").value("LOGIN_BLOCKED").build());
        assertThat(blocked.content().simple().subject().data()).isEqualTo("[찍먹] 비밀번호를 10번 틀려 로그인을 막았어요");
        assertThat(blocked.content().simple().body().text().data()).contains("비밀번호 찾기" , "https://jjikmuk.com/login");
    }

    @Test
    void 시험_메일은_시뮬레이터_주소로만_간다(){
        assertThat(mailer.sendTest(SesMemberMailer.Simulator.SUPPRESSED)).isTrue();

        SendEmailRequest request = sent();
        assertThat(request.destination().toAddresses()).containsExactly("suppressionlist@simulator.amazonses.com");
        assertThat(request.emailTags()).containsExactly(MessageTag.builder().name("kind").value("TEST").build());
        assertThat(SesMemberMailer.Simulator.SUCCESS.address()).isEqualTo("success@simulator.amazonses.com");
        assertThat(SesMemberMailer.Simulator.BOUNCE.address()).isEqualTo("bounce@simulator.amazonses.com");
        assertThat(SesMemberMailer.Simulator.COMPLAINT.address()).isEqualTo("complaint@simulator.amazonses.com");
    }

    // 보내지 못해도 가입과 로그인 화면은 그대로 넘어간다 (ERROR 로그로 운영자에게 알린다)
    @Test
    void SES가_거절하거나_닿지_않아도_예외를_던지지_않는다(){
        when(ses.sendEmail(any(SendEmailRequest.class))).thenThrow(SesV2Exception.builder()
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("MessageRejected").build()).build());
        assertThatCode(() -> mailer.sendSignupCode("someone@example.com" , "123456")).doesNotThrowAnyException();
        assertThat(mailer.sendTest(SesMemberMailer.Simulator.BOUNCE)).isFalse();

        when(ses.sendEmail(any(SendEmailRequest.class))).thenThrow(SdkClientException.create("no network"));
        assertThatCode(() -> mailer.sendLoginBlocked("member@example.com")).doesNotThrowAnyException();
        assertThat(mailer.sendTest(SesMemberMailer.Simulator.BOUNCE)).isFalse();
    }

    // 가짜 SES가 마지막으로 받은 요청
    private SendEmailRequest sent(){
        ArgumentCaptor<SendEmailRequest> request = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(ses).sendEmail(request.capture());
        return request.getValue();
    }
}
