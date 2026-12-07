package backend.member.model.dto;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.Set;

import backend.member.service.DeviceNames;
import backend.userevent.model.entity.UserEvent;
import backend.userevent.model.entity.UserEventType;
import backend.visit.model.vo.Sido;

// 내 로그인 기록(계정 화면)의 한 줄: 때(한국 시각), 무슨 일, 기기, 시/도, IP
// 본인의 기록이라 IP를 그대로 보여 준다: 모르는 IP나 지역에서 로그인했으면 주인이 알아채게
// warn: 틀림과 막힘처럼 남이 했을 수도 있는 일 (화면에서 빨간 글자)
public record LoginRecord(String when , String label , boolean warn , String device , String sido , String ip) {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    private static final Set<UserEventType> WARN = EnumSet.of(UserEventType.LOGIN_WRONG , UserEventType.LOGIN_BLOCKED ,
            UserEventType.LOGIN_REFUSED , UserEventType.PASSWORD_CHECK_WRONG);

    public static LoginRecord of(UserEvent event){
        return new LoginRecord(WHEN.format(event.getCreatedAt()) , event.getType().getLabel() , WARN.contains(event.getType()) ,
                DeviceNames.of(event.getUserAgent()) , sidoOf(event.getSido()) , event.getIp() == null ? "" : event.getIp());
    }

    // 기록에는 시/도를 모르면 "알 수 없음"으로 남는다 (방문 통계와 같은 값). 옆의 "알 수 없는 기기"와 헷갈리지 않게 화면에서는 "지역 모름"
    private static String sidoOf(String sido){
        return sido == null || Sido.UNKNOWN.equals(sido) ? "지역 모름" : sido;
    }
}
