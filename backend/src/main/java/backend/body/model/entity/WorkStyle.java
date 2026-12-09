package backend.body.model.entity;

// 활동 질문 하나: 하루를 어떻게 보내는지 (JM-116, 영양 기준 자료 4절의 우리 규칙)
public enum WorkStyle {
    SITTING("하루 대부분 앉아서 지내요"),
    MOVING("하루 대부분 서서 움직이거나 몸을 쓰는 일을 해요");

    private final String label;

    WorkStyle(String label){
        this.label = label;
    }

    public String getLabel(){
        return label;
    }

    public static WorkStyle parse(String value){
        for(WorkStyle style : values()){
            if(style.name().equals(value)){
                return style;
            }
        }
        return null;
    }
}
