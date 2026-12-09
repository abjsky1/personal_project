package backend.notice.service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.web.AppAgent;
import backend.common.web.PageNav;
import backend.common.web.Visitors;
import backend.notice.model.dto.AppNoticeDetail;
import backend.notice.model.dto.AppNoticePage;
import backend.notice.model.dto.AppNoticeSummary;
import backend.notice.model.dto.Notice;
import backend.notice.model.dto.NoticeDetail;
import backend.notice.model.dto.NoticePage;
import backend.notice.model.dto.NoticeSummary;
import backend.notice.model.entity.AppNoticeView;
import backend.notice.model.entity.NoticeView;
import backend.notice.model.repository.AppNoticeViewRepository;
import backend.notice.model.repository.NoticeViewRepository;
import backend.post.service.AppViewDailyLimit;
import lombok.RequiredArgsConstructor;

// 공지 목록과 상세 (JM-65). 글은 NoticeCatalog(notices.json), 조회수는 DB(notice_views)
// 앱에서 공지를 연 기록은 따로 app_notice_views에 남긴다 (JM-134, 기획서 19.3)
@Service
@RequiredArgsConstructor
public class NoticeService {

    private static final int PAGE_SIZE = 20;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");

    private final NoticeCatalog catalog;
    private final NoticeViewRepository noticeViewRepository;
    private final AppNoticeViewRepository appNoticeViewRepository;
    private final AppViewDailyLimit appViewDailyLimit;

    // 목록: 번호가 큰 것(최신)부터 20개씩. 범위 밖 쪽 번호는 끝 쪽으로 맞춘다 (피드백 목록과 같은 방식)
    //
    // 줄은 "있는 공지"가 아니라 "번호"를 기준으로 만든다 (JM-76): 가장 큰 번호부터 1번까지, 번호마다 한 줄.
    // 그 번호의 공지가 notices.json에 없으면(지운 공지) 줄을 빼지 않고 "삭제된 공지" 줄을 넣는다.
    // → 공지를 지워도 다른 공지의 번호와 자리가 당겨지지 않는다. 공지를 지우는 방법은 notices.json에서 그 항목을 지우는 것이다
    @Transactional(readOnly = true)
    public NoticePage getPage(int requestedPage){
        long maxId = catalog.maxId();
        int totalPages = totalPages(maxId);
        int page = Math.max(1 , Math.min(requestedPage , Math.max(totalPages , 1)));
        List<Long> numbers = numbersOn(page , maxId);
        Map<Long,Long> views = viewsOf(numbers);
        List<NoticeSummary> rows = numbers.stream()
                .map(number -> catalog.find(number)
                        .map(notice -> new NoticeSummary(notice.id() , notice.category() , notice.title() ,
                                notice.date().format(DATE) , views.getOrDefault(notice.id() , 0L) , false))
                        .orElseGet(() -> NoticeSummary.deleted(number)))
                .toList();
        return new NoticePage(rows , PageNav.of(page , totalPages));
    }

    // 상세: 사람이 열었으면 조회수를 1 올리고 보여 준다. 없는 번호면 NOTICE_NOT_FOUND (404 화면)
    // 사람인지는 User-Agent로 가린다 (검색 엔진, 미리보기, 캡처 도구 제외: Visitors). 같은 사람이 다시 열어도 센다
    @Transactional
    public NoticeDetail getDetail(long id , String userAgent){
        Notice notice = catalog.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
        if(Visitors.isPerson(userAgent) && noticeViewRepository.increment(id) == 0){
            // 처음 열린 공지: 행이 없어서 UPDATE가 0건 → 1로 새로 만든다
            noticeViewRepository.save(new NoticeView(id , 1));
        }
        long views = noticeViewRepository.findById(id).map(NoticeView::getViewCount).orElse(0L);
        return new NoticeDetail(notice.id() , notice.category() , notice.title() , notice.date().format(DATE) , views ,
                notice.blocks());
    }

    // ---- 앱 (JM-134, 기획서 19.2, 19.3) ----

    // 앱의 공지 목록 한 쪽: 웹 목록(getPage)과 같은 줄(번호마다 한 줄, 지운 공지의 자리 포함)을 같은 순서로 준다 (쿼리도 같은 한 번).
    // 웹과 다른 점 하나: 마지막 쪽 뒤의 쪽 번호면 끝 쪽으로 맞추지 않고 빈 목록을 준다 (앱의 피드와 같다. 앱은 빈 목록을 보고 그만 받는다).
    // 0이나 음수는 웹처럼 1쪽이다. 아주 큰 쪽 번호는 피드백 목록(FeedbackService.getAppPage)과 같은 가장 큰 쪽으로 줄여서 돌려준다
    // (PageNav.readablePage. 두 게시판의 답이 같은 쪽 번호를 주게, JM-134 검토). 그런 쪽은 빈 목록이다.
    // 빈 쪽은 번호가 없어서 조회수도 읽지 않는다 (findAllById는 빈 목록이면 쿼리를 보내지 않는다)
    @Transactional(readOnly = true)
    public AppNoticePage getAppPage(int requestedPage){
        long maxId = catalog.maxId();
        int page = PageNav.readablePage(requestedPage , PAGE_SIZE);
        List<Long> numbers = numbersOn(page , maxId);
        Map<Long,Long> views = viewsOf(numbers);
        List<AppNoticeSummary> rows = numbers.stream()
                .map(number -> catalog.find(number)
                        .map(notice -> AppNoticeSummary.from(notice , views.getOrDefault(notice.id() , 0L)))
                        .orElseGet(() -> AppNoticeSummary.deleted(number)))
                .toList();
        return new AppNoticePage(rows , page , totalPages(maxId));
    }

    // 앱의 공지 하나: 웹 상세와 같은 공지, 같은 본문 덩어리다. 없는 번호(지운 공지 포함)면 NOTICE_NOT_FOUND (404 JSON)
    // 웹의 조회수는 올리지 않고 (19.3: 앱 요청은 웹의 숫자에 섞지 않는다), 지금까지 웹에서 센 수를 그대로 보여 준다.
    // 앱에서 연 것은 앱이 따로 recordAppView를 불러 센다 (글과 같다)
    @Transactional(readOnly = true)
    public AppNoticeDetail getAppDetail(long id){
        Notice notice = catalog.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
        long views = noticeViewRepository.findById(id).map(NoticeView::getViewCount).orElse(0L);
        return AppNoticeDetail.from(notice , views);
    }

    // 앱에서 공지 상세를 한 번 연 기록을 한 줄 남긴다 (app_notice_views). 없는 번호(지운 공지 포함)면 NOTICE_NOT_FOUND (404)
    // 하루 상한은 공지의 표로 따로 센다 (AppViewDailyLimit, 글의 기록과 따로 하루 5,000줄).
    // 상한을 다 썼으면 남기지 않는다. 앱이 할 일은 없으므로 응답은 그대로 둔다 (PostService.recordAppView와 같다)
    // agent: 앱 이름표에서 읽은 플랫폼, 빌드, 앱 버전 (모양은 Controller가 먼저 확인한다)
    // @Transactional을 붙이지 않는다 (JM-134 검토): 공지는 메모리(notices.json)에서 찾고 DB 일은 저장 한 번뿐이라, save가 스스로 짧게 끝낸다.
    // 그래서 없는 공지나 상한을 넘은 요청은 DB 연결을 빌리지 않는다 (붙이면 쿼리가 없어도 연결을 빌려 트랜잭션 설정 문장을 보낸다)
    public void recordAppView(long id , AppAgent agent){
        catalog.find(id).orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
        if(appViewDailyLimit.tryCount(AppViewDailyLimit.Kind.NOTICE)){
            appNoticeViewRepository.save(new AppNoticeView(id , agent));
        }
    }

    // 전체 쪽 수: 가장 큰 번호를 20줄씩 나눈 수 (공지가 하나도 없으면 0)
    private int totalPages(long maxId){
        return (int) ((maxId + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    // 이 쪽에 들어갈 번호들: 1쪽이면 maxId부터 20개, 2쪽이면 그다음 20개. 1번보다 아래로는 내려가지 않는다.
    // 마지막 쪽 뒤의 쪽이면 빈 목록이다 (곱셈은 long이라 아주 큰 쪽 번호에도 넘치지 않는다)
    private List<Long> numbersOn(int page , long maxId){
        long first = maxId - (long) (page - 1) * PAGE_SIZE;
        List<Long> numbers = new ArrayList<>();
        for(long number = first; number >= 1 && numbers.size() < PAGE_SIZE; number--){
            numbers.add(number);
        }
        return numbers;
    }

    // 번호들의 조회수 (쿼리 한 번). 한 번도 열리지 않은 공지는 지도에 없다
    private Map<Long,Long> viewsOf(List<Long> numbers){
        return noticeViewRepository.findAllById(numbers).stream()
                .collect(Collectors.toMap(NoticeView::getNoticeId , NoticeView::getViewCount));
    }
}
