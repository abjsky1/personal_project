package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.config.OneTimeTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.annotation.DirtiesContext;

// 작은 썸네일 채우기(JM-102)가 켜진 지 3분 뒤 한 번만 도는 일정으로 올라가는지 확인한다.
// 다른 테스트에서는 꺼 두므로 여기서만 켠다. 처음 실행은 3분 뒤라서 이 테스트가 끝나기 전에 돌지 않고,
// @DirtiesContext가 컨텍스트를 닫아 일정도 멈춘다 (PendingAnalysisRequeuerScheduleTest와 같은 까닭)
@SpringBootTest(properties = "app.small-thumbnails.fill.enabled=true")
@DirtiesContext
class SmallThumbnailFillerScheduleTest {

    @Autowired
    private ScheduledTaskHolder scheduledTaskHolder;

    @Test
    void 켜면_3분_뒤에_한_번만_도는_일정으로_올라간다(){
        OneTimeTask task = scheduledTaskHolder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .filter(OneTimeTask.class::isInstance)
                .map(OneTimeTask.class::cast)
                .filter(t -> t.getRunnable().toString().equals(SmallThumbnailFiller.class.getName() + ".fill"))
                .findFirst()
                .orElseThrow();

        assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofMinutes(3));
    }
}
