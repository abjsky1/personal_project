package backend.userevent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;

import backend.userevent.model.entity.UserEventType;
import backend.userevent.model.vo.Requester;
import backend.visit.service.IpRegionResolver;

// 기록 한 줄을 어떻게 남기는지 (JM-114). DB 없이 JdbcTemplate을 가짜로 두고 보낸 값만 본다
// 시/도는 IpRegionResolverTest의 시험용 파일로 찾는다 (1.0.0.0/8이 서울)
class UserEventRecorderTest {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final Requester SEOUL = new Requester("1.2.3.4" , "JmTest/1.0");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private IpRegionResolver resolver;

    @BeforeEach
    void 시험용_IP_파일을_연다() throws IOException{
        resolver = new IpRegionResolver(new ClassPathResource("geoip/test-city.mmdb").getFile().getPath());
    }

    @AfterEach
    void 파일을_닫는다() throws IOException{
        resolver.close();
    }

    @Test
    void 종류와_회원_번호와_IP와_User_Agent와_시도와_때를_남긴다(){
        UserEventRecorder recorder = new UserEventRecorder(jdbc , resolver , 10 , Clock.fixed(Instant.parse("2026-12-05T03:00:00Z") , KOREA));

        recorder.record(UserEventType.LOGIN , 7L , SEOUL);

        ArgumentCaptor<Object[]> values = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(anyString() , values.capture() , any(int[].class));
        // 때는 UTC로 (한국 시각 12시가 UTC 3시)
        assertThat(values.getValue()).containsExactly("LOGIN" , 7L , "1.2.3.4" , "JmTest/1.0" , "서울특별시" , LocalDateTime.parse("2026-12-05T03:00:00"));
    }

    @Test
    void 저장하지_못해도_예외를_던지지_않는다(){
        UserEventRecorder recorder = new UserEventRecorder(jdbc , resolver , 10 , Clock.system(KOREA));
        when(jdbc.update(anyString() , any(Object[].class) , any(int[].class))).thenThrow(new DataAccessResourceFailureException("DB down"));

        assertThatCode(() -> recorder.record(UserEventType.SIGNUP , 7L , SEOUL)).doesNotThrowAnyException();
    }

    // 상한을 2로 두고 본다
    @Test
    void 틀림은_하루_상한까지만_받고_없는_아이디와_회원을_따로_세고_다른_종류와_다음_날은_받는다(){
        Clock clock = mock(Clock.class);
        Instant today = Instant.parse("2026-12-05T03:00:00Z");
        when(clock.getZone()).thenReturn(KOREA);
        when(clock.instant()).thenReturn(today);
        UserEventRecorder recorder = new UserEventRecorder(jdbc , resolver , 2 , clock);

        // 없는 아이디의 틀림이 상한을 채운다 (셋째는 버린다)
        recorder.record(UserEventType.LOGIN_WRONG , null , SEOUL);
        recorder.record(UserEventType.LOGIN_WRONG , null , SEOUL);
        recorder.record(UserEventType.LOGIN_WRONG , null , SEOUL);
        verify(jdbc , times(2)).update(anyString() , any(Object[].class) , any(int[].class));
        // 그래도 회원을 노린 틀림은 따로 2줄까지 받는다 (막힌 뒤의 시도도 같이 센다)
        recorder.record(UserEventType.LOGIN_WRONG , 7L , SEOUL);
        recorder.record(UserEventType.LOGIN_REFUSED , 7L , SEOUL);
        recorder.record(UserEventType.LOGIN_WRONG , 7L , SEOUL);
        verify(jdbc , times(4)).update(anyString() , any(Object[].class) , any(int[].class));
        // 로그인과 막음은 상한과 상관없다
        recorder.record(UserEventType.LOGIN , 7L , SEOUL);
        recorder.record(UserEventType.LOGIN_BLOCKED , 7L , SEOUL);
        verify(jdbc , times(6)).update(anyString() , any(Object[].class) , any(int[].class));

        // 한국 날짜가 바뀌면 다시 받는다
        when(clock.instant()).thenReturn(today.plus(Duration.ofDays(1)));
        recorder.record(UserEventType.LOGIN_WRONG , null , SEOUL);
        recorder.record(UserEventType.LOGIN_WRONG , 7L , SEOUL);
        verify(jdbc , times(8)).update(anyString() , any(Object[].class) , any(int[].class));
    }

    @Test
    void 긴_User_Agent는_칸_길이만큼만_남긴다(){
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("2001:db8::17");
        request.addHeader("User-Agent" , "a".repeat(600));

        Requester requester = Requester.of(request);

        assertThat(requester.ip()).isEqualTo("2001:db8::17");
        assertThat(requester.userAgent()).hasSize(512);
        // User-Agent를 보내지 않으면 비어 있다
        assertThat(Requester.of(new MockHttpServletRequest()).userAgent()).isNull();
    }
}
