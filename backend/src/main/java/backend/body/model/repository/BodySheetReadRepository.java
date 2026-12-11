package backend.body.model.repository;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;

import backend.body.model.entity.BodySheetRead;

// 결과지 읽기 기록 (JM-119)
public interface BodySheetReadRepository extends JpaRepository<BodySheetRead,Long> {

    // 그 시각부터 AI를 부른 결과지 읽기 수 (하루 분석 상한에 함께 센다, FoodAnalysisService.countToday)
    long countByCalledAtGreaterThanEqual(Instant since);
}
