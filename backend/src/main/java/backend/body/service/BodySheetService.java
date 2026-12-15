package backend.body.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import backend.analysis.service.FoodAnalysisException;
import backend.analysis.service.FoodAnalysisService;
import backend.body.model.dto.BodyCompForm;
import backend.body.model.dto.SheetAnswer;
import backend.body.model.dto.SheetReadResponse;
import backend.body.model.entity.BodySheetRead;
import backend.body.model.repository.BodySheetReadRepository;
import backend.body.model.vo.SheetValues;
import backend.member.service.MemberTokens;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

// 결과지 사진 읽기 (JM-119, 기획서 20.10의 8, 20.11, 영양 기준 자료 6.3)
// 화면이 회원번호를 가린 사진을 보내면 AI가 읽고, 읽은 값은 확인 화면에서 쓰는 동안만 서버 메모리에 둔다 (DB에는 회원이 저장할 때만 들어간다)
// AI를 부른 것은 읽기 기록(body_sheet_reads)에 남겨 하루 분석 상한에 함께 센다. 로그에는 결과와 칸 수만 남기고 값은 남기지 않는다
@Slf4j
@Service
@RequiredArgsConstructor
public class BodySheetService {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    // 읽은 값을 서버 메모리에 두는 시간과 개수. 배포로 서버가 바뀌거나 시간이 지나면 사라진다
    // 그때 확인 화면은 사진을 다시 고르게 하고, 이미 연 확인 화면의 저장은 칸만 저장한다 (AI가 처음 읽은 값과 지난 측정은 빠진다)
    static final Duration KEEP = Duration.ofMinutes(60);
    static final int MAX_KEPT = 300;
    // 받는 사진의 크기 상한. 화면이 긴 변 2048 px의 JPEG로 줄여 보내서 보통 0.5 MB 안팎이다
    public static final int MAX_PHOTO_BYTES = 4 * 1024 * 1024;
    // 한꺼번에 읽는 수 (서버 전체). 읽는 동안(3 ~ 6초, 길면 30초) 사진과 AI 요청이 메모리에 함께 올라가고,
    // 하루 상한은 읽기가 끝나야 세므로 동시에 들어온 읽기는 상한을 넘겨 버린다. 셋으로 묶으면 넘는 것도 셋까지다 (PR 전 검토)
    static final int MAX_READING = 3;

    // READ: 읽음 (token으로 확인 화면을 연다) / NOT_SHEET: AI가 결과지가 아니라고 답함 / LIMIT: 오늘 AI 상한에 닿음
    // FAILED: AI의 답을 받지 못함 / BAD_PHOTO: JPEG가 아니거나 너무 큼 / BUSY: 다른 읽기가 MAX_READING개 돌고 있음
    public enum ReadResult {
        READ,
        NOT_SHEET,
        LIMIT,
        FAILED,
        BAD_PHOTO,
        BUSY
    }

    public record Outcome(ReadResult result , String token) {
    }

    // 받은 사진의 바이트. 자리를 얻은 뒤에야 꺼낸다 (기다리는 요청마다 사진을 메모리에 올리지 않게)
    @FunctionalInterface
    public interface Photo {
        byte[] bytes() throws IOException;
    }

    // 읽은 결과지 하나. aiRead: 확인 화면에 처음 채우는 칸의 글자 (저장할 때 AI가 처음 읽은 값으로 남긴다)
    // heightCm: 결과지의 신장 (맞춰 보기 4번) / history: 신체변화의 줄 (지금 측정의 줄도 들어 있다. 넣을 때 그날은 건너뛴다)
    public record Pending(String token , Long memberId , Map<String,String> aiRead , BigDecimal heightCm , List<SheetValues.HistoryLine> history ,
            Instant readAt) {
    }

    private final BodySheetReader bodySheetReader;
    private final BodySheetReadRepository bodySheetReadRepository;
    private final FoodAnalysisService foodAnalysisService;
    private final JsonMapper jsonMapper;

    // 읽은 값 (열쇠는 확인 화면 주소의 무작위 값). 회원 번호가 같아야 꺼낸다
    private final Map<String,Pending> pendings = new ConcurrentHashMap<>();
    // 지금 읽고 있는 자리 (MAX_READING개)
    private final Semaphore reading = new Semaphore(MAX_READING);

    // 결과지 읽기만의 하루 상한 (서버 전체, 회원별이 아니다). 읽기도 음식 분석과 같은 하루 상한(app.analysis.daily-limit)에 세는데,
    // 읽기만으로 그 상한을 다 쓰면 그날 올라온 음식 사진은 분석되지 않고 끝나서(LIMIT_EXCEEDED는 다시 하지 않는다) 음식 분석의 몫을 남겨 둔다 (PR 전 검토)
    @Value("${app.body-sheet.daily-limit}")
    private int dailyLimit;

    // 사진을 읽는다. 사진은 DB에도 사진 폴더에도 두지 않는다 (받는 동안 Tomcat이 쓴 임시 파일은 요청이 끝나면 지워진다)
    public Outcome read(Long memberId , Photo photo){
        if(!reading.tryAcquire()){
            log.info("Body sheet read skipped: memberId={}, reason=BUSY" , memberId);
            return new Outcome(ReadResult.BUSY , null);
        }
        try{
            return readHeld(memberId , photo);
        }finally{
            reading.release();
        }
    }

    private Outcome readHeld(Long memberId , Photo photo){
        if(foodAnalysisService.isDailyLimitReached() || countToday() >= dailyLimit){
            log.info("Body sheet read skipped: memberId={}, reason=DAILY_LIMIT" , memberId);
            return new Outcome(ReadResult.LIMIT , null);
        }
        byte[] jpeg;
        try{
            jpeg = photo.bytes();
        }catch(IOException e){
            return new Outcome(ReadResult.BAD_PHOTO , null);
        }
        if(!isJpeg(jpeg)){
            return new Outcome(ReadResult.BAD_PHOTO , null);
        }
        long startedAt = System.currentTimeMillis();
        SheetReadResponse response;
        try{
            response = bodySheetReader.read(jpeg);
        }catch(FoodAnalysisException e){
            int took = (int) (System.currentTimeMillis() - startedAt);
            // 키가 없으면 AI를 부르지 않았으니 상한에 세지 않는다. 답은 왔는데 쓸 수 없으면 그 토큰도 남긴다
            if(!"NO_API_KEY".equals(e.getMessage())){
                Integer promptTokens = null;
                Integer outputTokens = null;
                if(e instanceof BodySheetReadException){
                    BodySheetReadException used = (BodySheetReadException) e;
                    promptTokens = used.getPromptTokens();
                    outputTokens = used.getOutputTokens();
                }
                bodySheetReadRepository.save(new BodySheetRead(Instant.now() , bodySheetReader.model() , BodySheetRead.Result.FAILED , e.getMessage() ,
                        promptTokens , outputTokens , took , null , null));
            }
            log.warn("Body sheet read failed: memberId={}, reason={}, tookMs={}" , memberId , e.getMessage() , took);
            return new Outcome(ReadResult.FAILED , null);
        }
        int took = (int) (System.currentTimeMillis() - startedAt);
        try{
            return keepAnswer(memberId , response , took);
        }catch(RuntimeException e){
            // 답을 받은 뒤 뜻밖의 오류가 나도 AI를 부른 것은 기록해서 상한에 센다
            bodySheetReadRepository.save(new BodySheetRead(Instant.now() , response.model() , BodySheetRead.Result.FAILED , "UNEXPECTED" ,
                    response.promptTokens() , response.outputTokens() , took , null , null));
            log.error("Body sheet read failed after answer: memberId={}, tookMs={}" , memberId , took , e);
            return new Outcome(ReadResult.FAILED , null);
        }
    }

    private Outcome keepAnswer(Long memberId , SheetReadResponse response , int took){
        SheetAnswer answer = response.answer();
        if(!answer.isSheet()){
            bodySheetReadRepository.save(new BodySheetRead(Instant.now() , response.model() , BodySheetRead.Result.NOT_SHEET , null ,
                    response.promptTokens() , response.outputTokens() , took , 0 , 0));
            log.info("Body sheet read: memberId={}, result=NOT_SHEET, tookMs={}" , memberId , took);
            return new Outcome(ReadResult.NOT_SHEET , null);
        }
        Map<String,String> aiRead = SheetValues.filled(SheetValues.formOf(answer));
        List<SheetValues.HistoryLine> history = SheetValues.historyOf(answer , LocalDateTime.now(KOREA));
        bodySheetReadRepository.save(new BodySheetRead(Instant.now() , response.model() , BodySheetRead.Result.READ , null , response.promptTokens() ,
                response.outputTokens() , took , aiRead.size() , history.size()));
        String token = MemberTokens.newToken();
        keep(new Pending(token , memberId , aiRead , heightOf(answer) , history , Instant.now()));
        log.info("Body sheet read: memberId={}, result=READ, fields={}, history={}, tookMs={}" , memberId , aiRead.size() , history.size() , took);
        return new Outcome(ReadResult.READ , token);
    }

    // 오늘(한국 시간) 결과지 읽기에 AI를 부른 수
    private long countToday(){
        return bodySheetReadRepository.countByCalledAtGreaterThanEqual(LocalDate.now(KOREA).atStartOfDay(KOREA).toInstant());
    }

    // 확인 화면과 저장이 읽은 값을 꺼낸다. 다른 회원의 것이거나 시간이 지났으면 빈 값
    public Optional<Pending> pending(Long memberId , String token){
        if(!MemberTokens.isToken(token)){
            return Optional.empty();
        }
        sweep();
        Pending pending = pendings.get(token);
        if(pending == null || !pending.memberId().equals(memberId)){
            return Optional.empty();
        }
        return Optional.of(pending);
    }

    // 시간이 지난 읽은 값을 지운다. 확인 화면을 열거나 새로 읽을 때도 지우고, 아무도 쓰지 않는 동안에도 5분마다 지운다
    // (건강에 관한 값이라 60분을 넘겨 메모리에 남지 않게. 많아야 MAX_KEPT개라 한 번에 다 본다)
    @Scheduled(initialDelayString = "PT5M" , fixedDelayString = "PT5M")
    public void sweep(){
        Instant now = Instant.now();
        pendings.values().removeIf(old -> expired(old , now));
    }

    // 이 회원의 읽은 값을 모두 지운다 (체성분 모두 지우기, 탈퇴)
    public void forget(Long memberId){
        pendings.values().removeIf(pending -> pending.memberId().equals(memberId));
    }

    // 확인 화면에 처음 채울 칸 (읽은 값으로 새로 만든다. 화면이 칸을 바꿔도 읽은 값은 그대로다)
    public static BodyCompForm formOf(Pending pending){
        BodyCompForm form = new BodyCompForm();
        BeanWrapper wrapper = new BeanWrapperImpl(form);
        pending.aiRead().forEach(wrapper::setPropertyValue);
        return form;
    }

    // AI가 처음 읽은 값 (측정에 함께 저장하는 JSON)
    public String aiReadJson(Pending pending){
        return jsonMapper.writeValueAsString(pending.aiRead());
    }

    // 저장이 끝난 읽기: 회원이 고친 칸을 로그에 남기고(읽기 정확도, 칸 이름만) 읽은 값을 버린다
    public void finish(Long memberId , Pending pending , BodyCompForm saved , int imported){
        List<String> fixed = SheetValues.fixedFields(pending.aiRead() , saved);
        pendings.remove(pending.token());
        log.info("Body sheet saved: memberId={}, read={}, fixed={}, fixedFields={}, historyImported={}" , memberId , pending.aiRead().size() , fixed.size() ,
                fixed , imported);
    }

    private void keep(Pending pending){
        sweep();
        // 너무 많으면 가장 오래된 것부터 버린다 (메모리를 지키려고. 보통은 몇 개뿐이다)
        while(pendings.size() >= MAX_KEPT){
            pendings.values().stream().min(Comparator.comparing(Pending::readAt)).ifPresent(oldest -> pendings.remove(oldest.token()));
        }
        pendings.put(pending.token() , pending);
    }

    private static boolean expired(Pending pending , Instant now){
        return pending.readAt().plus(KEEP).isBefore(now);
    }

    // 결과지의 신장 (100 ~ 230 cm만. 맞춰 보기 4번에만 쓰고 몸 정보에 옮기지 않는다)
    private static BigDecimal heightOf(SheetAnswer answer){
        BigDecimal height = answer.heightCm();
        if(height == null || height.compareTo(BigDecimal.valueOf(100)) < 0 || height.compareTo(BigDecimal.valueOf(230)) > 0){
            return null;
        }
        return height;
    }

    // JPEG의 첫 세 바이트(FF D8 FF)와 크기
    private static boolean isJpeg(byte[] bytes){
        return bytes != null && bytes.length >= 3 && bytes.length <= MAX_PHOTO_BYTES && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
    }
}
