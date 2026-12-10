package backend.feedback.model.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.feedback.model.entity.Feedback;
import backend.post.model.entity.PostStatus;

// 피드백을 DB에서 읽고 쓰는 Repository (PostRepository와 같은 방식)
public interface FeedbackRepository extends JpaRepository<Feedback,Long> {

    // 목록은 따로 만든 메서드 없이 JpaRepository의 findAll(Pageable)을 쓴다 (JM-76).
    // 전에는 findByStatus로 ACTIVE인 글만 읽었는데, 삭제된 글도 번호와 자리를 지키려고 상태를 가리지 않고 번호순으로 읽는다.
    // 삭제된 글의 내용을 화면으로 넘기지 않는 일은 FeedbackSummary가 한다.

    // 상세, 삭제: ACTIVE인 것만
    Optional<Feedback> findByIdAndStatus(Long id , PostStatus status);

    // 회원이 닉네임을 바꾸면 그 회원의 피드백에 보이는 닉네임도 바꾼다 (JM-137, 글과 같다: PostRepository.renameMember)
    @Modifying(clearAutomatically = true)
    @Query("update Feedback f set f.nickname = :nickname where f.memberId = :memberId")
    int renameMember(@Param("memberId") Long memberId , @Param("nickname") String nickname);

    // 탈퇴 (JM-137): 회원 번호만 비운다. 피드백은 남긴 때의 닉네임으로 남고, 그 뒤로는 운영자만 지운다
    @Modifying(clearAutomatically = true)
    @Query("update Feedback f set f.memberId = null where f.memberId = :memberId")
    int detachMember(@Param("memberId") Long memberId);
}
