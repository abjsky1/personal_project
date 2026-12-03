package backend.post.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.QueryTimeoutException;

import backend.image.ImageProcessor;
import backend.image.ImageStorage;
import backend.image.TestImages;
import backend.post.model.dto.SmallThumbnailTarget;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.PostRepository;

// 예전 글의 작은 썸네일 채우기(JM-102)를 DB와 저장소 없이 확인한다: 사진 처리만 진짜이고 나머지는 가짜다.
// 어떤 글을 찾는지, 이미 채운 글을 바꾸지 않는지는 실제 DB로 SmallThumbnailQueryTest가 본다
@ExtendWith(OutputCaptureExtension.class)
class SmallThumbnailFillerTest {

    private final PostRepository postRepository = mock(PostRepository.class);
    private final ImageStorage storage = mock(ImageStorage.class);
    private final SmallThumbnailFiller filler = new SmallThumbnailFiller(postRepository , storage , new ImageProcessor(50_000_000 , 150_000_000));

    @BeforeEach
    void setUp(){
        when(storage.load(anyString())).thenReturn(Optional.of(TestImages.jpeg(1280 , 960)));
        when(storage.saveJpeg(any())).thenReturn("small.jpg");
        when(postRepository.fillSmallThumbnail(anyLong() , anyString())).thenReturn(1);
    }

    @Test
    void 큰_사진에서_400_정사각형을_만들어_저장하고_글에_적는다(CapturedOutput output) throws IOException{
        targets(new SmallThumbnailTarget(7L , "main-7.jpg"));

        filler.fill();

        ArgumentCaptor<byte[]> saved = ArgumentCaptor.forClass(byte[].class);
        verify(storage).load("main-7.jpg");
        verify(storage).saveJpeg(saved.capture());
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(saved.getValue()));
        assertThat(image.getWidth()).isEqualTo(400);
        assertThat(image.getHeight()).isEqualTo(400);
        verify(postRepository).fillSmallThumbnail(7L , "small.jpg");
        assertThat(output).contains("Small thumbnail fill: found=1, filled=1, skipped=0");
    }

    @Test
    void 사진이_없거나_읽을_수_없는_글은_건너뛰고_다음_글로_간다(CapturedOutput output){
        targets(new SmallThumbnailTarget(3L , "missing.jpg") , new SmallThumbnailTarget(2L , "broken.jpg") ,
                new SmallThumbnailTarget(1L , "main-1.jpg"));
        when(storage.load("missing.jpg")).thenReturn(Optional.empty());
        when(storage.load("broken.jpg")).thenReturn(Optional.of(new byte[] {1, 2, 3}));

        filler.fill();

        verify(postRepository , never()).fillSmallThumbnail(3L , "small.jpg");
        verify(postRepository , never()).fillSmallThumbnail(2L , "small.jpg");
        verify(postRepository).fillSmallThumbnail(1L , "small.jpg");
        assertThat(output).contains("no photo: postId=3").contains("unreadable photo: postId=2")
                .contains("Small thumbnail fill: found=3, filled=1, skipped=2");
    }

    // 저장소가 안 될 때 글마다 시간 초과를 기다리면 일정 스레드(둘뿐)를 오래 붙잡는다
    @Test
    void 저장소가_안_되면_거기서_멈추고_남은_글은_건드리지_않는다(CapturedOutput output){
        targets(new SmallThumbnailTarget(2L , "main-2.jpg") , new SmallThumbnailTarget(1L , "main-1.jpg"));
        when(storage.load("main-2.jpg")).thenThrow(new IllegalStateException("S3 503 SlowDown"));

        filler.fill();

        verify(storage , never()).load("main-1.jpg");
        assertThat(output).contains("Small thumbnail fill stopped: IllegalStateException")
                .contains("Small thumbnail fill: found=2, filled=0, skipped=0").doesNotContain("ERROR");
    }

    @Test
    void DB가_안_되면_경고만_남긴다(CapturedOutput output){
        when(postRepository.findWithoutSmallThumbnail(PostStatus.ACTIVE)).thenThrow(new QueryTimeoutException("slow"));

        filler.fill();

        assertThat(output).contains("Small thumbnail fill stopped: QueryTimeoutException").doesNotContain("ERROR");
    }

    private void targets(SmallThumbnailTarget... targets){
        when(postRepository.findWithoutSmallThumbnail(PostStatus.ACTIVE)).thenReturn(List.of(targets));
    }
}
