package backend.notice.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.notice.model.dto.Notice;
import backend.notice.model.dto.NoticeBlock;
import backend.notice.model.dto.NoticePage;
import backend.notice.model.dto.NoticeSummary;
import backend.notice.model.entity.NoticeView;
import backend.notice.model.repository.NoticeViewRepository;
import backend.notice.service.NoticeCatalog;

// 앱의 공지 API(JM-134)를 실제로 불러 보는 테스트: 웹 목록과 같은 줄을 같은 순서로 주는지, 상세가 웹과 같은 공지인지,
// 앱이 열어도 웹의 조회수가 오르지 않는지(기획서 19.3), 앱에서 연 기록(app-view)은 따로 남는지,
// 없는 번호와 잘못된 쪽 번호에 어떻게 답하는지 본다
// 공지 글은 실제 notices.json이다. 지운 공지의 자리와 쪽 나누기는 NoticeServiceTest가 가짜 목록으로 본다
// 로컬 테스트 DB는 개발 서버와 같이 쓰므로 조회수는 절대값 대신 웹이 준 값과 같은지, 전과 같은지로 보고,
// 앱 조회 기록은 테스트 전의 마지막 줄 번호 뒤에 생긴 줄만 본다
// @Transactional: 테스트마다 남긴 앱 조회 기록을 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class NoticeApiTest {

    private static final String PHONE_BROWSER = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15";
    private static final String APP = "JjikmukApp/1.0.0 (IOS 18.0; DEBUG)";
    private static final String ANDROID_RELEASE = "JjikmukApp/1.2.0 (ANDROID 17; RELEASE)";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NoticeCatalog catalog;

    @Autowired
    private NoticeViewRepository noticeViewRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void 목록은_웹_목록과_같은_줄을_같은_순서로_준다() throws Exception{
        // 웹 목록의 1쪽 (화면에 넘기는 값)
        NoticePage web = (NoticePage) mockMvc.perform(get("/notice")).andExpect(status().isOk())
                .andReturn().getModelAndView().getModel().get("page");

        DocumentContext app = json(mockMvc.perform(get("/api/notices")).andExpect(status().isOk()));

        Map<String,Object> root = app.read("$");
        assertThat(root).containsOnlyKeys("notices" , "page" , "totalPages");
        assertThat(number(app , "$.page")).isEqualTo(1);
        assertThat(number(app , "$.totalPages")).isEqualTo(web.nav().totalPages());
        List<Map<String,Object>> rows = app.read("$.notices");
        assertThat(rows).hasSize(web.notices().size());
        for(int i = 0; i < rows.size(); i++){
            NoticeSummary expected = web.notices().get(i);
            Map<String,Object> row = rows.get(i);
            assertThat(row).containsOnlyKeys("id" , "category" , "title" , "date" , "views" , "deleted");
            assertThat(((Number) row.get("id")).longValue()).isEqualTo(expected.id());
            assertThat(row).containsEntry("category" , expected.category()).containsEntry("title" , expected.title())
                    .containsEntry("deleted" , expected.deleted());
            assertThat(((Number) row.get("views")).longValue()).isEqualTo(expected.views());
            // 날짜는 ISO-8601 날짜다 (웹의 "2026.11.11"과 같은 날의 "2026-11-11")
            String date = expected.deleted() ? null : expected.date().replace('.' , '-');
            assertThat(row).containsEntry("date" , date);
        }
    }

    @Test
    void 마지막_쪽_뒤는_빈_목록이고_0이나_음수는_1쪽이다() throws Exception{
        long totalPages = (catalog.maxId() + 19) / 20;

        // 웹은 끝 쪽으로 맞추지만 앱은 빈 목록을 받고 그만 받는다 (앱의 피드와 같다)
        DocumentContext after = page(String.valueOf(totalPages + 1));
        assertThat(list(after , "$.notices")).isEmpty();
        assertThat(number(after , "$.page")).isEqualTo(totalPages + 1);
        assertThat(number(after , "$.totalPages")).isEqualTo(totalPages);
        // 아주 큰 쪽 번호도 빈 목록이다 (번호를 셈할 때 넘치지 않는다). 쪽 번호는 피드백 목록과 같은 가장 큰 쪽으로 줄여서 준다
        DocumentContext huge = page(String.valueOf(Integer.MAX_VALUE));
        assertThat(list(huge , "$.notices")).isEmpty();
        assertThat(number(huge , "$.page")).isEqualTo(Integer.MAX_VALUE / 20);

        for(String small : List.of("0" , "-3")){
            DocumentContext first = page(small);
            assertThat(number(first , "$.page")).isEqualTo(1);
            assertThat(number(first , "$.notices[0].id")).isEqualTo(catalog.maxId());
        }
    }

    @Test
    void 숫자가_아닌_쪽_번호는_400_INVALID_REQUEST다() throws Exception{
        mockMvc.perform(get("/api/notices").param("page" , "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void 상세는_웹_상세와_같은_공지이고_앱이_열어도_웹의_조회수는_오르지_않는다() throws Exception{
        // 문단과 점 목록이 함께 있는 공지 (두 모양의 덩어리를 함께 본다)
        Notice notice = catalog.all().stream()
                .filter(one -> one.blocks().stream().anyMatch(block -> !block.items().isEmpty())
                        && one.blocks().stream().anyMatch(block -> block.items().isEmpty()))
                .findFirst().orElseThrow();
        long before = views(notice.id());
        long lastAppView = lastAppViewId();

        // 앱 이름표로도, 휴대폰 브라우저 이름표로도 오르지 않는다 (웹 상세는 휴대폰 브라우저면 1 오른다: NoticeControllerTest)
        DocumentContext app = json(mockMvc.perform(get("/api/notices/" + notice.id()).header(HttpHeaders.USER_AGENT , APP))
                .andExpect(status().isOk()));
        mockMvc.perform(get("/api/notices/" + notice.id()).header(HttpHeaders.USER_AGENT , PHONE_BROWSER))
                .andExpect(status().isOk());
        assertThat(views(notice.id())).isEqualTo(before);
        // 상세를 읽기만 해서는 앱 조회 기록도 남지 않는다 (앱이 app-view를 따로 부른다)
        assertThat(appViewsAfter(lastAppView)).isEmpty();

        Map<String,Object> root = app.read("$");
        assertThat(root).containsOnlyKeys("id" , "category" , "title" , "date" , "views" , "blocks");
        assertThat(number(app , "$.id")).isEqualTo(notice.id());
        assertThat(root).containsEntry("category" , notice.category()).containsEntry("title" , notice.title())
                .containsEntry("date" , notice.date().toString());
        assertThat(number(app , "$.views")).isEqualTo(before);
        // 본문 덩어리: 웹과 같은 순서, 같은 글. 문단은 items가 빈 목록, 점 목록은 text가 빈 글자
        List<Map<String,Object>> blocks = app.read("$.blocks");
        assertThat(blocks).hasSize(notice.blocks().size());
        for(int i = 0; i < blocks.size(); i++){
            NoticeBlock expected = notice.blocks().get(i);
            assertThat(blocks.get(i)).containsOnlyKeys("text" , "items");
            assertThat(blocks.get(i)).containsEntry("text" , expected.text()).containsEntry("items" , expected.items());
        }
    }

    @Test
    void 없는_공지는_상세도_앱_조회도_404_NOTICE_NOT_FOUND_JSON이고_기록은_남지_않는다() throws Exception{
        long lastAppView = lastAppViewId();

        mockMvc.perform(get("/api/notices/99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTICE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("공지를 찾을 수 없습니다."));
        mockMvc.perform(post(appViewUrl(99999)).header(HttpHeaders.USER_AGENT , APP))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTICE_NOT_FOUND"));
        assertThat(appViewsAfter(lastAppView)).isEmpty();
    }

    @Test
    void 앱_조회_기록은_부를_때마다_한_줄을_남기고_남기는_값은_다섯뿐이며_웹의_조회수는_그대로다() throws Exception{
        long id = catalog.maxId();
        long webBefore = views(id);
        long lastAppView = lastAppViewId();

        mockMvc.perform(post(appViewUrl(id)).header(HttpHeaders.USER_AGENT , APP))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mockMvc.perform(post(appViewUrl(id)).header(HttpHeaders.USER_AGENT , ANDROID_RELEASE))
                .andExpect(status().isNoContent());

        List<Map<String,Object>> rows = appViewsAfter(lastAppView);
        assertThat(rows).hasSize(2);
        // 공지 번호, 플랫폼, 빌드, 앱 버전, 시각 (그리고 줄 번호). IP와 기기 번호는 없다 (기획서 19.3, 글의 app_post_views와 같다)
        assertThat(rows.get(0).keySet()).containsExactlyInAnyOrder("id" , "notice_id" , "platform" , "build" , "app_version" , "viewed_at");
        assertThat(((Number) rows.get(0).get("notice_id")).longValue()).isEqualTo(id);
        assertThat(rows.get(0)).containsEntry("platform" , "IOS").containsEntry("build" , "DEBUG").containsEntry("app_version" , "1.0.0");
        assertThat(rows.get(1)).containsEntry("platform" , "ANDROID").containsEntry("build" , "RELEASE")
                .containsEntry("app_version" , "1.2.0");
        // 웹의 조회수(notice_views)는 그대로다
        assertThat(views(id)).isEqualTo(webBefore);
    }

    @Test
    void 앱_조회_기록에_앱_이름표가_없거나_모양이_다르면_400이고_기록하지_않는다() throws Exception{
        long id = catalog.maxId();
        long lastAppView = lastAppViewId();

        mockMvc.perform(post(appViewUrl(id)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_AGENT"));
        mockMvc.perform(post(appViewUrl(id)).header(HttpHeaders.USER_AGENT , PHONE_BROWSER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_AGENT"));
        // 이름표를 먼저 본다: 이름표가 틀리면 공지가 없어도 400
        mockMvc.perform(post(appViewUrl(99999)).header(HttpHeaders.USER_AGENT , PHONE_BROWSER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_APP_AGENT"));
        assertThat(appViewsAfter(lastAppView)).isEmpty();
    }

    private long views(long id){
        return noticeViewRepository.findById(id).map(NoticeView::getViewCount).orElse(0L);
    }

    // 지금까지 쌓인 앱의 공지 조회 기록의 마지막 줄 번호 (개발 서버가 남긴 줄이 있을 수 있다)
    private long lastAppViewId(){
        return jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM app_notice_views" , Long.class);
    }

    // 그 뒤에 생긴 줄 (이 테스트가 남긴 줄)
    private List<Map<String,Object>> appViewsAfter(long lastId){
        return jdbcTemplate.queryForList("SELECT * FROM app_notice_views WHERE id > ? ORDER BY id" , lastId);
    }

    private static String appViewUrl(long id){
        return "/api/notices/" + id + "/app-view";
    }

    private DocumentContext page(String page) throws Exception{
        return json(mockMvc.perform(get("/api/notices").param("page" , page)).andExpect(status().isOk()));
    }

    private DocumentContext json(ResultActions result) throws Exception{
        return JsonPath.parse(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<Object> list(DocumentContext page , String path){
        return page.read(path);
    }

    // JSON의 작은 수는 Integer로 읽혀서 long과 바로 비교할 수 없다. long으로 바꿔 비교한다
    private long number(DocumentContext page , String path){
        Number value = page.read(path);
        return value.longValue();
    }
}
