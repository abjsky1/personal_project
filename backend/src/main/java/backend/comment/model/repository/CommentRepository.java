package backend.comment.model.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.comment.model.dto.CommentCount;
import backend.comment.model.entity.Comment;
import backend.post.model.entity.PostStatus;

// 댓글을 DB에서 읽고 쓰는 Repository (PostRepository와 같은 방식: 메서드 이름으로 SQL을 만든다)
public interface CommentRepository extends JpaRepository<Comment,Long> {

    // 한 글의 댓글을 오래된 순으로 가져온다 (기획서 5절: 댓글은 오래된 순, 20개씩 커서 페이징). 답글은 빼고 댓글만 센다.
    // 목록(최신순, id < cursor)과 반대로, 지금 화면의 마지막 댓글 번호(cursor)보다 큰 번호를 이어서 가져온다.
    // 지운 댓글도 살아 있는 답글이 있으면 그 자리에 안내 글을 보여 줘야 해서 함께 가져온다 (exists).
    @Query("select c from Comment c where c.postId = :postId and c.parentId is null and c.id > :cursor"
            + " and (c.status = :status or exists (select r.id from Comment r where r.parentId = c.id and r.status = :status))"
            + " order by c.id asc")
    List<Comment> findTopLevelForPage(@Param("postId") Long postId , @Param("status") PostStatus status ,
            @Param("cursor") Long cursor , Limit limit);

    // 화면에 나온 댓글들의 답글을 한 번에 가져온다 (댓글마다 따로 읽으면 N+1)
    List<Comment> findByParentIdInAndStatusOrderByIdAsc(Collection<Long> parentIds , PostStatus status);

    // 삭제할 댓글 찾기: 번호, 글 번호, 상태가 모두 맞아야 한다 (다른 글의 댓글 번호를 넣어도 찾지 못하게)
    Optional<Comment> findByIdAndPostIdAndStatus(Long id , Long postId , PostStatus status);

    // 답글을 달 댓글 찾기: 이 글의 살아 있는 댓글이어야 하고, 답글(parentId가 있는 것)은 찾지 않는다
    Optional<Comment> findByIdAndPostIdAndStatusAndParentIdIsNull(Long id , Long postId , PostStatus status);

    // 운영자 삭제용: 글 번호 없이 댓글 번호와 상태로 찾는다
    Optional<Comment> findByIdAndStatus(Long id , PostStatus status);

    // 댓글을 지운다 (작성자 삭제와 운영자 삭제, CommentService). 아직 살아 있는 댓글일 때만 상태와 지운 시각을 바꾸고, 바꾼 줄 수를 돌려준다 (JM-141)
    // 같은 댓글의 삭제 둘이 겹치면 늦은 쪽은 0줄이다: 먼저 지운 쪽의 상태(누가 지웠는지)와 지운 시각을 덮어쓰지 않는다 (PostRepository.markDeleted와 같다)
    // flushAutomatically, clearAutomatically: 앞의 저장을 먼저 보내고, 끝난 뒤 JPA의 기억을 비워 다음 조회가 DB의 새 값을 읽게 한다
    @Modifying(flushAutomatically = true , clearAutomatically = true)
    @Query("update Comment c set c.status = :status , c.deletedAt = :deletedAt where c.id = :id and c.status = :active")
    int markDeleted(@Param("id") Long id , @Param("status") PostStatus status , @Param("deletedAt") Instant deletedAt ,
            @Param("active") PostStatus active);

    // 한 글의 댓글 수 (상세 화면의 "댓글 N개"). 답글도 함께 센다.
    long countByPostIdAndStatus(Long postId , PostStatus status);

    // 글 여러 개의 댓글 수를 한 번에 센다 (목록 카드의 "댓글 3"). 글마다 따로 세면 글 20개에 쿼리가 20번 나간다 (N+1).
    // @Query: 메서드 이름 규칙으로 만들기 어려운 쿼리는 직접 적는다 (JPQL: 테이블 대신 엔티티 이름을 쓰는 SQL 비슷한 문법)
    // 결과는 CommentCount(글 번호, 개수) 모양으로 받는다. as 뒤의 이름이 CommentCount의 getter 이름과 짝을 이룬다.
    @Query("select c.postId as postId, count(c) as count from Comment c"
            + " where c.postId in :postIds and c.status = :status group by c.postId")
    List<CommentCount> countByPostIds(@Param("postIds") Collection<Long> postIds , @Param("status") PostStatus status);

    // 회원이 닉네임을 바꾸면 그 회원의 댓글에 보이는 닉네임도 바꾼다 (JM-137, 글과 같다: PostRepository.renameMember)
    @Modifying(clearAutomatically = true)
    @Query("update Comment c set c.nickname = :nickname where c.memberId = :memberId")
    int renameMember(@Param("memberId") Long memberId , @Param("nickname") String nickname);

    // 탈퇴 (JM-137): 회원 번호만 비운다. 댓글은 단 때의 닉네임으로 남고, 그 뒤로는 운영자만 지운다 (회원의 공개 글과 같다)
    @Modifying(clearAutomatically = true)
    @Query("update Comment c set c.memberId = null where c.memberId = :memberId")
    int detachMember(@Param("memberId") Long memberId);

    // 보관함의 완전 삭제 (JM-132): 한 글의 댓글과 답글 줄을 모두 지운다 (이미 지운 댓글도) → DELETE FROM comments WHERE post_id = ?
    // 답글도 같은 post_id를 가지므로 한 번에 지워진다. 댓글끼리는 외래 키로 잇지 않아서(parentId는 번호만) 순서를 따지지 않는다
    @Modifying
    @Query("delete from Comment c where c.postId = :postId")
    int purgeByPostId(@Param("postId") Long postId);
}
