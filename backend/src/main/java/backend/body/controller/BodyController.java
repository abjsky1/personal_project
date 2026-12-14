package backend.body.controller;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.body.model.dto.BodyBasis;
import backend.body.model.dto.BodyForm;
import backend.body.model.dto.BodyPage;
import backend.body.model.dto.CompChart;
import backend.body.model.dto.CompRow;
import backend.body.model.dto.MyTarget;
import backend.body.model.entity.BodyComposition;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.MemberBody;
import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Goal;
import backend.body.model.entity.WorkStyle;
import backend.body.model.vo.Kdri2025;
import backend.body.service.BodyService;
import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.post.model.vo.MealDay;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 마이페이지의 몸 (JM-116, 기획서 20.3, 20.10의 6, 20.11): 성별, 출생 연도, 키, 몸무게, 활동 질문 셋과 지금의 하루 권장량
// /me 아래라 회원 화면의 문지기(MemberPageInterceptor)가 함께 돈다: 회원 기능이 꺼져 있으면 404, form은 양식 토큰, 화면을 브라우저에 남기지 않는다
// 로그인하지 않았으면 로그인 화면으로 보낸다 (계정 화면과 같다)
@Controller
@RequiredArgsConstructor
public class BodyController {

    // "2026년 12월 9일" (몸 정보에 동의한 날)
    private static final DateTimeFormatter CONSENTED = DateTimeFormatter.ofPattern("yyyy년 M월 d일").withZone(ZoneId.of("Asia/Seoul"));

    private final BodyService bodyService;

    @GetMapping("/me/body")
    public String body(HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        BodyPage page = bodyService.page(me.id());
        model.addAttribute("bodyForm" , BodyForm.from(page.body().map(MemberBody::values).orElse(null)));
        addPage(page , model);
        return "member/my-body";
    }

    @PostMapping("/me/body")
    public String save(@ModelAttribute("bodyForm") BodyForm form , BindingResult bindingResult , HttpServletRequest request , Model model ,
            RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        BodyValues values = form.check(bindingResult , MealDay.today().getYear());
        if(!bindingResult.hasErrors() && values.isBlank()){
            bindingResult.reject("blank" , BodyForm.BLANK_MESSAGE);
        }
        if(!bindingResult.hasErrors()){
            switch(bodyService.save(me.id() , values , form.isConsent())){
                case SAVED -> {
                    redirectAttributes.addFlashAttribute("bodyNotice" , BodyForm.SAVED_NOTICE);
                    return "redirect:/me/body";
                }
                case NEED_CONSENT -> bindingResult.rejectValue("consent" , "required" , BodyForm.CONSENT_MESSAGE);
                // 그사이 탈퇴한 회원: 이 브라우저의 로그인도 끝났다
                case GONE -> {
                    return "redirect:/login";
                }
            }
        }
        addPage(bodyService.page(me.id()) , model);
        return "member/my-body";
    }

    // 몸 정보 지우기 (동의를 거두는 것과 같다)
    @PostMapping("/me/body/delete")
    public String delete(HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        boolean deleted = bodyService.delete(me.id());
        redirectAttributes.addFlashAttribute("bodyNotice" , deleted ? BodyForm.DELETED_NOTICE : BodyForm.NOTHING_TO_DELETE_NOTICE);
        return "redirect:/me/body";
    }

    // 화면의 나머지: 지금의 권장량, 동의한 날, 선택 칸의 목록, 출생 연도 칸의 범위
    // 체성분 (JM-118): 체성분 기준 하루 칼로리(권장량의 둘째 줄), 변화 그래프, 측정 목록, 권장량에 넣은 체중이 어느 측정의 것인지
    private void addPage(BodyPage page , Model model){
        int thisYear = MealDay.today().getYear();
        BodyBasis basis = BodyService.basisOf(page.body() , BodyService.latestWithWeight(page.comps()));
        MyTarget myTarget = bodyService.targetOf(basis);
        model.addAttribute("myTarget" , myTarget);
        model.addAttribute("bodyBasis" , basis);
        BodyComposition latest = BodyService.latestForTarget(page.comps());
        model.addAttribute("compTarget" , BodyService.compTargetOf(latest , myTarget , page.body()));
        // 제지방량이나 기초대사량이 있는 측정은 있다: 체성분 기준이 없으면 식의 값이 너무 작아서다 (화면의 안내를 가른다)
        model.addAttribute("hasCompBase" , latest != null);
        model.addAttribute("compChart" , CompChart.of(page.comps() , thisYear));
        model.addAttribute("compRows" , page.comps().stream().map(comp -> CompRow.of(comp , thisYear)).toList());
        model.addAttribute("hasBody" , page.body().isPresent());
        page.body().ifPresent(found -> model.addAttribute("consentedOn" , CONSENTED.format(found.getConsentedAt())));
        model.addAttribute("workStyles" , WorkStyle.values());
        model.addAttribute("exerciseBands" , ExerciseBand.values());
        model.addAttribute("goals" , Goal.values());
        model.addAttribute("yearFrom" , thisYear - BodyForm.OLDEST_AGE);
        model.addAttribute("yearTo" , thisYear - BodyForm.YOUNGEST_AGE);
        model.addAttribute("adultAge" , Kdri2025.ADULT_AGE);
    }
}
