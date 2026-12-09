package backend.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

import backend.member.web.LoginMemberInterceptor;
import backend.visit.web.PageFlowInterceptor;
import backend.visit.web.VisitCountInterceptor;

// 탭 아이콘, 머리의 로고, 링크 미리보기 그림(JM-133, common/head.jspf)을 내주는지, 탭 아이콘 파일은 하루만 저장하게 하는지(StaticResourceConfig),
// 그 주소에는 방문 세기와 흐름 기록과 로그인한 회원 찾기가 걸리지 않는지(VisitConfig.EXCLUDED),
// 사용자 화면이 모두 head.jspf를 제자리에 끼워 넣는지 검사한다
@SpringBootTest
@AutoConfigureMockMvc
class BrandFilesTest {

    @Autowired
    private MockMvc mockMvc;

    // 파일(src/main/webapp)을 내주는 handler를 고르는 곳. 화면 주소를 고르는 requestMappingHandlerMapping과 따로 있다
    @Autowired
    @Qualifier("resourceHandlerMapping")
    private HandlerMapping resourceHandlerMapping;

    @Test
    void 탭_아이콘과_로고와_미리보기_그림을_내준다() throws Exception{
        // wordmark.svg: 피드 머리의 글자 로고 (초록 딱지 + 밥그릇 + "찍먹")
        String[] files = {"/favicon.ico" , "/brand/favicon-16.png" , "/brand/favicon-32.png" , "/brand/apple-touch-icon.png" ,
                "/brand/og.png" , "/brand/logo.svg" , "/brand/wordmark.svg"};
        for(String file : files){
            mockMvc.perform(get(file)).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("image/*"));
        }
    }

    // /favicon.ico는 지문 없는 주소로만 불려서 하루만 저장하게 한다 (StaticResourceConfig).
    // 이 등록이 빠지면 개발 설정에서는 저장 시간이 아예 없고, 배포 서버에서는 다른 파일처럼 1년이 된다
    @Test
    void 탭_아이콘_파일은_하루만_저장하게_한다() throws Exception{
        mockMvc.perform(get("/favicon.ico")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control" , "max-age=86400"));
    }

    @Test
    void 그림_주소에는_방문_세기와_흐름_기록과_회원_찾기가_걸리지_않는다() throws Exception{
        // 빼지 않은 파일 주소에는 셋이 다 걸리는지 먼저 본다. 그래야 아래에서 안 걸리는 것이 빼는 규칙 덕분인지 알 수 있다
        // (/robots.txt는 지금 없는 파일이지만, handler는 파일이 있는지가 아니라 주소 모양만 보고 고른다)
        assertThat(interceptors("/robots.txt")).anyMatch(VisitCountInterceptor.class::isInstance)
                .anyMatch(PageFlowInterceptor.class::isInstance).anyMatch(LoginMemberInterceptor.class::isInstance);
        for(String file : new String[] {"/favicon.ico" , "/brand/logo.svg" , "/brand/og.png"}){
            assertThat(interceptors(file)).as(file).isNotEmpty()
                    .noneMatch(VisitCountInterceptor.class::isInstance)
                    .noneMatch(PageFlowInterceptor.class::isInstance)
                    .noneMatch(LoginMemberInterceptor.class::isInstance);
        }
    }

    // 사용자 화면의 JSP(운영자 화면 admin/은 빼고)는 모두 <head>의 stylesheet 줄 바로 다음 줄에 head.jspf를 끼워 넣는다.
    // 새 화면을 만들고 빠뜨리거나, 주석 안이나 <body>처럼 다른 자리에 두면 여기서 실패한다
    @Test
    void 사용자_화면은_모두_아이콘과_미리보기_조각을_넣는다() throws Exception{
        Path views = Path.of("src/main/webapp/WEB-INF/views");
        List<Path> jsps;
        // Files.walk: 폴더 아래의 파일을 하위 폴더까지 모두 꺼낸다. 다 쓰면 닫아야 해서 try(자원)으로 연다
        try(Stream<Path> files = Files.walk(views)){
            jsps = files.filter(path -> path.toString().endsWith(".jsp")).toList();
        }

        List<String> checked = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for(Path jsp : jsps){
            String name = views.relativize(jsp).toString().replace('\\' , '/');
            if(name.startsWith("admin/")){
                continue;
            }
            checked.add(name);
            // 줄마다 앞뒤의 빈칸(들여쓰기, 줄 끝의 \r)을 떼고 본다
            List<String> lines = Files.readString(jsp).lines().map(String::strip).toList();
            int stylesheet = -1;
            for(int i = 0; i < lines.size(); i++){
                if(lines.get(i).contains("rel=\"stylesheet\"")){
                    stylesheet = i;
                    break;
                }
            }
            int include = lines.indexOf("<%@ include file=\"/WEB-INF/views/common/head.jspf\" %>");
            int headEnd = lines.indexOf("</head>");
            if(stylesheet < 0 || include != stylesheet + 1 || headEnd < include){
                missing.add(name);
            }
        }
        // 폴더를 잘못 짚어 아무것도 보지 않고 통과하는 일이 없게, 아는 화면이 들어 있는지도 본다
        assertThat(checked).contains("posts/list.jsp" , "posts/detail.jsp" , "notice/list.jsp" , "feedback/list.jsp" , "common/error.jsp");
        assertThat(missing).isEmpty();
    }

    private List<HandlerInterceptor> interceptors(String path) throws Exception{
        MockHttpServletRequest request = new MockHttpServletRequest("GET" , path);
        ServletRequestPathUtils.parseAndCache(request);
        HandlerExecutionChain chain = resourceHandlerMapping.getHandler(request);
        return chain == null ? List.of() : chain.getInterceptorList();
    }
}
