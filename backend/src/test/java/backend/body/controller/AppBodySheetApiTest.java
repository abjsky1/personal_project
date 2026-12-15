package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;

import backend.analysis.service.FoodAnalysisException;
import backend.body.model.dto.SheetAnswer;
import backend.body.model.dto.SheetAnswer.HistoryRow;
import backend.body.model.dto.SheetReadResponse;
import backend.body.model.entity.BodySheetRead;
import backend.body.model.repository.BodySheetReadRepository;
import backend.body.service.BodySheetReader;
import backend.body.service.BodySheetService;
import backend.common.error.ErrorCode;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

// 앱의 결과지 사진 API (JM-149)를 실제 요청과 실제 DB로 확인한다. AI는 가짜(BodySheetReader)로 바꾼다. 값은 지어낸 것이다
// - 앱의 로그인 값(Authorization: Bearer)으로만 회원을 알아보고, 없거나 끝났으면 401 LOGIN_EXPIRED (AI를 부르지 않는다)
// - 읽으면 웹의 확인 화면과 같은 값(칸, 처음부터의 검사와 맞춰 보기, 읽은 칸 수, 신장, 신체변화의 줄)을 JSON으로 준다
// - 저장은 웹과 같은 savePhoto: 지난 측정은 고를 때만, 읽은 값이 사라졌거나 남의 열쇠면 칸만. 저장하지 않으면 칸 문구와 다시 구한 결과지의 것
// - 읽지 못하면 웹과 같은 문구를 코드와 상태로 준다. 사진은 본문 64KB 한도에 걸리지 않는다
// 웹 BodySheetPagesTest와 같은 하루 상한과 가짜 AI를 써서 스프링 환경을 함께 쓴다
@SpringBootTest(properties = {"app.analysis.daily-limit=" + BodySheetPagesTest.DAILY_LIMIT, "app.body-sheet.daily-limit=" + BodySheetPagesTest.SHEET_LIMIT})
@AutoConfigureMockMvc
@Transactional
class AppBodySheetApiTest {

    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.68" , "JmTest/1.0");
    private static final String ENDED = "로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.";
    private static final String LOOK = "어긋난 칸이 있어요. 결과지와 한 번 더 확인해 주세요. 결과지와 같으면 \"이대로 저장\"을 눌러 주세요.";
    // JPEG의 첫 세 바이트로 시작하는 가짜 사진 (읽기는 가짜 AI가 한다)
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02};

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private LoginService loginService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private BodySheetReadRepository bodySheetReadRepository;

    @MockitoBean
    private BodySheetReader bodySheetReader;

    @Test
    void 앱의_로그인_값이_없거나_끝났으면_401이고_AI를_부르지_않는다() throws Exception{
        Member member = saveMember("jmappsheet00" , "앱결과지영");
        String web = loginService.start(member.getId() , true , REQUESTER);
        doReturn(new SheetReadResponse(sheetA(new BigDecimal("173.4")) , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());

        // 읽기(0)와 저장(1)을 로그인 값 없이, 끝난 로그인 값으로, 웹의 로그인 쿠키로
        for(int which = 0; which < 2; which++){
            expired(mockMvc.perform(anonymous(which)));
            expired(mockMvc.perform(anonymous(which).header(HttpHeaders.AUTHORIZATION , "Bearer " + "0".repeat(64))));
            // 쿠키는 브라우저가 저절로 싣는다: 앱의 주소는 머리글로만 회원을 알아본다 (AppLoginReader)
            expired(mockMvc.perform(anonymous(which).cookie(new Cookie("jm_login" , web))));
        }
        verify(bodySheetReader , never()).read(any());
        assertThat(rows(member)).isEmpty();
    }

    @Test
    void 읽으면_확인_화면의_값을_주고_저장하면_몸_탭과_웹과_같은_알림을_준다() throws Exception{
        Member member = saveMember("jmappsheet01" , "앱결과지하나");
        // 몸 정보의 키(180.0 cm)로 보면 BMI가 21.0이라 맞춰 보기 4번에 걸리지만, 결과지의 BMI는 결과지의 신장(173.4 cm)으로 계산한 값이다
        saveBody(member , "180.0");
        doReturn(new SheetReadResponse(sheetA(new BigDecimal("173.4")) , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());

        // 100KB 사진: 앱 API의 본문 64KB 한도(ApiBodyLimitInterceptor)에 걸리지 않는다
        byte[] big = new byte[100 * 1024];
        System.arraycopy(JPEG , 0 , big , 0 , JPEG.length);
        MvcResult result = me(readCall(big) , member).andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn();
        DocumentContext read = json(result);
        Map<String,Object> root = read.read("$");
        assertThat(root).containsOnlyKeys("form" , "fieldErrors" , "check" , "sheet");
        // 칸: 읽은 값 그대로 (웹의 확인 화면과 같은 글자. 허리둘레는 읽지 못해 비었다)
        Map<String,String> form = read.read("$.form");
        assertThat(form).containsEntry("measuredDate" , "2026-11-19").containsEntry("measuredTime" , "20:50").containsEntry("deviceModel" , "InBody270S")
                .containsEntry("weightKg" , "68.0").containsEntry("inbodyScore" , "71").containsEntry("waistCm" , null);
        assertThat(form.keySet()).first().isEqualTo("measuredDate");
        // 처음부터 검사하고 맞춰 본다: 틀린 칸도 어긋난 검사도 없다 (BMI는 결과지의 신장으로 본다)
        assertThat(read.<List<Object>>read("$.fieldErrors")).isEmpty();
        assertThat(read.<List<Object>>read("$.check.mismatches")).isEmpty();
        // 결과지에서 온 것: 읽은 숫자 칸 14개, 신장, 신체변화 셋 가운데 지금 측정을 뺀 둘을 가져올 수 있다, 처음 넣는 회원
        String token = read.read("$.sheet.token");
        assertThat(token).matches("[0-9a-f]{64}");
        assertThat(read.<Integer>read("$.sheet.read")).isEqualTo(14);
        assertThat(read.<String>read("$.sheet.heightCm")).isEqualTo("173.4");
        assertThat(read.<Integer>read("$.sheet.importable")).isEqualTo(2);
        assertThat(read.<Boolean>read("$.sheet.hasComps")).isFalse();
        assertThat(read.<List<String>>read("$.sheet.history[*].note")).containsExactly("지금 측정" , null , null);
        assertThat(read.<List<Boolean>>read("$.sheet.history[*].importable")).containsExactly(false , true , true);
        assertThat(read.<String>read("$.sheet.history[1].when")).isEqualTo("2026년 10월 27일 00:04");
        assertThat(read.<String>read("$.sheet.history[1].values")).isEqualTo("체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%");
        // 읽기 기록은 웹과 같이 남는다
        assertThat(lastRead().get("result")).isEqualTo("READ");

        // 저장은 JSON이라 그대로 64KB 한도 안에서만 읽는다 (한도에서 뺀 것은 읽기 주소뿐이다)
        String padded = sheetBody(token , "70" , true , true , false).replace("\"phaseAngleDeg\"" , "\"pad\":\"" + "x".repeat(70 * 1024) + "\",\"phaseAngleDeg\"");
        failed(save(member , padded) , 413 , "REQUEST_TOO_LARGE" , "요청 내용이 너무 큽니다.");
        assertThat(rows(member)).isEmpty();

        // 인바디점수 한 칸을 고쳐 저장하고, 지난 측정도 가져온다: 몸 탭과 웹과 같은 알림
        DocumentContext saved = json(save(member , sheetBody(token , "70" , true , true , false)).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL , "no-store")).andReturn());
        assertThat(saved.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요.");
        assertThat(saved.<Boolean>read("$.hasComps")).isTrue();
        assertThat(saved.<List<Object>>read("$.comps")).hasSize(3);
        List<Map<String,Object>> rows = rows(member);
        assertThat(rows).extracting(row -> row.get("source")).containsExactly("PHOTO" , "HISTORY" , "HISTORY");
        assertThat(rows.get(0).get("inbody_score")).isEqualTo(70);
        // AI가 처음 읽은 값과 결과지의 신장은 사진으로 넣은 측정에만 남는다
        assertThat((String) rows.get(0).get("ai_read")).contains("\"inbodyScore\":\"71\"").doesNotContain("waistCm");
        assertThat(rows.get(0).get("sheet_height_cm").toString()).isEqualTo("173.4");
        assertThat(rows.get(1).get("ai_read")).isNull();

        // 저장한 읽기는 버린다: 같은 열쇠로 다시 저장하면 같은 검사일시라 400이고, 결과지의 것은 사라진 것으로 온다 (열쇠 없음, 줄 없음)
        DocumentContext again = json(save(member , sheetBody(token , "70" , true , true , false)).andExpect(status().isBadRequest()).andReturn());
        Map<String,Object> error = again.read("$");
        assertThat(error).containsOnlyKeys("code" , "message" , "traceId" , "fieldErrors" , "check" , "sheet");
        assertThat(fields(again)).containsExactly(List.of("measuredDate" , "이 검사일시의 측정이 이미 있어요. 목록에서 그 측정을 고치거나, 검사 시각을 넣어 주세요."));
        assertThat(again.<String>read("$.sheet.token")).isNull();
        assertThat(again.<List<Object>>read("$.sheet.history")).isEmpty();
        assertThat(again.<Boolean>read("$.sheet.hasComps")).isTrue();
        assertThat(rows(member)).hasSize(3);
    }

    @Test
    void 저장하지_않으면_칸_문구와_보낸_검사일로_다시_구한_신체변화를_준다() throws Exception{
        Member member = saveMember("jmappsheet02" , "앱결과지둘");
        saveBody(member , "173.4");
        doReturn(new SheetReadResponse(sheetLate() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        DocumentContext read = json(me(readCall(JPEG) , member).andExpect(status().isOk()).andReturn());
        String token = read.read("$.sheet.token");
        // 검사일(10월 27일) 뒤의 11월 19일 줄은 잘못 읽은 날짜라서 가져오지 않는다 (웹과 같다)
        assertThat(read.<List<String>>read("$.sheet.history[*].note")).containsExactly("검사일 뒤의 날" , "지금 측정" , null);
        assertThat(read.<Integer>read("$.sheet.importable")).isEqualTo(1);

        // 동의를 빠뜨리고 검사일을 9월 1일로 고쳐 보내면: 동의 칸의 문구, 그리고 9월 1일로 다시 본 신체변화 (가져올 줄이 없다)
        DocumentContext refused = json(save(member , "{\"read\":\"" + token + "\",\"history\":true,\"measuredDate\":\"2026-09-01\",\"measuredTime\":\"08:10\","
                + "\"weightKg\":\"69.0\",\"consent\":false,\"accept\":false}").andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(refused)).containsExactly(List.of("consent" , "체성분을 저장하려면 동의가 필요해요."));
        assertThat(refused.<String>read("$.sheet.token")).isEqualTo(token);
        assertThat(refused.<List<String>>read("$.sheet.history[*].note")).containsExactly("검사일 뒤의 날" , "검사일 뒤의 날" , "지금 측정");
        assertThat(refused.<Integer>read("$.sheet.importable")).isZero();
        assertThat(refused.<Boolean>read("$.sheet.hasComps")).isFalse();
        assertThat(refused.<Integer>read("$.sheet.read")).isEqualTo(1);
        assertThat(rows(member)).isEmpty();

        // 칸이 틀리면 맞춰 보지 않는다 (check가 null)
        DocumentContext wrong = json(save(member , "{\"read\":\"" + token + "\",\"history\":true,\"measuredDate\":\"2026-10-27\",\"weightKg\":\"abc\","
                + "\"consent\":true,\"accept\":false}").andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(wrong)).containsExactly(List.of("weightKg" , "체중은 25 ~ 250 kg 사이로, 소수 첫째 자리까지 적어 주세요."));
        assertThat(wrong.<Object>read("$.check")).isNull();

        // 동의하고 저장하면 검사일 앞의 9월 1일 줄 하나만 가져온다
        DocumentContext saved = json(save(member , "{\"read\":\"" + token + "\",\"history\":true,\"measuredDate\":\"2026-10-27\",\"measuredTime\":\"00:04\","
                + "\"weightKg\":\"68.5\",\"consent\":true,\"accept\":false}").andExpect(status().isOk()).andReturn());
        assertThat(saved.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요. 지난 측정 1개도 가져왔어요.");
        assertThat(rows(member)).extracting(row -> row.get("measured_at").toString().substring(0 , 10)).containsExactly("2026-10-27" , "2026-09-01");
    }

    @Test
    void 결과지의_신장이_없으면_몸_정보의_키로_맞춰_보고_걸리면_이대로_저장해야_저장한다() throws Exception{
        Member member = saveMember("jmappsheet03" , "앱결과지셋");
        saveBody(member , "180.0");
        doReturn(new SheetReadResponse(sheetA(null) , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        DocumentContext read = json(me(readCall(JPEG) , member).andExpect(status().isOk()).andReturn());
        String token = read.read("$.sheet.token");
        // 처음부터 맞춰 본다: 몸 정보의 키 180.0 cm로 계산한 BMI(21.0)와 결과지의 BMI(22.6)가 달라 4번에 걸린다
        assertThat(read.<Object>read("$.sheet.heightCm")).isNull();
        assertThat(read.<List<Integer>>read("$.check.mismatches[*].no")).containsExactly(4);
        assertThat(read.<List<String>>read("$.check.mismatches[0].fields")).contains("bmi");

        DocumentContext look = json(save(member , sheetBody(token , "71" , false , true , false)).andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(look)).containsExactly(List.of("form" , LOOK));
        assertThat(look.<List<Integer>>read("$.check.mismatches[*].no")).containsExactly(4);
        assertThat(rows(member)).isEmpty();

        DocumentContext saved = json(save(member , sheetBody(token , "71" , false , true , true)).andExpect(status().isOk()).andReturn());
        assertThat(saved.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요.");
        assertThat(rows(member)).hasSize(1);
        assertThat(rows(member).get(0).get("check_flags")).isNotNull();
    }

    @Test
    void 읽은_값이_사라졌거나_남의_열쇠면_칸만_저장하고_모두_지우면_읽어_둔_값도_지운다() throws Exception{
        Member reader = saveMember("jmappsheet04" , "앱결과지넷");
        Member other = saveMember("jmappsheet05" , "앱결과지다섯");
        doReturn(new SheetReadResponse(sheetA(new BigDecimal("173.4")) , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        String token = json(me(readCall(JPEG) , reader).andExpect(status().isOk()).andReturn()).read("$.sheet.token");

        // 다른 회원이 그 열쇠로 보냈다가 저장하지 못해도(동의 없음), 답에 읽은 회원의 것(열쇠, 읽은 칸 수, 신장, 신체변화)이 실리지 않는다 (PR 전 검토)
        DocumentContext refused = json(save(other , sheetBody(token , "71" , true , false , false)).andExpect(status().isBadRequest()).andReturn());
        assertThat(fields(refused)).containsExactly(List.of("consent" , "체성분을 저장하려면 동의가 필요해요."));
        assertThat(refused.<String>read("$.sheet.token")).isNull();
        assertThat(refused.<Integer>read("$.sheet.read")).isZero();
        assertThat(refused.<Object>read("$.sheet.heightCm")).isNull();
        assertThat(refused.<List<Object>>read("$.sheet.history")).isEmpty();
        assertThat(refused.<Integer>read("$.sheet.importable")).isZero();
        assertThat(rows(other)).isEmpty();

        // 다른 회원이 그 열쇠로 저장해도 칸만 저장된다 (읽은 회원의 지난 측정과 AI가 처음 읽은 값이 들어가지 않는다)
        DocumentContext saved = json(save(other , sheetBody(token , "71" , true , true , false)).andExpect(status().isOk()).andReturn());
        assertThat(saved.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요. 읽은 지 오래되어 지난 측정은 가져오지 못했어요.");
        assertThat(rows(other)).hasSize(1);
        assertThat(rows(other).get(0).get("ai_read")).isNull();
        assertThat(rows(other).get(0).get("sheet_height_cm")).isNull();

        // 읽은 회원이 체성분을 모두 지우면 읽어 둔 값도 지운다 (동의를 거두는 것과 같다): 그 뒤의 저장은 칸만
        me(post("/api/me/body/compositions/delete-all").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":true}") , reader)
                .andExpect(status().isOk());
        DocumentContext after = json(save(reader , sheetBody(token , "71" , true , true , false)).andExpect(status().isOk()).andReturn());
        assertThat(after.<String>read("$.compNotice")).isEqualTo("체성분 측정을 저장했어요. 읽은 지 오래되어 지난 측정은 가져오지 못했어요.");
        assertThat(rows(reader)).hasSize(1);
        assertThat(rows(reader).get(0).get("ai_read")).isNull();
    }

    @Test
    void 읽지_못하면_웹과_같은_문구를_코드와_상태로_답한다() throws Exception{
        Member member = saveMember("jmappsheet06" , "앱결과지여섯");
        // AI가 답하지 못한 읽기도 기록에 모델 이름을 남긴다
        when(bodySheetReader.model()).thenReturn("test-model");

        // JPEG가 아니거나 사진이 없거나 4MB를 넘으면 AI를 부르지 않는다
        failed(me(readCall("not a photo".getBytes(StandardCharsets.UTF_8)) , member) , 400 , "BODY_SHEET_BAD_PHOTO" , "사진을 다시 골라 주세요.");
        failed(me(multipart("/api/me/body/sheet/read") , member) , 400 , "BODY_SHEET_BAD_PHOTO" , "사진을 다시 골라 주세요.");
        byte[] large = new byte[BodySheetService.MAX_PHOTO_BYTES + 1];
        System.arraycopy(JPEG , 0 , large , 0 , JPEG.length);
        failed(me(readCall(large) , member) , 400 , "BODY_SHEET_BAD_PHOTO" , "사진을 다시 골라 주세요.");
        verify(bodySheetReader , never()).read(any());

        doReturn(new SheetReadResponse(notSheet() , "test-model" , 2000 , 50)).when(bodySheetReader).read(any());
        failed(me(readCall(JPEG) , member) , 400 , "BODY_SHEET_NOT_SHEET" , "체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요.");
        assertThat(lastRead().get("result")).isEqualTo("NOT_SHEET");

        doThrow(new FoodAnalysisException("HTTP_503")).when(bodySheetReader).read(any());
        failed(me(readCall(JPEG) , member) , 502 , "BODY_SHEET_FAILED" , "결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.");
        assertThat(lastRead().get("result")).isEqualTo("FAILED");

        // 오늘의 상한과 한꺼번에 셋은 웹과 같은 까닭에서 같은 코드로 바꾼다 (상한에 닿는 요청은 아래의 테스트가 본다. 한꺼번에 셋은 요청 하나로 만들 수 없어 코드만 본다)
        assertThat(BodySheetController.errorOf(BodySheetService.ReadResult.LIMIT)).isEqualTo(ErrorCode.BODY_SHEET_LIMIT);
        assertThat(ErrorCode.BODY_SHEET_LIMIT.getStatus().value()).isEqualTo(429);
        assertThat(ErrorCode.BODY_SHEET_LIMIT.getMessage()).isEqualTo("오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요.");
        assertThat(BodySheetController.errorOf(BodySheetService.ReadResult.BUSY)).isEqualTo(ErrorCode.BODY_SHEET_BUSY);
        assertThat(ErrorCode.BODY_SHEET_BUSY.getStatus().value()).isEqualTo(503);
        assertThat(ErrorCode.BODY_SHEET_BUSY.getMessage()).isEqualTo("지금 결과지를 읽는 사람이 많아요. 잠시 뒤 다시 해 주세요.");
        assertThat(rows(member)).isEmpty();
    }

    @Test
    void 결과지_읽기의_오늘_상한에_닿으면_429이고_AI를_부르지_않는다() throws Exception{
        Member member = saveMember("jmappsheet07" , "앱결과지일곱");
        // 웹 BodySheetPagesTest처럼 오늘의 읽기 기록을 결과지 읽기만의 상한(이 테스트에서 30)까지 채운다 (테스트가 끝나면 되돌린다)
        long left = BodySheetPagesTest.SHEET_LIMIT - bodySheetReadRepository.countByCalledAtGreaterThanEqual(MealDay.today().atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());
        for(long i = 0; i < left; i++){
            bodySheetReadRepository.save(new BodySheetRead(Instant.now() , "test-model" , BodySheetRead.Result.READ , null , 2089 , 723 , 3000 , 17 , 3));
        }
        doReturn(new SheetReadResponse(sheetA(new BigDecimal("173.4")) , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());

        failed(me(readCall(JPEG) , member) , 429 , "BODY_SHEET_LIMIT" , "오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요.");
        verify(bodySheetReader , never()).read(any());
    }

    @Test
    void 읽은_값이_칸_검사에_걸리면_읽기_답에_그_칸의_문구가_있고_맞춰_보지_않는다() throws Exception{
        Member member = saveMember("jmappsheet08" , "앱결과지여덟");
        // AI가 기초대사량 1545를 15450으로 잘못 읽었다: 칸에는 읽은 그대로, 그 칸의 문구, 칸이 틀려 맞춰 보지 않는다 (웹의 확인 화면과 같다)
        doReturn(new SheetReadResponse(sheetA(new BigDecimal("173.4") , "15450") , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        DocumentContext read = json(me(readCall(JPEG) , member).andExpect(status().isOk()).andReturn());
        assertThat(read.<String>read("$.form.bmrKcal")).isEqualTo("15450");
        List<Map<String,String>> errors = read.read("$.fieldErrors");
        assertThat(errors).extracting(error -> List.of(error.get("field") , error.get("message")))
                .containsExactly(List.of("bmrKcal" , "기초대사량은 500 ~ 4,000 kcal 사이로, 정수로 적어 주세요."));
        assertThat(read.<Object>read("$.check")).isNull();
        assertThat(read.<String>read("$.sheet.token")).matches("[0-9a-f]{64}");
        assertThat(read.<Integer>read("$.sheet.read")).isEqualTo(14);
        assertThat(rows(member)).isEmpty();
    }

    // 맞춰 보기 1 ~ 5번에 걸리지 않는 남자 결과지 (웹 BodySheetPagesTest의 결과지 A). 신장은 테스트마다 (null이면 읽지 못한 것)
    // 허리둘레는 읽지 못했고, 신체변화의 한 줄은 값이 비었다
    private static SheetAnswer sheetA(BigDecimal heightCm){
        return sheetA(heightCm , "1545");
    }

    // 결과지 A에서 기초대사량만 바꾼 것 (잘못 읽은 값)
    private static SheetAnswer sheetA(BigDecimal heightCm , String bmrKcal){
        return new SheetAnswer(true , "[InBody270S]" , "2026.11.19. 20:50" , heightCm , new BigDecimal("68.0") , new BigDecimal("30.8") ,
                new BigDecimal("13.6") , new BigDecimal("20.0") , new BigDecimal("54.4") , new BigDecimal(bmrKcal) , new BigDecimal("6") , null ,
                new BigDecimal("0.88") , new BigDecimal("40.0") , new BigDecimal("10.8") , new BigDecimal("3.66") , new BigDecimal("22.6") ,
                new BigDecimal("71.0") , new BigDecimal("6.9") , List.of(
                        row("26.11.19. 20:50" , "68.0" , "30.8" , "20.0") ,
                        row("26.10.27. 00:04" , "68.5" , "30.5" , "21.0") ,
                        row("26.09.01. 08:10" , "69.0" , "30.2" , "22.0") ,
                        row("26.08.03. 19:30" , null , null , null)));
    }

    // 10월 27일 결과지인데 신체변화의 첫 줄을 검사일 뒤의 날(11월 19일)로 잘못 읽었다 (체중만 읽었다)
    private static SheetAnswer sheetLate(){
        return new SheetAnswer(true , "[InBody270S]" , "2026.10.27. 00:04" , new BigDecimal("173.4") , new BigDecimal("68.5") , null , null , null , null ,
                null , null , null , null , null , null , null , null , null , null , List.of(
                        row("26.11.19. 20:50" , "68.0" , "30.8" , "20.0") ,
                        row("26.10.27. 00:04" , "68.5" , "30.5" , "21.0") ,
                        row("26.09.01. 08:10" , "69.0" , "30.2" , "22.0")));
    }

    private static SheetAnswer notSheet(){
        return new SheetAnswer(false , null , null , null , null , null , null , null , null , null , null , null , null , null , null , null , null , null ,
                null , List.of());
    }

    private static HistoryRow row(String measuredAt , String weight , String muscle , String fatPct){
        return new HistoryRow(measuredAt , weight == null ? null : new BigDecimal(weight) , muscle == null ? null : new BigDecimal(muscle) ,
                fatPct == null ? null : new BigDecimal(fatPct));
    }

    // 결과지 A의 확인 화면 칸 그대로 보내는 본문. 인바디점수만 바꿔 넣는다 (token이 null이면 read를 보내지 않는다)
    private static String sheetBody(String token , String score , boolean history , boolean consent , boolean accept){
        return "{" + (token == null ? "" : "\"read\":\"" + token + "\",") + "\"history\":" + history + ",\"measuredDate\":\"2026-11-19\",\"measuredTime\":\"20:50\","
                + "\"deviceModel\":\"InBody270S\",\"weightKg\":\"68.0\",\"skeletalMuscleKg\":\"30.8\",\"bodyFatKg\":\"13.6\",\"bodyFatPct\":\"20.0\","
                + "\"fatFreeMassKg\":\"54.4\",\"bmrKcal\":\"1545\",\"visceralFatLevel\":\"6\",\"waistHipRatio\":\"0.88\",\"totalBodyWaterL\":\"40.0\","
                + "\"proteinKg\":\"10.8\",\"mineralKg\":\"3.66\",\"bmi\":\"22.6\",\"inbodyScore\":\"" + score + "\",\"phaseAngleDeg\":\"6.9\","
                + "\"consent\":" + consent + ",\"accept\":" + accept + "}";
    }

    // 가린 사진 읽기 (앱처럼 multipart의 photo)
    // Spring 7의 multipart 요청은 MockHttpServletRequestBuilder가 아니라서 둘의 위(AbstractMockHttpServletRequestBuilder)로 받는다
    private static AbstractMockHttpServletRequestBuilder<?> readCall(byte[] bytes){
        return multipart("/api/me/body/sheet/read").file(new MockMultipartFile("photo" , "sheet.jpg" , "image/jpeg" , bytes));
    }

    private static MockHttpServletRequestBuilder saveCall(String body){
        return post("/api/me/body/sheet/save").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    // 로그인으로 막혀야 하는 요청 (0은 맞는 사진의 읽기, 1은 맞는 본문의 저장: 칸 검사가 아니라 로그인으로 막혀야 한다)
    private static AbstractMockHttpServletRequestBuilder<?> anonymous(int which){
        return which == 0 ? readCall(JPEG) : saveCall(sheetBody(null , "71" , true , true , false));
    }

    // 앱처럼 로그인 값을 머리글에 실어 부른다
    private ResultActions me(AbstractMockHttpServletRequestBuilder<?> request , Member member) throws Exception{
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION , "Bearer " + loginService.start(member.getId() , true , REQUESTER)));
    }

    private ResultActions save(Member member , String body) throws Exception{
        return me(saveCall(body) , member);
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 40세 남, 몸무게 68.0 kg. 키는 테스트마다 다르다
    private void saveBody(Member member , String heightCm){
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, consented_at, updated_at) values (?, 'MALE', ?, ?, 68.0, ?, ?)" ,
                member.getId() , MealDay.today().getYear() - 40 , new BigDecimal(heightCm) , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
    }

    // 이 회원의 측정 줄 (최근 것부터). 테스트와 요청이 한 트랜잭션이라, 미뤄 둔 INSERT를 먼저 DB로 보낸다 (flush)
    private List<Map<String,Object>> rows(Member member){
        entityManager.flush();
        return jdbcTemplate.queryForList("select * from body_compositions where member_id = ? order by measured_at desc" , member.getId());
    }

    private Map<String,Object> lastRead(){
        entityManager.flush();
        return jdbcTemplate.queryForMap("select * from body_sheet_reads order by id desc limit 1");
    }

    // 400 INVALID_REQUEST의 칸 문구들을 [칸 이름, 문구]로
    private static List<List<String>> fields(DocumentContext json){
        assertThat(json.<String>read("$.code")).isEqualTo("INVALID_REQUEST");
        List<Map<String,String>> errors = json.read("$.fieldErrors");
        return errors.stream().map(error -> List.of(error.get("field") , error.get("message"))).toList();
    }

    // 오류 JSON: 401과 LOGIN_EXPIRED, 문구 (모양은 다른 오류와 같다: code, message, traceId)
    private void expired(ResultActions result) throws Exception{
        failed(result , 401 , "LOGIN_EXPIRED" , ENDED);
    }

    // 오류 JSON: 상태와 코드, 문구 (모양은 다른 오류와 같다: code, message, traceId)
    private void failed(ResultActions result , int status , String code , String message) throws Exception{
        MvcResult done = result.andExpect(status().is(status)).andExpect(content().contentType(MediaType.APPLICATION_JSON)).andReturn();
        Map<String,Object> root = json(done).read("$");
        assertThat(root).containsOnlyKeys("code" , "message" , "traceId").containsEntry("code" , code).containsEntry("message" , message);
    }

    private static DocumentContext json(MvcResult result) throws Exception{
        return JsonPath.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
