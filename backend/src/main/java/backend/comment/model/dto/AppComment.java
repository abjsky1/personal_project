package backend.comment.model.dto;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import backend.comment.model.entity.Comment;

// 앱의 댓글 하나 (GET /api/posts/{id}/comments, JM-128, 기획서 19.2). 웹 상세의 댓글(CommentView)과 같은 댓글이다
// 댓글이나 답글을 단 응답(201, JM-129)도 이 모양이다 (단 것 하나, replies는 빈 목록)
// createdAt: 단 시각 (AppPostDetail과 같다: UTC의 ISO-8601, 초까지). 웹은 서버가 "M월 d일 HH:mm"으로 바꿔 보내지만, 앱은 휴대폰이 바꿔 보여 준다
// deletedMessage: 지운 댓글이면 내용 대신 보여 줄 안내 글 (웹과 같은 글), 살아 있는 댓글이면 null. 지운 댓글은 nickname, content, createdAt이 null이다
// replies: 이 댓글에 달린 살아 있는 답글 (오래된 순). 답글은 한 단계만이라 답글의 replies는 늘 빈 목록이다
// passwordComment: 비밀번호로 지우는 댓글인지 (JM-137). 회원이 웹에서 단 댓글은 false이고, 비밀번호로 지우면 403 NOT_COMMENT_OWNER라
//   앱은 이 댓글에 삭제 칸을 보이지 않으면 된다. 지운 댓글도 false (지울 것이 없다)
// 보내지 않는 값: 비밀번호 해시, 글 번호(주소에 있다), parentId(목록에서는 답글이 달린 댓글의 replies 안에 있고, 답글을 단 응답은 앱이 단 자리를 안다)
public record AppComment(Long id , String nickname , String content , Instant createdAt , String deletedMessage ,
        List<AppComment> replies , boolean passwordComment) {

    // replies: 이 댓글에 달린 답글들. 답글도 같은 모양으로 바꿔 넣는다
    public static AppComment from(Comment comment , List<Comment> replies){
        List<AppComment> shownReplies = replies.stream()
                .map(reply -> from(reply , List.of()))
                .toList();
        return switch(comment.getStatus()){
            case ACTIVE -> new AppComment(comment.getId() , comment.getNickname() , comment.getContent() ,
                    comment.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) , null , shownReplies , comment.passwordComment());
            case DELETED_BY_AUTHOR -> deleted(comment , CommentView.DELETED_BY_AUTHOR_MESSAGE , shownReplies);
            case DELETED_BY_ADMIN -> deleted(comment , CommentView.DELETED_BY_ADMIN_MESSAGE , shownReplies);
        };
    }

    // 지운 댓글의 닉네임, 내용, 시각은 보내지 않는다 (웹과 같다). 답글이 남아 있어서 자리만 지킨다
    private static AppComment deleted(Comment comment , String message , List<AppComment> replies){
        return new AppComment(comment.getId() , null , null , null , message , replies , false);
    }
}
