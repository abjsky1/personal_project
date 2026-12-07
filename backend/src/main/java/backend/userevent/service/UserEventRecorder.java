package backend.userevent.service;

import java.sql.Types;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import backend.userevent.model.entity.UserEventType;
import backend.userevent.model.vo.Requester;
import backend.visit.service.IpRegionResolver;
import lombok.extern.slf4j.Slf4j;

// 서버에서 일어난 일을 user_events에 한 줄 남긴다 (JM-114, 기획서 20.7의 "로그")
//
// ① 부른 스레드에서 바로 저장: 가입과 로그인은 하루 몇 번이라 흐름 기록(PageFlowRecorder)처럼 줄(queue)을 두지 않는다.
//    INSERT 한 문장이라 1ms쯤이고, 로그인은 비밀번호 해시에 0.1초쯤 쓰므로 사람이 느끼지 못한다.
//    JPA(save) 대신 JdbcTemplate으로 보내는 까닭은 PageFlowRecorder의 ②와 같다 (트랜잭션 문장 없이 한 문장만)
// ② 저장하지 못해도 가입과 로그인은 그대로 된다: 예외를 밖으로 던지지 않고 경고만 남긴다 (로그에 IP는 넣지 않는다)
// ③ 하루 상한: 틀림, 막힌 뒤의 시도, 비밀번호 찾기 시작은 남이 얼마든지 만들 수 있어서 하루(한국 날짜)에 2만 줄까지만 받는다
//    (UserEventType의 failure. 비밀번호 찾기 시작은 메일 상한(MemberLimiter, 하루 300통)에 먼저 걸려서 실제로는 하루 300줄을 넘지 않는다).
//    회원 번호가 없는 줄(없는 아이디)과 있는 줄을 따로 센다: 아무 아이디나 넣는 요청이 상한을 채워도 진짜 회원을 노린 틀림은 남게.
//    가입, 로그인, 막음, 로그아웃, 새 비밀번호 정함은 상한 없이 언제나 남긴다 (틀림이 쏟아지는 날에도 진짜 로그인 기록은 남게)
@Slf4j
@Service
public class UserEventRecorder {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private static final String INSERT = "INSERT INTO user_events (type, member_id, ip, user_agent, sido, created_at) VALUES (?, ?, ?, ?, ?, ?)";

    // 칸마다의 SQL 타입. 빈 값(null)을 보낼 때도 드라이버에 타입을 물어보지 않게 미리 정해 둔다
    private static final int[] TYPES = {Types.VARCHAR, Types.BIGINT, Types.VARCHAR, Types.VARCHAR, Types.VARCHAR, Types.TIMESTAMP};

    private final JdbcTemplate jdbcTemplate;
    private final IpRegionResolver ipRegionResolver;

    // 틀림 줄의 하루 상한과 오늘 받은 수 (회원 번호가 없는 줄 / 있는 줄)
    private final int failureLimit;
    private final Clock clock;
    private LocalDate countedDay;
    private int unknownToday;
    private int memberToday;

    @Autowired
    public UserEventRecorder(JdbcTemplate jdbcTemplate , IpRegionResolver ipRegionResolver ,
            @Value("${app.user-events.failure-limit:20000}") int failureLimit){
        this(jdbcTemplate , ipRegionResolver , failureLimit , Clock.system(KOREA));
    }

    // 상한과 시계를 바꿔 보는 테스트도 이 생성자를 쓴다
    UserEventRecorder(JdbcTemplate jdbcTemplate , IpRegionResolver ipRegionResolver , int failureLimit , Clock clock){
        this.jdbcTemplate = jdbcTemplate;
        this.ipRegionResolver = ipRegionResolver;
        this.failureLimit = failureLimit;
        this.clock = clock;
    }

    // memberId: 누구의 일인지. 모르면(없는 아이디) null
    public void record(UserEventType type , Long memberId , Requester requester){
        if(type.isFailure() && !countFailure(memberId == null)){
            return;
        }
        try{
            jdbcTemplate.update(INSERT , new Object[] {
                    type.name(), memberId, requester.ip(), requester.userAgent(), ipRegionResolver.sidoOf(requester.ip()),
                    // 시각은 UTC로 둔다 (다른 테이블의 Instant 칸을 JPA가 저장하는 것과 같다, 기획서 9.3절)
                    LocalDateTime.ofInstant(clock.instant() , ZoneOffset.UTC)} , TYPES);
        }catch(RuntimeException e){
            log.warn("User event record failed: type={}, {}" , type , e.getClass().getSimpleName());
        }
    }

    // 오늘 받은 틀림 줄 수를 하나 올리고, 상한 안이면 true. 상한을 넘은 첫 줄에서만 경고한다. 한국 날짜가 바뀌면 0부터 다시 센다
    // unknown: 회원 번호가 없는 줄인지
    private synchronized boolean countFailure(boolean unknown){
        LocalDate today = LocalDate.now(clock);
        if(!today.equals(countedDay)){
            countedDay = today;
            unknownToday = 0;
            memberToday = 0;
        }
        int count = unknown ? ++unknownToday : ++memberToday;
        if(count == failureLimit + 1){
            log.warn("User event failures over daily limit {} ({}), the rest of today is not recorded" , failureLimit ,
                    unknown ? "unknown member" : "members");
        }
        return count <= failureLimit;
    }
}
