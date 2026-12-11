package backend.body.service;

import backend.analysis.service.FoodAnalysisException;
import lombok.Getter;

// 결과지 읽기에서 AI가 답은 했지만 쓸 수 없던 실패 (JM-119): 답이 비었거나(EMPTY_RESPONSE) 모양이 틀렸다(BAD_RESPONSE, 출력 상한에 걸려 잘린 답도)
// 답을 받았으니 토큰은 쓰였다. 읽기 기록(body_sheet_reads)에 함께 남겨 비용을 놓치지 않는다
@Getter
public class BodySheetReadException extends FoodAnalysisException {

    private final int promptTokens;
    private final int outputTokens;

    public BodySheetReadException(String reason , int promptTokens , int outputTokens){
        super(reason);
        this.promptTokens = promptTokens;
        this.outputTokens = outputTokens;
    }
}
