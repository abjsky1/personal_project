package backend.mail.model.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.mail.model.entity.MailEvent;

// 저장은 MailEventRecorder가 한다. 여기는 관리자 화면의 최근 알림과 지우기
public interface MailEventRepository extends JpaRepository<MailEvent,Long> {

    // 최근에 남긴 50줄 (관리자 화면의 메일 쪽)
    List<MailEvent> findTop50ByOrderByIdDesc();

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from MailEvent e where e.createdAt < :before")
    int deleteCreatedBefore(@Param("before") Instant before);
}
