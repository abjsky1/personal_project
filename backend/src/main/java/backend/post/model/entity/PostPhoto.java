package backend.post.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

// 글의 둘째 장부터의 사진 (JM-56, 사진 여러 장). 이 클래스 하나가 post_photos 테이블 하나와 짝을 이룬다.
// 첫 장은 지금처럼 글(posts)의 imageKey, thumbnailKey, smallThumbnailKey에 있다. 여기에는 둘째 장부터만 넣는다
// → 사진이 한 장인 글(예전 글 모두)은 이 표에 줄이 없고, 피드와 앱과 사진 검토는 예전처럼 첫 장만 보면 된다
//
// 큰 사진(긴 변 1280) 이름만 둔다: 둘째 장부터는 글 화면의 넘겨 보기에만 나온다. 피드 카드와 앱 카드는 첫 장의 썸네일을 쓴다
// 글 번호만 들고 있다 (태그, 댓글과 같다). 글을 완전 삭제할 때 PostService.purgeByAdmin이 이 줄과 사진 파일을 함께 지운다
//
// 색인 image_key: 사진 주소(/images/파일이름)로 그 사진의 글을 찾는다 (PhotoVisibility, JM-95의 posts 색인과 같은 까닭)
// 유일 조건 (post_id, seq): 한 글에 같은 차례의 사진이 둘 생기지 않게 한다. 이 색인으로 한 글의 사진을 차례대로 읽는다
//   이름을 정해 둔다: ddl-auto=update는 같은 이름의 색인이 이미 있으면 넘어간다 (Post의 uk_posts_upload_key와 같다)
@Entity
@Table(name = "post_photos" , indexes = @Index(name = "idx_post_photos_image_key" , columnList = "image_key") ,
        uniqueConstraints = @UniqueConstraint(name = "uk_post_photos_post_seq" , columnNames = {"post_id" , "seq"}))
public class PostPhoto {

    // 한 글에 올릴 수 있는 사진 수 (첫 장 포함). 웹 글쓰기 화면의 안내와 script, 앱의 글 올리기 API가 같은 수를 쓴다
    public static final int MAX_PER_POST = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long postId;

    // 글 안의 차례: 2, 3, 4 (1은 글의 첫 장)
    @Column(nullable = false)
    private int seq;

    // 저장한 큰 사진의 파일 이름 (사진 파일은 DB가 아니라 사진 저장소에 있다)
    @Column(nullable = false)
    private String imageKey;

    // JPA가 DB에서 읽은 값을 채울 때 쓰는 빈 생성자 (Post와 같은 까닭으로 protected)
    protected PostPhoto(){
    }

    public PostPhoto(Long postId , int seq , String imageKey){
        this.postId = postId;
        this.seq = seq;
        this.imageKey = imageKey;
    }

    public Long getId(){
        return id;
    }

    public Long getPostId(){
        return postId;
    }

    public int getSeq(){
        return seq;
    }

    public String getImageKey(){
        return imageKey;
    }
}
