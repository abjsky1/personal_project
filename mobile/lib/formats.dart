// 서버의 값을 화면에 보일 글자로 바꾼다 (JM-90). 웹 화면과 같은 모양을 만든다

// 소수점 아래를 반올림하고 세 자리마다 쉼표를 찍는다. 예: 1500.4 → 1,500
// 웹(fmt:formatNumber)과 같은 반올림을 써서, 같은 글의 숫자가 웹과 앱에서 1씩 달라 보이지 않게 한다
String formatNumber(double value) {
  // 1. 웹과 같은 방식으로 반올림한다
  final rounded = roundHalfEven(value);
  // 2. 뒤에서부터 세 자리마다 쉼표를 넣는다
  final digits = rounded.abs().toString();
  final buffer = StringBuffer();
  for (var i = 0; i < digits.length; i++) {
    if (i > 0 && (digits.length - i) % 3 == 0) {
      buffer.write(',');
    }
    buffer.write(digits[i]);
  }
  if (rounded < 0) {
    return '-$buffer';
  } else {
    return buffer.toString();
  }
}

// 정수에 세 자리마다 쉼표를 찍는다. 예: 2300 → 2,300 (JM-140, 서버가 반올림해 보낸 내 기록의 숫자)
String formatCount(int value) {
  return formatNumber(value.toDouble());
}

// 딱 가운데(.5)이면 짝수가 되는 쪽으로 반올림한다. 예: 122.5 → 122, 123.5 → 124
// 자바의 숫자 모양(DecimalFormat)이 기본으로 이렇게 반올림해서 웹 화면의 숫자가 이 값이다. 다트의 round()는 123으로 올린다
int roundHalfEven(double value) {
  final floor = value.floor();
  final rest = value - floor;
  if (rest > 0.5) {
    return floor + 1;
  } else if (rest < 0.5) {
    return floor;
  } else if (floor.isEven) {
    return floor;
  } else {
    return floor + 1;
  }
}

// 카드의 사진 오른쪽 위에 얹는 올린 때 (JM-124, 운영자 안)
// 하루가 안 된 글은 지난 시간: 1분이 안 되면 "방금 전", 1시간이 안 되면 "45분 전", 24시간이 안 되면 "3시간 전" (남는 분은 버린다)
// 그 뒤는 날짜: 올해 글은 "12.3"처럼 앞의 0 없이 월.일, 지난해까지의 글은 "26.12.04"처럼 연도 두 자리를 붙인다 (운영자 12-04)
// 웹 카드는 그대로다: 둘째 줄 오른쪽 끝에 "12.03" (운영자가 웹은 바꾸지 않기로 함)
// 서버는 UTC로 보내고, 앱은 휴대폰의 시간대로 바꿔 보여 준다 (기획서 19.2절). now는 지금 시각 (테스트에서 정할 수 있게 받는다)
// 글의 시각이 now보다 뒤면(휴대폰 시계가 늦을 때) 지난 시간이 0보다 작아 "방금 전"이다
String formatCardWhen(DateTime createdAt, DateTime now) {
  final age = now.difference(createdAt);
  if (age.inMinutes < 1) {
    return '방금 전';
  } else if (age.inHours < 1) {
    return '${age.inMinutes}분 전';
  } else if (age.inHours < 24) {
    return '${age.inHours}시간 전';
  }
  final local = createdAt.toLocal();
  if (local.year == now.toLocal().year) {
    return '${local.month}.${local.day}';
  } else {
    return '${_twoDigits(local.year % 100)}.${_twoDigits(local.month)}.${_twoDigits(local.day)}';
  }
}

// 화면 읽기 프로그램이 읽을 올린 때 (JM-124): 날짜는 "12월 3일", 지난해까지의 글은 "2026년 12월 4일"
// 보이는 "12.3"은 소수처럼 읽혀서 따로 준다. 하루가 안 된 글은 보이는 글 그대로 ("3시간 전")
String speakCardWhen(DateTime createdAt, DateTime now) {
  if (now.difference(createdAt).inHours < 24) {
    return formatCardWhen(createdAt, now);
  }
  final local = createdAt.toLocal();
  if (local.year == now.toLocal().year) {
    return '${local.month}월 ${local.day}일';
  } else {
    return '${local.year}년 ${local.month}월 ${local.day}일';
  }
}

// 카드에 보이는 좋아요, 댓글, 조회수: 100부터는 "99+" (JM-124, 운영자 안). 숫자 줄의 길이에 끝이 생긴다
// 화면 읽기 프로그램은 카드에서도 정확한 숫자를 읽고, 정확한 숫자는 글 상세에서도 보인다
String formatCardCount(int count) {
  if (count >= 100) {
    return '99+';
  } else {
    return '$count';
  }
}

// "11월 27일 19:34" (웹의 글 상세와 같은 모양). 휴대폰의 시간대로 보여 준다
String formatDetailTime(DateTime createdAt) {
  final local = createdAt.toLocal();
  return '${local.month}월 ${local.day}일 ${_twoDigits(local.hour)}:${_twoDigits(local.minute)}';
}

// 공지의 날짜 "2026.12.09" (웹의 공지 목록과 상세와 같은 모양, JM-134)
// 공지의 날짜는 시각이 없는 한국 날짜라서 시간대를 바꾸지 않고 받은 날짜 그대로 쓴다
String formatNoticeDate(DateTime date) {
  return '${date.year}.${_twoDigits(date.month)}.${_twoDigits(date.day)}';
}

// 한 자리 숫자 앞에 0을 붙인다. 예: 7 → 07
String _twoDigits(int value) {
  return value.toString().padLeft(2, '0');
}
