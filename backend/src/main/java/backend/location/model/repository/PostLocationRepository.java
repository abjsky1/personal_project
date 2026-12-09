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

    // 탈퇴하는 회원이 로그인하고 올린 글의 위치를 공개 여부와 상관없이 모두 지운다 (JM-115, AccountService).
    // 탈퇴를 위치 제공 동의 철회로 본다 (기획서 5.1절): 남는 공개 글은 탈퇴한 뒤에 아무도 지울 수 없어서 동의를 거둘 길이 없어진다.
    // 글 하나를 지울 때는 보관함(JM-132)에서 완전 삭제할 때까지 위치를 남기지만, 탈퇴는 이 회원의 모든 글(지운 글까지)의 위치를 바로 지운다
    @Modifying(clearAutomatically = true)
    @Query("delete from PostLocation l where l.postId in (select p.id from Post p where p.memberId = :memberId)")
    int deleteAllOfMember(@Param("memberId") Long memberId);
}
