package backend.body.controller;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import backend.body.model.dto.AppBodyPage;
import backend.body.model.dto.AppComp;
import backend.body.model.dto.AppCompDeleteAllForm;
import backend.body.model.dto.AppCompError;
import backend.body.model.dto.AppSheet;
import backend.body.model.dto.AppSheetError;
import backend.body.model.dto.AppSheetForm;
import backend.body.model.dto.BodyBasis;
import backend.body.model.dto.BodyCompForm;
import backend.body.model.dto.BodyForm;
import backend.body.model.dto.BodyPage;
import backend.body.model.dto.CompTarget;
import backend.body.model.dto.MyTarget;
import backend.body.model.entity.BodyCompValues;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.BodyValues;
import backend.body.model.vo.BodyCompCheck;
import backend.body.model.vo.SheetValues;
import backend.body.service.BodyCompService;
import backend.body.service.BodyService;
import backend.body.service.BodySheetService;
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
// 같은 문구를 쓰고, 화면 대신 AppBodyPage를 JSON으로 준다
// 체성분 (JM-147): 웹의 체성분 화면(BodyCompController)과 같은 BodyCompService 처리, 같은 칸 검사(BodyCompForm.check), 같은 맞춰 보기와 문구.
// 넣고 고치고 지운 뒤에도 몸 탭(AppBodyPage)을 돌려준다 (웹이 몸 화면의 체성분 칸으로 돌아가는 것과 같다)
// 결과지 사진으로 넣기 (JM-149): 웹의 결과지 사진(BodySheetController)과 같은 BodySheetService의 읽기와 BodyCompService.savePhoto,
// 같은 첫 검사와 맞춰 보기, 같은 신체변화의 줄과 문구. 웹이 화면으로 그리는 확인 화면의 값을 JSON으로 준다
// 로그인한 회원만 쓴다: 앱의 로그인 값(Authorization: Bearer, AppLoginReader)이 없거나 끝났으면 401 LOGIN_EXPIRED (앱은 기기의 로그인을 지운다)
// 회원 기능이 꺼져 있으면 없는 주소다 (404, 웹의 회원 화면과 앱의 /api/me와 같다)
// 답은 회원 한 사람의 몸 정보라 중간의 캐시나 기기의 캐시에 남기지 않는다 (no-store, AppMyApiController와 같다)
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler). 쓰기의 횟수 제한은 웹처럼 두지 않는다. JSON 본문은 64KB까지만 읽는다 (ApiBodyLimitInterceptor)
// 주소는 웹과 같은 모양으로 저장은 POST, 지우기는 POST에 /delete를 붙인다 (앱의 글 지우기와 같다)
@RestController
@RequiredArgsConstructor
public class AppBodyApiController {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    private final MemberFeature memberFeature;
    private final AppLoginReader appLoginReader;
    private final BodyService bodyService;
    private final BodyCompService bodyCompService;
    private final BodySheetService bodySheetService;

    // 몸 탭 열기: 지금의 하루 권장량과 칸의 값
    @GetMapping("/api/me/body")
    public ResponseEntity<AppBodyPage> body(HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        return noStore(pageOf(me.id() , null , null));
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
        return noStore(pageOf(me.id() , BodyForm.SAVED_NOTICE , null));
    }

    // 몸 정보 지우기 (동의를 거두는 것과 같다). 보내는 값은 없다
    // 성공: 200과 지운 뒤의 몸 탭 (notice "몸 정보를 지웠어요.", 지울 것이 없었으면 "지울 몸 정보가 없어요." 웹과 같다)
    // 체성분 측정은 따로 동의했으므로 지우지 않는다 (웹과 같다)
    @PostMapping("/api/me/body/delete")
    public ResponseEntity<AppBodyPage> delete(HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        boolean deleted = bodyService.delete(me.id());
        return noStore(pageOf(me.id() , deleted ? BodyForm.DELETED_NOTICE : BodyForm.NOTHING_TO_DELETE_NOTICE , null));
    }

    // 체성분 측정 하나 (JM-147, 웹의 GET /me/body/compositions/{id}): 고치기 화면의 칸과 맞춰 본 결과
    // 칸은 웹 화면과 같은 글자다 (서버가 채운 칸은 비우고, 맞춰 본 결과의 computed로 "비워 두어 계산한 값"을 보인다)
    // 맞춰 보기는 웹처럼 저장 단추를 눌렀을 때와 똑같이 다시 한다 (BodyCompController.recheck: 지금의 키로)
    // 다른 회원의 측정이거나 그사이 지웠으면 404 BODY_COMP_NOT_FOUND
    @GetMapping("/api/me/body/compositions/{id}")
    public ResponseEntity<AppComp> comp(@PathVariable Long id , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        BodyCompService.CompView view = bodyCompService.view(me.id() , id).orElseThrow(() -> new BusinessException(ErrorCode.BODY_COMP_NOT_FOUND));
        return noStore(AppComp.of(id , BodyCompForm.from(view.comp()) , BodyCompController.recheck(view)));
    }

    // 체성분 직접 입력 (JM-147, 웹의 POST /me/body/compositions). 보내는 값 (BodyCompForm, 웹 폼과 같은 칸 이름과 글자):
    // {"measuredDate":"2026-12-14","measuredTime":"07:30","weightKg":"68.0","skeletalMuscleKg":"30.1", ... ,"deviceModel":"InBody270S",
    //  "consent":true,"accept":false}
    // 검사일 말고는 비우거나 뺄 수 있다 (한 칸 이상). consent는 첫 측정을 넣을 때만 본다. accept는 맞춰 보기에 걸린 뒤 "이대로 저장"을 누르면 true
    // consent와 accept는 true나 false로 보내거나 뺀다 (null이나 글자면 칸 문구 없이 400 INVALID_REQUEST. 몸 정보의 consent와 같다)
    // 성공: 200과 저장한 뒤의 몸 탭 (compNotice "체성분 측정을 저장했어요.")
    // 저장하지 않으면 400과 칸마다의 문구에 맞춰 본 결과(check)를 더한 답 (AppCompError, 문구는 웹과 같다):
    // 칸이 틀리면 칸마다의 문구 (맞춰 보기 전이라 check는 null), 모든 칸이 비었으면 "form",
    // 맞춰 보기에 걸리면 "form"의 문구와 check의 mismatches, 첫 측정인데 동의하지 않았으면 "consent", 같은 검사일시의 측정이 있으면 "measuredDate",
    // 500개를 넘으면 "form". 그사이 탈퇴한 회원이면 401 LOGIN_EXPIRED
    @PostMapping("/api/me/body/compositions")
    public ResponseEntity<Object> createComp(@RequestBody BodyCompForm form , BindingResult bindingResult , HttpServletRequest request){
        return saveComp(null , form , bindingResult , request);
    }

    // 체성분 측정 고치기 (JM-147, 웹의 POST /me/body/compositions/{id}). 보내는 값과 400은 넣기와 같다 (consent는 보지 않는다)
    // 성공: 200과 고친 뒤의 몸 탭 (compNotice "측정을 고쳤어요."). 다른 회원의 측정이거나 그사이 지웠으면 404 BODY_COMP_NOT_FOUND
    @PostMapping("/api/me/body/compositions/{id}")
    public ResponseEntity<Object> updateComp(@PathVariable Long id , @RequestBody BodyCompForm form , BindingResult bindingResult ,
            HttpServletRequest request){
        return saveComp(id , form , bindingResult , request);
    }

    // 체성분 측정 한 줄 지우기 (JM-147, 웹의 POST /me/body/compositions/{id}/delete). 보내는 값은 없다
    // 성공: 200과 지운 뒤의 몸 탭 (compNotice "측정을 지웠어요.", 이미 없었거나 다른 회원의 측정이면 "지울 측정이 없어요." 웹과 같다)
    @PostMapping("/api/me/body/compositions/{id}/delete")
    public ResponseEntity<AppBodyPage> deleteComp(@PathVariable Long id , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        boolean deleted = bodyCompService.delete(me.id() , id);
        return noStore(pageOf(me.id() , null , deleted ? BodyCompForm.DELETED_NOTICE : BodyCompForm.NOTHING_TO_DELETE_NOTICE));
    }

    // 체성분 모두 지우기 (JM-147, 웹의 POST /me/body/compositions/delete-all. 동의를 거두는 것과 같다)
    // 보내는 값: {"confirm":true} (AppCompDeleteAllForm). confirm이 false거나 빠지면 지우지 않고 400과 "confirm"의 문구
    // (confirm이 null이나 글자거나 본문이 없으면 칸 문구 없이 400 INVALID_REQUEST. 몸 정보의 consent와 같다. 앱은 늘 true나 false를 보낸다)
    // (웹은 확인 칸에 표시해야 단추가 보내진다. 그래도 표시 없이 오면 같은 문구를 체성분 칸의 알림으로 보인다)
    // 성공: 200과 지운 뒤의 몸 탭 (compNotice "체성분 측정 3개를 모두 지웠어요.", 지울 것이 없었으면 "지울 측정이 없어요.")
    // 주소의 delete-all은 위의 {id}보다 먼저 맞춰진다 (Spring은 글자가 정해진 주소를 먼저 고른다)
    @PostMapping("/api/me/body/compositions/delete-all")
    public ResponseEntity<Object> deleteAllComps(@RequestBody AppCompDeleteAllForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        if(!form.isConfirm()){
            bindingResult.rejectValue("confirm" , "required" , BodyCompForm.CONFIRM_MESSAGE);
            return FieldErrorResponse.badRequest(bindingResult);
        }
        int deleted = bodyCompService.deleteAll(me.id());
        return noStore(pageOf(me.id() , null , BodyCompForm.deletedAllNotice(deleted)));
    }

    // 결과지 사진 읽기 (JM-149, 웹의 POST /me/body/compositions/read). 보내는 값: multipart의 photo (회원번호를 가린 JPEG, 4MB까지)
    // 앱이 고른 사진을 긴 변 2048로 줄이고 회원번호 칸을 검게 칠해 보낸다 (가리지 않은 사진은 휴대폰 밖으로 나가지 않는다. 웹과 같다)
    // 성공: 200과 결과지 확인의 값 (AppSheet: 읽은 값으로 채운 칸, 처음부터의 칸 검사와 맞춰 보기, 읽은 칸 수, 신장, 신체변화의 줄)
    // 읽은 값은 확인 화면에서 쓰는 동안만 서버 메모리에 60분 둔다 (BodySheetService). 사진은 DB에도 사진 폴더에도 두지 않는다
    // (받는 동안만 Tomcat이 임시 파일로 썼다가 요청이 끝나면 지운다. spring.servlet.multipart.file-size-threshold의 기본값이 0B라서다. 웹의 읽기도 같다)
    // 읽지 못하면 웹과 같은 문구로 답한다 (BodySheetController.errorOf): 사진이 없거나 4MB를 넘거나 JPEG가 아니면 400 BODY_SHEET_BAD_PHOTO,
    // 결과지가 아니면 400 BODY_SHEET_NOT_SHEET, 오늘의 상한이면 429 BODY_SHEET_LIMIT, AI의 답을 받지 못하면 502 BODY_SHEET_FAILED,
    // 다른 읽기가 셋 돌고 있으면 503 BODY_SHEET_BUSY. 횟수 제한은 웹처럼 하루 상한과 한꺼번에 셋뿐이다
    // 이 주소는 본문 64KB 한도에서 뺐다 (ApiBodyLimitConfig). 10MB를 넘는 사진은 Spring이 먼저 413 FILE_TOO_LARGE로 끊는다
    @PostMapping("/api/me/body/sheet/read")
    public ResponseEntity<AppSheet> readSheet(@RequestParam(required = false) MultipartFile photo , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        if(photo == null || photo.isEmpty() || photo.getSize() > BodySheetService.MAX_PHOTO_BYTES){
            throw new BusinessException(ErrorCode.BODY_SHEET_BAD_PHOTO);
        }
        // 사진의 바이트는 읽을 자리를 얻은 뒤에 꺼낸다 (BodySheetService.read)
        BodySheetService.Outcome outcome = bodySheetService.read(me.id() , photo::getBytes);
        if(outcome.result() != BodySheetService.ReadResult.READ){
            throw new BusinessException(BodySheetController.errorOf(outcome.result()));
        }
        // 방금 읽은 값 (읽자마자 다른 곳에서 체성분을 모두 지웠을 때만 없다)
        BodySheetService.Pending pending = bodySheetService.pending(me.id() , outcome.token())
                .orElseThrow(() -> new BusinessException(ErrorCode.BODY_SHEET_EXPIRED));
        // 웹의 확인 화면을 처음 열 때와 같다: 읽은 값으로 칸을 채우고, 저장 단추를 눌렀을 때와 같은 검사와 맞춰 보기를 한다
        BodyCompForm form = BodySheetService.formOf(pending);
        BindingResult bindingResult = new BeanPropertyBindingResult(form , "bodyCompForm");
        BodyCompCheck.Result checked = BodySheetController.firstCheck(form , bindingResult , bodyCompService.heightForSheet(me.id() , pending.heightCm()));
        return noStore(AppSheet.of(form , bindingResult , checked , sheetOf(me.id() , pending , form)));
    }

    // 결과지 확인하고 저장 (JM-149, 웹의 POST /me/body/compositions/photo). 보내는 값 (AppSheetForm: 직접 입력과 같은 칸에 둘을 더한다):
    // {"read":"<결과지 읽기의 sheet.token>","history":true,"measuredDate":"2026-12-04","measuredTime":"09:32","weightKg":"68.0", ... ,
    //  "deviceModel":"InBody270S","consent":true,"accept":false}
    // 읽은 값이 사라졌어도(배포, 60분이 지남) 회원이 확인한 칸은 저장한다. AI가 처음 읽은 값과 지난 측정만 빠진다 (웹과 같다)
    // history를 고르면 결과지의 신체변화에서 측정이 없는 날의 줄을 함께 넣는다 (BodyCompService.importHistory)
    // 성공: 200과 저장한 뒤의 몸 탭 (compNotice는 웹과 같은 알림. "체성분 측정을 저장했어요. 지난 측정 5개도 가져왔어요.")
    // 저장하지 않으면 400과 칸마다의 문구, 맞춰 본 결과, 다시 구한 결과지의 것 (AppSheetError). 차례와 문구는 직접 입력과 같다:
    // 칸이 틀리면 칸마다, 맞춰 보기에 걸리면 "form"과 check의 mismatches, 첫 측정인데 동의하지 않았으면 "consent",
    // 같은 검사일시의 측정이 있으면 "measuredDate", 500개를 넘으면 "form". 그사이 탈퇴한 회원이면 401 LOGIN_EXPIRED
    @PostMapping("/api/me/body/sheet/save")
    public ResponseEntity<Object> saveSheet(@RequestBody AppSheetForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        Optional<BodySheetService.Pending> pending = bodySheetService.pending(me.id() , form.getRead());
        BodyCompValues values = form.check(bindingResult , LocalDateTime.now(KOREA));
        BodyCompCheck.Result checked = null;
        if(!bindingResult.hasErrors()){
            BodyCompService.SheetPart sheet = new BodyCompService.SheetPart(pending.map(BodySheetService.Pending::heightCm).orElse(null) ,
                    pending.map(bodySheetService::aiReadJson).orElse(null));
            List<SheetValues.HistoryLine> lines = form.isHistory() && pending.isPresent() ? pending.get().history() : List.of();
            BodyCompService.Saved saved = bodyCompService.savePhoto(me.id() , values , form.isConsent() , form.isAccept() , sheet , lines);
            checked = saved.checked();
            switch(saved.result()){
                case SAVED -> {
                    pending.ifPresent(kept -> bodySheetService.finish(me.id() , kept , form , saved.imported()));
                    return noStore(pageOf(me.id() , null , BodySheetController.savedNotice(saved.imported() , form.isHistory() , pending.isPresent())));
                }
                case GONE -> throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
                default -> BodyCompController.explain(saved.result() , bindingResult);
            }
        }
        return AppSheetError.badRequest(bindingResult , checked , sheetOf(me.id() , pending.orElse(null) , form));
    }

    // 체성분 넣기와 고치기 (id가 null이면 넣기). 웹 BodyCompController.save와 같은 차례: 칸 검사, 저장(맞춰 보기, 동의, 같은 검사일시, 개수)
    private ResponseEntity<Object> saveComp(Long id , BodyCompForm form , BindingResult bindingResult , HttpServletRequest request){
        LoginMember me = loginMemberOf(request);
        BodyCompValues values = form.check(bindingResult , LocalDateTime.now(KOREA));
        if(bindingResult.hasErrors()){
            return AppCompError.badRequest(bindingResult , null);
        }
        BodyCompService.Saved saved = bodyCompService.save(me.id() , id , values , form.isConsent() , form.isAccept());
        switch(saved.result()){
            case SAVED -> {
                return noStore(pageOf(me.id() , null , id == null ? BodyCompForm.SAVED_NOTICE : BodyCompForm.CHANGED_NOTICE));
            }
            case NOT_FOUND -> throw new BusinessException(ErrorCode.BODY_COMP_NOT_FOUND);
            case GONE -> throw new BusinessException(ErrorCode.LOGIN_EXPIRED);
            default -> {
                // LOOK, NEED_CONSENT, DUPLICATE, TOO_MANY: 웹과 같은 칸에 같은 문구 (BodyCompController.explain)
                BodyCompController.explain(saved.result() , bindingResult);
                return AppCompError.badRequest(bindingResult , saved.checked());
            }
        }
    }

    // 몸 탭의 값: 웹 BodyController.addPage와 같은 읽기와 계산
    // (몸 정보와 측정을 한 번에 읽고, 권장량에 넣을 체중, 권장량, 체성분 기준과 체성분 칸의 안내를 고를 값을 구한다)
    // notice: 몸 정보의 결과 문구, compNotice: 체성분의 결과 문구 (없으면 null)
    private AppBodyPage pageOf(Long memberId , String notice , String compNotice){
        BodyPage page = bodyService.page(memberId);
        BodyBasis basis = BodyService.basisOf(page.body() , BodyService.latestWithWeight(page.comps()));
        MyTarget myTarget = bodyService.targetOf(basis);
        BodyComposition latest = BodyService.latestForTarget(page.comps());
        CompTarget compTarget = BodyService.compTargetOf(latest , myTarget , page.body());
        return AppBodyPage.of(page , basis , myTarget , compTarget , latest != null , MealDay.today().getYear() , notice , compNotice);
    }

    // 결과지에서 온 것: 웹 BodySheetController.review가 확인 화면에 넣는 것과 같은 값
    // pending이 null이면 읽은 값이 사라진 것이라 처음 넣는지만 알린다 (웹은 사진과 신체변화 없이 칸만 보인다)
    // 신체변화의 줄은 칸의 검사일로 본다 (그날은 "지금 측정", 그 뒤의 날, 측정이 이미 있는 날은 넣지 않는다)
    private AppSheet.Info sheetOf(Long memberId , BodySheetService.Pending pending , BodyCompForm form){
        boolean hasComps = bodyCompService.hasAny(memberId);
        if(pending == null){
            return new AppSheet.Info(null , 0 , null , List.of() , 0 , hasComps);
        }
        List<AppSheet.History> history = new ArrayList<>();
        for(BodySheetController.HistoryRow row : BodySheetController.historyRows(pending.history() , form , bodyCompService.measuredDays(memberId))){
            history.add(new AppSheet.History(row.when() , row.values() , row.importable() , row.note()));
        }
        long importable = history.stream().filter(AppSheet.History::importable).count();
        return new AppSheet.Info(pending.token() , BodySheetController.readCount(pending) , BodySheetController.heightText(pending) , history , importable ,
                hasComps);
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
