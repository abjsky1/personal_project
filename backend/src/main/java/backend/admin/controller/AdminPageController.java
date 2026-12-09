package backend.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import backend.admin.auth.AdminAuthService;
import backend.common.error.BusinessException;
import backend.post.model.dto.FeedPage;
import backend.post.service.PostService;
import backend.stats.service.StatsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

// 관리자 화면 (JM-82). 운영자 API(/api/admin, 화면 없음)와 달리 브라우저로 보고 누르는 화면이다.
// 주소는 어디에도 링크하지 않는다. 들어오는 사람 확인은 AdminAuthService, 로그인 뒤의 문지기는 AdminSessionInterceptor가 한다.
// - /admin/login: 등록한 노트북 브라우저에서, 관리자 비밀번호로
// - /admin/setup: 처음 한 번, 이 브라우저를 관리자 기기로 등록
// - /admin/stats: 운영 통계 (JM-75). 운영자 API(/api/admin/stats)와 같은 값을 서버에서 읽어 그린다
// - /admin/posts: 글 목록. 번호, 사진, 닉네임, 시각, AI 결과를 보고 지운다.
//   첫 쪽 위에는 AI가 음식이 아니라고 봐서 사진을 가린 글(검토할 사진, JM-80)을 모아 두고, 올리거나 지운다
// - /admin/archive: 보관함 (JM-132). 지운 글을 모아 보고, 운영자가 지운 글은 되돌리고, 지운 글은 완전히 지운다
@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminPageController {

    private final AdminAuthService adminAuthService;
    private final PostService postService;
    private final StatsService statsService;

    @GetMapping({"", "/"})
    public String home(){
        return "redirect:/admin/posts";
    }

    // 등록한 기기가 있는데 이 브라우저가 그 기기가 아니면, 비밀번호 칸 없이 안내만 보여 준다 (403)
    @GetMapping("/login")
    public String loginForm(HttpServletRequest request , HttpServletResponse response , Model model){
        adminAuthService.requireEnabled();
        if(adminAuthService.isLoggedIn(request.getSession(false))){
            return "redirect:/admin/posts";
        }
        return loginPage(request , response , model);
    }

    @PostMapping("/login")
    public String login(@RequestParam(defaultValue = "") String password , HttpServletRequest request ,
            HttpServletResponse response , Model model){
        adminAuthService.requireEnabled();
        switch(adminAuthService.login(request , password)){
            case LOGGED_IN:
                return "redirect:/admin/posts";
            case NEEDS_REGISTRATION:
                return "redirect:/admin/setup";
            case BLOCKED:
                response.setStatus(429);
                model.addAttribute("error" , "비밀번호를 여러 번 틀려서 15분 동안 막혔습니다. 잠시 후 다시 해 주세요.");
                break;
            case UNKNOWN_DEVICE:
                break;
            default:
                model.addAttribute("error" , "비밀번호가 맞지 않습니다.");
        }
        return loginPage(request , response , model);
    }

    private String loginPage(HttpServletRequest request , HttpServletResponse response , Model model){
        boolean registered = adminAuthService.deviceRegistered();
        boolean thisDevice = registered && adminAuthService.isRegisteredDevice(request);
        model.addAttribute("deviceRegistered" , registered);
        model.addAttribute("unknownDevice" , registered && !thisDevice);
        if(registered && !thisDevice){
            response.setStatus(403);
        }
        return "admin/login";
    }

    @GetMapping("/setup")
    public String setupForm(HttpServletRequest request , Model model){
        adminAuthService.requireEnabled();
        if(!adminAuthService.registrationPending(request.getSession(false))){
            return "redirect:/admin/login";
        }
        model.addAttribute("deviceLabel" , AdminAuthService.deviceLabel(request.getHeader("User-Agent")));
        return "admin/setup";
    }

    @PostMapping("/setup")
    public String setup(HttpServletRequest request , HttpServletResponse response){
        adminAuthService.requireEnabled();
        if(adminAuthService.registerDevice(request , response)){
            return "redirect:/admin/posts";
        }
        return "redirect:/admin/login";
    }

    @PostMapping("/logout")
    public String logout(HttpServletRequest request , RedirectAttributes redirectAttributes){
        adminAuthService.logout(request.getSession(false));
        redirectAttributes.addFlashAttribute("message" , "로그아웃했습니다.");
        return "redirect:/admin/login";
    }

    // 글 목록: 피드와 같은 순서(최신순, 24개씩)로, 지우지 않은 글을 보여 준다
    // 첫 쪽에는 사진을 가린 글(검토할 사진, JM-80)을 위에 따로 모아 보여 준다
    @GetMapping("/posts")
    public String posts(@RequestParam(defaultValue = "1") int page , HttpServletRequest request , Model model){
        FeedPage feed = postService.getAdminFeed(page);
        model.addAttribute("feed" , feed);
        if(feed.nav().page() == 1){
            model.addAttribute("held" , postService.getPhotoHeldPosts());
        }
        model.addAttribute("csrf" , adminAuthService.csrfToken(request.getSession(false)));
        return "admin/posts";
    }

    // 운영 통계 (JM-75). 운영자 API(/api/admin/stats)와 같은 값을 서버에서 읽어 그린다: 화면이 API를 부르지 않으므로 API 열쇠는 서버 밖으로 나가지 않는다
    // days: 오늘을 포함한 기간 (1~90일, 안 주면 7일). 범위 밖이면 400 에러 화면
    // csrf: 머리말의 로그아웃 폼이 보내는 값
    @GetMapping("/stats")
    public String stats(@RequestParam(defaultValue = "7") int days , HttpServletRequest request , Model model){
        model.addAttribute("stats" , statsService.getStats(days));
        model.addAttribute("days" , days);
        model.addAttribute("csrf" , adminAuthService.csrfToken(request.getSession(false)));
        return "admin/stats";
    }

    // 운영자 삭제: 운영자 API의 글 삭제와 같다 (상태만 바꾼다). 지운 글은 보관함(JM-132)으로 간다
    @PostMapping("/posts/{id}/delete")
    public String deletePost(@PathVariable Long id , @RequestParam(defaultValue = "1") int page ,
            RedirectAttributes redirectAttributes){
        postService.deleteByAdmin(id);
        redirectAttributes.addFlashAttribute("message" , id + "번 글을 지웠습니다. 보관함에서 되돌리거나 완전히 지울 수 있습니다.");
        return "redirect:/admin/posts?page=" + page;
    }

    // 보관함 (JM-132): 지운 글(운영자가 지운 글, 작성자가 지운 글)을 지운 시각이 늦은 순으로 24개씩 보여 준다
    @GetMapping("/archive")
    public String archive(@RequestParam(defaultValue = "1") int page , HttpServletRequest request , Model model){
        model.addAttribute("archive" , postService.getArchive(page));
        model.addAttribute("csrf" , adminAuthService.csrfToken(request.getSession(false)));
        return "admin/archive";
    }

    // 보관함의 되돌리기 (JM-132): 운영자가 지운 글을 지우기 전처럼 다시 보이게 한다 (나만 보기 글은 글쓴 회원에게만, 가린 사진은 계속 가림).
    // 되돌리지 못하면(작성자가 지운 글, 주인이 탈퇴한 나만 보기 글, 그새 완전히 지운 글) 에러 화면 대신 보관함 위에 붉은 알림으로 까닭을 보여 준다
    @PostMapping("/archive/{id}/restore")
    public String restore(@PathVariable Long id , @RequestParam(defaultValue = "1") int page ,
            RedirectAttributes redirectAttributes){
        try{
            postService.restoreByAdmin(id);
            redirectAttributes.addFlashAttribute("message" , id + "번 글을 되돌렸습니다. 지우기 전처럼 다시 보입니다.");
        }catch(BusinessException e){
            redirectAttributes.addFlashAttribute("error" , id + "번 글을 되돌리지 못했습니다. " + e.getErrorCode().getMessage());
        }
        return "redirect:/admin/archive?page=" + page;
    }

    // 보관함의 완전 삭제 (JM-132): 사진 파일과 댓글, 위치, AI 기록까지 DB와 저장소에서 지운다. 되돌릴 수 없다.
    // 지우지 못하면(AI가 아직 처리 중, 사진 파일을 지우지 못함 등) 보관함 위에 붉은 알림으로 까닭을 보여 준다
    @PostMapping("/archive/{id}/purge")
    public String purge(@PathVariable Long id , @RequestParam(defaultValue = "1") int page ,
            RedirectAttributes redirectAttributes){
        try{
            postService.purgeByAdmin(id);
            redirectAttributes.addFlashAttribute("message" , id + "번 글을 완전히 지웠습니다. 사진, 댓글, 위치, AI 기록도 함께 지웠습니다.");
        }catch(BusinessException e){
            redirectAttributes.addFlashAttribute("error" , id + "번 글을 완전히 지우지 못했습니다. " + e.getErrorCode().getMessage());
        }
        return "redirect:/admin/archive?page=" + page;
    }

    // 사진 검토의 "올리기" (JM-80): 가렸던 사진을 피드와 글 화면에 보이게 한다. 운영자 API의 사진 올리기와 같다
    @PostMapping("/posts/{id}/approve")
    public String approvePhoto(@PathVariable Long id , @RequestParam(defaultValue = "1") int page ,
            RedirectAttributes redirectAttributes){
        postService.approvePhotoByAdmin(id);
        redirectAttributes.addFlashAttribute("message" , id + "번 글의 사진을 올렸습니다. 이제 피드에 사진이 보입니다.");
        return "redirect:/admin/posts?page=" + page;
    }
}
