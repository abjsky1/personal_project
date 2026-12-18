package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import backend.body.model.repository.BodyCompositionRepository;
import backend.body.model.repository.MemberBodyRepository;
import backend.body.service.BodySheetService;
import backend.comment.model.repository.CommentRepository;
import backend.feedback.model.repository.FeedbackRepository;
import backend.location.model.repository.PostLocationRepository;
import backend.member.model.entity.Member;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.PasswordResetRepository;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import backend.post.service.FeedChanged;
import backend.push.model.repository.MealReminderRepository;
import backend.push.model.repository.MealReminderSendRepository;
import backend.push.model.repository.PushSubscriptionRepository;
import backend.userevent.model.entity.UserEvent;
import backend.userevent.model.entity.UserEventType;
import backend.userevent.model.repository.UserEventRepository;
import backend.userevent.model.vo.Requester;
import backend.userevent.service.UserEventRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 마이페이지의 계정 (기획서 20.10의 11, 12-07 JM-114 넷째 조각): 닉네임, 휴대폰 번호, 비밀번호 바꾸기, 로그인 기록, 다른 기기 로그아웃, 탈퇴
// 값을 바꾼 일은 user_events에 남기고, 바꾼 값(닉네임, 번호)은 남기지 않는다
// 비밀번호를 확인하는 일(바꾸기, 탈퇴)은 로그인과 같은 횟수를 센다 (LoginService.checkPassword)
// 비밀번호를 바꾸거나 회원 줄을 지우는 트랜잭션은 비밀번호 찾기(FindAccountService.changePassword)와 같은 차례로 잠근다:
// 회원 줄, 찾기 줄, 로그인 줄. 둘이 같이 돌아도 회원 줄의 잠금에서 차례를 기다려 서로 멈추지(교착) 않는다
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountService {

    // 닉네임은 하루에 한 번 (운영자 결정 11-29: 마지막으로 바꾼 뒤 24시간)
    public static final Duration NICKNAME_EVERY = Duration.ofDays(1);

    private final MemberRepository memberRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final UserEventRepository userEventRepository;
    // 회원의 글 (JM-115): 닉네임을 바꾸거나 탈퇴할 때 함께 고친다
    private final PostRepository postRepository;
    private final CommentRepository commentRepository;
    private final FeedbackRepository feedbackRepository;
    private final PostLocationRepository postLocationRepository;
    private final MemberBodyRepository memberBodyRepository;
    private final BodyCompositionRepository bodyCompositionRepository;
    // 끼니 알림 (JM-120): 설정, 알림을 받는 기기, 보낸 기록
    private final MealReminderRepository mealReminderRepository;
    private final PushSubscriptionRepository pushSubscriptionRepository;
    private final MealReminderSendRepository mealReminderSendRepository;
    // 결과지 사진의 읽은 값 (JM-119): 서버 메모리에만 있어서 탈퇴하면 따로 지운다
    private final BodySheetService bodySheetService;
    private final LoginService loginService;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final UserEventRecorder userEventRecorder;
    // 닉네임을 바꾸면 피드 카드의 닉네임도 바뀐다고 알린다 (JM-158, FeedChanged). 받는 곳은 첫 화면을 잠깐 들고 있는 FirstPageFeed
    private final ApplicationEventPublisher events;

    public Optional<Member> find(Long memberId){
        return memberRepository.findById(memberId);
    }

    // 다음에 닉네임을 바꿀 수 있는 때. 지금 바꿀 수 있으면 비어 있다
    public static Optional<Instant> nextNicknameChange(Member member , Instant now){
        if(member.getNicknameChangedAt() == null){
            return Optional.empty();
        }
        Instant next = member.getNicknameChangedAt().plus(NICKNAME_EVERY);
        return next.isAfter(now) ? Optional.of(next) : Optional.empty();
    }

    // CHANGED: 바꿨다 / SAME: 지금 닉네임과 같다 / TAKEN: 다른 회원이 쓴다 / TOO_SOON: 바꾼 지 하루가 안 됐다
    public enum NicknameOutcome { CHANGED, SAME, TAKEN, TOO_SOON }

    // 닉네임을 바꾼다. 앞의 닉네임은 바로 다른 사람이 쓸 수 있다 (안, 기획서 20.6). 비회원 글에 쓰인 닉네임이어도 받는다 (운영자 결정 11-29)
    public NicknameOutcome changeNickname(Long memberId , String nickname , Requester requester){
        String name = nickname.strip();
        Optional<Member> found = memberRepository.findById(memberId);
        if(found.isEmpty()){
            return NicknameOutcome.TOO_SOON;
        }
        if(found.get().getNickname().equals(name)){
            return NicknameOutcome.SAME;
        }
        // 글자 규칙이 영문 대소문자를 가리지 않으므로 "Jjik"을 "jjik"으로 바꾸면 자기 줄이 찾아진다. 그때는 다른 회원이 아니다
        Optional<Long> owner = memberRepository.findIdByNickname(name);
        if(owner.isPresent() && !owner.get().equals(memberId)){
            return NicknameOutcome.TAKEN;
        }
        Instant now = Instant.now();
        try{
            // 회원 줄과 그 회원의 글에 보이는 닉네임을 한 트랜잭션에서 바꾼다 (JM-115). 글은 올릴 때의 닉네임을 따로 적어 두어서 함께 고친다
            // 바꾸지 않으면 앞의 닉네임을 다른 회원이 가져갔을 때 내 글이 그 사람의 글처럼 보인다
            Integer changed = transactionTemplate.execute(status -> {
                int rows = memberRepository.changeNickname(memberId , name , now , now.minus(NICKNAME_EVERY));
                if(rows == 1){
                    postRepository.renameMember(memberId , name);
                    // 회원이 단 댓글과 남긴 피드백도 같다 (JM-137)
                    commentRepository.renameMember(memberId , name);
                    feedbackRepository.renameMember(memberId , name);
                }
                return rows;
            });
            if(changed == null || changed == 0){
                return NicknameOutcome.TOO_SOON;
            }
        }catch(DataIntegrityViolationException e){
            // 위에서 본 뒤 같은 닉네임으로 다른 회원이 먼저 바꾸거나 가입했다 (유일 색인이 막는다)
            return NicknameOutcome.TAKEN;
        }catch(PessimisticLockingFailureException e){
            // 막 풀린 닉네임(탈퇴나 닉네임 바꾸기로 지워진 색인 칸이 아직 남아 있을 때)을 두 사람이 같이 가져가려 하면
            // MySQL이 교착으로 보고 한쪽을 되돌린다. 다른 쪽이 가져갔으므로 TAKEN이다 (PR 전 검토 12-07)
            log.info("Member nickname change lost a lock race: memberId={}" , memberId);
            return NicknameOutcome.TAKEN;
        }
        // 닉네임은 위의 트랜잭션으로 이미 DB에 들어갔다
        events.publishEvent(new FeedChanged());
        log.info("Member nickname changed: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.NICKNAME_CHANGE , memberId , requester);
        return NicknameOutcome.CHANGED;
    }

    // 휴대폰 번호를 바꾼다 (숫자만, 빈 값이면 지운다). 같은 번호면 아무것도 하지 않는다. 바꿨으면 true
    public boolean changePhone(Long memberId , String phone , Requester requester){
        String digits = PhoneNumbers.digitsOf(phone);
        Optional<Member> found = memberRepository.findById(memberId);
        if(found.isEmpty() || Objects.equals(found.get().getPhone() , digits)){
            return false;
        }
        memberRepository.changePhone(memberId , digits);
        log.info("Member phone changed: memberId={}, empty={}" , memberId , digits == null);
        userEventRecorder.record(UserEventType.PHONE_CHANGE , memberId , requester);
        return true;
    }

    // DONE: 바꿨다(비밀번호) 또는 지웠다(탈퇴) / WRONG: 지금 비밀번호가 틀렸다 / LOCKED: 막혔다 / CHANGED_MEANWHILE: 맞춰 보는 사이 비밀번호가 바뀌었다
    public enum CheckedOutcome { DONE, WRONG, LOCKED, CHANGED_MEANWHILE }

    // left: WRONG일 때 막히기까지 남은 횟수
    // loginToken, keep: 비밀번호를 바꿨을 때 이 브라우저에 새로 줄 로그인 쿠키 값과 30일 유지인지 (그 밖에는 null, false)
    public record Checked(CheckedOutcome outcome , int left , String loginToken , boolean keep) {

        public Checked(CheckedOutcome outcome , int left){
            this(outcome , left , null , false);
        }
    }

    // 지금 비밀번호를 넣고 새 비밀번호로 바꾼다. 이 회원의 로그인과 비밀번호 찾기를 모두 끊고, 이 브라우저에는 새 로그인을 준다
    // 이 브라우저의 쿠키 값도 새로 바꾼다: 쿠키 값이 새어 나가 남이 같은 값으로 로그인해 있어도 비밀번호를 바꾸면 끊긴다 (PR 전 검토 12-07)
    public Checked changePassword(Long memberId , String loginToken , String current , String password , Requester requester){
        LoginService.Result checked = loginService.checkPassword(memberId , current , requester);
        if(checked.outcome() != LoginService.Outcome.OK){
            return notChecked(checked);
        }
        // 해시는 트랜잭션 밖에서 계산한다 (0.1초쯤 DB 연결을 쥐고 있지 않게)
        String passwordHash = passwordEncoder.encode(password);
        // 새 로그인은 지금 로그인과 같은 길이로 (30일 유지로 로그인했으면 30일)
        boolean keep = MemberTokens.isToken(loginToken) && memberLoginRepository.findByTokenHash(MemberTokens.sha256(loginToken))
                .map(AccountService::isKept).orElse(false);
        String newToken = MemberTokens.newToken();
        Boolean changed = transactionTemplate.execute(status -> {
            if(memberRepository.changePassword(memberId , checked.passwordHash() , passwordHash) == 0){
                return false;
            }
            passwordResetRepository.deleteByMemberId(memberId);
            memberLoginRepository.deleteByMemberId(memberId);
            // 회원 줄을 잠근 채 넣으므로, 그사이 비밀번호 찾기가 새 비밀번호를 정해도 이 줄은 그 뒤에 함께 지워진다
            Instant now = Instant.now();
            memberLoginRepository.save(new MemberLogin(memberId , MemberTokens.sha256(newToken) , now ,
                    now.plus(keep ? LoginService.KEEP : LoginService.SHORT)));
            return true;
        });
        if(!Boolean.TRUE.equals(changed)){
            log.warn("Member password change dropped, password changed meanwhile: memberId={}" , memberId);
            return new Checked(CheckedOutcome.CHANGED_MEANWHILE , 0);
        }
        log.info("Member password changed: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.PASSWORD_CHANGE , memberId , requester);
        return new Checked(CheckedOutcome.DONE , 0 , newToken , keep);
    }

    // 30일 유지로 만든 로그인인지 (12시간 로그인보다 길게 잡혀 있다)
    private static boolean isKept(MemberLogin login){
        return Duration.between(login.getCreatedAt() , login.getExpiresAt()).compareTo(LoginService.SHORT) > 0;
    }

    // 지금 비밀번호를 넣고 탈퇴한다. 회원 줄, 로그인, 비밀번호 찾기를 DB에서 바로 지운다 (5.1절의 예외, 기획서 20.6)
    // 기록(user_events)은 회원 번호와 함께 남는다 (운영자 결정 12-07). 글은 deleteMember에서 (JM-115)
    public Checked withdraw(Long memberId , String password , Requester requester){
        LoginService.Result checked = loginService.checkPassword(memberId , password , requester);
        if(checked.outcome() != LoginService.Outcome.OK){
            return notChecked(checked);
        }
        if(!Boolean.TRUE.equals(transactionTemplate.execute(status -> deleteMember(memberId , checked.passwordHash() , status)))){
            log.warn("Member withdraw dropped, password changed meanwhile: memberId={}" , memberId);
            return new Checked(CheckedOutcome.CHANGED_MEANWHILE , 0);
        }
        bodySheetService.forget(memberId);
        log.info("Member withdrew: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.WITHDRAW , memberId , requester);
        return new Checked(CheckedOutcome.DONE , 0);
    }

    // 회원 줄을 먼저 지운다 (잠그는 차례는 비밀번호 찾기와 같다). 맞춰 본 뒤 비밀번호가 바뀌었으면 아무것도 지우지 않는다
    private boolean deleteMember(Long memberId , String checkedHash , TransactionStatus status){
        if(memberRepository.deleteIfPasswordIs(memberId , checkedHash) == 0){
            return false;
        }
        passwordResetRepository.deleteByMemberId(memberId);
        memberLoginRepository.deleteByMemberId(memberId);
        // 몸 정보 (JM-116, 기획서 20.6): DB에서 바로 지운다. 저장 중이던 몸 정보(BodyService.save)는 회원 줄을 먼저 잠그므로 이 앞에서 끝나 있다
        memberBodyRepository.deleteOf(memberId);
        // 체성분 측정 (JM-118): 몸 정보와 같이 DB에서 바로 지운다. 저장 중이던 측정(BodyCompService.save)도 회원 줄을 먼저 잠근다
        bodyCompositionRepository.deleteAllOf(memberId);
        // 끼니 알림 (JM-120): 설정과 기기(푸시 주소와 열쇠), 보낸 기록을 DB에서 바로 지운다. 저장 중이던 설정과 기기도 회원 줄을 먼저 잠근다
        mealReminderRepository.deleteOf(memberId);
        pushSubscriptionRepository.deleteAllOf(memberId);
        mealReminderSendRepository.deleteOf(memberId);
        // 글 (JM-115, 기획서 20.6): 회원 번호를 비우기 전에 그 회원의 글 위치를 모두 지운다 (PostLocationRepository).
        // 나만 보기 글은 작성자가 지운 글로 바꾼다 (주인이 없어지면 아무도 볼 수 없는 글이라서).
        // 남는 공개 글은 회원 번호를 비운다 (닉네임은 올린 때의 것이 남는다). 그 글은 이제 아무도 고치거나 지울 수 없다 (운영자는 지운다)
        postLocationRepository.deleteAllOfMember(memberId);
        int deleted = postRepository.deletePrivateByMember(memberId , PostStatus.ACTIVE , PostStatus.DELETED_BY_AUTHOR , Instant.now());
        int detached = postRepository.detachMember(memberId);
        log.info("Member posts on withdraw: memberId={}, privateDeleted={}, detached={}" , memberId , deleted , detached);
        // 댓글과 피드백 (JM-137): 회원 번호만 비우고 남긴다 (탈퇴 화면이 알리는 "남는 것"). 그 뒤로는 운영자만 지운다
        int comments = commentRepository.detachMember(memberId);
        int feedbacks = feedbackRepository.detachMember(memberId);
        log.info("Member comments and feedbacks on withdraw: memberId={}, comments={}, feedbacks={}" , memberId , comments , feedbacks);
        return true;
    }

    private static Checked notChecked(LoginService.Result checked){
        return checked.outcome() == LoginService.Outcome.LOCKED
                ? new Checked(CheckedOutcome.LOCKED , 0)
                : new Checked(CheckedOutcome.WRONG , checked.left());
    }

    // 이 브라우저(loginToken)만 남기고 다른 로그인을 모두 끝낸다. 끊은 수를 돌려준다
    public int logoutOthers(Long memberId , String loginToken , Requester requester){
        int ended = memberLoginRepository.deleteOthers(memberId , MemberTokens.sha256(loginToken) , Instant.now());
        if(ended > 0){
            log.info("Member logged out others: memberId={}, ended={}" , memberId , ended);
            userEventRecorder.record(UserEventType.LOGOUT_OTHERS , memberId , requester);
        }
        return ended;
    }

    // 지금 살아 있는 로그인 수 (이 브라우저 포함)
    public long aliveLogins(Long memberId){
        return memberLoginRepository.countAlive(memberId , Instant.now());
    }

    // 내 로그인 기록: 최근 50줄
    public List<UserEvent> records(Long memberId){
        return userEventRepository.findTop50ByMemberIdOrderByCreatedAtDescIdDesc(memberId);
    }
}
