package backend.push.model.dto;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import backend.push.model.entity.PushSubscription;

// 끼니 알림 설정 화면의 나머지 값 (JM-120). 칸의 값은 ReminderForm
// devices: 알림을 받는 기기들 (오래된 것부터) / ready: 서버에 푸시 열쇠가 있어 알림을 보낼 수 있는지 / publicKey: 브라우저가 구독할 때 쓰는 공개 열쇠
public record ReminderPage(List<Device> devices , boolean ready , String publicKey) {

    private static final DateTimeFormatter SINCE = DateTimeFormatter.ofPattern("M월 d일").withZone(ZoneId.of("Asia/Seoul"));

    // 기기 하나. endpoint는 화면의 script가 "이 기기"를 알아보는 데만 쓴다 (본인 화면에만 나간다)
    public record Device(String device , String since , String endpoint) {

        public static Device of(PushSubscription subscription){
            return new Device(subscription.getDevice() , SINCE.format(subscription.getCreatedAt()) , subscription.getEndpoint());
        }
    }
}
