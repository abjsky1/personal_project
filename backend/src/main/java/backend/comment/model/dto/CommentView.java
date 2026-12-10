package backend.comment.model.dto;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import backend.comment.model.entity.Comment;

// 화면에 댓글 하나를 보여 줄 때 필요한 값만 담는 DTO (비밀번호 해시 같은 값은 넘기지 않는다, PostSummary와 같은 이유)
// parentId: 답글이면 달린 댓글의 번호, 일반 댓글이면 null. replies: 이 댓글에 달린 답글들.
// deletedMessage: 지운 댓글이면 내용 대신 보여 줄 안내 글, 살아 있는 댓글이면 null.
// passwordComment: 비회원이 단 댓글이라 비밀번호로 지우는지. mine: 보는 회원이 단 댓글이라 비밀번호 없이 지우는지 (JM-137).
// 둘 다 아니면(남의 회원 댓글) 삭제 칸이 없다
public record CommentView(Long id , Long parentId , String nickname , String content , String createdAt ,
        String deletedMessage , List<CommentView> replies , boolean passwordComment , boolean mine) {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("M월 d일 HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    // 지운 댓글 자리에 보여 줄 안내 글. 앱의 댓글(AppComment, JM-128)도 같은 글을 보낸다
    static final String DELETED_BY_AUTHOR_MESSAGE = "작성자에 의해 삭제된 댓글입니다.";
    static final String DELETED_BY_ADMIN_MESSAGE = "관리자에 의해 삭제된 댓글입니다.";

    // viewerId: 보는 사람의 회원 번호, 로그인하지 않았으면 null
    public static CommentView from(Comment comment , List<CommentView> replies , Long viewerId){
        return switch(comment.getStatus()){
            case ACTIVE -> new CommentView(comment.getId() , comment.getParentId() , comment.getNickname() , comment.getContent() ,
                    TIME_FORMAT.format(comment.getCreatedAt()) , null , replies , comment.passwordComment() , comment.isOwnedBy(viewerId));
            case DELETED_BY_AUTHOR -> deleted(comment , DELETED_BY_AUTHOR_MESSAGE , replies);
            case DELETED_BY_ADMIN -> deleted(comment , DELETED_BY_ADMIN_MESSAGE , replies);
        };
    }

    // 지운 댓글의 닉네임, 내용, 시간은 화면으로 넘기지 않는다. 답글이 남아 있어서 자리만 지킨다.
    private static CommentView deleted(Comment comment , String message , List<CommentView> replies){
        return new CommentView(comment.getId() , comment.getParentId() , null , null , null , message , replies , false , false);
    }
}
