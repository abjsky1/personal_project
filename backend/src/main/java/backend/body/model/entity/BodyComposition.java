package backend.body.model.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 체성분 측정 (body_compositions 테이블, JM-118, 기획서 20.9, 영양 기준 자료 6절). 측정 한 번이 한 줄이고, 칸은 인바디 결과지를 기준으로 했다
// 건강에 관한 정보라서 처음 넣을 때 따로 동의를 받고, 본인만 본다. 지우면 DB에서 바로 지운다 (모두 지우면 동의를 거두는 것과 같다)
// 한 회원의 같은 검사일시는 한 줄만 (맞춰 보기 6번): (member_id, measured_at)의 고유 인덱스가 막고, 목록과 최근 측정도 이 인덱스로 읽는다
// 결과지 사진(JM-119): AI가 처음 읽은 값(ai_read)을 함께 둔다. 덧붙임 칸(extras: 표준범위, 부위별 평가 등)은 아직 없다
// 로그에는 값을 남기지 않는다 (회원 번호, 줄 번호, "넣음, 고침, 지움"만)
@Entity
@DynamicUpdate
@Table(name = "body_compositions" , uniqueConstraints = @UniqueConstraint(name = "uk_body_comp_member_measured" , columnNames = {"member_id",
        "measured_at"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BodyComposition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    // 검사일시 (한국 시각, 결과지에 적힌 그대로)
    @Column(nullable = false)
    private LocalDateTime measuredAt;

    @Column(length = 30)
    private String deviceModel;

    @Column(precision = 4 , scale = 1)
    private BigDecimal weightKg;

    @Column(precision = 4 , scale = 1)
    private BigDecimal skeletalMuscleKg;

    @Column(precision = 4 , scale = 1)
    private BigDecimal bodyFatKg;

    @Column(precision = 4 , scale = 1)
    private BigDecimal fatFreeMassKg;

    @Column(precision = 4 , scale = 1)
    private BigDecimal bodyFatPct;

    @Column(precision = 4 , scale = 1)
    private BigDecimal bmi;

    @Column(precision = 4 , scale = 1)
    private BigDecimal waistCm;

    // 무기질은 결과지에 소수 둘째 자리까지 나온다
    // 체수분은 이름을 적어 둔다: 끝의 대문자 하나(L)는 스프링이 밑줄로 나누지 않아 total_body_waterl이 된다
    @Column(name = "total_body_water_l" , precision = 5 , scale = 2)
    private BigDecimal totalBodyWaterL;

    @Column(precision = 5 , scale = 2)
    private BigDecimal proteinKg;

    @Column(precision = 5 , scale = 2)
    private BigDecimal mineralKg;

    // 기초대사량 (kcal)
    private Short bmrKcal;

    // 내장지방레벨, 인바디점수 (TINYINT)
    private Byte visceralFatLevel;

    private Byte inbodyScore;

    // 복부지방률 (허리 엉덩이 비), 전신 위상각 (도)
    @Column(precision = 3 , scale = 2)
    private BigDecimal waistHipRatio;

    @Column(precision = 3 , scale = 1)
    private BigDecimal phaseAngleDeg;

    // 직접 입력에서 비워 둔 칸을 서버가 계산해 채운 칸 이름 (쉼표로 잇는다. 예: "fatFreeMassKg,bmi")
    @Column(length = 100)
    private String computedFields;

    // 맞춰 보기(영양 기준 자료 6.2)에 걸린 채로 저장한 검사 번호 (쉼표로 잇는다. 예: "1,5")
    @Column(length = 50)
    private String checkFlags;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 10 , nullable = false)
    private CompSource source;

    // 결과지 사진으로 넣은 측정이면 AI가 처음 읽은 값 (JSON, 확인 화면의 칸 이름과 글자 그대로. 예: {"weightKg":"86.8"}). 아니면 null
    // 회원이 고친 칸을 세어 읽기 정확도를 본다 (영양 기준 자료 6.3의 6). 저장한 뒤 회원이 측정을 고쳐도 그대로 둔다
    @Column(columnDefinition = "TEXT")
    private String aiRead;

    // 결과지 사진으로 넣은 측정이면 결과지의 신장 (cm, 읽었을 때만). 결과지의 BMI는 이 신장으로 계산한 값이라
    // 맞춰 보기 4번(BMI)은 몸 정보의 키 대신 이것으로 본다: 넣을 때도, 나중에 측정을 고칠 때도 (PR 전 검토)
    @Column(precision = 4 , scale = 1)
    private BigDecimal sheetHeightCm;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    public BodyComposition(Long memberId , CompSource source){
        this.memberId = memberId;
        this.source = source;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    // 넣은 값(서버가 채운 칸 포함)과 채운 칸 이름, 걸린 검사 번호로 모두 바꾼다 (비운 칸은 비운다)
    public void change(BodyCompValues values , List<String> computed , List<Integer> flags){
        this.measuredAt = values.measuredAt();
        this.deviceModel = values.deviceModel();
        this.weightKg = values.weightKg();
        this.skeletalMuscleKg = values.skeletalMuscleKg();
        this.bodyFatKg = values.bodyFatKg();
        this.bodyFatPct = values.bodyFatPct();
        this.fatFreeMassKg = values.fatFreeMassKg();
        this.bmrKcal = values.bmrKcal() == null ? null : values.bmrKcal().shortValue();
        this.visceralFatLevel = values.visceralFatLevel() == null ? null : values.visceralFatLevel().byteValue();
        this.waistCm = values.waistCm();
        this.waistHipRatio = values.waistHipRatio();
        this.totalBodyWaterL = values.totalBodyWaterL();
        this.proteinKg = values.proteinKg();
        this.mineralKg = values.mineralKg();
        this.bmi = values.bmi();
        this.inbodyScore = values.inbodyScore() == null ? null : values.inbodyScore().byteValue();
        this.phaseAngleDeg = values.phaseAngleDeg();
        this.computedFields = computed.isEmpty() ? null : String.join("," , computed);
        this.checkFlags = flags.isEmpty() ? null : String.join("," , flags.stream().map(String::valueOf).toList());
        this.updatedAt = Instant.now();
    }

    // 결과지 사진으로 넣은 측정: AI가 처음 읽은 값과 결과지의 신장을 적는다 (지난 측정에서 가져온 줄을 같은 날의 사진으로 채울 때도 쓴다)
    public void readFromSheet(String aiRead , BigDecimal sheetHeightCm){
        this.source = CompSource.PHOTO;
        this.aiRead = aiRead;
        this.sheetHeightCm = sheetHeightCm;
        this.updatedAt = Instant.now();
    }

    public BodyCompValues values(){
        return new BodyCompValues(measuredAt , deviceModel , weightKg , skeletalMuscleKg , bodyFatKg , bodyFatPct , fatFreeMassKg ,
                bmrKcal == null ? null : bmrKcal.intValue() , visceralFatLevel == null ? null : visceralFatLevel.intValue() , waistCm , waistHipRatio ,
                totalBodyWaterL , proteinKg , mineralKg , bmi , inbodyScore == null ? null : inbodyScore.intValue() , phaseAngleDeg);
    }

    // 서버가 채운 칸 이름들
    public List<String> computedList(){
        return computedFields == null ? List.of() : Arrays.asList(computedFields.split(","));
    }
}
