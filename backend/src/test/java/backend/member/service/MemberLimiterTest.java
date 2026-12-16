package backend.member.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import io.github.bucket4j.TimeMeter;

// 메일과 가입 시작의 횟수 제한을 손으로 돌리는 시계로 며칠 흉내 낸다 (MemberLimiter, 기획서 20.7)
class MemberLimiterTest {

    // 테스트가 시간을 넘기는 시계
    private static class HandClock implements TimeMeter {

        private long nanos = 0;

        @Override
        public long currentTimeNanos(){
            return nanos;
        }

        @Override
        public boolean isWallClockBased(){
            return false;
        }

        void pass(Duration duration){
            nanos += duration.toNanos();
        }
    }

    // 이틀 동안 남이 IP 하나로 1분마다 처음 보는 이메일로 메일을 보내 보고, 다른 사람들은 한 시간에 한 명씩 저마다의 IP와 이메일로 한 통을 받는다
    // attackerSent: 남이 보낸 메일 수, othersBlocked: 메일을 받지 못한 다른 사람 수 (48명 가운데), firstBlockedHour: 처음 막힌 사람의 시각
    private record Result(int attackerSent , int othersBlocked , int firstBlockedHour) {
    }

    private static Result simulate(int mailPerIpPerDay){
        HandClock clock = new HandClock();
        MemberLimiter limiter = new MemberLimiter(30 , 10 , 30 , 30 , mailPerIpPerDay , 300 , 60 , 100 , clock);
        int attackerSent = 0;
        int othersBlocked = 0;
        int firstBlockedHour = -1;
        for(int minute = 0; minute < 48 * 60; minute++){
            // 남이 먼저 보낸다 (다시 찬 한 통을 남이 먼저 가져가는, 다른 사람에게 가장 나쁜 경우)
            if(limiter.tryMail("203.0.113.1" , "a" + minute + "@example.com")){
                attackerSent++;
            }
            if(minute % 60 == 30){
                int hour = minute / 60;
                if(!limiter.tryMail("198.51.100." + (hour + 1) , "user" + hour + "@example.com")){
                    othersBlocked++;
                    if(firstBlockedHour < 0){
                        firstBlockedHour = hour;
                    }
                }
            }
            clock.pass(Duration.ofMinutes(1));
        }
        return new Result(attackerSent , othersBlocked , firstBlockedHour);
    }

    @Test
    void IP_하나로는_사이트_전체_메일_한도를_비우지_못한다(){
        // IP마다 하루 한도가 없던 때 (12-08 전): 남이 IP 하나로 전체 300통을 비우고 그 뒤로도 다시 차는 대로 가져가서 다른 사람이 막혔다
        Result before = simulate(1_000_000);
        // IP마다 하루 50통
        Result after = simulate(50);
        System.out.println("MemberLimiterTest before " + before + " after " + after);

        assertThat(before.othersBlocked()).isGreaterThan(0);
        assertThat(after.othersBlocked()).isZero();
        // 하루 50통은 처음 50통을 쓴 뒤에도 조금씩 다시 차서 이틀이면 150통쯤이다
        assertThat(after.attackerSent()).isLessThanOrEqualTo(50 + 2 * 50 + 1);
    }

    @Test
    void IP마다_하루_50통을_넘기면_그_IP만_막힌다(){
        HandClock clock = new HandClock();
        MemberLimiter limiter = new MemberLimiter(30 , 10 , 30 , 30 , 50 , 300 , 60 , 100 , clock);
        // 세 시간 동안 1분마다 30통씩 보내 본다
        int sent = 0;
        for(int minute = 0; minute < 3 * 60; minute++){
            for(int i = 0; i < 30; i++){
                if(limiter.tryMail("203.0.113.2" , "b" + minute + "-" + i + "@example.com")){
                    sent++;
                }
            }
            clock.pass(Duration.ofMinutes(1));
        }
        // 하루 50통과 세 시간 동안 다시 찬 6통쯤까지만 (한 시간 30통의 한도만 있었다면 처음 30통에 다시 찬 90통으로 120통)
        assertThat(sent).isBetween(50 , 57);
        // 같은 때 다른 IP는 그대로 보낸다
        assertThat(limiter.tryMail("203.0.113.3" , "c@example.com")).isTrue();
    }

    // 가입 시작 (JM-156): 아이디가 있는지를 알려 주므로 IP마다 한 시간 60번과 하루 100번
    @Test
    void 가입_시작은_IP마다_한_시간_60번과_하루_100번이고_그_IP만_막힌다(){
        HandClock clock = new HandClock();
        MemberLimiter limiter = new MemberLimiter(30 , 10 , 30 , 30 , 50 , 300 , 60 , 100 , clock);
        // 한꺼번에 보내면 60번까지
        int burst = 0;
        for(int i = 0; i < 100; i++){
            if(limiter.trySignupStart("203.0.113.4")){
                burst++;
            }
        }
        assertThat(burst).isEqualTo(60);
        // 같은 때 다른 IP는 그대로 시작한다
        assertThat(limiter.trySignupStart("203.0.113.5")).isTrue();

        // 그 뒤로 이틀 동안 1분마다 30번씩 보내 본다 (스크립트로 쉬지 않고 보내는 것처럼)
        int[] perDay = new int[2];
        for(int minute = 0; minute < 2 * 24 * 60; minute++){
            for(int i = 0; i < 30; i++){
                if(limiter.trySignupStart("203.0.113.4")){
                    perDay[minute / (24 * 60)]++;
                }
            }
            clock.pass(Duration.ofMinutes(1));
        }
        System.out.println("MemberLimiterTest signup starts burst " + burst + " day1 " + perDay[0] + " day2 " + perDay[1]);
        // 첫날은 하루 몫에 남은 40번과 그날 다시 찬 100번쯤, 다음 날은 다시 찬 100번쯤까지만
        // (한 시간 60번만 있었다면 1분에 한 번씩 다시 차서 하루 1,440번)
        assertThat(burst + perDay[0]).isBetween(199 , 201);
        assertThat(perDay[1]).isBetween(99 , 101);
    }
}
