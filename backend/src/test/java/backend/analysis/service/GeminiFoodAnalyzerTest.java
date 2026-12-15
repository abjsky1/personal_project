package backend.analysis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.dto.FoodCandidatesResponse;
import backend.analysis.model.dto.FoodTagsResponse;
import backend.analysis.model.dto.TypedEstimatesResponse;
import backend.analysis.model.entity.FoodTag;
import tools.jackson.databind.json.JsonMapper;

// Gemini로 보내는 요청과 응답 처리를 확인하는 테스트. 실제 Gemini는 부르지 않는다.
// MockRestServiceServer: 진짜 서버 대신 정해 둔 응답을 돌려주는 가짜 서버
class GeminiFoodAnalyzerTest {

    private static final String URL = "https://generativelanguage.googleapis.com/v1beta/models/test-model:generateContent";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final byte[] jpeg = {1, 2, 3};
    // 보내다 끊기는 시험의 사진 (cutWhileSending의 주석)
    private static final byte[] BIG_PHOTO = new byte[10_000];

    private MockRestServiceServer server;
    private GeminiFoodAnalyzer analyzer;

    @BeforeEach
    void setUp(){
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        server = MockRestServiceServer.bindTo(builder).build();
        analyzer = new GeminiFoodAnalyzer(builder.build() , jsonMapper , "test-key" , "test-model");
    }

    @Test
    void 사진과_형식을_보내고_응답을_결과로_바꾼다(){
        String result = """
                {"isFood":true,
                 "items":[{"name":"김치찌개","amountG":400,"kcal":320.5,"carbsG":12,"proteinG":22,"fatG":20}],
                 "confidence":"MEDIUM","comment":"1인분 기준"}
                """;
        server.expect(requestTo(URL))
                // 키는 주소가 아니라 헤더로 간다 (requestTo가 주소 전체를 비교하므로 주소에 키가 없다는 것도 함께 확인된다)
                .andExpect(header("x-goog-api-key" , "test-key"))
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.mime_type").value("image/jpeg"))
                // {1, 2, 3}을 Base64로 바꾼 값
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.data").value("AQID"))
                .andExpect(jsonPath("$.generationConfig.responseMimeType").value("application/json"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.required[0]").value("isFood"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        FoodAnalyzerResponse response = analyzer.analyze(List.of(jpeg));

        server.verify();
        assertThat(response.result().isFood()).isTrue();
        assertThat(response.result().items().get(0).name()).isEqualTo("김치찌개");
        assertThat(response.result().items().get(0).kcal()).isEqualTo(320.5);
        assertThat(response.result().confidence()).isEqualTo("MEDIUM");
        assertThat(response.model()).isEqualTo("test-model");
        assertThat(response.inputTokens()).isEqualTo(1300);
        assertThat(response.outputTokens()).isEqualTo(100);
    }

    // 사진 여러 장 (JM-56): 한 번의 호출에 지시문 다음으로 올린 차례대로 붙이고, 지시문 뒤에 여러 장의 규칙을 둔다
    // (뒤에 두어 한 장 기준의 isFood 규칙 대신 따르게 한다. 풍경, 그림처럼 음식과 관계없는 사진이 한 장이라도 섞이면 음식이 아니다)
    @Test
    void 사진이_여러_장이면_한_번의_호출에_차례대로_붙이고_지시문_뒤에_여러_장의_규칙을_둔다(){
        String result = """
                {"isFood":true,
                 "items":[{"name":"김치찌개","amountG":400,"kcal":320,"carbsG":12,"proteinG":22,"fatG":20}],
                 "confidence":"MEDIUM","comment":"두 장을 함께 봄"}
                """;
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.contents[0].parts").value(hasSize(3)))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(startsWith("당신은 영양 분석 도우미입니다.")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("위의 isFood 규칙 대신 아래 규칙을 따르고")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("다음 사진이 한 장이라도 섞여 있으면 isFood=false입니다")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("이런 사진에 보이는 음식은 items에 넣지 않습니다.")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(endsWith("한 번만 셉니다. 서로 다른 음식이면 각각 셉니다.\n")))
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.data").value("AQID"))
                // {4, 5, 6}을 Base64로 바꾼 값
                .andExpect(jsonPath("$.contents[0].parts[2].inline_data.data").value("BAUG"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        FoodAnalyzerResponse response = analyzer.analyze(List.of(jpeg , new byte[] {4 , 5 , 6}));

        server.verify();
        assertThat(response.result().items()).hasSize(1);
    }

    @Test
    void 사진이_한_장이면_지시문이_예전과_같다(){
        String result = """
                {"isFood":false,"items":[],"confidence":"LOW","comment":"음식 아님"}
                """;
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.contents[0].parts").value(hasSize(2)))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(startsWith("당신은 영양 분석 도우미입니다.")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(not(containsString("사진이 여러 장"))))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        analyzer.analyze(List.of(jpeg));

        server.verify();
    }

    @Test
    void 직접_적기도_사진이_여러_장이면_모두_보내고_isFood_규칙은_붙이지_않는다(){
        String result = """
                {"items":[{"isFood":true,"matchesPhoto":true,"kcalPer100g":120,"carbsPer100g":10,"proteinPer100g":5,"fatPer100g":6}]}
                """;
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.contents[0].parts").value(hasSize(3)))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(startsWith("사진이 여러 장입니다.")))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(not(containsString("메뉴판"))))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("사용자가 적은 음식:\n1. 마라샹궈\n")))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        analyzer.estimateTyped(List.of(jpeg , new byte[] {4 , 5 , 6}) , List.of("마라샹궈"));

        server.verify();
    }

    @Test
    void 키가_없으면_Gemini를_부르지_않고_실패한다(){
        // server.expect를 하나도 안 적었으므로, 요청을 보내면 가짜 서버가 에러를 낸다.
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer noCallServer = MockRestServiceServer.bindTo(builder).build();
        GeminiFoodAnalyzer noKey = new GeminiFoodAnalyzer(builder.build() , jsonMapper , "" , "test-model");

        assertThatThrownBy(() -> noKey.analyze(List.of(jpeg)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("NO_API_KEY");
        noCallServer.verify();
    }

    @Test
    void Gemini가_에러로_답하면_상태_코드를_이유로_실패한다(){
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("HTTP_429");
    }

    @Test
    void 시간이_초과되면_NETWORK로_실패한다(){
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("NETWORK");
    }

    // ---- AI가 안전 문제로 답을 막음 (JM-145) ----
    // 예전에는 모두 EMPTY_RESPONSE(쓰다 만 답은 BAD_RESPONSE)라서 분석 실패로 끝나고 사진이 그대로 보였다

    @Test
    void 보낸_사진과_지시문을_통째로_거부하면_BLOCKED로_실패한다(){
        // blockReason은 어떤 값이든 거부다 (SAFETY, OTHER, PROHIBITED_CONTENT 등)
        for(String blockReason : List.of("SAFETY" , "OTHER" , "PROHIBITED_CONTENT" , "IMAGE_SAFETY")){
            server.reset();
            String blocked = """
                    {"promptFeedback":{"blockReason":"%s"},"usageMetadata":{"promptTokenCount":1290}}
                    """.formatted(blockReason);
            server.expect(requestTo(URL)).andRespond(withSuccess(blocked , MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                    .as(blockReason)
                    .isInstanceOf(FoodAnalysisException.class)
                    .hasMessage("BLOCKED");
        }
    }

    @Test
    void 답을_쓰다가_안전_문제로_멈추면_BLOCKED로_실패한다(){
        for(String finishReason : List.of("SAFETY" , "PROHIBITED_CONTENT" , "BLOCKLIST" , "SPII" , "ESCALATION" , "IMAGE_SAFETY" , "IMAGE_PROHIBITED_CONTENT")){
            server.reset();
            String stopped = """
                    {"candidates":[{"finishReason":"%s","index":0}]}
                    """.formatted(finishReason);
            server.expect(requestTo(URL)).andRespond(withSuccess(stopped , MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                    .as(finishReason)
                    .isInstanceOf(FoodAnalysisException.class)
                    .hasMessage("BLOCKED");
        }
    }

    @Test
    void 쓰다_만_답이_와도_안전_문제로_멈췄으면_BAD_RESPONSE가_아니라_BLOCKED로_실패한다(){
        String cut = """
                {"candidates":[{"content":{"parts":[{"text":"{\\"isFood\\":tr"}]},"finishReason":"SAFETY","index":0}]}
                """;
        server.expect(requestTo(URL)).andRespond(withSuccess(cut , MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("BLOCKED");
    }

    @Test
    void 후보_분석도_안전_문제로_막히면_BLOCKED로_실패한다(){
        String blocked = """
                {"promptFeedback":{"blockReason":"SAFETY"}}
                """;
        server.expect(requestTo(URL)).andRespond(withSuccess(blocked , MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> analyzer.analyzeCandidates(List.of(jpeg , jpeg , jpeg)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("BLOCKED");
    }

    @Test
    void 안전과_관계없이_글이_없으면_예전처럼_EMPTY_RESPONSE로_실패한다(){
        // 출력 상한(MAX_TOKENS), 옮겨 쓴 글(RECITATION), 쓰지 않는 말(LANGUAGE), 까닭을 모르는 멈춤(OTHER)은 사진 탓이 아니다
        for(String finishReason : List.of("MAX_TOKENS" , "RECITATION" , "LANGUAGE" , "OTHER" , "")){
            server.reset();
            String empty = finishReason.isEmpty() ? "{}" : """
                    {"candidates":[{"finishReason":"%s","index":0}]}
                    """.formatted(finishReason);
            server.expect(requestTo(URL)).andRespond(withSuccess(empty , MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                    .as(finishReason)
                    .isInstanceOf(FoodAnalysisException.class)
                    .hasMessage("EMPTY_RESPONSE");
        }
    }

    @Test
    void 글자가_JSON이_아니면_BAD_RESPONSE로_실패한다(){
        server.expect(requestTo(URL))
                .andRespond(withSuccess(geminiResponse("김치찌개는 약 320kcal입니다") , MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("BAD_RESPONSE");
    }

    // Gemini 응답의 바깥 껍데기로 text를 감싼다.
    private String geminiResponse(String text){
        return jsonMapper.writeValueAsString(Map.of(
                "candidates" , List.of(Map.of("content" , Map.of("parts" , List.of(Map.of("text" , text))))) ,
                "usageMetadata" , Map.of("promptTokenCount" , 1300 , "candidatesTokenCount" , 100)));
    }

    // 후보 분석 (JM-74): 응답 형식에 후보 칸을 넣어 보내고, 음식마다 후보 여러 개를 읽는다
    @Test
    void 후보_분석은_후보용_형식을_보내고_음식마다_후보를_읽는다(){
        String result = """
                {"isFood":true,
                 "items":[{"amountG":400,"candidates":[
                   {"name":"김치찌개","kcalPer100g":55,"carbsPer100g":3,"proteinPer100g":4.5,"fatPer100g":2.5},
                   {"name":"부대찌개","kcalPer100g":85,"carbsPer100g":5,"proteinPer100g":5,"fatPer100g":5}]}],
                 "confidence":"MEDIUM","comment":"1인분 기준"}
                """;
        server.expect(requestTo(URL))
                .andExpect(header("x-goog-api-key" , "test-key"))
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.data").value("AQID"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.items.items.properties.candidates.type").value("ARRAY"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.items.items.properties.candidates.items.required[1]").value("kcalPer100g"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        FoodCandidatesResponse response = analyzer.analyzeCandidates(List.of(jpeg));

        server.verify();
        assertThat(response.result().isFood()).isTrue();
        assertThat(response.result().items().get(0).amountG()).isEqualTo(400);
        assertThat(response.result().items().get(0).candidates()).hasSize(2);
        assertThat(response.result().items().get(0).candidates().get(1).name()).isEqualTo("부대찌개");
        assertThat(response.result().items().get(0).candidates().get(1).kcalPer100g()).isEqualTo(85);
        // 첫 번째 후보로 만든 "AI의 첫 답": 100g당 55kcal × 400g = 220kcal
        assertThat(response.result().firstAnswer().items().get(0).kcal()).isEqualTo(220);
        assertThat(response.model()).isEqualTo("test-model");
    }

    // 직접 적은 음식 (JM-74): 지시문 뒤에 적은 이름을 번호를 붙여 보내고, 이름마다 참, 거짓과 100g당 값을 읽는다
    @Test
    void 직접_적은_음식은_이름을_지시문_뒤에_붙여_보내고_이름마다_답을_읽는다(){
        String result = """
                {"items":[
                  {"isFood":true,"matchesPhoto":true,"kcalPer100g":150,"carbsPer100g":8,"proteinPer100g":9,"fatPer100g":9},
                  {"isFood":false,"matchesPhoto":false,"kcalPer100g":0,"carbsPer100g":0,"proteinPer100g":0,"fatPer100g":0}]}
                """;
        server.expect(requestTo(URL))
                .andExpect(header("x-goog-api-key" , "test-key"))
                // 적은 이름이 번호와 함께, 적은 순서대로 한 줄에 하나씩 들어간다
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("사용자가 적은 음식:\n1. 마라샹궈\n2. 자동차\n")))
                // 사진도 함께 보낸다
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.data").value("AQID"))
                // 답은 참, 거짓과 숫자로만 받는다 (글자 칸이 없다)
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.items.items.properties.matchesPhoto.type").value("BOOLEAN"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.items.items.required[0]").value("isFood"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        TypedEstimatesResponse response = analyzer.estimateTyped(List.of(jpeg) , List.of("마라샹궈" , "자동차"));

        server.verify();
        assertThat(response.result().items()).hasSize(2);
        assertThat(response.result().items().get(0).isFood()).isTrue();
        assertThat(response.result().items().get(0).matchesPhoto()).isTrue();
        assertThat(response.result().items().get(0).kcalPer100g()).isEqualTo(150);
        assertThat(response.result().items().get(1).isFood()).isFalse();
        assertThat(response.model()).isEqualTo("test-model");
        assertThat(response.inputTokens()).isEqualTo(1300);
        assertThat(response.outputTokens()).isEqualTo(100);
    }

    // ---- 태그 (JM-83) ----

    // 두 분석의 응답 형식에 태그 칸이 들고, 값 목록은 FoodTag에서 온다. 답의 태그를 읽는다
    @Test
    void 분석의_응답_형식에_태그가_들고_답의_태그를_읽는다(){
        String result = """
                {"isFood":true,
                 "items":[{"name":"쌀국수","amountG":600,"kcal":450,"carbsG":70,"proteinG":25,"fatG":8}],
                 "confidence":"HIGH","comment":"1인분 기준",
                 "tags":{"kind":"MEAL","cuisine":"ASIAN","staples":["NOODLE"],"ingredients":["MEAT"],"spicy":false,"temperature":"HOT"}}
                """;
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("ASIAN(한식, 중식, 일식을 뺀 아시아")))
                .andExpect(jsonPath("$.generationConfig.responseSchema.required[4]").value("tags"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.tags.properties.kind.enum[0]").value("MEAL"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.tags.properties.cuisine.enum[5]").value("OTHER"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.tags.properties.staples.items.enum[3]").value("RICE_CAKE"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.tags.properties.spicy.type").value("BOOLEAN"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.tags.properties.temperature.enum[2]").value("NEUTRAL"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        FoodAnalyzerResponse response = analyzer.analyze(List.of(jpeg));

        server.verify();
        assertThat(response.result().tags().toTags()).containsExactly(
                FoodTag.MEAL , FoodTag.ASIAN , FoodTag.NOODLE , FoodTag.MEAT , FoodTag.NOT_SPICY , FoodTag.HOT);
    }

    @Test
    void 후보_분석도_태그를_읽고_AI의_첫_답에_넘긴다(){
        String result = """
                {"isFood":true,
                 "items":[{"amountG":400,"candidates":[{"name":"김치찌개","kcalPer100g":55,"carbsPer100g":3,"proteinPer100g":4.5,"fatPer100g":2.5}]}],
                 "confidence":"MEDIUM","comment":"1인분 기준",
                 "tags":{"kind":"MEAL","cuisine":"KOREAN","staples":["RICE"],"ingredients":["MEAT"],"spicy":true,"temperature":"HOT"}}
                """;
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.tags.properties.ingredients.items.enum[1]").value("SEAFOOD"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        FoodCandidatesResponse response = analyzer.analyzeCandidates(List.of(jpeg));

        assertThat(response.result().tags().kind()).isEqualTo("MEAL");
        assertThat(response.result().firstAnswer().tags().toTags()).contains(FoodTag.KOREAN , FoodTag.SPICY);
    }

    // 지난 글 채우기: 태그만 묻고(응답 형식이 태그 하나), 사진을 함께 보낸다
    @Test
    void 태그만_물을_때는_태그_형식을_보내고_태그를_읽는다(){
        String result = """
                {"kind":"DRINK","cuisine":"WESTERN","staples":[],"ingredients":[],"spicy":false,"temperature":"COLD"}
                """;
        server.expect(requestTo(URL))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(containsString("분류 도우미")))
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.data").value("AQID"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.kind.enum[2]").value("DRINK"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.required[0]").value("kind"))
                .andRespond(withSuccess(geminiResponse(result) , MediaType.APPLICATION_JSON));

        FoodTagsResponse response = analyzer.classify(jpeg);

        server.verify();
        assertThat(response.tags().toTags()).containsExactly(FoodTag.DRINK , FoodTag.WESTERN , FoodTag.NOT_SPICY , FoodTag.COLD);
        assertThat(response.model()).isEqualTo("test-model");
        assertThat(response.inputTokens()).isEqualTo(1300);
        assertThat(response.outputTokens()).isEqualTo(100);
    }

    @Test
    void 직접_적은_음식을_물을_때_Gemini가_에러로_답하면_상태_코드를_이유로_실패한다(){
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        // FoodAnalysisService는 이 이유(HTTP_로 시작)를 보고 "답을 받지 못했다"고 판단해 직접 적기 한 번을 돌려준다
        assertThatThrownBy(() -> analyzer.estimateTyped(List.of(jpeg) , List.of("마라샹궈")))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("HTTP_503");
    }

    // ---- 사진을 보내는 중에 연결이 끊김 (JM-148) ----
    // 예전에는 HttpMessageNotWritableException이 catch를 지나쳐 나가, 분석이 뜻밖의 오류(UNEXPECTED)가 되고 에러 메일이 갔다

    @Test
    void 사진을_보내는_중에_연결이_끊기면_NETWORK로_실패한다(){
        GeminiFoodAnalyzer cutAnalyzer = new GeminiFoodAnalyzer(cutWhileSending() , jsonMapper , "test-key" , "test-model");

        assertThatThrownBy(() -> cutAnalyzer.analyze(List.of(BIG_PHOTO)))
                .isInstanceOf(FoodAnalysisException.class)
                .hasMessage("NETWORK");
    }

    @Test
    void JSON을_쓰지_못한_까닭이_끊김이_아니면_그대로_던져_에러_메일이_가게_둔다(){
        HttpMessageNotWritableException notCut = new HttpMessageNotWritableException("Could not write JSON");
        server.expect(requestTo(URL)).andRespond(request -> {
            throw notCut;
        });

        assertThatThrownBy(() -> analyzer.analyze(List.of(jpeg))).isSameAs(notCut);
    }

    // 사진을 보내는 중에 연결이 끊기는 RestClient (JM-148). 요청 본문을 쓰면 IOException이 난다
    // 운영의 HttpURLConnection이 끊긴 연결에 쓸 때 내는 것과 같은 말을 쓴다.
    // 본문이 Jackson의 버퍼(8,000바이트)보다 커야 운영과 같은 사슬(DatabindException ← IOException)이 된다. 그래서 사진은 BIG_PHOTO
    private static RestClient cutWhileSending(){
        ClientHttpRequestFactory factory = (uri , method) -> new MockClientHttpRequest(method , uri) {
            @Override
            public OutputStream getBody(){
                return new OutputStream() {
                    @Override
                    public void write(int b) throws IOException{
                        throw new IOException("Error writing request body to server");
                    }
                };
            }
        };
        return RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta").requestFactory(factory).build();
    }
}
