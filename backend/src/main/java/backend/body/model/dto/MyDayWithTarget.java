package backend.body.model.dto;

import backend.post.model.dto.MyDay;

// 내 기록 한 날(그날의 글과 합계)과 하루 권장량 (JM-116). 한 트랜잭션에서 읽은 둘을 함께 돌려준다
public record MyDayWithTarget(MyDay day , MyTarget target) {
}
