package backend.userevent.model.vo;

import jakarta.servlet.http.HttpServletRequest;

// 요청을 보낸 쪽: 기록(user_events)에 남길 IP와 User-Agent (JM-114)
// 서비스가 HttpServletRequest를 받지 않게, 컨트롤러가 이것으로 바꿔서 넘긴다
public record Requester(String ip , String userAgent) {

    // user_events의 칸 길이. 넘으면 앞부분만 남긴다 (길다고 저장이 거절되어 기록을 잃지 않게)
    static final int MAX_IP = 45;
    static final int MAX_AGENT = 512;

    // getRemoteAddr(): 운영에서는 nginx가 넘겨준 사람의 IP다 (server.forward-headers-strategy=native, 기획서 10절)
    public static Requester of(HttpServletRequest request){
        return new Requester(cut(request.getRemoteAddr() , MAX_IP) , cut(request.getHeader("User-Agent") , MAX_AGENT));
    }

    private static String cut(String value , int max){
        return value == null || value.length() <= max ? value : value.substring(0 , max);
    }
}
