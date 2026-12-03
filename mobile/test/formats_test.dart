import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/formats.dart';

//  [숫자와 날짜 모양 테스트] 웹 화면과 같은 글자가 나오는지 본다 (JM-90)
//  [새 문법] group, test, expect : 테스트 묶음, 테스트 하나, "이 값이어야 한다" (자바의 JUnit과 같은 일)
//  시간대 테스트는 기대하는 글자를 검사할 함수(toLocal)가 아니라 시간대의 차이(timeZoneOffset)로 따로 만든다.
//  UTC 시간대에서 돌리면 바꾸기 전과 후가 같아 가려내지 못하므로, CI에서는 TZ=Asia/Seoul로 돌린다
void main() {
  group('formatNumber', () {
    test('소수점 아래를 반올림하고 세 자리마다 쉼표를 찍는다', () {
      expect(formatNumber(212.4), '212');
      expect(formatNumber(225.0), '225');
      expect(formatNumber(1500.4), '1,500');
      expect(formatNumber(5580.0), '5,580');
      expect(formatNumber(1234567.0), '1,234,567');
      expect(formatNumber(0.0), '0');
    });

    test('딱 .5이면 웹처럼 짝수 쪽으로 반올림한다', () {
      expect(formatNumber(122.5), '122');
      expect(formatNumber(123.5), '124');
      expect(formatNumber(0.5), '0');
      expect(formatNumber(1.5), '2');
      expect(formatNumber(122.51), '123');
    });
  });

  group('formatCardDate', () {
    test('올해 글은 월.일', () {
      expect(
        formatCardDate(DateTime(2026, 11, 28, 17, 24), DateTime(2026, 12, 3)),
        '11.28',
      );
      expect(
        formatCardDate(DateTime(2026, 1, 5, 9, 0), DateTime(2026, 12, 3)),
        '01.05',
      );
    });

    test('지난해까지의 글은 연.월.일 (연도는 두 자리)', () {
      expect(
        formatCardDate(DateTime(2025, 12, 31, 23, 59), DateTime(2026, 1, 1)),
        '25.12.31',
      );
    });

    test('서버의 UTC 시각을 휴대폰의 시간대로 바꿔 보여 준다', () {
      //  한국 시간으로는 다음 날 새벽 5시라, 시간대를 바꾸지 않으면 날짜가 하루 다르다
      final utc = DateTime.utc(2026, 11, 27, 20, 0);
      final wall = wallClock(utc);
      expect(
        formatCardDate(utc, DateTime(2026, 12, 3)),
        '${two(wall.month)}.${two(wall.day)}',
      );
    });
  });

  group('formatDetailTime', () {
    test('서버의 UTC 시각을 휴대폰의 시간대로 바꿔 보여 준다', () {
      final utc = DateTime.utc(2026, 11, 27, 20, 0);
      final wall = wallClock(utc);
      expect(
        formatDetailTime(utc),
        '${wall.month}월 ${wall.day}일 ${two(wall.hour)}:${two(wall.minute)}',
      );
    });

    test('웹의 글 상세처럼 "11월 27일 19:34"', () {
      expect(formatDetailTime(DateTime(2026, 11, 27, 19, 34)), '11월 27일 19:34');
      expect(formatDetailTime(DateTime(2026, 1, 2, 3, 4)), '1월 2일 03:04');
    });
  });
}

//  [휴대폰의 벽시계] UTC 시각에 이 휴대폰(테스트를 돌리는 컴퓨터)의 시간대 차이를 더한다. 월, 일, 시가 휴대폰에서 보이는 값이 된다
DateTime wallClock(DateTime utc) {
  return utc.add(utc.toLocal().timeZoneOffset);
}

//  [두 자리] 7 → 07
String two(int value) {
  return value.toString().padLeft(2, '0');
}
