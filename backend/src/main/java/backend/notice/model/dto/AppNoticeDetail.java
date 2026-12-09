package backend.notice.model.dto;

import java.time.LocalDate;
import java.util.List;

// 앱의 공지 하나 (GET /api/notices/{id}, JM-134, 기획서 19.2). 웹 상세(NoticeDetail)와 같은 값이다
// date: 목록과 같은 ISO-8601 날짜, views: 웹의 조회수 (앱이 열어도 오르지 않는다, 기획서 19.3)
// blocks: 본문 덩어리들 (웹 상세와 같은 순서). items가 비어 있으면 문단 하나(text), 있으면 점 목록 하나(items. 이때 text는 빈 글자)
public record AppNoticeDetail(long id , String category , String title , LocalDate date , long views , List<NoticeBlock> blocks) {

    public static AppNoticeDetail from(Notice notice , long views){
        return new AppNoticeDetail(notice.id() , notice.category() , notice.title() , notice.date() , views , notice.blocks());
    }
}
