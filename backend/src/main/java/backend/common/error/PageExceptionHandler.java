package backend.common.error;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.apache.tomcat.util.http.fileupload.FileUploadException;
import org.apache.tomcat.util.http.fileupload.InvalidFileNameException;
import org.apache.tomcat.util.http.fileupload.MultipartStream;
import org.apache.tomcat.util.http.fileupload.impl.InvalidContentTypeException;
import org.slf4j.MDC;
import org.springframework.beans.InvalidPropertyException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.View;
import org.springframework.web.servlet.resource.ResourceUrlProvider;
import org.springframework.web.servlet.resource.ResourceUrlProviderExposingInterceptor;
import org.springframework.web.servlet.view.InternalResourceView;
import org.springframework.web.util.DisconnectedClientHelper;
import org.springframework.web.util.UrlPathHelper;

import backend.common.logging.TraceIdFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// 화면(JSP) 요청에서 난 예외를 받아 에러 화면(common/error.jsp)을 보여 준다.
// 없는 주소(404), 지원하지 않는 방식(405), 너무 큰 사진(413)처럼 Controller 밖에서 나는 예외도 여기로 온다.
// (@RestController의 예외는 먼저 확인되는 ApiExceptionHandler가 JSON으로 처리한다)
// 앱 API 주소(/api/)로 온 요청은 여기로 와도 화면 대신 같은 모양의 오류 JSON으로 답한다 (JM-130, 아래 writeJson)
//
// @ControllerAdvice: 모든 Controller에 공통으로 적용되는 클래스라는 표시 (@RestControllerAdvice와 달리 화면을 돌려줄 수 있다)
// @Order(가장 나중): ApiExceptionHandler보다 뒤에 확인한다.
@Slf4j
@ControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
@RequiredArgsConstructor
public class PageExceptionHandler {

    // 앱 API 주소의 앞부분. 이 주소들로 온 요청의 오류는 화면 대신 오류 JSON으로 답한다 (JM-130)
    private static final String API_PREFIX = "/api/";

    // JSP가 그리는 요청 방식 (JSP 2.3부터의 규칙). 이 밖의 방식으로 온 요청의 에러 화면은 AnyMethodErrorView로 그린다 (JM-138)
    private static final Set<String> JSP_METHODS = Set.of("GET" , "POST" , "HEAD");

    // 어느 방식으로 온 요청에도 에러 화면을 그리는 화면 객체 (JM-138, 맨 아래의 클래스). 값을 갖지 않아 하나를 만들어 같이 쓴다
    private static final View ANY_METHOD_ERROR_VIEW = new AnyMethodErrorView();

    // 오류 JSON을 쓰는 변환기 (Spring Boot가 만들어 둔 것. Controller가 JSON으로 답할 때 쓰는 것과 같다)
    private final JsonMapper jsonMapper;

    // 정적 파일 주소에 파일 내용의 지문을 붙이는 계산기 (Spring MVC가 만들어 둔 것). 에러 화면에도 지문이 붙게 요청에 넣는다 (JM-139, 아래 exposeResourceUrls)
    private final ResourceUrlProvider resourceUrlProvider;

    // 1. 우리 코드가 던진 BusinessException (게시글 없음 등) → ErrorCode에 적힌 상태와 메시지로 에러 화면
    // 예상한 실패라서 스택 트레이스 없이 한 줄만 남긴다.
    @ExceptionHandler(BusinessException.class)
    public ModelAndView handleBusinessException(BusinessException e , HttpServletRequest request , HttpServletResponse response){
        log.warn("Business error: {}" , e.getErrorCode());
        return errorPage(request , response , e.getErrorCode().getStatus() , e.getErrorCode() , HttpHeaders.EMPTY);
    }

    // 2. 주소나 form의 값을 서버(Tomcat)가 읽지 못함 (JM-107)
    // 예: 글자가 깨진 값(?page=%zz, %ED%95), 값이 1,000개를 넘음, 2MB가 넘는 form
    // Tomcat 11은 값을 처음 읽는 곳(@RequestParam, form 묶기)에서 InvalidParameterException을 던지고, 알맞은 상태(보통 400, 너무 크면 413)를 예외에 담아 둔다.
    // 요청이 잘못된 것이므로 400번대로 답한다. 3번으로 보내면 500과 ERROR 로그가 되고, 운영에서는 ERROR 한 줄이 운영자에게 에러 알림 메일로 간다.
    // 로그는 WARN 한 줄만 남긴다. 예외 문구에는 보낸 값이 그대로 들어 있어서 남기지 않는다.
    @ExceptionHandler(InvalidParameterException.class)
    public ModelAndView handleInvalidParameter(InvalidParameterException e , HttpServletRequest request ,
            HttpServletResponse response){
        // getErrorCode(): Tomcat이 예외에 담아 둔 HTTP 상태 숫자 (400, 413)
        HttpStatusCode status = HttpStatusCode.valueOf(e.getErrorCode());
        // Tomcat은 400번대만 담는다. 그 밖의 상태가 오면 서버 쪽 문제로 보고 3번처럼 처리한다
        if(!status.is4xxClientError()){
            return handleException(e , request , response);
        }
        log.warn("Invalid request parameter: status={}" , status.value());
        return errorPage(request , response , status , ErrorCode.INVALID_REQUEST , HttpHeaders.EMPTY);
    }

    // 3. 그 밖의 모든 예외
    // 주의: 여기서 모든 예외를 500으로 만들면, Spring 기본 예외(404, 405 등)까지 500으로 바뀌어 버린다. (S0에서 확인한 함정)
    // 그래서 예외가 원래 가진 상태를 먼저 확인한다.
    @ExceptionHandler(Exception.class)
    public ModelAndView handleException(Exception e , HttpServletRequest request , HttpServletResponse response){
        // 응답을 보내는 중에 사용자가 연결을 끊음 (JM-107): 사진이나 CSS를 받다가 다른 화면으로 가는 등. 서버 문제가 아니고 보낼 곳도 없다.
        // Spring은 이 경우를 걸러 주지 않고 이 메서드로 넘겨서, 전에는 500과 ERROR(에러 알림 메일)가 됐다.
        // DisconnectedClientHelper: 예외 종류(ClientAbortException 등)와 문구("broken pipe" 등)로 끊긴 연결인지 보는 Spring의 도구
        // null을 돌려주면 "처리는 끝났고 더 쓸 응답이 없다"는 뜻이 된다
        if(DisconnectedClientHelper.isClientDisconnectedException(e)){
            return null;
        }
        HttpStatusCode status = statusOf(e);

        // 500번대 = 서버 쪽 문제 → 원인을 찾을 수 있게 스택 트레이스까지 남긴다. (400번대는 사용자 요청 문제라 남기지 않는다)
        if(status.is5xxServerError()){
            log.error("Unhandled exception" , e);
        }
        return errorPage(request , response , status , ErrorCode.fromStatus(status) , headersOf(e));
    }

    // 예외가 가진 HTTP 상태를 알아낸다.
    private HttpStatusCode statusOf(Exception e){
        // Spring 기본 예외 대부분(없는 주소, 지원하지 않는 방식, 너무 큰 파일, 값 누락 등)은 ErrorResponse를 구현하고 있어서 자기 상태를 알려 준다.
        // instanceof 패턴(Java 16+): e가 ErrorResponse이면 errorResponse라는 이름으로 바로 꺼내 쓴다.
        if(e instanceof org.springframework.web.ErrorResponse errorResponse){
            return errorResponse.getStatusCode();
        }
        // 주소의 숫자 자리에 글자가 온 경우 (/posts/abc) → 요청이 잘못된 것이므로 400
        // form 칸 이름에 [0]이나 .이 붙어(title[0]=a) Spring이 값을 넣을 곳을 찾지 못한 경우도 400 (InvalidPropertyException, JM-107)
        if(e instanceof TypeMismatchException || e instanceof InvalidPropertyException){
            return HttpStatus.BAD_REQUEST;
        }
        // 업로드(multipart) 본문의 모양이 잘못된 경우 (JM-107): 경계 표시가 없거나, 본문이 중간에 끊겼거나, 파일 이름이 잘못됨 → 400
        // 업로드 본문은 Controller를 찾기 전에 읽어서, 어느 주소(API 주소도)로 왔든 이 화면 처리로 온다.
        // 임시 폴더가 없거나 디스크에 쓰지 못한 것처럼 서버 쪽 문제는 그대로 아래의 500이다
        if(e instanceof MultipartException && isMalformedUpload(e)){
            return HttpStatus.BAD_REQUEST;
        }
        // 그 밖에는 서버 코드에서 예상하지 못한 예외
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    // Spring 기본 예외가 함께 보내려던 머리글 (예: 405의 Allow는 받는 방식, 415의 Accept는 받는 형식). 없으면 빈 머리글
    // 화면으로 답할 때는 전처럼 쓰지 않고, 앱 API 주소의 오류 JSON에만 싣는다 (ApiExceptionHandler와 같다)
    private static HttpHeaders headersOf(Exception e){
        if(e instanceof org.springframework.web.ErrorResponse errorResponse){
            return errorResponse.getHeaders();
        }
        return HttpHeaders.EMPTY;
    }

    // 업로드 본문을 읽는 Tomcat이 "요청의 모양이 잘못됐다"고 본 예외가 원인 사슬(getCause)에 있는지 (JM-107)
    // - FileUploadException 그 자체: 경계 표시(boundary)가 없음 등, 요청을 읽는 단계의 실패
    // - MalformedStreamException: 본문이 마지막 경계 없이 끝남
    // - InvalidContentTypeException: 업로드 형식이 아님 / InvalidFileNameException: 파일 이름에 쓸 수 없는 글자
    // - IllegalArgumentException: Tomcat은 받았지만 Spring이 칸의 머리말(Content-Disposition)을 읽지 못함 (filename*=x''a 등)
    // 디스크에 쓰다 난 오류는 FileUploadException을 이은 다른 클래스(IOFileUploadException)가 일반 IOException을 감싸서 오므로 여기에 들지 않는다
    private static boolean isMalformedUpload(Throwable e){
        for(Throwable cause = e.getCause(); cause != null; cause = cause.getCause()){
            if(cause.getClass() == FileUploadException.class
                    || cause instanceof MultipartStream.MalformedStreamException
                    || cause instanceof InvalidContentTypeException
                    || cause instanceof InvalidFileNameException
                    || cause instanceof IllegalArgumentException){
                return true;
            }
        }
        return false;
    }

    // 에러 화면을 만든다.
    // ModelAndView: 보여 줄 화면 이름 + 화면에 넘길 값 + 응답 상태를 한 번에 담는 객체
    // 화면 이름을 "error"로 하지 않는 이유: Spring Boot가 이미 "error"라는 이름의 기본 에러 화면을 갖고 있어서 그쪽이 먼저 선택된다.
    // 앱 API 주소(/api/)로 온 요청이면 화면 대신 오류 JSON을 쓰고 null을 돌려준다 (writeJson)
    // 주소는 퍼센트 글자를 풀고(%61 → a) ;로 붙인 값(;x=1)을 뺀 모양으로 본다. Spring도 이 모양으로 Controller와 횟수 제한을 찾는다.
    // 보낸 그대로의 주소(getRequestURI)로 보면 /api;x=1/posts는 앱 API의 Controller와 횟수 제한으로 가면서 오류만 화면(HTML)이 된다 (JM-130 검토)
    // UrlPathHelper.defaultInstance: 그렇게 다듬은 주소를 알려 주는 Spring의 도구 (기본 설정 그대로 쓰는 공용 객체)
    private ModelAndView errorPage(HttpServletRequest request , HttpServletResponse response , HttpStatusCode status ,
            ErrorCode errorCode , HttpHeaders headers){
        if(UrlPathHelper.defaultInstance.getPathWithinApplication(request).startsWith(API_PREFIX)){
            writeJson(response , status , errorCode , headers);
            return null;
        }
        // 에러 화면의 CSS와 그림 주소에도 지문이 붙게 한다 (JM-139, 아래 exposeResourceUrls)
        exposeResourceUrls(request);
        // traceId: 사용자가 이 번호를 알려 주면 서버 로그에서 같은 번호로 원인을 찾는다.
        String traceId = MDC.get(TraceIdFilter.TRACE_ID_KEY);
        Map<String,Object> model = Map.of(
                "status" , status.value() ,
                "message" , errorCode.getMessage() ,
                "traceId" , traceId == null ? "" : traceId);
        // JSP가 그리지 않는 방식(PUT, DELETE, PATCH 등)으로 온 요청은 같은 에러 화면을 AnyMethodErrorView로 그린다 (JM-138, 아래 설명)
        if(!JSP_METHODS.contains(request.getMethod())){
            ModelAndView page = new ModelAndView(ANY_METHOD_ERROR_VIEW , model);
            page.setStatus(status);
            return page;
        }
        return new ModelAndView("common/error" , model , status);
    }

    // 요청에 지문 계산기(ResourceUrlProvider)가 없으면 넣는다 (JM-139, 찾은 문제 2026-12-10-error-page-plain-css-url)
    // 운영은 CSS와 그림의 주소에 파일 내용의 지문을 붙인다 (/css/app-96a9….css). JSP의 c:url이 지문을 붙이려면 요청에 이 계산기가 있어야 하는데,
    // 보통은 Spring이 요청을 맡을 곳(Controller나 정적 파일)을 고른 뒤에 도는 인터셉터(ResourceUrlProviderExposingInterceptor)가 넣는다.
    // 받지 않는 방식의 405(POST /notice 등)와 업로드 본문의 오류(400, 413)는 그보다 먼저 나서 비어 있었고, 그래서 화면이 지문 없는 /css/app.css를 불렀다.
    // 그 주소에도 1년 동안 기억하라는 머리글이 붙어서, CSS를 바꿔 배포한 뒤 같은 오류 화면을 다시 보면 옛 CSS로 그려질 수 있었다.
    //
    // 넣는 순간 Spring의 필터(ResourceUrlEncodingFilter)가 요청 주소에서 "맡을 곳을 찾는 주소"(lookupPath)의 자리를 찾아 둔다.
    // 못 찾으면 예외를 던지고, 그 뒤 화면의 c:url마다 다시 예외가 나서 에러 화면이 그려지지 않는다 (에러 화면에서 또 오류).
    // 그래서 필터와 같은 계산으로 먼저 찾아보고, 찾을 때만 넣는다. 못 찾으면 전처럼 지문 없는 주소로 그린다
    // 이 앱의 실제 요청에서는 늘 찾는다 (DispatcherServlet이 "/"를 맡아서 lookupPath가 요청 주소의 끝부분이다). 혹시 모를 때를 막는 안전장치다
    // UrlPathHelper.defaultInstance: 주소를 다듬는 Spring의 도구 (기본 설정). 필터의 계산기는 따로 만든 것을 쓰지만,
    // 이 앱은 경로 설정을 바꾸지 않아서 설정이 같고 계산도 같다
    private void exposeResourceUrls(HttpServletRequest request){
        if(request.getAttribute(ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR) != null){
            return;
        }
        String requestUri = UrlPathHelper.defaultInstance.getRequestUri(request);
        String lookupPath = UrlPathHelper.defaultInstance.getLookupPathForRequest(request);
        if(requestUri.lastIndexOf(lookupPath) == -1){
            return;
        }
        request.setAttribute(ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR , resourceUrlProvider);
    }

    // 앱 API 주소의 오류를 JSON으로 쓴다 (JM-130)
    // Controller를 찾기 전에 난 예외(업로드 본문이 너무 큼 413, 업로드의 모양이 잘못됨 400, 받지 않는 방식 405, 받지 않는 형식 415,
    // 없는 주소 404)는 어느 Controller의 것인지 몰라서, @RestController에만 걸리는 ApiExceptionHandler가 받지 못하고 여기로 온다.
    // 전에는 앱 API 주소로 온 요청에도 오류 화면(HTML)으로 답했다 (예: 배포 전 운영의 POST /api/posts는 405 HTML)
    // 모양은 ApiExceptionHandler의 오류 JSON과 같다: {"code":"FILE_TOO_LARGE","message":"...","traceId":"..."}
    // 응답을 여기서 다 쓰므로 부르는 쪽은 null을 돌려준다: "응답은 끝났고 그릴 화면이 없다"는 뜻 (끊긴 연결과 같은 방법)
    private void writeJson(HttpServletResponse response , HttpStatusCode status , ErrorCode errorCode , HttpHeaders headers){
        // 이미 응답을 보내기 시작했으면 상태와 머리글을 바꿀 수 없다. 그대로 둔다
        if(response.isCommitted()){
            return;
        }
        response.setStatus(status.value());
        headers.forEach((name , values) -> values.forEach(value -> response.addHeader(name , value)));
        // charset을 붙이지 않는다: ApiExceptionHandler의 오류 JSON과 같은 머리글 (본문은 UTF-8)
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        try{
            jsonMapper.writeValue(response.getOutputStream() , ErrorResponse.of(errorCode));
        }catch(IOException | JacksonException e){
            // 쓰다가 연결이 끊긴 것 등. 받을 곳이 없으므로 한 줄만 남긴다
            log.warn("Could not write error JSON: {}" , e.getClass().getSimpleName());
        }
    }

    // 어느 방식으로 온 요청에도 에러 화면을 그리는 화면 객체 (JM-138, 찾은 문제 2026-12-08-web-put-delete-whitelabel)
    // JSP는 GET, POST, HEAD가 아닌 요청을 그리지 않는다 (JSP 2.3부터의 규칙). PUT, DELETE, PATCH로 온 요청을 에러 화면(JSP)으로 넘기면
    // JSP가 화면 대신 405를 보냈고, 그 405는 Spring Boot의 기본 오류 처리(/error)로 가서 영어로 된 기본 화면(Whitelabel)이나 기본 JSON이 나왔다.
    // 없는 주소의 404도 JSP의 405로 바뀌었다.
    // 다만 JSP는 "오류를 보여 주려고 넘어온 요청(ERROR)"은 방식과 상관없이 그린다 (서버가 오류 화면을 보여 줄 때 쓰는 길).
    // 그래서 그리는 동안만 요청을 그런 요청으로 보이게 감싸서 넘긴다. 에러 화면은 상태, 문구, traceId만 쓰므로 요청 방식과 상관없이 같다
    // View: Controller가 돌려준 화면 이름 대신 쓸 수 있는, 화면을 직접 그리는 객체 (render 하나만 있다)
    private static final class AnyMethodErrorView implements View {

        // 에러 화면 JSP. Controller가 돌려주는 화면 이름 "common/error"와 같은 파일이다 (application.properties의 spring.mvc.view.prefix, suffix)
        // InternalResourceView: 서버 안의 JSP로 넘겨(forward) 그리게 하는 Spring의 화면 객체
        private final View jsp = new InternalResourceView("/WEB-INF/views/common/error.jsp");

        @Override
        public void render(Map<String,?> model , HttpServletRequest request , HttpServletResponse response) throws Exception{
            // HttpServletRequestWrapper: 요청 객체를 감싸 일부 메서드만 바꾸는 서블릿의 도구 (나머지는 원래 요청에 그대로 묻는다)
            // 이름 없는 클래스(익명 클래스)로 getDispatcherType()만 바꿔, JSP에게 "오류를 보여 주려고 넘어온 요청"으로 보이게 한다
            HttpServletRequest asErrorDispatch = new HttpServletRequestWrapper(request) {
                @Override
                public DispatcherType getDispatcherType(){
                    return DispatcherType.ERROR;
                }
            };
            jsp.render(model , asErrorDispatch , response);
        }
    }
}
