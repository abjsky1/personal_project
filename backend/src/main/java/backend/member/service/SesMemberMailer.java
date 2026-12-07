package backend.member.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import backend.mail.model.entity.MailKind;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.MessageTag;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

// 운영의 메일: Amazon SES로 보낸다 (app.member.mailer=ses, JM-114 둘째 조각, 기획서 20.7)
//
// ① 보내는 주소는 no-reply@jjikmuk.com, 구성 세트는 macros-mail: 반송, 스팸 신고, 전달, 늦어짐 알림이 SNS를 거쳐 우편함(SQS)으로 가고
//    MailEventReader가 꺼내 mail_events에 남긴다. 메일마다 꼬리표 kind(MailKind)를 붙여 알림이 어느 메일의 것인지 안다
// ② 서버의 권한은 이 주소로 보내기(ses:SendEmail, 보내는 주소가 no-reply@jjikmuk.com일 때만)와 우편함 읽기뿐이다 (IAM 역할 macros-ec2의 인라인 정책 macros-mail)
// ③ 로그에 받는 주소와 코드를 남기지 않는다. 보내는 데 걸린 시간만 남긴다 (tookMs)
// ④ 보내지 못하면 ERROR 한 줄 (에러 경보 메일이 운영자에게 간다) 뒤 그냥 지나간다: 화면은 보낸 것처럼 넘어가고, 가입하는 사람은 1분 뒤 코드를 다시 받을 수 있다
// ⑤ 글자만 보낸다 (HTML 없음). 링크는 jjikmuk.com 주소 그대로 (열기와 클릭 추적은 끄고 쓰지 않는다)
@Slf4j
@Component
@ConditionalOnProperty(name = "app.member.mailer" , havingValue = "ses")
public class SesMemberMailer implements MemberMailer {

    static final String FROM_ADDRESS = "no-reply@jjikmuk.com";
    // 받는 사람에게 보이는 보낸 사람: 찍먹 <no-reply@jjikmuk.com>. 한글 이름은 메일 머리의 규칙(MIME encoded-word)대로 바꿔 적는다
    static final String FROM = "=?UTF-8?B?" + Base64.getEncoder().encodeToString("찍먹".getBytes(StandardCharsets.UTF_8)) + "?= <"
            + FROM_ADDRESS + ">";
    static final String SITE = "https://jjikmuk.com";

    // 메일 끝에 붙는 말
    static final String FOOTER = "\n\n이 메일은 보내기 전용이라 답장을 받지 않아요.\n찍먹 " + SITE;

    // 관리자 화면의 시험: SES 메일박스 시뮬레이터 주소. 실제 사람에게 가지 않고, 반송이나 스팸 신고가 와도 우리 평판에 세지 않는다
    // (해제 승인의 조건: 시험 메일은 실제 주소가 아니라 시뮬레이터로)
    public enum Simulator {
        SUCCESS("success" , "전달"),
        BOUNCE("bounce" , "반송"),
        COMPLAINT("complaint" , "스팸 신고"),
        SUPPRESSED("suppressionlist" , "금지 목록");

        private final String user;
        private final String label;

        Simulator(String user , String label){
            this.user = user;
            this.label = label;
        }

        public String address(){
            return user + "@simulator.amazonses.com";
        }

        public String getLabel(){
            return label;
        }
    }

    private final SesV2Client ses;
    private final String configurationSet;

    @Autowired
    public SesMemberMailer(@Value("${app.mail.region}") String region , @Value("${app.mail.configuration-set}") String configurationSet){
        // SesV2Client: SES와 통신하는 도구. 열쇠 없이 서버의 IAM 역할(macros-ec2)로 들어간다 (S3ImageStorage와 같다)
        // 보내기는 가입하는 사람의 요청 안에서 돈다. SES가 답하지 않을 때 기본값(한 번에 30초, 세 번)만큼 화면이 멈추지 않게
        // 한 번에 4초, 다시 하기까지 모두 10초에 끊는다 (끊기면 보내지 못한 것으로 ERROR 한 줄)
        this(SesV2Client.builder().region(Region.of(region))
                .overrideConfiguration(c -> c.apiCallAttemptTimeout(Duration.ofSeconds(4)).apiCallTimeout(Duration.ofSeconds(10)))
                .build() , configurationSet);
    }

    // 가짜 SesV2Client를 넣어 보는 테스트도 이 생성자를 쓴다
    SesMemberMailer(SesV2Client ses , String configurationSet){
        this.ses = ses;
        this.configurationSet = configurationSet;
    }

    @Override
    public void sendSignupCode(String email , String code){
        // 코드를 제목에도 넣는다: 휴대폰 알림만 보고도 넣을 수 있게
        send(MailKind.SIGNUP_CODE , email , "[찍먹] 가입 코드 " + code ,
                "찍먹 가입 코드: " + code + "\n\n"
                        + "가입 화면에 이 코드를 넣어 주세요. 코드는 10분 동안 쓸 수 있어요.\n\n"
                        + "찍먹에 가입하려 한 적이 없다면 이 메일은 지워 주세요. 다른 사람이 이메일을 잘못 적었을 수 있어요.");
    }

    @Override
    public void sendAlreadyMember(String email){
        send(MailKind.ALREADY_MEMBER , email , "[찍먹] 이미 가입한 이메일이에요" ,
                "이 이메일로 찍먹에 가입하려는 요청이 있었는데, 이 이메일로 가입한 계정이 이미 있어요.\n\n"
                        + "본인이 가입하려 했다면 그 계정으로 로그인해 주세요. 아이디나 비밀번호가 기억나지 않으면 로그인 화면에서 찾을 수 있어요.\n"
                        + SITE + "/login\n\n"
                        + "가입하려 한 적이 없다면 이 메일은 지워 주세요. 계정은 그대로예요.");
    }

    @Override
    public void sendLoginBlocked(String email){
        send(MailKind.LOGIN_BLOCKED , email , "[찍먹] 비밀번호를 10번 틀려 로그인을 막았어요" ,
                "찍먹 계정의 비밀번호가 10번 틀려서, 비밀번호로 로그인하는 것을 막았어요.\n\n"
                        + "새 비밀번호를 정하면 다시 로그인할 수 있어요. 아래 비밀번호 찾기에서 아이디와 이메일을 넣어 주세요.\n"
                        + SITE + "/find/password\n\n"
                        + "이미 로그인해 둔 기기는 그대로 쓸 수 있어요. 새 비밀번호를 정하면 그 기기들도 로그아웃돼요.\n"
                        + "본인이 틀린 것이 아니라면 다른 사람이 비밀번호를 맞혀 보려 한 것일 수 있어요. 새 비밀번호는 다른 곳에서 쓰지 않는 것으로 정해 주세요.");
    }

    @Override
    public void sendLoginId(String email , String loginId){
        // 아이디는 제목에 넣지 않는다 (휴대폰 잠금 화면의 알림에 보이지 않게)
        send(MailKind.FIND_ID , email , "[찍먹] 아이디 찾기" ,
                "이 이메일로 가입한 찍먹 아이디: " + loginId + "\n\n"
                        + "이 아이디로 로그인해 주세요.\n"
                        + SITE + "/login\n\n"
                        + "비밀번호가 기억나지 않으면 비밀번호 찾기에서 새로 정할 수 있어요.\n"
                        + SITE + "/find/password\n\n"
                        + "아이디 찾기를 한 적이 없다면 이 메일은 지워 주세요. 계정은 그대로예요.");
    }

    @Override
    public void sendNoAccountForId(String email){
        send(MailKind.FIND_ID_NONE , email , "[찍먹] 이 이메일로 가입한 계정이 없어요" ,
                "이 이메일로 찍먹 아이디 찾기 요청이 있었는데, 이 이메일로 가입한 계정이 없어요.\n\n"
                        + "다른 이메일로 가입했을 수 있어요. 아이디 찾기에서 다른 이메일을 넣어 보세요.\n"
                        + SITE + "/find/id\n\n"
                        + "아이디 찾기를 한 적이 없다면 이 메일은 지워 주세요. 다른 사람이 이메일을 잘못 적었을 수 있어요.");
    }

    @Override
    public void sendPasswordCode(String email , String code){
        // 가입 코드와 달리 코드를 제목에 넣지 않고, 본문도 안내를 먼저 쓰고 코드는 아래에 둔다:
        // 휴대폰 잠금 화면의 알림(제목과 본문 첫머리)만 보고 남이 비밀번호를 바꿀 수 없게
        send(MailKind.PASSWORD_CODE , email , "[찍먹] 비밀번호 찾기 코드" ,
                "찍먹 비밀번호 찾기 요청이 있었어요. 비밀번호 찾기 화면에 아래 코드를 넣으면 새 비밀번호를 정할 수 있어요. 코드는 10분 동안 쓸 수 있어요.\n\n"
                        + "코드: " + code + "\n\n"
                        + "비밀번호 찾기를 한 적이 없다면 이 메일은 지워 주세요. 코드를 넣지 않으면 비밀번호는 그대로예요. 코드는 누구에게도 알려 주지 마세요.");
    }

    @Override
    public void sendNoAccountForPassword(String email){
        send(MailKind.PASSWORD_NONE , email , "[찍먹] 비밀번호 찾기: 맞는 계정이 없어요" ,
                "이 이메일로 찍먹 비밀번호 찾기 요청이 있었는데, 넣은 아이디와 이 이메일이 함께 맞는 계정이 없어요.\n\n"
                        + "아이디가 기억나지 않으면 아이디 찾기에서 이메일로 받을 수 있어요.\n"
                        + SITE + "/find/id\n\n"
                        + "비밀번호 찾기를 한 적이 없다면 이 메일은 지워 주세요. 다른 사람이 이메일을 잘못 적었을 수 있어요.");
    }

    // 관리자 화면의 메일 시험. 받는 곳은 시뮬레이터뿐이다. SES가 받았으면 true
    public boolean sendTest(Simulator to){
        return send(MailKind.TEST , to.address() , "[찍먹] 메일 시험 (" + to.getLabel() + ")" ,
                "관리자 화면에서 보낸 시험 메일이에요. SES 메일박스 시뮬레이터로만 보내요.");
    }

    // SES가 받았으면 true (받는 쪽에 닿았는지는 나중에 알림으로 온다)
    private boolean send(MailKind kind , String to , String subject , String text){
        SendEmailRequest request = SendEmailRequest.builder()
                .fromEmailAddress(FROM)
                .destination(Destination.builder().toAddresses(to).build())
                .content(EmailContent.builder().simple(Message.builder()
                        .subject(utf8(subject))
                        .body(Body.builder().text(utf8(text + FOOTER)).build())
                        .build()).build())
                .configurationSetName(configurationSet)
                .emailTags(MessageTag.builder().name("kind").value(kind.name()).build())
                .build();
        long started = System.nanoTime();
        try{
            ses.sendEmail(request);
            log.info("Mail sent: kind={}, tookMs={}" , kind , (System.nanoTime() - started) / 1_000_000);
            return true;
        }catch(AwsServiceException e){
            // SES가 돌려준 오류는 오류 이름(MessageRejected, Throttling 등)만 남긴다. 오류 글에는 받는 주소가 들어갈 수 있다
            String error = e.awsErrorDetails() == null ? e.getClass().getSimpleName() : e.awsErrorDetails().errorCode();
            log.error("Mail send failed: kind={}, error={}, tookMs={}" , kind , error , (System.nanoTime() - started) / 1_000_000);
        }catch(RuntimeException e){
            // SES에 닿지 못함 (네트워크, 권한 정보를 못 받음 등)
            log.error("Mail send failed: kind={}, error={}, tookMs={}" , kind , e.getClass().getSimpleName() ,
                    (System.nanoTime() - started) / 1_000_000);
        }
        return false;
    }

    private static Content utf8(String data){
        return Content.builder().data(data).charset("UTF-8").build();
    }
}
