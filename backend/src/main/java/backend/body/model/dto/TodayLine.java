package backend.body.model.dto;

// 회원의 피드 맨 위 한 줄 (JM-116, 기획서 20.10의 12): "오늘 지금까지 1,250 kcal / 권장 2,500 kcal". 본인에게만 보인다
// kcal: 먹은 날로 치는 오늘(새벽 5시 전이면 어제)에 더한 칼로리 / targetKcal: 하루 권장량 (몸 정보가 모자라면 null)
public record TodayLine(int kcal , Integer targetKcal) {
}
