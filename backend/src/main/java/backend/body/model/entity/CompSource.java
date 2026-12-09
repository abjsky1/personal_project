package backend.body.model.entity;

// 체성분 측정을 어떻게 넣었는지 (JM-118, 기획서 20.9)
// MANUAL: 직접 입력 / PHOTO: 결과지 사진을 AI가 읽고 회원이 확인 (JM-119) / HISTORY: 결과지의 신체변화에서 가져온 지난 측정 (JM-119)
public enum CompSource {
    MANUAL("직접 입력"),
    PHOTO("결과지 사진"),
    HISTORY("지난 측정");

    private final String label;

    CompSource(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }
}
