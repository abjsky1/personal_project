package backend.body.controller;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.body.model.dto.BodyCompForm;
import backend.body.model.entity.BodyCompValues;
import backend.body.model.vo.BodyCompCheck;
import backend.body.model.vo.SheetValues;
import backend.body.service.BodyCompService;
import backend.body.service.BodySheetService;
import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 결과지 사진으로 넣기 (JM-119, 기획서 20.10의 8, 20.11, 영양 기준 자료 6.3)
// 1. 사진 고르기와 가리기 (GET /me/body/compositions/photo): 화면에서 회원번호 칸을 검은 상자로 가리고, 가린 사진만 보낸다
// 2. 읽기 (POST /me/body/compositions/read): AI가 읽고 확인 화면의 주소를 돌려준다. 화면의 스크립트가 불러서 답은 JSON
// 3. 확인 (GET /me/body/compositions/photo?read=…): 직접 입력과 같은 칸에 읽은 값을 채운다. 위에 가린 사진(이 브라우저에만 잠시 둔다), 아래에 신체변화
// 4. 저장 (POST /me/body/compositions/photo): 직접 입력과 같은 검사와 맞춰 보기를 거쳐 PHOTO로 저장한다. 고르면 지난 측정도 HISTORY로
// /me 아래라 회원 화면의 문지기(MemberPageInterceptor)가 함께 돈다: 회원 기능이 꺼져 있으면 404, POST는 양식 토큰, 화면을 브라우저에 남기지 않는다
@Controller
@RequiredArgsConstructor
public class BodySheetController {

    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final String BACK = "redirect:/me/body#body-comps";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH:mm");

    private final BodySheetService bodySheetService;
    private final BodyCompService bodyCompService;

    // 신체변화의 줄 하나 (확인 화면). importable: 가져오기를 고르면 넣는 줄 / note: 넣지 않는 까닭 (지금 측정, 이미 있는 날)
    public record HistoryRow(String when , String values , boolean importable , String note) {
    }

    @GetMapping("/me/body/compositions/photo")
    public String photo(@RequestParam(required = false) String read , HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        if(read == null){
            return "member/body-sheet";
        }
        Optional<BodySheetService.Pending> pending = bodySheetService.pending(me.id() , read);
        if(pending.isEmpty()){
            model.addAttribute("sheetNotice" , "읽은 값이 오래되어 지웠어요. 사진을 다시 골라 주세요.");
            return "member/body-sheet";
        }
        // 읽은 값으로 칸을 채우고, 저장 단추를 눌렀을 때와 같은 검사와 맞춰 보기를 해서 틀린 칸과 노란 칸을 처음부터 보인다
        BodyCompForm form = BodySheetService.formOf(pending.get());
        BindingResult bindingResult = new BeanPropertyBindingResult(form , "bodyCompForm");
        // 틀린 칸이 있으면 맞춰 보지 않는다 (저장 단추를 눌렀을 때와 같다. 틀린 칸의 문구만 보인다)
        BodyCompValues values = form.check(bindingResult , LocalDateTime.now(KOREA));
        BodyCompCheck.Result checked = null;
        if(!bindingResult.hasErrors()){
            checked = BodyCompCheck.check(values , bodyCompService.heightForSheet(me.id() , pending.get().heightCm()));
            model.addAttribute("checked" , checked);
        }
        model.addAttribute("bodyCompForm" , form);
        model.addAttribute(BindingResult.MODEL_KEY_PREFIX + "bodyCompForm" , bindingResult);
        return review(me , pending.get() , form , bindingResult , checked , model);
    }

    // 가린 사진을 읽는다. 답: {"next": 확인 화면 주소} 또는 {"message": 화면에 보일 까닭}
    @PostMapping("/me/body/compositions/read")
    @ResponseBody
    public ResponseEntity<Map<String,String>> read(@RequestParam(required = false) MultipartFile photo , HttpServletRequest request){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message" , "로그인이 풀렸어요. 다시 로그인해 주세요."));
        }
        if(photo == null || photo.isEmpty() || photo.getSize() > BodySheetService.MAX_PHOTO_BYTES){
            return ResponseEntity.badRequest().body(Map.of("message" , "사진을 다시 골라 주세요."));
        }
        // 사진의 바이트는 읽을 자리를 얻은 뒤에 꺼낸다 (BodySheetService.read)
        BodySheetService.Outcome outcome = bodySheetService.read(me.id() , photo::getBytes);
        return switch(outcome.result()){
            case READ -> ResponseEntity.ok(Map.of("next" , "/me/body/compositions/photo?read=" + outcome.token()));
            case NOT_SHEET -> ResponseEntity.ok(Map.of("message" , "체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요."));
            case LIMIT -> ResponseEntity.ok(Map.of("message" , "오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요."));
            case FAILED -> ResponseEntity.ok(Map.of("message" , "결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요."));
            case BAD_PHOTO -> ResponseEntity.badRequest().body(Map.of("message" , "사진을 다시 골라 주세요."));
            case BUSY -> ResponseEntity.ok(Map.of("message" , "지금 결과지를 읽는 사람이 많아요. 잠시 뒤 다시 해 주세요."));
        };
    }

    // 확인하고 저장. history: "지난 측정도 가져오기"를 골랐는지
    @PostMapping("/me/body/compositions/photo")
    public String save(@RequestParam(required = false) String read , @RequestParam(defaultValue = "false") boolean history ,
            @ModelAttribute("bodyCompForm") BodyCompForm form , BindingResult bindingResult , HttpServletRequest request , Model model ,
            RedirectAttributes redirectAttributes){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        // 읽은 값이 사라졌어도(배포, 한 시간이 지남) 회원이 확인한 칸은 저장한다. AI가 처음 읽은 값과 지난 측정만 빠진다
        Optional<BodySheetService.Pending> pending = bodySheetService.pending(me.id() , read);
        BodyCompValues values = form.check(bindingResult , LocalDateTime.now(KOREA));
        if(!bindingResult.hasErrors()){
            BodyCompService.SheetPart sheet = new BodyCompService.SheetPart(pending.map(BodySheetService.Pending::heightCm).orElse(null) ,
                    pending.map(bodySheetService::aiReadJson).orElse(null));
            List<SheetValues.HistoryLine> lines = history && pending.isPresent() ? pending.get().history() : List.of();
            BodyCompService.Saved saved = bodyCompService.savePhoto(me.id() , values , form.isConsent() , form.isAccept() , sheet , lines);
            model.addAttribute("checked" , saved.checked());
            switch(saved.result()){
                case SAVED -> {
                    pending.ifPresent(kept -> bodySheetService.finish(me.id() , kept , form , saved.imported()));
                    String notice = BodyCompForm.SAVED_NOTICE;
                    if(saved.imported() > 0){
                        notice += " 지난 측정 " + saved.imported() + "개도 가져왔어요.";
                    }
                    else if(history && pending.isEmpty()){
                        notice += " 읽은 지 오래되어 지난 측정은 가져오지 못했어요.";
                    }
                    redirectAttributes.addFlashAttribute("compNotice" , notice);
                    return BACK;
                }
                // 그사이 탈퇴한 회원: 이 브라우저의 로그인도 끝났다
                case GONE -> {
                    return "redirect:/login";
                }
                default -> BodyCompController.explain(saved.result() , bindingResult);
            }
        }
        // 다시 보이는 화면(동의, 맞춰 보기, 틀린 칸)에서도 "지난 측정도 가져오기"를 고른 그대로 둔다
        model.addAttribute("sheetHistoryChecked" , history);
        return review(me , pending.orElse(null) , form , bindingResult , (BodyCompCheck.Result) model.getAttribute("checked") , model);
    }

    // 확인 화면 (직접 입력 화면에 사진, 읽은 칸 수, 신체변화를 더한다). pending이 null이면 읽은 값이 사라진 것: 칸만 보인다
    private String review(LoginMember me , BodySheetService.Pending pending , BodyCompForm form , BindingResult bindingResult , BodyCompCheck.Result checked ,
            Model model){
        model.addAttribute("sheet" , true);
        model.addAttribute("hasComps" , bodyCompService.hasAny(me.id()));
        if(pending != null){
            model.addAttribute("sheetToken" , pending.token());
            model.addAttribute("sheetRead" , pending.aiRead().keySet().stream().filter(field -> !List.of("measuredDate" , "measuredTime" , "deviceModel").contains(field))
                    .count());
            List<HistoryRow> rows = historyRows(pending.history() , form , bodyCompService.measuredDays(me.id()));
            model.addAttribute("sheetHistory" , rows);
            model.addAttribute("sheetImportable" , rows.stream().filter(HistoryRow::importable).count());
            // 맞춰 보기 4번(BMI)은 결과지의 신장으로 본다. 화면에 그 신장을 알린다 (몸 정보의 키와 달라도 놀라지 않게)
            if(pending.heightCm() != null){
                model.addAttribute("sheetHeight" , pending.heightCm().stripTrailingZeros().toPlainString());
            }
        }
        BodyCompController.addOpen(model , form , bindingResult , checked);
        return "member/body-composition";
    }

    // 신체변화의 줄을 화면에 보일 모양으로. 지금 측정의 날, 측정이 이미 있는 날, 검사일 뒤의 날(잘못 읽은 날짜)은 넣지 않는다
    // (넣을 때도 같은 규칙, BodyCompService.importHistory)
    private static List<HistoryRow> historyRows(List<SheetValues.HistoryLine> lines , BodyCompForm form , Set<LocalDate> measuredDays){
        LocalDate current = null;
        try{
            current = form.getMeasuredDate() == null ? null : LocalDate.parse(form.getMeasuredDate().trim());
        }catch(RuntimeException e){
            current = null;
        }
        List<HistoryRow> rows = new ArrayList<>();
        for(SheetValues.HistoryLine line : lines){
            LocalDate day = line.measuredAt().toLocalDate();
            String note = null;
            if(day.equals(current)){
                note = "지금 측정";
            }
            else if(current != null && day.isAfter(current)){
                note = "검사일 뒤의 날";
            }
            else if(measuredDays.contains(day)){
                note = "이미 있는 날";
            }
            rows.add(new HistoryRow(line.measuredAt().format(WHEN) , valuesOf(line) , note == null , note));
        }
        return rows;
    }

    private static String valuesOf(SheetValues.HistoryLine line){
        List<String> parts = new ArrayList<>();
        if(line.weightKg() != null){
            parts.add("체중 " + plain(line.weightKg()) + " kg");
        }
        if(line.skeletalMuscleKg() != null){
            parts.add("골격근량 " + plain(line.skeletalMuscleKg()) + " kg");
        }
        if(line.bodyFatPct() != null){
            parts.add("체지방률 " + plain(line.bodyFatPct()) + "%");
        }
        return String.join(", " , parts);
    }

    // 세 값 모두 소수 한 자리 칸이라 결과지처럼 68.0으로 보인다
    private static String plain(BigDecimal value){
        return value.setScale(1 , RoundingMode.HALF_UP).toPlainString();
    }
}
