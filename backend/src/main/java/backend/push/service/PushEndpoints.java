package backend.push.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;

// 브라우저 회사의 푸시 서버 주소인지 본다 (JM-120)
// 서버는 회원의 브라우저가 알려 준 주소로 알림을 보낸다. 아무 주소나 받으면 서버 안쪽의 주소(EC2 메타데이터 169.254.169.254,
// 같은 망의 DB 등)로 서버가 대신 요청을 보내게 만들 수 있다 (SSRF). 그래서 https이고, 알려진 푸시 서버의 이름일 때만 받는다
final class PushEndpoints {

    // DB 칸의 길이 (PushSubscription.endpoint)
    static final int MAX_LENGTH = 500;

    // 이름이 똑같아야 하는 서버: 크롬, 엣지, 삼성 인터넷 등 크로뮴 브라우저(구글 FCM), 파이어폭스(모질라), 사파리와 아이폰 홈 화면 앱(애플)
    private static final List<String> HOSTS = List.of("fcm.googleapis.com" , "updates.push.services.mozilla.com" , "web.push.apple.com");
    // 이 이름으로 끝나는 서버: 윈도의 엣지(wns2-....notify.windows.com처럼 앞이 바뀐다)
    private static final List<String> HOST_SUFFIXES = List.of(".notify.windows.com");

    private PushEndpoints(){
    }

    static boolean isAllowed(String endpoint){
        if(endpoint == null || endpoint.isEmpty() || endpoint.length() > MAX_LENGTH){
            return false;
        }
        URI uri;
        try{
            uri = new URI(endpoint);
        }catch(URISyntaxException e){
            return false;
        }
        // 사용자 이름이 붙은 주소(https://a@b)와 다른 포트는 받지 않는다
        if(!"https".equals(uri.getScheme()) || uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)){
            return false;
        }
        String host = uri.getHost();
        if(host == null){
            return false;
        }
        String lower = host.toLowerCase(Locale.ROOT);
        return HOSTS.contains(lower) || HOST_SUFFIXES.stream().anyMatch(lower::endsWith);
    }
}
