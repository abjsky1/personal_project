package backend.common.web;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// 앱 API(/api/**)로 오는 요청 본문의 크기 한도 (JM-129). 넘으면 본문을 읽기 전에 413 REQUEST_TOO_LARGE로 끊는다
// 까닭: JSON 본문은 Jackson이 글자를 통째로 메모리에 읽는다. nginx는 사진 때문에 20MB까지 받아 주므로, 한도가 없으면
// 20MB 본문의 요청 하나가 힙을 80MB에서 120MB 잡고, 운영과 같은 힙(512MB)에 넷에서 여섯을 동시에 보내면
// 오래 사는 칸이 99.9%까지 차서 다른 일이 함께 있으면 OutOfMemoryError가 난다 (로컬 측정, 기록 저장소 JM-129)
// 웹의 form은 Tomcat이 2MB에서 끊어서 이 일이 없다. 앱의 댓글 본문은 가장 커도 몇 KB라 64KB면 넉넉하다
// 본문 길이는 Content-Length로 본다. 운영에서는 nginx가 본문을 다 받은 뒤 길이를 붙여 넘기므로 늘 있다
// (길이 없이 나눠 보내는 본문은 nginx를 거치지 않는 로컬에서만 생기고, 그때는 이 검사를 건너뛴다)
// 걸어 두는 주소는 ApiBodyLimitConfig에 있다. 앱의 글 올리기(POST /api/posts, JM-130)는 빼고, 사진의 한도(multipart)를 따로 둔다
//
// HandlerInterceptor: Controller 메서드가 실행되기 직전에 끼어든다. @RequestBody는 Controller 메서드를 부를 때 읽으므로,
// preHandle에서 예외를 던지면 본문은 읽히지 않는다. 예외는 ApiExceptionHandler가 JSON으로 바꾼다
// 다만 multipart 본문은 Spring이 이보다 먼저(DispatcherServlet이 주소를 고르기 전에) 다 읽어 둔다 (JM-134 검토).
// 그래서 JSON 주소에 multipart를 보내면 nginx가 받아 주는 20MB까지 읽은 뒤에 413이다. 사진 올리기 주소도 받는 크기라 새로 늘어나는 짐은 아니다
// (요청 한도는 사진 여러 장으로 41MB지만, nginx가 사진 올리기 두 주소 말고는 20MB에서 막는다. JM-56)
@Component
public class ApiBodyLimitInterceptor implements HandlerInterceptor {

    // 64KB (65,536바이트)
    public static final long MAX_BODY_BYTES = 64 * 1024;

    @Override
    public boolean preHandle(HttpServletRequest request , HttpServletResponse response , Object handler){
        // getContentLengthLong(): 요청 머리글의 본문 길이. 모르면 -1 (본문이 없는 GET도 -1이나 0)
        if(request.getContentLengthLong() > MAX_BODY_BYTES){
            throw new BusinessException(ErrorCode.REQUEST_TOO_LARGE);
        }
        return true;
    }
}
