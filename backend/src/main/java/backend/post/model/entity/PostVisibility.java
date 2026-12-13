package backend.post.model.entity;

// 글을 누가 보나 (JM-115, 기획서 20.6). 회원의 글만 나만 보기를 고를 수 있고, 비회원의 글은 언제나 공개다
public enum PostVisibility {
    // 누구나 본다 (피드, 검색, 필터, 글 주소, 사진 주소, 앱). 새 글과 예전 글 모두 이것으로 시작한다
    PUBLIC,
    // 글쓴 회원만 본다 (내 글). 남에게는 어디에서도 없는 글처럼 404. 운영자는 관리자 화면에서 본다
    PRIVATE;

    // 앱에서 온 이름("PRIVATE")을 공개로. 비었거나 없는 이름이면 null (Meal.parse와 같다, JM-143 PR 전 검토)
    // 이름이 똑같을 때만 받는다: JSON을 enum으로 바로 읽으면 숫자(1)도 그 차례의 값(PRIVATE)으로 받아서, 웹의 같은 칸(400)과 달랐다
    public static PostVisibility parse(String name){
        if(name == null){
            return null;
        }
        for(PostVisibility visibility : values()){
            if(visibility.name().equals(name)){
                return visibility;
            }
        }
        return null;
    }
}
