package backend.feedback.model.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import backend.feedback.model.entity.FeedbackReply;

// 앱의 피드백 상세에 실리는 운영자 답변 하나 (JM-134). 웹 상세의 "운영자 답변" 상자(FeedbackReplyView)와 같은 값이다
// id: 답변 번호 (웹 상세의 id="reply-번호"와 같은 번호. 앱은 답변 상자의 열쇠로만 쓴다: 새로 고쳐 답변이 늘어도 상자를 번호로 맞춘다)
// createdAt: 단 시각 (UTC의 ISO-8601, 초까지. 앱이 휴대폰에서 "M월 d일 HH:mm"으로 바꿔 보여 준다)
public record AppFeedbackReply(Long id , String content , Instant createdAt) {

    public static AppFeedbackReply from(FeedbackReply reply){
        return new AppFeedbackReply(reply.getId() , reply.getContent() , reply.getCreatedAt().truncatedTo(ChronoUnit.SECONDS));
    }
}
