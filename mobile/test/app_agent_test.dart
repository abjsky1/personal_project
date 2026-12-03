import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/app_agent.dart';

//  [앱 이름표 테스트] 서버가 받는 모양의 이름표가 나오는지 본다 (JM-90, 기획서 19.3절)
//  [새 문법] group, test, expect : 테스트 묶음, 테스트 하나, "이 값이어야 한다" (자바의 JUnit과 같은 일)
void main() {
  //  서버(backend/common/web/AppAgent.java)의 FORMAT과 같은 정규식. 서버가 바뀌면 여기도 같이 고친다
  final serverFormat = RegExp(
    r'^JjikmukApp/(\d{1,4}(?:\.\d{1,4}){0,3}(?:\+\d{1,9})?) \((IOS|ANDROID) [0-9A-Za-z._-]{1,20}; (DEBUG|RELEASE)\)$',
  );

  group('format', () {
    test('아이폰 개발 빌드', () {
      final agent = AppAgent.format(
        ios: true,
        appVersion: '0.1.0',
        buildNumber: '1',
        osVersion: '27.2',
        release: false,
      );
      expect(agent, 'JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)');
      expect(serverFormat.hasMatch(agent), isTrue);
    });

    test('안드로이드 출시 빌드', () {
      final agent = AppAgent.format(
        ios: false,
        appVersion: '1.0.0',
        buildNumber: '12',
        osVersion: '17',
        release: true,
      );
      expect(agent, 'JjikmukApp/1.0.0+12 (ANDROID 17; RELEASE)');
      expect(serverFormat.hasMatch(agent), isTrue);
    });

    test('빌드 번호가 없으면 + 없이', () {
      final agent = AppAgent.format(
        ios: true,
        appVersion: '0.0.0',
        buildNumber: '',
        osVersion: '',
        release: false,
      );
      expect(agent, 'JjikmukApp/0.0.0 (IOS unknown; DEBUG)');
      expect(serverFormat.hasMatch(agent), isTrue);
    });

    test('pubspec의 지금 버전으로 만든 이름표를 서버가 받는다 (버전을 바꿀 때 서버 모양을 벗어나지 않게)', () {
      //  1. pubspec.yaml의 version 줄을 읽는다 (예: version: 0.1.0+1)
      final pubspec = File('pubspec.yaml').readAsStringSync();
      final match = RegExp(
        r'^version:\s*(\S+)',
        multiLine: true,
      ).firstMatch(pubspec);
      expect(match, isNotNull);
      //  [새 문법] ! : null이 아니라고 다트에게 알려 주고 쓴다. null이면 오류가 난다
      final parts = match!.group(1)!.split('+');
      //  2. 그 버전으로 이름표를 만들어 서버의 정규식에 맞는지 본다
      final agent = AppAgent.format(
        ios: false,
        appVersion: parts[0],
        buildNumber: parts.length > 1 ? parts[1] : '',
        osVersion: '17',
        release: true,
      );
      expect(serverFormat.hasMatch(agent), isTrue, reason: agent);
    });
  });

  group('cleanOsVersion', () {
    test('서버가 받는 글자만 남긴다', () {
      expect(AppAgent.cleanOsVersion('27.2'), '27.2');
      expect(AppAgent.cleanOsVersion('17'), '17');
      expect(AppAgent.cleanOsVersion('17 Beta (2)'), '17_Beta__2_');
      expect(AppAgent.cleanOsVersion('  '), 'unknown');
      expect(
        AppAgent.cleanOsVersion('1234567890123456789012'),
        '12345678901234567890',
      );
    });
  });

  test('AppHttpOverrides를 넣으면 새로 만드는 HttpClient의 User-Agent가 앱 이름표다', () {
    const agent = 'JjikmukApp/0.1.0+1 (IOS 27.2; DEBUG)';
    //  [새 문법] HttpOverrides.runWithHttpOverrides : 이 함수 안에서만 HttpOverrides를 바꿔 끼운다 (테스트끼리 섞이지 않게)
    HttpOverrides.runWithHttpOverrides(() {
      final client = HttpClient();
      expect(client.userAgent, agent);
      client.close();
    }, AppHttpOverrides(agent));
  });
}
