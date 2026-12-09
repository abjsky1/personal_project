package backend.body.model.dto;

import backend.post.model.dto.MyDay;

// 내 기록 한 날(그날의 글과 합계)과 하루 권장량 (JM-116). 한 트랜잭션에서 읽은 것을 함께 돌려준다
// compTarget: 체성분 기준 하루 칼로리 (JM-118. 측정이 없거나 권장량이 없으면 null)
public record MyDayWithTarget(MyDay day , MyTarget target , CompTarget compTarget) {
}
