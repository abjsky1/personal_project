package backend.body.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import backend.analysis.service.FoodAnalysisException;
import backend.analysis.service.FoodAnalysisService;
import backend.body.model.dto.BodyCompForm;
import backend.body.model.dto.SheetAnswer;
import backend.body.model.dto.SheetAnswer.HistoryRow;
import backend.body.model.dto.SheetReadResponse;
import backend.body.model.entity.BodySheetRead;
import backend.body.model.repository.BodySheetReadRepository;
import backend.body.model.vo.BodyCompCheck;
import backend.body.service.BodySheetReader;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.post.model.vo.MealDay;
import backend.userevent.model.vo.Requester;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

// 결과지 사진으로 넣기 (JM-119, 기획서 20.10의 8, 20.11, 영양 기준 자료 6.3). AI는 가짜(BodySheetReader)로 바꾼다. 값은 지어낸 것이다
// - 가린 사진을 읽으면 확인 화면의 주소를 돌려주고, 확인 화면은 읽은 값으로 칸을 채운다. 저장하면 PHOTO로 남고 AI가 처음 읽은 값을 함께 둔다
// - 신체변화의 지난 측정은 고를 때만, 측정이 없는 날만 HISTORY로 넣는다. 다른 결과지에서 가져온 줄은 그 결과지를 넣을 때 채운다
// - 결과지가 아니거나, 오늘 상한에 닿았거나, AI가 답하지 못하면 까닭을 돌려준다. AI를 부른 것은 읽기 기록에 남는다 (값은 남기지 않는다)
// 하루 상한은 이 테스트에서만 50, 그 가운데 결과지 읽기는 30으로 둔다 (상한에 닿는 테스트가 읽기 기록을 그만큼 채운다)
@SpringBootTest(properties = {"app.analysis.daily-limit=" + BodySheetPagesTest.DAILY_LIMIT, "app.body-sheet.daily-limit=" + BodySheetPagesTest.SHEET_LIMIT})
@AutoConfigureMockMvc
@Transactional
class BodySheetPagesTest {

    static final int DAILY_LIMIT = 50;
    static final int SHEET_LIMIT = 30;
    private static final String FORM_TOKEN = "e".repeat(64);
    private static final String PASSWORD = "jjikmuk-1234";
    // 198.51.100.0/24는 문서용으로 남겨 둔 IP 대역
    private static final Requester REQUESTER = new Requester("198.51.100.66" , "JmTest/1.0");
    private static final String BACK = "/me/body#body-comps";
    private static final String REVIEW = "/me/body/compositions/photo?read=";
    // JPEG의 첫 세 바이트로 시작하는 가짜 사진 (읽기는 가짜 AI가 한다)
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02};

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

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
    private FoodAnalysisService foodAnalysisService;

    @Autowired
    private BodySheetReadRepository bodySheetReadRepository;

    @MockitoBean
    private BodySheetReader bodySheetReader;

    @Test
    void 로그인하지_않으면_로그인_화면으로_보내고_읽기는_401로_답한다() throws Exception{
        mockMvc.perform(get("/me/body/compositions/photo")).andExpect(redirectedUrl("/login"));
        mockMvc.perform(multipart("/me/body/compositions/read").file(photo(JPEG)).cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(csrf(post("/me/body/compositions/photo")).param("measuredDate" , "2026-11-19").param("weightKg" , "68.0"))
                .andExpect(redirectedUrl("/login"));
        verify(bodySheetReader , never()).read(any());
    }

    @Test
    void 읽은_값으로_확인_화면을_채우고_저장하면_결과지_사진으로_남는다() throws Exception{
        Member member = saveMember("jmsheet01" , "결과지하나");
        // 몸 정보의 키(180.0 cm)로 보면 BMI가 21.0이라 맞춰 보기 4번에 걸리지만, 결과지의 BMI는 결과지의 신장(173.4 cm)으로 계산한 값이다
        saveBody(member , "180.0");
        doReturn(new SheetReadResponse(sheetA() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        long before = reads();

        String token = tokenOf(read(member , JPEG , 200));
        // 읽기 기록: 결과, 칸 수, 신체변화 줄 수 (값은 남기지 않는다)
        assertThat(reads()).isEqualTo(before + 1);
        Map<String,Object> log = lastRead();
        assertThat(log.get("result")).isEqualTo("READ");
        assertThat(log.get("fields_read")).isEqualTo(17);
        assertThat(log.get("history_rows")).isEqualTo(3);
        assertThat(log.get("prompt_tokens")).isEqualTo(2089);

        // 확인 화면: 읽은 값으로 칸을 채우고 맞춰 보기에 걸린 것이 없다. 신체변화 셋 가운데 지금 측정을 뺀 둘을 가져올 수 있다
        MvcResult review = mockMvc.perform(get(REVIEW + token).cookie(login(member))).andExpect(status().isOk())
                .andExpect(view().name("member/body-composition")).andExpect(model().attribute("sheet" , true))
                .andExpect(model().attribute("sheetToken" , token)).andExpect(model().attribute("sheetRead" , 14L))
                .andExpect(model().attribute("sheetImportable" , 2L)).andExpect(model().attribute("hasComps" , false))
                .andExpect(model().attribute("sheetHeight" , "173.4")).andReturn();
        Map<String,Object> model = review.getModelAndView().getModel();
        BodyCompForm form = (BodyCompForm) model.get("bodyCompForm");
        assertThat(form.getMeasuredDate()).isEqualTo("2026-11-19");
        assertThat(form.getMeasuredTime()).isEqualTo("20:50");
        assertThat(form.getDeviceModel()).isEqualTo("InBody270S");
        assertThat(form.getInbodyScore()).isEqualTo("71");
        assertThat(form.getWaistCm()).isNull();
        assertThat(((BodyCompCheck.Result) model.get("checked")).mismatches()).isEmpty();
        List<BodySheetController.HistoryRow> rows = historyOf(review);
        assertThat(rows).extracting(BodySheetController.HistoryRow::note).containsExactly("지금 측정" , null , null);
        assertThat(rows.get(1).when()).isEqualTo("2026년 10월 27일 00:04");
        assertThat(rows.get(1).values()).isEqualTo("체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%");

        // 인바디점수 한 칸을 고쳐 저장하고, 지난 측정도 가져온다
        mockMvc.perform(sheetForm(member , token , "70").param("history" , "true").param("consent" , "true")).andExpect(redirectedUrl(BACK))
                .andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요."));
        List<Map<String,Object>> saved = rows(member);
        assertThat(saved).extracting(row -> row.get("source")).containsExactly("PHOTO" , "HISTORY" , "HISTORY");
        Map<String,Object> photo = saved.get(0);
        assertThat(photo.get("measured_at").toString()).startsWith("2026-11-19T20:50");
        assertThat(photo.get("device_model")).isEqualTo("InBody270S");
        assertThat(photo.get("inbody_score")).isEqualTo(70);
        assertThat(photo.get("check_flags")).isNull();
        // AI가 처음 읽은 값 (읽기 정확도를 셀 때 저장한 칸과 견준다)
        assertThat((String) photo.get("ai_read")).contains("\"inbodyScore\":\"71\"").contains("\"weightKg\":\"68.0\"").doesNotContain("waistCm");
        // 지난 측정은 세 값과 계산한 제지방량만 (68.5 x 0.79 = 54.1). 그때의 키를 몰라서 BMI는 없다
        Map<String,Object> history = saved.get(1);
        assertThat(history.get("measured_at").toString()).startsWith("2026-10-27T00:04");
        assertThat(history.get("weight_kg").toString()).isEqualTo("68.5");
        assertThat(history.get("skeletal_muscle_kg").toString()).isEqualTo("30.5");
        assertThat(history.get("body_fat_pct").toString()).isEqualTo("21.0");
        assertThat(history.get("fat_free_mass_kg").toString()).isEqualTo("54.1");
        assertThat(history.get("bmi")).isNull();
        assertThat(history.get("ai_read")).isNull();
        // 결과지의 신장은 사진으로 넣은 측정에만 남는다
        assertThat(photo.get("sheet_height_cm").toString()).isEqualTo("173.4");
        assertThat(history.get("sheet_height_cm")).isNull();

        // 고치기 화면도 결과지의 신장으로 맞춰 본다 (몸 정보의 키 180.0 cm로 보면 BMI가 걸린다)
        MvcResult edit = mockMvc.perform(get("/me/body/compositions/" + photo.get("id")).cookie(login(member))).andExpect(status().isOk()).andReturn();
        assertThat(((BodyCompCheck.Result) edit.getModelAndView().getModel().get("checked")).mismatches()).isEmpty();

        // 저장한 읽기는 버린다: 같은 주소는 사진을 다시 고르게 한다
        mockMvc.perform(get(REVIEW + token).cookie(login(member))).andExpect(view().name("member/body-sheet"))
                .andExpect(model().attribute("sheetNotice" , "읽은 값이 오래되어 지웠어요. 사진을 다시 골라 주세요."));
    }

    @Test
    void 지난_측정은_측정이_있는_날을_건너뛰고_가져온_줄은_그_결과지를_넣을_때_채운다() throws Exception{
        Member member = saveMember("jmsheet02" , "결과지둘");
        saveBody(member , "173.4");
        // 9월 1일에는 직접 넣은 측정이 있다 (결과지의 신체변화와 시각은 다르다)
        mockMvc.perform(csrf(post("/me/body/compositions")).cookie(login(member)).param("measuredDate" , "2026-09-01").param("measuredTime" , "19:00")
                .param("weightKg" , "69.2").param("consent" , "true")).andExpect(redirectedUrl(BACK));

        doReturn(new SheetReadResponse(sheetA() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        String token = tokenOf(read(member , JPEG , 200));
        MvcResult review = mockMvc.perform(get(REVIEW + token).cookie(login(member))).andExpect(model().attribute("sheetImportable" , 1L)).andReturn();
        assertThat(historyOf(review)).extracting(BodySheetController.HistoryRow::note).containsExactly("지금 측정" , null , "이미 있는 날");
        mockMvc.perform(sheetForm(member , token , "71").param("history" , "true")).andExpect(redirectedUrl(BACK))
                .andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요. 지난 측정 1개도 가져왔어요."));
        assertThat(rows(member)).extracting(row -> row.get("source")).containsExactly("PHOTO" , "HISTORY" , "MANUAL");

        // 10월 27일 결과지를 넣으면, 11월 결과지의 신체변화에서 가져온 그날의 줄을 이 결과지의 값으로 채운다 ("이미 있어요"에 막히지 않게)
        doReturn(new SheetReadResponse(sheetB() , "test-model" , 2089 , 700)).when(bodySheetReader).read(any());
        String second = tokenOf(read(member , JPEG , 200));
        mockMvc.perform(get(REVIEW + second).cookie(login(member))).andExpect(model().attribute("sheetImportable" , 0L));
        mockMvc.perform(csrf(post("/me/body/compositions/photo")).cookie(login(member)).param("read" , second).param("measuredDate" , "2026-10-27")
                .param("measuredTime" , "00:04").param("deviceModel" , "InBody270S").param("weightKg" , "68.5").param("skeletalMuscleKg" , "30.5")
                .param("bodyFatKg" , "14.4").param("bodyFatPct" , "21.0").param("history" , "true")).andExpect(redirectedUrl(BACK))
                .andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요."));
        List<Map<String,Object>> saved = rows(member);
        assertThat(saved).extracting(row -> row.get("source")).containsExactly("PHOTO" , "PHOTO" , "MANUAL");
        assertThat(saved.get(1).get("measured_at").toString()).startsWith("2026-10-27T00:04");
        assertThat(saved.get(1).get("body_fat_kg").toString()).isEqualTo("14.4");
        assertThat(saved.get(1).get("ai_read")).isNotNull();
    }

    @Test
    void 가져온_지난_측정은_시각이_달라도_그날의_결과지를_넣을_때_채운다() throws Exception{
        Member member = saveMember("jmsheet09" , "결과지아홉");
        saveBody(member , "173.4");
        doReturn(new SheetReadResponse(sheetA() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        mockMvc.perform(sheetForm(member , tokenOf(read(member , JPEG , 200)) , "71").param("history" , "true").param("consent" , "true"))
                .andExpect(redirectedUrl(BACK));

        // 10월 27일 결과지의 시각을 00:40으로 넣는다 (11월 결과지의 신체변화에서 가져온 줄은 00:04). 그날의 줄이 가져온 줄 하나뿐이라 그 줄을 채운다
        doReturn(new SheetReadResponse(sheetB() , "test-model" , 2089 , 700)).when(bodySheetReader).read(any());
        String second = tokenOf(read(member , JPEG , 200));
        mockMvc.perform(csrf(post("/me/body/compositions/photo")).cookie(login(member)).param("read" , second).param("measuredDate" , "2026-10-27")
                .param("measuredTime" , "00:40").param("weightKg" , "68.5").param("skeletalMuscleKg" , "30.5").param("bodyFatKg" , "14.4")
                .param("bodyFatPct" , "21.0")).andExpect(redirectedUrl(BACK)).andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요."));
        List<Map<String,Object>> saved = rows(member);
        assertThat(saved).extracting(row -> row.get("source")).containsExactly("PHOTO" , "PHOTO" , "HISTORY");
        assertThat(saved.get(1).get("measured_at").toString()).startsWith("2026-10-27T00:40");
        assertThat(saved.get(1).get("body_fat_kg").toString()).isEqualTo("14.4");
    }

    @Test
    void 다시_보이는_확인_화면은_지난_측정_고르기를_그대로_두고_검사일_뒤의_줄은_넣지_않는다() throws Exception{
        Member member = saveMember("jmsheet08" , "결과지여덟");
        saveBody(member , "173.4");
        doReturn(new SheetReadResponse(sheetLate() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        String token = tokenOf(read(member , JPEG , 200));
        // 검사일(10월 27일) 뒤의 11월 19일 줄은 잘못 읽은 날짜라서 가져오지 않는다
        MvcResult review = mockMvc.perform(get(REVIEW + token).cookie(login(member))).andExpect(model().attribute("sheetImportable" , 1L)).andReturn();
        assertThat(historyOf(review)).extracting(BodySheetController.HistoryRow::note).containsExactly("검사일 뒤의 날" , "지금 측정" , null);

        // 동의를 빠뜨려 화면이 다시 보여도 "지난 측정도 가져오기"는 고른 그대로다
        mockMvc.perform(csrf(post("/me/body/compositions/photo")).cookie(login(member)).param("read" , token).param("measuredDate" , "2026-10-27")
                .param("measuredTime" , "00:04").param("weightKg" , "68.5").param("history" , "true")).andExpect(status().isOk())
                .andExpect(view().name("member/body-composition")).andExpect(model().attribute("sheetHistoryChecked" , true));

        mockMvc.perform(csrf(post("/me/body/compositions/photo")).cookie(login(member)).param("read" , token).param("measuredDate" , "2026-10-27")
                .param("measuredTime" , "00:04").param("weightKg" , "68.5").param("history" , "true").param("consent" , "true")).andExpect(redirectedUrl(BACK))
                .andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요. 지난 측정 1개도 가져왔어요."));
        assertThat(rows(member)).extracting(row -> row.get("measured_at").toString().substring(0 , 10)).containsExactly("2026-10-27" , "2026-09-01");
    }

    @Test
    void 체성분을_모두_지우면_읽어_둔_값도_지운다() throws Exception{
        Member member = saveMember("jmsheet10" , "결과지열");
        doReturn(new SheetReadResponse(sheetA() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        String token = tokenOf(read(member , JPEG , 200));

        mockMvc.perform(csrf(post("/me/body/compositions/delete-all")).cookie(login(member)).param("confirm" , "true")).andExpect(redirectedUrl(BACK));

        mockMvc.perform(get(REVIEW + token).cookie(login(member))).andExpect(view().name("member/body-sheet"))
                .andExpect(model().attribute("sheetNotice" , "읽은 값이 오래되어 지웠어요. 사진을 다시 골라 주세요."));
    }

    @Test
    void 읽은_값이_사라진_뒤의_저장은_칸만_저장한다() throws Exception{
        Member member = saveMember("jmsheet03" , "결과지셋");
        saveBody(member , "173.4");

        // 서버가 바뀌었거나 한 시간이 지나 읽은 값이 없다: 칸은 저장하고 AI가 처음 읽은 값과 지난 측정만 빠진다
        mockMvc.perform(sheetForm(member , "f".repeat(64) , "71").param("history" , "true").param("consent" , "true")).andExpect(redirectedUrl(BACK))
                .andExpect(flash().attribute("compNotice" , "체성분 측정을 저장했어요. 읽은 지 오래되어 지난 측정은 가져오지 못했어요."));
        List<Map<String,Object>> saved = rows(member);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).get("source")).isEqualTo("PHOTO");
        assertThat(saved.get(0).get("ai_read")).isNull();
    }

    @Test
    void 다른_회원의_읽기는_열지_못한다() throws Exception{
        Member reader = saveMember("jmsheet04" , "결과지넷");
        Member other = saveMember("jmsheet05" , "결과지다섯");
        doReturn(new SheetReadResponse(sheetA() , "test-model" , 2089 , 723)).when(bodySheetReader).read(any());
        String token = tokenOf(read(reader , JPEG , 200));

        mockMvc.perform(get(REVIEW + token).cookie(login(other))).andExpect(view().name("member/body-sheet"))
                .andExpect(model().attribute("sheetNotice" , "읽은 값이 오래되어 지웠어요. 사진을 다시 골라 주세요."));
        mockMvc.perform(get(REVIEW + "abc").cookie(login(reader))).andExpect(view().name("member/body-sheet"));
        // 다른 회원이 그 열쇠로 저장해도 칸만 저장된다 (읽은 회원의 지난 측정이 들어가지 않는다)
        mockMvc.perform(sheetForm(other , token , "71").param("history" , "true").param("consent" , "true")).andExpect(redirectedUrl(BACK));
        assertThat(rows(other)).hasSize(1);
        assertThat(rows(other).get(0).get("ai_read")).isNull();
        // 읽은 회원은 그대로 연다
        mockMvc.perform(get(REVIEW + token).cookie(login(reader))).andExpect(view().name("member/body-composition"));
    }

    @Test
    void 결과지가_아니거나_AI가_답하지_못하면_까닭을_답한다() throws Exception{
        Member member = saveMember("jmsheet06" , "결과지여섯");
        when(bodySheetReader.model()).thenReturn("test-model");
        long before = reads();

        // JPEG가 아니면 AI를 부르지 않는다
        assertThat(read(member , "not a photo".getBytes(StandardCharsets.UTF_8) , 400)).containsEntry("message" , "사진을 다시 골라 주세요.");
        verify(bodySheetReader , never()).read(any());

        doReturn(new SheetReadResponse(notSheet() , "test-model" , 2000 , 50)).when(bodySheetReader).read(any());
        assertThat(read(member , JPEG , 200)).containsEntry("message" , "체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요.")
                .doesNotContainKey("next");
        assertThat(lastRead().get("result")).isEqualTo("NOT_SHEET");

        doThrow(new FoodAnalysisException("HTTP_503")).when(bodySheetReader).read(any());
        assertThat(read(member , JPEG , 200)).containsEntry("message" , "결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.");
        assertThat(lastRead().get("result")).isEqualTo("FAILED");
        assertThat(lastRead().get("error_reason")).isEqualTo("HTTP_503");

        // 키가 없으면(AI를 부르지 않았으면) 읽기 기록에 남기지 않는다 (오늘 횟수에 세지 않게)
        doThrow(new FoodAnalysisException("NO_API_KEY")).when(bodySheetReader).read(any());
        assertThat(read(member , JPEG , 200)).containsEntry("message" , "결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.");
        assertThat(reads()).isEqualTo(before + 2);
    }

    @Test
    void 결과지_읽기만의_상한에_닿으면_음식_분석의_몫이_남아도_AI를_부르지_않는다() throws Exception{
        Member member = saveMember("jmsheet11" , "결과지열하나");
        long left = SHEET_LIMIT - bodySheetReadRepository.countByCalledAtGreaterThanEqual(MealDay.today().atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());
        for(long i = 0; i < left; i++){
            bodySheetReadRepository.save(new BodySheetRead(Instant.now() , "test-model" , BodySheetRead.Result.READ , null , 2089 , 723 , 3000 , 17 , 3));
        }
        assertThat(foodAnalysisService.isDailyLimitReached()).isFalse();

        assertThat(read(member , JPEG , 200)).containsEntry("message" , "오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요.");
        verify(bodySheetReader , never()).read(any());
    }

    @Test
    void 오늘_상한에_닿으면_AI를_부르지_않는다() throws Exception{
        Member member = saveMember("jmsheet07" , "결과지일곱");
        // 결과지 읽기도 음식 분석과 같은 하루 상한에 센다: 오늘 횟수를 이 테스트의 상한까지 읽기 기록으로 채운다
        long left = DAILY_LIMIT - foodAnalysisService.countToday();
        for(long i = 0; i < left; i++){
            bodySheetReadRepository.save(new BodySheetRead(Instant.now() , "test-model" , BodySheetRead.Result.READ , null , 2089 , 723 , 3000 , 17 , 3));
        }
        assertThat(foodAnalysisService.isDailyLimitReached()).isTrue();

        assertThat(read(member , JPEG , 200)).containsEntry("message" , "오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요.");
        verify(bodySheetReader , never()).read(any());
    }

    // 맞춰 보기 1 ~ 5번에 걸리지 않는 남자 결과지 (신장 173.4 cm). 허리둘레는 읽지 못했고, 신체변화의 한 줄은 값이 비었다
    private static SheetAnswer sheetA(){
        return new SheetAnswer(true , "[InBody270S]" , "2026.11.19. 20:50" , new BigDecimal("173.4") , new BigDecimal("68.0") , new BigDecimal("30.8") ,
                new BigDecimal("13.6") , new BigDecimal("20.0") , new BigDecimal("54.4") , new BigDecimal("1545") , new BigDecimal("6") , null ,
                new BigDecimal("0.88") , new BigDecimal("40.0") , new BigDecimal("10.8") , new BigDecimal("3.66") , new BigDecimal("22.6") ,
                new BigDecimal("71.0") , new BigDecimal("6.9") , List.of(
                        row("26.11.19. 20:50" , "68.0" , "30.8" , "20.0") ,
                        row("26.10.27. 00:04" , "68.5" , "30.5" , "21.0") ,
                        row("26.09.01. 08:10" , "69.0" , "30.2" , "22.0") ,
                        row("26.08.03. 19:30" , null , null , null)));
    }

    // 결과지 A의 신체변화에 있던 10월 27일의 결과지 (기본 칸만 읽었다)
    private static SheetAnswer sheetB(){
        return new SheetAnswer(true , "[InBody270S]" , "2026.10.27. 00:04" , new BigDecimal("173.4") , new BigDecimal("68.5") , new BigDecimal("30.5") ,
                new BigDecimal("14.4") , new BigDecimal("21.0") , null , null , null , null , null , null , null , null , null , null , null , List.of(
                        row("26.10.27. 00:04" , "68.5" , "30.5" , "21.0") ,
                        row("26.09.01. 08:10" , "69.0" , "30.2" , "22.0")));
    }

    // 10월 27일 결과지인데 신체변화의 첫 줄을 검사일 뒤의 날(11월 19일)로 잘못 읽었다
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

    // 확인 화면의 칸 그대로 (결과지 A). 인바디점수만 바꿔 넣는다
    private MockHttpServletRequestBuilder sheetForm(Member member , String token , String score){
        return csrf(post("/me/body/compositions/photo")).cookie(login(member)).param("read" , token).param("measuredDate" , "2026-11-19")
                .param("measuredTime" , "20:50").param("deviceModel" , "InBody270S").param("weightKg" , "68.0").param("skeletalMuscleKg" , "30.8")
                .param("bodyFatKg" , "13.6").param("bodyFatPct" , "20.0").param("fatFreeMassKg" , "54.4").param("bmrKcal" , "1545")
                .param("visceralFatLevel" , "6").param("waistHipRatio" , "0.88").param("totalBodyWaterL" , "40.0").param("proteinKg" , "10.8")
                .param("mineralKg" , "3.66").param("bmi" , "22.6").param("inbodyScore" , score).param("phaseAngleDeg" , "6.9");
    }

    // 가린 사진을 보내고 JSON 답을 받는다
    @SuppressWarnings("unchecked")
    private Map<String,Object> read(Member member , byte[] bytes , int expected) throws Exception{
        MvcResult result = mockMvc.perform(multipart("/me/body/compositions/read").file(photo(bytes)).cookie(new Cookie("jm_form" , FORM_TOKEN) , login(member))
                .param("_csrf" , FORM_TOKEN)).andExpect(status().is(expected)).andReturn();
        return jsonMapper.readValue(result.getResponse().getContentAsString(StandardCharsets.UTF_8) , Map.class);
    }

    private static MockMultipartFile photo(byte[] bytes){
        return new MockMultipartFile("photo" , "sheet.jpg" , "image/jpeg" , bytes);
    }

    private static String tokenOf(Map<String,Object> answer){
        String next = (String) answer.get("next");
        assertThat(next).startsWith(REVIEW);
        return next.substring(REVIEW.length());
    }

    @SuppressWarnings("unchecked")
    private static List<BodySheetController.HistoryRow> historyOf(MvcResult result){
        return (List<BodySheetController.HistoryRow>) result.getModelAndView().getModel().get("sheetHistory");
    }

    private Member saveMember(String loginId , String nickname){
        return memberRepository.saveAndFlush(new Member(loginId , loginId + "@example.com" , passwordEncoder.encode(PASSWORD) , nickname));
    }

    // 40세 남, 몸무게 68.0 kg. 키는 테스트마다 다르다
    private void saveBody(Member member , String heightCm){
        jdbcTemplate.update("insert into member_bodies (member_id, sex, birth_year, height_cm, weight_kg, consented_at, updated_at) values (?, 'MALE', ?, ?, 68.0, ?, ?)" ,
                member.getId() , MealDay.today().getYear() - 40 , new BigDecimal(heightCm) , Timestamp.from(Instant.now()) , Timestamp.from(Instant.now()));
    }

    private long reads(){
        entityManager.flush();
        return jdbcTemplate.queryForObject("select count(*) from body_sheet_reads" , Long.class);
    }

    private Map<String,Object> lastRead(){
        entityManager.flush();
        return jdbcTemplate.queryForMap("select * from body_sheet_reads order by id desc limit 1");
    }

    private List<Map<String,Object>> rows(Member member){
        entityManager.flush();
        return jdbcTemplate.queryForList("select * from body_compositions where member_id = ? order by measured_at desc" , member.getId());
    }

    private Cookie login(Member member){
        return new Cookie("jm_login" , loginService.start(member.getId() , true , REQUESTER));
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder){
        return builder.cookie(new Cookie("jm_form" , FORM_TOKEN)).param("_csrf" , FORM_TOKEN);
    }
}
