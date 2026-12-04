package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import backend.member.model.dto.LoginMember;
import backend.member.model.entity.Member;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.userevent.model.entity.UserEventType;
import backend.userevent.model.vo.Requester;
import backend.userevent.service.UserEventRecorder;
import lombok.extern.slf4j.Slf4j;

// 로그인, 로그아웃, 지금 누가 로그인했는지 (기획서 20.7)
// 로그인, 틀림, 막힘, 로그아웃은 IP와 함께 user_events에 한 줄씩 남긴다 (UserEventRecorder, 기획서 20.7의 "로그")
// 이 클래스에 @Transactional을 붙이지 않는다: 비밀번호 해시(0.1초쯤)를 계산하는 동안 DB 연결을 쥐고 있지 않게, 저장소 메서드마다 짧게 끝낸다
@Slf4j
@Service
public class LoginService {

    // 로그인 유지를 켠 로그인의 길이 / 끈 로그인의 길이 (쿠키는 브라우저를 닫을 때 사라지고, 서버에서도 이만큼만 인정한다)
    public static final Duration KEEP = Duration.ofDays(30);
    public static final Duration SHORT = Duration.ofHours(12);

    // 이어서 10번 틀리면 새 비밀번호를 정할 때까지 비밀번호 로그인을 막는다 (운영자 결정 12-04: 잠깐 잠그는 시간은 두지 않는다)
    // 이미 로그인한 기기는 그대로 쓴다: 남이 일부러 틀려도 주인이 쫓겨나지 않게
    public static final int MAX_FAILURES = 10;
    // 남은 횟수가 이만큼 이하면 화면에 알린다
    public static final int WARN_LEFT = 3;

    private final MemberRepository memberRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final PasswordEncoder passwordEncoder;
    private final MemberMailer mailer;
    private final UserEventRecorder userEventRecorder;
    // 없는 아이디일 때 대신 비교하는 해시: 있는 아이디와 걸리는 시간이 같아야 아이디가 있는지 시간으로 알아내지 못한다
    private final String nobodyHash;

    // MemberMailer는 회원 기능이 켜졌을 때만 있다 (꺼져 있으면 로그인 화면이 404라 이 서비스도 불리지 않는다)
    public LoginService(MemberRepository memberRepository , MemberLoginRepository memberLoginRepository , PasswordEncoder passwordEncoder ,
            ObjectProvider<MemberMailer> mailer , UserEventRecorder userEventRecorder){
        this.memberRepository = memberRepository;
        this.memberLoginRepository = memberLoginRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailer = mailer.getIfAvailable();
        this.userEventRecorder = userEventRecorder;
        this.nobodyHash = passwordEncoder.encode(MemberTokens.newToken());
    }

    public enum Outcome { OK, WRONG, LOCKED }

    // memberId: OK일 때만. 로그인을 만드는 것(start)은 부른 쪽이 이 브라우저의 앞 로그인을 끝낸 뒤에 한다 (기록이 로그아웃, 로그인 차례로 남게)
    // left: WRONG일 때 막히기까지 남은 횟수. 없는 아이디면 알 수 없어서 -1
    public record Result(Outcome outcome , Long memberId , int left) {
    }

    // 아이디와 비밀번호를 확인한다. requester: 기록에 남길 IP와 User-Agent
    public Result login(String loginId , String password , Requester requester){
        String id = loginId == null ? "" : loginId.strip().toLowerCase(Locale.ROOT);
        String given = password == null ? "" : password;

        Optional<Member> found = memberRepository.findByLoginId(id);
        if(found.isEmpty()){
            passwordEncoder.matches(given , nobodyHash);
            // 넣은 아이디는 남기지 않는다 (남의 아이디나 비밀번호를 아이디 칸에 잘못 넣는 일이 있다)
            userEventRecorder.record(UserEventType.LOGIN_WRONG , null , requester);
            return new Result(Outcome.WRONG , null , -1);
        }
        Member member = found.get();
        if(memberRepository.takeAttempt(member.getId() , MAX_FAILURES) == 0){
            log.warn("Member login refused, blocked: memberId={}" , member.getId());
            userEventRecorder.record(UserEventType.LOGIN_REFUSED , member.getId() , requester);
            return new Result(Outcome.LOCKED , null , 0);
        }
        if(!passwordEncoder.matches(given , member.getPasswordHash())){
            // 열 번째로 틀린 요청 하나만 막은 때를 적고 메일을 보낸다. 같이 온 다른 요청은 막혔다는 답만 받는다
            if(memberRepository.lockIfUsedUp(member.getId() , Instant.now() , MAX_FAILURES) == 1){
                log.warn("Member login blocked after {} failures: memberId={}" , MAX_FAILURES , member.getId());
                userEventRecorder.record(UserEventType.LOGIN_BLOCKED , member.getId() , requester);
                mailer.sendLoginBlocked(member.getEmail());
                return new Result(Outcome.LOCKED , null , 0);
            }
            int left = MAX_FAILURES - memberRepository.failedLoginsOf(member.getId());
            log.warn("Member login failed: memberId={}, left={}" , member.getId() , left);
            userEventRecorder.record(UserEventType.LOGIN_WRONG , member.getId() , requester);
            return left <= 0 ? new Result(Outcome.LOCKED , null , 0) : new Result(Outcome.WRONG , null , left);
        }
        memberRepository.loginSucceeded(member.getId() , Instant.now());
        return new Result(Outcome.OK , member.getId() , MAX_FAILURES);
    }

    // 로그인을 하나 만들고 쿠키에 넣을 값을 돌려준다 (가입을 마친 바로 뒤에도 부른다)
    public String start(Long memberId , boolean keep , Requester requester){
        String token = MemberTokens.newToken();
        Instant now = Instant.now();
        memberLoginRepository.save(new MemberLogin(memberId , MemberTokens.sha256(token) , now , now.plus(keep ? KEEP : SHORT)));
        log.info("Member logged in: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.LOGIN , memberId , requester);
        return token;
    }

    // 쿠키 값으로 로그인한 회원을 찾는다
    public Optional<LoginMember> find(String token){
        if(!MemberTokens.isToken(token)){
            return Optional.empty();
        }
        return memberLoginRepository.findLoginMember(MemberTokens.sha256(token) , Instant.now());
    }

    // 이 브라우저의 로그인만 끝낸다. 다른 기기의 로그인은 그대로다
    // 누구의 로그인이었는지 먼저 찾아 두었다가, 실제로 지웠을 때만 남긴다 (끝난 로그인이나 엉뚱한 쿠키는 남기지 않는다)
    public void logout(String token , Requester requester){
        if(!MemberTokens.isToken(token)){
            return;
        }
        String tokenHash = MemberTokens.sha256(token);
        Optional<LoginMember> who = memberLoginRepository.findLoginMember(tokenHash , Instant.now());
        if(memberLoginRepository.deleteByTokenHash(tokenHash) == 1 && who.isPresent()){
            userEventRecorder.record(UserEventType.LOGOUT , who.get().id() , requester);
        }
    }
}
