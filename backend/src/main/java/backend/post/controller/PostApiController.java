package backend.post.controller;

import java.net.URI;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.common.web.AppAgent;
import backend.member.web.MemberNicknames;
import backend.post.model.dto.AppFeedPage;
import backend.post.model.dto.AppPostCreated;
import backend.post.model.dto.AppPostDetail;
import backend.post.model.dto.AppTagCatalog;
import backend.post.model.dto.FeedFilter;
import backend.post.model.dto.PostCreateForm;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.groups.Default;
import lombok.RequiredArgsConstructor;

// 앱이 부르는 글 API (JM-90, 기획서 19.2). 웹 화면과 같은 글을 JSON으로 준다. 에러도 JSON이다 (ApiExceptionHandler)
// 로그인은 없다 (앱의 로그인은 회원제를 정할 때 함께 정한다). 읽기 셋(피드와 검색, 글 하나, 태그 목록), 앱 조회 기록, 글 올리기(JM-130)다.
// 글 고치기(메모 수정, 글 삭제, 칼로리 확정)는 PostEditApiController에 있다 (JM-135)
// 웹의 숫자에는 섞이지 않는다 (기획서 19.3): 방문 수(JM-86)와 사용자 흐름(JM-92)은 /api/**를 세지 않고(VisitConfig),
// 웹 조회수(JM-72)는 HTML 상세 화면(PostController.detail)에서만 오른다
@RestController
@RequiredArgsConstructor
public class PostApiController {

    private final PostService postService;
    private final MemberNicknames memberNicknames;

    // 앱의 글 올리기 (JM-130, 기획서 19.2). 웹 글쓰기 폼(PostController.create)과 같은 칸, 같은 검사, 같은 저장(PostService.create)이다
    // 보내는 값(multipart): image(사진), nickname, password, memo(선택), locationConsent(선택, true면 위치와 촬영 시각 제공에 동의),
    // confirmMode(선택, AUTO 또는 USER, 없으면 AUTO). 앱은 사진 올리기 화면의 "칼로리 확정 방식"에서 고른 값을 보낸다 (JM-135, 웹 글쓰기와 같은 두 가지)
    // 성공: 201과 올린 글의 번호 {"id":N}, Location 머리글에 그 글의 앱 주소. 분석은 웹처럼 뒤에서 돈다 (앱은 상세에서 끝났는지 묻는다)
    // 칸 검사(웹 폼과 같은 규칙과 문구, 사진 없음, 회원이 쓰는 닉네임)와 사진 검사(사진이 아님, 해상도가 너무 큼, 펼치면 너무 큼)에
    // 걸리면 400과 칸마다의 문구 (FieldErrorResponse. 사진 검사의 문구는 사진 칸 image에 단다, 웹 화면과 같다)
    // 횟수 제한은 웹과 같은 UploadRateLimitInterceptor다 (RateLimitConfig, 걸리면 429). 앱은 쿠키를 쓰지 않아서
    // 쿠키를 막은 브라우저처럼 브라우저마다의 한도는 걸리지 않고, IP와 서비스 전체의 하루 상한이 걸린다
    // 사진은 10MB, 요청 전체는 11MB까지다 (웹과 같은 multipart 한도, 넘으면 413 FILE_TOO_LARGE). 앱 API의 64KB 본문 한도에서는 뺐다 (ApiBodyLimitConfig)
    // consumes: multipart로 보낸 요청만 받는다. JSON 같은 다른 본문은 본문을 읽기 전에 415
    @PostMapping(value = "/api/posts" , consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    // @Validated(묶음들): 묶음 없는 규칙(Default, 메모)과 비회원 규칙(Guest, 닉네임과 비밀번호)을 함께 검사한다. 앱은 비회원뿐이다 (JM-115)
    public ResponseEntity<Object> create(@Validated({Default.class, PostCreateForm.Guest.class}) @ModelAttribute PostCreateForm form ,
            BindingResult bindingResult ,
            HttpServletRequest request){
        PostImageField.rejectIfMissing(form.getImage() , bindingResult);
        // 이 주소는 로그인을 보지 않아서(LoginMemberInterceptor가 /api/**를 건너뛴다) 회원의 닉네임은 늘 막힌다.
        // 앱에는 아직 로그인이 없으니 웹의 비회원과 같다 (댓글 쓰기 API와 같다)
        memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }

        Long postId;
        try{
            postId = postService.create(form);
        }catch(BusinessException e){
            // 사진 검사에 걸린 이유는 사진 칸의 문구로 준다. 그 밖의 오류는 그대로 던져 오류 JSON이 된다 (ApiExceptionHandler)
            if(!PostImageField.reject(e , bindingResult)){
                throw e;
            }
            return FieldErrorResponse.badRequest(bindingResult);
        }
        // created(주소): 201과 Location 머리글
        // contentType(JSON): 답의 형식을 미리 정해, 요청의 Accept에 JSON이 없어도 JSON으로 답한다 (오류 JSON과 같다, ApiExceptionHandler.json)
        // 정해 두지 않으면 그런 요청은 글을 저장하고 분석을 시작한 뒤에 406이 되고, 다시 보내면 같은 글이 둘 올라간다 (JM-130 검토)
        return ResponseEntity.created(URI.create("/api/posts/" + postId)).contentType(MediaType.APPLICATION_JSON)
                .body(new AppPostCreated(postId));
    }

    // 피드 한 쪽. ?page=N (없으면 1쪽, 숫자가 아니면 400). 마지막 쪽 뒤의 번호는 빈 목록이다
    // 검색과 필터 (JM-123): ?q=검색어&tag=KOREAN&tag=SPICY&kcalMin=400&kcalMax=800. 웹의 /search와 /?tag=... 와 같은 값을 같은 규칙으로 읽는다
    // (모르는 태그와 범위 밖의 칼로리는 버리고, 빈칸뿐인 검색어는 검색하지 않는다: FeedFilter.of, PostService.normalizeQuery)
    @GetMapping("/api/posts")
    public AppFeedPage feed(@RequestParam(defaultValue = "1") int page ,
            @RequestParam(required = false) String q ,
            @RequestParam(required = false) List<String> tag ,
            @RequestParam(required = false) String kcalMin ,
            @RequestParam(required = false) String kcalMax){
        return postService.getAppFeed(page , q , FeedFilter.of(tag , kcalMin , kcalMax));
    }

    // 필터 판의 재료: 태그 묶음과 태그, 칼로리 범위의 단위와 끝 (JM-123)
    // 웹의 필터 창과 같은 묶음, 같은 순서, 같은 이름이다. 태그를 더하거나 이름을 바꿔도 앱을 다시 내지 않게 서버가 알려 준다 (운영자 결정 12-03)
    @GetMapping("/api/tags")
    public AppTagCatalog tags(){
        return AppTagCatalog.current();
    }

    // 글 하나. 없거나 지운 글이면 404 POST_NOT_FOUND
    @GetMapping("/api/posts/{id}")
    public AppPostDetail detail(@PathVariable Long id){
        return postService.getAppDetail(id);
    }

    // 앱에서 글 상세를 한 번 열었다는 기록. 앱은 상세 화면을 처음 열 때만 부른다 (새로 고침은 세지 않는다)
    // 응답 내용은 없다(204). 이름표를 먼저 본다: 앱 이름표(User-Agent)가 없거나 모양이 다르면 글이 없어도 400 INVALID_APP_AGENT,
    // 이름표가 맞고 없거나 지운 글이면 404
    // 하루에 받는 기록 수에 상한이 있다 (AppViewDailyLimit, 사용자 흐름 기록과 같은 방식. 공지의 기록과 따로 센다). 넘은 기록은 남기지 않고 응답은 그대로 204다.
    // 글마다의 횟수 제한(좋아요의 LikeRateLimiter)은 두지 않는다: 사용자에게 보이는 숫자가 아니라 운영자가 참고하는 기록이다
    @PostMapping("/api/posts/{id}/app-view")
    public ResponseEntity<Void> appView(@PathVariable Long id ,
            @RequestHeader(value = HttpHeaders.USER_AGENT , required = false) String userAgent){
        AppAgent agent = AppAgent.parse(userAgent).orElseThrow(() -> new BusinessException(ErrorCode.INVALID_APP_AGENT));
        postService.recordAppView(id , agent);
        return ResponseEntity.noContent().build();
    }
}
