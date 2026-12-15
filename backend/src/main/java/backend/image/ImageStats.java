package backend.image;

// 사진 한 장을 처리한 숫자 (JM-98). 글을 올릴 때 장마다 로그 한 줄로 남겨, 실제로 올라오는 사진이 얼마나 크고 얼마나 줄었는지 본다
// 위치, 촬영 시각, 파일 이름은 넣지 않는다
// format: JPEG 또는 PNG
// originalBytes: 올라온 파일의 바이트 (PNG의 쓰지 않는 조각을 버리기 전)
// width, height: 원본의 가로와 세로 (돌리기 전, 파일에 적힌 그대로)
// orientation: EXIF 방향 칸의 값 (1 ~ 8, 없거나 그 밖의 값이면 0). JPEG만 돌린다 (Thumbnailator는 PNG의 방향을 읽지 않는다)
//   일부러 이상하게 만든 칸(개수가 2인 SHORT 등)은 Thumbnailator가 읽는 것과 다를 수 있다
// readMs: 올라온 파일 읽기, 검사, PNG의 쓰지 않는 조각 버리기, 위치와 시각 읽기, 펼치기와 돌리기에 걸린 시간
// resizeMs: 줄여서 JPEG로 쓰기에 걸린 시간 (첫 장은 썸네일 둘 포함)
// 사진 처리의 차례(ImageProcessor의 synchronized)를 기다린 시간은 들어가지 않는다
// sinceStart: 서버가 켜진 뒤 몇째로 처리한 사진인지 (거절된 사진도 센다). 배포 뒤 첫 장은 자바가 코드를 처음 읽고 데우느라 느리다
//   (로컬 12MP: 첫 장 읽기 394 ms, 그 뒤 253 ~ 304 ms). 배포의 데우기는 화면만 부르고 사진 처리는 부르지 않는다
public record ImageStats(String format , int originalBytes , int width , int height , int orientation , long sinceStart , long readMs ,
        long resizeMs) {
}
