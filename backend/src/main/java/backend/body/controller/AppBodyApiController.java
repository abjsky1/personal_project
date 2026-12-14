package backend.body.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import backend.body.model.dto.AppBodyPage;
import backend.body.model.dto.BodyBasis;
import backend.body.model.dto.BodyForm;
import backend.body.model.dto.BodyPage;
import backend.body.model.dto.CompTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.BodyValues;
import backend.body.service.BodyService;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.error.FieldErrorResponse;
import backend.member.model.dto.LoginMember;
import backend.member.service.MemberFeature;
import backend.member.web.AppLoginReader;
import backend.post.model.vo.MealDay;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 앱의 마이페이지 몸 탭 (JM-144, 기획서 20.10의 6, 20.11): 하루 권장량과 몸 정보 넣기, 고치기, 지우기
// 웹의 몸 화면(BodyController의 GET /me/body, POST /me/body, POST /me/body/delete)과 같은 BodyService 처리, 같은 칸 검사(BodyForm.check)와
// 같은 문구를 쓰고, 화면 대신 AppBodyPage를 JSON으로 준다. 체성분(측정 목록, 그래프, 넣기)은 아직 웹에서만 한다
// 로그인한 회원만 쓴다: 앱의 로그인 값(Authorization: Bearer, AppLoginReader)이 없거나 끝났으면 401 LOGIN_EXPIRED (앱은 기기의 로그인을 지운다)
// 회원 기능이 꺼져 있으면 없는 주소다 (404, 웹의 회원 화면과 앱의 /api/me와 같다)
// 답은 회원 한 사람의 몸 정보라 중간의 캐시나 기기의 캐시에 남기지 않는다 (no-store, AppMyApiController와 같다)
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler). 쓰기의 횟수 제한은 웹처럼 두지 않는다. JSON 본문은 64KB까지만 읽는다 (ApiBodyLimitInterceptor)
// 주소는 웹과 같은 모양으로 저장은 POST, 지우기는 POST에 /delete를 붙인다 (앱의 글 지우기와 같다)
@RestController
@RequiredArgsConstructor
public class AppBodyApiController {

    private final MemberFeature memberFeature;
    private final AppLoginReader appLoginReader;
    private final BodyService bodyService;

    // 몸 탭 열기: 지금의 하루 권장량과 칸의 값
    @GetMapping("/api/me/body")
    public ResponseEntity<AppBodyPage> body(HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        return noStore(pageOf(me.id() , null));
    }

    // 몸 정보 저장. 보내는 값 (BodyForm, 웹 폼과 같은 칸 이름과 글자):
    // {"sex":"MALE","birthYear":"1990","heightCm":"175","weightKg":"70","workStyle":"SITTING","exerciseBand":"NONE","strengthTraining":"NO",
    //  "goal":"MAINTAIN","consent":true}
    // 모든 칸은 비우거나 뺄 수 있다. consent는 처음 저장할 때만 본다 (몸 정보가 있으면 다시 묻지 않는다)
    // consent는 true나 false로 보내거나 뺀다. null이나 글자면 칸 문구 없이 400 INVALID_REQUEST다 (BodyForm의 boolean. 앱은 늘 true나 false를 보낸다)
    // 본문은 회원 기능과 로그인을 보기 전에 읽는다 (@RequestBody는 메서드를 부르기 전에 읽는다): 깨진 본문은 그 전에 400, 64KB를 넘으면 413이다.
    // 읽기만 하고 저장하지 않으므로 다른 앱 쓰기 API(댓글 달기, 끼니 고치기)와 같게 둔다
    // 성공: 200과 저장한 뒤의 몸 탭 (notice "몸 정보를 저장했어요."). 앱은 이 값으로 화면을 바꾼다
    // 칸이 틀리면 400과 칸마다의 문구 (FieldErrorResponse, 웹과 같은 문구). 모든 칸이 비었으면 400과 "form"의 문구,
    // 처음 저장하는데 동의하지 않았으면 400과 "consent"의 문구. 그사이 탈퇴한 회원이면 401 LOGIN_EXPIRED (웹은 로그인 화면으로 보낸다)
    // BindingResult: 칸 오류를 담는 그릇. @RequestBody 바로 뒤에 두면 Spring이 이 본문의 그릇을 넣어 준다 (규칙 표시가 없어 @Valid는 붙이지 않는다)
    @PostMapping("/api/me/body")
    public ResponseEntity<Object> save(@RequestBody BodyForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        BodyValues values = form.check(bindingResult , MealDay.today().getYear());
        if(!bindingResult.hasErrors() && values.isBlank()){
            bindingResult.reject("blank" , BodyForm.BLANK_MESSAGE);
        }
        if(bindingResult.hasErrors()){
            return FieldErrorResponse.badRequest(bindingResult);
        }
        BodyService.SaveResult result = bodyService.save(me.id() , values , form.isConsent());
        if(result == BodyService.SaveResult.NEED_CONSENT){
            bindingResult.rejectValue("consent" , "required" , BodyForm.CONSENT_MESSAGE);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        if(result == BodyService.SaveResult.GONE){
            throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
        }
        return noStore(pageOf(me.id() , BodyForm.SAVED_NOTICE));
    }

    // 몸 정보 지우기 (동의를 거두는 것과 같다). 보내는 값은 없다
    // 성공: 200과 지운 뒤의 몸 탭 (notice "몸 정보를 지웠어요.", 지울 것이 없었으면 "지울 몸 정보가 없어요." 웹과 같다)
    // 체성분 측정은 따로 동의했으므로 지우지 않는다 (웹과 같다)
    @PostMapping("/api/me/body/delete")
    public ResponseEntity<AppBodyPage> delete(HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        boolean deleted = bodyService.delete(me.id());
        return noStore(pageOf(me.id() , deleted ? BodyForm.DELETED_NOTICE : BodyForm.NOTHING_TO_DELETE_NOTICE));
    }

    // 몸 탭의 값: 웹 BodyController.addPage와 같은 읽기와 계산
    // (몸 정보와 측정을 한 번에 읽고, 권장량에 넣을 체중, 권장량, 체성분 기준과 체성분 칸의 안내를 고를 값을 구한다)
    private AppBodyPage pageOf(Long memberId , String notice){
        BodyPage page = bodyService.page(memberId);
        BodyBasis basis = BodyService.basisOf(page.body() , BodyService.latestWithWeight(page.comps()));
        MyTarget myTarget = bodyService.targetOf(basis);
        BodyComposition latest = BodyService.latestForTarget(page.comps());
        CompTarget compTarget = BodyService.compTargetOf(latest , myTarget , page.body());
        return AppBodyPage.of(page , basis , myTarget , compTarget , latest != null , MealDay.today().getYear() , notice);
    }

    // 로그인한 회원 (회원 기능이 꺼져 있으면 404, 로그인 값이 없거나 끝났으면 401 LOGIN_EXPIRED. AppMyApiController와 같다)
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
