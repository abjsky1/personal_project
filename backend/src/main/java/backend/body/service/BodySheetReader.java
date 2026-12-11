package backend.body.service;

import backend.body.model.dto.SheetReadResponse;

// 체성분 결과지 사진을 읽는 AI (JM-119). 진짜는 GeminiBodySheetReader, 테스트는 가짜(@MockitoBean)를 넣는다
public interface BodySheetReader {

    // 회원번호를 가린 결과지 사진(JPEG)을 읽는다.
    // 실패하면 FoodAnalysisException (이유는 음식 분석과 같은 말: NO_API_KEY, NETWORK, HTTP_429, EMPTY_RESPONSE, BAD_RESPONSE)
    SheetReadResponse read(byte[] jpeg);

    // 읽는 모델 이름 (실패한 읽기도 기록에 남길 때 쓴다)
    String model();
}
