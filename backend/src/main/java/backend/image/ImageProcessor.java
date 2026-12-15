package backend.image;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.Iterator;
import java.util.Set;
import java.util.TimeZone;

import javax.imageio.IIOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.stream.ImageInputStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import com.drew.lang.GeoLocation;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import com.drew.metadata.exif.GpsDirectory;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import net.coobird.thumbnailator.Thumbnails;
import net.coobird.thumbnailator.geometry.Positions;

// 올린 사진을 저장하기 전에 다듬는다. (기획서 6.2절)
// 순서: 1. 진짜 사진인지 검사 → 2. PNG면 쓰지 않는 조각 버리기 → 3. 화소 수와 펼친 크기 검사 → 4. EXIF에서 위치, 촬영 시각 칸만 꺼내기
//       → 5. 펼치기(큰 사진은 긴 변 2560으로 줄이면서) + 방향 바로잡기(회전 보정)
//       → 6. 크기 줄이기 + JPEG로 새로 저장(EXIF 제거)
//
// EXIF: 사진 파일 안에 숨어 있는 정보(촬영 시각, 카메라 기종, GPS 위치, 사진 방향 등)
// → 그대로 공개하면 누구나 사진을 내려받아 작성자의 위치를 알 수 있어서, 공개하는 사진에는 절대 남기지 않는다.
@Slf4j
@Component
public class ImageProcessor {

    // 저장할 큰 사진: 긴 변을 1280px까지 줄인다 (상세 화면용)
    private static final int MAIN_MAX_SIZE = 1280;
    // 목록용 썸네일: 가운데를 잘라 600 × 600 정사각형으로 만든다 (목록 카드가 정사각형이라서)
    private static final int THUMBNAIL_SIZE = 600;
    // 작은 썸네일: 400 × 400 (JM-102). 휴대폰은 한 줄에 세 장이라 칸에 필요한 화소가 312 ~ 392다 (폭 360 ~ 440, 3배 화면)
    private static final int SMALL_THUMBNAIL_SIZE = 400;
    // 썸네일을 만들 때 가운데 정사각형을 먼저 잘라 내는 사진: 긴 변이 짧은 변의 20배를 넘는 아주 가늘고 긴 사진 (JM-109, squareThumbnail)
    private static final int THUMBNAIL_CROP_FIRST_RATIO = 20;
    // JPEG 화질 (0~1). 0.85면 눈으로 차이가 거의 없으면서 용량은 크게 줄어든다.
    private static final double JPEG_QUALITY = 0.85;
    // 펼칠 때의 최대 크기: 긴 변이 이보다 긴 사진은 펼치면서 바로 2560px로 줄인다. (JM-94)
    // 원래 크기로 다 펼친 뒤 돌리면, 큰 세로 사진은 원본 크기 그림이 한 장 더 생겨 메모리와 시간을 많이 쓴다.
    // 2560 = 저장할 큰 사진(1280)의 두 배. 마지막에 한 번 더 반으로 줄여 1280을 만든다.
    private static final int READ_MAX_SIZE = 2560;
    // 한 변의 최대 길이 (JM-105). JPEG가 담을 수 있는 가장 긴 변과 같다.
    // PNG는 펼칠 때 한 줄짜리 버퍼를 세 개 더 만든다. 50,000,000 × 1 같은 사진은 한 줄이 곧 사진 전체라 버퍼만 4억 5천만 바이트가 된다.
    private static final int MAX_SIDE = 65_535;
    // 자바 그리기(Java2D)가 바로 줄일 수 있는 형식 (JM-105, 재어서 확인)
    // JPEG(3BYTE_BGR), 투명 PNG(4BYTE_ABGR), 8비트 회색 PNG(BYTE_GRAY), 8비트 팔레트 PNG(BYTE_INDEXED)
    // 8비트 팔레트 PNG는 JM-106부터 줄인 그림과 줄이는 동안의 임시 그림을 ARGB(화소당 4바이트)로 만든다 (readUpright).
    // 그래도 넓이가 원본보다 작아 같은 화소의 JPEG보다 적게 쓴다 (7071 x 7071에서 약 181 MB와 248 MB, 처리되는 가장 작은 힙은 둘 다 320 MB)
    private static final Set<Integer> DIRECT_TYPES = Set.of(BufferedImage.TYPE_3BYTE_BGR , BufferedImage.TYPE_4BYTE_ABGR ,
            BufferedImage.TYPE_BYTE_GRAY , BufferedImage.TYPE_BYTE_INDEXED);
    // 그 밖의 형식(16비트 PNG, 회색+투명 PNG, 1 ~ 4비트 팔레트 PNG와 회색 PNG, CMYK JPEG 등)은 Thumbnailator가 줄이려고 그릴 때
    // 자바가 원본 전체를 화소당 4바이트 그림으로 바꾸고, 바꾸는 동안 같은 크기의 버퍼를 하나 더 만든다 → 화소당 8바이트를 더 쓴다
    private static final int CONVERSION_BYTES_PER_PIXEL = 8;

    // 파일 맨 앞 몇 바이트(매직 바이트): 파일 형식마다 정해진 "서명" 같은 값
    // 확장자(.jpg)나 브라우저가 알려 준 형식은 바꿔치기할 수 있지만, 파일 내용의 시작 부분은 실제 형식을 보여 준다.
    private static final int[] JPEG_SIGNATURE = {0xFF, 0xD8, 0xFF};
    private static final int[] PNG_SIGNATURE = {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    // 촬영 시각을 읽을 때 쓰는 시간대
    private static final TimeZone KOREA = TimeZone.getTimeZone("Asia/Seoul");
    // 받는 촬영 시각의 처음: 1988-01-01 00:00 (한국 시간, JM-112)
    // 1988년은 메모리 카드에 파일로 저장한 첫 디지털카메라(후지필름 DS-1P)가 발표된 해다. 그 전 시각은 카메라 시계가 틀렸거나 꾸민 값이다.
    private static final Instant TAKEN_AT_FROM = LocalDate.of(1988 , 1 , 1).atStartOfDay(KOREA.toZoneId()).toInstant();
    // 받는 촬영 시각의 끝: 지금 더하기 1일
    // 카메라 시계가 조금 빠를 수 있고, 시간대 칸이 없는 사진을 한국보다 시계가 빠른 곳(키리바시는 5시간)에서 찍으면
    // 한국 시간으로 읽을 때 실제보다 늦은 시각이 되므로 하루를 더 받는다.
    private static final Duration TAKEN_AT_AHEAD = Duration.ofDays(1);

    // 최대 화소 수 (application.properties의 app.image.max-pixels)
    private final long maxPixels;
    // 펼친 그림의 최대 바이트 (application.properties의 app.image.max-decoded-bytes, JM-105)
    private final long maxDecodedBytes;
    // 서버가 켜진 뒤 처리를 시작한 사진의 수 (JM-98, ImageStats.sinceStart). synchronized인 process와 processExtra 안에서만 바꾼다
    private long processedSinceStart;

    public ImageProcessor(@Value("${app.image.max-pixels}") long maxPixels ,
            @Value("${app.image.max-decoded-bytes}") long maxDecodedBytes){
        this.maxPixels = maxPixels;
        this.maxDecodedBytes = maxDecodedBytes;
    }

    // synchronized: 사진 처리를 한 번에 한 장씩만 한다. (다른 요청은 앞 사진이 끝날 때까지 줄 서서 기다린다)
    // 사진을 펼치면 화소 수만큼 메모리를 쓴다. 큰 사진(약 5,000만 화소)은 긴 변 2560으로 줄여 읽어도
    // 읽는 동안 한 번은 원본 크기로 펼쳐져 150 MB쯤 든다.
    // 메모리 2GB 서버에서 큰 사진 여러 장을 동시에 펼치면 메모리가 모자라 서버가 멈출 수 있어서 막는다.
    // 보통 사진은 1초 안에 끝나므로 사용자가 적은 지금은 기다림이 거의 없다.
    // 글의 첫 장: 큰 사진과 썸네일 둘(600, 400)을 만든다
    public synchronized ProcessedImage process(MultipartFile file){
        return process(file , true);
    }

    // 글의 둘째 장부터 (JM-146): 큰 사진만 만들고 썸네일 둘은 만들지 않는다 (thumbnail과 smallThumbnail이 null)
    // 둘째 장부터는 글 화면의 넘겨 보기에만 나오고, 피드 카드는 첫 장의 썸네일을 쓴다 (PostService.create)
    // 예전에는 둘째 장부터도 썸네일 둘을 만들고 버려서, 사진 처리의 차례(위의 synchronized)를 그만큼 더 붙잡았다
    // 검사, 위치와 촬영 시각 읽기, 회전 보정, EXIF 지우기는 첫 장과 같다
    public synchronized ProcessedImage processExtra(MultipartFile file){
        return process(file , false);
    }

    // 사진 한 장의 처리. withThumbnails가 false면 썸네일 둘을 만들지 않는다
    // synchronized인 위의 두 메서드만 부른다 (한 번에 한 장)
    private ProcessedImage process(MultipartFile file , boolean withThumbnails){
        // 단계별 시간을 잰다 (JM-98, ImageStats). nanoTime: 시계를 맞춰도 흔들리지 않는, 시간 차이를 재는 값
        long start = System.nanoTime();
        long sinceStart = ++processedSinceStart;
        byte[] original = readBytes(file);
        int originalBytes = original.length;

        // 1. 파일 내용이 진짜 JPEG, PNG인지 검사한다.
        if(!startsWith(original , JPEG_SIGNATURE) && !startsWith(original , PNG_SIGNATURE)){
            // 어떤 형식이 얼마나 들어오는지(예: 아이폰 HEIC) 나중에 로그로 세어 볼 수 있게 남긴다.
            log.warn("Unsupported image: contentType={}, bytes={}" , file.getContentType() , original.length);
            throw new BusinessException(ErrorCode.INVALID_IMAGE);
        }
        String format = startsWith(original , JPEG_SIGNATURE) ? "JPEG" : "PNG";

        // 2. PNG면 그림을 펼치는 데 필요한 조각과 촬영 정보 조각(eXIf)만 남긴다 (JM-108, PngChunks). 아래 단계는 모두 남긴 파일로 한다.
        // 글자나 색 정보 같은 조각은 이 앱이 쓰지 않는데, 압축한 조각은 풀면 수백 MB가 되기도 한다.
        // 자바의 PNG 읽기(3과 5)는 글자 조각을 하나에 256 KB까지 풀지만 조각 수에는 한도가 없고,
        // metadata-extractor(4)는 조각 하나를 크기 한도 없이 푼다. 그래서 이런 조각은 읽기 전에 버린다.
        if(startsWith(original , PNG_SIGNATURE)){
            original = PngChunks.keepNeeded(original);
        }

        // 3. 사진 전체를 펼치기 전에 머리 부분만 먼저 읽어서, 화소가 너무 많거나 펼치면 너무 큰 사진을 거절한다.
        // 통과하면 가로와 세로를 받아 둔다 (긴 변은 5에서 줄여 읽을지 정할 때, 가로와 세로는 로그에 쓴다).
        Size size = checkPixelCount(original);

        // 4. EXIF를 지우기 전에, 원본에서 위치와 촬영 시각을 꺼내 둔다. (EXIF를 지운 뒤에는 읽을 수 없다)
        // EXIF의 칸 가운데 위치와 시각 칸 일곱 개만 읽는다 (JM-111, PhotoMetadataReader. 로그에만 쓰는 제조사 이름과 방향 칸 둘도)
        MetadataRead read = readMetadata(original);
        PhotoMetadata metadata = read.metadata();

        try{
            // 5. 사진을 펼치면서 EXIF의 방향 정보를 반영한다.
            // 휴대폰은 세로 사진도 가로로 저장하고 "90도 돌려서 보여 줘"라는 방향 정보만 EXIF에 적어 둔다.
            // EXIF를 지우기 전에 이 방향대로 실제로 돌려 두지 않으면, 세로 사진이 눕혀져 보인다.
            // 큰 사진은 펼치면서 긴 변 2560으로 줄이고, 줄인 그림을 돌린다 (readUpright).
            BufferedImage upright = readUpright(original , size.longSide());
            BufferedImage rgb = removeTransparency(upright);
            long decoded = System.nanoTime();

            // 6. 크기를 줄여 JPEG로 새로 저장한다.
            // 그림(픽셀)만 새 파일로 쓰고 EXIF는 옮겨 적지 않으므로, 이 과정에서 위치 정보 등이 모두 사라진다.
            BufferedImage mainImage = fitWithin(rgb , MAIN_MAX_SIZE).asBufferedImage();
            byte[] main = toJpeg(Thumbnails.of(mainImage).scale(1.0));
            if(!withThumbnails){
                return new ProcessedImage(main , null , null , metadata ,
                        stats(format , originalBytes , size , read.orientation() , sinceStart , start , decoded));
            }
            byte[] thumbnail = toJpeg(squareThumbnail(rgb , THUMBNAIL_SIZE));
            // 작은 썸네일은 이미 1280으로 줄인 그림에서 만든다 (JM-102). 2560 그림에서 만들면 시간이 더 든다
            // (이 PC에서 한 장 처리에 더해지는 시간 54 ms → 19 ms. 예전 글을 채우는 smallThumbnailOf와 같은 방법이다)
            byte[] smallThumbnail = toJpeg(squareThumbnail(mainImage , SMALL_THUMBNAIL_SIZE));
            return new ProcessedImage(main , thumbnail , smallThumbnail , metadata ,
                    stats(format , originalBytes , size , read.orientation() , sinceStart , start , decoded));
        }catch(IOException e){
            // 자바의 PNG 읽기(PNGImageReader)는 펼치다 메모리가 모자라면 OutOfMemoryError를 IOException으로 감싸서 던진다 (JM-105에서 찾음).
            // 사진이 잘못된 것이 아니라 서버 메모리가 모자란 것이라, "읽을 수 없는 사진"(400)으로 바꾸지 않는다.
            // JPEG에서 메모리가 모자랄 때와 똑같이 그대로 던진다 → 에러 화면(500), 스택 트레이스가 있는 에러 로그, 에러 경보
            if(e.getCause() instanceof OutOfMemoryError outOfMemory){
                throw outOfMemory;
            }
            // 형식은 맞지만 읽을 수 없는 사진 (손상된 파일 등). 메시지만으로는 까닭을 모를 때가 있어 원인(cause)도 남긴다.
            log.warn("Unreadable image: {}, cause={}" , e.getMessage() , String.valueOf(e.getCause()));
            throw new BusinessException(ErrorCode.INVALID_IMAGE);
        }
    }

    // 처리한 숫자 (JM-98). 줄이기가 끝난 시각은 부르는 때로 잰다. 밀리초로 바꿀 때 1 ms 아래는 버린다
    private static ImageStats stats(String format , int originalBytes , Size size , int orientation , long sinceStart , long start ,
            long decoded){
        long end = System.nanoTime();
        return new ImageStats(format , originalBytes , size.width() , size.height() , orientation , sinceStart ,
                (decoded - start) / 1_000_000 , (end - decoded) / 1_000_000);
    }

    // 원본의 가로와 세로 (checkPixelCount가 머리에서 읽는다, JM-98)
    private record Size(int width , int height) {

        int longSide(){
            return Math.max(width , height);
        }
    }

    // 정보 읽기의 결과: 위치와 시각, 그리고 로그에만 쓰는 EXIF 방향 (없으면 0, JM-98)
    private record MetadataRead(PhotoMetadata metadata , int orientation) {
    }

    // 파일 앞부분이 서명과 같은지 비교한다.
    // & 0xFF: 자바의 byte는 -128~127이라 0xFF(255) 같은 값과 비교하려면 0~255로 바꿔야 한다.
    private boolean startsWith(byte[] data , int[] signature){
        if(data.length < signature.length){
            return false;
        }
        for(int i = 0; i < signature.length; i++){
            if((data[i] & 0xFF) != signature[i]){
                return false;
            }
        }
        return true;
    }

    // 사진 파일의 머리 부분(헤더)만 읽어 가로 × 세로와 펼쳤을 때의 크기를 확인한다. 사진 전체를 메모리에 펼치지 않는다.
    // 1. 화소 수(가로 × 세로)가 한도를 넘으면 IMAGE_TOO_LARGE
    // 2. 한 변이 65,535를 넘거나, 펼친 크기(가로 × 세로 × 화소 하나의 바이트)가 한도를 넘으면 IMAGE_DECODED_TOO_LARGE (JM-105)
    //    화소 수가 같아도 형식에 따라 펼친 크기가 다르다. 5,000만 화소 JPEG는 1억 5천만 바이트지만,
    //    같은 화소의 투명 PNG는 2억, 16비트 투명 PNG는 4억 바이트라 운영 서버의 힙(512 MB)에서는 펼치다 메모리가 모자란다.
    // 한도 안이면 가로와 세로를 돌려준다.
    private Size checkPixelCount(byte[] data){
        try(ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(data))){
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if(!readers.hasNext()){
                throw new BusinessException(ErrorCode.INVALID_IMAGE);
            }
            ImageReader reader = readers.next();
            try{
                reader.setInput(input);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                // long으로 곱하는 이유: int끼리 곱하면 21억이 넘을 때 숫자가 깨진다(오버플로).
                if((long) width * height > maxPixels){
                    log.warn("Image too large: {}x{}" , width , height);
                    throw new BusinessException(ErrorCode.IMAGE_TOO_LARGE);
                }

                if(Math.max(width , height) > MAX_SIDE){
                    log.warn("Image side too long: {}x{}" , width , height);
                    throw new BusinessException(ErrorCode.IMAGE_DECODED_TOO_LARGE);
                }

                ImageTypeSpecifier type = decodeType(reader);
                if(type == null){
                    // 펼칠 형식이 없다 = 자바가 펼칠 수 없는 사진 (예: 색 채널이 2개인 JPEG). 펼치는 단계에서도 어차피 실패한다
                    log.warn("Unsupported image type: {}x{}" , width , height);
                    throw new BusinessException(ErrorCode.INVALID_IMAGE);
                }
                int bytesPerPixel = bytesPerPixel(type);
                if((long) width * height * bytesPerPixel > maxDecodedBytes){
                    log.warn("Image too large when decoded: {}x{}, {} bytes per pixel (type {})" ,
                            width , height , bytesPerPixel , type.getBufferedImageType());
                    throw new BusinessException(ErrorCode.IMAGE_DECODED_TOO_LARGE);
                }
                return new Size(width , height);
            }finally{
                // 사진을 읽는 도구가 잡고 있던 자원을 돌려준다.
                reader.dispose();
            }
        }catch(IOException e){
            log.warn("Unreadable image header: {}" , e.getMessage());
            throw new BusinessException(ErrorCode.INVALID_IMAGE);
        }
    }

    // 자바가 이 사진을 펼칠 때 쓰는 형식. 따로 정하지 않으면 getImageTypes의 첫째로 펼친다 (Thumbnailator도 따로 정하지 않는다)
    // 펼칠 형식이 하나도 없으면 null
    // PNG는 형식을 정하려고 머리 뒤의 조각(투명색 tRNS, 팔레트 PLTE)까지 읽어서, 깨진 파일이면 IOException이 아닌 예외
    // (IndexOutOfBoundsException 등)도 난다. 펼칠 때는 자바가 이런 예외를 IIOException으로 감싸 주지만 여기서는 감싸 주지 않으므로,
    // 직접 IIOException으로 감싸 "읽을 수 없는 사진"(400)으로 보낸다. 그대로 두면 에러 화면(500)과 에러 경보가 된다 (JM-105)
    private static ImageTypeSpecifier decodeType(ImageReader reader) throws IOException{
        try{
            Iterator<ImageTypeSpecifier> types = reader.getImageTypes(0);
            return types.hasNext() ? types.next() : null;
        }catch(RuntimeException e){
            throw new IIOException("Unreadable image type: " + e , e);
        }
    }

    // 펼친 그림에서 화소 하나가 차지하는 바이트 (JM-105)
    // getPixelSize: 화소 하나의 비트 수. 8비트가 1바이트이고, 8로 나누어떨어지지 않으면 올린다 (팔레트 PNG의 1, 2, 4비트 → 1바이트)
    // 예: JPEG 24비트 → 3, 투명 PNG 32비트 → 4, 16비트 투명 PNG 64비트 → 8, 인쇄용 CMYK JPEG 32비트 → 4
    // 자바 그리기가 바로 줄이지 못하는 형식이면, 줄이는 동안 생기는 복사본 몫(화소당 8바이트)을 더한다 (DIRECT_TYPES)
    //   예: 16비트 투명 PNG 8 + 8 = 16, 회색+투명 PNG 2 + 8 = 10, CMYK JPEG 4 + 8 = 12
    // 8비트 팔레트 PNG는 1로 센다. JM-106부터 줄이는 동안 ARGB 그림을 만들지만 원본보다 작아서, 같은 화소의 JPEG(3)보다 적게 쓴다
    private static int bytesPerPixel(ImageTypeSpecifier type){
        int decoded = (type.getColorModel().getPixelSize() + 7) / 8;
        if(DIRECT_TYPES.contains(type.getBufferedImageType())){
            return decoded;
        }
        return decoded + CONVERSION_BYTES_PER_PIXEL;
    }

    // EXIF에서 GPS 위치와 촬영 시각을 꺼낸다. (PhotoMetadataReader가 칸 일곱 개와 로그용 둘만 읽고, 값 계산은 metadata-extractor 라이브러리)
    // 사진에 정보가 없거나 읽다가 문제가 생겨도 글은 올라가야 하므로, 예외를 던지지 않고 비어 있는 결과를 돌려준다.
    private MetadataRead readMetadata(byte[] original){
        try{
            // Metadata: 사진 안의 정보 묶음. 그 안에 GPS, EXIF 같은 "디렉터리"(정보 종류별 칸)가 들어 있다.
            // 여기서는 목록 셋(첫 목록 IFD0, EXIF 목록, GPS 목록)까지만 들어 있고, 각 목록에는 쓰는 칸만 있다
            PhotoMetadataReader.Read read = PhotoMetadataReader.read(original);
            Metadata metadata = read.metadata();

            // GPS 칸에서 위도, 경도를 꺼낸다. 칸이 없거나, 값이 0,0(위치를 못 잡은 사진에 가끔 들어가는 값)이면 위치 없음
            GpsDirectory gps = metadata.getFirstDirectoryOfType(GpsDirectory.class);
            GeoLocation location = (gps == null) ? null : gps.getGeoLocation();
            boolean hasLocation = location != null && !location.isZero();

            // EXIF 칸에서 촬영 시각(DateTimeOriginal)을 꺼낸다.
            // EXIF의 시각에는 시간대가 없는 경우가 많아서(예: "2026:10:29 12:30:00"), 한국 시간으로 보고 읽는다.
            ExifSubIFDDirectory exif = metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class);
            Date date = (exif == null) ? null : exif.getDateOriginal(KOREA);
            Instant takenAt = (date == null) ? null : date.toInstant();

            // 받는 범위 밖의 시각은 버리고, 위치는 그대로 둔다 (JM-112)
            // 값은 로그에 남기지 않는다. 위치 제공에 동의했는지는 이 뒤에 PostService가 보기 때문이다
            if(takenAt != null && !isTakenAtInRange(takenAt)){
                log.info("Photo taken time out of range, dropped");
                takenAt = null;
            }

            // 사진에 어떤 정보가 들어 있었는지 남긴다. 값(좌표, 시각)은 남기지 않고, 정보의 종류와 있음/없음만 남긴다.
            // → 기기, 브라우저마다 무엇이 지워진 채로 올라오는지(예: 아이폰 Safari) 로그로 확인하는 운영 지표
            // directories 예: [JPEG, Exif IFD0, Exif SubIFD, GPS, Apple Makernote, ICC Profile] — 이름만 있는 목록이라 개인정보가 아니다.
            // JM-111부터는 읽지 않는 덩어리(XMP, 제조사 칸 등)도 이름만 남긴다. 가짓수는 12개까지라 로그 한 줄이 길어지지 않는다
            log.info("Photo metadata: directories={}, gps={}, takenAt={}" ,
                    read.blocks() , hasLocation , takenAt != null);

            // EXIF 방향 (JM-98): 로그에만 쓴다. 돌리기는 Thumbnailator가 따로 읽어서 한다 (readUpright)
            // 방향은 1 ~ 8뿐이다. 이상하게 만든 칸은 -1, 65535 같은 값이 나와 로그 분석의 숫자 읽기를 깨므로 0(없음)으로 남긴다 (PR 전 검토)
            ExifIFD0Directory ifd0 = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            Integer orientation = (ifd0 == null) ? null : ifd0.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
            if(orientation != null && (orientation < 1 || orientation > 8)){
                orientation = null;
            }

            PhotoMetadata photoMetadata = new PhotoMetadata(
                    hasLocation ? location.getLatitude() : null ,
                    hasLocation ? location.getLongitude() : null ,
                    takenAt);
            return new MetadataRead(photoMetadata , (orientation == null) ? 0 : orientation);
        }catch(RuntimeException e){
            // 깨진 EXIF는 PhotoMetadataReader가 이미 처리하므로, 여기까지 오는 것은 생각하지 못한 예외다.
            // 그래도 글은 정보 없이 올라가게 하고, 원인을 찾을 수 있게 스택까지 남긴다 (WARN이라 에러 알림은 가지 않는다)
            log.warn("Unreadable photo metadata: {}" , String.valueOf(e) , e);
            return new MetadataRead(PhotoMetadata.EMPTY , 0);
        }
    }

    // 촬영 시각이 받는 범위(1988-01-01 00:00 한국 시간부터 지금 더하기 1일까지) 안인지 본다. 양 끝은 받는다
    private static boolean isTakenAtInRange(Instant takenAt){
        return !takenAt.isBefore(TAKEN_AT_FROM) && !takenAt.isAfter(Instant.now().plus(TAKEN_AT_AHEAD));
    }

    // 사진을 펼치고 EXIF 방향대로 돌린 그림을 돌려준다. (Thumbnailator가 방향 정보를 읽어 돌린다)
    // 긴 변이 2560보다 길면 size(목표, 목표): 비율을 지킨 채 목표 안에 들어가게 먼저 줄이고, 줄인 그림을 돌린다.
    //   → 원본 크기 그림은 읽을 때 한 장만 생기고, 돌릴 때는 작은 그림(약 490만 화소)만 새로 만든다.
    //   목표는 보통 2560이고, 긴 변이 10240 이상인 아주 넓은 사진만 조금 크게 잡는다 (readTarget, JM-105)
    // 그보다 작으면 scale(1.0): 크기는 그대로 두고 돌리기만 한다. (size는 작은 사진을 2560까지 키워 버린다)
    // 테스트에서 읽은 크기를 확인하려고 private이 아니라 같은 패키지에서 부를 수 있게 둔다.
    BufferedImage readUpright(byte[] original , int longSide) throws IOException{
        // PNG면 자바가 어떤 형식으로 펼칠지 먼저 본다 (JPEG는 null)
        ColorModel model = pngColorModel(original);
        Thumbnails.Builder<?> builder;
        if(isGrayWithAlpha(model)){
            // 회색 + 투명도 PNG는 직접 펼쳐 ARGB 그림으로 옮긴 뒤 줄인다 (JM-106, grayAlphaToArgb)
            // PNG는 Thumbnailator가 방향 정보를 읽지 않으므로(JPEG만 읽는다) 직접 펼쳐도 돌리기를 놓치지 않는다
            builder = Thumbnails.of(grayAlphaToArgb(original));
        }
        else{
            Thumbnails.Builder<? extends InputStream> stream = Thumbnails.of(new ByteArrayInputStream(original));
            // 팔레트로 펼쳐지는 PNG는 투명을 담을 수 있는 형식(TYPE_INT_ARGB)으로 새 그림을 만든다 (JM-106)
            // 따로 정하지 않으면 Thumbnailator는 원본과 같은 형식으로 새 그림을 만드는데, 팔레트 형식의 새 그림은 원본의 팔레트가 아니라
            // 자바의 기본 팔레트를 쓴다.
            //   8비트(TYPE_BYTE_INDEXED): 투명이 없는 216색 → 투명한 곳이 검게, 색은 점무늬로 바뀌었다
            //   1, 2, 4비트(TYPE_BYTE_BINARY): 검정과 흰색 두 색 → 그림이 흑백이 되었다
            // 팔레트 PNG(색 형식 3) 말고도, 투명색이 없는 2, 4비트 회색 PNG를 자바는 회색 팔레트(TYPE_BYTE_BINARY)로 펼친다 (PR 전 검토가 찾음)
            // 그래서 머리의 색 형식이 아니라 펼칠 형식(IndexColorModel = 팔레트)으로 고른다
            // ARGB로 그리면 원래 색과 투명도가 그대로 남고, 투명한 곳은 이 뒤의 removeTransparency가 흰색으로 채운다
            if(model instanceof IndexColorModel){
                stream.imageType(BufferedImage.TYPE_INT_ARGB);
            }
            builder = stream;
        }
        if(longSide > READ_MAX_SIZE){
            int target = readTarget(longSide);
            return builder.size(target , target).asBufferedImage();
        }
        return builder.scale(1.0).asBufferedImage();
    }

    // PNG를 자바가 펼칠 형식의 색 모델 (JM-106). PNG가 아니면 null
    //   IndexColorModel: 팔레트로 펼친다 (팔레트 PNG, 투명색이 없는 1, 2, 4비트 회색 PNG)
    //   회색 + 투명도: 색 형식 4(회색 + 투명도)와, 투명색 조각(tRNS)이 있는 회색 PNG. 둘 다 두 칸의 그림(TYPE_CUSTOM)으로 펼친다
    // 형식을 알려고 머리를 한 번 더 읽는다 (checkPixelCount에서 이미 읽은 머리라 작은 일이다)
    private ColorModel pngColorModel(byte[] data) throws IOException{
        if(!startsWith(data , PNG_SIGNATURE)){
            return null;
        }
        try(ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(data))){
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if(!readers.hasNext()){
                return null;
            }
            ImageReader reader = readers.next();
            try{
                reader.setInput(input);
                ImageTypeSpecifier type = decodeType(reader);
                return (type == null) ? null : type.getColorModel();
            }finally{
                reader.dispose();
            }
        }
    }

    // 회색 + 투명도로 펼쳐지는지 본다 (JM-106). 회색 팔레트(투명색이 없는 1, 2, 4비트 회색)는 색 공간이 RGB라 여기에 들지 않는다
    private static boolean isGrayWithAlpha(ColorModel model){
        return model != null && model.hasAlpha() && model.getColorSpace().getType() == ColorSpace.TYPE_GRAY;
    }

    // 회색 + 투명도 PNG를 펼쳐 ARGB 그림으로 옮긴다 (JM-106)
    // 자바는 이 그림의 회색을 빛의 세기 그대로인 값(선형)으로 보고, 화면에 쓰는 색(sRGB)으로 바꿀 때 밝게 고친다 (회색 60 → 133).
    // PNG의 회색은 이미 화면에 쓰는 값이라, 바꾸지 않고 빨강, 초록, 파랑에 그대로 옮긴다.
    // 투명도도 그대로 옮기고, 투명한 곳은 이 뒤의 removeTransparency가 흰색으로 채운다. 16비트 PNG는 위 8비트만 쓴다
    // 메모리: 펼친 그림(화소당 2바이트, 16비트면 4) + ARGB 그림(4) = 6 ~ 8바이트. checkPixelCount는 이 형식을 10 ~ 12바이트로 센다
    private BufferedImage grayAlphaToArgb(byte[] data) throws IOException{
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(data));
        if(source == null){
            throw new IIOException("Unreadable gray image");
        }
        int width = source.getWidth();
        int height = source.getHeight();
        int shift = source.getColorModel().getComponentSize(0) - 8;
        Raster raster = source.getRaster();
        BufferedImage argb = new BufferedImage(width , height , BufferedImage.TYPE_INT_ARGB);
        int[] gray = new int[width];
        int[] alpha = new int[width];
        int[] row = new int[width];
        for(int y = 0; y < height; y++){
            raster.getSamples(0 , y , width , 1 , 0 , gray);
            raster.getSamples(0 , y , width , 1 , 1 , alpha);
            for(int x = 0; x < width; x++){
                int value = gray[x] >> shift;
                row[x] = ((alpha[x] >> shift) << 24) | (value << 16) | (value << 8) | value;
            }
            argb.setRGB(0 , y , width , 1 , row , 0 , width);
        }
        return argb;
    }

    // 줄여 읽을 때 목표로 삼는 긴 변 (JM-105)
    // Thumbnailator는 크게 줄일 때 반씩 여러 번 줄이는데, 그동안 쓸 임시 그림을 하나 만든다.
    // 임시 그림의 긴 변 = "목표 × 2의 거듭제곱" 가운데 원본보다 짧은 가장 긴 값
    //   목표 2560, 긴 변 10241: 2560, 5120, 10240 가운데 10240 → 임시 그림이 원본만 하다 (원본 크기 그림이 한 장 더)
    //   목표 2561, 긴 변 10241: 2561, 5122 가운데 5122 (10244는 원본보다 길다) → 임시 그림이 원본 넓이의 4분의 1
    // 그래서 긴 변이 10240(2560 × 4) 이상이면 "긴 변 ÷ 2의 거듭제곱"(올림)을 목표로 삼아, 임시 그림을 원본 넓이의 4분의 1로 만든다.
    //   factor: (긴 변 ÷ 2560) 이하인 가장 큰 2의 거듭제곱 (10241 → 4, 20480 → 8). 목표는 2560 ~ 5120이 된다.
    // 10240보다 짧은 사진(휴대폰 사진 등)은 그대로 2560이다. 이 사진들까지 목표를 키우면 읽은 그림과 돌린 그림이 커져서
    // 메모리를 오히려 더 쓴다 (11-20 시험: 48MP, 50MP 세로 사진이 운영과 같은 조건에서 실패)
    static int readTarget(int longSide){
        if(longSide < READ_MAX_SIZE * 4){
            return READ_MAX_SIZE;
        }
        int factor = Integer.highestOneBit(longSide / READ_MAX_SIZE);
        return (longSide + factor - 1) / factor;
    }

    // PNG의 투명한 부분을 흰색으로 채운다. JPEG는 투명을 저장할 수 없어서, 그대로 두면 투명한 곳이 검게 나온다.
    private BufferedImage removeTransparency(BufferedImage image){
        if(!image.getColorModel().hasAlpha()){
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth() , image.getHeight() , BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0 , 0 , image.getWidth() , image.getHeight());
        graphics.drawImage(image , 0 , 0 , null);
        graphics.dispose();
        return rgb;
    }

    // 긴 변이 maxSize보다 크면 비율을 유지한 채 줄이고, 원래 작으면 그대로 둔다. (작은 사진을 키우면 흐려지기만 한다)
    private Thumbnails.Builder<BufferedImage> fitWithin(BufferedImage image , int maxSize){
        if(Math.max(image.getWidth() , image.getHeight()) > maxSize){
            return Thumbnails.of(image).size(maxSize , maxSize);
        }
        return Thumbnails.of(image).scale(1.0);
    }

    // 목록용 썸네일: 가운데를 잘라 size × size 정사각형으로 만든다 (600과 400. 아래 설명의 숫자는 600일 때).
    // 보통 사진은 crop(가운데): Thumbnailator가 짧은 변을 600에 맞춰 그림 전체를 줄이거나 키운 뒤, 가운데 600 × 600을 잘라 낸다.
    // 그런데 아주 가늘고 긴 사진은 그림 전체를 키운 그림이 600 × (600 × 비율)이 된다 (JM-109)
    //   예: 1 × 2560이면 600 × 1,536,000 = 9억 2천만 화소. 그림을 담을 배열의 칸 수가 int(약 21억)를 넘으면 NegativeArraySizeException,
    //   넘지 않으면 수억에서 수십억 바이트를 한 번에 잡다가 OutOfMemoryError가 된다 → 에러 화면(500)과 에러 경보
    //   (JPEG, RGB PNG는 화소당 바이트 3칸이라 이 예에서 넘치고, 투명 PNG를 흰 배경으로 바꾼 그림은 화소당 int 1칸이라 37억 바이트를 잡는다)
    // 그래서 긴 변이 짧은 변의 20배를 넘으면, 가운데 정사각형(짧은 변 × 짧은 변)을 먼저 잘라 낸 뒤(sourceRegion) 600 × 600으로 맞춘다.
    //   잘라 내는 자리는 crop과 같은 가운데다. 그림 전체를 키우지 않으므로 비율과 상관없이 메모리를 조금만 쓴다
    //   sourceRegion은 그림을 베끼지 않고 그 자리만 가리킨다 (Thumbnailator가 BufferedImage.getSubimage로 꺼낸다)
    // 20배까지는 전과 같이 만든다 → 휴대폰 사진, 화면 캡처, 파노라마의 썸네일은 바이트까지 그대로다.
    //   20배일 때 키운 그림은 600 × 12,000이다 (화소당 4바이트여도 약 2,900만 바이트)
    private Thumbnails.Builder<BufferedImage> squareThumbnail(BufferedImage image , int size){
        int shortSide = Math.min(image.getWidth() , image.getHeight());
        int longSide = Math.max(image.getWidth() , image.getHeight());
        if(longSide > shortSide * THUMBNAIL_CROP_FIRST_RATIO){
            return Thumbnails.of(image)
                    .sourceRegion(Positions.CENTER , shortSide , shortSide)
                    .size(size , size);
        }
        return Thumbnails.of(image).size(size , size).crop(Positions.CENTER);
    }

    // 이미 저장해 둔 큰 사진(1280)에서 작은 썸네일을 만든다 (JM-102, SmallThumbnailFiller: 작은 썸네일이 생기기 전의 글).
    // 저장한 사진은 EXIF가 없고 똑바로 세운 JPEG라서 펼쳐서 줄이기만 하면 된다.
    // synchronized: 올리는 사진의 처리(process)와 동시에 펼치지 않는다
    public synchronized byte[] smallThumbnailOf(byte[] savedJpeg){
        try{
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(savedJpeg));
            if(image == null){
                throw new IOException("사진으로 읽을 수 없는 파일");
            }
            return toJpeg(squareThumbnail(image , SMALL_THUMBNAIL_SIZE));
        }catch(IOException e){
            throw new UncheckedIOException("작은 썸네일 만들기 실패" , e);
        }
    }

    // 정해 둔 크기, 자르기 설정대로 JPEG 파일 내용(바이트)을 만든다.
    private byte[] toJpeg(Thumbnails.Builder<BufferedImage> builder) throws IOException{
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        builder.outputFormat("jpg").outputQuality(JPEG_QUALITY).toOutputStream(output);
        return output.toByteArray();
    }

    private byte[] readBytes(MultipartFile file){
        try{
            return file.getBytes();
        }catch(IOException e){
            throw new UncheckedIOException("업로드 파일 읽기 실패" , e);
        }
    }
}
