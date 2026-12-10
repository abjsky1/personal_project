package backend.comment.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Limit;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import backend.comment.model.dto.AppComment;
import backend.comment.model.dto.AppCommentPage;
import backend.comment.model.dto.CommentCount;
import backend.comment.model.dto.CommentCreateForm;
import backend.comment.model.dto.CommentPage;
import backend.comment.model.dto.CommentView;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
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
    private final PasswordEncoder passwordEncoder;

    // 댓글 저장. 없거나 삭제된 글에는 달 수 없다 (POST_NOT_FOUND → 404 화면).
    // member: 로그인한 회원이면 그 회원의 댓글로 (JM-137, 닉네임과 비밀번호 칸을 보지 않는다), 비회원이면 null
    @Transactional
    public Long create(Long postId , CommentCreateForm form , LoginMember member){
        return saveComment(postId , form , member).getId();
    }

    // 앱의 댓글 달기 (POST /api/posts/{id}/comments, JM-129). 웹과 같은 저장이고, 단 댓글을 목록의 댓글과 같은 모양으로 돌려준다
    @Transactional
    public AppComment createForApp(Long postId , CommentCreateForm form){
        // 방금 단 댓글이라 답글이 없다. 앱의 댓글은 아직 비회원으로만 단다 (앱은 이 주소에 로그인 값을 싣지 않는다, JM-136)
        return AppComment.from(saveComment(postId , form , null) , List.of());
    }

    // 답글 저장. 답글은 한 단계만 달 수 있어서, 이 글의 살아 있는 일반 댓글에만 달린다.
    // 답글에 답글을 달거나 지운 댓글에 달려고 하면 댓글을 찾지 못한 것으로 본다 (COMMENT_NOT_FOUND → 404 화면).
    // member는 댓글 저장과 같다 (JM-137)
    @Transactional
    public Long createReply(Long postId , Long parentId , CommentCreateForm form , LoginMember member){
        return saveReply(postId , parentId , form , member).getId();
    }

    // 앱의 답글 달기 (POST /api/posts/{id}/comments/{commentId}/replies, JM-129). 웹과 같은 저장과 같은 규칙이다
    @Transactional
    public AppComment createReplyForApp(Long postId , Long parentId , CommentCreateForm form){
        return AppComment.from(saveReply(postId , parentId , form , null) , List.of());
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
    @Transactional(readOnly = true)
    public AppCommentPage getAppComments(Long postId , Long cursor){
        requirePublicPost(postId);
        LoadedPage loaded = loadPage(postId , cursor);
        List<AppComment> comments = loaded.comments().stream()
                .map(comment -> AppComment.from(comment , loaded.repliesOf(comment)))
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
    @Transactional
    public void deleteByAuthor(Long postId , Long commentId , String password , Long viewerId){
        Comment comment = commentRepository.findByIdAndPostIdAndStatus(commentId , postId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));

        if(!comment.passwordComment()){
            if(!comment.isOwnedBy(viewerId)){
                log.warn("Not comment owner: commentId={}, viewerId={}" , commentId , viewerId);
                throw new BusinessException(ErrorCode.NOT_COMMENT_OWNER);
            }
        }
        // password == null: 로그인한 회원의 화면은 비밀번호 칸 없이 보낸다 (비회원의 댓글이면 틀린 비밀번호와 같다)
        else if(password == null || !passwordEncoder.matches(password , comment.getPasswordHash())){
            // 입력한 비밀번호는 로그에 남기지 않는다 (PostService와 같음)
            log.warn("Password mismatch: commentId={}" , commentId);
            throw new BusinessException(ErrorCode.INVALID_PASSWORD);
        }

        comment.deleteByAuthor();
        log.info("Comment deleted by author: commentId={}, postId={}" , commentId , postId);
    }

    // 운영자 삭제 (관리자 API): 비밀번호 없이 상태만 바꾼다
    @Transactional
    public void deleteByAdmin(Long commentId){
        Comment comment = commentRepository.findByIdAndStatus(commentId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
        comment.deleteByAdmin();
        log.info("Admin deleted comment: commentId={}, postId={}" , commentId , comment.getPostId());
    }

    // 보관함의 완전 삭제 (JM-132): 한 글의 댓글과 답글을 DB에서 모두 지운다. 지운 줄 수를 돌려준다.
    // 지운 글인지, 지금 지워도 되는지는 부르는 쪽(PostService.purgeByAdmin)이 확인한다
    @Transactional
    public int purgeAllOfPost(Long postId){
        return commentRepository.purgeByPostId(postId);
    }

    // 웹과 앱이 함께 쓰는 댓글 저장: 글을 확인하고 저장한 뒤 한 줄 남긴다
    private Comment saveComment(Long postId , CommentCreateForm form , LoginMember member){
        requirePublicPost(postId);

        Comment saved = save(postId , null , form , member);
        log.info("Comment created: postId={}, commentId={}, memberId={}" , postId , saved.getId() , saved.getMemberId());
        return saved;
    }

    // 웹과 앱이 함께 쓰는 답글 저장: 글과 달릴 댓글을 확인하고 저장한 뒤 한 줄 남긴다
    private Comment saveReply(Long postId , Long parentId , CommentCreateForm form , LoginMember member){
        requirePublicPost(postId);
        commentRepository.findByIdAndPostIdAndStatusAndParentIdIsNull(parentId , postId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));

        Comment saved = save(postId , parentId , form , member);
        log.info("Comment reply created: postId={}, parentId={}, commentId={}, memberId={}" , postId , parentId , saved.getId() ,
                saved.getMemberId());
        return saved;
    }

    private Comment save(Long postId , Long parentId , CommentCreateForm form , LoginMember member){
        if(member != null){
            return commentRepository.save(Comment.byMember(postId , parentId , member.id() , memberNickname(member) , form.getContent().strip()));
        }
        return commentRepository.save(new Comment(
                postId ,
                parentId ,
                form.getNickname().strip() ,
                passwordEncoder.encode(form.getPassword()) ,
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
