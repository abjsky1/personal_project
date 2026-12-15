package backend.push.model.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원의 기기 하나가 웹 푸시를 받는 자리 (push_subscriptions 테이블, JM-120, 기획서 20.8)
// 브라우저가 알려 준 푸시 서버 주소(endpoint)와 열쇠 둘(p256dh, auth). 이 셋이 있어야 그 기기에만 읽히는 알림을 보낼 수 있다
// 회원마다 많아야 MAX_PER_MEMBER줄이고 넘으면 가장 오래된 줄을 지운다. 탈퇴하면 DB에서 바로 지운다
// 켠 때의 로그인(loginId)에 묶인다: 그 로그인이 끝나면(로그아웃, 다른 기기 로그아웃, 비밀번호 바꾸기, 기한) 보내지 않고 지운다.
// 함께 쓰는 기기에서 다른 사람이 로그인했는데 앞사람의 칼로리가 잠금 화면에 오지 않게 (PR 전 검토)
// 주소와 열쇠는 로그에 남기지 않는다 (줄 번호와 회원 번호만)
@Entity
@Table(name = "push_subscriptions" , uniqueConstraints = @UniqueConstraint(name = "uk_push_subscriptions_endpoint" , columnNames = "endpoint"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PushSubscription {

    // 한 회원이 알림을 받는 기기 수의 한도 (휴대폰, 태블릿, PC를 바꿔 가며 써도 넉넉하게)
    public static final int MAX_PER_MEMBER = 5;
    // 이만큼 이어서 보내지 못하면 지운다 (열쇠를 바꿔 403이 나는 기기, 지워진 자리를 다른 코드로 답하는 기기)
    public static final int MAX_FAILURES = 3;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    // 이 기기에서 알림을 켠 로그인 (member_logins의 번호)
    private Long loginId;

    // 푸시 서버 주소. 브라우저 회사의 서버만 받는다 (PushEndpoints). 같은 주소는 한 줄뿐이다 (같은 기기를 다른 회원이 쓰면 그 회원 쪽으로 옮긴다)
    @Column(nullable = false , length = 500)
    private String endpoint;

    // 기기의 공개 열쇠(65바이트)와 비밀 값(16바이트)을 base64url 글자로
    @Column(nullable = false , length = 100)
    private String p256dh;

    @Column(nullable = false , length = 50)
    private String auth;

    // 화면에 보일 기기 이름 ("iPhone 사파리" 같은, 로그인 기록과 같은 DeviceNames)
    @Column(nullable = false , length = 60)
    private String device;

    @Column(nullable = false)
    private Instant createdAt;

    // 마지막으로 보낸 때 (보낸 적이 없으면 null)
    private Instant lastSentAt;

    // 이어서 보내지 못한 수 (보내면 0으로)
    @Column(nullable = false)
    private int failures;

    public PushSubscription(Long memberId , Long loginId , String endpoint , String p256dh , String auth , String device , Instant now){
        this.memberId = memberId;
        this.loginId = loginId;
        this.endpoint = endpoint;
        this.p256dh = p256dh;
        this.auth = auth;
        this.device = device;
        this.createdAt = now;
    }
}
