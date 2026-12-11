package backend.body.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import backend.analysis.service.FoodAnalysisService;
import backend.body.model.dto.SheetAnswer;
import backend.body.model.dto.SheetReadResponse;
import backend.body.model.entity.BodySheetRead;
import backend.body.model.repository.BodySheetReadRepository;
import tools.jackson.databind.json.JsonMapper;

// 결과지 읽기(JM-119)의 자리와 상한, 읽기 기록을 가짜 객체로 확인하는 테스트 (PR 전 검토에서 더한 것). 화면과 DB까지는 BodySheetPagesTest가 본다
class BodySheetServiceTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01};
    private static final int SHEET_LIMIT = 30;

    private final BodySheetReader reader = mock(BodySheetReader.class);
    private final BodySheetReadRepository repository = mock(BodySheetReadRepository.class);
    private final FoodAnalysisService foodAnalysisService = mock(FoodAnalysisService.class);
    private final BodySheetService service = new BodySheetService(reader , repository , foodAnalysisService , JsonMapper.builder().build());

    @BeforeEach
    void setUp(){
        ReflectionTestUtils.setField(service , "dailyLimit" , SHEET_LIMIT);
        when(reader.model()).thenReturn("test-model");
    }

    @Test
    void 한꺼번에_셋까지_읽고_넷째는_사진을_꺼내지_않고_돌려보낸다() throws Exception{
        CountDownLatch entered = new CountDownLatch(BodySheetService.MAX_READING);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown();
            release.await(5 , TimeUnit.SECONDS);
            return new SheetReadResponse(notSheet() , "test-model" , 2000 , 50);
        }).when(reader).read(any());

        ExecutorService pool = Executors.newFixedThreadPool(BodySheetService.MAX_READING);
        try{
            List<Future<BodySheetService.Outcome>> running = new ArrayList<>();
            for(int i = 0; i < BodySheetService.MAX_READING; i++){
                running.add(pool.submit(() -> service.read(1L , () -> JPEG)));
            }
            assertThat(entered.await(5 , TimeUnit.SECONDS)).isTrue();

            // 넷째: 자리가 없으면 사진의 바이트도 꺼내지 않는다
            AtomicInteger opened = new AtomicInteger();
            BodySheetService.Outcome fourth = service.read(2L , () -> {
                opened.incrementAndGet();
                return JPEG;
            });
            assertThat(fourth.result()).isEqualTo(BodySheetService.ReadResult.BUSY);
            assertThat(opened).hasValue(0);

            release.countDown();
            for(Future<BodySheetService.Outcome> outcome : running){
                assertThat(outcome.get(5 , TimeUnit.SECONDS).result()).isEqualTo(BodySheetService.ReadResult.NOT_SHEET);
            }
        }finally{
            pool.shutdownNow();
        }
        // 끝난 읽기는 자리를 돌려준다
        assertThat(service.read(2L , () -> JPEG).result()).isEqualTo(BodySheetService.ReadResult.NOT_SHEET);
    }

    @Test
    void 결과지_읽기만의_하루_상한에_닿으면_사진을_꺼내지_않고_AI도_부르지_않는다(){
        when(repository.countByCalledAtGreaterThanEqual(any())).thenReturn((long) SHEET_LIMIT);
        AtomicInteger opened = new AtomicInteger();

        BodySheetService.Outcome outcome = service.read(1L , () -> {
            opened.incrementAndGet();
            return JPEG;
        });

        assertThat(outcome.result()).isEqualTo(BodySheetService.ReadResult.LIMIT);
        assertThat(opened).hasValue(0);
        verify(reader , never()).read(any());
    }

    @Test
    void 답을_쓸_수_없어도_쓴_토큰을_읽기_기록에_남긴다(){
        doThrow(new BodySheetReadException("BAD_RESPONSE" , 2089 , 2048)).when(reader).read(any());

        assertThat(service.read(1L , () -> JPEG).result()).isEqualTo(BodySheetService.ReadResult.FAILED);

        BodySheetRead saved = savedRead();
        assertThat(saved.getResult()).isEqualTo(BodySheetRead.Result.FAILED);
        assertThat(saved.getErrorReason()).isEqualTo("BAD_RESPONSE");
        assertThat(saved.getPromptTokens()).isEqualTo(2089);
        assertThat(saved.getOutputTokens()).isEqualTo(2048);
    }

    @Test
    void 답을_받은_뒤_뜻밖의_오류가_나도_AI를_부른_것은_기록한다(){
        // 답이 비어 있는 응답 (읽는 쪽이 막지만, 막지 못한 오류도 상한에 세는지 본다)
        doReturn(new SheetReadResponse(null , "test-model" , 2089 , 700)).when(reader).read(any());

        assertThat(service.read(1L , () -> JPEG).result()).isEqualTo(BodySheetService.ReadResult.FAILED);

        BodySheetRead saved = savedRead();
        assertThat(saved.getErrorReason()).isEqualTo("UNEXPECTED");
        assertThat(saved.getOutputTokens()).isEqualTo(700);
    }

    @Test
    void 회원의_읽은_값은_지우면_더_꺼낼_수_없다(){
        doReturn(new SheetReadResponse(sheet() , "test-model" , 2089 , 700)).when(reader).read(any());
        String mine = service.read(1L , () -> JPEG).token();
        String other = service.read(2L , () -> JPEG).token();
        assertThat(service.pending(1L , mine)).isPresent();

        service.forget(1L);

        assertThat(service.pending(1L , mine)).isEmpty();
        assertThat(service.pending(2L , other)).isPresent();
    }

    private BodySheetRead savedRead(){
        ArgumentCaptor<BodySheetRead> captor = ArgumentCaptor.forClass(BodySheetRead.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private static SheetAnswer notSheet(){
        return new SheetAnswer(false , null , null , null , null , null , null , null , null , null , null , null , null , null , null , null , null , null ,
                null , List.of());
    }

    // 체중만 읽은 결과지 (값은 지어낸 것이다)
    private static SheetAnswer sheet(){
        return new SheetAnswer(true , "[InBody270S]" , "2026.11.19. 20:50" , null , new BigDecimal("68.0") , null , null , null , null , null , null , null ,
                null , null , null , null , null , null , null , List.of());
    }
}
