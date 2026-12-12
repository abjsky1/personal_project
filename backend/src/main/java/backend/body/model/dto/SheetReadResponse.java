package backend.body.model.dto;

// 결과지 읽기 한 번의 답과, 쓴 모델과 토큰 수 (JM-119). 토큰 수는 읽기 기록(body_sheet_reads)에 남겨 비용을 본다
public record SheetReadResponse(SheetAnswer answer , String model , int promptTokens , int outputTokens) {
}
