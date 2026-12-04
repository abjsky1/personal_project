package backend.member.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import backend.member.model.dto.LoginMember;
import backend.member.model.entity.Member;
import backend.member.model.entity.MemberLogin;
import backend.member.model.repository.MemberLoginRepository;
import backend.member.model.repository.MemberRepository;
import lombok.extern.slf4j.Slf4j;

// 로그인, 로그아웃, 지금 누가 로그인했는지 (기획서 20.7)
// 이 클래스에 @Transactional을 붙이지 않는다: 비밀번호 해시(0.1초쯤)를 계산하는 동안 DB 연결을 쥐고 있지 않게, 저장소 메서드마다 짧게 끝낸다
@Slf4j
@Service
public class LoginService {

    // 로그인 유지를 켠 로그인의 길이 / 끈 로그인의 길이 (쿠키는 브라우저를 닫을 때 사라지고, 서버에서도 이만큼만 인정한다)
    public static final Duration KEEP = Duration.ofDays(30);
    public static final Duration SHORT = Duration.ofHours(12);

    static final int MAX_FAILURES = 5;
    static final Duration LOCK = Duration.ofMinutes(15);

    private final MemberRepository memberRepository;
    private final MemberLoginRepository memberLoginRepository;
    private final PasswordEncoder passwordEncoder;
    // 없는 아이디일 때 대신 비교하는 해시: 있는 아이디와 걸리는 시간이 같아야 아이디가 있는지 시간으로 알아내지 못한다
    private final String nobodyHash;

    public LoginService(MemberRepository memberRepository , MemberLoginRepository memberLoginRepository , PasswordEncoder passwordEncoder){
        this.memberRepository = memberRepository;
        this.memberLoginRepository = memberLoginRepository;
        this.passwordEncoder = passwordEncoder;
        this.nobodyHash = passwordEncoder.encode(MemberTokens.newToken());
    }

    public enum Outcome { OK, WRONG, LOCKED }

    // token: OK일 때만. 쿠키에 넣을 값
    public record Result(Outcome outcome , String token) {
    }

    public Result login(String loginId , String password , boolean keep){
        String id = loginId == null ? "" : loginId.strip().toLowerCase(Locale.ROOT);
        String given = password == null ? "" : password;

        Optional<Member> found = memberRepository.findByLoginId(id);
        if(found.isEmpty()){
            passwordEncoder.matches(given , nobodyHash);
            return new Result(Outcome.WRONG , null);
        }
        Member member = found.get();
        Instant now = Instant.now();
        if(memberRepository.takeAttempt(member.getId() , now , now.plus(LOCK) , MAX_FAILURES) == 0){
            log.warn("Member login refused, locked: memberId={}" , member.getId());
            return new Result(Outcome.LOCKED , null);
        }
        if(!passwordEncoder.matches(given , member.getPasswordHash())){
            boolean locked = memberRepository.isLocked(member.getId() , now);
            log.warn("Member login failed: memberId={}, locked={}" , member.getId() , locked);
            return new Result(locked ? Outcome.LOCKED : Outcome.WRONG , null);
        }
        memberRepository.loginSucceeded(member.getId() , now);
        return new Result(Outcome.OK , start(member.getId() , keep));
    }

    // 로그인을 하나 만들고 쿠키에 넣을 값을 돌려준다 (가입을 마친 바로 뒤에도 부른다)
    public String start(Long memberId , boolean keep){
        String token = MemberTokens.newToken();
        Instant now = Instant.now();
        memberLoginRepository.save(new MemberLogin(memberId , MemberTokens.sha256(token) , now , now.plus(keep ? KEEP : SHORT)));
        log.info("Member logged in: memberId={}" , memberId);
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
    public void logout(String token){
        if(MemberTokens.isToken(token)){
            memberLoginRepository.deleteByTokenHash(MemberTokens.sha256(token));
        }
    }
}
