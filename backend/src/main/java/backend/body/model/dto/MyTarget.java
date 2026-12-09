package backend.body.model.dto;

// 회원 한 명의 권장량과 화면의 한 줄 안내 (JM-116)
// target: 하루 권장량 (몸 정보가 모자라거나 19세 미만이면 null)
// hint: 다음 단계로 가려면 무엇을 넣으면 되는지, 또는 권장량이 없는 까닭. 단계 2면 null
// hasBody: 몸 정보 줄이 있는지 (내 기록의 "몸 정보 넣기" 링크 글자를 고른다)
public record MyTarget(DailyTarget target , String hint , boolean hasBody) {
}
