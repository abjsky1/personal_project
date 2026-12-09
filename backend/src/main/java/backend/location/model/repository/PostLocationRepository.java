// 위치 도메인의 Repository를 두는 패키지
package backend.location.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.location.model.entity.PostLocation;

// 게시글 위치를 DB에서 읽고 쓰는 Repository (기본 키 = 게시글 번호)
// 저장과 읽기는 save(), findById() 같은 기본 메서드를 쓴다.
public interface PostLocationRepository extends JpaRepository<PostLocation,Long> {

    // 보관함의 완전 삭제 (JM-132): 이 글의 위치 줄을 지운다 → DELETE FROM post_locations WHERE post_id = ?
    // 글을 지울 때(작성자, 운영자)는 위치를 남겨 두고, 완전 삭제할 때만 지운다. 위치가 없는 글이면 0
    @Modifying
    @Query("delete from PostLocation l where l.postId = :postId")
    int purgeByPostId(@Param("postId") Long postId);
}
