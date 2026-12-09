package backend.post.controller;

import java.time.LocalDate;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import backend.body.model.dto.DayCompare;
import backend.body.model.dto.MyDayWithTarget;
import backend.body.model.dto.MyTarget;
import backend.body.service.BodyService;
import backend.member.model.dto.LoginMember;
import backend.member.web.LoginMemberInterceptor;
import backend.post.model.dto.MyDay;
import backend.post.model.vo.MealDay;
import backend.post.service.PostService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// 마이페이지의 내 글 (JM-115, 기획서 20.10): 로그인한 회원이 올린 글을 최신순 격자로. 공개와 나만 보기 모두
// 마이페이지의 내 기록 (JM-51, 기획서 20.5, 20.10의 5): 하루에 먹은 내 글을 끼니별로 묶고 칼로리와 탄단지를 더한다
// 몸 정보가 있으면 하루 권장량과 견준다 (JM-116)
// /me 아래라 회원 화면의 문지기(MemberPageInterceptor)가 함께 돈다: 회원 기능이 꺼져 있으면 404, 화면을 브라우저에 남기지 않는다
// 로그인하지 않았으면 로그인 화면으로 보낸다 (계정 화면과 같다)
@Controller
@RequiredArgsConstructor
public class MyPostsController {

    // 내 기록에서 볼 수 있는 가장 먼 날. 찍먹이 생기기(2026-11) 한참 전이라 실제 글의 먹은 날은 모두 이 뒤다
    private static final LocalDate OLDEST_DAY = LocalDate.of(2000 , 1 , 1);

    private final PostService postService;
    private final BodyService bodyService;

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
        LocalDate day = MealDay.parseDay(date);
        // 날짜가 없거나 틀리거나, 앞날이거나 아주 먼 옛날이면 먹은 날로 치는 오늘 (새벽 5시 전이면 어제: 방금 올린 야식이 있는 날)
        // 아주 먼 옛날(OLDEST_DAY 전)은 받지 않는다: LocalDate.MIN 같은 값은 전날을 셀 때 예외가 나서 500이 된다
        if(day == null || day.isAfter(MealDay.today()) || day.isBefore(OLDEST_DAY)){
            day = MealDay.currentDay();
        }
        MyDayWithTarget read = bodyService.dayWithTarget(me.id() , day);
        MyDay myDay = read.day();
        MyTarget myTarget = read.target();
        model.addAttribute("day" , myDay);
        model.addAttribute("myTarget" , myTarget);
        // 체성분 기준 하루 칼로리 (JM-118): 칼로리 막대의 둘째 줄. 측정이 없으면 null
        model.addAttribute("compTarget" , read.compTarget());
        if(myTarget.target() != null){
            model.addAttribute("compare" , DayCompare.of(myDay , myTarget.target()));
        }
        return "member/my-days";
    }
}
