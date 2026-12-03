import 'package:flutter/foundation.dart';

// 피드 화면이 지금 거는 검색어와 필터 (JM-123)
// 웹의 /search?q=...&tag=...&kcalMin=...&kcalMax=... 와 같은 값이다. 서버가 웹과 같은 규칙으로 다시 다듬는다
// 바꿀 때는 고치지 않고 새 값을 만든다 (withText, withFilter). 그래서 "조건이 바뀌었는지"를 == 로 견줄 수 있다
class FeedQuery {
  const FeedQuery({
    this.text = '',
    this.tags = const [],
    this.kcalMin,
    this.kcalMax,
  });

  // 조건이 없는 피드
  static const FeedQuery none = FeedQuery();

  // 검색어 (서버와 같은 규칙으로 다듬은 값: normalizeQuery. 비면 검색하지 않는다)
  final String text;
  // 고른 태그의 이름 (KOREAN, SPICY ...). 서버의 태그 목록 순서다
  final List<String> tags;
  // 칼로리 범위 (보이는 칼로리가 최소 이상 최대 미만). null이면 그쪽 끝이 없다
  final int? kcalMin;
  final int? kcalMax;

  bool get hasText => text.isNotEmpty;
  bool get hasKcal => kcalMin != null || kcalMax != null;
  bool get hasFilter => tags.isNotEmpty || hasKcal;
  bool get isEmpty => !hasText && !hasFilter;

  // 고른 조건의 수 (필터 단추의 숫자). 칼로리 범위는 하나로 센다 (웹과 같다)
  int get filterCount => tags.length + (hasKcal ? 1 : 0);

  // 필터는 그대로 두고 검색어만 바꾼 새 조건 (웹처럼 다시 찾아도 고른 필터가 남는다)
  FeedQuery withText(String value) {
    return FeedQuery(
      text: normalizeQuery(value),
      tags: tags,
      kcalMin: kcalMin,
      kcalMax: kcalMax,
    );
  }

  // 검색어는 그대로 두고 필터만 바꾼 새 조건
  FeedQuery withFilter({
    required List<String> tags,
    required int? kcalMin,
    required int? kcalMax,
  }) {
    return FeedQuery(
      text: text,
      tags: tags,
      kcalMin: kcalMin,
      kcalMax: kcalMax,
    );
  }

  // 검색어만 남긴 새 조건 (결과 줄의 "필터 지우기")
  FeedQuery withoutFilter() {
    return FeedQuery(text: text);
  }

  // 서버에 보낼 값. tag는 여러 번 붙는다: page=1&q=라면&tag=KOREAN&tag=SPICY
  Map<String, Object> toParameters(int page) {
    return {
      'page': '$page',
      if (hasText) 'q': text,
      if (tags.isNotEmpty) 'tag': tags,
      if (kcalMin != null) 'kcalMin': '$kcalMin',
      if (kcalMax != null) 'kcalMax': '$kcalMax',
    };
  }

  // 검색어, 태그, 칼로리 범위가 모두 같으면 같은 조건이다
  @override
  bool operator ==(Object other) {
    return other is FeedQuery &&
        other.text == text &&
        listEquals(other.tags, tags) &&
        other.kcalMin == kcalMin &&
        other.kcalMax == kcalMax;
  }

  @override
  int get hashCode => Object.hash(text, Object.hashAll(tags), kcalMin, kcalMax);
}

// 결과 줄에 보이는 말 (서버의 FeedFilter.kcalLabel과 같다). 범위가 없으면 null
// 예: 400 ~ 800 kcal, 400 kcal 이상, 800 kcal 미만
String? kcalLabel(int? min, int? max) {
  if (min != null && max != null) {
    return '$min ~ $max kcal';
  } else if (min != null) {
    return '$min kcal 이상';
  } else if (max != null) {
    return '$max kcal 미만';
  } else {
    return null;
  }
}

// 서버(FeedFilter.of)와 같은 규칙으로 고른 범위를 다듬는다 (그래야 결과 줄의 이름이 서버가 거른 범위와 같다)
// 0은 끝이 없는 것으로 본다 (최소 0은 원래 끝 없음이고, 최대 0은 웹에서 고를 수 없어 서버가 버린다)
// 최소가 최대보다 크면 둘을 바꾸고, 같게 고르면 그 숫자부터 한 칸(step)으로 본다. 마지막 칸(top)이면 "top 이상"
// 돌려주는 값: [최소, 최대] (null은 그쪽 끝이 없다)
List<int?> normalizeKcal(int? min, int? max, int step, int top) {
  var low = min == 0 ? null : min;
  var high = max == 0 ? null : max;
  if (low != null && high != null && low > high) {
    final swap = low;
    low = high;
    high = swap;
  }
  if (low != null && low == high) {
    high = low >= top ? null : low + step;
  }
  return [low, high];
}

// 검색어의 최대 길이 (서버의 PostService.MAX_QUERY_LENGTH, 웹의 검색 칸과 같다)
const int maxQueryLength = 30;

// 서버(PostService.normalizeQuery)와 같은 규칙으로 검색어를 다듬는다 (그래야 결과 줄의 검색어가 서버가 찾은 말과 같다)
// 1. 여러 빈칸 글자(\p{Z}: NBSP, 전각 빈칸 등)를 보통 빈칸으로 바꾸고 앞뒤 빈칸을 뗀다
// 2. 30글자(코드 포인트, 이모지 하나가 여러 개일 수 있다)까지 자르고 다시 앞뒤 빈칸을 뗀다
// 다트의 trim()은 자바의 strip()과 떼는 글자가 조금 달라서(자바는 U+001C ~ U+001F를 떼고, U+FEFF는 떼지 않는다) 따로 뗀다
String normalizeQuery(String raw) {
  final spaced = raw.replaceAll(RegExp(r'\p{Z}', unicode: true), ' ');
  final cut = String.fromCharCodes(
    _stripLikeJava(spaced).runes.take(maxQueryLength),
  );
  return _stripLikeJava(cut);
}

// 자바의 strip()이 떼는 글자 가운데 빈칸 글자(\p{Z})를 뺀 나머지: 빈칸, \t \n \v \f \r, U+001C ~ U+001F
final RegExp _javaEdgeSpaces = RegExp(
  r'^[ \t\n\v\f\r\x1C-\x1F]+|[ \t\n\v\f\r\x1C-\x1F]+$',
);

String _stripLikeJava(String text) {
  return text.replaceAll(_javaEdgeSpaces, '');
}
