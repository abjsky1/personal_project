package backend.userevent.model.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import backend.userevent.model.entity.UserEvent;

// 저장은 UserEventRecorder가 한다. 여기는 계정 화면의 내 로그인 기록 보기. 지우지 않는다 (운영자 결정 12-07)
public interface UserEventRepository extends JpaRepository<UserEvent,Long> {

    // 이 회원의 기록을 남긴 차례대로
    List<UserEvent> findByMemberIdOrderById(Long memberId);

    // 내 로그인 기록: 최근 50줄. 색인 (member_id, created_at)을 거꾸로 읽는다
    List<UserEvent> findTop50ByMemberIdOrderByCreatedAtDescIdDesc(Long memberId);
}
