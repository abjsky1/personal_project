package backend.analysis.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import backend.analysis.model.dto.AnalysisStatusResponse;
import backend.analysis.service.FoodAnalysisService;
import backend.member.web.LoginMemberResolver;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// @RestController: 화면(JSP)이 아니라 값(JSON)을 돌려준다. 에러도 JSON으로 나간다. (ApiExceptionHandler)
@RestController
@RequiredArgsConstructor
public class FoodAnalysisApiController {

    private final FoodAnalysisService foodAnalysisService;
    private final LoginMemberResolver loginMemberResolver;

    // 분석이 끝났는지 알려 준다. 상세 화면의 JavaScript가 2초마다 부른다. (detail.jsp)
    // 나만 보기 글(JM-115)이면 그때만 로그인 쿠키로 글쓴 회원인지 본다
    @GetMapping("/api/posts/{id}/analysis")
    public AnalysisStatusResponse status(@PathVariable Long id , HttpServletRequest request){
        return foodAnalysisService.getStatus(id , () -> loginMemberResolver.memberIdOf(request));
    }
}
