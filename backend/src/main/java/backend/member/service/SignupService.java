package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import backend.member.model.dto.SignupForm;
import backend.member.model.entity.Member;
import backend.member.model.entity.PendingSignup;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.PendingSignupRepository;
import backend.userevent.model.entity.UserEventType;
import backend.userevent.model.vo.Requester;
import backend.userevent.service.UserEventRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 가입: 입력값을 받아 이메일로 6자리 코드를 보내고, 코드가 맞으면 회원을 만든다 (기획서 20.7)
@Slf4j
@Service
@RequiredArgsConstructor
public class SignupService {

    static final Duration CODE_LIFE = Duration.ofMinutes(10);
    static final int MAX_ATTEMPTS = 5;
    // 코드를 다시 받을 수 있는 간격과, 한 가입에서 보내는 횟수 (처음 한 번 포함)
    static final Duration RESEND_AFTER = Duration.ofMinutes(1);
    static final int MAX_SENDS = 5;

    private final MemberRepository memberRepository;
    private final PendingSignupRepository pendingSignupRepository;
    private final PasswordEncoder passwordEncoder;
    private final MemberLimiter memberLimiter;
    private final ObjectProvider<MemberMailer> mailer;
    private final TransactionTemplate transactionTemplate;
    private final UserEventRecorder userEventRecorder;
    private final EmailCodeTries emailCodeTries;

    // STARTED: 코드를 보냈다 / TAKEN_ID, TAKEN_NICKNAME: 다른 회원이 쓰고 있다 / TOO_MANY: 이 IP의 가입 시작 횟수나 메일 횟수 제한 (MemberLimiter)
    public enum StartOutcome { STARTED, TAKEN_ID, TAKEN_NICKNAME, TOO_MANY }

    // ticket: STARTED일 때만. 쿠키(jm_signup)에 넣을 가입표
    public record Start(StartOutcome outcome , String ticket) {
    }

    // DONE: 가입이 끝났다 / WRONG: 코드가 다르다 / USED_UP: 5번 틀렸거나 10분이 지났다(다시 받으면 된다)
    // LIMITED: 이 이메일의 코드를 오늘 넣을 수 있는 횟수를 다 썼다 (EmailCodeTries)
    // TAKEN: 그사이 다른 사람이 같은 아이디나 닉네임이나 이메일로 가입했다 / NONE: 이 브라우저에 진행 중인 가입이 없다
    public enum ConfirmOutcome { DONE, WRONG, USED_UP, LIMITED, TAKEN, NONE }

    public record Confirm(ConfirmOutcome outcome , Long memberId , int triesLeft) {
    }

    // SENT: 다시 보냈다 / WAIT: 1분이 안 됐다 / TOO_MANY: 횟수를 다 썼다 / NONE: 진행 중인 가입이 없다
    public enum ResendOutcome { SENT, WAIT, TOO_MANY, NONE }

    // 가입을 시작한다. form은 검사(@Valid)를 통과한 값이다
    // 이미 가입한 이메일이어도 화면에서는 똑같이 "코드를 보냈습니다"로 간다: 어떤 이메일이 가입했는지 알아내지 못하게 한다.
    // 그 메일함에는 코드 대신 "이미 가입한 이메일"이라는 메일이 간다. 아이디와 닉네임은 겹치면 바꿔야 하므로 알려 준다
    public Start start(SignupForm form , String ip){
        String email = form.getEmail().strip().toLowerCase(Locale.ROOT);
        String nickname = form.getNickname().strip();
        // 아이디와 닉네임이 있는지 보기 전에 이 IP의 가입 시작을 센다 (JM-156): 한 IP가 어떤 아이디가 있는지를 끝없이 물어보지 못하게.
        // 걸리면 메일 한도와 같은 답이다 (웹과 앱의 문구도 같다)
        // 메일 한도를 여기로 당기지 않는다: 아이디가 겹쳐 고쳐 넣을 때마다 그 사람의 메일 몫이 줄어든다
        if(!memberLimiter.trySignupStart(ip)){
            log.warn("Signup starts limited");
            return new Start(StartOutcome.TOO_MANY , null);
        }
        if(memberRepository.existsByLoginId(form.getLoginId())){
            return new Start(StartOutcome.TAKEN_ID , null);
        }
        if(memberRepository.existsByNickname(nickname)){
            return new Start(StartOutcome.TAKEN_NICKNAME , null);
        }
        if(!memberLimiter.tryMail(ip , email)){
            log.warn("Signup mail limited");
            return new Start(StartOutcome.TOO_MANY , null);
        }

        String ticket = MemberTokens.newToken();
        String code = MemberTokens.newCode();
        Instant now = Instant.now();
        pendingSignupRepository.save(new PendingSignup(MemberTokens.sha256(ticket) , form.getLoginId() , email ,
                passwordEncoder.encode(form.getPassword()) , nickname , codeHash(ticket , code) , now , now.plus(CODE_LIFE)));
        send(email , code);
        return new Start(StartOutcome.STARTED , ticket);
    }

    // 진행 중인 가입 (코드 화면에 이메일을 보여 줄 때)
    public Optional<PendingSignup> find(String ticket){
        return MemberTokens.isToken(ticket) ? pendingSignupRepository.findByTicketHash(MemberTokens.sha256(ticket)) : Optional.empty();
    }

    // 코드를 확인하고 회원을 만든다. 회원이 되면 IP와 함께 user_events에 한 줄 남긴다 (requester: 기록에 남길 IP와 User-Agent)
    public Confirm confirm(String ticket , String code , Requester requester){
        Optional<PendingSignup> found = find(ticket);
        if(found.isEmpty()){
            return new Confirm(ConfirmOutcome.NONE , null , 0);
        }
        PendingSignup pending = found.get();
        // 대 보는 횟수를 먼저 쓰고 나서 비교한다 (LoginService의 takeAttempt와 같다)
        if(pendingSignupRepository.takeAttempt(pending.getId() , pending.getCodeHash() , MAX_ATTEMPTS , Instant.now()) == 0){
            return new Confirm(ConfirmOutcome.USED_UP , null , 0);
        }
        // 이 이메일의 코드를 오늘 넣은 횟수도 비교하기 전에 센다 (비밀번호 찾기 코드와 함께, EmailCodeTries).
        // 이미 가입한 이메일의 가입도 같이 센다 (걸리는지로 가입 여부가 드러나지 않게)
        if(!emailCodeTries.take(pending.getEmail() , requester.ip())){
            log.warn("Signup code tries limited");
            return new Confirm(ConfirmOutcome.LIMITED , null , 0);
        }
        String given = code == null ? "" : code.strip();
        // 이미 가입한 이메일에는 코드를 보내지 않았으므로, 맞는 코드를 대는 일이 없다 (맞혀도 아래에서 members의 유일 조건이 막는다)
        if(!MemberTokens.same(codeHash(ticket , given) , pending.getCodeHash())){
            int left = Math.max(0 , MAX_ATTEMPTS - pending.getAttempts() - 1);
            return new Confirm(left == 0 ? ConfirmOutcome.USED_UP : ConfirmOutcome.WRONG , null , left);
        }

        Long memberId;
        try{
            memberId = transactionTemplate.execute(status -> createMember(pending));
        }catch(DataIntegrityViolationException | PessimisticLockingFailureException e){
            // 아이디, 이메일, 닉네임 가운데 하나를 그사이 다른 사람이 가져갔다 (members의 유일 조건)
            // 탈퇴나 닉네임 바꾸기로 막 풀린 값을 두 사람이 같이 가져가려 하면 MySQL이 교착으로 한쪽을 되돌린다. 그때도 다른 쪽이 가져갔다 (12-07)
            pendingSignupRepository.deleteOne(pending.getId());
            return new Confirm(ConfirmOutcome.TAKEN , null , 0);
        }
        if(memberId == null){
            return new Confirm(ConfirmOutcome.NONE , null , 0);
        }
        log.info("Member signed up: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.SIGNUP , memberId , requester);
        return new Confirm(ConfirmOutcome.DONE , memberId , 0);
    }

    // 한 트랜잭션 안에서: 대기 줄을 지우고 회원을 만든다. 단추를 두 번 눌러 두 요청이 같이 와도 줄을 지운 쪽만 회원을 만든다
    private Long createMember(PendingSignup pending){
        if(pendingSignupRepository.deleteOne(pending.getId()) == 0){
            return null;
        }
        return memberRepository.saveAndFlush(
                new Member(pending.getLoginId() , pending.getEmail() , pending.getPasswordHash() , pending.getNickname())).getId();
    }

    // 코드를 다시 보낸다. 앞의 코드는 쓸 수 없게 된다
    public ResendOutcome resend(String ticket , String ip){
        Optional<PendingSignup> found = find(ticket);
        if(found.isEmpty()){
            return ResendOutcome.NONE;
        }
        PendingSignup pending = found.get();
        Instant now = Instant.now();
        if(pending.getSends() >= MAX_SENDS){
            return ResendOutcome.TOO_MANY;
        }
        if(pending.getCodeSentAt().isAfter(now.minus(RESEND_AFTER))){
            return ResendOutcome.WAIT;
        }
        if(!memberLimiter.tryMail(ip , pending.getEmail())){
            log.warn("Signup mail limited");
            return ResendOutcome.TOO_MANY;
        }
        String code = MemberTokens.newCode();
        // 두 번 눌러 같이 온 요청은 한쪽만 바꾼다 (바꾼 쪽의 코드만 메일로 간다)
        if(pendingSignupRepository.renewCode(pending.getId() , codeHash(ticket , code) , now , now.plus(CODE_LIFE) ,
                now.minus(RESEND_AFTER) , MAX_SENDS) == 0){
            return ResendOutcome.WAIT;
        }
        send(pending.getEmail() , code);
        return ResendOutcome.SENT;
    }

    private void send(String email , String code){
        MemberMailer sender = mailer.getObject();
        if(memberRepository.existsByEmail(email)){
            sender.sendAlreadyMember(email);
        }
        else{
            sender.sendSignupCode(email , code);
        }
    }

    // 가입표(쿠키에만 있는 값)와 함께 해시한다
    private static String codeHash(String ticket , String code){
        return MemberTokens.sha256(ticket + ":" + code);
    }
}
