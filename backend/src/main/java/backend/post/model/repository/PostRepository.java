package backend.post.model.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import backend.analysis.model.entity.AnalysisStatus;
import backend.post.model.dto.SmallThumbnailTarget;
import backend.post.model.entity.Meal;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.entity.PostVisibility;
import jakarta.persistence.LockModeType;

// 게시글을 DB에서 읽고 쓰는 Repository
// JpaRepository<엔티티, 기본 키 타입>를 상속하면 save(), findById() 같은 기본 메서드를 Spring이 자동으로 만들어 준다.
// interface만 선언하면 실제 구현은 Spring이 실행할 때 만들어 넣는다.
public interface PostRepository extends JpaRepository<Post,Long> {

    // 메서드 이름을 규칙대로 지으면 Spring Data JPA가 이름을 읽고 SQL을 만들어 준다.
    // findBy Status + Pageable → SELECT ... FROM posts WHERE status = ? ORDER BY ? LIMIT ? OFFSET ?
    //
    // 목록 쪽 번호 방식 (JM-57): Pageable에 "몇 쪽, 한 쪽에 몇 개, 정렬"을 담아 넘기면 그 쪽만 가져온다.
    // Page로 받으면 전체 글 수(COUNT 쿼리 한 번 더)도 같이 와서 전체 쪽 수를 알 수 있다.
    // 처음엔 "더 보기" 커서 방식(id < 마지막 번호)이었는데, 화면에 "이전"이 없어 앞 쪽으로 돌아가기 어렵다는 의견으로 바꿨다.
    Page<Post> findByStatus(PostStatus status , Pageable pageable);

    // 피드 (JM-115): 지우지 않은 글 중 공개 글만. 나만 보기 글은 글쓴 회원의 "내 글"에만 나온다
    // 관리자 화면의 목록은 나만 보기 글도 보므로 위의 findByStatus를 그대로 쓴다
    Page<Post> findByStatusAndVisibility(PostStatus status , PostVisibility visibility , Pageable pageable);

    // 내 글 (JM-115): 한 회원의 지우지 않은 글, 공개와 나만 보기 모두. 색인 (member_id, id)
    Page<Post> findByMemberIdAndStatus(Long memberId , PostStatus status , Pageable pageable);

    // 탈퇴 (JM-115, 기획서 20.6): 나만 보기 글은 글쓴이가 지운 것으로, 남는 공개 글은 회원 번호를 비운다 (그 회원의 글이라는 연결을 끊는다)
    // 둘 다 AccountService가 회원을 지우는 트랜잭션 안에서 부른다
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.status = :deleted , p.deletedAt = :now where p.memberId = :memberId and p.status = :active"
            + " and p.visibility = backend.post.model.entity.PostVisibility.PRIVATE")
    int deletePrivateByMember(@Param("memberId") Long memberId , @Param("active") PostStatus active , @Param("deleted") PostStatus deleted ,
            @Param("now") Instant now);

    // 남는 공개 글의 먹은 날(JM-51, 그 회원만 보던 값)도 비운다. 끼니는 공개였으므로 남긴다
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.memberId = null , p.eatenOn = null where p.memberId = :memberId")
    int detachMember(@Param("memberId") Long memberId);

    // 글을 지운다 (작성자 삭제와 운영자 삭제, PostService). 아직 살아 있는 글일 때만 상태와 지운 시각을 바꾸고, 바꾼 줄 수를 돌려준다 (JM-138)
    // 같은 글의 삭제 둘이 겹치면 늦은 쪽은 0줄이다: 먼저 지운 쪽의 상태(누가 지웠는지)와 지운 시각을 덮어쓰지 않는다
    // (MySQL의 UPDATE는 조건을 가장 최근에 저장된 값으로 본다. 먼저 지운 쪽이 끝나기 전이면 그 줄의 잠금이 풀릴 때까지 기다렸다가 본다)
    // flushAutomatically: 이 UPDATE 전에, 같은 트랜잭션에서 아직 DB로 보내지 않은 저장(INSERT 등)을 먼저 보낸다 (markTagged와 같다).
    // 없으면 clearAutomatically가 JPA의 기억을 비우면서 그것을 버린다 (같은 트랜잭션에서 올리고 지운 테스트의 위치 줄이 저장되지 않았다).
    // 삭제 요청 하나로는 앞에서 저장하는 것이 없어 보낼 것이 없다 (쿼리가 늘지 않는다)
    @Modifying(flushAutomatically = true , clearAutomatically = true)
    @Query("update Post p set p.status = :status , p.deletedAt = :deletedAt where p.id = :id and p.status = :active")
    int markDeleted(@Param("id") Long id , @Param("status") PostStatus status , @Param("deletedAt") Instant deletedAt ,
            @Param("active") PostStatus active);

    // 메모를 고친다 (JM-53, PostService.updateMemo). 아직 살아 있는 글일 때만 바꾸고, 바꾼 줄 수를 돌려준다 (JM-141)
    // 글쓴이 확인(비밀번호를 맞춰 보는 0.1초쯤)은 트랜잭션 밖에서 먼저 끝낸다. 그사이 글이 지워졌으면 0줄이다 → 부르는 쪽이 POST_NOT_FOUND
    // 메모 칸만 쓴다 (전의 변경 감지도 @DynamicUpdate라 메모만 썼다).
    // 같은 메모로 저장해도 1이다: MySQL 드라이버는 찾은 줄을 센다. 연결 주소에 useAffectedRows=true를 넣으면 0이 되니 넣지 않는다 (SmallThumbnailQueryTest)
    @Modifying(flushAutomatically = true , clearAutomatically = true)
    @Query("update Post p set p.memo = :memo where p.id = :id and p.status = :active")
    int changeMemo(@Param("id") Long id , @Param("memo") String memo , @Param("active") PostStatus active);

    // 글쓴 회원이 공개와 나만 보기를 바꾼다 (JM-115, PostService.changeVisibility). 아직 그 회원의 살아 있는 글일 때만 바꾸고, 바꾼 줄 수를 돌려준다
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.visibility = :visibility where p.id = :id and p.memberId = :memberId and p.status = :active")
    int changeVisibility(@Param("id") Long id , @Param("memberId") Long memberId , @Param("visibility") PostVisibility visibility ,
            @Param("active") PostStatus active);

    // 글쓴 회원이 끼니와 먹은 날을 고친다 (JM-51, PostService.changeMealDay). 공개 바꾸기와 같이 그 회원의 살아 있는 글일 때만
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.meal = :meal , p.eatenOn = :eatenOn where p.id = :id and p.memberId = :memberId and p.status = :active")
    int changeMealDay(@Param("id") Long id , @Param("memberId") Long memberId , @Param("meal") Meal meal , @Param("eatenOn") LocalDate eatenOn ,
            @Param("active") PostStatus active);

    // 내 기록 (JM-51): 한 회원이 그날 먹은 지우지 않은 글, 올린 차례로. 색인 (member_id, eaten_on)
    List<Post> findByMemberIdAndStatusAndEatenOnOrderByIdAsc(Long memberId , PostStatus status , LocalDate eatenOn);

    // 회원이 그날 그 끼니의 글을 올렸는지 (JM-120, 끼니 알림은 올린 끼니에 보내지 않는다)
    boolean existsByMemberIdAndStatusAndEatenOnAndMeal(Long memberId , PostStatus status , LocalDate eatenOn , Meal meal);

    // 끼니를 채우기 전의 회원 글 (JM-51, MemberMealFiller). 비회원의 글은 끼니가 없어서 찾지 않는다
    @Query("select p from Post p where p.memberId is not null and p.eatenOn is null")
    List<Post> findMemberPostsWithoutMeal();

    // 예전 회원 글에 끼니와 먹은 날을 채운다. 그사이 글쓴 회원이 고쳤으면(먹은 날이 생겼으면) 건드리지 않는다
    // @Transactional: 트랜잭션 밖(MemberMealFiller)에서 부르는 UPDATE라 여기서 연다 (fillSmallThumbnail과 같다)
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.meal = :meal , p.eatenOn = :eatenOn where p.id = :id and p.eatenOn is null")
    int fillMealDay(@Param("id") Long id , @Param("meal") Meal meal , @Param("eatenOn") LocalDate eatenOn);

    // 회원이 닉네임을 바꾸면 그 회원의 글에 보이는 닉네임도 바꾼다 (JM-115). 글은 올릴 때의 닉네임을 따로 적어 두므로 함께 고친다
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.nickname = :nickname where p.memberId = :memberId")
    int renameMember(@Param("memberId") Long memberId , @Param("nickname") String nickname);

    // ---- 검색 (JM-52): 닉네임이나 음식 이름에 검색어가 들어 있는 글 ----
    // 피드백 6번과 11번의 요청. 메모는 찾지 않는다 (운영자 결정, 11-23).
    //
    // 음식 이름은 posts가 아니라 food_analyses에 JSON 글자로 있다: items(AI의 첫 답)와 confirmed_items(글쓴이가 확정한 값, JM-74).
    //   [{"name":"라면","amountG":500.0,"kcal":...}, ...]
    // 그래서 JPQL이 아니라 MySQL의 SQL을 직접 쓴다 (nativeQuery). JSON_TABLE이 JSON 배열을 "음식 하나 = 한 줄"의 표로 펼쳐 주고,
    // 그 표의 name 칸에서 찾는다. 글자 전체에 LIKE를 걸면 "kcal", "TYPED" 같은 칸 이름과 값까지 걸리므로 이름 칸만 본다.
    // - JSON_MERGE_PRESERVE: 두 배열을 하나로 잇는다 (AI의 이름과 확정한 이름을 한 번에 본다)
    // - CASE WHEN JSON_VALID: 값이 없거나(분석 중, 실패, 확정 전) 깨진 글자면 빈 배열로 본다. 깨진 글자를 JSON_TABLE에 넣으면 쿼리 전체가 실패한다.
    //   다만 100단보다 깊게 겹친 JSON은 JSON_VALID 자체가 오류를 낸다. 앱은 평평한 배열만 쓰므로(Jackson이 쓴 List) DB를 손으로 고칠 때만 조심하면 된다
    // - REPLACE(..., ' ', ''): 띄어쓰기는 보지 않는다. AI는 "치즈 떡볶이"처럼 띄어 쓰기도, "치즈떡볶이"처럼 붙여 쓰기도 해서
    //   이름과 검색어 양쪽에서 빈칸을 빼고 견준다 (검색어 쪽은 PostService.likePattern이 뺀다. JM-52 PR 전 검토)
    // - CHARACTER SET, COLLATE: 펼친 칸의 글자 규칙을 직접 정한다. 적지 않으면 접속의 규칙을 따라서(로컬 mysql 명령은 latin1) 한글이 깨질 수 있다.
    //   utf8mb4_0900_ai_ci는 posts.nickname과 같은 규칙이라 대소문자를 가리지 않는다 (pizza로 Pizza를 찾는다)
    // - ESCAPE '!': 검색어의 %와 _는 "아무 글자"가 아니라 그 글자 자체로 찾는다. PostService.likePattern이 앞에 !를 붙여 둔다
    // 글이 수백 개인 지금은 글마다 JSON을 펼쳐도 빠르다. 숫자는 docs/performance.md, 글이 많아지면 음식 이름을 따로 칸에 두는 쪽으로 (기획서 18절)
    // 검색어 조건만 따로 둔다: 필터와 함께 찾을 때(PostFilterQuery, JM-83)도 같은 조건을 쓴다. 글은 p, 검색어는 :pattern
    String SEARCH_MATCH = """
            (replace(p.nickname, ' ', '') like :pattern escape '!'
                   or exists (
                     select 1
                     from food_analyses a,
                          json_table(
                            json_merge_preserve(
                              case when json_valid(a.items) then a.items else '[]' end,
                              case when json_valid(a.confirmed_items) then a.confirmed_items else '[]' end),
                            '$[*]' columns (name varchar(500) character set utf8mb4 collate utf8mb4_0900_ai_ci path '$.name')) f
                     where a.post_id = p.id and replace(f.name, ' ', '') like :pattern escape '!'))
            """;

    // 공개 글만 찾는다 (JM-115). 나만 보기 글은 검색에도 나오지 않는다
    String SEARCH_WHERE = "from posts p where p.status = :status and p.visibility = 'PUBLIC' and " + SEARCH_MATCH;

    // 최신 글(번호 큰 순)부터 한 쪽. countQuery: 전체 쪽 수를 알려고 같은 조건으로 한 번 더 센다 (피드의 findByStatus와 같다)
    // 정렬은 SQL에 직접 적는다 (네이티브 쿼리에 Pageable의 정렬을 맡기지 않는다). 넘기는 Pageable에는 쪽 번호와 크기만 담는다
    @Query(value = "select p.* " + SEARCH_WHERE + " order by p.id desc" ,
            countQuery = "select count(*) " + SEARCH_WHERE ,
            nativeQuery = true)
    Page<Post> search(@Param("status") String status , @Param("pattern") String pattern , Pageable pageable);

    // 어느 시각 이후에 올라온 글 수 (상태와 상관없이, 지운 글도 센다) → SELECT COUNT(*) FROM posts WHERE created_at >= ?
    // 업로드 하루 전체 상한에 쓴다 (UploadLimiter, JM-79). DB에서 세므로 서버를 다시 켜도 0으로 돌아가지 않는다
    long countByCreatedAtGreaterThanEqual(Instant since);

    // 번호와 상태가 모두 맞는 글 하나 → SELECT ... FROM posts WHERE id = ? AND status = ?
    // Optional: 결과가 없을 수도 있다는 표시. 없으면 비어 있는 Optional이 돌아온다 (null 대신)
    // 삭제된 글을 실수로 보여 주지 않도록, 상세, 삭제는 항상 이 메서드로 ACTIVE인 글만 찾는다.
    Optional<Post> findByIdAndStatus(Long id , PostStatus status);

    // 번호, 상태, 공개 여부가 모두 맞는 글이 있는지 (JM-115). 댓글은 지우지 않은 공개 글에만 단다 (CommentService)
    boolean existsByIdAndStatusAndVisibility(Long id , PostStatus status , PostVisibility visibility);

    // 올리기 열쇠(JM-131)로 그 글의 번호만 찾는다 → SELECT p.id FROM posts p WHERE p.upload_key = ?
    // 앱이 답을 받지 못해 같은 올리기를 다시 보냈을 때, 이미 만든 글이 있는지 본다 (PostService.create)
    // 지운 글도 찾는다: 같은 올리기에는 같은 답을 준다. 열쇠는 유일 조건의 색인(uk_posts_upload_key)으로 바로 찾는다
    @Query("select p.id from Post p where p.uploadKey = :uploadKey")
    Optional<Long> findIdByUploadKey(@Param("uploadKey") String uploadKey);

    // 사진을 가린 글 (JM-80): 지우지 않은 글 중 AI가 음식이 아니라고 봤고 운영자가 아직 올리지 않은 글, 최신순.
    // 기준은 Post.isPhotoHeld()와 같다. 분석 기록은 글과 번호가 같아서(FoodAnalysis의 postId) 번호로 잇는다
    @Query("select p from Post p, FoodAnalysis a where a.postId = p.id and p.status = :status"
            + " and a.status = :analysisStatus and p.photoApprovedAt is null order by p.id desc")
    List<Post> findPhotoHeld(@Param("status") PostStatus status , @Param("analysisStatus") AnalysisStatus analysisStatus);

    // 작은 썸네일(JM-102)이 아직 없는 글, 최신순. 지운 글의 사진은 사이트에 나가지 않으므로 빼고, 가린 글(JM-80)은 올릴 수 있으므로 넣는다
    @Query("select new backend.post.model.dto.SmallThumbnailTarget(p.id, p.imageKey) from Post p"
            + " where p.status = :status and p.smallThumbnailKey is null order by p.id desc")
    List<SmallThumbnailTarget> findWithoutSmallThumbnail(@Param("status") PostStatus status);

    // 예전 글의 작은 썸네일을 적는다 (SmallThumbnailFiller). 그새 채워졌으면 바꾸지 않는다(0): 이미 나간 사진 주소가 바뀌지 않게
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.smallThumbnailKey = :key where p.id = :id and p.smallThumbnailKey is null")
    int fillSmallThumbnail(@Param("id") Long id , @Param("key") String key);

    // ---- 보관함 (JM-132): 지운 글을 모아 보고, 되돌리거나 완전히 지운다 ----

    // 지운 글(운영자가 지운 글, 작성자가 지운 글) 한 쪽 → SELECT ... FROM posts WHERE status IN (?, ?) ORDER BY ... LIMIT ? OFFSET ?
    // 정렬(지운 시각이 늦은 순)은 넘기는 Pageable에 담는다 (PostService.loadArchive)
    Page<Post> findByStatusIn(Collection<PostStatus> statuses , Pageable pageable);

    // 글 하나를 잠그고 읽는다 → SELECT ... FROM posts WHERE id = ? FOR UPDATE
    // @Lock(PESSIMISTIC_WRITE): 이 트랜잭션이 끝날 때까지 다른 트랜잭션이 이 줄을 바꾸거나 잠그지 못하고 기다린다.
    // 되돌리기와 완전 삭제가 같은 글에 겹쳐도(탭 두 개에서 누름) 뒤의 것은 앞의 것이 끝난 뒤의 상태를 보고 판단한다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Post p where p.id = :id")
    Optional<Post> findByIdForUpdate(@Param("id") Long id);

    // 완전 삭제: 글 줄을 아예 지운다 → DELETE FROM posts WHERE id = ? AND status <> 'ACTIVE'
    // 지운 글만 지운다 (살아 있는 글을 잘못 넘겨도 지우지 않게). 이 글을 가리키는 줄(분석 기록, 위치)은 먼저 지워야 한다 (외래 키)
    @Modifying
    @Query("delete from Post p where p.id = :id and p.status <> :active")
    int purgeDeleted(@Param("id") Long id , @Param("active") PostStatus active);

    // 조회수 1 올리기 (JM-72) → UPDATE posts SET view_count = view_count + 1 WHERE id = ? AND status = ?
    // 글을 읽어서 +1 한 뒤 저장하면, 두 사람이 동시에 열었을 때 둘 다 같은 숫자를 읽고 같은 값으로 저장해서 하나를 잃는다.
    // UPDATE 한 번으로 DB가 직접 더하게 하면 잃지 않는다. (공지 조회수도 DB가 더하는 한 문장이다. 공지는 줄이 없을 수 있어 INSERT ... ON DUPLICATE KEY UPDATE, JM-153)
    // @Modifying: 조회가 아니라 값을 바꾸는 쿼리라는 표시. 돌려주는 값은 바뀐 행 수 (글이 없거나 삭제됐으면 0)
    // clearAutomatically: 실행 뒤 JPA가 기억하고 있던 글을 잊게 한다 → 바로 다시 읽으면 올라간 숫자가 나온다
    // 공개 글만 센다 (JM-115): 나만 보기 글은 글쓴이 혼자 보므로 조회수를 세지 않는다
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.viewCount = p.viewCount + 1 where p.id = :id and p.status = :status"
            + " and p.visibility = backend.post.model.entity.PostVisibility.PUBLIC")
    int incrementViewCount(@Param("id") Long id , @Param("status") PostStatus status);

    // 좋아요 1 올리기 (JM-59). 조회수와 같은 방식. 나만 보기 글에는 좋아요가 없다 (JM-115, 0이면 없는 글처럼 404)
    @Modifying(clearAutomatically = true)
    @Query("update Post p set p.likeCount = p.likeCount + 1 where p.id = :id and p.status = :status"
            + " and p.visibility = backend.post.model.entity.PostVisibility.PUBLIC")
    int incrementLikeCount(@Param("id") Long id , @Param("status") PostStatus status);
}
