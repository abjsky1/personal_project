package backend.post.model.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import backend.analysis.model.dto.FoodAnalysisResult;
import backend.analysis.model.dto.FoodAnalyzerResponse;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.post.model.dto.SmallThumbnailTarget;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;

// 작은 썸네일(JM-102)이 없는 글 찾기와 채우기를 실제 DB로 확인한다. 개발 DB에 다른 글이 있어도 되도록 이 테스트가 만든 글만 본다.
// @Transactional: 테스트가 저장한 글은 끝나면 되돌린다
@SpringBootTest
@Transactional
class SmallThumbnailQueryTest {

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private FoodAnalysisRepository foodAnalysisRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void 지우지_않았고_작은_썸네일이_없는_글만_최신_글부터_찾는다(){
        Post older = save("older.jpg");
        Post newer = save("newer.jpg");
        Post already = save("already.jpg");
        already.addSmallThumbnail("already-small.jpg");
        Post deleted = save("deleted.jpg");
        deleted.deleteByAuthor();
        postRepository.flush();

        Set<Long> mine = Set.of(older.getId() , newer.getId() , already.getId() , deleted.getId());
        List<SmallThumbnailTarget> found = postRepository.findWithoutSmallThumbnail(PostStatus.ACTIVE).stream()
                .filter(target -> mine.contains(target.postId())).toList();

        assertThat(found).containsExactly(new SmallThumbnailTarget(newer.getId() , "newer.jpg") ,
                new SmallThumbnailTarget(older.getId() , "older.jpg"));
    }

    // 사진을 가린 글(JM-80)은 운영자가 올릴 수 있으므로 미리 만들어 둔다 (가린 동안에는 PhotoVisibility가 내주지 않는다)
    @Test
    void 사진을_가린_글도_찾는다(){
        Post held = save("held.jpg");
        FoodAnalysis analysis = new FoodAnalysis(held);
        analysis.markNotFood(new FoodAnalyzerResponse(
                new FoodAnalysisResult(false , List.of() , "HIGH" , "음식이 아니에요") , "test-model" , 1300 , 50) , 1500);
        foodAnalysisRepository.saveAndFlush(analysis);

        assertThat(postRepository.findWithoutSmallThumbnail(PostStatus.ACTIVE))
                .contains(new SmallThumbnailTarget(held.getId() , "held.jpg"));
    }

    // 글을 읽어 둔 사이에 다른 곳에서 작은 썸네일 이름이 채워지고 조회수가 올라도, 메모를 고치는 저장이 되돌리지 않는다
    // (JM-102 때는 변경 감지와 @DynamicUpdate로 지켰다. JM-141부터 메모는 메모 칸만 쓰는 UPDATE 한 문장으로 고친다)
    @Test
    void 메모를_고쳐도_그사이_채워진_이름과_조회수는_그대로다(){
        Post post = save("memo.jpg");
        jdbcTemplate.update("UPDATE posts SET small_thumbnail_key = 'filled.jpg', view_count = view_count + 3 WHERE id = ?" , post.getId());

        assertThat(postRepository.changeMemo(post.getId() , "고친 메모" , PostStatus.ACTIVE)).isEqualTo(1);
        // 같은 메모로 다시 저장해도 1이다: MySQL 드라이버는 바뀐 줄이 아니라 찾은 줄을 센다 (useAffectedRows의 기본값 false).
        // 이 값을 켜면 같은 메모를 저장할 때 0이 되어 POST_NOT_FOUND가 된다 (JM-141 검토)
        assertThat(postRepository.changeMemo(post.getId() , "고친 메모" , PostStatus.ACTIVE)).isEqualTo(1);

        assertThat(jdbcTemplate.queryForMap("SELECT memo, small_thumbnail_key, view_count FROM posts WHERE id = ?" , post.getId()))
                .containsEntry("memo" , "고친 메모").containsEntry("small_thumbnail_key" , "filled.jpg").containsEntry("view_count" , 3);
    }

    // 무중단 배포로 app 둘이 같이 채워도, 먼저 적은 이름(이미 화면에 나갔을 주소)이 남는다
    @Test
    void 비어_있을_때만_적고_이미_있으면_바꾸지_않는다(){
        Long id = save("a.jpg").getId();

        assertThat(postRepository.fillSmallThumbnail(id , "first.jpg")).isEqualTo(1);
        assertThat(postRepository.fillSmallThumbnail(id , "second.jpg")).isZero();

        assertThat(postRepository.findById(id).orElseThrow().getSmallThumbnailKey()).isEqualTo("first.jpg");
    }

    private Post save(String imageKey){
        return postRepository.saveAndFlush(new Post("썸네일시험" , "hash" , null , imageKey , "thumb-" + imageKey , null));
    }
}
