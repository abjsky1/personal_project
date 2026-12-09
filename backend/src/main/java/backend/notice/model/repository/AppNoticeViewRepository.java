package backend.notice.model.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import backend.notice.model.entity.AppNoticeView;

// 앱의 공지 조회 기록 (JM-134). 글의 앱 조회 기록(AppPostViewRepository)처럼 지금은 쓰기만 한다.
// 세는 쿼리는 운영자 통계에 앱 숫자를 넣을 때 만든다
public interface AppNoticeViewRepository extends JpaRepository<AppNoticeView,Long> {
}
