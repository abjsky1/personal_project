package backend.image;

// 사진 처리 결과
// main: 저장할 큰 사진, thumbnail: 목록용 썸네일(600), smallThumbnail: 목록용 작은 썸네일(400, JM-102) (셋 다 EXIF를 지운 JPEG 파일 내용)
// 글의 둘째 장부터(ImageProcessor.processExtra, JM-146)는 썸네일을 만들지 않아 thumbnail과 smallThumbnail이 null이다
// metadata: EXIF를 지우기 전 원본에서 꺼낸 위치, 촬영 시각 (저장 여부는 사용자 동의에 따라 PostService가 정한다)
// stats: 처리한 숫자 (원본 크기, 가로 세로, 방향, 단계별 시간, JM-98). PostService가 저장한 뒤 로그 한 줄로 남긴다
public record ProcessedImage(byte[] main , byte[] thumbnail , byte[] smallThumbnail , PhotoMetadata metadata , ImageStats stats) {

    // 저장하는 파일들의 바이트 합 (큰 사진, 있으면 썸네일 둘)
    public int savedBytes(){
        int total = main.length;
        if(thumbnail != null){
            total += thumbnail.length;
        }
        if(smallThumbnail != null){
            total += smallThumbnail.length;
        }
        return total;
    }
}
