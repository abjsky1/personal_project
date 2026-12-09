package backend.body.model.entity;

// 성별 (JM-116, 몸 정보의 단계 1). 섭취기준의 표와 식이 남녀로 나뉜다 (영양 기준 자료 2절, 3절)
// label: 화면에 보이는 이름
public enum Sex {
    MALE("남자"),
    FEMALE("여자");

    private final String label;

    Sex(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }

    // 화면에서 온 글자. 모르는 값이면 null
    public static Sex parse(String value){
        for(Sex sex : values()){
            if(sex.name().equals(value)){
                return sex;
            }
        }
        return null;
    }
}
