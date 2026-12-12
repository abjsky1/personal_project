package backend.feedback.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.common.web.ApiBodyLimitInterceptor;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.entity.FeedbackProgress;
import backend.feedback.model.entity.FeedbackReply;
import backend.feedback.model.repository.FeedbackReplyRepository;
import backend.feedback.model.repository.FeedbackRepository;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.web.MemberNicknames;
import backend.post.model.entity.PostStatus;
import jakarta.persistence.EntityManager;
import tools.jackson.databind.json.JsonMapper;

// 앱의 피드백 API(JM-134)를 실제로 불러 보는 테스트: 목록, 상세, 남기기, 지우기
// 웹 게시판과 같은 글을 같은 규칙(지운 글의 자리, 운영자 답변, 칸 검사와 문구, 회원이 쓰는 닉네임, 비밀번호)으로 주고받는지,
// 실패마다 어떤 상태와 코드로 답하고 아무것도 바꾸지 않는지 본다
// 로컬 테스트 DB는 개발 서버와 같이 쓰므로, 목록은 이 테스트가 만든 글(가장 큰 번호들)이 1쪽 맨 위에 오는 것으로 본다
// @Transactional: 테스트마다 DB에 저장한 내용을 되돌린다
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FeedbackApiTest {

    private static final String PASSWORD = "1234";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FeedbackRepository feedbackRepository;

    @Autowired
    private FeedbackReplyRepository feedbackReplyRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JsonMapper jsonMapper;

    // 바꾼 것을 DB에 보내거나(flush) DB에서 다시 읽게(clear) 할 때 쓴다
    @Autowired
    private EntityManager entityManager;

    @Test
    void 목록은_웹_목록처럼_최신순이고_지운_글은_번호만_남기고_답변_있음을_준다() throws Exception{
        Feedback replied = save("답변이 달린 피드백");
        replied.changeProgress(FeedbackProgress.DONE);
        feedbackReplyRepository.save(new FeedbackReply(replied.getId() , "반영했습니다. 피드백 감사합니다 :)"));
        Feedback deleted = save("지운 피드백");
        // 지우기 전에 답변이 달린 글: 지운 자리에는 "답변 있음"도 보내지 않는다 (답변이 살아 있어도)
        feedbackReplyRepository.save(new FeedbackReply(deleted.getId() , "지우기 전에 단 답변"));
        deleted.deleteByAuthor();
        Feedback onlyDeletedReply = save("지운 답변만 있는 피드백");
        saveDeletedReply(onlyDeletedReply);
        Feedback latest = save("가장 최근 피드백");
        entityManager.flush();

        DocumentContext page = json(mockMvc.perform(get("/api/feedbacks")).andExpect(status().isOk()));

        Map<String,Object> root = page.read("$");
        assertThat(root).containsOnlyKeys("feedbacks" , "page" , "totalPages");
        assertThat(number(page , "$.page")).isEqualTo(1);
        // 전체 쪽 수는 모든 피드백(지운 글의 자리 포함)을 20개씩 나눈 수. 앱은 이 쪽까지만 받는다
        long count = feedbackRepository.count();
        assertThat(number(page , "$.totalPages")).isEqualTo((count + 19) / 20);
        // 이 테스트가 만든 넷이 1쪽 맨 위에 최신순으로
        assertThat(ids(page , "$.feedbacks[*].id").subList(0 , 4))
                .containsExactly(latest.getId() , onlyDeletedReply.getId() , deleted.getId() , replied.getId());

        Map<String,Object> top = page.read("$.feedbacks[0]");
        assertThat(top).containsOnlyKeys("id" , "title" , "progress" , "progressLabel" , "nickname" , "createdAt" , "hasReply" , "deleted");
        assertThat(top).containsEntry("title" , "가장 최근 피드백").containsEntry("progress" , "RECEIVED")
                .containsEntry("progressLabel" , "접수").containsEntry("nickname" , "사용자")
                .containsEntry("hasReply" , false).containsEntry("deleted" , false);
        // 시각은 UTC의 ISO-8601, 초까지
        assertThat(Instant.parse((String) top.get("createdAt"))).isEqualTo(latest.getCreatedAt().truncatedTo(ChronoUnit.SECONDS));
        // 지운 답변만 있으면 "답변 있음"이 아니다 (웹과 같다)
        assertThat((Boolean) page.read("$.feedbacks[1].hasReply")).isFalse();
        // 지운 글: 번호만 있다. 제목, 처리 상태, 닉네임, 시각은 보내지 않고, 답변이 있어도 "답변 있음"이 아니다
        Map<String,Object> gone = page.read("$.feedbacks[2]");
        assertThat(gone).containsEntry("deleted" , true).containsEntry("title" , null).containsEntry("progress" , null)
                .containsEntry("progressLabel" , null).containsEntry("nickname" , null).containsEntry("createdAt" , null)
                .containsEntry("hasReply" , false);
        // 답변이 달린 글: 운영자가 바꾼 처리 상태와 "답변 있음"
        Map<String,Object> answered = page.read("$.feedbacks[3]");
        assertThat(answered).containsEntry("progress" , "DONE").containsEntry("progressLabel" , "반영 완료").containsEntry("hasReply" , true);
    }

    @Test
    void 마지막_쪽_뒤는_빈_목록이고_0이나_음수는_1쪽이다() throws Exception{
        save("한 쪽은 있게");
        entityManager.flush();
        DocumentContext first = page("1");
        long totalPages = number(first , "$.totalPages");

        // 웹은 마지막 쪽을 다시 읽어 주지만, 앱은 빈 목록을 받고 그만 받는다 (앱의 피드와 같다)
        DocumentContext after = page(String.valueOf(totalPages + 1));
        assertThat(list(after , "$.feedbacks")).isEmpty();
        assertThat(number(after , "$.page")).isEqualTo(totalPages + 1);
        assertThat(number(after , "$.totalPages")).isEqualTo(totalPages);
        // 아주 큰 쪽 번호는 DB가 읽을 수 있는 가장 큰 쪽으로 보고, 그 쪽은 빈 목록이다 (PageNav.readablePage)
        DocumentContext huge = page(String.valueOf(Integer.MAX_VALUE));
        assertThat(list(huge , "$.feedbacks")).isEmpty();
        assertThat(number(huge , "$.page")).isEqualTo(Integer.MAX_VALUE / 20);

        for(String small : List.of("0" , "-3")){
            DocumentContext same = page(small);
            assertThat(number(same , "$.page")).isEqualTo(1);
            assertThat(ids(same , "$.feedbacks[*].id")).isEqualTo(ids(first , "$.feedbacks[*].id"));
        }
        mockMvc.perform(get("/api/feedbacks").param("page" , "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void 상세는_웹_상세와_같은_글과_운영자_답변을_달린_순서대로_주고_지운_답변은_뺀다() throws Exception{
        Feedback feedback = save("상세 피드백");
        feedback.changeProgress(FeedbackProgress.IN_PROGRESS);
        FeedbackReply first = feedbackReplyRepository.save(new FeedbackReply(feedback.getId() , "업데이트 목록에 추가하도록 하겠습니다. 피드백 감사합니다 :)"));
        saveDeletedReply(feedback);
        FeedbackReply second = feedbackReplyRepository.save(new FeedbackReply(feedback.getId() , "요청하신 기능을 업데이트했습니다."));
        Feedback quiet = save("답변 없는 피드백");
        entityManager.flush();

        DocumentContext detail = detail(feedback.getId());

        Map<String,Object> root = detail.read("$");
        assertThat(root).containsOnlyKeys("id" , "title" , "content" , "progress" , "progressLabel" , "nickname" , "createdAt" , "replies" ,
                "passwordFeedback" , "mine");
        assertThat(number(detail , "$.id")).isEqualTo(feedback.getId());
        // 비회원의 피드백이라 비밀번호로 지운다 (회원이 남긴 것은 false, JM-137)
        assertThat(root).containsEntry("passwordFeedback" , true);
        // 로그인 값을 싣지 않은 앱에는 자기 피드백이 아니다 (JM-142. 실은 회원의 것은 AppMemberCommentsTest가 본다)
        assertThat(root).containsEntry("mine" , false);
        assertThat(root).containsEntry("title" , "상세 피드백").containsEntry("content" , "내용\n둘째 줄")
                .containsEntry("progress" , "IN_PROGRESS").containsEntry("progressLabel" , "진행 중").containsEntry("nickname" , "사용자");
        assertThat(Instant.parse((String) root.get("createdAt"))).isEqualTo(feedback.getCreatedAt().truncatedTo(ChronoUnit.SECONDS));
        List<Map<String,Object>> replies = detail.read("$.replies");
        assertThat(replies).hasSize(2);
        assertThat(replies.get(0)).containsOnlyKeys("id" , "content" , "createdAt");
        assertThat(ids(detail , "$.replies[*].id")).containsExactly(first.getId() , second.getId());
        assertThat(replies.get(0)).containsEntry("content" , "업데이트 목록에 추가하도록 하겠습니다. 피드백 감사합니다 :)");
        assertThat(replies.get(1)).containsEntry("content" , "요청하신 기능을 업데이트했습니다.");
        assertThat(Instant.parse((String) replies.get(1).get("createdAt"))).isEqualTo(second.getCreatedAt().truncatedTo(ChronoUnit.SECONDS));

        // 답변이 없으면 빈 목록
        assertThat(list(detail(quiet.getId()) , "$.replies")).isEmpty();
    }

    @Test
    void 없거나_지운_피드백의_상세는_404_FEEDBACK_NOT_FOUND다() throws Exception{
        Feedback byAuthor = save("작성자가 지운 글");
        byAuthor.deleteByAuthor();
        Feedback byAdmin = save("운영자가 지운 글");
        byAdmin.deleteByAdmin();
        entityManager.flush();

        for(Long id : List.of(byAuthor.getId() , byAdmin.getId() , 999_999_999L)){
            mockMvc.perform(get("/api/feedbacks/" + id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("FEEDBACK_NOT_FOUND"))
                    .andExpect(jsonPath("$.message").value("피드백을 찾을 수 없습니다."));
        }
    }

    @Test
    void 남기면_201과_번호를_주고_목록의_맨_위와_상세에_보인다() throws Exception{
        ResultActions result = create(form("  앱에서 남긴 제목  " , "  첫 줄\n둘째 줄  " , "  앱러  " , PASSWORD))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON));
        DocumentContext created = json(result);

        Map<String,Object> root = created.read("$");
        assertThat(root).containsOnlyKeys("id");
        long id = number(created , "$.id");
        result.andExpect(header().string(HttpHeaders.LOCATION , "/api/feedbacks/" + id));

        // DB에서 다시 읽는다: 앞뒤 빈칸은 웹처럼 떼고 저장한다 (가운데 줄바꿈은 그대로). 처리 상태는 접수로 시작하고, 비밀번호는 해시로만 남는다
        entityManager.flush();
        entityManager.clear();
        Feedback saved = feedbackRepository.findById(id).orElseThrow();
        assertThat(saved.getTitle()).isEqualTo("앱에서 남긴 제목");
        assertThat(saved.getContent()).isEqualTo("첫 줄\n둘째 줄");
        assertThat(saved.getNickname()).isEqualTo("앱러");
        assertThat(saved.getProgress()).isEqualTo(FeedbackProgress.RECEIVED);
        assertThat(saved.getStatus()).isEqualTo(PostStatus.ACTIVE);
        assertThat(saved.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD , saved.getPasswordHash())).isTrue();

        // 목록의 맨 위와 상세
        assertThat(number(page("1") , "$.feedbacks[0].id")).isEqualTo(id);
        DocumentContext detail = detail(id);
        assertThat((String) detail.read("$.content")).isEqualTo("첫 줄\n둘째 줄");
        assertThat(list(detail , "$.replies")).isEmpty();
    }

    @Test
    void JSON을_달라고_하지_않은_요청도_남긴_뒤_406이_아니라_201_JSON이다() throws Exception{
        long before = feedbackRepository.count();

        // 남긴 뒤에 406이 나면 앱은 실패로 보고 다시 보내서 같은 피드백이 둘 남는다 (글 올리기 API와 같은 까닭)
        mockMvc.perform(post("/api/feedbacks").contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_HTML)
                        .content(form("제목" , "내용" , "앱러" , PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").isNumber());

        assertThat(feedbackRepository.count()).isEqualTo(before + 1);
    }

    @Test
    void 칸_검사에_걸리면_400과_웹_폼과_같은_문구를_칸마다_주고_저장하지_않는다() throws Exception{
        long before = feedbackRepository.count();

        // 칸이 모두 없을 때
        DocumentContext empty = json(create("{}").andExpect(status().isBadRequest()));
        Map<String,Object> emptyRoot = empty.read("$");
        assertThat(emptyRoot).containsOnlyKeys("code" , "message" , "traceId" , "fieldErrors");
        assertThat((String) empty.read("$.code")).isEqualTo("INVALID_REQUEST");
        assertThat(fieldErrors(empty)).containsExactlyInAnyOrder(
                tuple("title" , "제목을 입력해 주세요.") ,
                tuple("content" , "내용을 입력해 주세요.") ,
                tuple("nickname" , "닉네임을 입력해 주세요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요."));

        // 길이가 넘거나 모자랄 때 (제목 101자, 내용 2,001자, 닉네임 21자, 비밀번호 3자)
        DocumentContext tooLong = json(create(form("가".repeat(101) , "나".repeat(2001) , "다".repeat(21) , "123"))
                .andExpect(status().isBadRequest()));
        assertThat(fieldErrors(tooLong)).containsExactlyInAnyOrder(
                tuple("title" , "제목은 100자까지 쓸 수 있어요.") ,
                tuple("content" , "내용은 2,000자까지 쓸 수 있어요.") ,
                tuple("nickname" , "닉네임은 20자까지 쓸 수 있어요.") ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요."));

        // 빈칸만 있는 제목과 내용, 쓸 수 없는 글자(키릴 문자 М)가 든 닉네임, 21자 비밀번호
        DocumentContext wrong = json(create(form("   " , " \n " , "Мin" , "a".repeat(21))).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(wrong)).containsExactlyInAnyOrder(
                tuple("title" , "제목을 입력해 주세요.") ,
                tuple("content" , "내용을 입력해 주세요.") ,
                tuple("nickname" , MemberNicknames.ALLOWED_MESSAGE) ,
                tuple("password" , "비밀번호는 4~20자로 입력해 주세요."));

        assertThat(feedbackRepository.count()).isEqualTo(before);
    }

    @Test
    void 보이는_글자가_없는_제목과_내용은_400과_웹과_같은_문구이고_CR_LF도_한_글자로_센다() throws Exception{
        long before = feedbackRepository.count();

        // 폭 없는 빈칸과 바이트 순서 표시만 든 제목, 한글 채움 글자와 점자 빈칸만 든 내용 (JM-139, 전에는 201로 저장됐다)
        DocumentContext invisible = json(create(form("\u200b\ufeff" , "\u3164\u2800" , "앱러" , PASSWORD)).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(invisible)).containsExactlyInAnyOrder(
                tuple("title" , "제목을 입력해 주세요.") ,
                tuple("content" , "내용을 입력해 주세요."));
        assertThat(feedbackRepository.count()).isEqualTo(before);

        // 앱은 줄바꿈을 LF로 보내지만, CR LF로 보내도 웹과 같이 한 글자로 세고 LF로 저장한다 (글자 1,990과 줄바꿈 10 = 2,000자)
        long id = number(json(create(form("줄바꿈" , ("가".repeat(199) + "\r\n").repeat(10) , "앱러" , PASSWORD))
                .andExpect(status().isCreated())) , "$.id");
        entityManager.flush();
        entityManager.clear();
        assertThat(feedbackRepository.findById(id).orElseThrow().getContent()).doesNotContain("\r").hasSize(1999);
    }

    @Test
    void 회원이_쓰는_닉네임은_400과_웹과_같은_문구이고_저장하지_않는다() throws Exception{
        memberRepository.saveAndFlush(new Member("jmapp134" , "jmapp134@example.com" , passwordEncoder.encode("jjikmuk-pass") , "앱회원"));
        long before = feedbackRepository.count();

        // 앞뒤 빈칸이 있어도 같은 닉네임이다 (웹과 같은 MemberNicknames)
        DocumentContext result = json(create(form("제목" , "내용" , "  앱회원 " , PASSWORD)).andExpect(status().isBadRequest()));

        assertThat(fieldErrors(result)).containsExactly(tuple("nickname" , MemberNicknames.MESSAGE));
        assertThat(feedbackRepository.count()).isEqualTo(before);
    }

    @Test
    void 본문이_깨진_JSON이면_400이고_JSON이_아니라고_적힌_본문은_415이고_저장하지_않는다() throws Exception{
        long before = feedbackRepository.count();

        DocumentContext broken = json(create("{\"title\":").andExpect(status().isBadRequest()));
        Map<String,Object> brokenRoot = broken.read("$");
        assertThat(brokenRoot).containsOnlyKeys("code" , "message" , "traceId");
        assertThat((String) broken.read("$.code")).isEqualTo("INVALID_REQUEST");
        // 웹 폼처럼 보낸 것과 글자라고 적어 보낸 것 (앱은 늘 application/json으로 보낸다)
        mockMvc.perform(post("/api/feedbacks").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("title" , "제목").param("content" , "내용").param("nickname" , "앱러").param("password" , PASSWORD))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mockMvc.perform(post("/api/feedbacks").contentType(MediaType.TEXT_PLAIN).content(form("제목" , "내용" , "앱러" , PASSWORD)))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(feedbackRepository.count()).isEqualTo(before);
    }

    @Test
    void 비밀번호가_맞으면_지우고_204이고_목록에는_번호만_남고_상세는_404다() throws Exception{
        Feedback feedback = save("지울 피드백");
        entityManager.flush();

        delete(feedback.getId() , password(PASSWORD)).andExpect(status().isNoContent());

        entityManager.flush();
        entityManager.clear();
        assertThat(feedbackRepository.findById(feedback.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_AUTHOR);
        DocumentContext page = page("1");
        assertThat(number(page , "$.feedbacks[0].id")).isEqualTo(feedback.getId());
        assertThat((Boolean) page.read("$.feedbacks[0].deleted")).isTrue();
        mockMvc.perform(get("/api/feedbacks/" + feedback.getId())).andExpect(status().isNotFound());
    }

    @Test
    void 비밀번호가_틀리거나_비었거나_길면_403_INVALID_PASSWORD이고_지우지_않는다() throws Exception{
        Feedback feedback = save("남을 피드백");
        entityManager.flush();

        for(String wrong : List.of("4321" , "" , "a".repeat(21))){
            delete(feedback.getId() , password(wrong))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"))
                    .andExpect(jsonPath("$.message").value("비밀번호가 맞지 않습니다."));
        }

        // 바뀐 것을 먼저 DB에 보낸 뒤(flush) 다시 읽는다 (clear만 하면 메모리에서 바뀐 상태를 버려 잘못 지운 것을 놓친다)
        entityManager.flush();
        entityManager.clear();
        assertThat(feedbackRepository.findById(feedback.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    // 같은 피드백에 다섯 번 틀린 뒤로는 맞춰 보지 않고 429 (JM-141). 맞는 비밀번호도 잠시 막힌다 (12분에 1번씩 돌아온다)
    @Test
    void 같은_피드백에_다섯_번_틀린_뒤로는_429_TOO_MANY_PASSWORD_TRIES이고_지우지_않는다() throws Exception{
        Feedback feedback = save("남을 피드백");
        entityManager.flush();

        for(int i = 0; i < 5; i++){
            delete(feedback.getId() , password("4321")).andExpect(status().isForbidden());
        }
        for(String password : List.of("4321" , PASSWORD)){
            delete(feedback.getId() , password(password))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("TOO_MANY_PASSWORD_TRIES"))
                    .andExpect(jsonPath("$.message").value("비밀번호를 여러 번 틀렸습니다. 잠시 후 다시 해 주세요."));
        }

        entityManager.flush();
        entityManager.clear();
        assertThat(feedbackRepository.findById(feedback.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void 없거나_이미_지운_피드백은_404이고_비밀번호_칸이_없으면_400이다() throws Exception{
        Feedback gone = save("이미 지운 피드백");
        gone.deleteByAuthor();
        Feedback feedback = save("남을 피드백");
        entityManager.flush();

        for(Long id : List.of(gone.getId() , 999_999_999L)){
            delete(id , password(PASSWORD))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("FEEDBACK_NOT_FOUND"));
        }
        DocumentContext missing = json(delete(feedback.getId() , "{}").andExpect(status().isBadRequest()));
        Map<String,Object> missingRoot = missing.read("$");
        assertThat(missingRoot).containsOnlyKeys("code" , "message" , "traceId");
        assertThat((String) missing.read("$.code")).isEqualTo("INVALID_REQUEST");

        entityManager.flush();
        entityManager.clear();
        assertThat(feedbackRepository.findById(feedback.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    @Test
    void 본문이_64KB를_넘으면_읽기_전에_413_REQUEST_TOO_LARGE이고_아무것도_바꾸지_않는다() throws Exception{
        Feedback feedback = save("남을 피드백");
        entityManager.flush();
        long before = feedbackRepository.count();
        int max = (int) ApiBodyLimitInterceptor.MAX_BODY_BYTES;

        // 꼭 한도인 본문은 읽어서 칸 검사로 간다 (내용이 2,000자를 넘어 400과 칸 문구)
        String atMax = sizedForm(max);
        assertThat(atMax.getBytes(StandardCharsets.UTF_8)).hasSize(max);
        DocumentContext read = json(create(atMax).andExpect(status().isBadRequest()));
        assertThat(fieldErrors(read)).containsExactly(tuple("content" , "내용은 2,000자까지 쓸 수 있어요."));
        // 꼭 한도인 지우기 본문도 읽어서 비밀번호를 본다 (틀려서 403)
        String atMaxPassword = sizedPassword(max);
        assertThat(atMaxPassword.getBytes(StandardCharsets.UTF_8)).hasSize(max);
        delete(feedback.getId() , atMaxPassword)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));

        // 1바이트 넘으면 둘 다 본문을 읽지 않고 413 (칸 문구 없음)
        for(ResultActions result : List.of(create(sizedForm(max + 1)) , delete(feedback.getId() , sizedPassword(max + 1)))){
            DocumentContext error = json(result.andExpect(status().is(413)));
            Map<String,Object> root = error.read("$");
            assertThat(root).containsOnlyKeys("code" , "message" , "traceId");
            assertThat((String) error.read("$.code")).isEqualTo("REQUEST_TOO_LARGE");
        }

        entityManager.flush();
        entityManager.clear();
        assertThat(feedbackRepository.count()).isEqualTo(before);
        assertThat(feedbackRepository.findById(feedback.getId()).orElseThrow().getStatus()).isEqualTo(PostStatus.ACTIVE);
    }

    private ResultActions create(String body) throws Exception{
        return mockMvc.perform(post("/api/feedbacks").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions delete(Long id , String body) throws Exception{
        return mockMvc.perform(post("/api/feedbacks/" + id + "/delete").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private DocumentContext page(String page) throws Exception{
        return json(mockMvc.perform(get("/api/feedbacks").param("page" , page)).andExpect(status().isOk()));
    }

    private DocumentContext detail(Long id) throws Exception{
        return json(mockMvc.perform(get("/api/feedbacks/" + id)).andExpect(status().isOk()));
    }

    // 앱이 보내는 본문. 따옴표와 줄바꿈이 섞여도 바른 JSON이 되게 JsonMapper로 만든다
    private String form(String title , String content , String nickname , String password){
        Map<String,String> body = new LinkedHashMap<>();
        body.put("title" , title);
        body.put("content" , content);
        body.put("nickname" , nickname);
        body.put("password" , password);
        return jsonMapper.writeValueAsString(body);
    }

    private String password(String password){
        return jsonMapper.writeValueAsString(Map.of("password" , password));
    }

    // 꼭 bytes 바이트인 남기기 본문 (내용 칸을 a로 채운다)
    private String sizedForm(int bytes){
        int rest = form("제목" , "" , "앱러" , PASSWORD).getBytes(StandardCharsets.UTF_8).length;
        return form("제목" , "a".repeat(bytes - rest) , "앱러" , PASSWORD);
    }

    // 꼭 bytes 바이트인 지우기 본문 (비밀번호 칸을 a로 채운다)
    private String sizedPassword(int bytes){
        int rest = password("").getBytes(StandardCharsets.UTF_8).length;
        return password("a".repeat(bytes - rest));
    }

    private DocumentContext json(ResultActions result) throws Exception{
        return JsonPath.parse(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    // 칸 문구들을 (칸 이름, 문구) 짝으로
    private List<Tuple> fieldErrors(DocumentContext page){
        List<Map<String,String>> errors = page.read("$.fieldErrors");
        return errors.stream().map(error -> tuple(error.get("field") , error.get("message"))).toList();
    }

    // JSON의 작은 수는 Integer로 읽혀서 저장한 번호(Long)와 바로 비교할 수 없다. Long으로 바꿔 비교한다
    private List<Long> ids(DocumentContext page , String path){
        List<Number> numbers = page.read(path);
        return numbers.stream().map(Number::longValue).toList();
    }

    private List<Object> list(DocumentContext page , String path){
        return page.read(path);
    }

    private long number(DocumentContext page , String path){
        Number value = page.read(path);
        return value.longValue();
    }

    private Feedback save(String title){
        return feedbackRepository.save(new Feedback("사용자" , passwordEncoder.encode(PASSWORD) , title , "내용\n둘째 줄"));
    }

    // 운영자가 잘못 달아 지운 답변 (화면과 API에서 빠진다)
    private void saveDeletedReply(Feedback feedback){
        FeedbackReply wrong = new FeedbackReply(feedback.getId() , "잘못 단 답변");
        wrong.deleteByAdmin();
        feedbackReplyRepository.save(wrong);
    }
}
