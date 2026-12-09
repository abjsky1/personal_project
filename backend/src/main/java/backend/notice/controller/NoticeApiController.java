package backend.notice.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.web.AppAgent;
import backend.notice.model.dto.AppNoticeDetail;
import backend.notice.model.dto.AppNoticePage;
import backend.notice.service.NoticeService;
import lombok.RequiredArgsConstructor;

// 앱의 공지 API (JM-134, 기획서 19.2). 웹의 공지 게시판(NoticeController)과 같은 공지를 같은 순서로 JSON으로 준다
// @RestController라서 오류도 JSON이다 (ApiExceptionHandler. 예: 없는 공지는 404 NOTICE_NOT_FOUND, 숫자가 아닌 page는 400 INVALID_REQUEST)
// 앱이 공지를 열어도 웹의 조회수는 오르지 않는다 (기획서 19.3: 앱 요청은 웹의 숫자에 섞지 않는다).
// 앱에서 공지를 본 수는 글처럼 따로 센다 (POST /api/notices/{id}/app-view → app_notice_views)
@RestController
@RequiredArgsConstructor
public class NoticeApiController {

    private final NoticeService noticeService;

    // 공지 목록 한 쪽. ?page=N (없으면 1쪽). 마지막 쪽 뒤의 번호는 빈 목록이다 (앱의 피드와 같다)
    @GetMapping("/api/notices")
    public AppNoticePage notices(@RequestParam(defaultValue = "1") int page){
        return noticeService.getAppPage(page);
    }

    // 공지 하나. 없는 번호(지운 공지 포함)면 404 NOTICE_NOT_FOUND
    @GetMapping("/api/notices/{id}")
    public AppNoticeDetail notice(@PathVariable long id){
        return noticeService.getAppDetail(id);
    }

    // 앱에서 공지 상세를 한 번 열었다는 기록 (글의 /api/posts/{id}/app-view와 같다). 앱은 상세 화면을 처음 열 때만 부른다
    // 응답 내용은 없다(204). 이름표를 먼저 본다: 앱 이름표(User-Agent)가 없거나 모양이 다르면 공지가 없어도 400 INVALID_APP_AGENT,
    // 이름표가 맞고 없는 공지(지운 공지 포함)면 404 NOTICE_NOT_FOUND
    // 하루에 받는 기록 수에 상한이 있다 (글의 앱 조회 기록과 따로 센다, AppViewDailyLimit). 넘은 기록은 남기지 않고 응답은 그대로 204다
    @PostMapping("/api/notices/{id}/app-view")
    public ResponseEntity<Void> appView(@PathVariable long id ,
            @RequestHeader(value = HttpHeaders.USER_AGENT , required = false) String userAgent){
        AppAgent agent = AppAgent.parse(userAgent).orElseThrow(() -> new BusinessException(ErrorCode.INVALID_APP_AGENT));
        noticeService.recordAppView(id , agent);
        return ResponseEntity.noContent().build();
    }
}
