package backend.feedback.model.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import backend.feedback.model.entity.Feedback;
import backend.feedback.model.entity.FeedbackProgress;
import backend.feedback.model.entity.FeedbackReply;

// 앱의 피드백 하나 (GET /api/feedbacks/{id}, JM-134, 기획서 19.2). 웹 상세(FeedbackDetail)와 같은 값이다
// progress, progressLabel, createdAt은 목록의 한 줄(AppFeedbackSummary)과 같은 모양이다
// replies: 운영자 답변을 달린 순서대로 (지운 답변은 빼고). 답변이 없으면 빈 목록
// passwordFeedback: 비회원이 남긴 것이라 비밀번호로 지우는지 (JM-137). 회원이 남긴 것은 false
// mine: 보는 회원이 남긴 것이라 로그인만으로(비밀번호 없이) 지우는지 (JM-142, 웹의 FeedbackDetail.mine과 같다).
//   로그인 값을 싣지 않았거나 끝난 로그인이면 늘 false
//   앱은 passwordFeedback이면 비밀번호 칸과 삭제를, mine이면 비밀번호 칸 없는 삭제를 보이고, 둘 다 아니면(남의 회원 피드백) 삭제를 보이지 않는다 (웹과 같다)
// 보내지 않는 값: 비밀번호 해시, 지운 시각
public record AppFeedbackDetail(Long id , String title , String content , FeedbackProgress progress , String progressLabel ,
        String nickname , Instant createdAt , List<AppFeedbackReply> replies , boolean passwordFeedback , boolean mine) {

    // viewerId: 보는 회원의 번호 (로그인하지 않았으면 null)
    public static AppFeedbackDetail from(Feedback feedback , List<FeedbackReply> replies , Long viewerId){
        return new AppFeedbackDetail(
                feedback.getId() ,
                feedback.getTitle() ,
                feedback.getContent() ,
                feedback.getProgress() ,
                feedback.getProgress().getLabel() ,
                feedback.getNickname() ,
                feedback.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) ,
                replies.stream().map(AppFeedbackReply::from).toList() ,
                feedback.passwordFeedback() ,
                feedback.isOwnedBy(viewerId));
    }
}
