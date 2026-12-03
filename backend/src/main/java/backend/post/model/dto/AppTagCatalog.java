package backend.post.model.dto;

import java.util.List;

// 앱의 필터 판을 그리는 재료 (GET /api/tags, JM-123, 기획서 19.2)
// groups: 묶음 여섯(종류, 나라, 주식, 주재료, 맵기, 온도)과 묶음마다의 태그. value는 주소에 넣는 이름(MEAL), label은 보이는 이름(식사)
//   웹의 필터 창 재료(FilterView)에서 그대로 옮겨 담아서, 묶음의 순서와 이름이 웹과 같다
// kcalStep, kcalTop: 칼로리 범위를 고르는 단위와 끝 (200 단위로 0부터 3000까지, FeedFilter). 최소 0과 최대 "제한 없음"은 끝이 없다는 뜻이다
// 태그를 더하거나 이름을 바꿔도 앱을 다시 내지 않게 서버가 알려 준다 (운영자 결정 12-03)
public record AppTagCatalog(List<TagGroup> groups , int kcalStep , int kcalTop) {

    // 묶음 하나: 보이는 이름과 그 묶음의 태그들
    public record TagGroup(String label , List<TagItem> tags) {
    }

    // 태그 하나: 주소에 넣는 이름과 보이는 이름
    public record TagItem(String value , String label) {
    }

    // 아무것도 고르지 않은 웹 필터 창의 재료에서 묶음과 칩을 옮겨 담는다
    public static AppTagCatalog current(){
        List<TagGroup> groups = FilterView.of(FeedFilter.NONE).groups().stream()
                .map(group -> new TagGroup(group.label() , group.chips().stream().map(chip -> new TagItem(chip.value() , chip.label())).toList()))
                .toList();
        return new AppTagCatalog(groups , FeedFilter.KCAL_STEP , FeedFilter.KCAL_TOP);
    }
}
