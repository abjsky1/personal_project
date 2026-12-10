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
// passwordFeedback: 비밀번호로 지우는 피드백인지 (JM-137). 회원이 웹에서 남긴 것은 false이고, 비밀번호로 지우면 403 NOT_FEEDBACK_OWNER라
//   앱은 이 피드백에 삭제 칸을 보이지 않으면 된다
// 보내지 않는 값: 비밀번호 해시, 지운 시각
public record AppFeedbackDetail(Long id , String title , String content , FeedbackProgress progress , String progressLabel ,
        String nickname , Instant createdAt , List<AppFeedbackReply> replies , boolean passwordFeedback) {

    public static AppFeedbackDetail from(Feedback feedback , List<FeedbackReply> replies){
        return new AppFeedbackDetail(
                feedback.getId() ,
                feedback.getTitle() ,
                feedback.getContent() ,
                feedback.getProgress() ,
                feedback.getProgress().getLabel() ,
                feedback.getNickname() ,
                feedback.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) ,
                replies.stream().map(AppFeedbackReply::from).toList() ,
                feedback.passwordFeedback());
    }
}
