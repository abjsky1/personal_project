package backend.member.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;

import backend.member.model.repository.EmailCodeTryRepository;
import lombok.RequiredArgsConstructor;

// 이메일로 보낸 코드(가입 코드, 비밀번호 찾기 코드)를 넣는 하루 횟수 (운영자 결정 12-08, 기획서 20.7)
// 같은 이메일의 코드는 IP마다 하루 10번, 이메일 전체로 하루 30번까지 넣는다. DB(email_code_tries)에 세서 배포해도 처음부터 세지 않는다
// 코드 하나에 5번이어도 새로 시작하면 새 코드라, 전에는 메일 한도만큼 하루 50번(통이 하루에 걸쳐 다시 차서 24시간이면 100번쯤)을
// 넣어 볼 수 있었고 그 한도는 앱 메모리라 배포하면 그만큼 더 생겼다. 지금은 남이 한 이메일의 코드를 맞힐 확률이 하루 30 / 100만 안쪽이다
// IP마다 따로 세는 까닭: 이메일 전체 한도 하나뿐이면 남이 그 한도를 다 써서 주인이 그날 코드를 넣지 못하게 할 수 있다
// 가입 코드도 같게 하는 까닭 (PR 전 검토 12-08): 메일 한도를 이메일마다 30통으로 늘리면서 가입 코드는 하루 150번 넘게 넣어 볼 수 있게 됐다
@Component
@RequiredArgsConstructor
public class EmailCodeTries {

    public static final int PER_EMAIL_IP_PER_DAY = 10;
    public static final int PER_EMAIL_PER_DAY = 30;
    // 이메일 전체를 세는 줄의 ip 칸
    private static final String ALL_IPS = "";

    private final EmailCodeTryRepository emailCodeTryRepository;

    // 이 이메일의 코드를 오늘 한 번 더 넣어도 되는지. IP의 줄을 먼저 세고, 그 한도 안일 때만 이메일 전체의 줄을 센다
    // (IP 한도에 걸린 사람이 이메일 전체 한도를 쓰지 못하게. MemberLimiter.tryMail과 같은 차례)
    public boolean take(String email , String ip){
        Instant now = Instant.now();
        Instant dayAgo = now.minus(Duration.ofDays(1));
        String from = ip == null ? "unknown" : ip;
        emailCodeTryRepository.count(email , from , now , dayAgo);
        if(emailCodeTryRepository.triesOf(email , from) > PER_EMAIL_IP_PER_DAY){
            return false;
        }
        emailCodeTryRepository.count(email , ALL_IPS , now , dayAgo);
        return emailCodeTryRepository.triesOf(email , ALL_IPS) <= PER_EMAIL_PER_DAY;
    }
}
