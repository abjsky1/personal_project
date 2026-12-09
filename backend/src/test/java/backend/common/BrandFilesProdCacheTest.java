package backend.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.DigestUtils;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

// 배포 서버의 파일 설정(application-prod.properties의 지문과 1년 저장)을 켜고 JM-133의 그림 주소를 검사한다.
// 화면의 c:url은 그림 주소에 파일 내용의 지문을 붙이고(/brand/og-3f2a….png), 그 주소로 그림이 나와야 한다.
// 탭 아이콘 /favicon.ico만은 지문 없이 불려서 하루만 저장하게 한다 (StaticResourceConfig)
@SpringBootTest(properties = {"spring.web.resources.chain.strategy.content.enabled=true" ,
        "spring.web.resources.chain.strategy.content.paths=/**" , "spring.web.resources.cache.cachecontrol.max-age=365d"})
@AutoConfigureMockMvc
class BrandFilesProdCacheTest {

    @Autowired
    private MockMvc mockMvc;

    // 파일 주소에 지문을 붙여 주는 것. JSP의 c:url이 주소를 만들 때 ResourceUrlEncodingFilter가 이것을 부른다
    @Autowired
    private ResourceUrlProvider resourceUrlProvider;

    @Test
    void 그림은_지문_붙은_주소로_나오고_1년_저장하게_한다() throws Exception{
        String[] files = {"/brand/og.png" , "/brand/favicon-32.png" , "/brand/favicon-16.png" , "/brand/apple-touch-icon.png" ,
                "/brand/logo.svg" , "/brand/wordmark.svg"};
        for(String file : files){
            // 지문: 파일 내용의 MD5. 파일 이름 끝(확장자 앞)에 "-지문"으로 붙는다. 그림을 바꾸면 주소도 바뀐다
            String md5 = DigestUtils.md5DigestAsHex(Files.readAllBytes(Path.of("src/main/webapp" + file)));
            String url = resourceUrlProvider.getForLookupPath(file);
            assertThat(url).as(file).isEqualTo(file.replaceFirst("\\.([a-z]+)$" , "-" + md5 + ".$1"));
            mockMvc.perform(get(url)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control" , "max-age=31536000"));
        }
    }

    // 브라우저는 /favicon.ico를 지문 없는 주소 그대로 부른다 (화면의 c:url로 쓰는 곳은 없다)
    @Test
    void 탭_아이콘_파일은_배포_설정에서도_하루만_저장하게_한다() throws Exception{
        mockMvc.perform(get("/favicon.ico")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control" , "max-age=86400"));
    }
}
