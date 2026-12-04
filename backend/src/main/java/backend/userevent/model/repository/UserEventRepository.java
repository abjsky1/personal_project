package backend.userevent.model.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.userevent.model.entity.UserEvent;

// 저장은 UserEventRecorder가 한다. 여기는 지우기와 (다음 조각의) 내 로그인 기록 보기
public interface UserEventRepository extends JpaRepository<UserEvent,Long> {

    // 이 회원의 기록을 남긴 차례대로
    List<UserEvent> findByMemberIdOrderById(Long memberId);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from UserEvent e where e.createdAt < :before")
    int deleteCreatedBefore(@Param("before") Instant before);
}
