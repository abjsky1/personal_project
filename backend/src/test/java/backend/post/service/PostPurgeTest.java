package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.comment.model.entity.Comment;
import backend.comment.model.repository.CommentRepository;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.image.ImageStorage;
import backend.location.model.entity.PostLocation;
import backend.location.model.repository.PostLocationRepository;
import backend.location.model.vo.GeoPoint;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import software.amazon.awssdk.services.s3.model.S3Exception;

// 보관함의 완전 삭제(JM-132)가 실패하거나 되돌리기와 겹칠 때 DB에 무엇이 남는지.
// 트랜잭션이 실제로 끝나야(되돌아가거나 확정돼야) 보이는 일이라 @Transactional을 쓰지 않고, 만든 줄은 끝에 직접 지운다 (MemberRaceTest와 같은 방식)
// 사진 저장소는 가짜(MockitoBean)로 바꿔서 S3가 권한이 없다고 거절하는 경우를 만든다
@SpringBootTest
class PostPurgeTest {

    // 이 테스트가 만든 글의 닉네임 (끝에 이 닉네임의 글과 딸린 줄을 지운다)
    private static final String NICKNAME = "jm132퍼지시험";

    @Autowired
    private PostService postService;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private PostLocationRepository postLocationRepository;

    @Autowired
    private CommentRepository commentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private ImageStorage imageStorage;

    @AfterEach
    void 만든_줄을_지운다(){
        jdbcTemplate.update("DELETE c FROM comments c JOIN posts p ON p.id = c.post_id WHERE p.nickname = ?" , NICKNAME);
        jdbcTemplate.update("DELETE l FROM post_locations l JOIN posts p ON p.id = l.post_id WHERE p.nickname = ?" , NICKNAME);
        jdbcTemplate.update("DELETE a FROM food_analyses a JOIN posts p ON p.id = a.post_id WHERE p.nickname = ?" , NICKNAME);
        jdbcTemplate.update("DELETE FROM posts WHERE nickname = ?" , NICKNAME);
    }

    // 서버에 S3 지우기 권한이 없을 때: DB의 줄을 먼저 지웠더라도 트랜잭션이 되돌아가 모두 돌아온다 → 글은 보관함에 그대로 있다
    @Test
    void 사진을_지우지_못하면_완전_삭제를_멈추고_DB의_줄은_모두_그대로_남는다(){
        Long id = deletedPost();
        doThrow(S3Exception.builder().statusCode(403).message("Access Denied").build()).when(imageStorage).delete(anyString());

        assertThatThrownBy(() -> postService.purgeByAdmin(id))
                .isInstanceOfSatisfying(BusinessException.class , e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PHOTO_DELETE_FAILED));

        assertThat(postRepository.findById(id).orElseThrow().getStatus()).isEqualTo(PostStatus.DELETED_BY_ADMIN);
        assertThat(foodAnalysisRepository.findById(id)).isPresent();
        assertThat(postLocationRepository.findById(id)).isPresent();
        assertThat(commentRepository.countByPostIdAndStatus(id , PostStatus.ACTIVE)).isEqualTo(1);
    }

    // 탭 두 개에서 같은 글을 되돌리기와 완전 삭제로 동시에 눌러도 한쪽만 된다 (글을 잠그고 읽어서).
    // 되돌린 글의 사진이나 기록이 지워지는 일(살아 있는 글이 사진 없이 피드에 나오는 일)이 없어야 한다. 순서가 매번 달라서 여러 번 해 본다
    @Test
    void 되돌리기와_완전_삭제가_한꺼번에_와도_한쪽만_되고_되돌린_글은_온전하다() throws Exception{
        for(int round = 0; round < 5; round++){
            Long id = deletedPost();

            List<Boolean> done = together(() -> tried(() -> postService.restoreByAdmin(id)) , () -> tried(() -> postService.purgeByAdmin(id)));

            assertThat(done).containsExactlyInAnyOrder(true , false);
            Optional<Post> after = postRepository.findById(id);
            if(after.isPresent()){
                // 되돌리기가 먼저: 글은 살아 있고, 사진 파일도 기록도 그대로다
                assertThat(after.get().getStatus()).isEqualTo(PostStatus.ACTIVE);
                verify(imageStorage , never()).delete(after.get().getImageKey());
                assertThat(foodAnalysisRepository.findById(id)).isPresent();
                assertThat(postLocationRepository.findById(id)).isPresent();
                assertThat(commentRepository.countByPostIdAndStatus(id , PostStatus.ACTIVE)).isEqualTo(1);
            }
            else{
                // 완전 삭제가 먼저: 딸린 줄까지 모두 없다
                assertThat(foodAnalysisRepository.findById(id)).isEmpty();
                assertThat(postLocationRepository.findById(id)).isEmpty();
                assertThat(commentRepository.countByPostIdAndStatus(id , PostStatus.ACTIVE)).isZero();
            }
        }
    }

    // 운영자가 지운 글 하나와 딸린 줄(분석 기록, 위치, 댓글)을 만든다. 작은 썸네일과 끝난 분석이 있어서 뒤에서 도는 일꾼이 맡지 않는다.
    // 글과 딸린 줄은 한 트랜잭션에서 저장한다 (분석 기록과 위치는 글을 객체로 들고 있어서, 글이 JPA가 관리하는 상태여야 한다)
    private Long deletedPost(){
        String passwordHash = passwordEncoder.encode("1234");
        Long id = transactionTemplate.execute(status -> {
            Post post = new Post(NICKNAME , passwordHash , null , UUID.randomUUID() + ".jpg" , UUID.randomUUID() + ".jpg" , null);
            post.addSmallThumbnail(UUID.randomUUID() + ".jpg");
            Post saved = postRepository.save(post);
            FoodAnalysis analysis = new FoodAnalysis(saved);
            analysis.markNotFood(new FoodAnalyzerResponse(
                    new FoodAnalysisResult(false , List.of() , "HIGH" , "음식이 아니에요") , "test-model" , 1300 , 50) , 1500);
            foodAnalysisRepository.save(analysis);
            postLocationRepository.save(new PostLocation(saved , GeoPoint.of(37.566535 , 126.977969) , Instant.now()));
            commentRepository.save(new Comment(saved.getId() , "댓글러" , passwordHash , "댓글"));
            return saved.getId();
        });
        postService.deleteByAdmin(id);
        return id;
    }

    // 일이 되면 true, 보관함에 없는 글이라(상대가 먼저 끝내서) 못 하면 false. 그 밖의 실패는 테스트 실패로 둔다
    private static boolean tried(Runnable work){
        try{
            work.run();
            return true;
        }catch(BusinessException e){
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.POST_NOT_FOUND);
            return false;
        }
    }

    // 두 일을 동시에 출발시키고 둘의 결과를 받는다
    private static List<Boolean> together(Callable<Boolean> first , Callable<Boolean> second) throws Exception{
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try{
            Future<Boolean> a = pool.submit(() -> {
                start.await();
                return first.call();
            });
            Future<Boolean> b = pool.submit(() -> {
                start.await();
                return second.call();
            });
            start.countDown();
            return List.of(a.get(30 , TimeUnit.SECONDS) , b.get(30 , TimeUnit.SECONDS));
        }finally{
            pool.shutdownNow();
        }
    }
}
