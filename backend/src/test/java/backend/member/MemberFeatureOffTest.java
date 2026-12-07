package backend.member;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

// 켜라고 했어도 메일을 보낼 수 없으면(mailer=none) 회원 기능이 꺼진다 (MemberFeature). 운영은 12-07부터 mailer=ses이고 회원 기능은 app.member.enabled로 꺼 둔다
@SpringBootTest(properties = {"app.member.enabled=true", "app.member.mailer=none"})
@AutoConfigureMockMvc
class MemberFeatureOffTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void 꺼져_있으면_회원_화면은_없는_주소이고_피드는_그대로다() throws Exception{
        for(String path : new String[] {"/signup", "/signup/code", "/login", "/me/account", "/find/id", "/find/password",
                "/find/password/code", "/find/password/new"}){
            mockMvc.perform(get(path)).andExpect(status().isNotFound());
        }
        for(String path : new String[] {"/signup", "/signup/code", "/signup/code/resend", "/login", "/logout", "/find/id", "/find/password",
                "/find/password/code", "/find/password/code/resend", "/find/password/new"}){
            mockMvc.perform(post(path)).andExpect(status().isNotFound());
        }
        mockMvc.perform(get("/")).andExpect(status().isOk()).andExpect(request().attribute("memberOn" , (Object) null));
    }
}
