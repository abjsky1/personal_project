package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import backend.member.model.entity.Member;
import backend.member.model.entity.PasswordReset;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.PasswordCodeTryRepository;
import backend.member.model.repository.PasswordResetRepository;
import backend.userevent.model.entity.UserEventType;
import backend.userevent.model.vo.Requester;
import backend.userevent.service.UserEventRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 아이디 찾기와 비밀번호 찾기 (기획서 20.7)
// 어떤 이메일이나 아이디가 가입했는지 알아내지 못하게, 화면은 맞는 계정이 있든 없든 같고 메일은 언제나 한 통 간다.
// 맞는 계정이 있으면 아이디나 코드를, 없으면 맞는 계정이 없다는 안내를 보낸다 (가입의 sendAlreadyMember와 같은 방식).
// 없을 때 메일을 보내지 않으면 SES를 부르는 0.15초쯤만큼 답이 빨라져서, 걸리는 시간으로 가입 여부가 드러난다
// 비밀번호 찾기의 코드 규칙(10분, 5번, 1분 뒤 다시 받기, 5통)은 가입과 같다 (SignupService의 값을 쓴다)
// 그 위에 같은 이메일의 코드를 넣는 횟수를 하루로도 센다: IP마다 10번, 이메일 전체로 30번 (운영자 결정 12-08, PasswordCodeTry).
// 코드 하나에 5번이어도 찾기를 새로 시작하면 새 코드라, 전에는 메일 한도(이메일마다 하루 10통)만큼 하루 50번을 넣어 볼 수 있었고
// 그 한도는 앱 메모리에 있어 배포하면 50번이 더 생겼다. 지금은 DB에 세어 남이 한 계정의 코드를 맞힐 확률이 하루 30 / 100만 안쪽이다.
// IP마다 따로 세는 까닭: 이메일 전체 한도 하나뿐이면 남이 그 한도를 다 써서 주인이 그날 코드를 넣지 못하게 할 수 있다
@Slf4j
@Service
@RequiredArgsConstructor
public class FindAccountService {

    // 코드를 맞힌 뒤 새 비밀번호를 정할 수 있는 시간
    static final Duration VERIFIED_LIFE = Duration.ofMinutes(10);

    // 같은 이메일의 코드를 하루에 넣는 횟수: IP마다, 이메일 전체로
    public static final int CODE_TRIES_PER_EMAIL_IP_PER_DAY = 10;
    public static final int CODE_TRIES_PER_EMAIL_PER_DAY = 30;
    // 이메일 전체를 세는 줄의 ip 칸
    private static final String ALL_IPS = "";

    private final MemberRepository memberRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final PasswordCodeTryRepository passwordCodeTryRepository;
    private final PasswordEncoder passwordEncoder;
    private final MemberLimiter memberLimiter;
    private final ObjectProvider<MemberMailer> mailer;
    private final TransactionTemplate transactionTemplate;
    private final UserEventRecorder userEventRecorder;

    // 아이디 찾기: 메일을 보냈으면 true, 메일 횟수 제한에 걸렸으면 false
    // 횟수 제한을 회원을 찾기 전에 본다: 걸리는지 아닌지로 가입 여부가 드러나지 않게
    public boolean findId(String email , String ip){
        String address = normalize(email);
        if(!memberLimiter.tryMail(ip , address)){
            log.warn("Find id mail limited");
            return false;
        }
        Optional<Member> member = memberRepository.findByEmail(address);
        if(member.isPresent()){
            mailer.getObject().sendLoginId(address , member.get().getLoginId());
        }
        else{
            mailer.getObject().sendNoAccountForId(address);
        }
        return true;
    }

    // STARTED: 메일을 보냈다 / TOO_MANY: 메일 횟수 제한
    public enum StartOutcome { STARTED, TOO_MANY }

    // ticket: STARTED일 때만. 쿠키(jm_reset)에 넣을 찾기표
    public record Start(StartOutcome outcome , String ticket) {
    }

    // 비밀번호 찾기를 시작한다. 아이디와 이메일이 둘 다 맞는 회원에게만 코드가 가고, 아니면 넣은 이메일로 맞는 계정이 없다는 안내가 간다.
    // 어느 쪽이든 찾기 줄을 만들고 같은 코드 화면으로 간다 (PasswordReset)
    public Start startPasswordFind(String loginId , String email , Requester requester){
        String id = loginId == null ? "" : loginId.strip().toLowerCase(Locale.ROOT);
        String address = normalize(email);
        if(!memberLimiter.tryMail(requester.ip() , address)){
            log.warn("Password find mail limited");
            return new Start(StartOutcome.TOO_MANY , null);
        }
        Long memberId = memberRepository.findByLoginId(id).filter(member -> member.getEmail().equals(address)).map(Member::getId)
                .orElse(null);

        String ticket = MemberTokens.newToken();
        String code = MemberTokens.newCode();
        Instant now = Instant.now();
        passwordResetRepository.save(new PasswordReset(MemberTokens.sha256(ticket) , memberId , address , codeHash(ticket , code) , now ,
                now.plus(SignupService.CODE_LIFE)));
        send(memberId , address , code);
        userEventRecorder.record(UserEventType.PASSWORD_FIND , memberId , requester);
        return new Start(StartOutcome.STARTED , ticket);
    }

    // 진행 중인 비밀번호 찾기 (코드 화면에 이메일을 보여 줄 때)
    public Optional<PasswordReset> find(String ticket){
        return MemberTokens.isToken(ticket) ? passwordResetRepository.findByTicketHash(MemberTokens.sha256(ticket)) : Optional.empty();
    }

    // 이 찾기가 어디까지 왔는지
    // CODE: 코드를 넣을 차례 / NEW_PASSWORD: 코드를 맞혀서 새 비밀번호를 정할 차례 / EXPIRED: 코드를 맞힌 지 10분이 지났다 / NONE: 진행 중인 찾기가 없다
    public enum Step { CODE, NEW_PASSWORD, EXPIRED, NONE }

    public Step stepOf(String ticket){
        return find(ticket).map(FindAccountService::stepOf).orElse(Step.NONE);
    }

    private static Step stepOf(PasswordReset reset){
        if(reset.getVerifiedAt() == null){
            return Step.CODE;
        }
        return reset.getVerifiedAt().plus(VERIFIED_LIFE).isAfter(Instant.now()) ? Step.NEW_PASSWORD : Step.EXPIRED;
    }

    // DONE: 코드를 맞혔다 (새 비밀번호 화면으로) / WRONG: 코드가 다르다 / USED_UP: 5번 틀렸거나 10분이 지났다
    // LIMITED: 이 이메일의 코드를 오늘 넣을 수 있는 횟수를 다 썼다 / NONE: 진행 중인 찾기가 없다
    public enum ConfirmOutcome { DONE, WRONG, USED_UP, LIMITED, NONE }

    // ticket: 코드를 맞혀서 찾기표를 새로 바꿨을 때만. 부른 쪽이 쿠키(jm_reset)를 이 값으로 바꾼다
    public record Confirm(ConfirmOutcome outcome , int triesLeft , String ticket) {
    }

    // 코드를 확인한다. 맞으면 새 비밀번호를 정할 수 있게 표시만 하고, 비밀번호는 둘째 화면에서 바꾼다
    // ip: 코드를 넣은 곳 (하루 횟수를 IP마다 센다)
    public Confirm confirm(String ticket , String code , String ip){
        Optional<PasswordReset> found = find(ticket);
        if(found.isEmpty()){
            return new Confirm(ConfirmOutcome.NONE , 0 , null);
        }
        PasswordReset reset = found.get();
        // 이미 맞혔다 (확인 단추를 두 번 눌렀거나 뒤로 가기로 돌아와 다시 넣었다)
        if(reset.getVerifiedAt() != null){
            return new Confirm(ConfirmOutcome.DONE , 0 , null);
        }
        // 대 보는 횟수를 먼저 쓰고 나서 비교한다 (SignupService.confirm과 같다)
        if(passwordResetRepository.takeAttempt(reset.getId() , reset.getCodeHash() , SignupService.MAX_ATTEMPTS , Instant.now()) == 0){
            return new Confirm(ConfirmOutcome.USED_UP , 0 , null);
        }
        // 하루 횟수도 비교하기 전에 센다. 맞는 회원이 없는 찾기도 같이 센다 (걸리는지로 아이디와 이메일이 맞는지 드러나지 않게)
        if(!takeDailyTry(reset.getEmail() , ip)){
            log.warn("Password code tries limited");
            return new Confirm(ConfirmOutcome.LIMITED , 0 , null);
        }
        String given = code == null ? "" : code.strip();
        boolean right = MemberTokens.same(codeHash(ticket , given) , reset.getCodeHash());
        // 맞는 회원이 없는 찾기는 코드를 보내지 않았다. 우연히 맞혀도 틀린 것으로 한다 (새 비밀번호를 정할 회원이 없다)
        if(!right || reset.getMemberId() == null){
            int left = Math.max(0 , SignupService.MAX_ATTEMPTS - reset.getAttempts() - 1);
            return new Confirm(left == 0 ? ConfirmOutcome.USED_UP : ConfirmOutcome.WRONG , left , null);
        }
        // 맞히면 찾기표를 새로 바꾼다: 남이 이 브라우저에 미리 심어 둔 찾기표(https가 아닌 곳에서 쿠키를 심는 경우)로는
        // 코드를 맞힌 뒤의 새 비밀번호 화면을 열 수 없게
        String newTicket = MemberTokens.newToken();
        if(passwordResetRepository.markVerified(reset.getId() , MemberTokens.sha256(newTicket) , Instant.now()) == 0){
            // 같이 온 다른 요청(두 번 누름)이 먼저 맞히고 찾기표를 바꿨다. 그쪽 답이 쿠키를 바꾼다
            return new Confirm(ConfirmOutcome.DONE , 0 , null);
        }
        return new Confirm(ConfirmOutcome.DONE , 0 , newTicket);
    }

    // SENT: 다시 보냈다 / WAIT: 1분이 안 됐다 / TOO_MANY: 횟수를 다 썼다 / NONE: 코드를 넣을 차례인 찾기가 없다
    public enum ResendOutcome { SENT, WAIT, TOO_MANY, NONE }

    // 코드를 다시 보낸다. 앞의 코드는 쓸 수 없게 된다. 맞는 계정이 없는 찾기는 안내를 다시 보낸다 (걸리는 시간이 같게)
    public ResendOutcome resend(String ticket , String ip){
        Optional<PasswordReset> found = find(ticket);
        if(found.isEmpty() || found.get().getVerifiedAt() != null){
            return ResendOutcome.NONE;
        }
        PasswordReset reset = found.get();
        Instant now = Instant.now();
        if(reset.getSends() >= SignupService.MAX_SENDS){
            return ResendOutcome.TOO_MANY;
        }
        if(reset.getCodeSentAt().isAfter(now.minus(SignupService.RESEND_AFTER))){
            return ResendOutcome.WAIT;
        }
        if(!memberLimiter.tryMail(ip , reset.getEmail())){
            log.warn("Password find mail limited");
            return ResendOutcome.TOO_MANY;
        }
        String code = MemberTokens.newCode();
        // 두 번 눌러 같이 온 요청은 한쪽만 바꾼다 (바꾼 쪽의 코드만 메일로 간다)
        if(passwordResetRepository.renewCode(reset.getId() , codeHash(ticket , code) , now , now.plus(SignupService.CODE_LIFE) ,
                now.minus(SignupService.RESEND_AFTER) , SignupService.MAX_SENDS) == 0){
            return ResendOutcome.WAIT;
        }
        send(reset.getMemberId() , reset.getEmail() , code);
        return ResendOutcome.SENT;
    }

    // 새 비밀번호를 정한다. 정했으면 회원 번호를 돌려주고, 정할 차례가 아니면 비어 있다 (부른 쪽은 stepOf로 다시 보고 알맞은 화면으로 보낸다)
    // 바꾸면 그 회원의 로그인을 모두 끊는다: 비밀번호를 알아낸 남이 로그인해 둔 기기도 끊긴다. 이 브라우저의 로그인은 부른 쪽이 새로 만든다
    public Optional<Long> reset(String ticket , String password , Requester requester){
        Optional<PasswordReset> found = find(ticket);
        if(found.isEmpty() || stepOf(found.get()) != Step.NEW_PASSWORD || found.get().getMemberId() == null){
            return Optional.empty();
        }
        PasswordReset reset = found.get();
        // 해시는 트랜잭션 밖에서 계산한다 (0.1초쯤 DB 연결을 쥐고 있지 않게. LoginService와 같다)
        String passwordHash = passwordEncoder.encode(password);
        if(!Boolean.TRUE.equals(transactionTemplate.execute(status -> changePassword(reset , passwordHash , status)))){
            return Optional.empty();
        }
        log.info("Member password reset: memberId={}" , reset.getMemberId());
        userEventRecorder.record(UserEventType.PASSWORD_RESET , reset.getMemberId() , requester);
        return Optional.of(reset.getMemberId());
    }

    // 한 트랜잭션 안에서: 비밀번호를 바꾸고, 이 찾기 줄을 지우고, 그 회원의 다른 찾기와 로그인을 모두 지운다
    // 회원 줄을 먼저 바꾼다: 같은 회원의 찾기 둘(두 번 누름, 또는 다른 브라우저에서 시작한 것)이 같이 끝나도
    // 회원 줄의 잠금에서 차례로 줄을 서서 서로 기다리다 멈추지(교착) 않는다.
    // 뒤에 온 쪽은 앞쪽이 자기 찾기 줄까지 지운 것을 보고(0) 되돌린다: 비밀번호는 먼저 끝난 쪽의 것으로 남는다
    private boolean changePassword(PasswordReset reset , String passwordHash , TransactionStatus status){
        // 0이면 그사이 회원이 없어졌다 (탈퇴는 다음 조각)
        if(memberRepository.resetPassword(reset.getMemberId() , passwordHash) == 0){
            return false;
        }
        if(passwordResetRepository.deleteOne(reset.getId()) == 0){
            status.setRollbackOnly();
            return false;
        }
        passwordResetRepository.deleteByMemberId(reset.getMemberId());
        memberLoginRepository.deleteByMemberId(reset.getMemberId());
        return true;
    }

    // 새 비밀번호 화면에 보여 줄 아이디 (비밀번호 관리자가 어느 계정의 비밀번호인지 알게). 정할 차례인 찾기가 아니면 비어 있다
    public Optional<String> loginIdOf(String ticket){
        return find(ticket).filter(reset -> stepOf(reset) == Step.NEW_PASSWORD).map(PasswordReset::getMemberId)
                .flatMap(memberRepository::findById).map(Member::getLoginId);
    }

    // 코드를 맞힌 지 10분이 지난 찾기를 지운다 (처음부터 다시 하게)
    public void forget(String ticket){
        find(ticket).ifPresent(reset -> passwordResetRepository.deleteOne(reset.getId()));
    }

    // 이 이메일의 코드를 오늘 한 번 더 넣어도 되는지. IP의 줄을 먼저 세고, 그 한도 안일 때만 이메일 전체의 줄을 센다
    // (IP 한도에 걸린 사람이 이메일 전체 한도를 쓰지 못하게. MemberLimiter.tryMail과 같은 차례)
    private boolean takeDailyTry(String email , String ip){
        Instant now = Instant.now();
        Instant dayAgo = now.minus(Duration.ofDays(1));
        String from = ip == null ? "unknown" : ip;
        passwordCodeTryRepository.count(email , from , now , dayAgo);
        if(passwordCodeTryRepository.triesOf(email , from) > CODE_TRIES_PER_EMAIL_IP_PER_DAY){
            return false;
        }
        passwordCodeTryRepository.count(email , ALL_IPS , now , dayAgo);
        return passwordCodeTryRepository.triesOf(email , ALL_IPS) <= CODE_TRIES_PER_EMAIL_PER_DAY;
    }

    private void send(Long memberId , String email , String code){
        MemberMailer sender = mailer.getObject();
        if(memberId != null){
            sender.sendPasswordCode(email , code);
        }
        else{
            sender.sendNoAccountForPassword(email);
        }
    }

    private static String normalize(String email){
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    // 찾기표(쿠키에만 있는 값)와 함께 해시한다 (SignupService.codeHash와 같다)
    private static String codeHash(String ticket , String code){
        return MemberTokens.sha256(ticket + ":" + code);
    }
}
