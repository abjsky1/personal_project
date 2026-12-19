package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import backend.member.model.dto.LoginMember;
import backend.member.model.dto.SignupForm;
import backend.member.model.entity.Member;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import backend.member.model.repository.UnknownLoginIdRepository;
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
    // 남은 횟수가 이만큼 이하면 화면에 알린다: 5번 틀린 뒤부터 "5번 더", 이어서 4, 3, 2, 1 (운영자 결정 12-17, JM-157)
    public static final int WARN_LEFT = 5;
    // 아이디 모양. 이 모양이 아닌 값은 회원일 수 없어서 DB에서 찾지 않고 틀린 횟수도 세지 않는다
    private static final Pattern LOGIN_ID = Pattern.compile(SignupForm.LOGIN_ID);

    private final MemberRepository memberRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginBlockedMail loginBlockedMail;
    private final UserEventRecorder userEventRecorder;
    private final UnknownLoginIdRepository unknownLoginIdRepository;
    private final LoginIdKeys loginIdKeys;
    // 없는 아이디일 때 대신 비교하는 해시: 있는 아이디와 걸리는 시간이 같아야 아이디가 있는지 시간으로 알아내지 못한다
    private final String nobodyHash;

    public LoginService(MemberRepository memberRepository , MemberLoginRepository memberLoginRepository , PasswordEncoder passwordEncoder ,
            LoginBlockedMail loginBlockedMail , UserEventRecorder userEventRecorder , UnknownLoginIdRepository unknownLoginIdRepository ,
            LoginIdKeys loginIdKeys){
        this.memberRepository = memberRepository;
        this.memberLoginRepository = memberLoginRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginBlockedMail = loginBlockedMail;
        this.userEventRecorder = userEventRecorder;
        this.unknownLoginIdRepository = unknownLoginIdRepository;
        this.loginIdKeys = loginIdKeys;
        this.nobodyHash = passwordEncoder.encode(MemberTokens.newToken());
    }

    public enum Outcome { OK, WRONG, LOCKED }

    // memberId: OK일 때만. 로그인을 만드는 것(start)은 부른 쪽이 이 브라우저의 앞 로그인을 끝낸 뒤에 한다 (기록이 로그아웃, 로그인 차례로 남게)
    // passwordHash: OK일 때만. 넣은 비밀번호와 맞춰 본 해시. 로그인을 만들 때 그사이 비밀번호가 바뀌지 않았는지 이것으로 본다
    // left: WRONG일 때 막히기까지 남은 횟수. 아이디 모양이 아닌 값(회원일 수 없어 세지 않는다)이면 -1
    public record Result(Outcome outcome , Long memberId , String passwordHash , int left) {
    }

    // 아이디와 비밀번호를 확인한다. requester: 기록에 남길 IP와 User-Agent
    public Result login(String loginId , String password , Requester requester){
        String id = loginId == null ? "" : loginId.strip().toLowerCase(Locale.ROOT);
        String given = password == null ? "" : password;

        // 아이디 모양이 아닌 값은 회원일 수 없다: DB에서 찾지 않고, 회원이 아닌 아이디처럼 세지도 않는다 (빈 칸, 아이디 칸에 잘못 넣은 비밀번호의 대부분).
        // 찾기 전에 보는 까닭: members.login_id의 글자 규칙(utf8mb4_0900_ai_ci)은 악센트나 전각 글자도 같은 글자로 보아서,
        // 모양이 아닌 값으로도 회원을 찾는다 (JM-157 PR 전 검토). 회원은 가입 때 이 모양으로만 아이디를 정했다 (SignupForm.LOGIN_ID)
        if(!LOGIN_ID.matcher(id).matches()){
            passwordEncoder.matches(given , nobodyHash);
            userEventRecorder.record(UserEventType.LOGIN_WRONG , null , requester);
            return new Result(Outcome.WRONG , null , null , -1);
        }
        Optional<Member> found = memberRepository.findByLoginId(id);
        if(found.isEmpty()){
            return unknown(id , given , requester);
        }
        Result result = check(found.get() , given , UserEventType.LOGIN_WRONG , requester);
        if(result.outcome() == Outcome.OK){
            memberRepository.loginSucceeded(result.memberId() , Instant.now());
        }
        return result;
    }

    // 로그인한 회원이 계정 화면(비밀번호 바꾸기, 탈퇴)에서 넣은 지금 비밀번호를 확인한다 (12-07, JM-114 넷째 조각)
    // 로그인과 같은 횟수를 센다: 로그인해 둔 기기를 쥔 남이 여기서 비밀번호를 끝없이 대 보지 못하게. 10번째로 틀리면 로그인처럼 막는다
    // 맞아도 센 것을 지우지 않는다: 바로 뒤의 비밀번호 바꾸기가 지우고, 탈퇴는 회원 줄을 지운다
    public Result checkPassword(Long memberId , String password , Requester requester){
        Optional<Member> found = memberRepository.findById(memberId);
        if(found.isEmpty()){
            // 그사이 탈퇴했다 (다른 기기에서)
            return new Result(Outcome.WRONG , null , null , -1);
        }
        return check(found.get() , password == null ? "" : password , UserEventType.PASSWORD_CHECK_WRONG , requester);
    }

    // 회원이 아닌 아이디 (JM-157). 회원의 아이디와 같은 수를 세고 같은 답을 한다: 5번 틀린 뒤의 남은 횟수 문구도, 10번째의 막힘도 같다.
    // 막힘 메일만 보낼 곳이 없어 보내지 않는다. 막힌 사람은 아이디 찾기로 자기 아이디를 찾는다
    // 걸리는 시간도 회원과 맞춘다: 회원처럼 틀린 횟수를 먼저 올려 자격을 얻고, 막혔으면 비밀번호 해시를 계산하지 않고(회원도 그렇다),
    // 아니면 같은 비용의 해시를 한 번 계산한다. 회원의 막힘 메일은 요청 밖에서 보내서 열 번째 답을 늦추지 않는다 (LoginBlockedMail).
    // DB 문장 수는 2 ~ 9번째가 같다 (다섯). 첫 번째, 열 번째와 막힌 뒤는 하나씩 다르다: 문장 하나는 해시 계산보다 훨씬 짧다
    // 넣은 아이디는 기록에 남기지 않는다 (남의 아이디나 비밀번호를 아이디 칸에 잘못 넣는 일이 있다). 세는 줄에도 열쇠(LoginIdKeys)만 둔다
    private Result unknown(String id , String given , Requester requester){
        userEventRecorder.record(UserEventType.LOGIN_WRONG , null , requester);
        String key = loginIdKeys.of(id);
        if(!takeUnknownAttempt(key , Instant.now())){
            return new Result(Outcome.LOCKED , null , null , 0);
        }
        passwordEncoder.matches(given , nobodyHash);
        int left = MAX_FAILURES - unknownLoginIdRepository.failuresOf(key);
        return left <= 0 ? new Result(Outcome.LOCKED , null , null , 0) : new Result(Outcome.WRONG , null , null , left);
    }

    // 회원이 아닌 아이디로 한 번 대 보는 자격 (회원의 MemberRepository.takeAttempt와 같다): 틀린 횟수를 먼저 하나 올린다. false면 이미 MAX_FAILURES번
    // 처음이면 1로 줄을 만들고, 줄이 있으면 :max 아래일 때만 올린다. 같은 아이디로 같이 온 요청도 MAX_FAILURES번만 자격을 얻는다
    private boolean takeUnknownAttempt(String key , Instant now){
        if(unknownLoginIdRepository.insertFirst(key , now) == 1){
            return true;
        }
        return unknownLoginIdRepository.takeAttempt(key , MAX_FAILURES , now) == 1;
    }

    // 비밀번호를 한 번 대 본다. 틀린 횟수를 먼저 올리고 나서 맞는지 본다 (MemberRepository.takeAttempt)
    // wrongType: 틀렸을 때 남기는 기록 (로그인 화면이면 LOGIN_WRONG, 계정 화면이면 PASSWORD_CHECK_WRONG)
    private Result check(Member member , String given , UserEventType wrongType , Requester requester){
        if(memberRepository.takeAttempt(member.getId() , MAX_FAILURES) == 0){
            log.warn("Member login refused, blocked: memberId={}" , member.getId());
            userEventRecorder.record(UserEventType.LOGIN_REFUSED , member.getId() , requester);
            return new Result(Outcome.LOCKED , null , null , 0);
        }
        if(!passwordEncoder.matches(given , member.getPasswordHash())){
            // 열 번째로 틀린 요청 하나만 막은 때를 적고 메일을 보낸다. 같이 온 다른 요청은 막혔다는 답만 받는다
            // 메일은 뒤에서 보낸다: 기다리면 회원의 아이디일 때만 열 번째의 답이 늦어진다 (JM-157, LoginBlockedMail)
            if(memberRepository.lockIfUsedUp(member.getId() , Instant.now() , MAX_FAILURES) == 1){
                log.warn("Member login blocked after {} failures: memberId={}" , MAX_FAILURES , member.getId());
                userEventRecorder.record(UserEventType.LOGIN_BLOCKED , member.getId() , requester);
                loginBlockedMail.send(member.getEmail());
                return new Result(Outcome.LOCKED , null , null , 0);
            }
            int left = MAX_FAILURES - memberRepository.failedLoginsOf(member.getId());
            log.warn("Member login failed: memberId={}, left={}, type={}" , member.getId() , left , wrongType);
            userEventRecorder.record(wrongType , member.getId() , requester);
            return left <= 0 ? new Result(Outcome.LOCKED , null , null , 0) : new Result(Outcome.WRONG , null , null , left);
        }
        return new Result(Outcome.OK , member.getId() , member.getPasswordHash() , MAX_FAILURES);
    }

    // 로그인을 하나 만들고 쿠키에 넣을 값을 돌려준다 (가입을 마친 바로 뒤와 비밀번호 찾기로 새 비밀번호를 정한 바로 뒤에 부른다)
    public String start(Long memberId , boolean keep , Requester requester){
        String token = MemberTokens.newToken();
        Instant now = Instant.now();
        memberLoginRepository.save(new MemberLogin(memberId , MemberTokens.sha256(token) , now , now.plus(keep ? KEEP : SHORT)));
        log.info("Member logged in: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.LOGIN , memberId , requester);
        return token;
    }

    // 비밀번호로 로그인한 뒤에 부른다: 비밀번호가 맞춰 본 해시 그대로일 때만 로그인을 만든다. 그사이 바뀌었으면 비어 있다
    // 비밀번호를 맞춰 보는 0.1초쯤 사이에 비밀번호 찾기가 새 비밀번호를 정하고 로그인을 모두 지우면,
    // 옛 비밀번호로 만든 로그인이 그 뒤에 들어가 살아남을 수 있다. 그래서 "해시가 같으면 넣기"를 SQL 한 문장으로 한다
    public Optional<String> start(Long memberId , String passwordHash , boolean keep , Requester requester){
        String token = MemberTokens.newToken();
        Instant now = Instant.now();
        if(memberLoginRepository.insertIfPasswordIs(memberId , passwordHash , MemberTokens.sha256(token) , now ,
                now.plus(keep ? KEEP : SHORT)) == 0){
            log.warn("Member login dropped, password changed meanwhile: memberId={}" , memberId);
            userEventRecorder.record(UserEventType.LOGIN_WRONG , memberId , requester);
            return Optional.empty();
        }
        log.info("Member logged in: memberId={}" , memberId);
        userEventRecorder.record(UserEventType.LOGIN , memberId , requester);
        return Optional.of(token);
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
