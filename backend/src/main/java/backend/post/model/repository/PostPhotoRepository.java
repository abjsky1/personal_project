package backend.post.model.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.post.model.entity.PostPhoto;

// 글의 둘째 장부터의 사진 (JM-56)을 읽고 쓰는 Repository
public interface PostPhotoRepository extends JpaRepository<PostPhoto,Long> {

    // 한 글의 둘째 장부터의 사진, 차례대로 (글 화면의 넘겨 보기, AI 분석). 사진이 한 장인 글이면 빈 목록
    // 유일 조건 (post_id, seq)의 색인으로 읽는다
    List<PostPhoto> findByPostIdOrderBySeq(Long postId);

    // 여러 글의 둘째 장부터의 사진을 한 번에 (피드 한 쪽의 사진 수). 글마다 따로 읽으면 글 24개에 쿼리가 24번 더 나간다 (N+1 문제)
    List<PostPhoto> findByPostIdInOrderByPostIdAscSeqAsc(Collection<Long> postIds);

    // 보관함의 완전 삭제 (JM-132): 이 글의 사진 줄을 지운다 → DELETE FROM post_photos WHERE post_id = ?
    // 사진 파일은 PostService가 이 줄들의 이름으로 따로 지운다. 사진이 한 장인 글이면 0
    @Modifying
    @Query("delete from PostPhoto p where p.postId = :postId")
    int purgeByPostId(@Param("postId") Long postId);
}
