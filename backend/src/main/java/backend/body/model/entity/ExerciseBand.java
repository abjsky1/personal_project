package backend.body.model.entity;

// 활동 질문 하나: 빠르게 걷기 이상의 운동을 한 주에 얼마나 하는지 (JM-116, 영양 기준 자료 4절)
// 나누는 자리 150분과 300분은 한국인을 위한 신체활동 지침서(보건복지부 2023)의 성인 중강도 유산소 활동 주 150 ~ 300분
public enum ExerciseBand {
    NONE("거의 안 해요"),
    UNDER_150("주 150분 미만"),
    FROM_150_TO_300("주 150 ~ 300분"),
    OVER_300("주 300분 넘게");

    private final String label;

    ExerciseBand(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }

    public static ExerciseBand parse(String value){
        for(ExerciseBand band : values()){
            if(band.name().equals(value)){
                return band;
            }
        }
        return null;
    }
}
