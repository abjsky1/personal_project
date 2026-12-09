package backend.notice.model.entity;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import backend.common.web.AppAgent;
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

// 앱에서 공지 상세를 연 기록 (app_notice_views 테이블, JM-134, 기획서 19.3). 앱이 공지 상세를 처음 열 때마다 한 줄
// 글의 앱 조회 기록(app_post_views)과 같은 모양, 같은 까닭이다: 웹 조회수(notice_views)와 섞지 않고 따로 센다.
// 운영자의 개발 시험은 DEBUG 빌드라 빼고 셀 수 있다.
// 남기는 값은 공지 번호, 플랫폼, 빌드, 앱 버전, 시각뿐이다. IP와 기기 번호는 남기지 않는다.
// 공지 번호는 notices.json의 id다 (공지 글은 DB에 없다). 공지를 지워도 줄은 그대로 둔다
@Entity
@Table(name = "app_notice_views" , indexes = @Index(name = "idx_app_notice_views_notice_id" , columnList = "notice_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppNoticeView {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "notice_id" , nullable = false)
    private Long noticeId;

    // enum은 이름으로, 컬럼은 VARCHAR로 저장한다 (값을 더해도 저장이 실패하지 않게. AppPostView와 같다)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 10)
    private AppAgent.Platform platform;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 10)
    private AppAgent.Build build;

    // 앱 이름표의 버전 (AppAgent가 29자까지만 받는다)
    @Column(nullable = false , length = 30)
    private String appVersion;

    @Column(nullable = false)
    private Instant viewedAt;

    public AppNoticeView(Long noticeId , AppAgent agent){
        this.noticeId = noticeId;
        this.platform = agent.platform();
        this.build = agent.build();
        this.appVersion = agent.appVersion();
        this.viewedAt = Instant.now();
    }
}
