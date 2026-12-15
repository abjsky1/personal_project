package backend.notice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.common.web.AppAgent;
import backend.notice.model.dto.AppNoticeDetail;
import backend.notice.model.dto.AppNoticePage;
import backend.notice.model.dto.AppNoticeSummary;
import backend.notice.model.dto.Notice;
import backend.notice.model.dto.NoticePage;
import backend.notice.model.dto.NoticeSummary;
import backend.notice.model.entity.AppNoticeView;
import backend.notice.model.entity.NoticeView;
import backend.notice.model.repository.AppNoticeViewRepository;
import backend.notice.model.repository.NoticeViewRepository;
import backend.post.service.AppViewDailyLimit;

// 공지 목록의 줄을 만드는 규칙 (JM-76): 번호마다 한 줄, 지운 공지는 번호와 자리만 남긴다.
// 실제 notices.json에는 지운 공지가 없어서, 가짜 목록(mock)으로 번호가 비는 경우를 만든다.
class NoticeServiceTest {

    private final NoticeCatalog catalog = mock(NoticeCatalog.class);
    private final NoticeViewRepository views = mock(NoticeViewRepository.class);
    private final AppNoticeViewRepository appViews = mock(AppNoticeViewRepository.class);
    private final AppViewDailyLimit appViewLimit = mock(AppViewDailyLimit.class);
    private final NoticeService service = new NoticeService(catalog , views , appViews , appViewLimit);

    @Test
    void 지운_공지도_줄을_빼지_않고_번호만_남긴다(){
        // 5번까지 썼고 3번을 지운 상태
        notices(5 , 5L , 4L , 2L , 1L);
        when(views.findAllById(List.of(5L , 4L , 3L , 2L , 1L))).thenReturn(List.of(new NoticeView(5L , 7) , new NoticeView(3L , 9)));

        NoticePage page = service.getPage(1);

        // 번호가 당겨지지 않는다: 5, 4, 3, 2, 1이 그대로 한 줄씩
        assertThat(page.notices()).extracting(NoticeSummary::id).containsExactly(5L , 4L , 3L , 2L , 1L);
        assertThat(page.notices()).extracting(NoticeSummary::deleted).containsExactly(false , false , true , false , false);
        // 지운 공지의 줄에는 제목도 날짜도 조회수도 없다 (예전에 쌓인 조회수가 DB에 남아 있어도 보여 주지 않는다)
        NoticeSummary gone = page.notices().get(2);
        assertThat(gone.title()).isNull();
        assertThat(gone.date()).isNull();
        assertThat(gone.views()).isZero();
        // 남아 있는 공지는 지금까지와 같다
        assertThat(page.notices().get(0).title()).isEqualTo("공지 5");
        assertThat(page.notices().get(0).date()).isEqualTo("2026.11.13");
        assertThat(page.notices().get(0).views()).isEqualTo(7);
        assertThat(page.notices().get(1).views()).isZero();
        assertThat(page.nav().totalPages()).isEqualTo(1);
    }

    @Test
    void 쪽은_번호를_20개씩_끊고_지운_공지의_자리도_한_줄로_센다(){
        // 45번까지 썼고, 남아 있는 것은 45번과 1번뿐 (나머지는 모두 지운 자리)
        notices(45 , 45L , 1L);

        NoticePage first = service.getPage(1);
        assertThat(first.notices()).hasSize(20);
        assertThat(first.notices().get(0).id()).isEqualTo(45);
        assertThat(first.notices().get(19).id()).isEqualTo(26);
        assertThat(first.nav().totalPages()).isEqualTo(3);

        NoticePage last = service.getPage(3);
        assertThat(last.notices()).extracting(NoticeSummary::id).containsExactly(5L , 4L , 3L , 2L , 1L);
        assertThat(last.notices().get(4).deleted()).isFalse();

        // 범위 밖 쪽 번호는 끝 쪽으로 맞춘다
        assertThat(service.getPage(9).nav().page()).isEqualTo(3);
        assertThat(service.getPage(0).nav().page()).isEqualTo(1);
    }

    @Test
    void 공지가_하나도_없으면_줄이_없다(){
        notices(0);

        NoticePage page = service.getPage(1);

        assertThat(page.notices()).isEmpty();
        assertThat(page.nav().page()).isEqualTo(1);
    }

    // 상세: 사람이 열면 조회수 올리기 한 문장만 보낸다 (줄이 없으면 DB가 1로 만든다, JM-153). 봇은 올리지 않는다
    @Test
    void 사람이_연_상세는_조회수를_한_문장으로_올리고_봇은_올리지_않는다(){
        notices(5 , 5L);
        when(views.findById(5L)).thenReturn(Optional.of(new NoticeView(5L , 1)));

        service.getDetail(5 , "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15");

        verify(views , times(1)).increment(5L);
        // 예전의 "0줄이면 새로 저장"은 없다 (두 단계가 교착의 원인이었다)
        verify(views , never()).save(any());

        service.getDetail(5 , "Mozilla/5.0 (compatible; Googlebot/2.1)");
        verify(views , times(1)).increment(anyLong());
    }

    // ---- 앱 (JM-134) ----

    @Test
    void 앱의_목록도_지운_공지의_자리를_남기고_웹과_같은_값을_준다(){
        // 5번까지 썼고 3번을 지운 상태 (지운 3번의 조회수가 DB에 남아 있어도 보여 주지 않는다)
        notices(5 , 5L , 4L , 2L , 1L);
        when(views.findAllById(List.of(5L , 4L , 3L , 2L , 1L))).thenReturn(List.of(new NoticeView(5L , 7) , new NoticeView(3L , 9)));

        AppNoticePage page = service.getAppPage(1);

        LocalDate day = LocalDate.of(2026 , 11 , 13);
        assertThat(page.notices()).containsExactly(
                new AppNoticeSummary(5 , "안내" , "공지 5" , day , 7 , false) ,
                new AppNoticeSummary(4 , "안내" , "공지 4" , day , 0 , false) ,
                AppNoticeSummary.deleted(3) ,
                new AppNoticeSummary(2 , "안내" , "공지 2" , day , 0 , false) ,
                new AppNoticeSummary(1 , "안내" , "공지 1" , day , 0 , false));
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void 앱의_목록은_마지막_쪽_뒤면_끝_쪽으로_맞추지_않고_빈_목록이다(){
        // 45번까지 썼고, 남아 있는 것은 45번과 1번뿐
        notices(45 , 45L , 1L);

        AppNoticePage first = service.getAppPage(1);
        assertThat(first.notices()).hasSize(20);
        assertThat(first.notices().get(0).id()).isEqualTo(45);
        assertThat(first.notices().get(1)).isEqualTo(AppNoticeSummary.deleted(44));
        assertThat(first.totalPages()).isEqualTo(3);

        assertThat(service.getAppPage(3).notices()).extracting(AppNoticeSummary::id).containsExactly(5L , 4L , 3L , 2L , 1L);

        // 웹은 4쪽을 3쪽으로 맞추지만, 앱은 빈 목록을 받고 그만 받는다. 쪽 번호는 받은 그대로다
        AppNoticePage after = service.getAppPage(4);
        assertThat(after.notices()).isEmpty();
        assertThat(after.page()).isEqualTo(4);
        assertThat(after.totalPages()).isEqualTo(3);
        // 아주 큰 쪽 번호는 피드백 목록과 같은 가장 큰 쪽으로 줄여서 돌려준다 (PageNav.readablePage)
        AppNoticePage huge = service.getAppPage(Integer.MAX_VALUE);
        assertThat(huge.notices()).isEmpty();
        assertThat(huge.page()).isEqualTo(Integer.MAX_VALUE / 20);
        // 0이나 음수는 웹처럼 1쪽
        assertThat(service.getAppPage(0).page()).isEqualTo(1);
        assertThat(service.getAppPage(-5).notices().get(0).id()).isEqualTo(45);
    }

    @Test
    void 앱의_목록은_공지가_하나도_없으면_빈_목록이고_전체_쪽은_0이다(){
        notices(0);

        AppNoticePage page = service.getAppPage(1);

        assertThat(page.notices()).isEmpty();
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.totalPages()).isZero();
    }

    @Test
    void 앱의_상세는_웹의_조회수를_올리지_않고_지금의_수를_보여_준다(){
        notices(5 , 5L);
        when(views.findById(5L)).thenReturn(Optional.of(new NoticeView(5L , 7)));

        AppNoticeDetail detail = service.getAppDetail(5);

        assertThat(detail.id()).isEqualTo(5);
        assertThat(detail.date()).isEqualTo(LocalDate.of(2026 , 11 , 13));
        assertThat(detail.views()).isEqualTo(7);
        verify(views , never()).increment(anyLong());
        verify(views , never()).save(any());
        // 지운 공지(없는 번호)는 404
        assertThatThrownBy(() -> service.getAppDetail(3))
                .isInstanceOfSatisfying(BusinessException.class , e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOTICE_NOT_FOUND));
    }

    @Test
    void 앱_조회_기록은_웹_조회수와_따로_한_줄을_남기고_지운_공지나_상한을_넘은_날은_남기지_않는다(){
        notices(5 , 5L);
        AppAgent agent = AppAgent.parse("JjikmukApp/1.0.0+1 (ANDROID 17; RELEASE)").orElseThrow();
        when(appViewLimit.tryCount(AppViewDailyLimit.Kind.NOTICE)).thenReturn(true);

        service.recordAppView(5 , agent);

        verify(appViews).save(any(AppNoticeView.class));
        // 웹의 조회수(notice_views)는 건드리지 않는다
        verify(views , never()).increment(anyLong());
        verify(views , never()).save(any());

        // 지운 공지(없는 번호)는 404이고, 상한을 세지도 않는다
        assertThatThrownBy(() -> service.recordAppView(3 , agent))
                .isInstanceOfSatisfying(BusinessException.class , e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.NOTICE_NOT_FOUND));
        verify(appViewLimit , times(1)).tryCount(AppViewDailyLimit.Kind.NOTICE);
        // 글의 상한은 쓰지 않는다 (표마다 따로 센다)
        verify(appViewLimit , never()).tryCount(AppViewDailyLimit.Kind.POST);

        // 오늘 상한을 다 썼으면 남기지 않는다 (앞의 한 줄뿐)
        when(appViewLimit.tryCount(AppViewDailyLimit.Kind.NOTICE)).thenReturn(false);
        service.recordAppView(5 , agent);
        verify(appViews , times(1)).save(any(AppNoticeView.class));
    }

    // 가장 큰 번호가 maxId이고, ids의 번호만 남아 있는 공지 목록을 흉내 낸다
    private void notices(long maxId , Long... ids){
        when(catalog.maxId()).thenReturn(maxId);
        when(catalog.find(anyLong())).thenReturn(Optional.empty());
        for(Long id : ids){
            when(catalog.find(id)).thenReturn(Optional.of(
                    new Notice(id , "안내" , "공지 " + id , LocalDate.of(2026 , 11 , 13) , List.of())));
        }
    }
}
