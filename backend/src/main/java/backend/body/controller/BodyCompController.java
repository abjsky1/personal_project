package backend.body.controller;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.body.model.dto.BodyCompForm;
import backend.body.model.entity.BodyCompValues;
import backend.body.model.vo.BodyCompCheck;
import backend.body.service.BodyCompService;
import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.post.model.vo.MealDay;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 체성분 직접 입력, 고치기, 지우기 (JM-118, 기획서 20.10의 7, 9, 영양 기준 자료 6.1, 6.2). 목록과 변화 그래프는 몸 화면(BodyController)에 있다
// /me 아래라 회원 화면의 문지기(MemberPageInterceptor)가 함께 돈다: 회원 기능이 꺼져 있으면 404, form은 양식 토큰, 화면을 브라우저에 남기지 않는다
// 다른 회원의 측정 번호를 넣으면 없는 측정처럼 404
@Controller
@RequiredArgsConstructor
public class BodyCompController {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    // 몸 화면의 체성분 묶음으로 돌아간다
    private static final String BACK = "redirect:/me/body#body-comps";

    // 화면이 접어 두는 묶음: 연구항목과 더 보기 (기획서 20.10의 9)
    static final List<String> RESEARCH = List.of("fatFreeMassKg" , "bmrKcal" , "visceralFatLevel" , "waistCm" , "waistHipRatio");
    static final List<String> MORE = List.of("totalBodyWaterL" , "proteinKg" , "mineralKg" , "bmi" , "inbodyScore" , "phaseAngleDeg" , "deviceModel");

    private final BodyCompService bodyCompService;

    @GetMapping("/me/body/compositions/new")
    public String newForm(HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        model.addAttribute("bodyCompForm" , BodyCompForm.empty(MealDay.today()));
        model.addAttribute("hasComps" , bodyCompService.hasAny(me.id()));
        return "member/body-composition";
    }

    @PostMapping("/me/body/compositions")
    public String create(@ModelAttribute("bodyCompForm") BodyCompForm form , BindingResult bindingResult , HttpServletRequest request , Model model ,
            RedirectAttributes redirectAttributes){
        return save(null , form , bindingResult , request , model , redirectAttributes);
    }

    // 측정 하나의 모든 칸 보기와 고치기, 지우기
    @GetMapping("/me/body/compositions/{id}")
    public String edit(@PathVariable Long id , HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        BodyCompService.CompView view = bodyCompService.view(me.id() , id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        BodyCompForm form = BodyCompForm.from(view.comp());
        BodyCompCheck.Result checked = recheck(view);
        model.addAttribute("bodyCompForm" , form);
        model.addAttribute("checked" , checked);
        model.addAttribute("compId" , id);
        model.addAttribute("hasComps" , true);
        addOpen(model , form , null , checked);
        return "member/body-composition";
    }

    @PostMapping("/me/body/compositions/{id}")
    public String update(@PathVariable Long id , @ModelAttribute("bodyCompForm") BodyCompForm form , BindingResult bindingResult , HttpServletRequest request ,
            Model model , RedirectAttributes redirectAttributes){
        return save(id , form , bindingResult , request , model , redirectAttributes);
    }

    @PostMapping("/me/body/compositions/{id}/delete")
    public String delete(@PathVariable Long id , HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        boolean deleted = bodyCompService.delete(me.id() , id);
        redirectAttributes.addFlashAttribute("compNotice" , deleted ? BodyCompForm.DELETED_NOTICE : BodyCompForm.NOTHING_TO_DELETE_NOTICE);
        return BACK;
    }

    // 체성분 모두 지우기 (동의를 거두는 것과 같다). 한 번 더 확인하는 칸에 표시해야 지운다
    @PostMapping("/me/body/compositions/delete-all")
    public String deleteAll(@RequestParam(defaultValue = "false") boolean confirm , HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(!confirm){
            redirectAttributes.addFlashAttribute("compNotice" , BodyCompForm.CONFIRM_MESSAGE);
            return BACK;
        }
        int deleted = bodyCompService.deleteAll(me.id());
        redirectAttributes.addFlashAttribute("compNotice" , BodyCompForm.deletedAllNotice(deleted));
        return BACK;
    }

    // 넣기와 고치기 (id가 null이면 넣기)
    private String save(Long id , BodyCompForm form , BindingResult bindingResult , HttpServletRequest request , Model model ,
            RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        BodyCompValues values = form.check(bindingResult , LocalDateTime.now(KOREA));
        if(!bindingResult.hasErrors()){
            BodyCompService.Saved saved = bodyCompService.save(me.id() , id , values , form.isConsent() , form.isAccept());
            model.addAttribute("checked" , saved.checked());
            switch(saved.result()){
                case SAVED -> {
                    redirectAttributes.addFlashAttribute("compNotice" , id == null ? BodyCompForm.SAVED_NOTICE : BodyCompForm.CHANGED_NOTICE);
                    return BACK;
                }
                case NOT_FOUND -> throw new BusinessException(ErrorCode.NOT_FOUND);
                // 그사이 탈퇴한 회원: 이 브라우저의 로그인도 끝났다
                case GONE -> {
                    return "redirect:/login";
                }
                default -> explain(saved.result() , bindingResult);
            }
        }
        model.addAttribute("compId" , id);
        model.addAttribute("hasComps" , id != null || bodyCompService.hasAny(me.id()));
        addOpen(model , form , bindingResult , (BodyCompCheck.Result) model.getAttribute("checked"));
        return "member/body-composition";
    }

    // 저장한 측정을 저장 단추를 눌렀을 때와 똑같이 맞춰 본다 (고치기 화면, 앱의 측정 하나 JM-147)
    // 서버가 채웠던 칸은 고치기 화면처럼 비우고, 지금의 키로 다시 채운다
    // (몸 정보의 키를 바꾸거나 지운 뒤에, 넣지도 않은 BMI가 노랗게 되거나 사라질 BMI를 "계산한 값"으로 보이지 않게)
    static BodyCompCheck.Result recheck(BodyCompService.CompView view){
        BodyCompValues stored = view.comp().values();
        List<String> computed = view.comp().computedList();
        BodyCompValues entered = stored.withComputed(computed.contains("fatFreeMassKg") ? null : stored.fatFreeMassKg() ,
                computed.contains("bodyFatPct") ? null : stored.bodyFatPct() , computed.contains("bmi") ? null : stored.bmi());
        return BodyCompCheck.check(entered , view.heightCm());
    }

    // 저장하지 않은 까닭을 화면의 문구로 (결과지 사진으로 넣기도 같은 문구를 쓴다, JM-119). SAVED, NOT_FOUND, GONE은 부른 쪽이 다룬다
    static void explain(BodyCompService.SaveResult result , BindingResult bindingResult){
        switch(result){
            case LOOK -> bindingResult.reject("look" , "어긋난 칸이 있어요. 결과지와 한 번 더 확인해 주세요. 결과지와 같으면 \"이대로 저장\"을 눌러 주세요.");
            case NEED_CONSENT -> bindingResult.rejectValue("consent" , "required" , "체성분을 저장하려면 동의가 필요해요.");
            case DUPLICATE -> bindingResult.rejectValue("measuredDate" , "duplicate" ,
                    "이 검사일시의 측정이 이미 있어요. 목록에서 그 측정을 고치거나, 검사 시각을 넣어 주세요.");
            case TOO_MANY -> bindingResult.reject("tooMany" , "측정은 " + BodyCompService.MAX_PER_MEMBER + "개까지 넣을 수 있어요. 지난 측정을 지운 뒤에 넣어 주세요.");
            default -> {
            }
        }
    }

    // 접어 둔 묶음은 넣은 값이나 틀린 칸의 문구, 노란 칸이 있으면 펼쳐 둔다 (고칠 칸이 접힌 채 숨지 않게)
    static void addOpen(Model model , BodyCompForm form , BindingResult result , BodyCompCheck.Result checked){
        model.addAttribute("researchOpen" , open(RESEARCH , form , result , checked));
        model.addAttribute("moreOpen" , open(MORE , form , result , checked));
    }

    private static boolean open(List<String> fields , BodyCompForm form , BindingResult result , BodyCompCheck.Result checked){
        BeanWrapper wrapper = new BeanWrapperImpl(form);
        for(String field : fields){
            if(wrapper.getPropertyValue(field) instanceof String text && !text.isBlank()){
                return true;
            }
            if(result != null && result.hasFieldErrors(field)){
                return true;
            }
            if(checked != null && checked.flagged(field)){
                return true;
            }
        }
        return false;
    }
}
