import 'dart:io';

import 'package:device_info_plus/device_info_plus.dart';
import 'package:flutter/foundation.dart';
import 'package:package_info_plus/package_info_plus.dart';

//  [앱 이름표] 서버가 앱의 요청을 알아보는 User-Agent를 만든다 (JM-90, 기획서 19.3절)
//  모양: JjikmukApp/{앱 버전} ({IOS 또는 ANDROID} {OS 버전}; {DEBUG 또는 RELEASE})
//  예: JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG), JjikmukApp/0.1.0+1 (ANDROID 17; RELEASE)
//  서버(AppAgent.java)는 이 모양이 아니면 앱 조회 기록을 받지 않는다 (400 INVALID_APP_AGENT)
//  운영자가 맥북에서 깐 개발용 앱은 DEBUG라서, 기록을 셀 때 운영자의 시험을 뺄 수 있다
class AppAgent {
  //  [이름표 글자] 받은 값으로 이름표를 만든다. 기기 없이도 테스트할 수 있게 값 읽기(load)와 나눴다
  //  appVersion은 pubspec의 version에서 + 앞(0.1.0), buildNumber는 + 뒤(1)이다
  //  [새 문법] {required bool ios, ...} : 이름을 붙여 넘기는 매개변수. 부를 때 format(ios: true, ...)처럼 이름을 적고, required는 꼭 넘겨야 한다
  static String format({
    required bool ios,
    required String appVersion,
    required String buildNumber,
    required String osVersion,
    required bool release,
  }) {
    final version = buildNumber.isEmpty
        ? appVersion
        : '$appVersion+$buildNumber';
    final platform = ios ? 'IOS' : 'ANDROID';
    final build = release ? 'RELEASE' : 'DEBUG';
    return 'JjikmukApp/$version ($platform ${cleanOsVersion(osVersion)}; $build)';
  }

  //  [OS 버전 다듬기] 서버가 받는 글자(숫자, 영문, 점, 밑줄, 붙임표 20자까지)만 남긴다
  //  다른 글자는 밑줄로 바꾸고, 길면 자르고, 비면 unknown을 쓴다
  static String cleanOsVersion(String raw) {
    //  [새 문법] RegExp(r'...') : 정규식. r을 앞에 붙인 글자는 \ 같은 글자를 바꾸지 않고 그대로 둔다
    final cleaned = raw.trim().replaceAll(RegExp(r'[^0-9A-Za-z._-]'), '_');
    if (cleaned.isEmpty) {
      return 'unknown';
    } else if (cleaned.length > 20) {
      return cleaned.substring(0, 20);
    } else {
      return cleaned;
    }
  }

  //  [이름표 만들기] 앱 버전과 OS 버전을 플러그인으로 읽어 이름표를 만든다
  //  package_info_plus: 빌드에 들어간 앱 버전 (pubspec의 version)
  //  device_info_plus: 기기의 OS 버전 (아이폰 27.2, 안드로이드 17)
  //  [새 문법] Future<String> : 나중에 String을 돌려주는 값. async 함수는 Future를 돌려주고, 부르는 쪽은 await로 기다린다
  static Future<String> load() async {
    final ios = Platform.isIOS;
    try {
      //  1. 앱 버전
      final package = await PackageInfo.fromPlatform();
      //  2. OS 버전
      final deviceInfo = DeviceInfoPlugin();
      String osVersion;
      if (ios) {
        osVersion = (await deviceInfo.iosInfo).systemVersion;
      } else {
        osVersion = (await deviceInfo.androidInfo).version.release;
      }
      return format(
        ios: ios,
        appVersion: package.version,
        buildNumber: package.buildNumber,
        osVersion: osVersion,
        release: kReleaseMode,
      );
    } catch (error) {
      //  읽지 못해도 앱은 쓸 수 있게 한다. 이름표 모양은 지켜서 서버가 받는다 (버전만 0.0.0, unknown)
      debugPrint('앱 이름표의 값을 읽지 못했다: $error');
      return format(
        ios: ios,
        appVersion: '0.0.0',
        buildNumber: '',
        osVersion: '',
        release: kReleaseMode,
      );
    }
  }
}

//  [모든 연결에 이름표] 앱이 만드는 HTTP 연결의 User-Agent를 앱 이름표로 바꾼다
//  API 호출(http 패키지)과 사진 받기(Image.network)가 모두 HttpClient로 연결을 만든다.
//  API 호출은 머리글로 넘기면 이름표를 바꿔 달지만(http 패키지), 사진(Image.network)은 넘긴 머리글을
//  다트의 기본 이름표 "Dart/3.14 (dart:io)" 뒤에 덧붙인다. 그래서 요청마다 붙이지 않고 연결을 만드는 곳에서 한 번에 바꾼다
//  [새 문법] HttpOverrides : 앱 안에서 HttpClient()를 만들 때 끼어들어 만들어진 연결의 설정을 바꾼다. main에서 HttpOverrides.global에 넣는다
class AppHttpOverrides extends HttpOverrides {
  //  [새 문법] AppHttpOverrides(this.userAgent) : 받은 값을 같은 이름의 칸에 바로 넣는 생성자 (자바의 this.userAgent = userAgent)
  AppHttpOverrides(this.userAgent);

  final String userAgent;

  //  [새 문법] @override : 부모 클래스의 메서드를 다시 쓴다는 표시 (자바의 @Override와 같다)
  //  [새 문법] SecurityContext? : null일 수도 있는 타입. ?가 없는 타입에는 null을 넣을 수 없다
  @override
  HttpClient createHttpClient(SecurityContext? context) {
    final client = super.createHttpClient(context);
    client.userAgent = userAgent;
    return client;
  }
}
