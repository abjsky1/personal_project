package backend.notice.model.dto;

import java.time.LocalDate;

// 앱의 공지 목록 한 줄 (GET /api/notices?page=N, JM-134, 기획서 19.2). 웹 목록의 한 줄(NoticeSummary)과 같은 값이다
// date: 공지의 날짜 ("2026-12-09"처럼 ISO-8601 날짜). 웹은 서버가 "2026.12.09"로 바꿔 보내고, 앱은 휴대폰이 같은 모양으로 바꿔 보여 준다
//   공지의 날짜는 시각이 없는 한국 날짜라서, 다른 시각처럼 UTC로 바꾸지 않는다
// views: 웹의 조회수 (웹 목록과 같은 수. 앱에서 연 것은 세지 않는다, 기획서 19.3)
// deleted: 지운 공지의 자리인지 (웹의 "삭제된 공지입니다." 줄). 지운 자리는 번호만 있고 category, title, date는 null, views는 0이다
public record AppNoticeSummary(long id , String category , String title , LocalDate date , long views , boolean deleted) {

    public static AppNoticeSummary from(Notice notice , long views){
        return new AppNoticeSummary(notice.id() , notice.category() , notice.title() , notice.date() , views , false);
    }

    // 지운 공지의 자리: 번호만 있다
    public static AppNoticeSummary deleted(long id){
        return new AppNoticeSummary(id , null , null , null , 0 , true);
    }
}
