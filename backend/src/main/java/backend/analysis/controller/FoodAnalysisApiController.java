package backend.analysis.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import backend.analysis.model.dto.AnalysisStatusResponse;
import backend.analysis.service.FoodAnalysisService;
import backend.member.web.AppLoginReader;
import backend.member.web.LoginMemberResolver;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

// @RestController: 화면(JSP)이 아니라 값(JSON)을 돌려준다. 에러도 JSON으로 나간다. (ApiExceptionHandler)
@RestController
@RequiredArgsConstructor
public class FoodAnalysisApiController {

    private final FoodAnalysisService foodAnalysisService;
    private final LoginMemberResolver loginMemberResolver;
    private final AppLoginReader appLoginReader;

    // 분석이 끝났는지 알려 준다. 상세 화면의 JavaScript가 2초마다 부른다. (detail.jsp)
    // 앱의 글 상세도 분석 중인 글이면 2초마다 부른다 (JM-130)
    // 나만 보기 글(JM-115)이면 그때만 글쓴 회원인지 본다 (공개 글은 로그인을 찾지 않는다)
    @GetMapping("/api/posts/{id}/analysis")
    public AnalysisStatusResponse status(@PathVariable Long id , HttpServletRequest request){
        return foodAnalysisService.getStatus(id , () -> viewerIdOf(request));
    }

    // 보는 회원의 번호: 웹은 로그인 쿠키, 앱은 머리글 "Authorization: Bearer <로그인 값>" (JM-140, 사진 주소와 같다)
    // 앱이 아니라 웹의 쿠키만 보면, 앱에서 연 내 나만 보기 글이 분석 중일 때 묻기가 404라서 결과가 나와도 "분석 중"에 멈춘다 (JM-140 PR 전 검토)
    // 앱의 로그인 값이 끝났거나 회원 기능이 꺼져 있으면 null이라 로그인하지 않은 사람처럼 404다 (401이 아니다)
    private Long viewerIdOf(HttpServletRequest request){
        Long memberId = loginMemberResolver.memberIdOf(request);
        if(memberId != null){
            return memberId;
        }
        return appLoginReader.viewerIdOf(request);
    }
}
