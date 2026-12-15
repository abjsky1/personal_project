package backend.post.controller;

import java.net.URI;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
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
import backend.member.model.dto.LoginMember;
import backend.member.web.AppLoginReader;
import backend.member.web.MemberNicknames;
import backend.post.model.dto.AppFeedPage;
import backend.post.model.dto.AppPostCreated;
import backend.post.model.dto.AppPostDetail;
import backend.post.model.dto.AppTagCatalog;
import backend.post.model.dto.FeedFilter;
import backend.post.model.dto.PostCreateForm;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 앱이 부르는 글 API (JM-90, 기획서 19.2). 웹 화면과 같은 글을 JSON으로 준다. 에러도 JSON이다 (ApiExceptionHandler)
// 읽기 셋(피드와 검색, 글 하나, 태그 목록), 앱 조회 기록, 글 올리기(JM-130)다.
// 앱에 로그인한 회원은 머리글 Authorization: Bearer로 로그인 값을 싣는다 (JM-136, AppLoginReader): 글 올리기는 회원의 글이 되고, 글 하나는 자기 글을 알려 준다
// 글 고치기(메모 수정, 글 삭제, 칼로리 확정)는 PostEditApiController에 있다 (JM-135)
// 웹의 숫자에는 섞이지 않는다 (기획서 19.3): 방문 수(JM-86)와 사용자 흐름(JM-92)은 /api/**를 세지 않고(VisitConfig),
// 웹 조회수(JM-72)는 HTML 상세 화면(PostController.detail)에서만 오른다
@RestController
@RequiredArgsConstructor
public class PostApiController {

    private final PostService postService;
    private final MemberNicknames memberNicknames;
    private final AppLoginReader appLoginReader;
    private final Validator validator;

    // 앱의 글 올리기 (JM-130, 기획서 19.2). 웹 글쓰기 폼(PostController.create)과 같은 칸, 같은 검사, 같은 저장(PostService.create)이다
    // 보내는 값(multipart): image(사진. 같은 이름으로 4장까지 보낼 수 있다, JM-56. 앱도 고른 차례대로 4장까지 보낸다, JM-152), nickname, password, memo(선택), locationConsent(선택, true면 위치와 촬영 시각 제공에 동의),
    // confirmMode(선택, AUTO 또는 USER, 없으면 AUTO). 앱은 사진 올리기 화면의 "칼로리 확정 방식"에서 고른 값을 보낸다 (JM-135, 웹 글쓰기와 같은 두 가지)
    // 회원 (JM-136): 로그인 값을 실으면 그 회원의 글이 된다. 닉네임과 비밀번호는 보내지 않는다 (보내도 보지 않는다, 웹의 회원 글쓰기와 같다).
    //   끼니(meal, 예: LUNCH)와 먹은 날(eatenOn, 예: 2026-12-09), 공개(visibility, PUBLIC 또는 PRIVATE)는 웹 글쓰기와 같은 칸이다 (JM-143부터 앱이 보낸다).
    //   끼니와 먹은 날을 보내지 않으면 (JM-143 전의 앱) 서버가 올린 때로 정하고 (PostService.chosenMealDay), 공개를 보내지 않으면 모두에게 공개다.
    //   로그인 값이 끝났거나 틀리면 401 LOGIN_EXPIRED이고 글을 저장하지 않는다 (앱은 다시 로그인하라고 알린다)
    // 성공: 201과 올린 글의 번호 {"id":N}, Location 머리글에 그 글의 앱 주소. 분석은 웹처럼 뒤에서 돈다 (앱은 상세에서 끝났는지 묻는다)
    // 칸 검사(웹 폼과 같은 규칙과 문구, 사진 없음, 회원이 쓰는 닉네임)와 사진 검사(사진이 아님, 해상도가 너무 큼, 펼치면 너무 큼)에
    // 걸리면 400과 칸마다의 문구 (FieldErrorResponse. 사진 검사의 문구는 사진 칸 image에 단다, 웹 화면과 같다)
    // 횟수 제한은 웹과 같은 UploadRateLimitInterceptor다 (RateLimitConfig, 걸리면 429). 앱은 쿠키를 쓰지 않아서
    // 쿠키를 막은 브라우저처럼 브라우저마다의 한도는 걸리지 않고, IP와 서비스 전체의 하루 상한이 걸린다
    // 사진은 한 장에 10MB, 요청 전체는 41MB까지다 (웹과 같은 multipart 한도, 넘으면 413 FILE_TOO_LARGE. 4장이 되며 11MB에서 올렸다, JM-56). 앱 API의 64KB 본문 한도에서는 뺐다 (ApiBodyLimitConfig)
    // consumes: multipart로 보낸 요청만 받는다. JSON 같은 다른 본문은 본문을 읽기 전에 415
    @PostMapping(value = "/api/posts" , consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    // @Valid: 묶음 없는 규칙(메모 300자)만 검사한다. 비회원 규칙(Guest, 닉네임과 비밀번호)은 비회원일 때만 아래에서 검사한다 (웹 글쓰기와 같다, JM-136)
    public ResponseEntity<Object> create(@Valid @ModelAttribute PostCreateForm form ,
            BindingResult bindingResult ,
            HttpServletRequest request){
        // 웹 글쓰기와 달리 올리기 열쇠(JM-131)는 그대로 둔다: 앱이 답을 받지 못해 다시 보낸 같은 올리기를 알아보는 데 쓴다
        LoginMember member = appLoginReader.memberOf(request);
        PostImageField.rejectIfMissing(form.photos() , bindingResult);
        if(member == null){
            // 닉네임과 비밀번호 칸의 규칙 (PostCreateForm.Guest). SpringValidatorAdapter: 검사 결과를 BindingResult에 담아 주는 어댑터
            new SpringValidatorAdapter(validator).validate(form , bindingResult , PostCreateForm.Guest.class);
            // 비회원은 회원이 쓰는 닉네임을 쓰지 못한다. 이 주소는 쿠키로 로그인을 보지 않아서(LoginMemberInterceptor가 /api/**를 건너뛴다)
            // 회원의 닉네임은 늘 막힌다. 회원은 로그인 값을 실어 회원의 글로 올린다 (댓글 쓰기 API와 같다)
            memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
        }
        else{
            // 끼니와 먹은 날 (JM-51): 보냈는데 틀린 값이면 그 칸의 문구. 보내지 않으면 서버가 올린 때로 정한다
            MealFields.rejectIfInvalid(form.getMeal() , form.getEatenOn() , bindingResult);
        }
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }

        Long postId;
        try{
            postId = postService.create(form , member);
        }catch(BusinessException e){
            // 회원으로 올리는 사이(사진 처리의 몇 초) 다른 기기에서 탈퇴했으면 글을 저장하지 않고 FORM_EXPIRED가 난다 (PostService.memberPost).
            // 그 문구는 웹 화면(쿠키)에 맞춘 말이라, 앱에는 로그인이 끝났다고 답한다: 앱은 기기에 둔 로그인 값을 지운다 (JM-136 검토)
            if(member != null && e.getErrorCode() == ErrorCode.FORM_EXPIRED){
                throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
            }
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
    // 로그인 값을 실으면 자기 글인지(mine) 알려 준다 (JM-136). 끝난 로그인 값은 막지 않고 비회원으로 본다 (읽기라서, AppLoginReader.viewerIdOf)
    // 로그인한 회원이 받은 답은 no-store: 그 회원에게만 맞는 답(mine, 나만 보기 글)이 중간의 캐시나 기기에 남지 않게 (웹 상세가 글쓴이에게 주는 답과 같다, JM-136 검토)
    @GetMapping("/api/posts/{id}")
    public ResponseEntity<AppPostDetail> detail(@PathVariable Long id , HttpServletRequest request){
        Long viewerId = appLoginReader.viewerIdOf(request);
        AppPostDetail detail = postService.getAppDetail(id , viewerId);
        if(viewerId != null){
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(detail);
        }
        return ResponseEntity.ok(detail);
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
