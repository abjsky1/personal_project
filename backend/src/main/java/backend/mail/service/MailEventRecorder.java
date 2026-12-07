package backend.mail.service;

import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import backend.mail.model.entity.MailEventType;
import backend.mail.model.entity.MailKind;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// SES 알림(우편함에서 꺼낸 JSON 하나)을 읽어 mail_events에 한 줄 남긴다 (JM-114, 기획서 20.7)
//
// ① 알림의 모양: 우편함 구독에서 "원시 메시지 전송"을 켜서, 본문이 SES 알림 JSON 그대로다 (SNS 봉투가 없다)
//    {"eventType":"Bounce", "bounce":{"bounceType":"Permanent", "bounceSubType":"General", "timestamp":...},
//     "mail":{"messageId":..., "timestamp":..., "destination":["..."], "tags":{"kind":["SIGNUP_CODE"]}}}
//    구독을 다시 만들다 원시 전송이 꺼지면 SNS 봉투({"Type":"Notification", "Message":"알림 JSON 글"})에 싸여 온다. 그때는 봉투를 벗겨 읽는다
// ② 알림이 아닌 글은 남기지 않고 넘어간다. 구성 세트에 SNS를 붙일 때 SES가 보내는 확인 글("Successfully validated SNS topic ...")만 INFO,
//    다른 것은 WARN 한 줄 (설정이 바뀌어 알림을 모두 놓치는 것을 알아채게. 본문은 받는 주소가 들어 있어 남기지 않고 종류와 길이만)
// ③ 같은 알림이 두 번 오면 두 번째는 넣지 않는다 (메일 번호, 종류, 때가 같은 줄. 표의 유일 색인과 INSERT IGNORE)
//    IGNORE는 다른 오류(너무 긴 값)도 경고로 바꾸므로, 긴 값은 넣기 전에 칸 길이만큼 자른다
// ④ DB에 넣지 못하면 예외를 그대로 던진다: 읽는 쪽(MailEventReader)이 우편함에서 지우지 않아 조금 뒤 다시 읽는다
// ⑤ 반송과 스팸 신고는 WARN 한 줄을 남긴다 (받는 주소는 넣지 않고 도메인만). 전달과 늦어짐은 INFO
@Slf4j
@Service
@RequiredArgsConstructor
public class MailEventRecorder {

    private static final String INSERT = "INSERT IGNORE INTO mail_events"
            + " (type, detail, kind, recipient_domain, ses_message_id, sent_at, event_at, delivery_ms, created_at)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

    // 칸마다의 SQL 타입. 빈 값(null)을 보낼 때도 드라이버에 타입을 물어보지 않게 미리 정해 둔다 (UserEventRecorder와 같다)
    private static final int[] TYPES = {Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR,
            Types.TIMESTAMP, Types.TIMESTAMP, Types.INTEGER, Types.TIMESTAMP};

    // SES가 SNS를 붙일 때 보내는 확인 글의 앞부분
    private static final String VALIDATION = "Successfully validated SNS topic";

    // 칸 길이 (MailEvent)
    static final int MAX_DETAIL = 60;
    static final int MAX_DOMAIN = 255;
    static final int MAX_MESSAGE_ID = 100;

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    // 알림 하나에서 남길 값
    record Parsed(MailEventType type , String detail , MailKind kind , String recipientDomain , String sesMessageId ,
            Instant sentAt , Instant eventAt , Integer deliveryMs) {
    }

    // body: 우편함 메시지 본문
    public void record(String body){
        Parsed event;
        try{
            event = parse(body);
        }catch(RuntimeException e){
            // 읽다가 생각하지 못한 값을 만나도 같은 알림을 우편함에서 계속 다시 읽지 않게 넘어간다 (DB 오류는 아래에서 그대로 던진다)
            log.warn("Mail event skipped, could not read: error={}" , e.getClass().getSimpleName());
            return;
        }
        if(event == null){
            int length = body == null ? 0 : body.length();
            if(body != null && body.startsWith(VALIDATION)){
                log.info("Mail event skipped, SNS topic check: length={}" , length);
            }
            else{
                log.warn("Mail event skipped, not an SES event: type={}, length={}" , shapeOf(body) , length);
            }
            return;
        }
        int saved = jdbcTemplate.update(INSERT , new Object[] {
                event.type().name(), event.detail(), event.kind() == null ? null : event.kind().name(), event.recipientDomain(),
                event.sesMessageId(), utc(event.sentAt()), utc(event.eventAt()), event.deliveryMs(), utc(Instant.now())} , TYPES);
        if(saved == 0){
            log.info("Mail event already recorded: type={}" , event.type());
            return;
        }
        if(event.type() == MailEventType.BOUNCE || event.type() == MailEventType.COMPLAINT){
            log.warn("Mail event {}: kind={}, detail={}, domain={}" , event.type() , event.kind() , event.detail() , event.recipientDomain());
        }
        else{
            log.info("Mail event {}: kind={}, detail={}, deliveryMs={}" , event.type() , event.kind() , event.detail() , event.deliveryMs());
        }
    }

    // 알림이 아니면(JSON이 아님, 고르지 않은 종류, 메일 번호나 때가 없음) null
    Parsed parse(String body){
        JsonNode root = unwrap(body);
        if(root == null){
            return null;
        }
        MailEventType type = MailEventType.fromSes(root.path("eventType").asString(""));
        String messageId = root.at("/mail/messageId").asString("");
        if(type == null || messageId.isEmpty()){
            return null;
        }
        // 종류마다 자세한 내용이 담긴 칸의 이름이 다르다
        JsonNode event = switch(type){
            case BOUNCE -> root.path("bounce");
            case COMPLAINT -> root.path("complaint");
            case DELIVERY -> root.path("delivery");
            case DELAY -> root.path("deliveryDelay");
        };
        Instant sentAt = time(root.at("/mail/timestamp"));
        Instant eventAt = time(event.path("timestamp"));
        if(eventAt == null){
            eventAt = sentAt;
        }
        if(eventAt == null){
            return null;
        }
        // int에 들어가지 않는 값은 버린다 (asInt가 예외를 던져 같은 알림을 계속 다시 읽게 되지 않게)
        JsonNode took = event.path("processingTimeMillis");
        Integer deliveryMs = type == MailEventType.DELIVERY && took.isNumber() && took.canConvertToInt() ? took.asInt() : null;
        return new Parsed(type , cut(detailOf(type , event) , MAX_DETAIL) , kindOf(root.at("/mail/tags/kind/0").asString("")) ,
                domainOf(root.at("/mail/destination/0").asString("")) , cut(messageId , MAX_MESSAGE_ID) , sentAt , eventAt , deliveryMs);
    }

    // 본문을 JSON으로 읽는다. SNS 봉투면 안의 알림을 꺼낸다. JSON이 아니면 null
    private JsonNode unwrap(String body){
        try{
            JsonNode root = jsonMapper.readTree(body == null ? "" : body);
            if("Notification".equals(root.path("Type").asString("")) && root.path("Message").isString()){
                root = jsonMapper.readTree(root.path("Message").asString());
            }
            return root;
        }catch(JacksonException e){
            return null;
        }
    }

    // 넘어간 글의 종류 (로그용): eventType이나 SNS의 Type, JSON이 아니면 "not-json". 40글자까지
    private String shapeOf(String body){
        JsonNode root = unwrap(body);
        if(root == null){
            return "not-json";
        }
        String shape = root.path("eventType").asString("");
        if(shape.isEmpty()){
            shape = root.path("Type").asString("");
        }
        return shape.isEmpty() ? "unknown" : cut(shape , 40);
    }

    // 까닭 한 줄. 반송은 "종류/세부"(Permanent/OnAccountSuppressionList), 스팸 신고는 금지 목록 여부나 신고 종류(abuse), 늦어짐은 까닭
    private static String detailOf(MailEventType type , JsonNode event){
        String detail = switch(type){
            case BOUNCE -> event.path("bounceType").asString("").isEmpty() ? ""
                    : event.path("bounceType").asString("") + "/" + event.path("bounceSubType").asString("");
            case COMPLAINT -> event.path("complaintSubType").asString("").isEmpty()
                    ? event.path("complaintFeedbackType").asString("") : event.path("complaintSubType").asString("");
            case DELIVERY -> "";
            case DELAY -> event.path("delayType").asString("");
        };
        return detail.isEmpty() ? null : detail;
    }

    // 보낼 때 붙인 꼬리표. 없거나 모르는 값이면 null
    private static MailKind kindOf(String value){
        for(MailKind kind : MailKind.values()){
            if(kind.name().equals(value)){
                return kind;
            }
        }
        return null;
    }

    // 받는 주소의 @ 뒤만 소문자로 (a@Naver.com → naver.com). 주소의 앞부분은 남기지 않는다
    static String domainOf(String address){
        int at = address.lastIndexOf('@');
        if(at < 0 || at == address.length() - 1){
            return null;
        }
        return cut(address.substring(at + 1).toLowerCase(Locale.ROOT) , MAX_DOMAIN);
    }

    // "2026-12-07T03:47:16.688Z" 모양의 때. 없거나 모양이 다르면 null
    private static Instant time(JsonNode node){
        if(!node.isString()){
            return null;
        }
        try{
            return Instant.parse(node.asString());
        }catch(DateTimeParseException e){
            return null;
        }
    }

    private static String cut(String value , int max){
        return value == null || value.length() <= max ? value : value.substring(0 , max);
    }

    // 시각은 UTC로 둔다 (다른 테이블의 Instant 칸을 JPA가 저장하는 것과 같다, 기획서 9.3절)
    private static LocalDateTime utc(Instant instant){
        return instant == null ? null : LocalDateTime.ofInstant(instant , ZoneOffset.UTC);
    }
}
