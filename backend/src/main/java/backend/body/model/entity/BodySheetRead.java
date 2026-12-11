package backend.body.model.entity;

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

// 결과지 읽기 한 번 (body_sheet_reads 테이블, JM-119). AI를 부른 기록이라 하루 분석 상한(500)에 함께 세고, 토큰 수와 걸린 시간을 본다
// 누가 읽었는지와 읽은 값은 남기지 않는다 (회원 번호, 사진, 값 없이 결과와 숫자만). 회원은 서버 로그의 한 줄로만 안다
@Entity
@Table(name = "body_sheet_reads" , indexes = @Index(name = "idx_body_sheet_reads_called_at" , columnList = "called_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BodySheetRead {

    // READ: 결과지를 읽음 / NOT_SHEET: AI가 결과지가 아니라고 답함 / FAILED: 답을 받지 못했거나 읽을 수 없는 답 (이유는 error_reason)
    public enum Result {
        READ,
        NOT_SHEET,
        FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Instant calledAt;

    @Column(length = 60 , nullable = false)
    private String model;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 10 , nullable = false)
    private Result result;

    // FAILED의 이유 (음식 분석과 같은 말: HTTP_429, NETWORK, BAD_RESPONSE 등)
    @Column(length = 30)
    private String errorReason;

    private Integer promptTokens;

    private Integer outputTokens;

    private Integer tookMs;

    // 읽은 칸 수 (지금 측정의 칸 가운데 값이 온 것)와 신체변화의 줄 수
    private Integer fieldsRead;

    private Integer historyRows;

    public BodySheetRead(Instant calledAt , String model , Result result , String errorReason , Integer promptTokens , Integer outputTokens , Integer tookMs ,
            Integer fieldsRead , Integer historyRows){
        this.calledAt = calledAt;
        this.model = model;
        this.result = result;
        this.errorReason = errorReason;
        this.promptTokens = promptTokens;
        this.outputTokens = outputTokens;
        this.tookMs = tookMs;
        this.fieldsRead = fieldsRead;
        this.historyRows = historyRows;
    }
}
