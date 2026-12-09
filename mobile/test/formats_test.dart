import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/formats.dart';

// 웹 화면과 같은 글자가 나오는지 본다 (JM-90)
// 시간대 테스트는 기대하는 글자를 검사할 함수(toLocal)가 아니라 시간대의 차이(timeZoneOffset)로 따로 만든다.
// UTC 시간대에서 돌리면 바꾸기 전과 후가 같아 가려내지 못하므로, CI에서는 한국(TZ=Asia/Seoul)과 LA(TZ=America/Los_Angeles) 두 시간대로 돌린다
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

  group('formatCardWhen', () {
    final now = DateTime(2026, 12, 4, 17, 16);

    test('하루가 안 된 글은 지난 시간 (남는 분은 버린다)', () {
      expect(formatCardWhen(now, now), '방금 전');
      expect(
        formatCardWhen(now.subtract(const Duration(seconds: 59)), now),
        '방금 전',
      );
      expect(
        formatCardWhen(now.subtract(const Duration(seconds: 60)), now),
        '1분 전',
      );
      expect(
        formatCardWhen(
          now.subtract(const Duration(minutes: 59, seconds: 59)),
          now,
        ),
        '59분 전',
      );
      expect(
        formatCardWhen(now.subtract(const Duration(hours: 1)), now),
        '1시간 전',
      );
      expect(
        formatCardWhen(now.subtract(const Duration(minutes: 189)), now),
        '3시간 전',
      );
      expect(
        formatCardWhen(
          now.subtract(const Duration(hours: 23, minutes: 59)),
          now,
        ),
        '23시간 전',
      );
    });

    test('글의 시각이 지금보다 조금 뒤여도(휴대폰 시계가 늦을 때) 방금 전', () {
      expect(formatCardWhen(now.add(const Duration(seconds: 5)), now), '방금 전');
    });

    test('만 24시간부터는 날짜: 올해 글은 앞의 0 없이 월.일', () {
      expect(
        formatCardWhen(now.subtract(const Duration(hours: 24)), now),
        '12.3',
      );
      expect(formatCardWhen(DateTime(2026, 11, 28, 17, 24), now), '11.28');
      expect(formatCardWhen(DateTime(2026, 1, 5, 9, 0), now), '1.5');
    });

    test('지난해까지의 글은 연도 두 자리를 붙인 연.월.일 (두 자리씩)', () {
      final newYear = DateTime(2027, 1, 5, 9, 0);
      expect(formatCardWhen(DateTime(2026, 12, 4, 14, 7), newYear), '26.12.04');
      expect(formatCardWhen(DateTime(2027, 1, 3, 10, 0), newYear), '1.3');
      expect(formatCardWhen(DateTime(2025, 6, 15, 13, 0), newYear), '25.06.15');
    });

    test('새해 첫날에도 하루가 안 된 지난해 글은 지난 시간', () {
      final newYearsDay = DateTime(2027, 1, 1, 0, 30);
      expect(
        formatCardWhen(DateTime(2026, 12, 31, 23, 0), newYearsDay),
        '1시간 전',
      );
      expect(
        formatCardWhen(DateTime(2026, 12, 31, 0, 10), newYearsDay),
        '26.12.31',
      );
    });

    test('해가 바뀐 줄도 휴대폰의 시간대로 가른다', () {
      // UTC로는 2026년 12월 31일 16시, 한국 시간으로는 2027년 1월 1일 1시, LA 시간으로는 12월 31일 8시다 (CI는 두 시간대로 돌린다)
      final utc = DateTime.utc(2026, 12, 31, 16);
      final wall = wallClock(utc);
      final expected = wall.year == 2027
          ? '${wall.month}.${wall.day}'
          : '${two(wall.year % 100)}.${two(wall.month)}.${two(wall.day)}';
      expect(formatCardWhen(utc, DateTime(2027, 1, 3)), expected);
    });

    test('서버의 UTC 시각을 휴대폰의 시간대로 바꿔 보여 준다', () {
      // 한국 시간으로는 다음 날 새벽 5시라, 시간대를 바꾸지 않으면 날짜가 하루 다르다
      final utc = DateTime.utc(2026, 11, 27, 20, 0);
      final wall = wallClock(utc);
      expect(
        formatCardWhen(utc, DateTime(2026, 12, 3)),
        '${wall.month}.${wall.day}',
      );
    });
  });

  group('speakCardWhen', () {
    test('화면 읽기 프로그램에는 날짜를 "12월 3일"처럼, 지난해까지의 글은 연도까지 준다', () {
      final now = DateTime(2026, 12, 4, 17, 16);
      expect(
        speakCardWhen(now.subtract(const Duration(hours: 3)), now),
        '3시간 전',
      );
      expect(
        speakCardWhen(now.subtract(const Duration(hours: 24)), now),
        '12월 3일',
      );
      expect(speakCardWhen(DateTime(2025, 6, 15, 13, 0), now), '2025년 6월 15일');
    });
  });

  group('formatCardCount', () {
    test('100부터는 99+', () {
      expect(formatCardCount(0), '0');
      expect(formatCardCount(99), '99');
      expect(formatCardCount(100), '99+');
      expect(formatCardCount(1234567), '99+');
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

  group('formatNoticeDate', () {
    test('웹의 공지처럼 "2026.12.09" (한 자리 월과 일 앞에 0)', () {
      expect(formatNoticeDate(DateTime(2026, 12, 9)), '2026.12.09');
      expect(formatNoticeDate(DateTime(2027, 1, 2)), '2027.01.02');
    });

    test('서버의 "2026-12-09"를 시간대를 바꾸지 않고 그 날짜 그대로 보여 준다 (JM-134)', () {
      // 날짜만 있는 글자는 휴대폰의 그날 0시로 읽힌다. UTC로 읽어 바꾸면 미국 시간대의 휴대폰에서 하루 앞 날짜가 된다
      // 이 테스트는 한국이나 UTC 시간대의 컴퓨터에서는 그 실수를 잡지 못한다. 실수를 잡는 것은 models_test의 isUtc 확인이다
      expect(formatNoticeDate(DateTime.parse('2026-12-09')), '2026.12.09');
      expect(formatNoticeDate(DateTime.parse('2026-01-01')), '2026.01.01');
    });
  });
}

// UTC 시각에 이 휴대폰(테스트를 돌리는 컴퓨터)의 시간대 차이를 더한다. 월, 일, 시가 휴대폰에서 보이는 값이 된다
DateTime wallClock(DateTime utc) {
  return utc.add(utc.toLocal().timeZoneOffset);
}

// 두 자리로 맞춘 글자. 7 → 07
String two(int value) {
  return value.toString().padLeft(2, '0');
}
