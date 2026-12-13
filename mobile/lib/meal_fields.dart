import 'dart:math';
import 'dart:typed_data';

import 'package:material_ui/material_ui.dart';

import 'styles.dart';

// 끼니와 먹은 날, 공개 (JM-143). 웹 글쓰기(posts/new.jsp)의 칸과, 글 화면의 "끼니와 날짜", "공개 바꾸기"와 같은 규칙, 같은 문구다
// 회원의 글에만 있다. 사진 올리기 화면(upload_page.dart)과 글 상세의 고치는 칸(post_edit_forms.dart)이 함께 쓴다
// 끼니는 공개(피드 카드와 글 화면)이고, 먹은 날은 마이페이지의 내 기록에만 쓴다 (서버의 MealDay)

// 끼니 다섯: 서버에 보내는 이름과 화면의 이름, 화면의 차례 (서버의 Meal과 같은 차례: 아침, 점심, 저녁, 야식, 간식)
const List<(String, String)> mealChoices = [
  ('BREAKFAST', '아침'),
  ('LUNCH', '점심'),
  ('DINNER', '저녁'),
  ('LATE_NIGHT', '야식'),
  ('SNACK', '간식'),
];

// 끼니와 날짜 칸 아래의 안내 (웹 글 화면의 "끼니와 날짜"와 같다)
const String mealHintText = '끼니는 피드에도 보이고, 먹은 날은 마이페이지의 내 기록에만 써요.';
// 글쓰기의 안내는 사진으로 다시 고르는 것을 덧붙인다 (웹 글쓰기와 같다)
const String uploadMealHintText = '$mealHintText 사진을 고르면 찍은 때로 다시 골라 둬요.';
// 글쓰기의 "누가 볼까요" 아래 안내 (웹 글쓰기와 같다)
const String uploadPrivateHintText =
    '나만 보기는 피드와 검색에 나오지 않고 마이페이지의 내 글에서만 보여요. 좋아요와 댓글은 받지 않아요. 올린 뒤에도 글 화면에서 바꿀 수 있어요.';
// 글 화면의 "공개 바꾸기" 안내: 공개 글이면 나만 보기로, 나만 보기 글이면 공개로 바꾸는 단추 아래 (웹과 같다)
const String toPrivateHintText =
    '피드와 검색에서 빠지고 마이페이지의 내 글에서만 보여요. 받은 좋아요와 댓글은 다시 공개하면 그대로 보여요. 이미 본 사람의 브라우저에 남은 사진은 지우지 못해요.';
const String toPublicHintText = '피드와 검색에 나오고 좋아요와 댓글을 받아요. 올린 때의 자리에 나와요.';

// 끼니와 먹은 날 하나 (서버의 MealDay). day는 날짜만 쓴다 (시각은 0시)
class MealDay {
  const MealDay(this.meal, this.day);

  final String meal;
  final DateTime day;
}

// 한국 시각의 지금 (벽시계의 년, 월, 일, 시만 읽는다). 한국은 서머타임이 없어 늘 UTC보다 9시간 빠르다
// 휴대폰의 시간대가 달라도 서버(MealDay.today, 한국 날짜)와 같은 날로 센다
DateTime koreaNow([DateTime? now]) {
  return (now ?? DateTime.now()).toUtc().add(const Duration(hours: 9));
}

// 한국 날짜의 오늘. 먹은 날로 고를 수 있는 마지막 날이다
DateTime koreaToday([DateTime? now]) {
  final korea = koreaNow(now);
  return DateTime(korea.year, korea.month, korea.day);
}

// 먹은 날로 고를 수 있는 가장 이른 날: 오늘부터 1년(365일) 전 (서버의 MealDay.MAX_DAYS_BACK과 같다)
DateTime firstMealDay(DateTime today) {
  return DateTime(today.year, today.month, today.day - 365);
}

// 먹은 날로 고를 수 있는 날인지: 1년 전부터 오늘까지 (서버의 MealDay.isAllowed와 같다)
bool mealDayAllowed(DateTime day, DateTime today) {
  final value = _dayNumber(day);
  return value <= _dayNumber(today) && value >= _dayNumber(firstMealDay(today));
}

// 날짜끼리 견주는 수 (2026-12-09 → 20261209). 시각과 시간대를 보지 않고 날짜만 견준다
int _dayNumber(DateTime day) {
  return day.year * 10000 + day.month * 100 + day.day;
}

// 이 시각(한국 시각의 벽시계)에 먹었다면 미리 골라 둘 끼니와 먹은 날 (서버의 MealDay.guess, Meal.at과 같은 규칙)
// 05:00 ~ 10:59 아침, 11:00 ~ 14:59 점심, 15:00 ~ 16:59 간식, 17:00 ~ 20:59 저녁, 그 밖은 야식.
// 0:00 ~ 4:59의 야식은 전날로 고른다 (자기 전에 먹은 것을 그날 하루에 넣는다). 고칠 때 서버와 웹 글쓰기의 script를 함께 고친다
MealDay guessMealDay(int year, int month, int day, int hour) {
  final date = DateTime(year, month, hour < 5 ? day - 1 : day);
  String meal = 'LATE_NIGHT';
  if (hour >= 5 && hour < 11) {
    meal = 'BREAKFAST';
  } else if (hour >= 11 && hour < 15) {
    meal = 'LUNCH';
  } else if (hour >= 15 && hour < 17) {
    meal = 'SNACK';
  } else if (hour >= 17 && hour < 21) {
    meal = 'DINNER';
  }
  return MealDay(meal, date);
}

// 지금 먹었다면 골라 둘 끼니와 먹은 날 (웹 글쓰기 화면을 열 때 서버가 미리 고르는 값과 같다)
MealDay mealDayNow([DateTime? now]) {
  final korea = koreaNow(now);
  return guessMealDay(korea.year, korea.month, korea.day, korea.hour);
}

// 찍은 시각("2026:12:09 12:31:05", 사진기의 시각)으로 고른 끼니와 먹은 날
// 모양이 틀리거나 고를 수 없는 날(1년보다 전, 오늘보다 뒤)이면 null (웹 글쓰기의 pickMeal과 같다)
MealDay? mealDayFromTakenAt(String takenAt, DateTime today) {
  final parts = _takenAtPattern.firstMatch(takenAt);
  if (parts == null) {
    return null;
  }
  final picked = guessMealDay(
    int.parse(parts.group(1)!),
    int.parse(parts.group(2)!),
    int.parse(parts.group(3)!),
    int.parse(parts.group(4)!),
  );
  return mealDayAllowed(picked.day, today) ? picked : null;
}

final RegExp _takenAtPattern = RegExp(
  r'^(\d{4}):(\d{2}):(\d{2}) (\d{2}):(\d{2})',
);

// 찍은 시각으로 골랐을 때 끼니 칸 아래의 안내 (웹 글쓰기와 같은 글: "사진을 찍은 때(12월 9일 12:31)로 골라 뒀어요. ...")
// 월과 일은 앞의 0을 떼고, 시와 분은 사진에 적힌 그대로 둔다
String takenAtHintText(String takenAt) {
  final parts = _takenAtPattern.firstMatch(takenAt)!;
  final month = int.parse(parts.group(2)!);
  final day = int.parse(parts.group(3)!);
  return '사진을 찍은 때($month월 $day일 ${parts.group(4)}:${parts.group(5)})로 골라 뒀어요. 맞지 않으면 바꿔 주세요.';
}

// 서버에 보내는 날짜 글자 ("2026-12-09")
String mealDayText(DateTime day) {
  final month = day.month.toString().padLeft(2, '0');
  final date = day.day.toString().padLeft(2, '0');
  return '${day.year}-$month-$date';
}

// 서버가 준 날짜 글자("2026-12-09")를 날짜로. 없거나 모양이 틀리면 null
DateTime? parseMealDay(String? text) {
  if (text == null) {
    return null;
  }
  final parsed = DateTime.tryParse(text);
  return parsed == null
      ? null
      : DateTime(parsed.year, parsed.month, parsed.day);
}

// 날짜 칸에 보일 글자 ("2026. 12. 09.", 웹의 날짜 칸이 한국어로 보이는 모양과 같다)
String mealDayBoxText(DateTime day) {
  final month = day.month.toString().padLeft(2, '0');
  final date = day.day.toString().padLeft(2, '0');
  return '${day.year}. $month. $date.';
}

// 사진 파일 앞부분의 EXIF에서 찍은 시각(DateTimeOriginal)을 읽는다. 없거나 읽을 수 없으면 null (PNG도 null)
// 웹 글쓰기 화면의 script(findTakenAt)와 같은 방법이다. 시각은 이 휴대폰에서만 쓰고 서버로 보내지 않는다 (고른 끼니와 날만 간다)
// 앱의 사진 고르기는 사진을 줄여 다시 저장해도 찍은 시각을 옮겨 담는다 (photo_picker.dart)
// 앞 256KB만 본다: EXIF는 파일 맨 앞쪽에 있다. 파일이 짧거나 모양이 틀려 범위 밖을 읽으면 null
String? photoTakenAt(Uint8List bytes) {
  final view = ByteData.sublistView(bytes, 0, min(bytes.length, 256 * 1024));
  try {
    return _findTakenAt(view);
  } on RangeError {
    return null;
  }
}

// JPEG는 FF D8로 시작하고, 조각마다 FF로 시작하는 표시 2바이트와 길이 2바이트가 붙는다.
// EXIF는 FF E1 조각 안의 "Exif" 다음에 있는 TIFF 구조다. 그림 자료(FF DA)가 시작되면 그만 찾는다
String? _findTakenAt(ByteData view) {
  if (view.getUint16(0) != 0xFFD8) {
    return null;
  }
  var offset = 2;
  while (offset + 10 <= view.lengthInBytes) {
    final marker = view.getUint16(offset);
    if ((marker & 0xFF00) != 0xFF00 || marker == 0xFFDA) {
      return null;
    }
    // 0x45786966: 글자 "Exif"
    if (marker == 0xFFE1 && view.getUint32(offset + 4) == 0x45786966) {
      return _readTiff(view, offset + 10);
    }
    offset += 2 + view.getUint16(offset + 2);
  }
  return null;
}

// TIFF: 첫 2바이트가 바이트 차례(II면 작은 자리부터, MM이면 큰 자리부터), 4바이트 뒤에 첫 목록(IFD0)의 자리.
// 목록은 칸 수(2바이트)와 12바이트짜리 칸들이다. IFD0의 0x8769가 EXIF 목록의 자리이고 그 목록의 0x9003이 찍은 시각.
// 없으면 IFD0의 0x0132(파일을 저장한 시각)를 쓴다
String? _readTiff(ByteData view, int start) {
  final order = view.getUint16(start) == 0x4949 ? Endian.little : Endian.big;
  final ifd0 = start + view.getUint32(start + 4, order);
  final exifPointer = _findEntry(view, ifd0, 0x8769, order);
  if (exifPointer != null) {
    final exifIfd = start + view.getUint32(exifPointer + 8, order);
    final original = _findEntry(view, exifIfd, 0x9003, order);
    if (original != null) {
      return _readAscii(view, start, original, order);
    }
  }
  final saved = _findEntry(view, ifd0, 0x0132, order);
  return saved == null ? null : _readAscii(view, start, saved, order);
}

// 목록에서 그 번호(tag)의 칸이 시작하는 자리. 없으면 null
int? _findEntry(ByteData view, int ifd, int tag, Endian order) {
  final count = view.getUint16(ifd, order);
  for (var i = 0; i < count; i++) {
    final entry = ifd + 2 + i * 12;
    if (view.getUint16(entry, order) == tag) {
      return entry;
    }
  }
  return null;
}

// 글자 칸: 길이가 4바이트보다 길면 값은 TIFF 시작에서 칸에 적힌 만큼 떨어진 곳에 있다 (찍은 시각은 20바이트)
String _readAscii(ByteData view, int start, int entry, Endian order) {
  final length = view.getUint32(entry + 4, order);
  final at = length > 4 ? start + view.getUint32(entry + 8, order) : entry + 8;
  final codes = [for (var i = 0; i < length - 1; i++) view.getUint8(at + i)];
  return String.fromCharCodes(codes);
}

// 끼니 다섯 가운데 하나를 고르는 칸 (웹의 fieldset.choice.meal-choice: 동그라미 칸과 이름이 한 줄에 이어지고, 넘치면 다음 줄)
// 글을 눌러도 고를 수 있다 (웹의 label.checkbox). value가 null이면 아무것도 골라져 있지 않다 (끼니를 채우기 전의 예전 글)
// onChanged가 null이면(보내는 중) 고를 수 없다
class MealChoice extends StatelessWidget {
  const MealChoice({super.key, required this.value, required this.onChanged});

  final String? value;
  final ValueChanged<String>? onChanged;

  @override
  Widget build(BuildContext context) {
    final changed = onChanged;
    return Semantics(
      label: '끼니',
      container: true,
      child: RadioGroup<String>(
        groupValue: value,
        onChanged: (meal) {
          if (meal != null && changed != null) {
            changed(meal);
          }
        },
        child: Wrap(
          children: [
            for (final (meal, label) in mealChoices)
              _ChoiceItem(
                value: meal,
                label: label,
                onTap: changed == null ? null : () => changed(meal),
              ),
          ],
        ),
      ),
    );
  }
}

// 동그라미 칸 하나와 이름 (누르는 자리는 높이 48)
class _ChoiceItem extends StatelessWidget {
  const _ChoiceItem({required this.value, required this.label, this.onTap});

  final String value;
  final String label;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.only(right: 12),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Radio<String>(
              value: value,
              enabled: onTap != null,
              activeColor: AppColors.green,
            ),
            Text(
              label,
              style: const TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ],
        ),
      ),
    );
  }
}

// 먹은 날 칸 (웹의 input type="date": 테두리 안에 "2026. 12. 09."와 달력 그림). 누르면 휴대폰의 날짜 고르기 창을 연다
// day가 null이면(날짜를 채우기 전의 예전 글) 비어 있다. onTap이 null이면(보내는 중) 누를 수 없다
// 화면 읽기(TalkBack, VoiceOver)에는 "먹은 날"과 고른 날을 읽는 단추 하나로 알린다. 안의 InkWell을 감추므로
// 누르는 일(onTap)도 여기에 단다: 달지 않으면 안드로이드의 TalkBack으로 두 번 눌러도 열리지 않는다 (JM-143 PR 전 검토)
// 칸은 글자 폭만큼이고 왼쪽에 붙는다 (폭을 가득 채우는 줄 안에서도. 웹의 날짜 칸과 같다)
class MealDayBox extends StatelessWidget {
  const MealDayBox({super.key, required this.day, required this.onTap});

  final DateTime? day;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final shown = day;
    return Align(
      alignment: Alignment.centerLeft,
      child: Semantics(
        button: true,
        enabled: onTap != null,
        onTap: onTap,
        label: '먹은 날',
        value: shown == null
            ? '고르지 않음'
            : '${shown.year}년 ${shown.month}월 ${shown.day}일',
        excludeSemantics: true,
        child: _box(shown),
      ),
    );
  }

  Widget _box(DateTime? shown) {
    return InkWell(
      onTap: onTap,
      child: Container(
        height: 48,
        padding: const EdgeInsets.symmetric(horizontal: 8),
        decoration: BoxDecoration(
          border: Border.all(color: AppColors.inputBorder),
          borderRadius: BorderRadius.circular(2),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              shown == null ? '----. --. --.' : mealDayBoxText(shown),
              style: TextStyle(
                fontSize: 16,
                color: onTap == null ? AppColors.faded : AppColors.text,
              ),
            ),
            const SizedBox(width: 12),
            Icon(
              Icons.calendar_today_outlined,
              size: 18,
              color: onTap == null ? AppColors.faded : AppColors.text,
            ),
          ],
        ),
      ),
    );
  }
}

// 휴대폰의 날짜 고르기 창을 연다 (웹의 날짜 칸을 누르면 뜨는 창과 같은 일). 고른 날, 닫았으면 null
// current: 칸에 지금 골라 둔 날 (창이 그 날을 보이며 열린다). saved: 글에 저장된 먹은 날 (글 화면의 끼니와 날짜 칸만)
// 고를 수 있는 날은 1년 전부터 오늘까지 (서버와 같다). 다만 1년이 지난 글은 저장된 날짜부터 (날짜는 그대로 두고 끼니만 고칠 수 있게, 웹의 min과 같다)
// 가장 이른 날은 고르는 중인 날이 아니라 저장된 날로 정한다: 다른 날을 골랐다가 다시 열어도 저장된 날로 돌아갈 수 있다 (JM-143 PR 전 검토)
// 창의 "오늘" 동그라미도 한국 날짜다 (currentDate. 주지 않으면 휴대폰 시간대의 오늘이라, 외국에서는 고를 수 있는 마지막 날과 어긋난다)
Future<DateTime?> pickMealDay(
  BuildContext context,
  DateTime? current, {
  DateTime? saved,
}) async {
  final today = koreaToday();
  var first = firstMealDay(today);
  if (saved != null && _dayNumber(saved) < _dayNumber(first)) {
    first = saved;
  }
  var initial = current ?? today;
  if (_dayNumber(initial) > _dayNumber(today)) {
    initial = today;
  }
  if (_dayNumber(initial) < _dayNumber(first)) {
    initial = first;
  }
  final picked = await showDatePicker(
    context: context,
    initialDate: initial,
    firstDate: first,
    lastDate: today,
    currentDate: today,
    helpText: '먹은 날',
  );
  return picked == null
      ? null
      : DateTime(picked.year, picked.month, picked.day);
}

// 누가 볼까요 (웹 글쓰기의 fieldset.choice): 굵은 이름과 "모두에게 공개", "나만 보기" 둘 중 하나 (칼로리 확정 방식과 같은 모양)
// private: 나만 보기를 골랐는지. onChanged가 null이면(보내는 중) 고를 수 없다
class VisibilityChoice extends StatelessWidget {
  const VisibilityChoice({
    super.key,
    required this.private,
    required this.onChanged,
  });

  final bool private;
  final ValueChanged<bool>? onChanged;

  @override
  Widget build(BuildContext context) {
    final changed = onChanged;
    return RadioGroup<bool>(
      groupValue: private,
      onChanged: (value) {
        if (value != null && changed != null) {
          changed(value);
        }
      },
      child: Column(
        children: [
          _tile(false, '모두에게 공개', changed != null),
          _tile(true, '나만 보기', changed != null),
        ],
      ),
    );
  }

  Widget _tile(bool value, String text, bool enabled) {
    return RadioListTile<bool>(
      value: value,
      enabled: enabled,
      controlAffinity: ListTileControlAffinity.leading,
      contentPadding: EdgeInsets.zero,
      dense: true,
      activeColor: AppColors.green,
      title: Text(
        text,
        style: const TextStyle(fontSize: 16, color: AppColors.text),
      ),
    );
  }
}
