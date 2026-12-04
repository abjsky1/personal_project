package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import backend.member.model.dto.SignupForm;
import backend.member.model.entity.Member;
import backend.member.model.repository.MemberRepository;
import backend.member.service.LoginService;
import backend.member.service.MemberMailer;
import backend.member.service.SignupService;
import backend.userevent.model.vo.Requester;

// 요청이 한꺼번에 와도 횟수 제한과 유일 조건이 지켜지는지 (JM-114)
// 트랜잭션 하나로 묶으면 동시에 온 요청을 흉내 낼 수 없어서 @Transactional을 쓰지 않고, 만든 줄은 끝에 직접 지운다
@SpringBootTest
class MemberRaceTest {

    private static final String PASSWORD = "jjikmuk-1234";
    private static final Requester REQUESTER = new Requester("198.51.100.1" , "JmRace/1.0");

    @Autowired
    private LoginService loginService;

    @Autowired
    private SignupService signupService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private MemberMailer mailer;

    @AfterEach
    void 만든_줄을_지운다(){
        jdbcTemplate.update("DELETE e FROM user_events e JOIN members m ON m.id = e.member_id WHERE m.login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE l FROM member_logins l JOIN members m ON m.id = l.member_id WHERE m.login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE FROM members WHERE login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE FROM pending_signups WHERE login_id LIKE 'jmrace%'");
    }

    // 비밀번호를 본 뒤에 세면 서른 번이 모두 비밀번호를 대 볼 수 있다
    @Test
    void 틀린_로그인_서른_번이_한꺼번에_와도_비밀번호를_대_보는_것은_열_번뿐이고_메일은_한_통이다() throws Exception{
        Member member = memberRepository.save(new Member("jmrace1" , "jmrace1@example.com" , passwordEncoder.encode(PASSWORD) , "경주하나"));

        List<LoginService.Outcome> outcomes = together(30 , () -> loginService.login("jmrace1" , "wrong" , true , REQUESTER).outcome());

        assertThat(outcomes).doesNotContain(LoginService.Outcome.OK);
        // 열 번이 자격을 얻고 나머지 스무 번은 막힌 것으로 답한다
        assertThat(outcomes.stream().filter(o -> o == LoginService.Outcome.LOCKED).count()).isGreaterThanOrEqualTo(20);
        Member after = memberRepository.findById(member.getId()).orElseThrow();
        assertThat(after.getFailedLogins()).isEqualTo(10);
        assertThat(after.getLockedAt()).isNotNull();
        verify(mailer , times(1)).sendLoginBlocked("jmrace1@example.com");
        // 기록도 같다: 대 본 열 번 가운데 막은 것이 하나, 나머지 스무 번은 막힌 뒤의 시도
        assertThat(jdbcTemplate.queryForList("SELECT type FROM user_events WHERE member_id = ?" , String.class , member.getId()))
                .hasSize(30)
                .containsOnly("LOGIN_WRONG" , "LOGIN_BLOCKED" , "LOGIN_REFUSED")
                .filteredOn("LOGIN_BLOCKED"::equals).hasSize(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM user_events WHERE member_id = ? AND type = 'LOGIN_WRONG'" , Integer.class ,
                member.getId())).isEqualTo(9);
        assertThat(loginService.login("jmrace1" , PASSWORD , true , REQUESTER).outcome()).isEqualTo(LoginService.Outcome.LOCKED);
    }

    @Test
    void 코드_확인을_두_번_눌러도_회원은_한_명이다() throws Exception{
        String ticket = signupService.start(form("jmrace2" , "jmrace2@example.com" , "경주둘") , "198.51.100.2").ticket();
        String code = lastCode();

        List<SignupService.ConfirmOutcome> outcomes = together(2 , () -> signupService.confirm(ticket , code , REQUESTER).outcome());

        assertThat(outcomes).containsExactlyInAnyOrder(SignupService.ConfirmOutcome.DONE , SignupService.ConfirmOutcome.NONE);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM members WHERE login_id = 'jmrace2'" , Integer.class)).isEqualTo(1);
    }

    // 확인하지 않은 가입은 아이디도 닉네임도 잡아 두지 않는다. 먼저 코드를 확인한 사람이 가져간다
    @Test
    void 같은_아이디로_둘이_가입하면_먼저_확인한_쪽만_회원이_된다() throws Exception{
        String first = signupService.start(form("jmrace3" , "jmrace3a@example.com" , "경주셋") , "198.51.100.3").ticket();
        String firstCode = lastCode();
        String second = signupService.start(form("jmrace3" , "jmrace3b@example.com" , "경주넷") , "198.51.100.3").ticket();
        String secondCode = lastCode();

        assertThat(signupService.confirm(second , secondCode , REQUESTER).outcome()).isEqualTo(SignupService.ConfirmOutcome.DONE);
        assertThat(signupService.confirm(first , firstCode , REQUESTER).outcome()).isEqualTo(SignupService.ConfirmOutcome.TAKEN);
        assertThat(memberRepository.findByLoginId("jmrace3").orElseThrow().getEmail()).isEqualTo("jmrace3b@example.com");
        // 진 쪽의 대기 줄은 지워져서 처음부터 다시 한다
        assertThat(signupService.find(first)).isEmpty();
    }

    private String lastCode(){
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer , atLeastOnce()).sendSignupCode(any() , code.capture());
        return code.getValue();
    }

    private static SignupForm form(String loginId , String email , String nickname){
        SignupForm form = new SignupForm();
        form.setLoginId(loginId);
        form.setEmail(email);
        form.setPassword(PASSWORD);
        form.setNickname(nickname);
        form.setOver14(true);
        return form;
    }

    private static <T> List<T> together(int count , Callable<T> task) throws Exception{
        ExecutorService threads = Executors.newFixedThreadPool(count);
        try{
            List<Future<T>> futures = threads.invokeAll(java.util.Collections.nCopies(count , task));
            List<T> results = new ArrayList<>();
            for(Future<T> future : futures){
                results.add(future.get());
            }
            return results;
        }finally{
            threads.shutdown();
        }
    }
}
