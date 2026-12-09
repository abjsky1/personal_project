package backend.post.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import backend.notice.service.NoticeCatalog;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;

// 앱 조회 기록의 하루 상한(AppViewDailyLimit)이 실제 API에 걸리는지 (JM-90, 기획서 19.3). 상한을 2로 낮춰서 본다.
// 글의 기록(app_post_views)과 공지의 기록(app_notice_views, JM-134)은 표마다 따로 센다 (JM-134 검토).
// 오늘 받은 수는 서버 메모리에 쌓인다. 이 설정을 쓰는 테스트가 이 클래스 하나뿐이라 0부터 센다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "app.app-view.daily-limit=2")
class AppViewLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private NoticeCatalog noticeCatalog;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void 하루_상한은_글과_공지를_따로_세고_넘은_기록은_남기지_않으며_응답은_그대로_204다() throws Exception{
        String key = UUID.randomUUID().toString();
        Post post = postRepository.save(new Post("앱시험" , "hash" , null , key + ".jpg" , key + "-thumb.jpg" , null));
        long notice = noticeCatalog.maxId();
        // 로컬 DB는 개발 서버와 같이 써서 이 공지의 줄이 이미 있을 수 있다: 늘어난 수로 본다
        int noticeRowsBefore = noticeRows(notice);

        // 글 세 번: 두 번이 글의 오늘 상한(2)을 채우고 세 번째는 남지 않는다. 그다음 공지 세 번도 같다:
        // 글이 상한을 다 쓴 뒤에도 공지는 자기 상한(2)만큼 남는다. 응답은 모두 같다
        for(String url : List.of(postUrl(post) , postUrl(post) , postUrl(post) , noticeUrl(notice) , noticeUrl(notice) , noticeUrl(notice))){
            mockMvc.perform(post(url).header("User-Agent" , "JjikmukApp/1.0.0+1 (IOS 27.2; DEBUG)"))
                    .andExpect(status().isNoContent());
        }

        Integer postRows = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM app_post_views WHERE post_id = ?" , Integer.class , post.getId());
        assertThat(postRows).isEqualTo(2);
        assertThat(noticeRows(notice) - noticeRowsBefore).isEqualTo(2);
    }

    private int noticeRows(long notice){
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM app_notice_views WHERE notice_id = ?" , Integer.class , notice);
    }

    private static String postUrl(Post post){
        return "/api/posts/" + post.getId() + "/app-view";
    }

    private static String noticeUrl(long notice){
        return "/api/notices/" + notice + "/app-view";
    }
}
