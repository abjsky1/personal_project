import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/feed_query.dart';

// 검색어와 필터를 서버에 보낼 값, 필터 수, 칼로리 범위의 이름과 다듬기 (JM-123)
void main() {
  group('toParameters', () {
    test('조건이 없으면 쪽 번호만', () {
      expect(FeedQuery.none.toParameters(1), {'page': '1'});
    });

    test('검색어, 태그(여럿), 칼로리 범위를 웹과 같은 이름으로 보낸다', () {
      const query = FeedQuery(
        text: '치킨',
        tags: ['KOREAN', 'SPICY'],
        kcalMin: 400,
        kcalMax: 800,
      );
      expect(query.toParameters(2), {
        'page': '2',
        'q': '치킨',
        'tag': ['KOREAN', 'SPICY'],
        'kcalMin': '400',
        'kcalMax': '800',
      });
    });
  });

  test('필터 수: 태그 수에 칼로리 범위는 하나로 센다 (웹과 같다)', () {
    expect(FeedQuery.none.filterCount, 0);
    expect(const FeedQuery(tags: ['KOREAN', 'SPICY']).filterCount, 2);
    expect(const FeedQuery(tags: ['KOREAN'], kcalMin: 400).filterCount, 2);
    expect(const FeedQuery(kcalMin: 400, kcalMax: 800).filterCount, 1);
  });

  test('검색어를 바꿔도 필터는 남고, 필터를 지우면 검색어만 남는다', () {
    const filtered = FeedQuery(tags: ['SPICY'], kcalMax: 600);
    final searched = filtered.withText('  치킨 ');
    expect(searched.text, '치킨');
    expect(searched.tags, ['SPICY']);
    expect(searched.kcalMax, 600);
    expect(searched.withoutFilter(), const FeedQuery(text: '치킨'));
    expect(searched.withText('   ').isEmpty, isFalse);
    expect(filtered.withText('   ').hasText, isFalse);
    // 검색어는 서버와 같은 규칙으로 다듬는다 (30글자까지, 자바처럼 U+001F도 뗀다)
    expect(filtered.withText('가' * 31).text, '가' * 30);
    expect(filtered.withText('\u001F').hasText, isFalse);
  });

  test('같은 조건은 == 로 같다', () {
    expect(
      const FeedQuery(text: '라면', tags: ['KOREAN']),
      const FeedQuery(text: '라면', tags: ['KOREAN']),
    );
    expect(
      const FeedQuery(tags: ['KOREAN']) == const FeedQuery(tags: ['SPICY']),
      isFalse,
    );
  });

  test('칼로리 범위의 이름은 서버(FeedFilter.kcalLabel)와 같다', () {
    expect(kcalLabel(400, 800), '400 ~ 800 kcal');
    expect(kcalLabel(400, null), '400 kcal 이상');
    expect(kcalLabel(null, 800), '800 kcal 미만');
    expect(kcalLabel(null, null), isNull);
  });

  test('칼로리 범위 다듬기는 서버(FeedFilter.of)와 같다: 0은 끝 없음, 거꾸로면 바꾸고, 같으면 한 칸', () {
    expect(normalizeKcal(800, 400, 200, 3000), [400, 800]);
    expect(normalizeKcal(600, 600, 200, 3000), [600, 800]);
    expect(normalizeKcal(3000, 3000, 200, 3000), [3000, null]);
    expect(normalizeKcal(null, 600, 200, 3000), [null, 600]);
    expect(normalizeKcal(null, null, 200, 3000), [null, null]);
    // 0은 끝이 없는 것으로 본다 (최대 0은 웹에서 고를 수 없어 서버가 버린다)
    expect(normalizeKcal(0, 600, 200, 3000), [null, 600]);
    expect(normalizeKcal(null, 0, 200, 3000), [null, null]);
    expect(normalizeKcal(0, 0, 200, 3000), [null, null]);
  });

  test('검색어 다듬기는 서버(PostService.normalizeQuery)와 같다', () {
    // 여러 빈칸 글자(\u00A0, 전각 빈칸)는 보통 빈칸으로 보고, 앞뒤 빈칸을 뗀다
    expect(normalizeQuery('\u00A0 치킨\u3000'), '치킨');
    expect(normalizeQuery('치\u00A0킨'), '치 킨');
    // 자바의 strip()처럼 U+001F는 떼고 U+FEFF는 남긴다 (다트의 trim()과 다른 곳)
    expect(normalizeQuery('\u001F'), '');
    expect(normalizeQuery('\uFEFF'), '\uFEFF');
    // 30글자(코드 포인트)까지 자르고, 자른 끝의 빈칸도 뗀다
    expect(normalizeQuery('가' * 31), '가' * 30);
    expect(normalizeQuery('😀' * 31), '😀' * 30);
    expect(normalizeQuery('${'가' * 29} 나'), '가' * 29);
  });
}
