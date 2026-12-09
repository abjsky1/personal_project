package backend.body.model.vo;

import java.math.BigDecimal;

import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Sex;
import backend.body.model.entity.WorkStyle;

// 섭취기준의 활동 단계 넷과 필요추정량 식의 신체활동계수 (영양 기준 자료 3절, 4절)
// 남자 계수는 섭취기준 공청회 자료(K4)의 글자로, 여자 계수는 IOM 2005의 여자 식 계수로 확인했다 (자료 9절)
// pal: 체성분 기준 칼로리(기초대사량 × PAL, JM-118, 영양 기준 자료 6절)에 쓰는 신체활동수준. IOM의 단계별 PAL 구간의 가운데
// (비활동적 1.0 ~ 1.4, 저활동적 1.4 ~ 1.6, 활동적 1.6 ~ 1.9, 매우 활동적 1.9 ~ 2.5)
// 활동 단계는 저장하지 않고 활동 질문의 답 둘로 그때그때 고른다
public enum ActivityLevel {
    SEDENTARY("비활동적" , 1.0 , 1.0 , "1.2"),
    LOW_ACTIVE("저활동적" , 1.11 , 1.12 , "1.5"),
    ACTIVE("활동적" , 1.25 , 1.27 , "1.75"),
    VERY_ACTIVE("매우 활동적" , 1.48 , 1.45 , "2.2");

    private final String label;
    private final double maleFactor;
    private final double femaleFactor;
    private final BigDecimal pal;

    ActivityLevel(String label , double maleFactor , double femaleFactor , String pal){
        this.label = label;
        this.maleFactor = maleFactor;
        this.femaleFactor = femaleFactor;
        this.pal = new BigDecimal(pal);
    }

    public String getLabel(){
        return label;
    }

    public BigDecimal getPal(){
        return pal;
    }

    public double factorOf(Sex sex){
        return sex == Sex.MALE ? maleFactor : femaleFactor;
    }

    // 활동 질문의 답 둘로 단계를 고른다 (영양 기준 자료 4절의 표)
    //               | 하루 대부분 앉아서 | 서서 움직이거나 몸 쓰는 일
    // 거의 안 함     | 비활동적          | 저활동적
    // 주 150분 미만  | 저활동적 (기본)    | 활동적
    // 주 150 ~ 300분 | 활동적            | 매우 활동적
    // 주 300분 넘게  | 매우 활동적        | 매우 활동적
    // 답하지 않은 질문은 기본 칸(앉아서, 주 150분 미만)으로 본다. 둘 다 비면 섭취기준의 기본인 저활동적이다
    public static ActivityLevel of(WorkStyle work , ExerciseBand exercise){
        boolean moving = work == WorkStyle.MOVING;
        ExerciseBand band = exercise == null ? ExerciseBand.UNDER_150 : exercise;
        return switch(band){
            case NONE -> moving ? LOW_ACTIVE : SEDENTARY;
            case UNDER_150 -> moving ? ACTIVE : LOW_ACTIVE;
            case FROM_150_TO_300 -> moving ? VERY_ACTIVE : ACTIVE;
            case OVER_300 -> VERY_ACTIVE;
        };
    }
}
