package backend.body.model.entity;

import java.math.BigDecimal;
import java.time.Instant;

import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원의 몸 정보 (member_bodies 테이블, JM-116, 기획서 20.3, 20.9, 20.11). 회원과 1:1이고 회원 번호가 곧 이 줄의 번호다
// 모든 칸을 비워 둘 수 있다 (필수 칸 없음, 넣은 만큼 단계별로 권장량이 나온다)
// 건강에 관한 정보라서 처음 저장할 때 따로 동의를 받고(consentedAt), 본인만 본다. 지우면 줄을 DB에서 바로 지운다 (동의를 거두는 것과 같다)
// 로그에는 값을 남기지 않는다 (회원 번호와 "저장, 지움"만)
@Entity
@DynamicUpdate
@Table(name = "member_bodies")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberBody {

    @Id
    private Long memberId;

    // @JdbcTypeCode(VARCHAR): MySQL의 ENUM 칸 대신 글자 칸으로 만든다 (값을 더해도 표를 바꾸지 않게, 글의 끼니와 같다)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 10)
    private Sex sex;

    // 출생 연도. 나이 = 올해 - 출생 연도 (섭취기준의 연령 구간을 고르는 데만 쓴다)
    private Short birthYear;

    @Column(precision = 4 , scale = 1)
    private BigDecimal heightCm;

    @Column(precision = 4 , scale = 1)
    private BigDecimal weightKg;

    // 활동 질문의 답. 활동 단계는 저장하지 않고 이 답으로 그때그때 고른다 (ActivityLevel.of)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 10)
    private WorkStyle workStyle;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 20)
    private ExerciseBand exerciseBand;

    // 근력운동을 주 2회 이상 하는지. 칼로리에는 쓰지 않고 목표(JM-117)의 단백질에 쓴다
    private Boolean strengthTraining;

    // 목표 (JM-117): 건강 유지, 감량, 근육 늘리기. 비어 있으면 건강 유지로 본다
    // JM-116 표에 칸을 더한다 (운영은 ddl-auto=update가 비울 수 있는 칸으로 더한다. 무중단 배포 동안 옛 app은 이 칸을 모르고 쓰지 않는다)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 10)
    private Goal goal;

    // 몸 정보에 동의한 때 (처음 저장할 때)
    @Column(nullable = false)
    private Instant consentedAt;

    @Column(nullable = false)
    private Instant updatedAt;

    // 몸무게를 바꾼 때 (JM-118, 기획서 20.3): 몸무게가 달라질 때만 지금으로. 체성분 측정의 체중과 어느 쪽이 최근인지 견줄 때 쓴다
    // 목표만 바꿔 저장해도 updatedAt은 지금이 되므로 그것으로 견주면 오래된 몸무게가 최근처럼 보인다
    // 비울 수 있는 칸으로 더한다 (운영은 ddl-auto=update. 이 칸이 생기기 전의 줄은 비어 있고, 그때는 updatedAt으로 본다)
    private Instant weightUpdatedAt;

    public MemberBody(Long memberId){
        this.memberId = memberId;
        this.consentedAt = Instant.now();
        this.updatedAt = this.consentedAt;
    }

    // 화면에서 넣은 값으로 모두 바꾼다 (비운 칸은 비운다)
    public void change(BodyValues values){
        // 이 칸이 생기기 전의 줄: 지난 저장 때를 몸무게의 때로 먼저 적어 둔다 (이번 저장이 몸무게를 그대로 두면 그때가 남는다)
        if(this.weightUpdatedAt == null){
            this.weightUpdatedAt = this.updatedAt;
        }
        if(!sameWeight(this.weightKg , values.weightKg())){
            this.weightUpdatedAt = Instant.now();
        }
        this.sex = values.sex();
        this.birthYear = values.birthYear() == null ? null : values.birthYear().shortValue();
        this.heightCm = values.heightCm();
        this.weightKg = values.weightKg();
        this.workStyle = values.workStyle();
        this.exerciseBand = values.exerciseBand();
        this.strengthTraining = values.strengthTraining();
        this.goal = values.goal();
        this.updatedAt = Instant.now();
    }

    // 몸무게를 넣은 때 (비어 있으면 지난 저장 때)
    public Instant weightTime(){
        return weightUpdatedAt == null ? updatedAt : weightUpdatedAt;
    }

    // 소수 자리만 다른 같은 몸무게(68과 68.0)는 바꾸지 않은 것으로 본다
    private static boolean sameWeight(BigDecimal before , BigDecimal after){
        if(before == null || after == null){
            return before == after;
        }
        return before.compareTo(after) == 0;
    }

    public BodyValues values(){
        return new BodyValues(sex , birthYear == null ? null : birthYear.intValue() , heightCm , weightKg , workStyle , exerciseBand ,
                strengthTraining , goal);
    }
}
