package backend.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

import javax.imageio.IIOException;
import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.GpsDirectory;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.geometry.Positions;

// ImageProcessor 하나만 떼어서 검사하는 테스트 (단위 테스트 — Spring, DB 없이 빠르게 돈다)
class ImageProcessorTest {

    // 실제 설정과 같은 한도 (5,000만 화소, 펼친 크기 1억 5천만 바이트)
    private final ImageProcessor processor = new ImageProcessor(50_000_000 , 150_000_000);

    // 팔레트 PNG 테스트의 색 {빨강, 초록, 파랑, 투명도} (JM-106)
    private static final int[] CLEAR = {0 , 0 , 0 , 0};
    private static final int[] WHITE = {255 , 255 , 255 , 255};
    private static final int[] RED = {230 , 50 , 40 , 255};
    private static final int[] GREEN = {40 , 180 , 60 , 255};
    private static final int[] BLUE = {30 , 90 , 220 , 255};
    private static final int[] YELLOW = {240 , 200 , 40 , 255};
    private static final int[] GRAY60 = {60 , 60 , 60 , 255};
    private static final int[] GRAY140 = {140 , 140 , 140 , 255};
    private static final int[] GRAY220 = {220 , 220 , 220 , 255};

    @Test
    void 큰_사진은_긴_변을_1280으로_줄이고_썸네일은_600과_400_정사각형으로_만든다() throws IOException{
        ProcessedImage result = processor.process(upload(TestImages.jpeg(2000 , 1000)));

        // 비율(2:1)을 유지한 채 긴 변이 1280
        assertSize(result.main() , 1280 , 640);
        // 썸네일은 가운데를 잘라 정사각형. 작은 썸네일(400)은 휴대폰 피드용 (JM-102)
        assertSize(result.thumbnail() , 600 , 600);
        assertSize(result.smallThumbnail() , 400 , 400);
        assertThat(result.smallThumbnail().length).isLessThan(result.thumbnail().length);
    }

    // 글의 둘째 장부터 (JM-146): 글 화면의 넘겨 보기에만 나와서 썸네일을 만들지 않는다. 큰 사진은 첫 장과 같게 만든다
    @Test
    void 둘째_장부터는_큰_사진만_만들고_썸네일은_만들지_않는다() throws IOException{
        byte[] photo = TestImages.withGps(TestImages.jpeg(2000 , 1000) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");

        ProcessedImage result = processor.processExtra(upload(photo));

        // 큰 사진은 첫 장과 같다: 긴 변 1280, EXIF 없음. 위치와 촬영 시각도 읽는다 (쓸지는 PostService가 정한다)
        assertSize(result.main() , 1280 , 640);
        assertThat(TestImages.containsExif(result.main())).isFalse();
        assertThat(result.metadata().latitude()).isNotNull();
        assertThat(result.thumbnail()).isNull();
        assertThat(result.smallThumbnail()).isNull();
    }

    @Test
    void 작은_사진은_키우지_않는다() throws IOException{
        ProcessedImage result = processor.process(upload(TestImages.jpeg(800 , 600)));

        assertSize(result.main() , 800 , 600);
    }

    @Test
    void EXIF_방향_정보대로_사진을_세운다() throws IOException{
        // 가로 200 × 세로 100으로 저장됐지만 "90도 돌려서 보여 줘"(6)가 붙은 사진 = 실제로는 세로 사진
        byte[] rotated = TestImages.withExifOrientation(TestImages.jpeg(200 , 100) , 6);

        ProcessedImage result = processor.process(upload(rotated));

        // 실제로 돌려서 저장했으므로 세로 사진(100 × 200)이 된다.
        assertSize(result.main() , 100 , 200);
    }

    @Test
    void 긴_변이_2560보다_긴_사진은_펼칠_때_2560으로_줄여서_세운다() throws IOException{
        // 가로 2600 × 세로 1950으로 저장된 세로 사진(방향 6). 원래 크기로 펼치지 않고 읽으면서 줄인다. (JM-94)
        byte[] photo = TestImages.withExifOrientation(TestImages.jpeg(2600 , 1950) , 6);

        BufferedImage upright = processor.readUpright(photo , 2600);

        // 긴 변 2600 → 2560으로 줄인 뒤(2560 × 1920) 세웠으므로 1920 × 2560
        assertThat(upright.getWidth()).isEqualTo(1920);
        assertThat(upright.getHeight()).isEqualTo(2560);
    }

    @Test
    void 긴_변이_2560_이하인_사진은_원래_크기로_펼친다() throws IOException{
        BufferedImage upright = processor.readUpright(TestImages.jpeg(2000 , 1500) , 2000);

        // 작은 사진을 2560까지 키우지 않는다
        assertThat(upright.getWidth()).isEqualTo(2000);
        assertThat(upright.getHeight()).isEqualTo(1500);
    }

    @Test
    void 올린_사진은_헤더에서_읽은_긴_변으로_줄여_읽기를_거친다() throws IOException{
        // process가 줄여 읽기(readUpright)를 건너뛰고 원래 크기로 펼치게 되돌아가면 이 테스트가 실패한다.
        // spy: 진짜 처리기를 그대로 쓰면서, 어떤 메서드가 어떤 값으로 불렸는지 기록해 두는 감시용 사본
        ImageProcessor watched = spy(processor);
        byte[] photo = TestImages.withExifOrientation(TestImages.jpeg(2600 , 1950) , 6);

        watched.process(upload(photo));

        // 짧은 변(1950)이 아니라 긴 변(2600)을 넘겨야 2560보다 긴 사진으로 보고 줄여 읽는다
        verify(watched).readUpright(any() , eq(2600));
    }

    @Test
    void 줄여_읽은_큰_세로_사진도_세워서_1280으로_저장한다() throws IOException{
        byte[] photo = TestImages.withExifOrientation(TestImages.jpeg(2600 , 1950) , 6);

        ProcessedImage result = processor.process(upload(photo));

        // 2560 × 1920으로 읽고 세운 그림(1920 × 2560)을 긴 변 1280으로 줄인다
        assertSize(result.main() , 960 , 1280);
        assertSize(result.thumbnail() , 600 , 600);
        assertThat(TestImages.containsExif(result.main())).isFalse();
    }

    @Test
    void 저장할_사진에는_EXIF가_남지_않는다(){
        byte[] withExif = TestImages.withExifOrientation(TestImages.jpeg(200 , 100) , 6);
        // 처리 전에는 EXIF가 들어 있다 (테스트용 사진이 제대로 만들어졌는지 먼저 확인)
        assertThat(TestImages.containsExif(withExif)).isTrue();

        ProcessedImage result = processor.process(upload(withExif));

        // 큰 사진과 썸네일 모두 EXIF가 없어야 한다 → 위치 정보 등이 공개되지 않는다.
        assertThat(TestImages.containsExif(result.main())).isFalse();
        assertThat(TestImages.containsExif(result.thumbnail())).isFalse();
        assertThat(TestImages.containsExif(result.smallThumbnail())).isFalse();
    }

    @Test
    void 원본의_EXIF에서_GPS_위치와_촬영_시각을_읽는다(){
        // 서울시청 근처 좌표, 한국 시간 2026-10-29 12:30에 찍은 사진
        byte[] photo = TestImages.withGps(TestImages.jpeg(200 , 100) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");

        PhotoMetadata metadata = processor.process(upload(photo)).metadata();

        // isCloseTo: 도, 분, 초로 바꿨다가 되돌리는 과정의 아주 작은 오차는 허용한다.
        assertThat(metadata.latitude()).isCloseTo(37.566535 , within(0.000001));
        assertThat(metadata.longitude()).isCloseTo(126.977969 , within(0.000001));
        // 한국 시간 12:30 = 세계 표준시(UTC) 03:30
        assertThat(metadata.takenAt()).isEqualTo(Instant.parse("2026-10-29T03:30:00Z"));
    }

    @Test
    void GPS가_있던_사진도_저장할_파일에는_위치가_남지_않는다(){
        byte[] photo = TestImages.withGps(TestImages.jpeg(200 , 100) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");
        assertThat(TestImages.containsExif(photo)).isTrue();

        ProcessedImage result = processor.process(upload(photo));

        // 위치는 metadata로 따로 꺼내 두었고, 공개되는 파일 두 개에는 EXIF가 없다.
        assertThat(result.metadata().hasLocation()).isTrue();
        assertThat(TestImages.containsExif(result.main())).isFalse();
        assertThat(TestImages.containsExif(result.thumbnail())).isFalse();
        assertThat(TestImages.containsExif(result.smallThumbnail())).isFalse();
    }

    @Test
    void EXIF가_없는_사진은_위치와_촬영_시각이_비어_있다(){
        PhotoMetadata metadata = processor.process(upload(TestImages.jpeg(200 , 100))).metadata();

        assertThat(metadata.hasLocation()).isFalse();
        assertThat(metadata.takenAt()).isNull();
    }

    @Test
    void 촬영_시각이_1988년_전이거나_지금_더하기_1일_뒤면_시각만_버리고_위치는_남긴다(){
        // 1988-01-01 00:00(한국 시간) 바로 전, 지금 더하기 2일, 연도가 다섯 자리 (JM-112)
        for(String dateTime : List.of("1987:12:31 23:59:59" , exifTime(Instant.now().plus(Duration.ofDays(2))) ,
                "99999:01:01 00:00:00")){
            byte[] photo = TestImages.withGps(TestImages.jpeg(200 , 100) , 37.566535 , 126.977969 , dateTime);

            PhotoMetadata metadata = processor.process(upload(photo)).metadata();

            assertThat(metadata.takenAt()).as(dateTime).isNull();
            assertThat(metadata.hasLocation()).as(dateTime).isTrue();
        }
    }

    @Test
    void 촬영_시각이_1988년_1월_1일부터_지금_더하기_1일_사이면_그대로_읽는다(){
        // 받는 범위의 처음: 한국 시간 1988-01-01 00:00 = 세계 표준시 1987-12-31 15:00
        byte[] first = TestImages.withGps(TestImages.jpeg(200 , 100) , 37.566535 , 126.977969 , "1988:01:01 00:00:00");
        assertThat(processor.process(upload(first)).metadata().takenAt()).isEqualTo(Instant.parse("1987-12-31T15:00:00Z"));

        // 지금 더하기 12시간 (시계가 빠른 카메라로 찍은 사진)
        Instant ahead = Instant.now().plus(Duration.ofHours(12)).truncatedTo(ChronoUnit.SECONDS);
        byte[] photo = TestImages.withGps(TestImages.jpeg(200 , 100) , 37.566535 , 126.977969 , exifTime(ahead));
        assertThat(processor.process(upload(photo)).metadata().takenAt()).isEqualTo(ahead);
    }

    @Test
    void 투명한_PNG는_흰_배경의_JPEG로_바꾼다() throws IOException{
        ProcessedImage result = processor.process(upload(TestImages.transparentPng(100 , 100)));

        BufferedImage image = read(result.main());
        // JPEG 파일은 FF D8로 시작한다.
        assertThat(result.main()[0] & 0xFF).isEqualTo(0xFF);
        assertThat(result.main()[1] & 0xFF).isEqualTo(0xD8);
        // 투명했던 곳이 검은색이 아니라 흰색(에 가까운 색)이어야 한다. (JPEG 압축 때문에 정확히 255가 아닐 수 있다)
        int rgb = image.getRGB(50 , 50);
        assertThat((rgb >> 16) & 0xFF).isGreaterThan(240);
    }

    @Test
    void 긴_변이_2560보다_긴_투명한_PNG도_흰_배경으로_줄여_저장한다() throws IOException{
        // 줄여 읽는 길(size)에서도 투명한 부분이 검게 바뀌지 않는지 본다
        ProcessedImage result = processor.process(upload(TestImages.transparentPng(2600 , 1300)));

        BufferedImage image = read(result.main());
        assertThat(image.getWidth()).isEqualTo(1280);
        assertThat(image.getHeight()).isEqualTo(640);
        int rgb = image.getRGB(640 , 320);
        assertThat((rgb >> 16) & 0xFF).isGreaterThan(240);
    }

    @Test
    void 팔레트_PNG는_원래_색으로_저장하고_투명한_곳은_흰색으로_채운다() throws IOException{
        // JM-106: 예전에는 투명한 곳이 검정(0,0,0)이 되고, 빨강 230,50,40이 217,41,28 같은 점무늬로 바뀌었다
        byte[] png = TestImages.stripedPalettePng(8 , 400 , 100 , new int[][] {CLEAR , RED , GREEN , BLUE});

        BufferedImage image = read(processor.process(upload(png)).main());

        assertStripes(image , WHITE , RED , GREEN , BLUE);
    }

    @Test
    void 반투명한_팔레트_색은_흰_바탕과_섞어_저장한다() throws IOException{
        // 투명도 128인 빨강 → 흰 바탕과 반씩 섞인 242,152,147 (예전에는 100 안팎,18,12로 검은 바탕과 섞였다. 점무늬라 자리마다 조금 다르다)
        byte[] png = TestImages.stripedPalettePng(8 , 400 , 100 , new int[][] {{230 , 50 , 40 , 128} , RED , GREEN , BLUE});

        BufferedImage image = read(processor.process(upload(png)).main());

        assertStripes(image , new int[] {242 , 152 , 147 , 255} , RED , GREEN , BLUE);
    }

    @Test
    void 비트_수가_적은_팔레트_PNG도_흑백이_되지_않고_원래_색으로_저장한다() throws IOException{
        // JM-106: 1, 2, 4비트 팔레트는 예전에 검정과 흰색 두 색으로만 저장되었다
        for(int bits : new int[] {2 , 4}){
            byte[] png = TestImages.stripedPalettePng(bits , 400 , 100 , new int[][] {YELLOW , RED , GREEN , BLUE});
            assertStripes(read(processor.process(upload(png)).main()) , YELLOW , RED , GREEN , BLUE);
        }
        byte[] onebit = TestImages.stripedPalettePng(1 , 400 , 100 , new int[][] {RED , BLUE});
        assertStripes(read(processor.process(upload(onebit)).main()) , RED , BLUE , RED , BLUE);
    }

    @Test
    void 긴_변이_2560보다_긴_팔레트_PNG도_줄여_읽으며_색과_흰_배경을_지킨다() throws IOException{
        // 줄여 읽는 길(size)에서도 팔레트를 ARGB로 그리는지 본다
        byte[] png = TestImages.stripedPalettePng(8 , 2600 , 650 , new int[][] {CLEAR , RED , GREEN , BLUE});

        BufferedImage image = read(processor.process(upload(png)).main());

        assertThat(image.getWidth()).isEqualTo(1280);
        assertStripes(image , WHITE , RED , GREEN , BLUE);
    }

    @Test
    void 회색_투명_PNG는_밝게_바꾸지_않고_원래_회색으로_저장한다() throws IOException{
        // JM-106: 자바가 이 형식의 회색을 선형 값으로 보고 밝게 고쳐서, 예전에는 회색 60이 133으로 저장되었다
        byte[] png = TestImages.stripedGrayPng(400 , 100 , new int[][] {{0 , 0} , {60 , 255} , {140 , 255} , {220 , 255}});

        BufferedImage image = read(processor.process(upload(png)).main());

        assertStripes(image , WHITE , GRAY60 , GRAY140 , GRAY220);
    }

    @Test
    void 투명색_조각이_있는_회색_PNG도_원래_회색으로_저장하고_투명색은_흰색으로_채운다() throws IOException{
        byte[] gray = TestImages.stripedGrayPng(400 , 100 , new int[][] {{30} , {60} , {140} , {220}});
        // 회색 30인 화소를 투명으로 본다 (tRNS 내용: 회색 값 2바이트). 자바는 이 PNG도 회색 + 투명도로 펼친다
        byte[] png = TestImages.withChunk(gray , "tRNS" , new byte[] {0 , 30});

        BufferedImage image = read(processor.process(upload(png)).main());

        assertStripes(image , WHITE , GRAY60 , GRAY140 , GRAY220);
    }

    @Test
    void 투명도가_없는_회색_PNG는_전과_같이_저장한다() throws IOException{
        // 8비트 회색(TYPE_BYTE_GRAY)은 자바가 값을 그대로 옮겨서 예전에도 맞았다. 직접 펼치는 길로 가지 않는다
        byte[] png = TestImages.stripedGrayPng(400 , 100 , new int[][] {{30} , {60} , {140} , {220}});

        BufferedImage image = read(processor.process(upload(png)).main());

        assertStripes(image , new int[] {30 , 30 , 30 , 255} , GRAY60 , GRAY140 , GRAY220);
    }

    @Test
    void 비트_수가_적은_회색_PNG도_흑백이_되지_않고_원래_회색으로_저장한다() throws IOException{
        // 투명색이 없는 2, 4비트 회색 PNG는 자바가 회색 팔레트(TYPE_BYTE_BINARY)로 펼친다 (PR 전 검토가 찾음)
        // 머리의 색 형식만 보던 고침에서는 팔레트 PNG로 보지 않아, 예전처럼 검정과 흰색만 남았다
        byte[] gray4 = TestImages.stripedLowBitGrayPng(4 , 400 , 100 , new int[] {2 , 4 , 8 , 12});
        byte[] gray2 = TestImages.stripedLowBitGrayPng(2 , 400 , 100 , new int[] {0 , 1 , 2 , 3});
        // 파일이 정말 회색 PNG(색 형식 0)이고 비트 수가 4와 2인지 먼저 본다 (번호 24가 비트 수, 25가 색 형식)
        assertThat(new int[] {gray4[24] , gray4[25]}).containsExactly(4 , 0);
        assertThat(new int[] {gray2[24] , gray2[25]}).containsExactly(2 , 0);

        // 4비트 회색 한 단계 = 17 (255 ÷ 15), 2비트 한 단계 = 85 (255 ÷ 3)
        assertStripes(read(processor.process(upload(gray4)).main()) ,
                new int[] {34 , 34 , 34} , new int[] {68 , 68 , 68} , new int[] {136 , 136 , 136} , new int[] {204 , 204 , 204});
        assertStripes(read(processor.process(upload(gray2)).main()) ,
                new int[] {0 , 0 , 0} , new int[] {85 , 85 , 85} , new int[] {170 , 170 , 170} , new int[] {255 , 255 , 255});
    }

    @Test
    void 처리한_숫자에_원본_크기와_돌리기_전_가로_세로와_방향을_남긴다() throws IOException{
        // 올리기 로그(JM-98)에 쓰는 숫자. 방향 6인 JPEG는 돌려서 저장하지만, 가로 세로는 파일에 적힌 그대로(200 x 100) 남긴다
        byte[] photo = TestImages.withExifOrientation(TestImages.jpeg(200 , 100) , 6);

        ProcessedImage result = processor.process(upload(photo));

        ImageStats stats = result.stats();
        assertThat(stats.format()).isEqualTo("JPEG");
        assertThat(stats.originalBytes()).isEqualTo(photo.length);
        assertThat(stats.width()).isEqualTo(200);
        assertThat(stats.height()).isEqualTo(100);
        assertThat(stats.orientation()).isEqualTo(6);
        assertThat(stats.readMs()).isNotNegative();
        assertThat(stats.resizeMs()).isNotNegative();
        assertThat(result.savedBytes()).isEqualTo(result.main().length + result.thumbnail().length + result.smallThumbnail().length);
    }

    @Test
    void 방향이_1에서_8_밖이면_0으로_남기고_켜진_뒤_몇째_사진인지_센다() throws IOException{
        // 방향은 1 ~ 8뿐이다. 이상한 값은 로그 분석을 깨지 않게 0(없음)으로 남긴다 (PR 전 검토)
        // sinceStart: 서버가 켜진 뒤 몇째로 처리한 사진인지. 배포 뒤 첫 장(자바가 코드를 처음 읽어 느리다)을 로그 분석에서 가르는 데 쓴다
        ImageProcessor fresh = new ImageProcessor(50_000_000 , 150_000_000);
        byte[] odd = TestImages.withExifOrientation(TestImages.jpeg(200 , 100) , 9);

        ImageStats first = fresh.process(upload(odd)).stats();
        ImageStats second = fresh.processExtra(upload(TestImages.jpeg(200 , 100))).stats();

        assertThat(first.orientation()).isZero();
        assertThat(first.sinceStart()).isEqualTo(1);
        assertThat(second.sinceStart()).isEqualTo(2);
    }

    @Test
    void 방향이_없는_PNG와_둘째_장도_처리한_숫자를_남긴다() throws IOException{
        // 둘째 장(processExtra)은 큰 사진만 만들어 저장하는 바이트도 큰 사진 하나다
        byte[] png = TestImages.rgbPng(300 , 120);

        ProcessedImage result = processor.processExtra(upload(png));

        assertThat(result.stats().format()).isEqualTo("PNG");
        assertThat(result.stats().originalBytes()).isEqualTo(png.length);
        assertThat(result.stats().width()).isEqualTo(300);
        assertThat(result.stats().height()).isEqualTo(120);
        assertThat(result.stats().orientation()).isZero();
        assertThat(result.savedBytes()).isEqualTo(result.main().length);
    }

    @Test
    void 사진이_아닌_파일은_INVALID_IMAGE로_거절한다(){
        // 형식은 image/jpeg라고 알려 왔지만 내용은 사진이 아니다 (확장자만 바꾼 파일 같은 경우)
        MockMultipartFile fake = new MockMultipartFile("image" , "fake.jpg" , "image/jpeg" , "not an image".getBytes());

        assertThatThrownBy(() -> processor.process(fake))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE);
    }

    @Test
    void 화소_수가_한도를_넘으면_IMAGE_TOO_LARGE로_거절한다(){
        // 한도를 1만 화소로 낮춘 처리기로, 2만 화소(200 × 100) 사진을 올린다.
        ImageProcessor strict = new ImageProcessor(10_000 , 150_000_000);

        assertThatThrownBy(() -> strict.process(upload(TestImages.jpeg(200 , 100))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.IMAGE_TOO_LARGE);
    }

    // ---- 펼친 크기 검사 (JM-105) ----

    @Test
    void 화소는_한도_안이어도_펼치면_너무_큰_PNG는_펼치지_않고_거절한다() throws IOException{
        // 7071 × 7071 = 4,999만 화소라 화소 한도는 지나가지만, 투명 PNG는 화소당 4바이트라 펼치면 약 2억 바이트다.
        // 머리만 있고 그림 데이터가 없는 파일이라, 펼치려 했다면 INVALID_IMAGE가 났을 것이다.
        ImageProcessor watched = spy(processor);
        byte[] png = TestImages.pngHeaderOnly(7071 , 7071 , 8 , 6);

        assertThatThrownBy(() -> watched.process(upload(png)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.IMAGE_DECODED_TOO_LARGE);
        // 펼치기(readUpright)는 부르지도 않았다
        verify(watched , never()).readUpright(any() , anyInt());
    }

    @Test
    void 화소_수가_같아도_JPEG는_화소당_3바이트_투명_PNG는_4바이트로_센다() throws IOException{
        // 200 × 200 = 4만 화소. 펼친 크기가 JPEG는 12만 바이트, 투명 PNG는 16만 바이트 → 한도를 15만 바이트로 낮춰 둘을 가른다
        ImageProcessor strict = new ImageProcessor(50_000_000 , 150_000);

        assertSize(strict.process(upload(TestImages.jpeg(200 , 200))).main() , 200 , 200);
        assertThatThrownBy(() -> strict.process(upload(TestImages.transparentPng(200 , 200))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.IMAGE_DECODED_TOO_LARGE);
    }

    @Test
    void 투명색이_있는_RGB_PNG는_자바가_펼치는_대로_화소당_4바이트로_센다() throws IOException{
        // 100 × 100 = 1만 화소. 투명색(tRNS)이 없으면 3바이트(3만 바이트), 있으면 4바이트(4만 바이트)로 펼쳐진다 → 한도 3만 5천 바이트
        // 펼치는 형식이 아니라 파일의 원래 형식(getRawImageType, RGB 3바이트)으로 세면 이 테스트가 실패한다
        ImageProcessor strict = new ImageProcessor(50_000_000 , 35_000);
        byte[] rgb = TestImages.rgbPng(100 , 100);

        assertSize(strict.process(upload(rgb)).main() , 100 , 100);
        assertThatThrownBy(() -> strict.process(upload(TestImages.withTransparentColor(rgb))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.IMAGE_DECODED_TOO_LARGE);
    }

    @Test
    void 자바_그리기가_바로_줄이지_못하는_형식은_복사본_몫_8바이트를_더_센다() throws IOException{
        // 100 × 100 = 1만 화소, 한도 5만 바이트
        ImageProcessor strict = new ImageProcessor(50_000_000 , 50_000);

        // 바로 줄이는 형식: 투명 PNG 4바이트(4만), 8비트 팔레트 PNG 1바이트(1만) → 받는다
        assertSize(strict.process(upload(TestImages.transparentPng(100 , 100))).main() , 100 , 100);
        assertSize(strict.process(upload(TestImages.palettePng(100 , 100))).main() , 100 , 100);
        // 바로 줄이지 못하는 형식: 16비트 투명 PNG 8 + 8(16만), 회색+투명 PNG 2 + 8(10만), 1비트 팔레트 PNG 1 + 8(9만) → 거절
        for(byte[] png : new byte[][] {TestImages.transparentPng16(100 , 100), TestImages.grayAlphaPng(100 , 100),
                TestImages.onebitPalettePng(100 , 100)}){
            assertThatThrownBy(() -> strict.process(upload(png)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.IMAGE_DECODED_TOO_LARGE);
        }
    }

    @Test
    void 한_변이_65535보다_긴_사진은_펼치지_않고_거절한다(){
        // 65,536 × 1 = 화소 6만 남짓이라 화소와 펼친 크기는 한도 안이지만, 한 줄이 너무 길다
        assertThatThrownBy(() -> processor.process(upload(TestImages.pngHeaderOnly(65_536 , 1 , 8 , 6))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.IMAGE_DECODED_TOO_LARGE);
        // 65,535까지는 한 변 검사를 지나간다 (그림 데이터가 없는 파일이라 펼치는 단계에서 INVALID_IMAGE)
        assertThatThrownBy(() -> processor.process(upload(TestImages.pngHeaderOnly(65_535 , 1 , 8 , 6))))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE);
    }

    @Test
    void 깨진_PNG는_색_형식과_상관없이_INVALID_IMAGE로_거절한다(){
        // 머리만 있고 그림 데이터가 없는 PNG. 회색(0), RGB(2), 팔레트(3)는 형식을 정하려고 뒤의 조각까지 읽다가
        // IOException이 아닌 예외(IndexOutOfBoundsException)가 난다. 그대로 새면 에러 화면(500)이 된다
        for(int colorType : new int[] {0, 2, 3, 4, 6}){
            byte[] png = TestImages.pngHeaderOnly(100 , 100 , 8 , colorType);

            assertThatThrownBy(() -> processor.process(upload(png)))
                    .as("색 형식 %d" , colorType)
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(ErrorCode.INVALID_IMAGE);
        }
    }

    @Test
    void PNG를_펼치다_메모리가_모자라면_읽을_수_없는_사진으로_바꾸지_않고_그대로_던진다() throws IOException{
        // 자바의 PNG 읽기는 펼치다 메모리가 모자라면 OutOfMemoryError를 IIOException으로 감싸서 던진다 (JM-105에서 찾음).
        // 진짜로 메모리를 다 쓰게 하는 대신, 펼치기(readUpright)가 그 예외를 던지게 바꿔 둔다.
        ImageProcessor watched = spy(processor);
        doThrow(new IIOException("Caught exception during read: " , new OutOfMemoryError("Java heap space")))
                .when(watched).readUpright(any() , anyInt());

        // 400(INVALID_IMAGE)이 아니라, JPEG에서 메모리가 모자랄 때처럼 OutOfMemoryError 그대로 나간다
        assertThatThrownBy(() -> watched.process(upload(TestImages.transparentPng(100 , 100))))
                .isInstanceOf(OutOfMemoryError.class);
    }

    // ---- PNG의 쓰지 않는 조각 (JM-108) ----

    @Test
    void PNG의_촬영_정보_조각에서_GPS_위치와_촬영_시각을_읽고_저장할_파일에는_남기지_않는다() throws Exception{
        // 쓰지 않는 조각(tEXt)도 함께 넣어, 조각을 버리고 새 배열을 만드는 길로 처리되게 한다
        byte[] withGps = TestImages.withPngGps(TestImages.rgbPng(200 , 100) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");
        byte[] photo = TestImages.withChunk(withGps , "tEXt" , "Software\0editor".getBytes(StandardCharsets.ISO_8859_1));
        // 처리 전에는 GPS가 들어 있다 (시험용 사진이 제대로 만들어졌는지 먼저 확인)
        assertThat(hasGps(photo)).isTrue();

        ProcessedImage result = processor.process(upload(photo));

        assertThat(result.metadata().latitude()).isCloseTo(37.566535 , within(0.000001));
        assertThat(result.metadata().longitude()).isCloseTo(126.977969 , within(0.000001));
        assertThat(result.metadata().takenAt()).isEqualTo(Instant.parse("2026-10-29T03:30:00Z"));
        // 공개되는 파일 두 개에는 GPS가 없다
        assertThat(hasGps(result.main())).isFalse();
        assertThat(hasGps(result.thumbnail())).isFalse();
        assertThat(hasGps(result.smallThumbnail())).isFalse();
    }

    @Test
    void 처리는_쓰지_않는_조각을_버린_파일로_한다() throws IOException{
        // 펼치기(readUpright)가 받은 파일이 조각을 넣기 전의 PNG와 같아야 한다 → 버린 조각은 자바의 PNG 읽기에 닿지 않는다
        ImageProcessor watched = spy(processor);
        byte[] png = TestImages.rgbPng(100 , 100);

        watched.process(upload(TestImages.withChunk(png , "iTXt" , new byte[] {1, 2, 3})));

        // eq: 배열은 같은 배열인지가 아니라 내용이 같은지로 비교한다
        verify(watched).readUpright(eq(png) , anyInt());
    }

    @Test
    void 글자_조각이_깨져_있어도_읽기_전에_버리므로_사진을_받는다() throws IOException{
        // 압축 내용이 깨진 글자 조각(zTXt). 고치기 전에는 자바의 PNG 읽기가 이 조각을 읽다 실패해 "읽을 수 없는 사진"(400)이었다
        // RGB PNG라 자바가 머리 검사(3)에서부터 조각들을 읽는다 → 조각을 버리는 일이 머리 검사보다 늦어지면 이 시험이 실패한다
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        text.writeBytes("Comment".getBytes(StandardCharsets.ISO_8859_1));
        text.write(0); // 이름 끝
        text.write(0); // 압축 방식 0 (deflate)
        text.writeBytes(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}); // zlib 형식이 아닌 내용
        byte[] photo = TestImages.withChunk(TestImages.rgbPng(100 , 100) , "zTXt" , text.toByteArray());

        assertSize(processor.process(upload(photo)).main() , 100 , 100);
    }

    @Test
    void 종류_이름이_규칙에_맞지_않는_조각이_있어도_PNG의_위치와_촬영_시각을_읽는다(){
        // 종류에 숫자가 든 조각("ab1c"). 자바는 모르는 조각으로 보고 넘어가서 사진은 올라갔지만,
        // 고치기 전에는 metadata-extractor가 이 조각에서 멈춰 위치와 촬영 시각을 하나도 읽지 못했다
        // → 조각을 버리는 일이 위치 읽기(4)보다 늦어지면 이 시험이 실패한다
        byte[] withGps = TestImages.withPngGps(TestImages.rgbPng(200 , 100) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");
        byte[] photo = TestImages.withChunk(withGps , "ab1c" , new byte[] {1, 2, 3});

        PhotoMetadata metadata = processor.process(upload(photo)).metadata();

        assertThat(metadata.hasLocation()).isTrue();
        assertThat(metadata.takenAt()).isEqualTo(Instant.parse("2026-10-29T03:30:00Z"));
    }

    @Test
    void IEND의_CRC가_빠진_PNG도_받는다() throws IOException{
        // 끝 표시(IEND)의 CRC 4바이트가 없는 PNG. 자바는 이런 사진도 받아서, 고치기 전에도 올라가던 사진이다
        byte[] png = TestImages.rgbPng(100 , 100);

        assertSize(processor.process(upload(Arrays.copyOf(png , png.length - 4))).main() , 100 , 100);
    }

    @Test
    void 조각의_길이가_파일_끝을_넘는_PNG는_INVALID_IMAGE로_거절한다(){
        // 길이를 1,000,000으로 적었지만 뒤에 그만큼의 바이트가 없는 조각
        byte[] broken = TestImages.insertAfterHeader(TestImages.rgbPng(100 , 100) ,
                ByteBuffer.allocate(8).putInt(1_000_000).put("tEXt".getBytes(StandardCharsets.US_ASCII)).array());

        assertThatThrownBy(() -> processor.process(upload(broken)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_IMAGE);
    }

    // ---- EXIF는 위치와 시각 칸만 읽기 (JM-111) ----

    @Test
    void XMP_조각이_있어도_위치와_시각은_EXIF에서_읽는다(){
        // 이 앱은 XMP를 쓰지 않는다. XMP 안의 위치(다른 값)는 보지 않고 EXIF의 위치를 쓴다
        String xmp = "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">"
                + "<rdf:Description rdf:about=\"\" xmlns:exif=\"http://ns.adobe.com/exif/1.0/\""
                + " exif:GPSLatitude=\"10,0.0N\" exif:GPSLongitude=\"20,0.0E\"/></rdf:RDF></x:xmpmeta>";
        byte[] photo = TestImages.withGps(TestImages.jpeg(200 , 100) , 37.566535 , 126.977969 , "2026:10:29 12:30:00");
        photo = TestImages.withSegment(photo , 0xE1 , ("http://ns.adobe.com/xap/1.0/\0" + xmp).getBytes(StandardCharsets.UTF_8));

        PhotoMetadata metadata = processor.process(upload(photo)).metadata();

        assertThat(metadata.latitude()).isCloseTo(37.566535 , within(0.000001));
        assertThat(metadata.takenAt()).isEqualTo(Instant.parse("2026-10-29T03:30:00Z"));
    }

    @Test
    void 하위_목록_칸이_아주_많은_EXIF도_사진은_올라가고_정보는_비어_있다() throws IOException{
        // IFD0에 0x014A(하위 목록 자리) 칸 300개, 칸마다 값 32개가 모두 IFD0을 가리킨다. 이 앱은 이 목록들을 읽지 않는다
        int entries = 300, values = 32;
        int list = 8 + 2 + 12 * entries + 4;
        ByteBuffer tiff = ByteBuffer.allocate(list + 4 * values);
        tiff.put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8);
        tiff.putShort((short) entries);
        for(int i = 0; i < entries; i++){
            tiff.putShort((short) 0x014A).putShort((short) 4).putInt(values).putInt(list);
        }
        tiff.putInt(0);
        for(int i = 0; i < values; i++){
            tiff.putInt(8);
        }

        ProcessedImage result = processor.process(upload(TestImages.withExifTiff(TestImages.jpeg(200 , 100) , tiff.array())));

        assertSize(result.main() , 200 , 100);
        assertThat(result.metadata()).isEqualTo(PhotoMetadata.EMPTY);
    }

    // ---- 아주 넓은 사진을 줄여 읽는 목표 (JM-105) ----

    @Test
    void 긴_변이_10240보다_짧으면_목표는_2560이고_그_이상이면_긴_변을_2의_거듭제곱으로_나눈_값이다(){
        // 휴대폰 사진(긴 변 4032 ~ 8160)은 지금처럼 2560
        assertThat(ImageProcessor.readTarget(4032)).isEqualTo(2560);
        assertThat(ImageProcessor.readTarget(8160)).isEqualTo(2560);
        assertThat(ImageProcessor.readTarget(10239)).isEqualTo(2560);
        // 10240 이상 20480 미만은 4로 나눠 올린다: 10240 → 2560, 10241 → 2561 (2560.25), 12000 → 3000, 20479 → 5120
        assertThat(ImageProcessor.readTarget(10240)).isEqualTo(2560);
        assertThat(ImageProcessor.readTarget(10241)).isEqualTo(2561);
        assertThat(ImageProcessor.readTarget(12000)).isEqualTo(3000);
        assertThat(ImageProcessor.readTarget(20479)).isEqualTo(5120);
        // 그보다 길면 8, 16으로 나눈다: 20481 → 2561 (2560.125), 50000 → 3125
        assertThat(ImageProcessor.readTarget(20481)).isEqualTo(2561);
        assertThat(ImageProcessor.readTarget(50000)).isEqualTo(3125);
    }

    @Test
    void 긴_변이_10240_이상인_넓은_사진은_맞춘_목표로_줄여_읽는다() throws IOException{
        // 긴 변 10241 → 목표 2561. 2560으로 읽으면 Thumbnailator가 원본만 한 임시 그림을 한 장 더 만든다
        BufferedImage upright = processor.readUpright(TestImages.jpeg(10241 , 100) , 10241);

        assertThat(upright.getWidth()).isEqualTo(2561);
    }

    @Test
    void 아주_가는_사진도_썸네일을_600_정사각형으로_만든다() throws IOException{
        // 긴 변이 짧은 변의 3000배. 펼치면 1 × 2560, 2560 × 1이 된다
        // 전에는 썸네일을 만들다 600 × 1,536,000 그림을 만들려 해서 NegativeArraySizeException(500)이 났다 (JM-109)
        ProcessedImage tall = processor.process(upload(TestImages.rgbPng(1 , 3000)));
        ProcessedImage wide = processor.process(upload(TestImages.jpeg(3000 , 1)));

        assertSize(tall.thumbnail() , 600 , 600);
        assertSize(wide.thumbnail() , 600 , 600);
        assertSize(tall.smallThumbnail() , 400 , 400);
        assertSize(wide.smallThumbnail() , 400 , 400);
        // 본 사진은 비율을 지킨 채 긴 변 1280이고, 짧은 변은 1이다
        assertSize(tall.main() , 1 , 1280);
        assertSize(wide.main() , 1280 , 1);
    }

    @Test
    void 긴_변이_짧은_변의_20배를_넘으면_가운데_정사각형을_먼저_잘라_썸네일을_만든다() throws IOException{
        // 2100 × 100과 100 × 2100 (21배): 가운데 정사각형 100 × 100만 파랑이고 나머지는 빨강
        for(byte[] png : List.of(centerSquareBluePng(2100 , 100) , centerSquareBluePng(100 , 2100))){
            BufferedImage thumbnail = read(processor.process(upload(png)).thumbnail());

            // 가운데 정사각형만 키운 것이라 한가운데와 네 귀퉁이가 모두 파랑이다 (JPEG라 값이 조금 흔들린다)
            // 전처럼 그림 전체를 키운 뒤 잘라 내면 귀퉁이에 옆의 빨강이 섞여, 빨강이 80을 넘는다
            for(int[] point : new int[][] {{300, 300}, {0, 0}, {599, 0}, {0, 599}, {599, 599}}){
                int rgb = thumbnail.getRGB(point[0] , point[1]);
                assertThat((rgb >> 16) & 0xFF).as("빨강 %s" , Arrays.toString(point)).isLessThan(30);
                assertThat(rgb & 0xFF).as("파랑 %s" , Arrays.toString(point)).isGreaterThan(225);
            }
        }
    }

    @Test
    void 긴_변이_짧은_변의_20배까지는_썸네일을_전과_같은_방법으로_만든다() throws IOException{
        // 2000 × 100 (20배): 그림 전체를 600 × 12,000으로 키운 뒤 가운데 600 × 600을 잘라 낸다 (JM-109 전과 같은 방법)
        // 보통 사진의 썸네일이 바이트까지 그대로인지 본다. 가운데를 먼저 잘라 내면 파랑과 빨강의 경계가 달라져 바이트가 다르다
        byte[] png = centerSquareBluePng(2000 , 100);
        ProcessedImage result = processor.process(upload(png));

        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        // 0.85 = ImageProcessor의 JPEG_QUALITY
        Thumbnails.of(processor.readUpright(png , 2000)).size(600 , 600).crop(Positions.CENTER)
                .outputFormat("jpg").outputQuality(0.85).toOutputStream(expected);
        assertThat(result.thumbnail()).isEqualTo(expected.toByteArray());
    }

    // 작은 썸네일(400)이 생기기 전의 글은 저장해 둔 큰 사진에서 만든다 (JM-102, SmallThumbnailFiller)
    @Test
    void 저장한_큰_사진에서_400_정사각형의_작은_썸네일을_만든다() throws IOException{
        ProcessedImage saved = processor.process(upload(TestImages.jpeg(2000 , 1000)));
        ProcessedImage thin = processor.process(upload(TestImages.jpeg(3000 , 1)));

        assertSize(processor.smallThumbnailOf(saved.main()) , 400 , 400);
        // 아주 가는 사진(1280 × 1)도 600 썸네일과 같은 방법으로 만든다
        assertSize(processor.smallThumbnailOf(thin.main()) , 400 , 400);
    }

    @Test
    void 사진으로_읽을_수_없는_파일에서는_작은_썸네일을_만들지_못한다(){
        assertThatThrownBy(() -> processor.smallThumbnailOf(new byte[] {1, 2, 3})).isInstanceOf(UncheckedIOException.class);
    }

    private MockMultipartFile upload(byte[] data){
        return new MockMultipartFile("image" , "photo.jpg" , "image/jpeg" , data);
    }

    // EXIF 규칙대로 쓴 촬영 시각 글자 (한국 시간, 예: "2026:10:29 12:30:00")
    private static String exifTime(Instant instant){
        return DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss").withZone(ZoneId.of("Asia/Seoul")).format(instant);
    }

    private BufferedImage read(byte[] data) throws IOException{
        return ImageIO.read(new ByteArrayInputStream(data));
    }

    // 가운데 정사각형(짧은 변 × 짧은 변)만 파랑이고 나머지는 빨강인 사진. PNG라 색이 그대로 남는다
    private static byte[] centerSquareBluePng(int width , int height) throws IOException{
        int side = Math.min(width , height);
        BufferedImage image = new BufferedImage(width , height , BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0 , 0 , width , height);
        graphics.setColor(Color.BLUE);
        graphics.fillRect((width - side) / 2 , (height - side) / 2 , side , side);
        graphics.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image , "png" , out);
        return out.toByteArray();
    }

    // 세로 띠 넷의 가운데 20 x 20 칸이 모두 기대한 색인지 본다 (JM-106)
    // JPEG 압축 때문에 정확히 같지 않을 수 있어 채널마다 4까지의 차이는 받는다. 점무늬(디더링)면 칸 안에서 색이 10 넘게 흔들린다
    private void assertStripes(BufferedImage image , int[]... expected){
        for(int stripe = 0; stripe < 4; stripe++){
            int centerX = image.getWidth() * (2 * stripe + 1) / 8;
            int centerY = image.getHeight() / 2;
            for(int y = centerY - 10; y < centerY + 10; y++){
                for(int x = centerX - 10; x < centerX + 10; x++){
                    int rgb = image.getRGB(x , y);
                    int[] actual = {(rgb >> 16) & 0xFF , (rgb >> 8) & 0xFF , rgb & 0xFF};
                    for(int channel = 0; channel < 3; channel++){
                        assertThat(actual[channel])
                                .as("띠 %d, (%d, %d)의 채널 %d" , stripe , x , y , channel)
                                .isCloseTo(expected[stripe][channel] , within(4));
                    }
                }
            }
        }
    }

    private void assertSize(byte[] data , int width , int height) throws IOException{
        BufferedImage image = read(data);
        assertThat(image.getWidth()).isEqualTo(width);
        assertThat(image.getHeight()).isEqualTo(height);
    }

    // 파일 안에 GPS 칸이 있는지 (앱과 같은 metadata-extractor로 읽어 본다)
    private boolean hasGps(byte[] data) throws Exception{
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(data));
        return metadata.getFirstDirectoryOfType(GpsDirectory.class) != null;
    }
}
