import 'package:flutter/foundation.dart';

// 앱이 부를 서버 주소를 고른다 (JM-90, 기획서 19.6절)
// 실행할 때 --dart-define=API_BASE_URL=... 로 고르고, 주지 않으면 실제 서버를 부른다
//   iOS 시뮬레이터: http://localhost:8080 (맥북의 로컬 서버)
//   안드로이드 에뮬레이터: http://10.0.2.2:8080 (에뮬레이터 안에서 맥북을 가리키는 주소)
//   실기기와 출시 빌드: 주지 않는다 (https://jjikmuk.com)
class ApiConfig {
  static const String realServer = 'https://jjikmuk.com';

  static const String _fromBuild = String.fromEnvironment(
    'API_BASE_URL',
    defaultValue: realServer,
  );

  // 빌드에 넣은 주소를 확인해서 돌려준다. kDebugMode는 개발 빌드(flutter run)일 때 true다
  // 개발 빌드가 아니면(출시 빌드와 프로필 빌드) https 주소만 쓴다: 로그인 값(JM-136)을 http로 보내지 않게 (JM-136 검토)
  static String baseUrl() {
    return checkBaseUrl(_fromBuild, release: !kDebugMode);
  }
}

// "http(s)://서버[:포트]" 모양의 주소만 받고, 끝의 / 는 뗀다 (경로를 붙일 때 //가 되지 않게)
// 출시 빌드는 https 주소만 쓴다 (기획서 19.6절, JM-136부터 프로필 빌드도). 다른 주소면 앱이 시작하지 않아서 잘못 만든 출시 빌드를 바로 알 수 있다
String checkBaseUrl(String url, {required bool release}) {
  // 1. 앞뒤 빈칸과 끝의 / 를 뗀다
  var trimmed = url.trim();
  while (trimmed.endsWith('/')) {
    trimmed = trimmed.substring(0, trimmed.length - 1);
  }
  // 2. http나 https로 시작하고 서버 이름이 있는지, 경로, ?, #, 사용자 정보(이름@)가 붙지 않았는지 본다
  //    (#이 붙으면 뒤에 붙인 API 경로가 # 뒤로 들어가 모든 요청이 첫 화면으로 간다)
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
  // 3. 출시 빌드는 https만
  if (release && uri.scheme != 'https') {
    throw StateError('출시 빌드는 https 주소만 쓴다: $url');
  }
  return trimmed;
}
