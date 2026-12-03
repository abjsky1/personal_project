package backend.post.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import backend.common.logging.TraceIdFilter;
import backend.image.ImageProcessor;
import backend.image.ImageStorage;
import backend.post.model.dto.SmallThumbnailTarget;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 작은 썸네일(400, JM-102)이 생기기 전의 글에 작은 썸네일을 만들어 채운다.
// 새 글은 올릴 때 함께 만든다(PostService). 그래서 이 채우기는 app이 켜진 뒤 한 번만 돈다: 다 채워지고 나면 찾은 글이 0이라 바로 끝난다.
// 저장해 둔 큰 사진(1280)을 꺼내 400으로 줄이고 새 이름으로 저장한 뒤, 글에 그 이름을 적는다. 600 썸네일은 그대로 둔다.
// 채우는 동안에도 사이트는 그대로다: 아직 비어 있는 글은 600을 보여 준다 (list.jsp, AppPostCard)
//
// - 한 장씩 차례로 한다 (ImageProcessor가 올리는 사진과 동시에 펼치지 않게 막는다)
// - 큰 사진 파일이 없거나 읽을 수 없는 글은 건너뛴다. 그 글은 600을 계속 쓰고, 다음에 app이 켜질 때 다시 해 본다
// - 저장소(S3)나 DB가 안 되면 거기서 멈춘다: 글마다 시간 초과를 기다리지 않고, 남은 글은 다음에 app이 켜질 때 채운다
// - 무중단 배포로 app 둘이 같이 떠 있어도 글에는 먼저 적은 이름만 남는다 (fillSmallThumbnail). 나중 것은 쓰이지 않는 파일로 남을 뿐이다
//
// @ConditionalOnProperty: app.small-thumbnails.fill.enabled가 false면 이 빈을 만들지 않는다 (테스트에서는 꺼서, 시험 데이터를 건드리지 않게)
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.small-thumbnails.fill.enabled" , havingValue = "true" , matchIfMissing = true)
public class SmallThumbnailFiller {

    private final PostRepository postRepository;
    private final ImageStorage imageStorage;
    private final ImageProcessor imageProcessor;

    // @Scheduled에 처음 기다리는 시간(initialDelay)만 적으면 한 번만 부른다 (간격이 없다)
    @Scheduled(initialDelayString = "${app.small-thumbnails.fill.initial-delay}")
    public void fill(){
        // 이 실행의 로그에 같은 번호(traceId)를 붙인다
        MDC.put(TraceIdFilter.TRACE_ID_KEY , "thumb-" + UUID.randomUUID().toString().substring(0 , 8));
        long startedAt = System.currentTimeMillis();
        int found = 0;
        int filled = 0;
        int skipped = 0;
        try{
            List<SmallThumbnailTarget> targets = postRepository.findWithoutSmallThumbnail(PostStatus.ACTIVE);
            found = targets.size();
            for(SmallThumbnailTarget target : targets){
                if(fillOne(target)){
                    filled++;
                }
                else{
                    skipped++;
                }
            }
        }catch(RuntimeException e){
            // 저장소나 DB가 잠깐 안 될 때. 경고만 남긴다 (밖으로 던지면 Spring이 ERROR로 적어 에러 메일이 간다)
            log.warn("Small thumbnail fill stopped: {}" , e.getClass().getSimpleName());
        }finally{
            log.info("Small thumbnail fill: found={}, filled={}, skipped={}, latencyMs={}" , found , filled , skipped ,
                    System.currentTimeMillis() - startedAt);
            MDC.remove(TraceIdFilter.TRACE_ID_KEY);
        }
    }

    // 한 글을 채운다. 채웠으면 true, 큰 사진이 없거나 읽을 수 없거나 그새 채워졌으면 false
    private boolean fillOne(SmallThumbnailTarget target){
        Optional<byte[]> main = imageStorage.load(target.imageKey());
        if(main.isEmpty()){
            log.warn("Small thumbnail skipped, no photo: postId={}" , target.postId());
            return false;
        }
        byte[] small;
        try{
            small = imageProcessor.smallThumbnailOf(main.get());
        }catch(RuntimeException e){
            log.warn("Small thumbnail skipped, unreadable photo: postId={}, reason={}" , target.postId() , e.getClass().getSimpleName());
            return false;
        }
        return postRepository.fillSmallThumbnail(target.postId() , imageStorage.saveJpeg(small)) == 1;
    }
}
