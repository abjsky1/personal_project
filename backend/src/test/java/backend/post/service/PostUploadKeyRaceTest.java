package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import backend.image.LocalImageStorage;
import backend.image.SaveHookImageStorage;
import backend.image.TestImages;
import backend.post.model.dto.PostCreateForm;
import backend.post.model.entity.Post;
import backend.post.model.repository.PostRepository;

// 같은 올리기 열쇠(JM-131)의 요청이 한꺼번에 와도 글은 하나이고, 둘 다 그 글의 번호를 받는지
// 트랜잭션 하나로 묶으면 동시에 온 요청을 흉내 낼 수 없어서 @Transactional을 쓰지 않고, 만든 글은 끝에 직접 지운다 (MemberRaceTest와 같다)
// 올린 사진은 uploads/ 대신 build/test-uploads/에 저장한다 (PostCreateApiTest와 같다)
@SpringBootTest
@TestPropertySource(properties = "app.upload-dir=build/test-uploads")
class PostUploadKeyRaceTest {

    // 이 테스트가 쓰는 열쇠는 모두 이 글자로 시작한다 (끝에 지울 때 이것으로 찾는다)
    private static final String KEY_HEAD = "feedface";

    @Autowired
    private PostService postService;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 사진 저장소에 "저장하기 직전에 할 일"을 끼워 넣는다: 두 요청이 모두 사진을 만들 때까지 저장을 기다리게 하거나(첫 테스트),
    // 사진을 저장하는 사이에 다른 요청이 먼저 글을 저장한 것처럼 만든다(둘째 테스트). 테스트가 끝나면 빼서 진짜 저장만 한다
    // Mockito 스파이에 동작을 심지 않는 까닭은 SaveHookImageStorage에 적었다 (뒤에서 도는 분석 일꾼과 겹쳐 가끔 실패했다)
    @Autowired
    private SaveHookImageStorage imageStorage;

    // 트랜잭션 도구를 엿본다: 저장이 잠금 실패(교착)로 되돌려진 것처럼 만든다 (넷째와 다섯째 테스트). 다른 테스트에서는 진짜로 돈다
    // 사진 저장소와 달리 Mockito로 심어도 겹치지 않는다: 테스트에서 뒤에서 도는 일꾼 가운데 이 도구를 쓰는 것이 없다
    // (쓰는 곳은 글 올리기, 가입, 아이디와 비밀번호 찾기, 계정 바꾸기뿐이고 모두 요청 스레드에서 돈다)
    @MockitoSpyBean
    private TransactionTemplate transactionTemplate;

    // 이 테스트에서만 사진 저장소를 SaveHookImageStorage로 바꾼다 (진짜 저장은 감싼 LocalImageStorage가 한다)
    // @TestConfiguration: 이 테스트의 설정에 Bean을 더한다
    // @Primary: 사진 저장소 Bean이 둘이 되므로, ImageStorage를 받는 곳(PostService, 분석 일꾼)은 이것을 받는다
    @TestConfiguration
    static class SaveHookConfig {
        @Bean
        @Primary
        SaveHookImageStorage saveHookImageStorage(LocalImageStorage real){
            return new SaveHookImageStorage(real);
        }
    }

    // 지난 실행이 중간에 멈춰 이 테스트의 열쇠로 남긴 글이 있어도 겹치지 않게, 시작할 때도 지운다
    @BeforeEach
    void 남은_글을_지운다(){
        deleteRacePosts();
    }

    @AfterEach
    void 만든_글을_지운다(){
        deleteRacePosts();
    }

    // 끼워 넣은 일을 빼서 다음 테스트는 진짜 저장만 하게 한다 (스파이였을 때는 Spring이 테스트마다 되돌려 줬다)
    @AfterEach
    void 저장_직전에_할_일을_뺀다(){
        imageStorage.beforeSave(null);
    }

    // 분석 기록이 글을 가리키므로 먼저 지운다. 분석 일꾼은 AI 키가 없어(테스트 설정) 바로 끝난다
    private void deleteRacePosts(){
        jdbcTemplate.update("DELETE a FROM food_analyses a JOIN posts p ON p.id = a.post_id WHERE p.upload_key LIKE 'feedface%'");
        jdbcTemplate.update("DELETE FROM posts WHERE upload_key LIKE 'feedface%'");
    }

    // 두 요청이 거의 같이 와서, 둘 다 "이 열쇠의 글이 아직 없다"고 보고 사진을 만든다 (사진 처리는 한 번에 한 장이라 차례로)
    // 먼저 저장한 쪽이 글을 만들고, 뒤에 저장하는 쪽은 유일 조건에 걸려 그 글의 번호를 받는다
    // 한 요청이 다른 요청이 글을 찾기 전에 저장까지 끝내 버리면 겹치지 않으므로, 두 요청이 모두 사진 저장에 닿을 때까지
    // 저장을 기다리게 한다 (사진 저장은 글을 찾은 뒤, 사진 처리가 끝난 뒤라 둘 다 글을 찾지 못한 채로 저장에 들어간다)
    @Test
    void 같은_열쇠의_올리기_둘이_함께_와도_글은_하나이고_둘_다_그_번호를_받는다() throws Exception{
        String key = KEY_HEAD + "0".repeat(24);
        CountDownLatch bothMadePhotos = new CountDownLatch(2);
        AtomicInteger saves = new AtomicInteger();
        imageStorage.beforeSave(() -> {
            saves.incrementAndGet();
            bothMadePhotos.countDown();
            await(bothMadePhotos);
        });

        List<Long> ids = together(2 , () -> postService.create(form(key , "경주")));

        assertThat(ids.get(0)).isNotNull().isEqualTo(ids.get(1));
        assertThat(postsWithKey(key)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM food_analyses WHERE post_id = ?" , Integer.class , ids.get(0))).isEqualTo(1);
        // 두 요청 모두 사진 셋(큰 사진, 썸네일 둘)을 저장했다: 진 쪽도 글을 찾지 못하고 사진을 만든 뒤 겹쳤다는 뜻이다
        assertThat(saves.get()).isEqualTo(6);
    }

    // 위의 경주는 두 요청이 같은 때에 글을 찾아야 저장에서 겹친다. 여기서는 사진을 저장하는 사이에
    // 같은 열쇠의 글을 먼저 저장해 두어, 겹쳐서 거절당한 뒤 이긴 글을 찾는 길을 꼭 지나게 한다
    @Test
    void 사진을_만드는_사이에_다른_요청이_먼저_저장했으면_그_글의_번호를_준다() throws Exception{
        String key = KEY_HEAD + "1".repeat(24);
        AtomicReference<Long> winner = new AtomicReference<>();
        imageStorage.beforeSave(() -> {
            if(winner.get() == null){
                Post other = new Post("먼저온요청" , "hash" , null , "race-main.jpg" , "race-thumb.jpg" , null);
                other.addUploadKey(key);
                winner.set(postRepository.save(other).getId());
            }
        });

        int postsBefore = count("posts");
        int analysesBefore = count("food_analyses");

        Long id = postService.create(form(key , "경주"));

        assertThat(id).isEqualTo(winner.get());
        assertThat(postsWithKey(key)).isEqualTo(1);
        assertThat(postRepository.findById(id).orElseThrow().getNickname()).isEqualTo("먼저온요청");
        // 늘어난 글은 먼저 온 요청의 글 하나뿐이고, 진 쪽의 분석 대기 기록은 어디에도 남지 않았다
        // (위치, 분석 대기 기록은 글과 한 트랜잭션이라 함께 되돌려진다. 먼저 온 요청의 글은 테스트가 바로 저장해 분석 기록이 없다)
        assertThat(count("posts")).isEqualTo(postsBefore + 1);
        assertThat(count("food_analyses")).isEqualTo(analysesBefore);
    }

    // 저장이 거절됐는데 그 열쇠의 글이 없으면 열쇠와 상관없는 오류다. 삼키지 않고 그대로 던진다
    // (닉네임 길이 검사를 건너뛰고 서비스를 바로 불러, DB 칸(20자)보다 긴 닉네임으로 저장을 실패시킨다)
    @Test
    void 열쇠와_상관없는_저장_오류는_그대로_던진다(){
        String key = KEY_HEAD + "2".repeat(24);

        assertThatThrownBy(() -> postService.create(form(key , "가".repeat(25))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(postsWithKey(key)).isZero();
    }

    // 셋 이상이 함께 오면 MySQL이 기다리던 요청 하나를 교착으로 되돌릴 수 있다 (잠금 실패, JM-131 검토)
    // 그때도 이긴 글이 이미 저장돼 있으면 그 글의 번호를 준다. 저장이 그렇게 실패한 것처럼 만든다
    // (뒤에서 도는 다른 일이 이 도구를 쓰면 진짜로 돌게, 이 테스트의 스레드에서 부를 때만 실패시킨다)
    @Test
    void 저장이_잠금_실패로_되돌려져도_이긴_글이_있으면_그_번호를_준다(){
        String key = KEY_HEAD + "3".repeat(24);
        Thread testThread = Thread.currentThread();
        AtomicReference<Long> winner = new AtomicReference<>();
        doAnswer(invocation -> {
            if(Thread.currentThread() != testThread){
                return invocation.callRealMethod();
            }
            Post other = new Post("먼저온요청" , "hash" , null , "race-main.jpg" , "race-thumb.jpg" , null);
            other.addUploadKey(key);
            winner.set(postRepository.save(other).getId());
            throw new CannotAcquireLockException("Deadlock found when trying to get lock; try restarting transaction");
        }).when(transactionTemplate).execute(any());

        Long id = postService.create(form(key , "경주"));

        assertThat(id).isEqualTo(winner.get());
        assertThat(postsWithKey(key)).isEqualTo(1);
    }

    // 잠금 실패인데 그 열쇠의 글이 아직 없으면 (이긴 쪽이 아직 저장 중) 그대로 던진다. 앱은 실패를 보이고, 다시 누르면 그 글이 열린다
    @Test
    void 잠금_실패인데_이긴_글이_아직_없으면_그대로_던진다(){
        String key = KEY_HEAD + "4".repeat(24);
        Thread testThread = Thread.currentThread();
        doAnswer(invocation -> {
            if(Thread.currentThread() != testThread){
                return invocation.callRealMethod();
            }
            throw new CannotAcquireLockException("Deadlock found when trying to get lock; try restarting transaction");
        }).when(transactionTemplate).execute(any());

        assertThatThrownBy(() -> postService.create(form(key , "경주")))
                .isInstanceOf(CannotAcquireLockException.class);
        assertThat(postsWithKey(key)).isZero();
    }

    // 앱이 보내는 것과 같은 올리기 (칸 검사는 컨트롤러가 하므로 여기서는 하지 않는다)
    private PostCreateForm form(String key , String nickname){
        PostCreateForm form = new PostCreateForm();
        form.setNickname(nickname);
        form.setPassword("1234");
        form.setImage(List.of(new MockMultipartFile("image" , "food.jpg" , "image/jpeg" , TestImages.jpeg(300 , 200))));
        form.setUploadKey(key);
        return form;
    }

    private int postsWithKey(String key){
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM posts WHERE upload_key = ?" , Integer.class , key);
    }

    // 래치가 0이 될 때까지 10초까지 기다린다
    // 저장 직전에 할 일은 Runnable이라 InterruptedException을 밖으로 던질 수 없어서 여기서 받는다
    private static void await(CountDownLatch latch){
        try{
            latch.await(10 , TimeUnit.SECONDS);
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
        }
    }

    // 표 전체의 행 수 (이 테스트가 늘리거나 남긴 행을 세려고)
    private int count(String table){
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table , Integer.class);
    }

    // 같은 일을 count개의 스레드에서 한꺼번에 하고 결과를 모은다 (MemberRaceTest와 같다)
    private static <T> List<T> together(int count , Callable<T> task) throws Exception{
        ExecutorService threads = Executors.newFixedThreadPool(count);
        try{
            List<Future<T>> futures = threads.invokeAll(Collections.nCopies(count , task));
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
