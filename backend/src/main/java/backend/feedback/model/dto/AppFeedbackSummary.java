package backend.feedback.model.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import backend.feedback.model.entity.Feedback;
import backend.feedback.model.entity.FeedbackProgress;
import backend.post.model.entity.PostStatus;

// 앱의 피드백 목록 한 줄 (GET /api/feedbacks?page=N, JM-134, 기획서 19.2). 웹 목록의 한 줄(FeedbackSummary)과 같은 값이다
// progress: 처리 상태의 이름 (RECEIVED, IN_PROGRESS, DONE, ON_HOLD). 앱은 이 이름으로 배지 색을 고른다 (웹의 badge-* 색과 같다)
// progressLabel: 처리 상태의 글자 ("접수", "진행 중", "반영 완료", "보류"). 웹의 배지와 같은 글자를 서버가 보내서, 글자를 바꿔도 앱을 다시 내지 않는다
// createdAt: 남긴 시각 (UTC의 ISO-8601, 초까지). 웹은 서버가 "M월 d일 HH:mm"으로 바꿔 보내고, 앱은 휴대폰이 같은 모양으로 바꿔 보여 준다
// hasReply: 운영자 답변이 하나라도 있는지 (웹의 "답변 있음". 지운 답변은 세지 않는다)
// deleted: 지운 피드백의 자리인지 (웹의 "삭제된 피드백입니다." 줄). 지운 자리는 번호만 있고, 나머지는 null이고 hasReply는 false다
public record AppFeedbackSummary(Long id , String title , FeedbackProgress progress , String progressLabel , String nickname ,
        Instant createdAt , boolean hasReply , boolean deleted) {

    public static AppFeedbackSummary from(Feedback feedback , boolean hasReply){
        // 지운 피드백(작성자가 지웠든 운영자가 지웠든): 번호만 보낸다. 제목, 처리 상태, 닉네임, 시각은 보내지 않는다 (웹과 같다)
        if(feedback.getStatus() != PostStatus.ACTIVE){
            return new AppFeedbackSummary(feedback.getId() , null , null , null , null , null , false , true);
        }
        return new AppFeedbackSummary(
                feedback.getId() ,
                feedback.getTitle() ,
                feedback.getProgress() ,
                feedback.getProgress().getLabel() ,
                feedback.getNickname() ,
                feedback.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) ,
                hasReply ,
                false);
    }
}
