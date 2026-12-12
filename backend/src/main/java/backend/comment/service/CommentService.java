package backend.comment.service;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import backend.comment.model.dto.AppComment;
import backend.comment.model.dto.AppCommentPage;
import backend.comment.model.dto.CommentCount;
import backend.comment.model.dto.CommentCreateForm;
import backend.comment.model.dto.CommentPage;
import backend.comment.model.dto.CommentView;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.common.GuestPasswords;
import backend.common.GuestPasswords.Target;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.model.dto.LoginMember;
import backend.member.model.repository.MemberRepository;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import backend.post.model.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 댓글 기능의 실제 처리 (PostService와 같은 역할)
@Slf4j
@Service
@RequiredArgsConstructor
public class CommentService {

    // 한 번에 보여 줄 댓글 수 (기획서 5절)
    private static final int PAGE_SIZE = 20;

    private final CommentRepository commentRepository;
    private final PostRepository postRepository;
    private final MemberRepository memberRepository;
    private final GuestPasswords guestPasswords;
    private final TransactionTemplate transactionTemplate;

    // 댓글 저장. 없거나 삭제된 글에는 달 수 없다 (POST_NOT_FOUND → 404 화면).
    // member: 로그인한 회원이면 그 회원의 댓글로 (JM-137, 닉네임과 비밀번호 칸을 보지 않는다), 비회원이면 null
    // 댓글과 답글을 다는 네 메서드에는 @Transactional을 붙이지 않는다 (JM-141): 글(과 달릴 댓글)을 확인한 뒤,
    // 비회원의 비밀번호 해시(0.1초쯤)를 트랜잭션 밖에서 만들고, 저장만 짧은 트랜잭션(transactionTemplate)으로 묶는다. 해시를 만드는 동안 DB 연결을 쥐지 않게.
    // 확인을 해시보다 먼저 한다: 없는 글에 보낸 요청이 해시 차례를 쓰지 않게 (JM-141 검토).
    // 확인과 저장 사이에 글이 지워질 수 있는 것은 전과 같다 (전에도 확인은 잠그지 않는 읽기였고, 사이에 해시가 있었다)
    public Long create(Long postId , CommentCreateForm form , LoginMember member){
        requirePublicPost(postId);
        String passwordHash = guestHash(form , member);
        return transactionTemplate.execute(status -> saveComment(postId , form , member , passwordHash).getId());
    }

    // 앱의 댓글 달기 (POST /api/posts/{id}/comments, JM-129). 웹과 같은 저장이고, 단 댓글을 목록의 댓글과 같은 모양으로 돌려준다
    // member: 앱에 로그인한 회원이면 그 회원의 댓글로 (JM-142, 웹의 create와 같다), 비회원이면 null
    public AppComment createForApp(Long postId , CommentCreateForm form , LoginMember member){
        // 방금 단 댓글이라 답글이 없다. 회원이 단 것이면 그 회원의 댓글이라 mine이 true다
        requirePublicPost(postId);
        String passwordHash = guestHash(form , member);
        return transactionTemplate.execute(status -> AppComment.from(saveComment(postId , form , member , passwordHash) , List.of() ,
                memberIdOf(member)));
    }

    // 답글 저장. 답글은 한 단계만 달 수 있어서, 이 글의 살아 있는 일반 댓글에만 달린다.
    // 답글에 답글을 달거나 지운 댓글에 달려고 하면 댓글을 찾지 못한 것으로 본다 (COMMENT_NOT_FOUND → 404 화면).
    // member는 댓글 저장과 같다 (JM-137)
    public Long createReply(Long postId , Long parentId , CommentCreateForm form , LoginMember member){
        requireReplyTarget(postId , parentId);
        String passwordHash = guestHash(form , member);
        return transactionTemplate.execute(status -> saveReply(postId , parentId , form , member , passwordHash).getId());
    }

    // 앱의 답글 달기 (POST /api/posts/{id}/comments/{commentId}/replies, JM-129). 웹과 같은 저장과 같은 규칙이다
    // member는 앱의 댓글 달기와 같다 (JM-142)
    public AppComment createReplyForApp(Long postId , Long parentId , CommentCreateForm form , LoginMember member){
        requireReplyTarget(postId , parentId);
        String passwordHash = guestHash(form , member);
        return transactionTemplate.execute(status -> AppComment.from(saveReply(postId , parentId , form , member , passwordHash) , List.of() ,
                memberIdOf(member)));
    }

    // 한 글의 댓글 목록. cursor가 없으면 처음부터, 있으면 그 번호 다음 댓글부터 (오래된 순)
    // viewerId: 보는 회원의 번호 (로그인하지 않았으면 null). 그 회원이 단 댓글에 비밀번호 없는 삭제 칸을 보인다 (JM-137)
    @Transactional(readOnly = true)
    public CommentPage getComments(Long postId , Long cursor , Long viewerId){
        LoadedPage loaded = loadPage(postId , cursor);
        List<CommentView> views = loaded.comments().stream()
                .map(comment -> CommentView.from(comment , replyViews(loaded.repliesOf(comment) , viewerId) , viewerId))
                .toList();
        return new CommentPage(views , loaded.nextCursor() , loaded.totalCount());
    }

    // 앱의 댓글 목록 (GET /api/posts/{id}/comments, JM-128). 웹과 같은 댓글을 같은 순서, 같은 쪽 크기로 준다.
    // 웹 상세는 글을 먼저 읽고 없는 글이면 404 화면을 보여 주지만, 앱은 댓글만 따로 부르므로 여기서 글을 확인한다 (POST_NOT_FOUND → 404)
    // viewerId: 앱에 로그인한 회원의 번호 (아니면 null). 그 회원이 단 댓글에 mine을 true로 준다 (JM-142, 웹의 getComments와 같다)
    @Transactional(readOnly = true)
    public AppCommentPage getAppComments(Long postId , Long cursor , Long viewerId){
        requirePublicPost(postId);
        LoadedPage loaded = loadPage(postId , cursor);
        List<AppComment> comments = loaded.comments().stream()
                .map(comment -> AppComment.from(comment , loaded.repliesOf(comment) , viewerId))
                .toList();
        return new AppCommentPage(comments , loaded.nextCursor() , loaded.totalCount());
    }

    // 글 여러 개의 댓글 수를 "글 번호 → 개수" 지도로 돌려준다 (목록 카드용). 댓글이 없는 글은 지도에 없다.
    @Transactional(readOnly = true)
    public Map<Long,Long> countByPostIds(Collection<Long> postIds){
        if(postIds.isEmpty()){
            return Map.of();
        }
        return commentRepository.countByPostIds(postIds , PostStatus.ACTIVE).stream()
                .collect(Collectors.toMap(CommentCount::getPostId , CommentCount::getCount));
    }

    // 작성자 삭제: 비밀번호가 맞으면 상태만 DELETED_BY_AUTHOR로 바꾼다.
    // 댓글 번호와 글 번호가 함께 맞아야 찾는다 (주소의 글 번호와 다른 글의 댓글은 지우지 못하게)
    // 회원의 댓글(JM-137)은 단 회원으로 로그인했을 때만 비밀번호 없이 지운다 (viewerId: 로그인한 사람, 아니면 null).
    // 다른 사람이면 비밀번호를 맞춰 보지 않고 NOT_COMMENT_OWNER (회원의 글과 같다)
    // 이 메서드에는 @Transactional을 붙이지 않는다 (JM-141): 읽고, 비밀번호를 트랜잭션 밖에서 맞춰 본 뒤(그동안 DB 연결을 쥐지 않게),
    // 아직 살아 있는 댓글일 때만 바꾸는 UPDATE 한 문장으로 지운다 (글의 삭제와 같은 방법, JM-138).
    // 맞춰 보는 사이에 같은 댓글의 다른 삭제가 먼저 끝났으면 바뀐 줄이 0이라 COMMENT_NOT_FOUND
    // (전에는 늦은 쪽도 204로 끝나며 지운 시각을 덮어썼고, 운영자 삭제와 겹치면 누가 지웠는지(상태)도 덮어썼다)
    public void deleteByAuthor(Long postId , Long commentId , String password , Long viewerId){
        // 틀린 횟수를 다 쓴 댓글이면 읽기 전에 TOO_MANY_PASSWORD_TRIES (GuestPasswords)
        guestPasswords.requireTriesLeft(Target.COMMENT , commentId);
        Comment comment = commentRepository.findByIdAndPostIdAndStatus(commentId , postId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));

        if(!comment.passwordComment()){
            if(!comment.isOwnedBy(viewerId)){
                log.warn("Not comment owner: commentId={}, viewerId={}" , commentId , viewerId);
                throw new BusinessException(ErrorCode.NOT_COMMENT_OWNER);
            }
        }
        // password == null: 로그인한 회원의 화면은 비밀번호 칸 없이 보낸다 (비회원의 댓글이면 틀린 비밀번호와 같다)
        // 틀리면 INVALID_PASSWORD, 이 댓글에 너무 많이 틀렸으면 TOO_MANY_PASSWORD_TRIES (GuestPasswords)
        else{
            guestPasswords.check(Target.COMMENT , commentId , password , comment.getPasswordHash());
        }

        Integer changed = transactionTemplate.execute(status -> markDeleted(commentId , PostStatus.DELETED_BY_AUTHOR));
        if(changed == null || changed == 0){
            log.info("Comment already deleted by another request: commentId={}" , commentId);
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        log.info("Comment deleted by author: commentId={}, postId={}" , commentId , postId);
    }

    // 운영자 삭제 (관리자 API): 비밀번호 없이 상태만 바꾼다
    // 읽은 뒤 작성자 삭제와 같은 UPDATE 한 문장으로 지운다 (JM-141). 읽고 나서 작성자가 먼저 지웠으면 작성자가 지운 댓글로 남고 COMMENT_NOT_FOUND
    // (전에는 읽은 줄을 통째로 다시 써서 누가 지웠는지를 덮어쓸 수 있었다). 읽는 것은 로그에 글 번호를 남기려고다
    @Transactional
    public void deleteByAdmin(Long commentId){
        Comment comment = commentRepository.findByIdAndStatus(commentId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        if(markDeleted(commentId , PostStatus.DELETED_BY_ADMIN) == 0){
            throw new BusinessException(ErrorCode.COMMENT_NOT_FOUND);
        }
        log.info("Admin deleted comment: commentId={}, postId={}" , commentId , comment.getPostId());
    }

    // 보관함의 완전 삭제 (JM-132): 한 글의 댓글과 답글을 DB에서 모두 지운다. 지운 줄 수를 돌려준다.
    // 지운 글인지, 지금 지워도 되는지는 부르는 쪽(PostService.purgeByAdmin)이 확인한다
    @Transactional
    public int purgeAllOfPost(Long postId){
        return commentRepository.purgeByPostId(postId);
    }

    // 비회원이면 넣은 비밀번호의 해시를 만든다 (트랜잭션 밖에서, GuestPasswords). 회원이면 비밀번호가 없어서 null
    private String guestHash(CommentCreateForm form , LoginMember member){
        return (member == null) ? guestPasswords.encode(form.getPassword()) : null;
    }

    // 회원의 번호 (비회원이면 null). 앱에 돌려주는 단 댓글의 mine을 정할 때 쓴다
    private static Long memberIdOf(LoginMember member){
        return (member == null) ? null : member.id();
    }

    // 아직 살아 있는 댓글일 때만 상태와 지운 시각을 바꾼다. 바뀐 줄 수를 돌려준다 (0이면 없거나 이미 지운 댓글). 트랜잭션 안에서 부른다
    private int markDeleted(Long commentId , PostStatus status){
        return commentRepository.markDeleted(commentId , status , Instant.now() , PostStatus.ACTIVE);
    }

    // 웹과 앱이 함께 쓰는 댓글 저장: 저장한 뒤 한 줄 남긴다 (글은 부르는 쪽이 해시 전에 확인했다)
    private Comment saveComment(Long postId , CommentCreateForm form , LoginMember member , String passwordHash){
        Comment saved = save(postId , null , form , member , passwordHash);
        log.info("Comment created: postId={}, commentId={}, memberId={}" , postId , saved.getId() , saved.getMemberId());
        return saved;
    }

    // 답글이 달릴 곳의 확인: 글이 살아 있는 공개 글이고, 달릴 댓글이 이 글의 살아 있는 일반 댓글이어야 한다 (답글에 답글은 안 된다)
    private void requireReplyTarget(Long postId , Long parentId){
        requirePublicPost(postId);
        commentRepository.findByIdAndPostIdAndStatusAndParentIdIsNull(parentId , postId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
    }

    // 웹과 앱이 함께 쓰는 답글 저장: 저장한 뒤 한 줄 남긴다 (글과 달릴 댓글은 부르는 쪽이 해시 전에 확인했다)
    private Comment saveReply(Long postId , Long parentId , CommentCreateForm form , LoginMember member , String passwordHash){
        Comment saved = save(postId , parentId , form , member , passwordHash);
        log.info("Comment reply created: postId={}, parentId={}, commentId={}, memberId={}" , postId , parentId , saved.getId() ,
                saved.getMemberId());
        return saved;
    }

    // passwordHash: 비회원이면 트랜잭션 밖에서 미리 만든 해시 (guestHash)
    private Comment save(Long postId , Long parentId , CommentCreateForm form , LoginMember member , String passwordHash){
        if(member != null){
            return commentRepository.save(Comment.byMember(postId , parentId , member.id() , memberNickname(member) , form.getContent().strip()));
        }
        return commentRepository.save(new Comment(
                postId ,
                parentId ,
                form.getNickname().strip() ,
                passwordHash ,
                form.getContent().strip()));
    }

    // 회원의 지금 닉네임 (JM-137, 회원의 글과 같은 방법: PostService.memberPost).
    // 로그인은 요청을 받을 때 읽은 것이라 그사이 다른 기기에서 탈퇴하거나 닉네임을 바꿀 수 있다.
    // 그래서 저장하는 트랜잭션 안에서 회원 줄을 잠그고 다시 읽는다: 탈퇴했으면 저장하지 않고, 닉네임은 그 줄의 것을 쓴다
    // (닉네임 바꾸기가 그 회원의 댓글을 고치는 동안 옛 닉네임의 댓글이 끼어들지 않게)
    private String memberNickname(LoginMember member){
        return memberRepository.findNicknameForShare(member.id()).orElseThrow(() -> {
            log.warn("Member gone while commenting: memberId={}" , member.id());
            return new BusinessException(ErrorCode.FORM_EXPIRED);
        });
    }

    // 한 쪽에 보여 줄 댓글, 그 답글들("댓글 번호 → 답글들"), 다음 위치, 전체 수.
    // 웹(CommentView)과 앱(AppComment)이 같은 것을 읽고 모양만 다르게 만든다 (JM-128)
    private record LoadedPage(List<Comment> comments , Map<Long,List<Comment>> replies , Long nextCursor , long totalCount) {

        // 이 댓글에 달린 살아 있는 답글 (오래된 순). 없으면 빈 목록
        List<Comment> repliesOf(Comment comment){
            return replies.getOrDefault(comment.getId() , List.of());
        }
    }

    private LoadedPage loadPage(Long postId , Long cursor){
        // 처음이면 "0보다 큰 번호" = 첫 댓글부터
        long after = (cursor == null) ? 0 : cursor;

        // 21개를 가져와 21번째가 있으면 "더 보기"를 보여 준다 (PostService.getFeed와 같은 방식)
        List<Comment> comments = commentRepository.findTopLevelForPage(
                postId , PostStatus.ACTIVE , after , Limit.of(PAGE_SIZE + 1));

        boolean hasNext = comments.size() > PAGE_SIZE;
        List<Comment> pageComments = hasNext ? comments.subList(0 , PAGE_SIZE) : comments;
        Long nextCursor = hasNext ? pageComments.get(pageComments.size() - 1).getId() : null;

        long totalCount = commentRepository.countByPostIdAndStatus(postId , PostStatus.ACTIVE);
        return new LoadedPage(pageComments , repliesOf(pageComments) , nextCursor , totalCount);
    }

    // 웹 화면에 보여 줄 답글들 (답글에는 답글이 없다)
    private List<CommentView> replyViews(List<Comment> replies , Long viewerId){
        return replies.stream()
                .map(reply -> CommentView.from(reply , List.of() , viewerId))
                .toList();
    }

    // 이번 쪽 댓글들의 살아 있는 답글을 "댓글 번호 → 답글들"(오래된 순)로 묶는다. 답글이 없는 댓글은 지도에 없다.
    private Map<Long,List<Comment>> repliesOf(List<Comment> comments){
        if(comments.isEmpty()){
            return Map.of();
        }
        List<Long> parentIds = comments.stream().map(Comment::getId).toList();
        return commentRepository.findByParentIdInAndStatusOrderByIdAsc(parentIds , PostStatus.ACTIVE).stream()
                .collect(Collectors.groupingBy(Comment::getParentId));
    }

    // 지우지 않은 공개 글이 아니면 POST_NOT_FOUND
    // 나만 보기 글(JM-115)에는 글쓴이를 포함해 누구도 댓글을 달거나 읽지 않는다. 공개였을 때 달린 댓글은 지우지 않고 두었다가 다시 공개하면 보인다
    private void requirePublicPost(Long postId){
        if(!postRepository.existsByIdAndStatusAndVisibility(postId , PostStatus.ACTIVE , PostVisibility.PUBLIC)){
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
    }
}
