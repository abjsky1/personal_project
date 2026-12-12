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
// passwordComment: 비회원이 단 댓글이라 비밀번호로 지우는지 (JM-137). 회원이 단 댓글과 지운 댓글은 false
// mine: 보는 회원이 단 댓글이라 로그인만으로(비밀번호 없이) 지우는지 (JM-142, 웹의 CommentView.mine과 같다).
//   로그인 값을 싣지 않았거나 끝난 로그인이면 늘 false. 지운 댓글도 false
//   앱은 passwordComment면 비밀번호 칸과 삭제를, mine이면 비밀번호 칸 없는 삭제를 보이고, 둘 다 아니면(남의 회원 댓글) 삭제를 보이지 않는다 (웹과 같다)
// 보내지 않는 값: 비밀번호 해시, 글 번호(주소에 있다), parentId(목록에서는 답글이 달린 댓글의 replies 안에 있고, 답글을 단 응답은 앱이 단 자리를 안다)
public record AppComment(Long id , String nickname , String content , Instant createdAt , String deletedMessage ,
        List<AppComment> replies , boolean passwordComment , boolean mine) {

    // replies: 이 댓글에 달린 답글들. 답글도 같은 모양으로 바꿔 넣는다
    // viewerId: 보는 회원의 번호 (로그인하지 않았으면 null)
    public static AppComment from(Comment comment , List<Comment> replies , Long viewerId){
        List<AppComment> shownReplies = replies.stream()
                .map(reply -> from(reply , List.of() , viewerId))
                .toList();
        return switch(comment.getStatus()){
            case ACTIVE -> new AppComment(comment.getId() , comment.getNickname() , comment.getContent() ,
                    comment.getCreatedAt().truncatedTo(ChronoUnit.SECONDS) , null , shownReplies , comment.passwordComment() ,
                    comment.isOwnedBy(viewerId));
            case DELETED_BY_AUTHOR -> deleted(comment , CommentView.DELETED_BY_AUTHOR_MESSAGE , shownReplies);
            case DELETED_BY_ADMIN -> deleted(comment , CommentView.DELETED_BY_ADMIN_MESSAGE , shownReplies);
        };
    }

    // 지운 댓글의 닉네임, 내용, 시각은 보내지 않는다 (웹과 같다). 답글이 남아 있어서 자리만 지킨다
    private static AppComment deleted(Comment comment , String message , List<AppComment> replies){
        return new AppComment(comment.getId() , null , null , null , message , replies , false , false);
    }
}
