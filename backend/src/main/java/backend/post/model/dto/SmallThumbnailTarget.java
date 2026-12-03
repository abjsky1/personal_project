package backend.post.model.dto;

// 작은 썸네일(JM-102)을 만들어 채울 글: 글 번호와 큰 사진(1280)의 파일 이름
public record SmallThumbnailTarget(Long postId , String imageKey) {
}
