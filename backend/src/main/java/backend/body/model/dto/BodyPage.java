package backend.body.model.dto;

import java.util.List;
import java.util.Optional;

import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.MemberBody;

// 몸 화면에 쓰는 것 (JM-118): 몸 정보(없을 수 있다)와 체성분 측정 (최근부터)
public record BodyPage(Optional<MemberBody> body , List<BodyComposition> comps) {
}
