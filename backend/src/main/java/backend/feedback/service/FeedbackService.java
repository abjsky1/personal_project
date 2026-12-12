package backend.feedback.service;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import backend.common.GuestPasswords;
import backend.common.GuestPasswords.Target;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.web.PageNav;
import backend.feedback.model.dto.AppFeedbackDetail;
import backend.feedback.model.dto.AppFeedbackPage;
import backend.feedback.model.dto.AppFeedbackSummary;
import backend.feedback.model.dto.FeedbackCreateForm;
import backend.feedback.model.dto.FeedbackDetail;
import backend.feedback.model.dto.FeedbackPage;
import backend.feedback.model.dto.FeedbackReplyView;
import backend.feedback.model.dto.FeedbackSummary;
import backend.feedback.model.entity.Feedback;
import backend.feedback.model.entity.FeedbackProgress;
import backend.feedback.model.entity.FeedbackReply;
import backend.feedback.model.repository.FeedbackReplyRepository;
import backend.feedback.model.repository.FeedbackRepository;
import backend.member.model.dto.LoginMember;
import backend.member.model.repository.MemberRepository;
import backend.post.model.entity.PostStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 피드백 게시판의 실제 처리 (PostService와 같은 역할. 사진이 없어서 훨씬 단순하다)
@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackService {

    private static final int PAGE_SIZE = 20;

    private final FeedbackRepository feedbackRepository;
    private final FeedbackReplyRepository feedbackReplyRepository;
    private final MemberRepository memberRepository;
    private final GuestPasswords guestPasswords;
    private final TransactionTemplate transactionTemplate;

    // 저장. 저장된 번호를 돌려준다. 웹의 폼과 앱의 남기기 API(JM-134)가 함께 쓴다
    // member: 로그인한 회원이면 그 회원의 피드백으로 (JM-137, 닉네임과 비밀번호 칸을 보지 않는다. 앱은 로그인 값을 실었을 때, JM-142), 비회원이면 null
    // 이 메서드에는 @Transactional을 붙이지 않는다 (JM-141): 비회원의 비밀번호 해시(0.1초쯤)를 트랜잭션 밖에서 먼저 만들고,
    // 저장만 짧은 트랜잭션으로 묶는다. 해시를 만드는 동안 DB 연결을 쥐지 않게 (글 올리기가 사진 처리를 트랜잭션 밖에 둔 것과 같은 이유)
    public Long create(FeedbackCreateForm form , LoginMember member){
        String passwordHash = (member == null) ? guestPasswords.encode(form.getPassword()) : null;
        Feedback saved = transactionTemplate.execute(status -> feedbackRepository.save(member == null ? guestFeedback(form , passwordHash) : memberFeedback(form , member)));
        log.info("Feedback created: feedbackId={}, memberId={}" , saved.getId() , saved.getMemberId());
        return saved.getId();
    }

    private Feedback guestFeedback(FeedbackCreateForm form , String passwordHash){
        return new Feedback(
                form.getNickname().strip() ,
                passwordHash ,
                form.getTitle().strip() ,
                form.getContent().strip());
    }

    // 회원의 지금 닉네임으로 (댓글과 같은 방법: CommentService.memberNickname). 저장하는 트랜잭션 안에서 회원 줄을 잠그고 다시 읽는다:
    // 그사이 탈퇴했으면 저장하지 않고, 닉네임은 그 줄의 것을 쓴다
    private Feedback memberFeedback(FeedbackCreateForm form , LoginMember member){
        String nickname = memberRepository.findNicknameForShare(member.id()).orElseThrow(() -> {
            log.warn("Member gone while leaving feedback: memberId={}" , member.id());
            return new BusinessException(ErrorCode.FORM_EXPIRED);
        });
        return Feedback.byMember(member.id() , nickname , form.getTitle().strip() , form.getContent().strip());
    }

    // 목록: 최신순 20개씩 쪽 번호 방식 (PostService.getFeed와 같은 방식, JM-57)
    // 삭제된 글도 함께 읽는다 (JM-76): 목록에 번호와 "삭제된 피드백입니다."만 남겨서, 글이 지워져도 번호와 자리가 당겨지지 않게 한다.
    // 삭제된 글의 제목, 닉네임은 FeedbackSummary가 화면으로 넘기지 않는다. 상세(getDetail)는 지금처럼 404다
    @Transactional(readOnly = true)
    public FeedbackPage getPage(int requestedPage){
        // 0이나 음수는 1쪽, 아주 큰 쪽 번호는 DB가 읽을 수 있는 가장 큰 쪽으로 (PageNav.readablePage, JM-107)
        Page<Feedback> page = loadPage(PageNav.readablePage(requestedPage , PAGE_SIZE));
        // 범위를 넘는 쪽 번호면 마지막 쪽을 다시 읽는다
        if(!page.hasContent() && page.getTotalPages() > 0){
            page = loadPage(page.getTotalPages());
        }
        List<Feedback> feedbacks = page.getContent();
        Set<Long> replied = repliedIdsAmong(feedbacks);
        return new FeedbackPage(
                feedbacks.stream().map(feedback -> FeedbackSummary.from(feedback , replied.contains(feedback.getId()))).toList() ,
                PageNav.of(page.getNumber() + 1 , page.getTotalPages()));
    }

    private Page<Feedback> loadPage(int pageNumber){
        return feedbackRepository.findAll(PageRequest.of(pageNumber - 1 , PAGE_SIZE , Sort.by(Sort.Direction.DESC , "id")));
    }

    // 목록의 "답변 있음": 이 쪽에 나온 글들 중 답변이 달린 글의 번호 (쿼리 한 번, JM-77)
    private Set<Long> repliedIdsAmong(List<Feedback> feedbacks){
        if(feedbacks.isEmpty()){
            return Set.of();
        }
        return feedbackReplyRepository.findRepliedFeedbackIds(feedbacks.stream().map(Feedback::getId).toList() , PostStatus.ACTIVE);
    }

    // 상세. 없거나 삭제된 글이면 FEEDBACK_NOT_FOUND (404 화면)
    // viewerId: 보는 회원의 번호 (로그인하지 않았으면 null). 그 회원이 남긴 것이면 비밀번호 없는 삭제를 보인다 (JM-137)
    @Transactional(readOnly = true)
    public FeedbackDetail getDetail(Long id , Long viewerId){
        return detailOf(findActive(id) , viewerId);
    }

    // 피드백과 그 글의 운영자 답변(달린 순서대로)을 화면용 값으로 묶는다
    private FeedbackDetail detailOf(Feedback feedback , Long viewerId){
        List<FeedbackReplyView> replies = feedbackReplyRepository
                .findByFeedbackIdAndStatusOrderByIdAsc(feedback.getId() , PostStatus.ACTIVE).stream()
                .map(FeedbackReplyView::from)
                .toList();
        return FeedbackDetail.from(feedback , replies , viewerId);
    }

    // ---- 앱 (JM-134, 기획서 19.2) ----

    // 앱의 피드백 목록 한 쪽: 웹 목록(getPage)과 같은 글(지운 글의 자리 포함)을 같은 순서로 준다 (같은 loadPage와 답변 확인 한 번).
    // 웹과 다른 점 하나: 마지막 쪽 뒤의 쪽 번호면 마지막 쪽을 다시 읽지 않고 빈 목록을 준다 (앱의 피드와 같다. 앱은 빈 목록을 보고 그만 받는다).
    // 0이나 음수는 웹처럼 1쪽, 아주 큰 쪽 번호는 DB가 읽을 수 있는 가장 큰 쪽으로 본다 (PageNav.readablePage, 그런 쪽은 빈 목록)
    @Transactional(readOnly = true)
    public AppFeedbackPage getAppPage(int requestedPage){
        Page<Feedback> page = loadPage(PageNav.readablePage(requestedPage , PAGE_SIZE));
        List<Feedback> feedbacks = page.getContent();
        Set<Long> replied = repliedIdsAmong(feedbacks);
        return new AppFeedbackPage(
                feedbacks.stream().map(feedback -> AppFeedbackSummary.from(feedback , replied.contains(feedback.getId()))).toList() ,
                page.getNumber() + 1 ,
                page.getTotalPages());
    }

    // 앱의 피드백 하나: 웹 상세(getDetail)와 같은 글과 운영자 답변(달린 순서대로, 지운 답변은 빼고).
    // 없거나 지운 글이면 FEEDBACK_NOT_FOUND (404 JSON)
    // viewerId: 앱에 로그인한 회원의 번호 (아니면 null). 그 회원이 남긴 것이면 mine을 true로 준다 (JM-142, 웹의 getDetail과 같다)
    @Transactional(readOnly = true)
    public AppFeedbackDetail getAppDetail(Long id , Long viewerId){
        Feedback feedback = findActive(id);
        List<FeedbackReply> replies = feedbackReplyRepository.findByFeedbackIdAndStatusOrderByIdAsc(id , PostStatus.ACTIVE);
        return AppFeedbackDetail.from(feedback , replies , viewerId);
    }

    // 작성자 삭제: 비밀번호가 맞으면 상태만 바꾼다 (웹의 삭제 폼과 앱의 지우기 API가 함께 쓴다)
    // 회원의 피드백(JM-137)은 남긴 회원으로 로그인했을 때만 비밀번호 없이 지운다 (viewerId: 로그인한 사람, 아니면 null).
    // 다른 사람이면 비밀번호를 맞춰 보지 않고 NOT_FEEDBACK_OWNER (회원의 글, 댓글과 같다)
    // 이 메서드에는 @Transactional을 붙이지 않는다 (JM-141): 읽고, 비밀번호를 트랜잭션 밖에서 맞춰 본 뒤(그동안 DB 연결을 쥐지 않게),
    // 아직 살아 있는 피드백일 때만 바꾸는 UPDATE 한 문장으로 지운다 (글의 삭제와 같은 방법, JM-138).
    // 맞춰 보는 사이에 같은 피드백의 다른 삭제가 먼저 끝났으면 바뀐 줄이 0이라 FEEDBACK_NOT_FOUND
    // (전에는 늦은 쪽도 204로 끝나며 지운 시각을 덮어썼고, 운영자 삭제와 겹치면 누가 지웠는지(상태)도 덮어썼다)
    public void deleteByAuthor(Long id , String password , Long viewerId){
        // 틀린 횟수를 다 쓴 피드백이면 읽기 전에 TOO_MANY_PASSWORD_TRIES (GuestPasswords)
        guestPasswords.requireTriesLeft(Target.FEEDBACK , id);
        Feedback feedback = findActive(id);
        if(!feedback.passwordFeedback()){
            if(!feedback.isOwnedBy(viewerId)){
                log.warn("Not feedback owner: feedbackId={}, viewerId={}" , id , viewerId);
                throw new BusinessException(ErrorCode.NOT_FEEDBACK_OWNER);
            }
        }
        // password == null: 로그인한 회원의 화면은 비밀번호 칸 없이 보낸다 (비회원의 피드백이면 틀린 비밀번호와 같다)
        // 틀리면 INVALID_PASSWORD, 이 피드백에 너무 많이 틀렸으면 TOO_MANY_PASSWORD_TRIES (GuestPasswords)
        else{
            guestPasswords.check(Target.FEEDBACK , id , password , feedback.getPasswordHash());
        }
        if(markDeleted(id , PostStatus.DELETED_BY_AUTHOR) == 0){
            log.info("Feedback already deleted by another request: feedbackId={}" , id);
            throw new BusinessException(ErrorCode.FEEDBACK_NOT_FOUND);
        }
        log.info("Feedback deleted by author: feedbackId={}" , id);
    }

    // ---- 운영자용 (관리자 API) ----

    // 운영자 삭제도 같은 UPDATE 한 문장 (JM-141). 없거나 이미 지운 피드백이면 FEEDBACK_NOT_FOUND (전과 같다)
    // 작성자가 먼저 지운 피드백은 작성자가 지운 것으로 남는다 (전에는 읽은 줄을 통째로 다시 써서 누가 지웠는지를 덮어쓸 수 있었다)
    public void deleteByAdmin(Long id){
        if(markDeleted(id , PostStatus.DELETED_BY_ADMIN) == 0){
            throw new BusinessException(ErrorCode.FEEDBACK_NOT_FOUND);
        }
        log.info("Admin deleted feedback: feedbackId={}" , id);
    }

    // 처리 상태 바꾸기와 답변 달기. null인 쪽은 건드리지 않는다. 둘 다 없으면 INVALID_REQUEST(400)
    // 답변은 덮어쓰지 않고 한 줄 더 쌓는다 (JM-77): 전에 단 답변은 그대로 남고, 새 답변이 그 아래에 달린다
    @Transactional
    public FeedbackDetail updateByAdmin(Long id , FeedbackProgress progress , String reply){
        boolean hasReply = reply != null && !reply.isBlank();
        if(progress == null && !hasReply){
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }

        Feedback feedback = findActive(id);
        if(progress != null){
            feedback.changeProgress(progress);
        }
        if(hasReply){
            feedbackReplyRepository.save(new FeedbackReply(id , reply.strip()));
        }
        log.info("Admin updated feedback: feedbackId={}, progress={}, replied={}" , id , feedback.getProgress() , hasReply);
        return detailOf(feedback , null);
    }

    // 잘못 단 답변 지우기 (JM-77). 다른 삭제와 같이 상태만 바꾼다: 화면에서는 빠지고 DB에는 남는다.
    // 없는 번호거나 이미 지운 답변이면 FEEDBACK_REPLY_NOT_FOUND(404) → 같은 명령을 두 번 보내도 다른 답변이 지워지지 않는다
    @Transactional
    public void deleteReplyByAdmin(Long replyId){
        FeedbackReply reply = feedbackReplyRepository.findByIdAndStatus(replyId , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.FEEDBACK_REPLY_NOT_FOUND));
        reply.deleteByAdmin();
        log.info("Admin deleted feedback reply: replyId={}, feedbackId={}" , replyId , reply.getFeedbackId());
    }

    private Feedback findActive(Long id){
        return feedbackRepository.findByIdAndStatus(id , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.FEEDBACK_NOT_FOUND));
    }

    // 아직 살아 있는 피드백일 때만 상태와 지운 시각을 바꾸는 짧은 트랜잭션. 바뀐 줄 수를 돌려준다 (0이면 없거나 이미 지운 피드백)
    private int markDeleted(Long id , PostStatus status){
        Integer changed = transactionTemplate.execute(tx -> feedbackRepository.markDeleted(id , status , Instant.now() , PostStatus.ACTIVE));
        return changed == null ? 0 : changed;
    }
}
