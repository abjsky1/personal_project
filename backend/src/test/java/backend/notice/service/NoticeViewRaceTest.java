package backend.notice.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

// 아직 조회수 줄이 없는 공지를 여러 사람이 함께 처음 열어도 모두 열리고 조회수를 잃지 않는지 (JM-153)
// 예전의 "UPDATE가 0줄이면 INSERT"는 줄이 없는 번호에서 MySQL 교착으로 한쪽이 되돌려졌다 (번호가 달라도 같은 빈 구간이면)
// 트랜잭션 하나로 묶으면 동시에 온 요청을 흉내 낼 수 없어서 @Transactional을 쓰지 않는다 (MemberRaceTest와 같다).
// 로컬 테스트 DB는 개발 서버와 같이 쓰므로, 시험에 쓰는 공지 번호들의 조회수를 먼저 읽어 두고 끝에 그대로 되돌린다
@SpringBootTest
class NoticeViewRaceTest {

    private static final String PHONE_BROWSER = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15";

    // 한 번에 함께 여는 사람 수와 되풀이할 횟수 (고치기 전 코드는 이 횟수 안에서 교착이 났다: 기록 저장소 update_picture/JM-153)
    private static final int PEOPLE = 8;
    private static final int ROUNDS = 20;

    @Autowired
    private NoticeService noticeService;

    @Autowired
    private NoticeCatalog catalog;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 시험에 쓰는 공지 번호: 가장 큰 번호부터 넷 (notices.json에 있는 번호여야 getDetail이 404로 막지 않는다).
    // 이어진 번호의 줄을 모두 지우면 넷이 notice_views의 같은 빈 구간에 든다
    private List<Long> numbers;

    // 시험 전에 있던 조회수 (줄이 없던 번호는 빠진다)
    private final Map<Long,Long> saved = new HashMap<>();

    @BeforeEach
    void 조회수를_읽어_둔다(){
        numbers = new ArrayList<>();
        for(long number = catalog.maxId(); number >= 1 && numbers.size() < 4; number--){
            if(catalog.find(number).isPresent()){
                numbers.add(number);
            }
        }
        for(Long number : numbers){
            List<Long> count = jdbcTemplate.queryForList("SELECT view_count FROM notice_views WHERE notice_id = ?" , Long.class , number);
            if(!count.isEmpty()){
                saved.put(number , count.get(0));
            }
        }
    }

    @AfterEach
    void 조회수를_되돌린다(){
        deleteRows();
        for(Map.Entry<Long,Long> entry : saved.entrySet()){
            jdbcTemplate.update("INSERT INTO notice_views (notice_id, view_count) VALUES (? , ?)" , entry.getKey() , entry.getValue());
        }
    }

    @Test
    void 줄이_없는_같은_공지를_여럿이_함께_처음_열어도_모두_열리고_조회수를_잃지_않는다() throws Exception{
        long number = numbers.get(0);
        for(int round = 1; round <= ROUNDS; round++){
            deleteRows();

            List<String> failures = together(PEOPLE , i -> number);

            assertThat(failures).as("%d번째" , round).isEmpty();
            assertThat(views(number)).as("%d번째" , round).isEqualTo(PEOPLE);
        }
    }

    @Test
    void 줄이_없는_다른_공지들을_함께_처음_열어도_서로_막지_않는다() throws Exception{
        for(int round = 1; round <= ROUNDS; round++){
            deleteRows();

            // 넷을 둘씩: 번호는 달라도 같은 빈 구간이다
            List<String> failures = together(PEOPLE , i -> numbers.get(i % numbers.size()));

            assertThat(failures).as("%d번째" , round).isEmpty();
            long total = 0;
            for(Long number : numbers){
                total += views(number);
            }
            assertThat(total).as("%d번째" , round).isEqualTo(PEOPLE);
        }
    }

    private void deleteRows(){
        for(Long number : numbers){
            jdbcTemplate.update("DELETE FROM notice_views WHERE notice_id = ?" , number);
        }
    }

    private long views(long number){
        List<Long> count = jdbcTemplate.queryForList("SELECT view_count FROM notice_views WHERE notice_id = ?" , Long.class , number);
        return count.isEmpty() ? 0 : count.get(0);
    }

    // 사람 people명이 한 출발선에서 함께 공지 상세를 연다. 실패한 요청의 예외 이름과 문장을 돌려준다 (모두 열렸으면 빈 목록)
    // whichNumber: 몇 번째 사람이 몇 번 공지를 여는지
    private List<String> together(int people , IntFunction<Long> whichNumber) throws Exception{
        ExecutorService threads = Executors.newFixedThreadPool(people);
        CountDownLatch ready = new CountDownLatch(people);
        CountDownLatch start = new CountDownLatch(1);
        try{
            List<Future<String>> futures = new ArrayList<>();
            for(int i = 0; i < people; i++){
                long number = whichNumber.apply(i);
                Callable<String> open = () -> {
                    ready.countDown();
                    start.await(10 , TimeUnit.SECONDS);
                    try{
                        noticeService.getDetail(number , PHONE_BROWSER);
                        return null;
                    }catch(RuntimeException e){
                        return e.getClass().getSimpleName() + ": " + e.getMessage();
                    }
                };
                futures.add(threads.submit(open));
            }
            ready.await(10 , TimeUnit.SECONDS);
            start.countDown();
            List<String> failures = new ArrayList<>();
            for(Future<String> future : futures){
                String failure = future.get(30 , TimeUnit.SECONDS);
                if(failure != null){
                    failures.add(failure);
                }
            }
            return failures;
        }finally{
            threads.shutdown();
        }
    }
}
