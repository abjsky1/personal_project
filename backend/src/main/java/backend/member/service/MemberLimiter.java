package backend.member.service;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.github.bucket4j.Bucket;
import io.github.bucket4j.TimeMeter;

// 로그인, 가입 시작, 회원 메일의 횟수 제한 (기획서 20.7, 7절의 bucket4j)
// - 로그인: IP마다 1분 30번. 계정마다 10번 틀리면 막히는 것(LoginService)과 따로, 여러 계정을 돌아가며 대 보는 것을 막는다
// - 메일: 같은 이메일로 IP마다 하루 10통, 이메일 전체로 하루 30통, IP마다 한 시간 30통과 하루 50통, 전체 하루 300통. 남의 메일함을 채우거나 메일 요금과 평판을 깎는 것을 막는다
//   이메일 한도를 IP마다 나눠 세는 까닭 (12-08): 이메일 전체 10통 하나뿐이면, 남이 IP 하나로 그 이메일에 아이디 찾기를 10번 보내
//   주인의 비밀번호 찾기 메일을 그날 막을 수 있었다. 지금은 IP 하나로 쓸 수 있는 것이 10통이라 주인은 자기 IP에서 받을 수 있다
//   IP마다 하루 한도를 두는 까닭 (12-08): 한 시간 30통만 있으면 IP 하나가 이메일을 바꿔 가며 15시간쯤에 전체 300통을 비우고,
//   그 뒤로도 다시 차는 대로 써서 모든 사람의 가입 코드와 찾기 메일을 막을 수 있었다. 하루 50통이면 IP 하나로는 비우지 못한다 (MemberLimiterTest. 흉내에서 비우는 데 IP 여섯)
// - 가입 시작: IP마다 한 시간 60번과 하루 100번 (JM-156, 운영자 결정 12-17). 가입 시작은 아이디와 닉네임이 겹치는지 알려 주므로(겹치면 바꿔야 한다)
//   한 IP가 어떤 아이디가 있는지를 끝없이 물어보지 못하게, 있는지 보기 전에 센다. 메일 한도의 두 배라 같은 IP의 여러 사람이 아이디를 몇 번 고쳐 넣어도 넉넉하다
// - 계정 바꾸기(휴대폰 번호, 비밀번호): 회원마다 하루 20번. 바꿀 때마다 남는 기록(user_events)은 지우지 않으므로(운영자 결정 12-07)
//   스크립트로 번호를 넣었다 지웠다 하며 기록을 끝없이 늘리는 것을 막는다 (닉네임은 하루에 한 번이라 따로 세지 않는다)
// IP의 한도는 넉넉하게 둔다: 같은 와이파이(강의실, 카페)를 쓰는 사람들은 IP 하나를 나눠 쓴다 (JM-79)
// 횟수는 서버 메모리에만 둔다. 배포로 app이 바뀌면 처음부터 센다
@Component
public class MemberLimiter {

    private final int loginPerIpPerMinute;
    private final int mailPerEmailIpPerDay;
    private final int mailPerEmailPerDay;
    private final int mailPerIpPerHour;
    private final int mailPerIpPerDay;
    private final int signupStartPerIpPerHour;
    private final int signupStartPerIpPerDay;
    // 양동이가 다시 차는 때를 재는 시계. 운영은 컴퓨터 시계이고, 테스트는 손으로 돌리는 시계로 며칠을 흉내 낸다
    private final TimeMeter clock;

    public static final int ACCOUNT_CHANGES_PER_DAY = 20;

    private final Cache<String,Bucket> loginsByIp = buckets(Duration.ofMinutes(10));
    private final Cache<String,Bucket> mailsByEmailIp = buckets(Duration.ofDays(1));
    private final Cache<String,Bucket> mailsByEmail = buckets(Duration.ofDays(1));
    private final Cache<String,Bucket> mailsByIp = buckets(Duration.ofHours(1));
    private final Cache<String,Bucket> mailsByIpDay = buckets(Duration.ofDays(1));
    private final Cache<String,Bucket> signupStartsByIp = buckets(Duration.ofHours(1));
    private final Cache<String,Bucket> signupStartsByIpDay = buckets(Duration.ofDays(1));
    private final Cache<Long,Bucket> accountChangesByMember = Caffeine.newBuilder().expireAfterAccess(Duration.ofDays(1)).maximumSize(100_000)
            .build();
    private final Bucket mails;

    @Autowired
    public MemberLimiter(
            @Value("${app.member.login-per-ip-per-minute}") int loginPerIpPerMinute ,
            @Value("${app.member.mail-per-email-ip-per-day}") int mailPerEmailIpPerDay ,
            @Value("${app.member.mail-per-email-per-day}") int mailPerEmailPerDay ,
            @Value("${app.member.mail-per-ip-per-hour}") int mailPerIpPerHour ,
            @Value("${app.member.mail-per-ip-per-day}") int mailPerIpPerDay ,
            @Value("${app.member.mail-total-per-day}") int mailTotalPerDay ,
            @Value("${app.member.signup-start-per-ip-per-hour}") int signupStartPerIpPerHour ,
            @Value("${app.member.signup-start-per-ip-per-day}") int signupStartPerIpPerDay){
        this(loginPerIpPerMinute , mailPerEmailIpPerDay , mailPerEmailPerDay , mailPerIpPerHour , mailPerIpPerDay , mailTotalPerDay ,
                signupStartPerIpPerHour , signupStartPerIpPerDay , TimeMeter.SYSTEM_MILLISECONDS);
    }

    // 테스트가 시계를 넣는 생성자
    MemberLimiter(int loginPerIpPerMinute , int mailPerEmailIpPerDay , int mailPerEmailPerDay , int mailPerIpPerHour , int mailPerIpPerDay ,
            int mailTotalPerDay , int signupStartPerIpPerHour , int signupStartPerIpPerDay , TimeMeter clock){
        this.loginPerIpPerMinute = loginPerIpPerMinute;
        this.mailPerEmailIpPerDay = mailPerEmailIpPerDay;
        this.mailPerEmailPerDay = mailPerEmailPerDay;
        this.mailPerIpPerHour = mailPerIpPerHour;
        this.mailPerIpPerDay = mailPerIpPerDay;
        this.signupStartPerIpPerHour = signupStartPerIpPerHour;
        this.signupStartPerIpPerDay = signupStartPerIpPerDay;
        this.clock = clock;
        this.mails = bucket(mailTotalPerDay , Duration.ofDays(1));
    }

    public boolean tryLogin(String ip){
        return loginsByIp.get(ip , key -> bucket(loginPerIpPerMinute , Duration.ofMinutes(1))).tryConsume(1);
    }

    // 메일 한 통을 보내도 되는지. IP(한 시간, 하루), 이메일과 IP, 이메일, 전체의 차례로 본다: 앞의 한도에 걸린 사람이 뒤의 한도를 쓰지 못하게
    // (IP 하나로 이메일 전체 30통이나 전체 300통을 다 쓰지 못한다). 뒤의 한도에 걸린 요청도 앞의 몫을 쓴다:
    // 돌려주면 IP 여럿을 쓰는 사람이 전체가 비었는지를 몫을 쓰지 않고 계속 물어볼 수 있다
    public boolean tryMail(String ip , String email){
        return mailsByIp.get(ip , key -> bucket(mailPerIpPerHour , Duration.ofHours(1))).tryConsume(1)
                && mailsByIpDay.get(ip , key -> bucket(mailPerIpPerDay , Duration.ofDays(1))).tryConsume(1)
                && mailsByEmailIp.get(email + " " + ip , key -> bucket(mailPerEmailIpPerDay , Duration.ofDays(1))).tryConsume(1)
                && mailsByEmail.get(email , key -> bucket(mailPerEmailPerDay , Duration.ofDays(1))).tryConsume(1)
                && mails.tryConsume(1);
    }

    // 가입을 하나 시작해도 되는지 (SignupService.start가 아이디와 닉네임이 있는지 보기 전에 묻는다, JM-156)
    // IP의 한 시간, 하루 차례로 본다. tryMail과 같이 한 시간 한도에 걸린 요청은 하루 몫을 쓰지 않는다
    public boolean trySignupStart(String ip){
        return signupStartsByIp.get(ip , key -> bucket(signupStartPerIpPerHour , Duration.ofHours(1))).tryConsume(1)
                && signupStartsByIpDay.get(ip , key -> bucket(signupStartPerIpPerDay , Duration.ofDays(1))).tryConsume(1);
    }

    // 계정의 값을 하나 바꿔도 되는지 (휴대폰 번호, 비밀번호)
    public boolean tryAccountChange(Long memberId){
        return accountChangesByMember.get(memberId , key -> bucket(ACCOUNT_CHANGES_PER_DAY , Duration.ofDays(1))).tryConsume(1);
    }

    // 기간 동안 capacity번. 조금씩 다시 채워진다
    private Bucket bucket(int capacity , Duration period){
        return Bucket.builder().withCustomTimePrecision(clock).addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity , period))
                .build();
    }

    // 기간 동안 쓰지 않은 양동이는 다 채워져 있을 것이므로 지운다 (메모리가 끝없이 늘지 않게)
    private static Cache<String,Bucket> buckets(Duration idle){
        return Caffeine.newBuilder().expireAfterAccess(idle).maximumSize(100_000).build();
    }
}
