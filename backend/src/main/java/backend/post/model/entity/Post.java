package backend.post.model.entity;

import java.time.Instant;
import java.time.LocalDate;

import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import backend.analysis.model.entity.AnalysisStatus;
import backend.post.model.vo.MealDay;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

// 게시글 엔티티: 이 클래스 하나가 DB의 posts 테이블 하나와 짝을 이룬다.
// ddl-auto=update 설정 덕분에, 서버가 켜질 때 JPA가 이 클래스를 보고 posts 테이블을 자동으로 만든다.
// 필드 이름은 자동으로 밑줄 이름의 컬럼이 된다. (passwordHash → password_hash, createdAt → created_at)
//
// @Entity: JPA가 관리하는 클래스라는 표시
// @Table: 테이블 이름과 인덱스를 정한다.
// 인덱스 (status, id): 목록 조회("ACTIVE인 글을 id 큰 순서로 20개")를 빠르게 하려고 만든다.
// 인덱스 (status, visibility, id): 피드는 공개 글만 센다 (JM-115). (status, id)만으로는 전체 쪽 수를 세는 COUNT가 글마다 줄을 읽어서
//   글 10만 개에서 12.9 ms가 91.4 ms가 됐다. 이 색인이면 색인만 읽고 13.2 ms (로컬 MySQL, 기록 저장소 JM-115)
// 인덱스 (member_id, id): 마이페이지의 내 글 (JM-115)
// 인덱스 (member_id, eaten_on): 마이페이지의 내 기록, 한 회원의 하루 글 (JM-51). 색인 끝에 글 번호가 함께 있어서 번호 순으로 읽는다
// 인덱스 image_key, thumbnail_key, small_thumbnail_key: 사진 주소(/images/파일이름)마다 그 사진의 글을 찾는다 (JM-95, PhotoVisibility).
//   색인이 없으면 글을 모두 훑는다: 글 10만 개에서 13 ~ 25 ms, 색인 둘이면 0.3 ms (로컬 MySQL, 기록 저장소 JM-95)
// 유일 조건 upload_key (JM-131): 같은 올리기 열쇠의 글이 둘 생기지 않게 DB가 막는다 (아래 uploadKey)
//   이름을 정해 둔다: ddl-auto=update는 같은 이름의 색인이 이미 있으면 넘어가서, 서버를 켤 때마다 지우고 다시 만들지 않는다
// @DynamicUpdate: 바뀐 칸만 UPDATE에 넣는다 (JM-102). 없으면 JPA가 글을 읽었을 때의 값으로 모든 칸을 다시 쓴다
//   → 메모를 고치는 사이에 작은 썸네일 이름이 채워지거나 조회수가 오르면, 읽었을 때의 값(빈 이름, 옛 숫자)으로 되돌려 버린다
@Entity
@DynamicUpdate
@Table(name = "posts" , indexes = {
        @Index(name = "idx_posts_status_id" , columnList = "status, id"),
        @Index(name = "idx_posts_image_key" , columnList = "image_key"),
        @Index(name = "idx_posts_thumbnail_key" , columnList = "thumbnail_key"),
        @Index(name = "idx_posts_small_thumbnail_key" , columnList = "small_thumbnail_key"),
        @Index(name = "idx_posts_member_id_id" , columnList = "member_id, id"),
        @Index(name = "idx_posts_status_visibility_id" , columnList = "status, visibility, id"),
        @Index(name = "idx_posts_member_id_eaten_on" , columnList = "member_id, eaten_on")} ,
        uniqueConstraints = @UniqueConstraint(name = "uk_posts_upload_key" , columnNames = "upload_key"))
public class Post {

    // @Id: 기본 키(PK) / IDENTITY: 번호는 MySQL의 AUTO_INCREMENT가 1, 2, 3...으로 매긴다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // nullable = false → NOT NULL, length = 20 → VARCHAR(20)
    @Column(nullable = false , length = 20)
    private String nickname;

    // 비밀번호 원문은 저장하지 않고, BCrypt로 바꾼 값(해시)만 저장한다. 해시에서 원래 비밀번호를 되돌릴 수 없다.
    // 회원의 글은 비밀번호가 없어서 MEMBER_POST_PASSWORD를 둔다 (칸이 NOT NULL이라 비워 둘 수 없다). BCrypt 해시가 아니라 어떤 비밀번호와도 맞지 않고,
    // 비밀번호로 고치고 지우는 곳은 회원의 글이면 비밀번호를 맞춰 보기 전에 돌려보낸다
    @Column(nullable = false , length = 100)
    private String passwordHash;

    public static final String MEMBER_POST_PASSWORD = "MEMBER";

    // 로그인하고 올린 글의 회원 번호 (JM-115). 비회원의 글과 예전 글은 비어 있다(null). 탈퇴하면 공개 글은 비운다
    // 색인 (member_id, id): 내 글을 최신순으로 (WHERE member_id = ? ORDER BY id DESC)
    private Long memberId;

    // 공개와 나만 보기 (JM-115). @ColumnDefault: ddl-auto=update가 칸을 더할 때 예전 글을 PUBLIC으로 채운다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @ColumnDefault("'PUBLIC'")
    @Column(nullable = false , length = 10)
    private PostVisibility visibility;

    // 끼니와 먹은 날 (JM-51): 회원의 글에만 있다. 비회원의 글은 비어 있다(null)
    // 끼니는 공개 (피드 카드와 글 화면), 먹은 날은 내 기록에만 쓴다. 올릴 때 시각으로 미리 골라지고 글쓴 회원이 고친다 (MealDay)
    // 빈 값을 허용하는 칸이라 ddl-auto=update가 예전 글에는 null로 더한다. 예전 회원의 글은 MemberMealFiller가 채운다
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(length = 12)
    private Meal meal;

    private LocalDate eatenOn;

    // 메모는 선택이라 비어 있을 수 있다 (nullable 기본값이 true)
    @Column(length = 300)
    private String memo;

    // 저장한 사진 파일의 이름 (사진 파일 자체는 DB가 아니라 uploads 폴더에 있다)
    // imageKey: 긴 변 1280px 사진 (상세 화면) / thumbnailKey: 600 × 600 썸네일 (목록, 화소가 촘촘한 PC와 태블릿)
    @Column(nullable = false)
    private String imageKey;

    @Column(nullable = false)
    private String thumbnailKey;

    // 400 × 400 작은 썸네일 (목록, 휴대폰과 보통 PC. JM-102). 휴대폰은 한 줄에 세 장이라 600이 필요 없다.
    // 빈 값을 허용하는 컬럼이라 ddl-auto=update가 예전 글에는 null로 더한다. 예전 글의 것은 SmallThumbnailFiller가 만들어 채우고,
    // 아직 비어 있는 글은 화면과 앱이 600을 그대로 쓴다
    private String smallThumbnailKey;

    // 사진을 찍은 시각 (EXIF). 위치 제공에 동의했고 사진에 정보가 있을 때만 채워진다. 식사 시간대 분석용
    private Instant photoTakenAt;

    // @Enumerated(STRING): enum을 숫자(0, 1, 2) 대신 이름("ACTIVE")으로 저장한다.
    // 숫자로 저장하면 나중에 enum 순서를 바꿨을 때 기존 데이터의 의미가 바뀌어 버린다.
    // @JdbcTypeCode(VARCHAR): 컬럼을 MySQL의 ENUM 타입이 아닌 VARCHAR로 만든다.
    // 그냥 두면 ENUM('ACTIVE', ...)으로 만들어지는데, 나중에 상태를 하나 추가하면 ddl-auto=update가 기존 컬럼을 고치지 않아서 저장이 실패한다.
    // (같은 이유로 CHECK 제약도 만들지 않는다: NoColumnCheckMySQLDialect)
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false , length = 30)
    private PostStatus status;

    // Instant: 시간대와 상관없는 "한 시점". DB에는 UTC(세계 표준시)로 저장하고, 화면에 보여 줄 때 한국 시간으로 바꾼다.
    @Column(nullable = false)
    private Instant createdAt;

    // 삭제(상태 변경)된 시각. 삭제 전에는 비어 있다(null).
    private Instant deletedAt;

    // 좋아요 수와 조회수 (JM-59, JM-72). 숫자만 둔다: 가입이 없는 서비스라 누가 눌렀는지, 누가 봤는지는 저장하지 않는다.
    // 값을 올리는 것은 이 클래스가 아니라 PostRepository의 UPDATE 한 줄이 한다 (여러 명이 동시에 눌러도 숫자를 잃지 않게).
    // @ColumnDefault("0"): 컬럼을 만들 때 DEFAULT 0을 붙인다. 이미 글이 있는 테이블에 NOT NULL 컬럼을 더하려면
    // 예전 글에 채울 값이 있어야 하는데, 이 기본값 덕분에 ddl-auto=update가 컬럼을 더할 때 예전 글들이 0으로 채워진다.
    @ColumnDefault("0")
    @Column(nullable = false)
    private int likeCount;

    @ColumnDefault("0")
    @Column(nullable = false)
    private int viewCount;

    // 운영자가 사진을 확인하고 올린 시각 (JM-80, 사진 검토). 검토할 일이 없었거나 아직 올리지 않았으면 비어 있다(null).
    // 사진을 가릴지는 이 값과 AI 분석 결과로 정한다 (아래 isPhotoHeld). "검토 중" 칸을 따로 두지 않아서 두 값이 어긋날 일이 없다.
    // 빈 값을 허용하는 컬럼이라 ddl-auto=update가 예전 글에는 null로 더한다 → 배포 전에 AI가 음식이 아니라고 본 글도 바로 검토 중이 된다
    private Instant photoApprovedAt;

    // 올리기 열쇠 (JM-131): 앱이 사진을 고른 뒤 처음 [올리기]를 누를 때 만드는 32글자 (0 ~ 9, a ~ f)
    // 답을 받지 못한 올리기를 다시 보내면 같은 열쇠가 온다. 그때는 새 글을 만들지 않고 이 글의 번호를 준다 (PostService.create)
    // 웹 글쓰기와 예전 글은 비어 있다(null). 빈 값을 허용하는 컬럼이라 ddl-auto=update가 예전 글에는 null로 더하고,
    // 유일 조건(uk_posts_upload_key)은 null끼리는 겹쳐도 된다 (MySQL은 null을 서로 같은 값으로 보지 않는다)
    @Column(length = 32)
    private String uploadKey;

    // JPA는 DB에서 읽은 값을 채울 때 빈 객체부터 만들기 때문에, 매개변수 없는 생성자가 꼭 있어야 한다.
    // protected: 우리 코드에서는 실수로 빈 게시글을 만들지 못하게 막는다.
    protected Post(){
    }

    // 새 글을 만들 때 쓰는 생성자. 상태와 작성 시각은 여기서 정해서, 빠뜨릴 수 없게 한다.
    public Post(String nickname , String passwordHash , String memo , String imageKey , String thumbnailKey , Instant photoTakenAt){
        this.nickname = nickname;
        this.passwordHash = passwordHash;
        this.memo = memo;
        this.imageKey = imageKey;
        this.thumbnailKey = thumbnailKey;
        this.photoTakenAt = photoTakenAt;
        this.status = PostStatus.ACTIVE;
        this.visibility = PostVisibility.PUBLIC;
        this.createdAt = Instant.now();
    }

    // 회원의 글 (JM-115): 닉네임은 그 회원의 닉네임, 비밀번호는 없다. 끼니와 먹은 날이 있다 (JM-51)
    public static Post byMember(Long memberId , String nickname , PostVisibility visibility , MealDay mealDay , String memo , String imageKey ,
            String thumbnailKey , Instant photoTakenAt){
        Post post = new Post(nickname , MEMBER_POST_PASSWORD , memo , imageKey , thumbnailKey , photoTakenAt);
        post.memberId = memberId;
        post.visibility = visibility;
        post.meal = mealDay.meal();
        post.eatenOn = mealDay.eatenOn();
        return post;
    }

    // 작성자 삭제: DB에서 지우지 않고 상태만 바꾼다. (기획서 5.1절)
    // 엔티티의 값만 바꾸면, @Transactional이 끝날 때 JPA가 바뀐 것을 알아채고 UPDATE를 실행한다 (변경 감지).
    // → save()를 따로 부르지 않아도 된다.
    // 서비스(PostService)는 JM-138부터 이 메서드 대신 "살아 있는 글일 때만" 바꾸는 UPDATE 한 문장(PostRepository.markDeleted)으로 지운다:
    // 같은 글의 삭제 둘이 겹치면 늦은 쪽이 먼저 지운 쪽의 값을 덮어썼다. 이 메서드와 아래 deleteByAdmin은 테스트가 지운 글을 만들 때 쓴다
    public void deleteByAuthor(){
        this.status = PostStatus.DELETED_BY_AUTHOR;
        this.deletedAt = Instant.now();
    }

    // 운영자 삭제 (관리자 API). 누가 지웠는지 상태로 구분된다.
    public void deleteByAdmin(){
        this.status = PostStatus.DELETED_BY_ADMIN;
        this.deletedAt = Instant.now();
    }

    // 보관함의 되돌리기 (JM-132): 운영자가 지운 글을 지우기 전처럼 다시 보이게 한다 (나만 보기 글은 글쓴 회원에게만). 지운 시각도 비운다 (지금은 지운 글이 아니다).
    // 작성자가 지운 글은 되돌리지 않는다: 글쓴이가 스스로 내린 글이다. 그 확인은 PostService.restoreByAdmin이 먼저 한다
    public void restoreByAdmin(){
        this.status = PostStatus.ACTIVE;
        this.deletedAt = null;
    }

    // 메모 수정 (JM-53, 지인 피드백 7번): 작성자가 비밀번호를 확인받고 메모를 고친다. null이면 메모 없음.
    // 고칠 수 있는 값은 메모뿐이다 (운영자 결정). 사진, 닉네임, 작성 시각은 바꾸는 메서드를 두지 않는다.
    public void changeMemo(String memo){
        this.memo = memo;
    }

    // 비밀번호가 있는 글인지 (비회원의 글). 회원의 글과, 회원이 탈퇴하고 남은 공개 글은 없다
    public boolean hasPassword(){
        return !MEMBER_POST_PASSWORD.equals(passwordHash);
    }

    // 회원의 글인지 (비밀번호 대신 로그인으로 고치고 지운다)
    public boolean isByMember(){
        return memberId != null;
    }

    // 이 회원의 글인지
    public boolean isOwnedBy(Long memberId){
        return memberId != null && memberId.equals(this.memberId);
    }

    // 나만 보는 글인지
    public boolean isPrivate(){
        return visibility == PostVisibility.PRIVATE;
    }

    // 주인이 탈퇴한 나만 보기 글인지 (JM-132): 탈퇴(JM-115)는 지운 글까지 그 회원의 모든 글에서 회원 번호를 비운다.
    // 이런 글을 되돌리면 나만 보기인데 볼 수 있는 사람이 없으므로 보관함에서 되돌리지 않는다 (탈퇴가 나만 보기 글을 지운 글로 바꾸는 것과 같은 까닭)
    public boolean isPrivateWithoutOwner(){
        return isPrivate() && memberId == null;
    }

    // 이 사람에게 보이는 글인지: 공개 글은 누구에게나, 나만 보기 글은 글쓴 회원에게만 (memberId: 보는 사람, 로그인하지 않았으면 null)
    // 지운 글인지는 따로 본다 (ACTIVE인 글만 찾는 쿼리)
    public boolean isVisibleTo(Long memberId){
        return !isPrivate() || isOwnedBy(memberId);
    }

    // 새 글의 작은 썸네일을 적는다 (JM-102). 예전 글의 것은 PostRepository.fillSmallThumbnail이 채운다
    public void addSmallThumbnail(String smallThumbnailKey){
        this.smallThumbnailKey = smallThumbnailKey;
    }

    // 앱이 보낸 올리기 열쇠를 적는다 (JM-131). 웹 글쓰기는 부르지 않는다
    public void addUploadKey(String uploadKey){
        this.uploadKey = uploadKey;
    }

    // 사진 검토 (JM-80): AI가 음식이 아니라고 본 글은 운영자가 확인하고 올리기 전까지 사진을 가린다.
    // 피드와 글 화면에는 사진 대신 "관리자가 사진을 검토 중입니다"가 보이고, 운영자는 관리자 화면에서 올리거나 지운다.
    // analysisStatus: 이 글의 AI 분석 상태. 분석 기록이 없는 옛날 글(null)과 분석 중, 실패한 글은 가리지 않는다
    public boolean isPhotoHeld(AnalysisStatus analysisStatus){
        return isPhotoHeld(analysisStatus , photoApprovedAt);
    }

    // 위와 같은 기준을 글 객체 없이 쓴다: 사진 주소(JM-95, PhotoVisibility)는 사진 요청마다 글을 엔티티로 읽지 않고 두 값만 읽는다.
    // static: Post.isPhotoHeld(분석 상태, 올린 시각)로 부른다. 기준을 여기 한 곳에만 둬서 피드와 사진 주소가 어긋나지 않게 한다
    public static boolean isPhotoHeld(AnalysisStatus analysisStatus , Instant photoApprovedAt){
        return analysisStatus == AnalysisStatus.NOT_FOOD && photoApprovedAt == null;
    }

    // 운영자가 사진을 확인하고 피드에 보이게 한다 (관리자 화면의 "올리기", 운영자 API). 한 번 올린 사진은 다시 가리지 않는다
    public void approvePhoto(){
        this.photoApprovedAt = Instant.now();
    }

    // 값을 꺼내는 메서드(getter)만 두고 값을 바꾸는 메서드(setter)는 두지 않는다.
    // → 값을 바꾸는 일은 위의 deleteByAuthor(), changeMemo()처럼 이름이 분명한 메서드로만 하게 한다.
    public Long getId(){
        return id;
    }

    public String getNickname(){
        return nickname;
    }

    public String getPasswordHash(){
        return passwordHash;
    }

    public String getMemo(){
        return memo;
    }

    public String getImageKey(){
        return imageKey;
    }

    public String getThumbnailKey(){
        return thumbnailKey;
    }

    // 작은 썸네일이 아직 없는 글은 null
    public String getSmallThumbnailKey(){
        return smallThumbnailKey;
    }

    public Instant getPhotoTakenAt(){
        return photoTakenAt;
    }

    public PostStatus getStatus(){
        return status;
    }

    public Instant getCreatedAt(){
        return createdAt;
    }

    public Instant getDeletedAt(){
        return deletedAt;
    }

    public int getLikeCount(){
        return likeCount;
    }

    public int getViewCount(){
        return viewCount;
    }

    public Instant getPhotoApprovedAt(){
        return photoApprovedAt;
    }

    public Long getMemberId(){
        return memberId;
    }

    public PostVisibility getVisibility(){
        return visibility;
    }

    // 비회원의 글과 끼니를 채우기 전의 예전 회원 글은 null
    public Meal getMeal(){
        return meal;
    }

    public LocalDate getEatenOn(){
        return eatenOn;
    }

    // 웹 글쓰기와 예전 글은 null
    public String getUploadKey(){
        return uploadKey;
    }
}
