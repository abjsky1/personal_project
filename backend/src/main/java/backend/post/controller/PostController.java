package backend.post.controller;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.analysis.model.entity.ConfirmMode;
import backend.analysis.service.FoodAnalysisService;
import backend.body.service.BodyService;
import backend.comment.model.dto.CommentCreateForm;
import backend.comment.service.CommentService;
import backend.common.GuestPasswords;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.web.Visitors;
import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.MemberFormToken;
import backend.member.web.MemberNicknames;
import backend.post.model.dto.FeedFilter;
import backend.post.model.dto.FilterView;
import backend.post.model.dto.PostCreateForm;
import backend.post.model.dto.PostMemoForm;
import backend.post.model.dto.PostSummary;
import backend.post.model.dto.SearchResult;
import backend.post.model.entity.Meal;
import backend.post.model.entity.PostVisibility;
import backend.post.model.vo.MealDay;
import backend.post.service.FirstPageFeed;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

// 게시글 화면을 담당하는 Controller
// @Controller: 메서드가 돌려준 문자열을 JSP 이름으로 보고 그 화면을 보여 준다.
// (앞뒤에 prefix, suffix가 붙는다: "posts/list" → /WEB-INF/views/posts/list.jsp)
// @RequiredArgsConstructor(Lombok): final 필드(postService)를 받는 생성자를 자동으로 만들어, Spring이 PostService를 넣어 준다.
@Controller
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;
    private final FoodAnalysisService foodAnalysisService;
    private final CommentService commentService;
    private final MemberNicknames memberNicknames;
    private final BodyService bodyService;
    // 첫 화면(필터 없는 피드 1쪽)을 잠깐 들고 있는 곳 (JM-158). 매분 0초에 운영 DB가 멈춰도 첫 화면은 늦지 않게
    private final FirstPageFeed firstPageFeed;
    // 비회원의 글에만 거는 규칙(닉네임, 비밀번호)을 따로 검사할 때 쓴다 (PostCreateForm.Guest, JM-115)
    private final Validator validator;

    // 세션에 넣어 두는 값의 이름: 이 브라우저가 "내가 보고 확정"으로 올린 글의 번호들 (JM-74).
    // 세션 = 서버가 브라우저마다 따로 들고 있는 작은 보관함. 브라우저에는 보관함 번호(세션 쿠키)만 있고 내용은 서버에 있다.
    // 30분 동안 요청이 없거나 브라우저를 닫으면 사라지고, 서버를 다시 켜도(배포) 사라진다. 그 뒤에는 비밀번호로 확인한다.
    private static final String UPLOADED_POSTS = "uploadedPosts";

    // 확정 칸으로 돌아가 고쳐서 다시 보낼 수 있는 에러들 (JM-74). 여기에 없는 에러(글 없음, 이미 확정한 글 등)는 에러 화면으로 간다.
    // 비밀번호를 너무 많이 틀렸거나 차례가 오지 않은 것(JM-141)도 틀린 비밀번호처럼 칸 아래에 문구로 보여 준다
    private static final Set<ErrorCode> CONFIRM_FORM_ERRORS = EnumSet.of(
            ErrorCode.INVALID_PASSWORD , ErrorCode.TOO_MANY_PASSWORD_TRIES , ErrorCode.PASSWORD_CHECK_BUSY ,
            ErrorCode.INVALID_CONFIRMATION , ErrorCode.CONFIRMATION_TOO_LARGE ,
            ErrorCode.TYPED_ALREADY_USED , ErrorCode.TYPED_NOT_FOOD , ErrorCode.TYPED_AI_FAILED , ErrorCode.TYPED_AI_UNAVAILABLE);

    // 확정 칸에 다시 채워 줄 값의 모양: 고른 것(후보의 순서, typed, -1), 양(숫자 또는 빈칸), 직접 적은 이름(한 줄, 30자까지)
    private static final Pattern PICK_PATTERN = Pattern.compile("\\d{1,2}|typed|-1");
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(\\d{1,5}(\\.\\d{1,2})?)?");
    private static final Pattern NAME_PATTERN = Pattern.compile(".{0,30}");
    // 다시 채워 줄 값의 개수 상한 (사진 한 장의 음식 수는 이보다 훨씬 적다)
    private static final int MAX_REFILL = 50;

    // 첫 화면 = 게시글 목록 (쪽 번호 방식, JM-57)
    // @RequestParam(defaultValue = "1"): 주소의 ?page=값 을 받는다. 없으면 1쪽. 숫자가 아니면 400 에러 화면
    // Model: JSP로 넘겨줄 값을 담는 상자. 여기서 넣은 "feed"를 JSP에서 ${feed}로 꺼낸다.
    // 피드 필터 (JM-83): ?tag=KOREAN&tag=SPICY&kcalMin=400&kcalMax=800 처럼 고른 태그와 칼로리 범위. 없으면 지금까지의 피드 그대로다.
    // tag는 List로 받는다 (같은 이름이 여러 번 온다). 모르는 값은 FeedFilter가 버린다
    // 로그인한 회원이면 첫 쪽 맨 위에 "오늘 지금까지 n kcal" 한 줄 (JM-116). 본인의 기록이라 이 화면을 브라우저에 남기지 않는다
    @GetMapping("/")
    public String list(@RequestParam(defaultValue = "1") int page ,
            @RequestParam(required = false) List<String> tag ,
            @RequestParam(required = false) String kcalMin ,
            @RequestParam(required = false) String kcalMax ,
            HttpServletRequest request ,
            HttpServletResponse response ,
            Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me != null){
            response.setHeader(HttpHeaders.CACHE_CONTROL , CacheControl.noStore().getHeaderValue());
            if(page == 1){
                model.addAttribute("todayLine" , bodyService.todayLine(me.id()));
            }
        }
        FeedFilter filter = FeedFilter.of(tag , kcalMin , kcalMax);
        if(filter.isEmpty()){
            // 1쪽은 들고 있는 것을 쓴다 (JM-158, FirstPageFeed). 2쪽부터는 그대로 DB에서 읽는다
            model.addAttribute("feed" , page == 1 ? firstPageFeed.get() : postService.getFeed(page));
        }
        else{
            SearchResult result = postService.getFilteredFeed(filter , page);
            model.addAttribute("feed" , result.feed());
            model.addAttribute("total" , result.total());
        }
        addFilter(model , filter , "/?");
        return "posts/list";
    }

    // 검색 (JM-52): 닉네임이나 음식 이름으로 찾은 글. 화면은 피드와 같은 posts/list.jsp를 쓰고, query가 있으면 검색 결과로 그린다.
    // 주소를 피드(/)와 나눈 이유: 방문 기록(JM-92)과 nginx 기록에서 검색을 피드와 따로 셀 수 있다 (화면 이름 SEARCH)
    // - 검색어가 없거나 빈칸뿐이면 피드로 보낸다 (검색 칸을 비운 채 찾기를 누른 경우). 고른 필터는 그대로 싣는다
    // - searchParam: 주소에 넣을 검색어. URL 글자로 바꿔 둔다 (라면 → %EB%9D%BC%EB%A9%B4, 빈칸 → +)
    // - 필터(JM-83)도 함께 받는다: 검색어와 필터가 모두 맞는 글
    @GetMapping("/search")
    public String search(@RequestParam(required = false) String q , @RequestParam(defaultValue = "1") int page ,
            @RequestParam(required = false) List<String> tag ,
            @RequestParam(required = false) String kcalMin ,
            @RequestParam(required = false) String kcalMax ,
            Model model){
        FeedFilter filter = FeedFilter.of(tag , kcalMin , kcalMax);
        String query = PostService.normalizeQuery(q);
        if(query.isEmpty()){
            return filter.isEmpty() ? "redirect:/" : "redirect:/?" + filter.query();
        }
        SearchResult result = postService.search(query , filter , page);
        String searchParam = URLEncoder.encode(query , StandardCharsets.UTF_8);
        model.addAttribute("feed" , result.feed());
        model.addAttribute("total" , result.total());
        model.addAttribute("query" , query);
        model.addAttribute("searchParam" , searchParam);
        addFilter(model , filter , "/search?q=" + searchParam + "&");
        return "posts/list";
    }

    // 필터 창의 재료, 고른 필터, 쪽 번호 줄의 주소 앞부분 (pagerBase: HTML 안에 그대로 넣으므로 &를 &amp;로 적는다)
    // clearFilterUrl: 결과 줄의 "필터 지우기" (검색이면 검색어만 남긴 주소, 피드면 첫 화면)
    private void addFilter(Model model , FeedFilter filter , String base){
        String query = filter.query();
        String pagerBase = (base + (query.isEmpty() ? "" : query + "&") + "page=").replace("&" , "&amp;");
        model.addAttribute("filter" , FilterView.of(filter));
        model.addAttribute("filtered" , !filter.isEmpty());
        model.addAttribute("pagerBase" , pagerBase);
        model.addAttribute("clearFilterUrl" , base.equals("/?") ? "/" : base.substring(0 , base.length() - 1));
    }

    // 글쓰기 화면
    // 빈 form 객체를 넘겨 두면, JSP의 입력칸들이 이 객체와 연결된다.
    // 로그인한 회원이면 닉네임과 비밀번호 칸 대신 공개와 나만 보기를 고른다 (JM-115). 그 form에 넣을 CSRF 값도 준비한다
    // 회원이면 끼니와 먹은 날을 지금 시각으로 미리 골라 둔다 (JM-51). 사진을 고르면 화면의 script가 사진의 찍은 시각으로 다시 고른다
    @GetMapping("/posts/new")
    public String newForm(Model model , HttpServletRequest request , HttpServletResponse response){
        PostCreateForm form = new PostCreateForm();
        if(LoginMemberInterceptor.loginMemberOf(request) != null){
            MealDay guess = MealDay.guess(Instant.now());
            form.setMeal(guess.meal().name());
            form.setEatenOn(guess.eatenOn().toString());
            addMealChoices(model);
        }
        model.addAttribute("form" , form);
        issueFormTokenIfMember(request , response);
        return "posts/new";
    }

    // 글쓰기 form 제출
    // @ModelAttribute("form"): form에서 보낸 값을 PostCreateForm에 채운다. ("form"은 JSP에서 쓰는 이름)
    // @Valid: PostCreateForm에 적어 둔 규칙(@NotBlank, @Size)으로 검사한다.
    // BindingResult: 검사 결과(어긋난 칸과 메시지)를 담는다. 반드시 @Valid 붙은 값 바로 뒤에 둬야 한다.
    // 회원이면 (JM-115) 로그인한 닉네임으로 올리고 비밀번호가 없다. 닉네임과 비밀번호 칸의 검사는 비회원일 때만 한다
    @PostMapping("/posts")
    public String create(@Valid @ModelAttribute("form") PostCreateForm form , BindingResult bindingResult , HttpServletRequest request ,
            HttpServletResponse response , Model model){
        // 웹 글쓰기는 올리기 열쇠(JM-131, 앱이 보낸다)를 쓰지 않는다. 손으로 만든 요청이 실어 와도 버린다 (JM-131 검토)
        // → 남의 글의 열쇠로 그 글의 번호를 받아, 아래에서 이 브라우저가 올린 글로 적는 일이 없다. 웹은 늘 새 글이다
        // (모양이 틀린 열쇠는 위의 검사에 걸려 글쓰기 화면이 다시 나온다. 화면에 열쇠 칸이 없어 문구는 보이지 않는다)
        form.setUploadKey(null);
        LoginMember member = formMember(request);
        // 사진을 골랐는지 (앱의 글 올리기 API와 같은 검사, PostImageField)
        PostImageField.rejectIfMissing(form.photos() , bindingResult);
        if(member == null){
            // 닉네임과 비밀번호 칸의 규칙 (PostCreateForm.Guest). SpringValidatorAdapter: 검사 결과를 BindingResult에 담아 주는 어댑터
            new SpringValidatorAdapter(validator).validate(form , bindingResult , PostCreateForm.Guest.class);
            // 비회원은 회원이 쓰는 닉네임을 쓰지 못한다 (JM-114)
            memberNicknames.rejectIfMemberNickname(form.getNickname() , request , bindingResult);
        }
        else{
            // 끼니와 먹은 날 (JM-51): 틀린 값이면 그 칸 아래에 문구
            MealFields.rejectIfInvalid(form.getMeal() , form.getEatenOn() , bindingResult);
            addMealChoices(model);
            // 검사에 걸려 다시 보여 줄 때: 칸에 회원이 보낸 끼니와 날짜가 있으니 화면의 script가 사진의 시각으로 바꾸지 않게 (posts/new.jsp)
            model.addAttribute("mealKept" , true);
        }

        // 어긋난 칸이 있으면 저장하지 않고 글쓰기 화면을 다시 보여 준다. (입력한 닉네임, 메모는 그대로 남고, 각 칸 아래에 메시지가 나온다)
        // 사진 칸은 브라우저 보안 규칙 때문에 다시 채울 수 없어서 사진은 다시 골라야 한다.
        if(bindingResult.hasErrors()){
            issueFormTokenIfMember(request , response);
            return "posts/new";
        }

        Long postId;
        try{
            postId = postService.create(form , member);
        }catch(BusinessException e){
            // 사진 검사에 걸린 경우(진짜 사진이 아님, 해상도가 너무 큼, 펼치면 너무 큼)는 에러 화면 대신 글쓰기 화면의 사진 칸 아래에 메시지를 보여 준다.
            // 그 밖의 에러는 그대로 던져서 에러 화면으로 보낸다. (앱의 글 올리기 API와 같은 검사, PostImageField)
            if(!PostImageField.reject(e , bindingResult)){
                throw e;
            }
            issueFormTokenIfMember(request , response);
            return "posts/new";
        }

        // "내가 보고 확정"으로 올린 글은 이 브라우저가 올렸다는 것을 세션에 적어 둔다 (JM-74).
        // → 올린 직후에는 확정 칸이 펼쳐져서 나오고, 비밀번호를 다시 넣지 않고 확정할 수 있다.
        // 회원의 글은 로그인으로 확인하므로 적지 않는다 (JM-115)
        if(member == null && form.getConfirmMode() == ConfirmMode.USER){
            rememberUploader(request.getSession() , postId);
        }

        // redirect: 저장 후 방금 올린 글의 상세 주소로 이동하라고 브라우저에 알린다. 거기서 분석 결과가 뜨는 것을 바로 볼 수 있다.
        // 화면을 바로 보여 주지 않고 이동시키는 이유: 새로고침을 눌렀을 때 같은 글이 한 번 더 저장되는 것을 막는다.
        return "redirect:/posts/" + postId;
    }

    // 상세 화면
    // @PathVariable: 주소 안의 {id} 자리 값을 받는다. (/posts/3 → id = 3)
    // 없거나 삭제된 글이면 Service가 POST_NOT_FOUND 예외를 던지고, PageExceptionHandler가 에러 화면(404)을 보여 준다.
    // commentCursor: 댓글 "더 보기"를 눌렀을 때 이어서 볼 위치 (없으면 첫 댓글부터)
    // @RequestHeader: 요청 머리말의 값을 받는다. User-Agent = 브라우저 종류, Referer = 바로 앞 화면의 주소 (둘 다 없을 수 있다)
    // → 이번에 연 것을 조회수로 셀지 정하는 데 쓴다 (아래 countsAsView, JM-72)
    // 나만 보기 글(JM-115)은 글쓴 회원에게만 보이고, 남에게는 없는 글처럼 404다 (PostService.getDetail)
    // owner: 보는 사람이 이 글을 쓴 회원인지. 그러면 비밀번호 칸 없이 메모 수정, 확정, 삭제, 공개 바꾸기를 보여 준다
    @GetMapping("/posts/{id}")
    public String detail(@PathVariable Long id , @RequestParam(required = false) Long commentCursor ,
            @RequestHeader(value = HttpHeaders.USER_AGENT , required = false) String userAgent ,
            @RequestHeader(value = HttpHeaders.REFERER , required = false) String referer , HttpServletRequest request ,
            HttpServletResponse response , Model model){
        Long viewerId = viewerIdOf(request);
        PostSummary post = postService.getDetail(id , countsAsView(id , userAgent , referer) , viewerId);
        boolean owner = post.isOwnedBy(viewerId);
        model.addAttribute("post" , post);
        model.addAttribute("owner" , owner);
        if(owner){
            // 끼니와 날짜 고치기 칸 (JM-51)
            addMealChoices(model);
        }
        model.addAttribute("analysis" , foodAnalysisService.getView(id));
        // 이 글을 방금 올린 브라우저인지 (JM-74). 그러면 화면이 확정 칸을 펼쳐서 보여 주고 비밀번호 칸을 빼 준다.
        // 회원의 글은 글쓴 회원이면 같다 (JM-115)
        model.addAttribute("confirmTrusted" , owner || (post.passwordPost() && isUploader(request , id)));
        issueFormTokenIfMember(request , response);
        if(owner || post.privatePost()){
            // 글쓴이가 보는 화면(먹은 날과 고치기 칸이 있다, JM-51)과 나만 보기 글은 브라우저에 남기지 않는다 (함께 쓰는 PC에서 로그아웃한 뒤 뒤로 가기)
            response.setHeader(HttpHeaders.CACHE_CONTROL , CacheControl.noStore().getHeaderValue());
        }
        if(post.privatePost()){
            // 나만 보기 글: 댓글을 받지 않고 보여 주지도 않는다
            return "posts/detail";
        }
        // 보는 회원이 단 댓글에는 비밀번호 없는 삭제 칸을 보인다 (JM-137)
        model.addAttribute("comments" , commentService.getComments(id , commentCursor , viewerId));
        // 댓글 입력칸과 연결할 빈 form. 검사에 걸려 돌아온 경우에는 CommentController가 flash로 보낸 입력값이 이미 들어 있어서 덮어쓰지 않는다.
        if(!model.containsAttribute("commentForm")){
            model.addAttribute("commentForm" , new CommentCreateForm());
        }
        return "posts/detail";
    }

    // 공개와 나만 보기 바꾸기 (JM-115): 글쓴 회원만. 바꾼 뒤 그 글로 돌아간다
    // visibility가 PUBLIC, PRIVATE가 아니면 400 (Spring이 enum으로 바꾸지 못한다)
    @PostMapping("/posts/{id}/visibility")
    public String changeVisibility(@PathVariable Long id , @RequestParam PostVisibility visibility , HttpServletRequest request){
        postService.changeVisibility(id , visibility , formMemberId(request));
        return "redirect:/posts/" + id;
    }

    // 끼니와 먹은 날 고치기 (JM-51): 글쓴 회원만. 고친 뒤 그 글로 돌아간다
    // 칸이 비었거나 틀리면 고치지 않고, 칸을 펼친 채로 문구를 보여 준다 (mealError, 메모 수정과 같은 방식)
    @PostMapping("/posts/{id}/meal")
    public String changeMeal(@PathVariable Long id , @RequestParam(required = false) String meal ,
            @RequestParam(required = false) String eatenOn , HttpServletRequest request , RedirectAttributes redirectAttributes){
        Long memberId = formMemberId(request);
        String problem = MealFields.problemOf(meal , eatenOn);
        if(problem == null && !postService.changeMealDay(id , new MealDay(Meal.parse(meal) , MealDay.parseDay(eatenOn)) , memberId)){
            problem = MealFields.DAY_RANGE_MESSAGE;
        }
        if(problem != null){
            redirectAttributes.addFlashAttribute("mealError" , problem);
            // #post-meal: 돌아간 화면에서 끼니와 날짜 칸 자리로 바로 내려간다 (메모 수정의 #memo-edit처럼)
            return "redirect:/posts/" + id + "#post-meal";
        }
        return "redirect:/posts/" + id;
    }

    // 메모 수정 (JM-53, 지인 피드백 7번). 고칠 수 있는 것은 메모뿐이다.
    // 따로 수정 화면이 없다: 상세 화면의 메모 아래 "메모 수정"을 누르면 그 자리에 칸이 펼쳐지고, 거기서 보낸 값을 여기서 받는다.
    // 저장했든 못 했든 그 글의 상세로 돌아간다. (화면을 바로 보여 주면 새로고침할 때 같은 요청이 한 번 더 간다)
    // @Valid: PostMemoForm에 적어 둔 규칙(메모 300자, 비밀번호 빈칸)으로 검사하고, 걸린 내용은 바로 뒤의 BindingResult에 담긴다.
    // 회원의 글(JM-115)은 비밀번호 칸이 없고 로그인으로 확인한다. 비밀번호가 비었는지는 로그인하지 않았을 때만 본다
    @PostMapping("/posts/{id}/memo")
    public String updateMemo(@PathVariable Long id , @Valid @ModelAttribute PostMemoForm form , BindingResult bindingResult ,
            HttpServletRequest request , RedirectAttributes redirectAttributes){
        Long viewerId = formMemberId(request);
        String error = null;
        if(bindingResult.hasErrors()){
            error = bindingResult.getFieldErrors().get(0).getDefaultMessage();
        }
        else if(viewerId == null && (form.getPassword() == null || form.getPassword().isBlank())){
            error = PostMemoForm.PASSWORD_REQUIRED;
        }
        else{
            try{
                postService.updateMemo(id , form.getMemo() , form.getPassword() , viewerId);
            }catch(BusinessException e){
                // 비밀번호를 맞춰 보다 난 에러(틀림, 너무 많이 틀림, 차례가 오지 않음, JM-141)만 여기서 처리하고,
                // 다른 에러(글 없음, 글쓴 회원이 아님 등)는 그대로 던져서 에러 화면으로 보낸다.
                if(!GuestPasswords.PASSWORD_ERRORS.contains(e.getErrorCode())){
                    throw e;
                }
                error = e.getErrorCode().getMessage();
            }
        }
        if(error == null){
            return "redirect:/posts/" + id;
        }
        // 저장하지 못했으면 상세 화면으로 돌아가서 메모 수정 칸을 펼친 채 메시지를 보여 준다. (삭제의 deleteError와 같은 방식)
        // 고쳐 쓰던 메모도 함께 넘겨서 칸에 다시 채운다. flash라서 한 번만 보이고 새로고침하면 사라진다.
        redirectAttributes.addFlashAttribute("memoError" , error);
        redirectAttributes.addFlashAttribute("memoDraft" , form.getMemo() == null ? "" : form.getMemo());
        // #memo-edit: 돌아간 화면에서 메모 수정 칸 자리로 바로 내려간다
        return "redirect:/posts/" + id + "#memo-edit";
    }

    // AI 분석을 고쳐서 확정 (JM-74, 고쳐 쓰는 AI). 상세 화면의 분석 자리에 펼쳐지는 확정 칸에서 보낸 값을 받는다. 글마다 한 번만 할 수 있다.
    // pick: 음식마다 고른 것 (후보의 순서, "typed" = 직접 적기, "-1" = 이 음식 아님), amount: 음식마다 양(g), name: 음식마다 직접 적은 이름.
    // 이름이 같은 칸이 음식 수만큼 온다. @RequestParam List<String>으로 받지 않고 보낸 그대로 꺼내는(valuesOf) 이유:
    //   @RequestParam은 값이 하나뿐이면 쉼표로 쪼개서 목록을 만든다. 음식이 하나인 글에서 이름에 쉼표를 적으면 둘로 나뉘고,
    //   빈 값 하나는 빈 목록이 돼서, 음식 수와 칸 수가 맞지 않게 된다.
    // 양도 숫자가 아니라 글자로 받는다: 비우거나 잘못 적어 보내도 에러 화면이 아니라 확정 칸의 메시지로 알려 주려고.
    // 이 글을 방금 올린 브라우저면 비밀번호 없이 확정되고, 아니면 글의 비밀번호가 맞아야 한다.
    // 저장했든 못 했든 그 글의 상세로 돌아간다 (메모 수정과 같은 방식).
    @PostMapping("/posts/{id}/confirm")
    public String confirm(@PathVariable Long id , @RequestParam(required = false) String password , HttpServletRequest request ,
            RedirectAttributes redirectAttributes){
        List<String> picks = valuesOf(request , "pick");
        List<String> amounts = valuesOf(request , "amount");
        List<String> names = valuesOf(request , "name");
        try{
            postService.confirmAnalysis(id , password == null ? "" : password , picks , amounts , names , isUploader(request , id) ,
                    formMemberId(request));
        }catch(BusinessException e){
            // 확정 칸에서 고쳐서 다시 보낼 수 있는 경우만 여기서 처리하고, 다른 에러(글 없음, 이미 확정한 글 등)는 그대로 던져서 에러 화면으로 보낸다.
            ErrorCode code = e.getErrorCode();
            if(!CONFIRM_FORM_ERRORS.contains(code)){
                throw e;
            }
            // 상세 화면으로 돌아가서 확정 칸을 펼친 채 메시지를 보여 준다. 고르던 값도 함께 넘겨 다시 채운다 (flash: 한 번만 보인다)
            redirectAttributes.addFlashAttribute("confirmError" , code.getMessage());
            redirectAttributes.addFlashAttribute("confirmPicks" , refill(picks , PICK_PATTERN));
            redirectAttributes.addFlashAttribute("confirmAmounts" , refill(amounts , AMOUNT_PATTERN));
            redirectAttributes.addFlashAttribute("confirmNames" , refill(names , NAME_PATTERN));
            return "redirect:/posts/" + id + "#analysis-confirm";
        }
        return "redirect:/posts/" + id;
    }

    // 이름이 같은 칸의 값을 보낸 그대로, 보낸 순서대로 꺼낸다. 하나도 없으면 빈 목록
    private List<String> valuesOf(HttpServletRequest request , String name){
        String[] values = request.getParameterValues(name);
        return values == null ? List.of() : List.of(values);
    }

    // 이 브라우저가 올린 글로 적어 둔다. 세션에는 글 번호만 들어간다.
    @SuppressWarnings("unchecked")
    private void rememberUploader(HttpSession session , Long postId){
        Set<Long> uploaded = (Set<Long>) session.getAttribute(UPLOADED_POSTS);
        if(uploaded == null){
            uploaded = new HashSet<>();
        }
        uploaded.add(postId);
        session.setAttribute(UPLOADED_POSTS , uploaded);
    }

    // 이 요청을 보낸 브라우저가 그 글을 올린 브라우저인지. getSession(false): 세션이 없으면 새로 만들지 않고 null을 받는다.
    @SuppressWarnings("unchecked")
    private boolean isUploader(HttpServletRequest request , Long postId){
        HttpSession session = request.getSession(false);
        if(session == null){
            return false;
        }
        Set<Long> uploaded = (Set<Long>) session.getAttribute(UPLOADED_POSTS);
        return uploaded != null && uploaded.contains(postId);
    }

    // 화면에 다시 채울 값은 정해 둔 모양일 때만 넘긴다. 하나라도 모양이 다르면 넘기지 않아서(null), 화면은 처음 값으로 그려진다.
    // 직접 만든 요청으로 엉뚱한 글자나 아주 긴 값이 와도, 그것이 세션(flash)에 쌓이거나 화면에 그대로 채워지지 않게 하려는 것이다.
    private List<String> refill(List<String> values , Pattern pattern){
        boolean wellFormed = !values.isEmpty() && values.size() <= MAX_REFILL
                && values.stream().allMatch(value -> pattern.matcher(value).matches());
        return wellFormed ? values : null;
    }

    // 삭제 (HTML form은 GET, POST만 보낼 수 있어서 DELETE 대신 POST로 받는다)
    // @RequestParam: form의 name="password" 값을 받는다.
    // RedirectAttributes: redirect한 다음 화면에 한 번만 보여 줄 값(flash)을 넘길 때 쓴다.
    // 회원의 글(JM-115)은 비밀번호 칸이 없다 (required = false). 글쓴 회원인지는 로그인으로 본다
    @PostMapping("/posts/{id}/delete")
    public String delete(@PathVariable Long id , @RequestParam(required = false) String password , HttpServletRequest request ,
            RedirectAttributes redirectAttributes){
        Long viewerId = formMemberId(request);
        boolean memberPost;
        try{
            memberPost = postService.deleteByAuthor(id , password , viewerId);
        }catch(BusinessException e){
            // 비밀번호를 맞춰 보다 난 에러(틀림, 너무 많이 틀림, 차례가 오지 않음, JM-141)만 여기서 처리하고,
            // 다른 에러(글 없음 등)는 그대로 던져서 에러 화면으로 보낸다.
            if(!GuestPasswords.PASSWORD_ERRORS.contains(e.getErrorCode())){
                throw e;
            }
            // 상세 화면으로 돌아가서 "글 삭제" 칸을 펼친 채 메시지를 보여 준다. (새로고침해도 메시지는 다시 나오지 않는다)
            redirectAttributes.addFlashAttribute("deleteError" , e.getErrorCode().getMessage());
            // #post-delete: 돌아간 화면에서 삭제 칸 자리로 바로 내려간다 (평소에는 접혀 있는 칸이라, 그냥 돌아가면 메시지를 놓치기 쉽다)
            return "redirect:/posts/" + id + "#post-delete";
        }
        // 자기 회원 글을 지웠으면 내 글로 돌아간다 (JM-115). 로그인한 채 비회원 글을 비밀번호로 지웠으면 그 글이 없던 내 글 대신 목록으로
        return memberPost ? "redirect:/me/posts" : "redirect:/";
    }

    // ---- 회원 (JM-115) ----

    // 보는 사람의 회원 번호 (화면을 보여 줄 때). 로그인하지 않았으면 null
    private Long viewerIdOf(HttpServletRequest request){
        LoginMember member = LoginMemberInterceptor.loginMemberOf(request);
        return member == null ? null : member.id();
    }

    // form을 보낸 회원 (글쓰기, 메모 수정, 확정, 삭제, 공개 바꾸기). 로그인하지 않았으면 null.
    // 우리 화면의 form이 아니면 FORM_EXPIRED (MemberFormToken.memberOf, 댓글과 피드백도 같다)
    private LoginMember formMember(HttpServletRequest request){
        return MemberFormToken.memberOf(request);
    }

    private Long formMemberId(HttpServletRequest request){
        LoginMember member = formMember(request);
        return member == null ? null : member.id();
    }

    // 끼니 칸과 먹은 날 칸의 고를 수 있는 값 (JM-51): 끼니 다섯, 오늘(가장 늦은 날)과 1년 전(가장 이른 날)
    private static void addMealChoices(Model model){
        model.addAttribute("meals" , Meal.values());
        model.addAttribute("today" , MealDay.today().toString());
        model.addAttribute("firstDay" , MealDay.today().minusDays(MealDay.MAX_DAYS_BACK).toString());
    }

    // 로그인한 회원이 보는 화면이면 form에 넣을 CSRF 값을 준비한다 (${csrf}). 비회원에게는 쿠키를 더 주지 않는다
    private void issueFormTokenIfMember(HttpServletRequest request , HttpServletResponse response){
        if(LoginMemberInterceptor.loginMemberOf(request) != null){
            MemberFormToken.issue(request , response);
        }
    }

    // 이번에 연 것을 조회수로 셀지 정한다 (JM-72).
    // - 사람이 연 것만 센다. 검색 엔진, 링크 미리보기, 캡처 도구는 뺀다 (Visitors)
    // - 같은 글 화면에서 넘어온 것은 세지 않는다: 댓글을 쓰거나 지우거나 메모를 고치면 서버가 이 화면을 새로 열어 주는데,
    //   그때마다 올리면 조회수가 댓글 수만큼 부풀려진다
    // - 작성 화면에서 넘어온 것도 세지 않는다: 글을 올린 사람의 첫 화면과, 분석이 끝나 저절로 새로 열리는 화면이다
    //   (/posts는 입력 검사에 한 번 걸렸다가 다시 올린 경우의 작성 화면 주소)
    // 같은 사람이 나갔다가 다시 들어오면 또 센다 (가려 내려면 쿠키나 IP 저장이 필요하다)
    private boolean countsAsView(Long id , String userAgent , String referer){
        if(!Visitors.isPerson(userAgent)){
            return false;
        }
        String from = pathOf(referer);
        return !from.equals("/posts/" + id) && !from.equals("/posts/new") && !from.equals("/posts");
    }

    // 주소에서 경로만 꺼낸다 (https://jjikmuk.com/posts/3?commentCursor=5 → /posts/3). 없거나 주소 모양이 아니면 빈 글자
    private String pathOf(String url){
        if(url == null || url.isBlank()){
            return "";
        }
        try{
            String path = URI.create(url).getPath();
            return path == null ? "" : path;
        }catch(IllegalArgumentException e){
            return "";
        }
    }
}
