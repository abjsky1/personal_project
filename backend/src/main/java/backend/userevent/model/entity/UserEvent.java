package backend.userevent.model.entity;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 서버에서 일어난 일 한 줄 (user_events 테이블, JM-114, 기획서 20.7의 "로그"와 20.9)
// 운영자 결정(12-04, "활동, 클릭, IP 등 싹 다")에 따라 IP와 User-Agent를 그대로 남긴다. 넣은 아이디, 이메일, 비밀번호는 남기지 않는다
// 지우지 않는다 (운영자 결정 12-07 "영원히 남겨놔". 처음에는 1년이 지나면 지웠다). 탈퇴해도 회원 번호와 함께 남는다
// 저장은 UserEventRecorder가 INSERT 한 문장으로 한다. 이 클래스는 테이블 모양을 정한다 (ddl-auto=update가 만든다. PageView와 같은 방식)
// 대상 번호(글, 댓글 번호) 칸은 쓰기를 남길 때 더한다
@Entity
@Table(name = "user_events" , indexes = {
        @Index(name = "idx_user_events_member" , columnList = "member_id, created_at"),
        @Index(name = "idx_user_events_created_at" , columnList = "created_at")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 종류는 MySQL enum이 아닌 글자 칸으로 만든다: 나중에 종류를 더해도 저장이 거절되지 않는다 (PageView와 같다)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 30 , nullable = false)
    private UserEventType type;

    // 누가: 회원 번호. 없는 아이디로 로그인하려 했으면 비어 있다
    @Column(name = "member_id")
    private Long memberId;

    // 요청을 보낸 IP (IPv6도 45자 안에 들어간다)
    @Column(length = 45)
    private String ip;

    // 브라우저가 보낸 User-Agent 전체 (512자까지)
    @Column(name = "user_agent" , length = 512)
    private String userAgent;

    // IP로 찾은 시/도 (IpRegionResolver). 모르면 "알 수 없음", 한국 밖이면 "해외"
    @Column(length = 20 , nullable = false)
    private String sido;

    @Column(name = "created_at" , nullable = false)
    private Instant createdAt;
}
