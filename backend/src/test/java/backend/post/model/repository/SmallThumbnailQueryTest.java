package backend.post.model.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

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
