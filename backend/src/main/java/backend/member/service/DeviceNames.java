package backend.member.service;

// 로그인 기록(계정 화면)에 보일 기기 이름: User-Agent에서 기기와 브라우저를 읽는다. 예: "아이폰, 사파리", "윈도우, 크롬"
// 기록에는 User-Agent 전체가 남아 있고(user_events), 여기서는 화면에 보일 이름만 만든다
public final class DeviceNames {

    private DeviceNames(){
    }

    public static String of(String userAgent){
        if(userAgent == null || userAgent.isBlank()){
            return "알 수 없음";
        }
        String device = deviceOf(userAgent);
        String browser = browserOf(userAgent);
        if(device.equals("맥") && browser.equals("사파리")){
            device = "맥 또는 아이패드";
        }
        return browser.isEmpty() ? device : device + ", " + browser;
    }

    // 아이패드의 사파리는 "Macintosh"라고 보내서 맥과 가리지 못한다 (iPadOS 13부터). 그래서 맥의 사파리는 "맥 또는 아이패드"로 보인다
    // 모르는 기기가 보이면 비밀번호를 바꾸라고 안내하는 화면이라, 아이패드만 쓰는 사람이 "맥"을 보고 놀라지 않게 (PR 전 검토 12-07)
    private static String deviceOf(String ua){
        if(ua.contains("iPhone")){
            return "아이폰";
        }
        if(ua.contains("iPad")){
            return "아이패드";
        }
        if(ua.contains("Android")){
            return "안드로이드";
        }
        if(ua.contains("Windows")){
            return "윈도우";
        }
        if(ua.contains("Macintosh") || ua.contains("Mac OS X")){
            return "맥";
        }
        if(ua.contains("CrOS")){
            return "크롬북";
        }
        if(ua.contains("Linux")){
            return "리눅스";
        }
        return "알 수 없는 기기";
    }

    // 앱 안의 브라우저(카카오톡, 인스타그램, 네이버)를 먼저 본다: 그 안에도 Safari나 Chrome 글자가 들어 있다.
    // 크롬 계열(삼성 인터넷, 웨일, 엣지)도 Chrome 글자를 함께 보내서 크롬보다 먼저 본다
    private static String browserOf(String ua){
        if(ua.contains("KAKAOTALK")){
            return "카카오톡";
        }
        if(ua.contains("Instagram")){
            return "인스타그램";
        }
        if(ua.contains("NAVER")){
            return "네이버 앱";
        }
        if(ua.contains("SamsungBrowser")){
            return "삼성 인터넷";
        }
        if(ua.contains("Whale")){
            return "웨일";
        }
        if(ua.contains("Edg/") || ua.contains("EdgA/") || ua.contains("EdgiOS/")){
            return "엣지";
        }
        if(ua.contains("Firefox/") || ua.contains("FxiOS/")){
            return "파이어폭스";
        }
        if(ua.contains("CriOS/") || ua.contains("Chrome/")){
            return "크롬";
        }
        if(ua.contains("Safari/")){
            return "사파리";
        }
        return "";
    }
}
