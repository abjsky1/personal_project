package backend.push.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.member.web.MemberCookies;
import backend.push.model.dto.ReminderForm;
import backend.push.service.MealReminderService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 끼니 알림 설정 (JM-120, 기획서 20.8, 20.10의 10). 마이페이지 계정 탭의 "끼니 알림"에서 연다
// form의 _csrf는 회원 화면의 길잡이(MemberPageInterceptor)가 본다. 기기 등록과 끊기도 화면의 script가 같은 _csrf를 실어 보낸다
@Controller
@RequiredArgsConstructor
public class ReminderController {

    private final MealReminderService mealReminderService;

    @GetMapping("/me/account/reminders")
    public String page(HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        model.addAttribute("form" , mealReminderService.form(me.id()));
        model.addAttribute("page" , mealReminderService.page(me.id()));
        return "member/account-reminders";
    }

    @PostMapping("/me/account/reminders")
    public String save(@Valid @ModelAttribute("form") ReminderForm form , BindingResult bindingResult , HttpServletRequest request , Model model ,
            RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(bindingResult.hasErrors()){
            model.addAttribute("page" , mealReminderService.page(me.id()));
            return "member/account-reminders";
        }
        if(!mealReminderService.save(me.id() , form)){
            return "redirect:/login";
        }
        redirectAttributes.addFlashAttribute("remindersNotice" , form.isEnabled() ? "저장했어요. 끼니 30분 전에 알려 드릴게요." : "저장했어요. 알림을 껐어요.");
        return "redirect:/me/account/reminders";
    }

    // 이 기기에서 알림 받기: 브라우저가 만든 푸시 자리(주소와 열쇠 둘)를 받는다. 답은 {"result": "OK"} 같은 JSON (화면의 script가 읽는다)
    @PostMapping("/me/account/reminders/devices")
    @ResponseBody
    public ResponseEntity<Map<String , String>> subscribe(@RequestParam(required = false) String endpoint ,
            @RequestParam(required = false) String p256dh , @RequestParam(required = false) String auth , HttpServletRequest request){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("result" , "LOGIN"));
        }
        MealReminderService.Subscribed result = mealReminderService.subscribe(me.id() , MemberCookies.read(request , MemberCookies.LOGIN) ,
                endpoint , p256dh , auth , request.getHeader("User-Agent"));
        HttpStatus status = result == MealReminderService.Subscribed.OK ? HttpStatus.OK : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status).body(Map.of("result" , result.name()));
    }

    // 이 기기 끊기 (브라우저 쪽 구독은 화면의 script가 먼저 끊는다)
    @PostMapping("/me/account/reminders/devices/remove")
    @ResponseBody
    public ResponseEntity<Map<String , String>> unsubscribe(@RequestParam(required = false) String endpoint , HttpServletRequest request){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("result" , "LOGIN"));
        }
        mealReminderService.unsubscribe(me.id() , endpoint);
        return ResponseEntity.ok(Map.of("result" , "OK"));
    }

    // 시험 알림 보내기: 지금 숫자로 회원의 기기 모두에 한 번
    @PostMapping("/me/account/reminders/test")
    public String test(HttpServletRequest request , RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        int sent = mealReminderService.sendTest(me.id());
        String notice;
        if(sent < 0){
            notice = "시험 알림은 하루에 " + MealReminderService.testsPerDay() + "번까지 보낼 수 있어요.";
        }
        else if(sent == 0){
            notice = "알림을 받을 기기가 없어요. 먼저 \"이 기기에서 알림 받기\"를 눌러 주세요.";
        }
        else{
            notice = "기기 " + sent + "대에 시험 알림을 보냈어요.";
        }
        redirectAttributes.addFlashAttribute("remindersNotice" , notice);
        return "redirect:/me/account/reminders";
    }
}
