package backend.body.controller;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.body.model.dto.BodyForm;
import backend.body.model.entity.BodyValues;
import backend.body.model.entity.ExerciseBand;
import backend.body.model.entity.Goal;
import backend.body.model.entity.MemberBody;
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
        Optional<MemberBody> body = bodyService.find(me.id());
        model.addAttribute("bodyForm" , BodyForm.from(body.map(MemberBody::values).orElse(null)));
        addPage(body , model);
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
            bindingResult.reject("blank" , "한 칸 이상 넣어 주세요. 몸 정보를 모두 지우려면 아래의 \"몸 정보 지우기\"를 눌러 주세요.");
        }
        if(!bindingResult.hasErrors()){
            switch(bodyService.save(me.id() , values , form.isConsent())){
                case SAVED -> {
                    redirectAttributes.addFlashAttribute("bodyNotice" , "몸 정보를 저장했어요.");
                    return "redirect:/me/body";
                }
                case NEED_CONSENT -> bindingResult.rejectValue("consent" , "required" , "몸 정보를 저장하려면 동의가 필요해요.");
                // 그사이 탈퇴한 회원: 이 브라우저의 로그인도 끝났다
                case GONE -> {
                    return "redirect:/login";
                }
            }
        }
        addPage(bodyService.find(me.id()) , model);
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
        redirectAttributes.addFlashAttribute("bodyNotice" , deleted ? "몸 정보를 지웠어요." : "지울 몸 정보가 없어요.");
        return "redirect:/me/body";
    }

    // 화면의 나머지: 지금의 권장량, 동의한 날, 선택 칸의 목록, 출생 연도 칸의 범위
    private void addPage(Optional<MemberBody> body , Model model){
        int thisYear = MealDay.today().getYear();
        model.addAttribute("myTarget" , bodyService.targetOf(body));
        model.addAttribute("hasBody" , body.isPresent());
        body.ifPresent(found -> model.addAttribute("consentedOn" , CONSENTED.format(found.getConsentedAt())));
        model.addAttribute("workStyles" , WorkStyle.values());
        model.addAttribute("exerciseBands" , ExerciseBand.values());
        model.addAttribute("goals" , Goal.values());
        model.addAttribute("yearFrom" , thisYear - BodyForm.OLDEST_AGE);
        model.addAttribute("yearTo" , thisYear - BodyForm.YOUNGEST_AGE);
        model.addAttribute("adultAge" , Kdri2025.ADULT_AGE);
    }
}
