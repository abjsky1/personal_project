package backend.image;

// 사진 한 장을 처리한 숫자 (JM-98). 글을 올릴 때 장마다 로그 한 줄로 남겨, 실제로 올라오는 사진이 얼마나 크고 얼마나 줄었는지 본다
// 위치, 촬영 시각, 파일 이름은 넣지 않는다
// format: JPEG 또는 PNG
// originalBytes: 올라온 파일의 바이트 (PNG의 쓰지 않는 조각을 버리기 전)
// width, height: 원본의 가로와 세로 (돌리기 전, 파일에 적힌 그대로)
// orientation: EXIF 방향 (1 ~ 8, 없으면 0). JPEG만 이 값대로 돌린다 (Thumbnailator는 PNG의 방향을 읽지 않는다)
// readMs: 검사, 위치와 시각 읽기, 펼치기와 돌리기에 걸린 시간 / resizeMs: 줄여서 JPEG로 쓰기에 걸린 시간 (첫 장은 썸네일 둘 포함)
// 사진 처리의 차례(ImageProcessor의 synchronized)를 기다린 시간은 들어가지 않는다
public record ImageStats(String format , int originalBytes , int width , int height , int orientation , long readMs , long resizeMs) {
}
