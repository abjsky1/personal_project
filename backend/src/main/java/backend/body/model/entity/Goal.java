package backend.body.model.entity;

// 몸 정보의 목표 하나 (JM-117, 영양 기준 자료 5절). 고르지 않으면 건강 유지로 본다
public enum Goal {
    MAINTAIN("건강 유지"),
    LOSE("감량"),
    MUSCLE("근육 늘리기");

    private final String label;

    Goal(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }

    public static Goal parse(String value){
        for(Goal goal : values()){
            if(goal.name().equals(value)){
                return goal;
            }
        }
        return null;
    }
}
