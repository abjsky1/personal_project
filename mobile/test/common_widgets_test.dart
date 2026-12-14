import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/common_widgets.dart';

// 함께 쓰는 위젯 테스트 (JM-90)
void main() {
  test('keepWords: 단어 안의 글자 사이에만 줄바꿈 막는 글자를 넣는다', () {
    expect(keepWords('검토 중'), '검\u2060토 중');
    expect(keepWords('관리자가 사진을').split(' ').length, 2);
    expect(keepWords('관리자가 사진을').replaceAll('\u2060', ''), '관리자가 사진을');
  });

  // 그림 글자(엄지 + 피부색)는 코드 넷(UTF-16)으로 된 글자 하나다. 그 가운데에 넣으면 글자가 깨진다 (JM-144 PR 전 검토)
  test('keepWords: 그림 글자는 한 글자로 두고 가운데에 넣지 않는다', () {
    expect(
      keepWords('좋아\u{1F44D}\u{1F3FD} 최고'),
      '좋\u2060아\u2060\u{1F44D}\u{1F3FD} 최\u2060고',
    );
  });
}
