package backend.post.controller;

import java.time.LocalDate;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.post.model.vo.MealDay;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 마이페이지의 내 글 (JM-115, 기획서 20.10): 로그인한 회원이 올린 글을 최신순 격자로. 공개와 나만 보기 모두
// 마이페이지의 내 기록 (JM-51, 기획서 20.5, 20.10의 5): 하루에 먹은 내 글을 끼니별로 묶고 칼로리와 탄단지를 더한다
// /me 아래라 회원 화면의 문지기(MemberPageInterceptor)가 함께 돈다: 회원 기능이 꺼져 있으면 404, 화면을 브라우저에 남기지 않는다
// 로그인하지 않았으면 로그인 화면으로 보낸다 (계정 화면과 같다)
@Controller
@RequiredArgsConstructor
public class MyPostsController {

    private final PostService postService;

    // 쪽 번호는 피드와 같은 규칙이다 (24개씩, 범위를 넘으면 마지막 쪽)
    @GetMapping("/me/posts")
    public String myPosts(@RequestParam(defaultValue = "1") int page , HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        model.addAttribute("feed" , postService.getMemberPosts(me.id() , page));
        model.addAttribute("pagerBase" , "/me/posts?page=");
        return "member/my-posts";
    }

    // date: 보는 날 ("2026-12-09"). 없거나 틀리거나 오늘보다 뒤면 오늘 (한국 날짜)
    @GetMapping("/me/days")
    public String myDays(@RequestParam(required = false) String date , HttpServletRequest request , Model model){
        LoginMember me = LoginMemberInterceptor.loginMemberOf(request);
        if(me == null){
            return "redirect:/login";
        }
        LocalDate today = MealDay.today();
        LocalDate day = MealDay.parseDay(date);
        if(day == null || day.isAfter(today)){
            day = today;
        }
        model.addAttribute("day" , postService.getMyDay(me.id() , day));
        return "member/my-days";
    }
}
