package backend.post.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import backend.body.service.BodyService;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.model.dto.LoginMember;
import backend.member.service.MemberFeature;
import backend.member.web.AppLoginReader;
import backend.post.model.dto.AppFeedPage;
import backend.post.model.dto.AppMyDay;
import backend.post.model.vo.MealDay;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 앱의 마이페이지 내 글과 내 기록 (JM-140, 기획서 19절, 20.10)
// 웹의 내 글(/me/posts)과 내 기록(/me/days, MyPostsController)과 같은 글, 같은 계산이다
// 로그인한 회원만 쓴다: 앱의 로그인 값(Authorization: Bearer, AppLoginReader)이 없거나 끝났으면 401 LOGIN_EXPIRED (앱은 기기의 로그인을 지운다)
// 회원 기능이 꺼져 있으면 두 주소 모두 없는 주소다 (404, 웹의 회원 화면과 앱의 /api/me와 같다)
// 답은 회원 한 사람의 것이라 중간의 캐시나 기기의 캐시에 남기지 않는다 (no-store, /api/me와 같다)
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler)
@RestController
@RequiredArgsConstructor
public class AppMyApiController {

    private final MemberFeature memberFeature;
    private final AppLoginReader appLoginReader;
    private final PostService postService;
    private final BodyService bodyService;

    // 내 글 한 쪽. ?page=N (없으면 1쪽, 숫자가 아니면 400). 마지막 쪽 뒤의 번호는 빈 목록이다 (앱 피드와 같다)
    // 카드는 앱 피드와 같은 모양이고, 나만 보기 글도 들어 있다 (privatePost가 true)
    @GetMapping("/api/me/posts")
    public ResponseEntity<AppFeedPage> myPosts(@RequestParam(defaultValue = "1") int page , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        return noStore(postService.getAppMemberPosts(me.id() , page));
    }

    // 내 기록 하루. ?date=2026-12-09
    // 없거나 틀리거나 앞날이면 먹은 날로 치는 오늘이다 (웹의 내 기록과 같은 규칙, MealDay.dayToShow)
    @GetMapping("/api/me/days")
    public ResponseEntity<AppMyDay> myDays(@RequestParam(required = false) String date , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        return noStore(AppMyDay.of(bodyService.dayWithTarget(me.id() , MealDay.dayToShow(date))));
    }

    // 로그인한 회원 (회원 기능이 꺼져 있으면 404, 로그인 값이 없거나 끝났으면 401 LOGIN_EXPIRED)
    private LoginMember loginMemberOf(HttpServletRequest request){
        memberFeature.requireOn();
        LoginMember member = appLoginReader.memberOf(request);
        if(member == null){
            throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
        }
        return member;
    }

    // 200과 JSON, 캐시에 남기지 않기
    private static <T> ResponseEntity<T> noStore(T body){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
