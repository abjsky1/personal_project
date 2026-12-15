package backend.notice.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import backend.notice.model.entity.NoticeView;

public interface NoticeViewRepository extends JpaRepository<NoticeView,Long> {

    // 조회수 1 올리기. 줄이 없으면(처음 열린 공지) 1로 만든다 (MySQL의 INSERT ... ON DUPLICATE KEY UPDATE, JM-153).
    // SQL 한 문장이라 두 사람이 동시에 열어도 숫자를 잃지 않고, 처음 열린 공지에서도 교착하지 않는다
    // (먼저 넣은 요청이 커밋하지 못하고 되돌려지면 기다리던 요청끼리 교착할 수 있지만, getDetail은 넣은 뒤 읽기만 해서 DB 연결이 끊길 때뿐이다).
    // 예전에는 "UPDATE가 0줄이면 INSERT"의 두 단계였다. 줄이 없는 번호의 UPDATE는 그 번호가 들어갈 빈 구간에 틈 잠금을 걸고,
    // 틈 잠금은 서로 막지 않아 두 요청이 함께 잡은 뒤 둘 다 INSERT하려다 서로를 기다려 MySQL이 한쪽을 되돌렸다 (500)
    // clearAutomatically: 바로 뒤에 같은 트랜잭션에서 읽는 조회수가 JPA가 들고 있던 옛 값이 아니라 DB의 새 값이 되게
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT INTO notice_views (notice_id, view_count) VALUES (:id, 1) "
            + "ON DUPLICATE KEY UPDATE view_count = view_count + 1" , nativeQuery = true)
    void increment(@Param("id") Long id);
}
