package backend.body.model.dto;

import java.util.List;

// 회원 한 명의 권장량과 화면의 안내 (JM-116, 목표는 JM-117)
// target: 하루 권장량 (몸 정보가 모자라거나 19세 미만이거나 하루 800 kcal 이하로 나오면 null)
// hint: 다음 단계로 가려면 무엇을 넣으면 되는지, 또는 권장량이 없는 까닭. 단계 2면 null
// hasBody: 몸 정보 줄이 있는지 (내 기록의 "몸 정보 넣기" 링크 글자를 고른다)
// goalNotes: 목표를 어떻게 넣었는지 몸 화면에 보일 문구 (차례대로. 건강 유지면 비어 있다)
public record MyTarget(DailyTarget target , String hint , boolean hasBody , List<String> goalNotes) {

    // 목표 문구가 없는 것
    public MyTarget(DailyTarget target , String hint , boolean hasBody){
        this(target , hint , hasBody , List.of());
    }
}
