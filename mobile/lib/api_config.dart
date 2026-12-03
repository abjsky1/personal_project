import 'package:flutter/foundation.dart';

//  [서버 주소] 앱이 부를 서버 주소를 고른다 (JM-90, 기획서 19.6절)
//  실행할 때 --dart-define=API_BASE_URL=... 로 고르고, 주지 않으면 실제 서버를 부른다
//    iOS 시뮬레이터: http://localhost:8080 (맥북의 로컬 서버)
//    안드로이드 에뮬레이터: http://10.0.2.2:8080 (에뮬레이터 안에서 맥북을 가리키는 주소)
//    실기기와 출시 빌드: 주지 않는다 (https://jjikmuk.com)
class ApiConfig {
  //  [새 문법] static const : 빌드할 때 값이 정해지는 클래스의 상수 (자바의 static final과 비슷하다)
  static const String realServer = 'https://jjikmuk.com';

  //  [새 문법] String.fromEnvironment : 빌드할 때 --dart-define으로 넘긴 값을 읽는다. 값은 빌드할 때 앱 안에 들어간다
  //  [새 문법] 이름 앞의 _ : 이 파일 안에서만 쓰는 이름 (자바의 private과 비슷하다)
  static const String _fromBuild = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: realServer,
  );

  //  [쓸 주소] 빌드에 넣은 주소를 확인해서 돌려준다. kReleaseMode는 출시 빌드일 때 true다
  static String baseUrl() {
    return checkBaseUrl(_fromBuild, release: kReleaseMode);
  }
}

//  [주소 확인] "http(s)://서버[:포트]" 모양의 주소만 받고, 끝의 / 는 뗀다 (경로를 붙일 때 //가 되지 않게)
//  출시 빌드는 https 주소만 쓴다 (기획서 19.6절). 다른 주소면 앱이 시작하지 않아서 잘못 만든 출시 빌드를 바로 알 수 있다
//  [새 문법] {required bool release} : 이름을 붙여 넘기는 매개변수. 부를 때 checkBaseUrl(url, release: true)처럼 이름을 적고, required는 꼭 넘겨야 한다
String checkBaseUrl(String url, {required bool release}) {
  //  1. 앞뒤 빈칸과 끝의 / 를 뗀다
  //  [새 문법] var : 타입을 적지 않고 처음 넣은 값으로 타입을 정하는 변수. 나중에 다른 값을 넣을 수 있다
  var trimmed = url.trim();
  while (trimmed.endsWith('/')) {
    trimmed = trimmed.substring(0, trimmed.length - 1);
  }
  //  2. http나 https로 시작하고 서버 이름이 있는지, 경로, ?, #, 사용자 정보(이름@)가 붙지 않았는지 본다
  //     (#이 붙으면 뒤에 붙인 API 경로가 # 뒤로 들어가 모든 요청이 첫 화면으로 간다)
  //  [새 문법] Uri? : null일 수도 있는 타입. tryParse는 주소로 읽지 못하면 null을 돌려준다
  final Uri? uri = Uri.tryParse(trimmed);
  if (uri == null ||
      (uri.scheme != 'http' && uri.scheme != 'https') ||
      uri.host.isEmpty ||
      uri.path.isNotEmpty ||
      uri.hasQuery ||
      uri.hasFragment ||
      uri.userInfo.isNotEmpty) {
    throw ArgumentError('API_BASE_URL은 http(s)://서버[:포트] 모양이어야 한다: $url');
  }
  //  3. 출시 빌드는 https만
  if (release && uri.scheme != 'https') {
    throw StateError('출시 빌드는 https 주소만 쓴다: $url');
  }
  return trimmed;
}
