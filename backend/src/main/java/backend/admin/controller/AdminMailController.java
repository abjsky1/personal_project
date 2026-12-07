package backend.admin.controller;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.admin.auth.AdminAuthService;
import backend.mail.model.entity.MailEvent;
import backend.mail.model.repository.MailEventRepository;
import backend.member.service.SesMemberMailer;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 관리자 화면의 메일 쪽 (JM-114 둘째 조각, 기획서 20.7). 들어오는 사람 확인은 다른 관리자 화면과 같다 (AdminSessionInterceptor, POST는 CSRF 값도)
// - /admin/mail: 시험 메일 단추와 최근 메일 알림 50줄 (mail_events)
// - /admin/mail/test: SES 메일박스 시뮬레이터로 시험 메일 한 통. 운영(app.member.mailer=ses)에서만 된다
@Controller
@RequestMapping("/admin/mail")
@RequiredArgsConstructor
public class AdminMailController {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    // 자주 보는 까닭을 우리말로. 없는 것은 SES의 값 그대로 보여 준다
    private static final Map<String,String> DETAILS = Map.of(
            "Permanent/General" , "영구 반송" ,
            "Permanent/NoEmail" , "없는 주소" ,
            "Permanent/Suppressed" , "SES 전체 금지 목록" ,
            "Permanent/OnAccountSuppressionList" , "우리 금지 목록이라 보내지 않음" ,
            "Transient/MailboxFull" , "메일함 가득 참" ,
            "Transient/General" , "일시 반송" ,
            "OnAccountSuppressionList" , "우리 금지 목록이라 보내지 않음" ,
            "abuse" , "스팸 신고" ,
            "SpamDetected" , "스팸으로 의심받음" ,
            "MailboxFull" , "메일함 가득 참");

    private final AdminAuthService adminAuthService;
    private final MailEventRepository mailEventRepository;
    // SES로 보내는 빈. 운영에만 있다 (내 PC와 테스트에는 없어서 상자로 받는다)
    private final ObjectProvider<SesMemberMailer> sesMailer;

    // 화면의 한 줄. at: 알림이 생긴 때 (한국 시각)
    public record Row(String at , String type , String detail , String kind , String domain , Integer deliveryMs) {
    }

    @GetMapping
    public String mail(HttpServletRequest request , Model model){
        List<Row> rows = new ArrayList<>();
        for(MailEvent event : mailEventRepository.findTop50ByOrderByIdDesc()){
            rows.add(row(event));
        }
        model.addAttribute("events" , rows);
        model.addAttribute("sesOn" , sesMailer.getIfAvailable() != null);
        model.addAttribute("simulators" , SesMemberMailer.Simulator.values());
        model.addAttribute("csrf" , adminAuthService.csrfToken(request.getSession(false)));
        return "admin/mail";
    }

    // to: 시뮬레이터 이름 (SUCCESS, BOUNCE, COMPLAINT, SUPPRESSED). 다른 값이면 400
    @PostMapping("/test")
    public String test(@RequestParam SesMemberMailer.Simulator to , RedirectAttributes redirectAttributes){
        SesMemberMailer mailer = sesMailer.getIfAvailable();
        if(mailer == null){
            redirectAttributes.addFlashAttribute("message" , "이 서버는 SES로 메일을 보내지 않아 시험할 수 없습니다.");
        }
        else if(mailer.sendTest(to)){
            redirectAttributes.addFlashAttribute("message" , to.getLabel() + " 시험 메일을 보냈습니다. 몇 초 뒤 새로 고치면 아래에 알림이 보입니다.");
        }
        else{
            redirectAttributes.addFlashAttribute("message" , "SES가 메일을 받지 않았습니다. 앱 로그의 \"Mail send failed\" 줄을 보세요.");
        }
        return "redirect:/admin/mail";
    }

    static Row row(MailEvent event){
        String detail = event.getDetail();
        if(detail != null && DETAILS.containsKey(detail)){
            detail = DETAILS.get(detail) + " (" + detail + ")";
        }
        // 꼬리표가 없으면 SES 콘솔에서 직접 보낸 메일이다
        String kind = event.getKind() == null ? "콘솔" : event.getKind().getLabel();
        return new Row(WHEN.format(event.getEventAt().atZone(KOREA)) , event.getType().getLabel() , detail , kind ,
                event.getRecipientDomain() , event.getDeliveryMs());
    }
}
