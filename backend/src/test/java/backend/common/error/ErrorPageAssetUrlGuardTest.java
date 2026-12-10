package backend.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.ResourceUrlEncodingFilter;
import org.springframework.web.servlet.resource.ResourceUrlProvider;
import org.springframework.web.servlet.resource.ResourceUrlProviderExposingInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

// 에러 화면에 지문 계산기를 넣을 수 없는 요청에서도 에러 화면이 그려지는지 본다 (JM-139, PageExceptionHandler.exposeResourceUrls)
// Spring의 필터(ResourceUrlEncodingFilter)는 계산기를 받는 순간 요청 주소에서 "맡을 곳을 찾는 주소"(lookupPath)의 자리를 찾는다.
// 못 찾으면 예외를 던지고, 그 뒤 화면의 c:url마다 다시 예외가 난다. 그래서 핸들러는 같은 계산으로 먼저 찾아보고 찾을 때만 넣는다.
// 실제 요청으로는 그런 주소를 만들기 어려워서, 요청 주소(/notice)와 맡을 곳의 경로(servletPath /other)가 어긋난 가짜 요청으로 흉내 낸다
class ErrorPageAssetUrlGuardTest {

    private final ResourceUrlProvider provider = new ResourceUrlProvider();

    private final PageExceptionHandler handler = new PageExceptionHandler(JsonMapper.builder().build() , provider);

    @Test
    void 주소에서_자리를_찾지_못하면_계산기를_넣지_않고_지문_없는_주소로_그린다() throws Exception{
        MockHttpServletRequest request = new MockHttpServletRequest("PUT" , "/notice");
        request.setServletPath("/other");
        ModelAndView[] page = new ModelAndView[1];
        String[] css = new String[1];

        // 필터가 감싼 요청과 응답으로 핸들러를 부른다 (운영의 요청이 지나는 길과 같다)
        new ResourceUrlEncodingFilter().doFilter(request , new MockHttpServletResponse() , (wrappedRequest , wrappedResponse) -> {
            HttpServletRequest req = (HttpServletRequest) wrappedRequest;
            page[0] = handler.handleException(new HttpRequestMethodNotSupportedException("PUT") , req ,
                    (HttpServletResponse) wrappedResponse);
            css[0] = ((HttpServletResponse) wrappedResponse).encodeURL("/css/app.css");

            // 견주기: 확인 없이 넣으면 Spring의 필터가 예외를 던진다 (핸들러가 막는 것)
            assertThatThrownBy(() -> req.setAttribute(ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR , provider))
                    .isInstanceOf(IllegalArgumentException.class);
        });

        assertThat(page[0].getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(css[0]).isEqualTo("/css/app.css");
    }

    @Test
    void 주소에서_자리를_찾으면_계산기를_넣는다() throws Exception{
        MockHttpServletRequest request = new MockHttpServletRequest("PUT" , "/notice");
        ModelAndView[] page = new ModelAndView[1];

        new ResourceUrlEncodingFilter().doFilter(request , new MockHttpServletResponse() ,
                (wrappedRequest , wrappedResponse) -> page[0] = handler.handleException(new HttpRequestMethodNotSupportedException("PUT") , (HttpServletRequest) wrappedRequest ,
                        (HttpServletResponse) wrappedResponse));

        assertThat(page[0].getStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(request.getAttribute(ResourceUrlProviderExposingInterceptor.RESOURCE_URL_PROVIDER_ATTR)).isSameAs(provider);
    }
}
