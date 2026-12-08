// 위치 도메인의 Repository를 두는 패키지
package backend.location.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.location.model.entity.PostLocation;

// 게시글 위치를 DB에서 읽고 쓰는 Repository (기본 키 = 게시글 번호)
// save(), findById(), deleteById() 같은 기본 메서드를 주로 쓴다
public interface PostLocationRepository extends JpaRepository<PostLocation,Long> {

    // 탈퇴하는 회원이 로그인하고 올린 글의 위치를 공개 여부와 상관없이 모두 지운다 (JM-115, AccountService).
    // 작성자가 글을 지우면 위치를 지우는 것과 같은 까닭이다 (위치 제공 동의 철회로 본다, 기획서 5.1절):
    // 나만 보기 글은 바로 뒤에 작성자가 지운 글이 되고, 남는 공개 글은 탈퇴한 뒤에 아무도 지울 수 없어서 동의를 거둘 길이 없어진다
    @Modifying(clearAutomatically = true)
    @Query("delete from PostLocation l where l.postId in (select p.id from Post p where p.memberId = :memberId)")
    int deleteAllOfMember(@Param("memberId") Long memberId);
}
