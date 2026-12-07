package backend.mail.model.entity;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// SES 알림 하나가 한 줄 (mail_events 테이블, JM-114, 기획서 20.7과 20.9)
// 샌드박스 해제 승인의 조건 "반송과 스팸 신고를 받아 기록"을 지키는 곳이다. 같은 주소로 다시 보내지 않는 일은 SES 계정 금지 목록이 한다
// 받는 주소는 도메인(naver.com)만 남긴다: 잘못 적힌 남의 주소일 수 있어서 앞부분은 어디에도 남기지 않는다
// 저장은 MailEventRecorder가 INSERT 한 문장으로 한다. 이 클래스는 테이블 모양을 정한다 (ddl-auto=update가 만든다. UserEvent와 같은 방식)
// 1년이 지난 줄은 MemberCleaner가 지운다
@Entity
@Table(name = "mail_events" , uniqueConstraints = {
        // 같은 알림이 두 번 와도(우편함은 "적어도 한 번" 준다) 한 줄만 남긴다
        @UniqueConstraint(name = "uk_mail_events_event" , columnNames = {"ses_message_id", "type", "event_at"})} ,
        indexes = {@Index(name = "idx_mail_events_created_at" , columnList = "created_at")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MailEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 종류는 MySQL enum이 아닌 글자 칸으로 만든다: 나중에 종류를 더해도 저장이 거절되지 않는다 (UserEvent와 같다)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20 , nullable = false)
    private MailEventType type;

    // 까닭: 반송은 "Permanent/General"처럼 종류와 세부, 스팸 신고는 신고 종류, 늦어짐은 늦어지는 까닭. 전달은 비어 있다
    @Column(length = 60)
    private String detail;

    // 어떤 메일인지 (보낼 때 붙인 꼬리표). SES 콘솔에서 직접 보낸 시험 메일처럼 꼬리표가 없으면 비어 있다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private MailKind kind;

    // 받는 주소의 @ 뒤 (도메인). 반송이 어느 메일 서비스에서 많은지 본다
    @Column(name = "recipient_domain" , length = 255)
    private String recipientDomain;

    // SES의 메일 번호. SES 콘솔이나 AWS 지원에 물어볼 때 쓴다
    @Column(name = "ses_message_id" , length = 100 , nullable = false)
    private String sesMessageId;

    // SES가 보내기 요청을 받은 때
    @Column(name = "sent_at")
    private Instant sentAt;

    // 알림이 생긴 때 (반송을 받은 때, 받는 서버에 닿은 때 등)
    @Column(name = "event_at" , nullable = false)
    private Instant eventAt;

    // 전달만: SES가 요청을 받아 받는 쪽 서버에 넘기기까지 걸린 시간 (밀리초)
    @Column(name = "delivery_ms")
    private Integer deliveryMs;

    // 우리가 이 줄을 남긴 때
    @Column(name = "created_at" , nullable = false)
    private Instant createdAt;
}
