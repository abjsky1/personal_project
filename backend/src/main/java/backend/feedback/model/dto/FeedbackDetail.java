package backend.feedback.model.dto;

import java.util.List;

import backend.feedback.model.entity.Feedback;
import backend.feedback.model.entity.FeedbackProgress;

// 상세 화면용 값
// replies: 운영자 답변을 달린 순서대로 (JM-77). 답변이 없으면 빈 목록
// passwordFeedback: 비회원이 남긴 것이라 비밀번호로 지우는지. mine: 보는 회원이 남긴 것이라 비밀번호 없이 지우는지 (JM-137).
// 둘 다 아니면(남의 회원 피드백) 삭제 칸이 없다
public record FeedbackDetail(
        Long id ,
        String title ,
        String content ,
        FeedbackProgress progress ,
        String nickname ,
        String createdAt ,
        List<FeedbackReplyView> replies ,
        boolean passwordFeedback ,
        boolean mine) {

    // viewerId: 보는 사람의 회원 번호, 로그인하지 않았으면 null
    public static FeedbackDetail from(Feedback feedback , List<FeedbackReplyView> replies , Long viewerId){
        return new FeedbackDetail(
                feedback.getId() ,
                feedback.getTitle() ,
                feedback.getContent() ,
                feedback.getProgress() ,
                feedback.getNickname() ,
                FeedbackSummary.TIME_FORMAT.format(feedback.getCreatedAt()) ,
                replies ,
                feedback.passwordFeedback() ,
                feedback.isOwnedBy(viewerId));
    }
}
