package backend.analysis.service;

// AI 분석 실패. 메시지는 DB의 error_message에 그대로 저장되는 짧은 이유다. (예: HTTP_429, EMPTY_RESPONSE)
public class FoodAnalysisException extends RuntimeException {

    // AI가 안전 문제로 답을 막았다는 이유 (JM-145). 아래 isBlocked
    public static final String BLOCKED = "BLOCKED";

    public FoodAnalysisException(String reason){
        super(reason);
    }

    // AI에게서 답을 받지 못한 실패인지 (GeminiFoodAnalyzer와 태그 채우기가 붙이는 이유로 가린다):
    // 키가 없어 부르지 못함, 연결 실패나 시간 초과(NETWORK), AI 서버가 오류로 답함(HTTP_429, HTTP_503 등),
    // 사진 저장소(S3)가 잠깐 안 됨(IMAGE_LOAD, JM-83). 잠시 뒤 다시 하면 될 수 있는 실패라서, 횟수를 쓰지 않은 것으로 돌려준다
    // (직접 적기는 글의 한 번만 돌려주고, 하루 분석 횟수에는 센다. 시간 초과는 AI에 닿은 뒤일 수 있어서, JM-150)
    public boolean isNoAnswer(){
        String reason = getMessage();
        return "NO_API_KEY".equals(reason) || "NETWORK".equals(reason) || "IMAGE_LOAD".equals(reason)
                || (reason != null && reason.startsWith("HTTP_"));
    }

    // AI가 안전 문제로 답을 막은 실패인지 (JM-145, GeminiFoodAnalyzer가 BLOCKED를 붙인다).
    // 글을 올릴 때의 분석은 이것을 실패로 두지 않고 사진을 가린다 (FoodAnalysisService). 실패로 두면 막힌 사진이 그대로 보인다
    public boolean isBlocked(){
        return BLOCKED.equals(getMessage());
    }
}
