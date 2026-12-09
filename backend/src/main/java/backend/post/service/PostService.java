package backend.post.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.core.task.TaskRejectedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import backend.analysis.model.entity.AnalysisStatus;
import backend.analysis.model.entity.ConfirmMode;
import backend.analysis.model.entity.FoodAnalysis;
import backend.analysis.model.repository.FoodAnalysisRepository;
import backend.analysis.model.repository.PostTagRepository;
import backend.analysis.service.FoodAnalysisService;
import backend.comment.service.CommentService;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.web.AppAgent;
import backend.common.web.PageNav;
import backend.image.ImageProcessor;
import backend.image.ImageStorage;
import backend.image.PhotoMetadata;
import backend.image.ProcessedImage;
import backend.location.model.entity.PostLocation;
import backend.location.model.repository.PostLocationRepository;
import backend.location.model.vo.GeoPoint;
import backend.post.model.dto.AppFeedPage;
import backend.post.model.dto.AppPostCard;
import backend.post.model.dto.AppPostDetail;
import backend.post.model.dto.ArchivePage;
import backend.post.model.dto.ArchivedPost;
import backend.post.model.dto.FeedFilter;
import backend.post.model.dto.FeedPage;
import backend.post.model.dto.PostCreateForm;
import backend.post.model.dto.PostSummary;
import backend.post.model.dto.SearchResult;
import backend.post.model.entity.AppPostView;
import backend.post.model.entity.Post;
import backend.post.model.entity.PostStatus;
import backend.post.model.repository.AppPostViewRepository;
import backend.post.model.repository.PostFilterQuery;
import backend.post.model.repository.PostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// 게시글 기능의 실제 처리(비즈니스 로직)를 맡는 클래스
// Controller는 요청을 받고 화면을 고르는 일만 하고, 저장, 조회 같은 실제 일은 여기서 한다.
//
// @Service: Spring이 이 객체를 만들어 관리한다 (@Component와 같고, 역할을 이름으로 드러낸다)
// @RequiredArgsConstructor(Lombok): final 필드를 모두 받는 생성자를 컴파일할 때 자동으로 만들어 준다.
// → Spring이 그 생성자로 아래 객체들을 넣어 준다 (생성자 주입). 코드에 생성자가 안 보여도 실제로는 있다.
// @Slf4j(Lombok): 로그를 찍는 log 필드를 자동으로 만들어 준다. (LoggerFactory.getLogger(PostService.class)와 같다)
@Slf4j
@Service
@RequiredArgsConstructor
public class PostService {

    // 목록 한 쪽에 보여 줄 글 수. 24 = PC 4칸, 휴대폰 3칸 어디서든 줄이 딱 맞는 수 (JM-57)
    private static final int PAGE_SIZE = 24;

    // 검색어 길이 상한 (JM-52). 화면의 입력칸(maxlength)과 같다
    public static final int MAX_QUERY_LENGTH = 30;

    // 관리자 보관함(JM-132)에 넣는 상태: 운영자가 지운 글과 작성자가 지운 글
    private static final List<PostStatus> ARCHIVED = List.of(PostStatus.DELETED_BY_ADMIN , PostStatus.DELETED_BY_AUTHOR);

    private final PostRepository postRepository;
    // 피드 필터로 글을 찾는다 (JM-83)
    private final PostFilterQuery postFilterQuery;
    private final PostLocationRepository postLocationRepository;
    // 앱에서 글 상세를 연 기록과 그 하루 상한 (JM-90)
    private final AppPostViewRepository appPostViewRepository;
    private final AppViewDailyLimit appViewDailyLimit;
    private final FoodAnalysisRepository foodAnalysisRepository;
    private final FoodAnalysisService foodAnalysisService;
    // 글의 음식 태그 (JM-83). 보관함의 완전 삭제(JM-132)가 지운다
    private final PostTagRepository postTagRepository;
    private final CommentService commentService;
    private final ImageProcessor imageProcessor;
    // 사진 저장소: 내 PC에서는 폴더(LocalImageStorage), 배포 서버에서는 S3(S3ImageStorage)가 들어온다
    private final ImageStorage imageStorage;
    private final PasswordEncoder passwordEncoder;
    // 코드로 트랜잭션 범위를 정하는 도구 (Spring Boot가 자동으로 만들어 둔다)
    private final TransactionTemplate transactionTemplate;

    // 글 저장. 저장된 글 번호를 돌려준다.
    // 이 메서드에는 @Transactional을 붙이지 않는다.
    // 사진 처리는 수백 ms가 걸리는데, 트랜잭션 안에서 하면 그동안 DB 연결을 붙잡고 있게 된다. (기획서 9.2절, LLM 호출과 같은 이유)
    // 그래서 사진 처리를 먼저 끝내고, DB에 저장하는 부분만 트랜잭션으로 묶는다(아래 transactionTemplate).
    public Long create(PostCreateForm form){
        // 사진 검사, 위치 읽기, 회전 보정, EXIF 제거, 크기 줄이기. 사진이 아니거나 너무 크면 BusinessException이 난다.
        ProcessedImage image = imageProcessor.process(form.getImage());

        // 큰 사진과 썸네일 둘(600, 400)을 저장하고, 파일 이름(key)을 받는다.
        // (DB 저장이 실패하면 파일만 남을 수 있지만, 쓰이지 않는 파일일 뿐이라 MVP에서는 그대로 둔다)
        String imageKey = imageStorage.saveJpeg(image.main());
        String thumbnailKey = imageStorage.saveJpeg(image.thumbnail());
        String smallThumbnailKey = imageStorage.saveJpeg(image.smallThumbnail());

        // 위치, 촬영 시각은 사용자가 동의했을 때만 쓴다. 동의하지 않았으면 사진에 있었더라도 빈 값으로 취급한다.
        boolean consent = form.isLocationConsent();
        PhotoMetadata metadata = consent ? image.metadata() : PhotoMetadata.EMPTY;

        // encode(): 비밀번호를 BCrypt 해시로 바꾼다. 같은 비밀번호도 매번 다른 해시가 나온다(salt).
        // 나중에 삭제할 때는 matches(입력한 비밀번호, 저장된 해시)로 맞는지만 확인한다.
        Post post = new Post(
                form.getNickname().strip() ,
                passwordEncoder.encode(form.getPassword()) ,
                normalizeMemo(form.getMemo()) ,
                imageKey ,
                thumbnailKey ,
                metadata.takenAt());
        post.addSmallThumbnail(smallThumbnailKey);

        // 칼로리 확정 방식 (JM-74). 고르지 않고 온 요청(직접 만든 요청 등)은 처음부터 있던 방식으로 본다.
        ConfirmMode confirmMode = form.getConfirmMode() == null ? ConfirmMode.AUTO : form.getConfirmMode();

        // 글과 위치, 분석 대기 기록을 하나의 트랜잭션으로 묶는다. (위치 저장이 실패하면 글 저장도 되돌린다)
        // @Transactional을 붙인 메서드를 따로 만들어 같은 클래스 안에서 부르면 트랜잭션이 걸리지 않는다.
        // (Spring은 클래스 바깥에서 들어오는 호출에만 트랜잭션을 씌우기 때문 = "self-invocation" 문제)
        // 그래서 코드로 직접 트랜잭션 범위를 정하는 TransactionTemplate을 쓴다. execute(...) 안이 트랜잭션 범위다.
        Long postId = transactionTemplate.execute(status -> {
            Post saved = postRepository.save(post);
            saveLocation(saved , consent , metadata);
            foodAnalysisRepository.save(new FoodAnalysis(saved , confirmMode));
            return saved.getId();
        });

        // 분석은 트랜잭션이 끝난(DB에 확정된) 뒤에 시작한다. 먼저 시작하면 일꾼이 아직 확정되지 않은 글을 찾지 못한다.
        startAnalysis(postId , imageKey);
        return postId;
    }

    // 분석 줄이 가득 차 있어도 글 올리기는 성공시킨다. 그 글은 PENDING으로 남았다가, 몇 분 뒤 PendingAnalysisRequeuer가 다시 줄에 넣는다 (JM-110, 기획서 6.1절)
    private void startAnalysis(Long postId , String imageKey){
        try{
            foodAnalysisService.analyzeInBackground(postId , imageKey);
        }catch(TaskRejectedException e){
            log.warn("Food analysis queue is full: postId={}" , postId);
        }
    }

    // 동의했고 사진에 GPS 정보가 있으면 위치를 저장한다.
    // 좌표 값은 로그에도 절대 남기지 않는다. (로그가 유출돼도 사용자의 위치가 드러나지 않게)
    private void saveLocation(Post post , boolean consent , PhotoMetadata metadata){
        if(!consent){
            return;
        }
        if(!metadata.hasLocation()){
            // 동의했지만 사진에 위치가 없는 경우. 아이폰 사파리처럼 업로드할 때 위치를 지우는 브라우저가 있어서,
            // 동의한 사람 중 실제로 위치가 들어오는 비율(수집률)을 로그로 세어 보려고 남긴다. (기획서 6.2절)
            log.info("Location consented but no GPS in photo: postId={}" , post.getId());
            return;
        }

        GeoPoint point;
        try{
            point = GeoPoint.of(metadata.latitude() , metadata.longitude());
        }catch(IllegalArgumentException e){
            // 범위를 벗어난 이상한 GPS 값이면 위치만 버리고 글은 그대로 저장한다.
            log.warn("Invalid GPS in photo: postId={}" , post.getId());
            return;
        }

        postLocationRepository.save(new PostLocation(post , point , Instant.now()));
        log.info("Location saved: postId={}" , post.getId());
    }

    // 목록 조회 (쪽 번호 방식, JM-57). 주소의 ?page=2 처럼 쪽 번호로 부른다.
    // 처음엔 "더 보기"(커서) 방식이었는데 화면에 "이전"이 없어 앞 쪽으로 돌아가기 어렵다는 의견으로 바꿨다 (기획서 18절).
    // 댓글의 "더 보기"는 그대로 커서 방식이다.
    // readOnly = true: 읽기만 하는 작업이라고 알려서 불필요한 변경 확인을 건너뛴다.
    @Transactional(readOnly = true)
    public FeedPage getFeed(int requestedPage){
        // 0이나 음수가 오면 1쪽으로, 아주 큰 쪽 번호는 DB가 읽을 수 있는 가장 큰 쪽으로 (JM-107)
        Page<Post> page = loadPage(PageNav.readablePage(requestedPage , PAGE_SIZE));
        // 범위를 넘는 쪽(글이 2쪽뿐인데 ?page=9)을 부르면 마지막 쪽을 다시 읽는다
        if(!page.hasContent() && page.getTotalPages() > 0){
            page = loadPage(page.getTotalPages());
        }
        // 화면의 쪽 번호는 1부터, Spring Data의 getNumber()는 0부터 세므로 1을 더한다
        return new FeedPage(summariesOf(page.getContent()) , PageNav.of(page.getNumber() + 1 , page.getTotalPages()));
    }

    // 필터로 거른 피드 (JM-83): 고른 태그와 칼로리 범위에 맞는 글, 최신순으로 한 쪽. 쪽 번호는 피드와 같은 규칙이고,
    // 몇 개가 맞는지(total)도 함께 돌려준다 (결과 줄에 보인다). 조건을 만드는 법은 PostFilterQuery
    @Transactional(readOnly = true)
    public SearchResult getFilteredFeed(FeedFilter filter , int requestedPage){
        return filtered(filter , null , requestedPage);
    }

    // 검색 (JM-52): 닉네임이나 음식 이름(AI의 이름, 확정한 이름)에 검색어가 들어 있는 글, 최신순으로 한 쪽.
    // query는 normalizeQuery를 거친 값(앞뒤 빈칸을 뗀 30자 이하, 비어 있지 않음)이어야 한다. 쪽 번호는 피드와 같은 규칙으로 맞춘다
    // 필터(JM-83)를 함께 고르면 검색어와 필터가 모두 맞는 글이다 (PostFilterQuery). 필터가 없으면 지금까지의 검색 쿼리 그대로
    @Transactional(readOnly = true)
    public SearchResult search(String query , FeedFilter filter , int requestedPage){
        String pattern = likePattern(query);
        if(!filter.isEmpty()){
            return filtered(filter , pattern , requestedPage);
        }
        Page<Post> page = loadSearch(pattern , PageNav.readablePage(requestedPage , PAGE_SIZE));
        if(!page.hasContent() && page.getTotalPages() > 0){
            page = loadSearch(pattern , page.getTotalPages());
        }
        FeedPage feed = new FeedPage(summariesOf(page.getContent()) , PageNav.of(page.getNumber() + 1 , page.getTotalPages()));
        return new SearchResult(feed , page.getTotalElements());
    }

    private SearchResult filtered(FeedFilter filter , String pattern , int requestedPage){
        Page<Post> page = postFilterQuery.find(filter , pattern , PageRequest.of(PageNav.readablePage(requestedPage , PAGE_SIZE) - 1 , PAGE_SIZE));
        if(!page.hasContent() && page.getTotalPages() > 0){
            page = postFilterQuery.find(filter , pattern , PageRequest.of(page.getTotalPages() - 1 , PAGE_SIZE));
        }
        FeedPage feed = new FeedPage(summariesOf(page.getContent()) , PageNav.of(page.getNumber() + 1 , page.getTotalPages()));
        return new SearchResult(feed , page.getTotalElements());
    }

    // 주소의 ?q= 값을 검색어로 다듬는다: 앞뒤 빈칸을 떼고, 30자가 넘으면 30자까지만 (닉네임은 20자, 직접 적는 음식 이름은 30자까지라 그보다 길 일이 없다).
    // 없거나 빈칸뿐이면 빈 글자 → Controller가 피드로 보낸다
    // \p{Z}: 빈칸 종류(NBSP, 전각 빈칸 등)를 모두 보통 빈칸으로 바꾼 뒤 뗀다. strip()은 NBSP를 빈칸으로 보지 않아서,
    //   NBSP 하나만 보내면 빈칸이 든 이름이 모두 나왔다 (JM-52 PR 전 검토)
    // codePoints: 글자 수를 셀 때 이모지처럼 두 칸(char 2개)을 쓰는 글자도 한 글자로 센다 (반만 잘려 깨지지 않게)
    // 30자에서 자른 끝이 빈칸이면 한 번 더 뗀다
    public static String normalizeQuery(String raw){
        if(raw == null){
            return "";
        }
        String stripped = raw.replaceAll("\\p{Z}" , " ").strip();
        return stripped.codePoints().limit(MAX_QUERY_LENGTH)
                .collect(StringBuilder::new , StringBuilder::appendCodePoint , StringBuilder::append).toString().strip();
    }

    // LIKE에 넣을 모양: 앞뒤에 %(아무 글자나 몇 개든)를 붙여 "들어 있으면" 찾는다.
    // 띄어쓰기는 보지 않는다: 검색어의 빈칸을 빼고, SQL도 이름의 빈칸을 빼고 견준다 ("치즈떡볶이"로 "치즈 떡볶이"를 찾는다)
    // 검색어 안의 %와 _는 LIKE에서 "아무 글자"라는 뜻이라, 앞에 !를 붙여 그 글자 자체로 찾게 한다 (SQL의 ESCAPE '!').
    // !도 그대로 찾으려면 !!로 적는다. 하지 않으면 "%"만 쳐도 모든 글이 나온다
    static String likePattern(String query){
        String escaped = query.replace(" " , "").replace("!" , "!!").replace("%" , "!%").replace("_" , "!_");
        return "%" + escaped + "%";
    }

    private Page<Post> loadSearch(String pattern , int pageNumber){
        return postRepository.search(PostStatus.ACTIVE.name() , pattern , PageRequest.of(pageNumber - 1 , PAGE_SIZE));
    }

    // 관리자 화면 첫 쪽 위의 "검토할 사진" (JM-80): 사진을 가린 글 전부, 최신순. 쌓일 일이 드물어 쪽을 나누지 않는다
    @Transactional(readOnly = true)
    public List<PostSummary> getPhotoHeldPosts(){
        return summariesOf(postRepository.findPhotoHeld(PostStatus.ACTIVE , AnalysisStatus.NOT_FOOD));
    }

    // 글 목록을 화면용 PostSummary 목록으로 바꾼다 (피드, 관리자 화면의 검토할 사진)
    private List<PostSummary> summariesOf(List<Post> pagePosts){
        List<Long> postIds = pagePosts.stream().map(Post::getId).toList();
        Map<Long,FoodAnalysis> analyses = analysesOf(postIds);
        // 댓글 수도 글 20개 치를 쿼리 한 번으로 (댓글이 없는 글은 지도에 없으므로 0으로 본다)
        Map<Long,Long> commentCounts = commentService.countByPostIds(postIds);

        // stream().map(...).toList(): 목록의 Post 하나하나를 PostSummary로 바꿔 새 목록을 만든다.
        return pagePosts.stream()
                .map(post -> PostSummary.from(post , analyses.get(post.getId()) , commentCounts.getOrDefault(post.getId() , 0L)))
                .toList();
    }

    // 이번 화면의 글들의 분석 기록을 한 번에 읽어 온다. 글마다 따로 읽으면 글 20개에 쿼리가 20번 더 나간다 (N+1 문제).
    // toMap: 글 번호로 바로 찾을 수 있게 "글 번호 → 분석 기록" 지도로 만든다. (웹 피드와 앱 피드가 같이 쓴다)
    private Map<Long,FoodAnalysis> analysesOf(List<Long> postIds){
        return foodAnalysisRepository.findAllById(postIds).stream()
                .collect(Collectors.toMap(FoodAnalysis::getPostId , Function.identity()));
    }

    // 최신 글(번호 큰 순)부터 PAGE_SIZE개. Page로 받으면 전체 글 수도 세어 와서 전체 쪽 수를 알 수 있다 (쿼리 2번: 목록 + 개수)
    private Page<Post> loadPage(int pageNumber){
        return postRepository.findByStatus(PostStatus.ACTIVE ,
                PageRequest.of(pageNumber - 1 , PAGE_SIZE , Sort.by(Sort.Direction.DESC , "id")));
    }

    // 상세 조회. 없거나 삭제된 글이면 POST_NOT_FOUND 예외를 던진다 → 에러 화면(404)이 나온다.
    // 글 내용은 목록과 같은 값이라 PostSummary를 함께 쓴다. (분석 결과와 댓글은 Controller가 각 Service에서 따로 받는다)
    // countView: 조회수로 셀 방문이면 true (사람이 연 것인지는 Controller가 정한다, JM-72).
    // 먼저 1 올린 뒤에 읽어서, 화면에 보이는 숫자에 이번 방문이 들어가게 한다. 읽기만 하던 메서드가 쓰기도 하게 돼서 readOnly를 뺐다.
    @Transactional
    public PostSummary getDetail(Long id , boolean countView){
        if(countView){
            postRepository.incrementViewCount(id , PostStatus.ACTIVE);
        }
        // 분석 기록도 넘겨서 사진을 가릴 글인지(JM-80) 정한다. 화면의 분석 결과 칸은 Controller가 따로 받는다
        return PostSummary.from(findActivePost(id) , foodAnalysisRepository.findById(id).orElse(null) , 0);
    }

    // ---- 앱 (JM-90, 기획서 19.2, 19.3) ----

    // 앱의 피드 한 쪽: 웹 피드(getFeed)와 같은 글, 같은 순서다 (ACTIVE만, 최신순 24개씩. loadPage를 같이 쓴다).
    // 웹과 다른 점 하나: 범위를 넘는 쪽이면 마지막 쪽을 다시 읽지 않고 빈 목록을 준다. 앱은 빈 목록을 보고 그만 받는다.
    // 0이나 음수는 웹처럼 1쪽, 아주 큰 쪽 번호는 DB가 읽을 수 있는 가장 큰 쪽으로 본다 (PageNav.readablePage, 그런 쪽은 빈 목록)
    // 검색어와 필터를 주면 웹의 검색(search)과 필터(getFilteredFeed)와 같은 글을 같은 쿼리, 같은 순서로 준다 (JM-123)
    // 검색어는 웹처럼 다듬고(normalizeQuery) 비면 검색하지 않는다. 웹은 빈 검색어를 피드로 보내고, 앱은 그 피드를 바로 준다
    // total: 조건에 맞는 글의 수 (조건이 없으면 피드의 글 수). 쪽을 나눌 때 이미 세는 값이라 쿼리가 늘지 않는다
    // 카드의 좋아요, 댓글, 조회수(JM-124)는 웹 카드와 같은 값이다. 댓글 수는 웹 피드처럼 이 쪽의 글을 쿼리 한 번으로 센다 (빈 쪽이면 세지 않는다)
    @Transactional(readOnly = true)
    public AppFeedPage getAppFeed(int requestedPage , String rawQuery , FeedFilter filter){
        // 1. 웹과 같은 규칙으로 검색어를 다듬고 쪽 번호를 맞춘다
        String query = normalizeQuery(rawQuery);
        int pageNumber = PageNav.readablePage(requestedPage , PAGE_SIZE);
        // 2. 웹과 같은 쿼리로 한 쪽을 읽는다: 필터가 있으면 검색어와 함께 PostFilterQuery, 검색어만 있으면 검색, 둘 다 없으면 피드
        Page<Post> page;
        if(!filter.isEmpty()){
            String pattern = query.isEmpty() ? null : likePattern(query);
            page = postFilterQuery.find(filter , pattern , PageRequest.of(pageNumber - 1 , PAGE_SIZE));
        }
        else if(!query.isEmpty()){
            page = loadSearch(likePattern(query) , pageNumber);
        }
        else{
            page = loadPage(pageNumber);
        }
        // 3. 카드로 바꾼다 (이 쪽 글들의 분석 기록과 댓글 수는 한 번에 읽는다. 댓글이 없는 글은 지도에 없으므로 0으로 본다)
        List<Post> posts = page.getContent();
        List<Long> postIds = posts.stream().map(Post::getId).toList();
        Map<Long,FoodAnalysis> analyses = analysesOf(postIds);
        Map<Long,Long> commentCounts = commentService.countByPostIds(postIds);
        List<AppPostCard> cards = posts.stream()
                .map(post -> AppPostCard.from(post , analyses.get(post.getId()) , commentCounts.getOrDefault(post.getId() , 0L)))
                .toList();
        return new AppFeedPage(cards , page.getNumber() + 1 , page.getTotalPages() , page.getTotalElements());
    }

    // 앱의 글 상세: 웹 상세 화면과 같은 글(ACTIVE만)과 같은 분석 결과. 없거나 지운 글이면 POST_NOT_FOUND (404)
    // 웹 조회수는 올리지 않는다. 앱에서 연 것은 앱이 따로 recordAppView를 불러 센다 (기획서 19.3)
    @Transactional(readOnly = true)
    public AppPostDetail getAppDetail(Long id){
        return AppPostDetail.from(findActivePost(id) , foodAnalysisService.getView(id));
    }

    // 앱에서 글 상세를 한 번 연 기록을 한 줄 남긴다 (app_post_views). 없거나 지운 글이면 POST_NOT_FOUND (404)
    // 오늘 받을 수 있는 기록 수를 다 썼으면 남기지 않는다 (AppViewDailyLimit). 앱이 할 일은 없으므로 응답은 그대로 둔다
    // agent: 앱 이름표에서 읽은 플랫폼, 빌드, 앱 버전 (모양은 Controller가 먼저 확인한다)
    @Transactional
    public void recordAppView(Long id , AppAgent agent){
        findActivePost(id);
        if(appViewDailyLimit.tryCount()){
            appPostViewRepository.save(new AppPostView(id , agent));
        }
    }

    // 좋아요 1 올리고, 올린 뒤의 수를 돌려준다 (JM-59).
    // UPDATE가 바꾼 행 수가 0이면 그 번호의 ACTIVE 글이 없다는 뜻이다 → POST_NOT_FOUND (없는 글, 삭제된 글)
    @Transactional
    public int like(Long id){
        if(postRepository.incrementLikeCount(id , PostStatus.ACTIVE) == 0){
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
        return findActivePost(id).getLikeCount();
    }

    // 메모 수정 (JM-53, 지인 피드백 7번): 비밀번호가 맞으면 메모만 바꾼다. 사진, 닉네임, 분석 결과, 작성 시각은 그대로다.
    // 메모는 AI 분석에 쓰이지 않으므로 다시 분석하지 않는다.
    // 고친 시각이나 예전 메모는 따로 저장하지 않는다 (저장하는 항목을 늘리지 않는다). 고쳤다는 사실만 로그에 남는다.
    @Transactional
    public void updateMemo(Long id , String memo , String password){
        Post post = findActivePost(id);
        checkPassword(post , password);

        // 값만 바꾸면 메서드가 끝날 때(트랜잭션 종료) JPA가 UPDATE를 실행한다 (변경 감지). 비어 있는 메모는 null로 저장한다.
        post.changeMemo(normalizeMemo(memo));
        log.info("Post memo edited: postId={}" , id);
    }

    // AI 분석을 고쳐서 확정한다 (JM-74, 고쳐 쓰는 AI). 글마다 한 번만 할 수 있다.
    // 글쓴이인지 확인하는 방법이 둘이다.
    // - uploader가 true: 이 글을 방금 올린 브라우저가 보낸 요청이다 (Controller가 세션으로 안다). 비밀번호를 다시 묻지 않는다.
    //   올리자마자 확정하는데 방금 넣은 비밀번호를 또 넣게 하면 번거롭다는 운영자 검토로 넣었다.
    // - 그 밖의 경우(다른 기기, 시간이 지난 뒤): 글을 올릴 때 넣은 비밀번호가 맞아야 한다 (메모 수정, 삭제와 같은 확인)
    // 무엇을 골랐는지 검사하고 합계를 계산하는 일은 FoodAnalysisService가 한다.
    // picks: 음식마다 고른 것 (후보의 순서, 직접 적기, 빼기), amounts: 음식마다 양(g), names: 음식마다 직접 적은 이름
    //
    // 이 메서드에는 @Transactional을 붙이지 않는다: 직접 적은 음식이 있으면 AI의 답을 몇 초 기다리는데,
    // 트랜잭션 안에서 기다리면 그동안 DB 연결을 붙잡고 있게 된다 (create에서 사진 처리를 트랜잭션 밖에 둔 것과 같은 이유).
    // 사진 파일 이름(imageKey)을 넘기는 이유: 직접 적은 음식은 AI가 사진과 이름을 함께 보고 계산한다.
    public void confirmAnalysis(Long id , String password , List<String> picks , List<String> amounts , List<String> names , boolean uploader){
        Post post = findActivePost(id);
        if(!uploader){
            checkPassword(post , password);
        }
        foodAnalysisService.confirm(id , post.getImageKey() , picks , amounts , names);
    }

    // 작성자 삭제: 비밀번호가 맞으면 상태를 DELETED_BY_AUTHOR로 바꾼다. (DB에서 지우지 않는다)
    // 지운 글은 관리자 보관함(JM-132)으로 간다: 피드와 글 화면에는 나오지 않고, 운영자만 보거나 완전히 지울 수 있다.
    // 위치도 완전 삭제할 때까지 남겨 둔다 (JM-132 운영자 결정. 전에는 지울 때 위치를 바로 지웠다, 기획서 5.1절)
    @Transactional
    public void deleteByAuthor(Long id , String password){
        Post post = findActivePost(id);
        checkPassword(post , password);

        // 상태만 바꾸면 메서드가 끝날 때(트랜잭션 종료) JPA가 UPDATE를 실행한다.
        post.deleteByAuthor();
        log.info("Post deleted by author: postId={}" , id);
    }

    // 운영자 삭제 (관리자 화면과 운영자 API). 비밀번호 확인 없이 상태를 DELETED_BY_ADMIN으로 바꾼다.
    // 지운 글은 관리자 보관함(JM-132)으로 가서 되돌리거나 완전히 지울 수 있다. 위치는 완전 삭제할 때까지 남겨 둔다.
    // 운영자 행동은 로그에 남긴다 (기획서 5.1절)
    @Transactional
    public void deleteByAdmin(Long id){
        Post post = findActivePost(id);
        post.deleteByAdmin();
        log.info("Admin deleted post: postId={}" , id);
    }

    // ---- 보관함 (JM-132, 관리자 화면) ----
    // 지운 글은 DB에 그대로 남아 있다 (상태만 바뀐다). 보관함은 그 글을 모아 보여 주고, 되돌리거나 완전히 지운다.

    // 보관함 한 쪽: 운영자가 지운 글과 작성자가 지운 글을 지운 시각이 늦은 순으로 24개씩 (쪽 번호 규칙은 피드와 같다)
    @Transactional(readOnly = true)
    public ArchivePage getArchive(int requestedPage){
        Page<Post> page = loadArchive(PageNav.readablePage(requestedPage , PAGE_SIZE));
        if(!page.hasContent() && page.getTotalPages() > 0){
            page = loadArchive(page.getTotalPages());
        }
        List<Long> postIds = page.getContent().stream().map(Post::getId).toList();
        Map<Long,FoodAnalysis> analyses = analysesOf(postIds);
        Map<Long,Long> commentCounts = commentService.countByPostIds(postIds);
        List<ArchivedPost> posts = page.getContent().stream()
                .map(post -> ArchivedPost.from(post , analyses.get(post.getId()) , commentCounts.getOrDefault(post.getId() , 0L)))
                .toList();
        return new ArchivePage(posts , PageNav.of(page.getNumber() + 1 , page.getTotalPages()) , page.getTotalElements());
    }

    // 지운 시각이 늦은 순, 같으면 번호 큰 순. 지운 시각이 비어 있는 글이 있으면 MySQL은 늦은 순(DESC)에서 맨 뒤에 둔다
    private Page<Post> loadArchive(int pageNumber){
        return postRepository.findByStatusIn(ARCHIVED ,
                PageRequest.of(pageNumber - 1 , PAGE_SIZE , Sort.by(Sort.Direction.DESC , "deletedAt" , "id")));
    }

    // 되돌리기: 운영자가 지운 글을 다시 피드에 보이게 한다. 위치, 댓글, AI 결과는 지울 때 남겨 두었으므로 그대로 다시 보인다.
    // 작성자가 지운 글은 되돌리지 않는다 (POST_NOT_RESTORABLE). 지운 글이 아니거나 없으면 POST_NOT_FOUND. 운영자 행동이라 로그에 남긴다
    @Transactional
    public void restoreByAdmin(Long id){
        Post post = findArchivedPostForUpdate(id);
        if(post.getStatus() != PostStatus.DELETED_BY_ADMIN){
            throw new BusinessException(ErrorCode.POST_NOT_RESTORABLE);
        }
        post.restoreByAdmin();
        log.info("Admin restored post: postId={}" , id);
    }

    // 완전 삭제: 지운 글(운영자가 지운 글, 작성자가 지운 글 모두)을 DB와 사진 저장소에서 아예 지운다. 되돌릴 수 없다. 운영자 행동이라 로그에 남긴다.
    // 지우는 것: 태그, 댓글과 답글, 위치, AI 분석 기록, 글 줄, 사진 파일 셋(큰 사진, 썸네일 600, 작은 썸네일 400)
    // 남기는 것: 조회 기록(page_views, app_post_views). 글 번호와 시각뿐인 통계 숫자라 남긴다
    // 순서: 글과 분석 기록을 잠그고 → AI 일이 돌고 있으면 멈추고 → DB의 줄을 지우고 → 사진 파일을 지운다. 모두 한 트랜잭션이다.
    // - DB를 먼저 지우는 이유: 줄을 지우다 실패하면(예상하지 못한 외래 키 등) 사진은 아직 그대로라 아무것도 바뀌지 않는다
    // - 사진 지우기가 실패하면(S3 권한이 없을 때 등) 예외로 트랜잭션이 되돌아가 DB의 줄이 모두 돌아온다 → 글은 보관함에 그대로 있고 다시 누를 수 있다.
    //   사진 셋 가운데 앞의 것을 이미 지웠다면 그 사진만 빠진 채 남는다. 다시 누르면 없는 파일 지우기는 성공으로 넘어가서 끝까지 지워진다
    @Transactional
    public void purgeByAdmin(Long id){
        Post post = findArchivedPostForUpdate(id);
        FoodAnalysis analysis = foodAnalysisRepository.findByIdForUpdate(id).orElse(null);
        if(analysis != null && analysis.isAiWorkRunning(Instant.now().minus(FoodAnalysisService.CLAIM_STALE_AFTER))){
            throw new BusinessException(ErrorCode.POST_AI_WORKING);
        }
        // 외래 키로 글을 가리키는 줄(위치, 분석 기록)을 글보다 먼저 지운다. 태그와 댓글은 글 번호만 들고 있다
        postTagRepository.deleteByPostId(id);
        int comments = commentService.purgeAllOfPost(id);
        postLocationRepository.purgeByPostId(id);
        foodAnalysisRepository.purgeByPostId(id);
        if(postRepository.purgeDeleted(id , PostStatus.ACTIVE) == 0){
            // 글을 잠근 뒤라 일어나지 않아야 한다. 그래도 글이 되살아났거나 없어졌으면 예외로 위의 지우기까지 모두 되돌린다
            throw new BusinessException(ErrorCode.POST_NOT_FOUND);
        }
        deletePhotos(post);
        log.info("Admin purged post: postId={}, status={}, comments={}" , id , post.getStatus() , comments);
    }

    // 완전 삭제할 글의 사진 파일 셋을 지운다. 하나라도 지우지 못하면 PHOTO_DELETE_FAILED (트랜잭션이 되돌아간다).
    // 에러로 남긴다: 대개 서버의 S3 권한 문제라 운영자가 알아야 한다 (에러 경보 메일이 간다)
    private void deletePhotos(Post post){
        try{
            imageStorage.delete(post.getImageKey());
            imageStorage.delete(post.getThumbnailKey());
            if(post.getSmallThumbnailKey() != null){
                imageStorage.delete(post.getSmallThumbnailKey());
            }
        }catch(RuntimeException e){
            log.error("Photo delete failed, purge rolled back: postId={}" , post.getId() , e);
            throw new BusinessException(ErrorCode.PHOTO_DELETE_FAILED);
        }
    }

    // 보관함의 글 하나를 잠그고 찾는다 (되돌리기와 완전 삭제가 같이 쓴다). 지운 글이 아니거나 없으면 POST_NOT_FOUND
    private Post findArchivedPostForUpdate(Long id){
        return postRepository.findByIdForUpdate(id)
                .filter(post -> post.getStatus() != PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }

    // 사진 검토의 "올리기" (JM-80, 관리자 화면과 운영자 API): 가렸던 사진을 피드와 글 화면에 보이게 한다.
    // 가린 글이 아니면(음식으로 본 글, 이미 올린 글) POST_NOT_HELD. 운영자 행동이라 로그에 남긴다
    @Transactional
    public void approvePhotoByAdmin(Long id){
        Post post = findActivePost(id);
        AnalysisStatus analysisStatus = foodAnalysisRepository.findById(id).map(FoodAnalysis::getStatus).orElse(null);
        if(!post.isPhotoHeld(analysisStatus)){
            throw new BusinessException(ErrorCode.POST_NOT_HELD);
        }
        post.approvePhoto();
        log.info("Admin approved held photo: postId={}" , id);
    }

    // ACTIVE인 글만 찾고, 없으면 POST_NOT_FOUND 예외를 던진다.
    // orElseThrow: Optional이 비어 있으면 괄호 안에서 만든 예외를 던지고, 있으면 꺼낸 값을 돌려준다.
    private Post findActivePost(Long id){
        return postRepository.findByIdAndStatus(id , PostStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(ErrorCode.POST_NOT_FOUND));
    }

    // 글을 올릴 때 넣은 비밀번호와 맞는지 확인한다 (삭제와 메모 수정이 함께 쓴다). 틀리면 INVALID_PASSWORD 예외
    // matches(입력한 비밀번호, 저장된 해시): 입력값을 같은 방식으로 해시해서 저장된 해시와 같은지 비교한다.
    private void checkPassword(Post post , String password){
        if(!passwordEncoder.matches(password , post.getPasswordHash())){
            // 비밀번호 실패는 로그로 남긴다 (기획서 5절). 입력한 비밀번호 자체는 절대 로그에 남기지 않는다.
            log.warn("Password mismatch: postId={}" , post.getId());
            throw new BusinessException(ErrorCode.INVALID_PASSWORD);
        }
    }

    // 메모가 비어 있거나 공백뿐이면 null로 저장한다 (화면에서 "메모 없음"을 쉽게 구분하려고)
    private String normalizeMemo(String memo){
        if(memo == null || memo.isBlank()){
            return null;
        }
        return memo.strip();
    }
}
