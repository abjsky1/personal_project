//  [숫자와 날짜 모양] 서버의 값을 화면에 보일 글자로 바꾼다 (JM-90). 웹 화면과 같은 모양을 만든다

//  [반올림한 숫자] 소수점 아래를 반올림하고 세 자리마다 쉼표를 찍는다. 예: 1500.4 → 1,500
//  웹(fmt:formatNumber)과 같은 반올림을 써서, 같은 글의 숫자가 웹과 앱에서 1씩 달라 보이지 않게 한다
String formatNumber(double value) {
  //  1. 웹과 같은 방식으로 반올림한다
  final rounded = roundHalfEven(value);
  //  2. 뒤에서부터 세 자리마다 쉼표를 넣는다
  final digits = rounded.abs().toString();
  final buffer = StringBuffer();
  //  [새 문법] var : 타입을 적지 않고 처음 넣은 값으로 타입을 정하는 변수. 나중에 다른 값을 넣을 수 있다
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

//  [짝수 쪽 반올림] 딱 가운데(.5)이면 짝수가 되는 쪽으로 반올림한다. 예: 122.5 → 122, 123.5 → 124
//  자바의 숫자 모양(DecimalFormat)이 기본으로 이렇게 반올림해서 웹 화면의 숫자가 이 값이다. 다트의 round()는 123으로 올린다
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

//  [카드 날짜] 올해 글은 "11.28", 지난해까지의 글은 "25.12.31" (웹의 휴대폰 카드와 같은 모양)
//  서버는 UTC로 보내고, 앱은 휴대폰의 시간대로 바꿔 보여 준다 (기획서 19.2절). now는 지금 시각 (테스트에서 날짜를 정할 수 있게 받는다)
String formatCardDate(DateTime createdAt, DateTime now) {
  final local = createdAt.toLocal();
  final monthDay = '${_twoDigits(local.month)}.${_twoDigits(local.day)}';
  if (local.year == now.toLocal().year) {
    return monthDay;
  } else {
    return '${_twoDigits(local.year % 100)}.$monthDay';
  }
}

//  [상세 시각] "11월 27일 19:34" (웹의 글 상세와 같은 모양). 휴대폰의 시간대로 보여 준다
String formatDetailTime(DateTime createdAt) {
  final local = createdAt.toLocal();
  return '${local.month}월 ${local.day}일 ${_twoDigits(local.hour)}:${_twoDigits(local.minute)}';
}

//  [두 자리] 한 자리 숫자 앞에 0을 붙인다. 예: 7 → 07
//  [새 문법] 이름 앞의 _ : 이 파일 안에서만 쓰는 이름 (자바의 private과 비슷하다)
String _twoDigits(int value) {
  return value.toString().padLeft(2, '0');
}
