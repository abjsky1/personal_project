package backend.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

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
import backend.member.service.AccountService;
import backend.member.service.FindAccountService;
import backend.member.service.LoginIdKeys;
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
    private FindAccountService findAccountService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private LoginIdKeys loginIdKeys;

    @MockitoBean
    private MemberMailer mailer;

    @AfterEach
    void 만든_줄을_지운다(){
        jdbcTemplate.update("DELETE e FROM user_events e JOIN members m ON m.id = e.member_id WHERE m.login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE l FROM member_logins l JOIN members m ON m.id = l.member_id WHERE m.login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE FROM members WHERE login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE FROM pending_signups WHERE login_id LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE FROM password_resets WHERE email LIKE 'jmrace%'");
        jdbcTemplate.update("DELETE FROM email_code_tries WHERE email LIKE 'jmrace%'");
    }

    // 비밀번호를 본 뒤에 세면 서른 번이 모두 비밀번호를 대 볼 수 있다
    @Test
    void 틀린_로그인_서른_번이_한꺼번에_와도_비밀번호를_대_보는_것은_열_번뿐이고_메일은_한_통이다() throws Exception{
        Member member = memberRepository.save(new Member("jmrace1" , "jmrace1@example.com" , passwordEncoder.encode(PASSWORD) , "경주하나"));

        List<LoginService.Outcome> outcomes = together(30 , () -> loginService.login("jmrace1" , "wrong" , REQUESTER).outcome());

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
        assertThat(loginService.login("jmrace1" , PASSWORD , REQUESTER).outcome()).isEqualTo(LoginService.Outcome.LOCKED);
    }

    // 회원이 아닌 아이디도 같다 (JM-157): 같이 온 틀림 서른 번 가운데 자격을 얻는 것은 열 번뿐이고 셈은 10에서 멈춘다. 메일은 없다
    // 이 클래스는 트랜잭션 없이 돌아서 문장마다 바로 저장된다 (운영과 같다). 같은 아이디의 첫 요청 여럿이 같이 와도 줄은 하나다
    @Test
    void 회원이_아닌_아이디로_틀린_서른_번이_한꺼번에_와도_세는_것은_열_번뿐이다() throws Exception{
        Requester requester = new Requester("198.51.100.175" , "JmRaceNobody/1.0");
        String key = loginIdKeys.of("jmracenobody1");
        try{
            List<LoginService.Outcome> outcomes = together(30 , () -> loginService.login("jmracenobody1" , "wrong" , requester).outcome());

            assertThat(outcomes).doesNotContain(LoginService.Outcome.OK);
            assertThat(outcomes.stream().filter(o -> o == LoginService.Outcome.LOCKED).count()).isGreaterThanOrEqualTo(20);
            assertThat(jdbcTemplate.queryForObject("SELECT failures FROM unknown_login_ids WHERE id_key = ?" , Integer.class , key)).isEqualTo(10);
            verify(mailer , never()).sendLoginBlocked(any());
        }finally{
            jdbcTemplate.update("DELETE FROM unknown_login_ids WHERE id_key = ?" , key);
            jdbcTemplate.update("DELETE FROM user_events WHERE member_id IS NULL AND user_agent = 'JmRaceNobody/1.0'");
        }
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

    // 새 비밀번호 화면의 단추를 두 번 눌러도 먼저 끝난 쪽만 바꾼다 (FindAccountService.changePassword)
    @Test
    void 새_비밀번호를_두_번_눌러도_한_번만_바꾼다() throws Exception{
        memberRepository.save(new Member("jmrace4" , "jmrace4@example.com" , passwordEncoder.encode(PASSWORD) , "경주다섯"));
        String ticket = findAccountService.startPasswordFind("jmrace4" , "jmrace4@example.com" , REQUESTER).ticket();
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendPasswordCode(eq("jmrace4@example.com") , code.capture());
        String verified = findAccountService.confirm(ticket , code.getValue() , REQUESTER.ip()).ticket();

        List<Boolean> done = together(2 , () -> findAccountService.reset(verified , "jjikmuk-5678" , REQUESTER).isPresent());

        assertThat(done).containsExactlyInAnyOrder(true , false);
        assertThat(passwordEncoder.matches("jjikmuk-5678" , memberRepository.findByLoginId("jmrace4").orElseThrow().getPasswordHash())).isTrue();
        assertThat(jdbcTemplate.queryForList("SELECT e.type FROM user_events e JOIN members m ON m.id = e.member_id WHERE m.login_id = 'jmrace4'"
                + " ORDER BY e.id" , String.class)).containsExactly("PASSWORD_FIND" , "PASSWORD_RESET");
    }

    // 같은 계정의 찾기 둘(다른 브라우저)이 같이 끝나도 서로 기다리다 멈추지 않고 하나만 바꾼다.
    // 찾기 줄을 먼저 지우면 둘이 서로의 줄을 기다리는 교착이 생겨 한쪽이 500으로 끝났다 (회원 줄을 먼저 바꿔서 고침)
    @Test
    void 같은_계정의_찾기_둘이_같이_끝나도_멈추지_않고_하나만_바꾼다() throws Exception{
        memberRepository.save(new Member("jmrace5" , "jmrace5@example.com" , passwordEncoder.encode(PASSWORD) , "경주여섯"));
        String first = findAccountService.startPasswordFind("jmrace5" , "jmrace5@example.com" , REQUESTER).ticket();
        String second = findAccountService.startPasswordFind("jmrace5" , "jmrace5@example.com" , REQUESTER).ticket();
        ArgumentCaptor<String> codes = ArgumentCaptor.forClass(String.class);
        verify(mailer , times(2)).sendPasswordCode(eq("jmrace5@example.com") , codes.capture());
        List<String> verified = List.of(findAccountService.confirm(first , codes.getAllValues().get(0) , REQUESTER.ip()).ticket() ,
                findAccountService.confirm(second , codes.getAllValues().get(1) , REQUESTER.ip()).ticket());
        AtomicInteger next = new AtomicInteger();

        // 찾기마다 다른 비밀번호를 정한다 (0번 찾기는 jjikmuk-pass0)
        List<String> won = together(2 , () -> {
            int i = next.getAndIncrement();
            return findAccountService.reset(verified.get(i) , "jjikmuk-pass" + i , REQUESTER).isPresent() ? "jjikmuk-pass" + i : null;
        });

        assertThat(won).filteredOn(Objects::nonNull).hasSize(1);
        String password = won.stream().filter(Objects::nonNull).findFirst().orElseThrow();
        assertThat(passwordEncoder.matches(password , memberRepository.findByLoginId("jmrace5").orElseThrow().getPasswordHash())).isTrue();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM password_resets WHERE email = 'jmrace5@example.com'" , Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForList("SELECT e.type FROM user_events e JOIN members m ON m.id = e.member_id WHERE m.login_id = 'jmrace5'"
                + " ORDER BY e.id" , String.class)).containsExactly("PASSWORD_FIND" , "PASSWORD_FIND" , "PASSWORD_RESET");
    }

    // 탈퇴(계정 화면)와 비밀번호 찾기의 새 비밀번호가 같은 회원에 같이 끝나는 경우 (12-07, JM-114 넷째 조각)
    // 둘 다 회원 줄을 먼저 잠가서 서로 기다리다 멈추지 않는다. 먼저 끝난 쪽만 되고, 뒤에 온 쪽은 아무것도 바꾸지 않는다
    @Test
    void 탈퇴와_비밀번호_찾기가_같이_끝나도_멈추지_않고_한쪽만_된다() throws Exception{
        Member member = memberRepository.save(new Member("jmrace6" , "jmrace6@example.com" , passwordEncoder.encode(PASSWORD) , "경주일곱"));
        try{
            String ticket = verifiedTicket("jmrace6");
            AtomicInteger next = new AtomicInteger();

            List<String> done = together(2 , () -> next.getAndIncrement() == 0
                    ? (accountService.withdraw(member.getId() , PASSWORD , REQUESTER).outcome() == AccountService.CheckedOutcome.DONE ? "withdraw" : null)
                    : (findAccountService.reset(ticket , "jjikmuk-reset" , REQUESTER).isPresent() ? "reset" : null));

            assertThat(done).filteredOn(Objects::nonNull).hasSize(1);
            if(done.contains("withdraw")){
                assertThat(memberRepository.findById(member.getId())).isEmpty();
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM password_resets WHERE member_id = ?" , Integer.class , member.getId()))
                        .isZero();
            }
            else{
                assertThat(passwordEncoder.matches("jjikmuk-reset" , memberRepository.findById(member.getId()).orElseThrow().getPasswordHash()))
                        .isTrue();
            }
        }finally{
            // 탈퇴하면 회원 줄이 없어서 위의 정리(회원과 잇기)가 기록을 찾지 못한다
            jdbcTemplate.update("DELETE FROM user_events WHERE member_id = ?" , member.getId());
            jdbcTemplate.update("DELETE FROM member_logins WHERE member_id = ?" , member.getId());
        }
    }

    // 계정 화면의 비밀번호 바꾸기와 비밀번호 찾기가 같이 끝나는 경우. 먼저 끝난 쪽의 비밀번호만 남는다
    @Test
    void 비밀번호_바꾸기와_비밀번호_찾기가_같이_끝나도_멈추지_않고_한쪽만_된다() throws Exception{
        Member member = memberRepository.save(new Member("jmrace7" , "jmrace7@example.com" , passwordEncoder.encode(PASSWORD) , "경주여덟"));
        String ticket = verifiedTicket("jmrace7");
        String here = loginService.start(member.getId() , true , REQUESTER);
        AtomicInteger next = new AtomicInteger();

        List<String> won = together(2 , () -> next.getAndIncrement() == 0
                ? (accountService.changePassword(member.getId() , here , PASSWORD , "jjikmuk-change" , REQUESTER).outcome() == AccountService.CheckedOutcome.DONE ? "jjikmuk-change" : null)
                : (findAccountService.reset(ticket , "jjikmuk-reset" , REQUESTER).isPresent() ? "jjikmuk-reset" : null));

        assertThat(won).filteredOn(Objects::nonNull).hasSize(1);
        String password = won.stream().filter(Objects::nonNull).findFirst().orElseThrow();
        assertThat(passwordEncoder.matches(password , memberRepository.findById(member.getId()).orElseThrow().getPasswordHash())).isTrue();
    }

    // 비밀번호 찾기를 시작해 코드를 맞힌 찾기표 (새 비밀번호를 정할 차례)
    private String verifiedTicket(String loginId){
        String ticket = findAccountService.startPasswordFind(loginId , loginId + "@example.com" , REQUESTER).ticket();
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer , atLeastOnce()).sendPasswordCode(eq(loginId + "@example.com") , code.capture());
        return findAccountService.confirm(ticket , code.getValue() , REQUESTER.ip()).ticket();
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
