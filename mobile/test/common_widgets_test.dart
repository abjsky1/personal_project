import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/common_widgets.dart';

// 함께 쓰는 위젯 테스트 (JM-90)
void main() {
  test('keepWords: 단어 안의 글자 사이에만 줄바꿈 막는 글자를 넣는다', () {
    expect(keepWords('검토 중'), '검\u2060토 중');
    expect(keepWords('관리자가 사진을').split(' ').length, 2);
    expect(keepWords('관리자가 사진을').replaceAll('\u2060', ''), '관리자가 사진을');
  });
}
