package backend.body.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

import backend.analysis.service.FoodAnalysisException;
import backend.body.model.dto.SheetAnswer;
import backend.body.model.dto.SheetReadResponse;
import tools.jackson.databind.json.JsonMapper;

// 결과지 사진 읽기(JM-119)가 Gemini로 보내는 요청과 답의 처리. 실제 Gemini는 부르지 않는다
// MockRestServiceServer: 진짜 서버 대신 정해 둔 응답을 돌려주는 가짜 서버
class GeminiBodySheetReaderTest {

    private static final String URL = "https://generativelanguage.googleapis.com/v1beta/models/test-model:generateContent";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final byte[] jpeg = {1, 2, 3};
    // 보내다 끊기는 시험의 사진 (cutWhileSending의 주석)
    private static final byte[] BIG_PHOTO = new byte[10_000];

    private MockRestServiceServer server;
    private GeminiBodySheetReader reader;

    @BeforeEach
    void setUp(){
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        server = MockRestServiceServer.bindTo(builder).build();
        reader = new GeminiBodySheetReader(builder.build() , jsonMapper , "test-key" , "test-model");
    }

    @Test
    void 지시문과_사진과_형식을_보내고_답을_읽는다(){
        String answer = """
                {"isSheet":true,"deviceModel":"[InBody270S]","measuredAt":"2026-11-19 20:50","heightCm":173.4,
                 "weightKg":68.0,"skeletalMuscleKg":30.8,"bodyFatKg":13.6,"bodyFatPct":20.0,"fatFreeMassKg":54.4,"bmrKcal":1545,
                 "visceralFatLevel":6,"waistCm":null,"waistHipRatio":0.88,"totalBodyWaterL":40.0,"proteinKg":10.8,"mineralKg":3.66,
                 "bmi":22.6,"inbodyScore":71,"phaseAngleDeg":6.9,
                 "history":[{"measuredAt":"2026-10-27 00:04","weightKg":68.5,"skeletalMuscleKg":30.5,"bodyFatPct":21.0}]}
                """;
        server.expect(requestTo(URL))
                // 키는 주소가 아니라 헤더로 간다
                .andExpect(header("x-goog-api-key" , "test-key"))
                .andExpect(jsonPath("$.contents[0].parts[0].text").value(GeminiBodySheetReader.PROMPT))
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.mime_type").value("image/jpeg"))
                // {1, 2, 3}을 Base64로 바꾼 값
                .andExpect(jsonPath("$.contents[0].parts[1].inline_data.data").value("AQID"))
                .andExpect(jsonPath("$.generationConfig.responseMimeType").value("application/json"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.required[0]").value("isSheet"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.isSheet.type").value("BOOLEAN"))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.weightKg.nullable").value(true))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.history.items.required[0]").value("measuredAt"))
                // 답의 길이 상한과 신체변화의 줄 수 상한 (2026-12-11 실제 Gemini가 받는 것을 확인했다)
                .andExpect(jsonPath("$.generationConfig.maxOutputTokens").value(2048))
                .andExpect(jsonPath("$.generationConfig.responseSchema.properties.history.maxItems").value(12))
                .andRespond(withSuccess(geminiResponse(answer) , MediaType.APPLICATION_JSON));

        SheetReadResponse response = reader.read(jpeg);

        server.verify();
        SheetAnswer read = response.answer();
        assertThat(read.isSheet()).isTrue();
        assertThat(read.deviceModel()).isEqualTo("[InBody270S]");
        assertThat(read.heightCm()).isEqualByComparingTo("173.4");
        assertThat(read.weightKg()).isEqualByComparingTo("68.0");
        assertThat(read.waistCm()).isNull();
        assertThat(read.mineralKg()).isEqualByComparingTo("3.66");
        assertThat(read.history()).hasSize(1);
        assertThat(read.history().get(0).measuredAt()).isEqualTo("2026-10-27 00:04");
        assertThat(read.history().get(0).bodyFatPct()).isEqualByComparingTo("21.0");
        assertThat(response.model()).isEqualTo("test-model");
        assertThat(response.promptTokens()).isEqualTo(2089);
        assertThat(response.outputTokens()).isEqualTo(723);
    }

    @Test
    void 결과지가_아니라는_답도_읽는다(){
        String answer = """
                {"isSheet":false,"deviceModel":null,"measuredAt":null,"heightCm":null,"weightKg":null,"skeletalMuscleKg":null,"bodyFatKg":null,
                 "bodyFatPct":null,"fatFreeMassKg":null,"bmrKcal":null,"visceralFatLevel":null,"waistCm":null,"waistHipRatio":null,
                 "totalBodyWaterL":null,"proteinKg":null,"mineralKg":null,"bmi":null,"inbodyScore":null,"phaseAngleDeg":null,"history":[]}
                """;
        server.expect(requestTo(URL)).andRespond(withSuccess(geminiResponse(answer) , MediaType.APPLICATION_JSON));

        SheetAnswer read = reader.read(jpeg).answer();

        assertThat(read.isSheet()).isFalse();
        assertThat(read.weightKg()).isNull();
        assertThat(read.history()).isEmpty();
    }

    @Test
    void 키가_없으면_Gemini를_부르지_않고_실패한다(){
        // server.expect를 하나도 안 적었으므로, 요청을 보내면 가짜 서버가 에러를 낸다
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer noCallServer = MockRestServiceServer.bindTo(builder).build();
        GeminiBodySheetReader noKey = new GeminiBodySheetReader(builder.build() , jsonMapper , "" , "test-model");

        assertThatThrownBy(() -> noKey.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("NO_API_KEY");
        noCallServer.verify();
    }

    @Test
    void Gemini가_에러로_답하거나_시간이_초과되면_까닭과_함께_실패한다(){
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("HTTP_503");

        server.reset();
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException("timeout")));
        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("NETWORK");
    }

    @Test
    void 답이_없거나_형식이_틀리면_실패한다(){
        // 안전 필터 등으로 답이 없는 정상 응답
        server.expect(requestTo(URL)).andRespond(withSuccess(jsonMapper.writeValueAsString(Map.of("candidates" , List.of())) , MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("EMPTY_RESPONSE");

        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess(geminiResponse("결과지가 아니에요") , MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("BAD_RESPONSE");

        // 답이 글자 "null"이면 읽은 것이 없다
        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess(geminiResponse("null") , MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("BAD_RESPONSE");

        // 몸통이 빈 200 응답
        server.reset();
        server.expect(requestTo(URL)).andRespond(withSuccess("" , MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOf(FoodAnalysisException.class).hasMessage("BAD_RESPONSE");
    }

    @Test
    void 답을_쓸_수_없어도_쓴_토큰은_알려준다(){
        // 출력 상한에 걸려 잘린 답 (finishReason=MAX_TOKENS). 생각 토큰도 출력에 더한다
        String cut = jsonMapper.writeValueAsString(Map.of(
                "candidates" , List.of(Map.of("content" , Map.of("parts" , List.of(Map.of("text" , "{\"isSheet\":true,\"history\":[{\"measu"))) ,
                        "finishReason" , "MAX_TOKENS")) ,
                "usageMetadata" , Map.of("promptTokenCount" , 2089 , "candidatesTokenCount" , 2048 , "thoughtsTokenCount" , 10)));
        server.expect(requestTo(URL)).andRespond(withSuccess(cut , MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> reader.read(jpeg)).isInstanceOfSatisfying(BodySheetReadException.class , e -> {
            assertThat(e.getMessage()).isEqualTo("BAD_RESPONSE");
            assertThat(e.getPromptTokens()).isEqualTo(2089);
            assertThat(e.getOutputTokens()).isEqualTo(2058);
        });
    }

    // 사진을 보내는 중에 연결이 끊김 (JM-148). 예전에는 예외가 BodySheetService를 지나쳐 500과 에러 메일이 됐다
    @Test
    void 사진을_보내는_중에_연결이_끊기면_NETWORK로_실패한다(){
        GeminiBodySheetReader cutReader = new GeminiBodySheetReader(cutWhileSending() , jsonMapper , "test-key" , "test-model");

        assertThatThrownBy(() -> cutReader.read(BIG_PHOTO)).isInstanceOf(FoodAnalysisException.class).hasMessage("NETWORK");
    }

    @Test
    void JSON을_쓰지_못한_까닭이_끊김이_아니면_그대로_던져_에러_메일이_가게_둔다(){
        HttpMessageNotWritableException notCut = new HttpMessageNotWritableException("Could not write JSON");
        server.expect(requestTo(URL)).andRespond(request -> {
            throw notCut;
        });

        assertThatThrownBy(() -> reader.read(jpeg)).isSameAs(notCut);
    }

    private String geminiResponse(String text){
        return jsonMapper.writeValueAsString(Map.of(
                "candidates" , List.of(Map.of("content" , Map.of("parts" , List.of(Map.of("text" , text))))) ,
                "usageMetadata" , Map.of("promptTokenCount" , 2089 , "candidatesTokenCount" , 723)));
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
