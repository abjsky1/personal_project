import 'dart:convert';

import 'package:flutter/foundation.dart';
//  [새 문법] import ... as http : 패키지의 이름들을 http.Client처럼 앞에 http.를 붙여 쓴다 (다른 이름과 겹치지 않게)
import 'package:http/http.dart' as http;

import 'models.dart';

//  [서버 API] 찍먹 서버의 앱 API 셋을 부른다 (JM-90, 기획서 19.2절, 13절 JSON API 표)
//  앱 이름표(User-Agent)는 여기서 붙이지 않는다. 앱이 만드는 모든 연결에 main이 한 번에 붙인다 (AppHttpOverrides)
class ApiClient {
  //  client: 테스트에서 가짜 서버(MockClient)를 넣을 수 있게 받는다. 앱에서는 넘기지 않아 진짜 연결을 쓴다
  //  [새 문법] {required this.baseUrl, http.Client? client} : 이름을 붙여 넘기는 매개변수. required는 꼭 넘겨야 하고, this.baseUrl은 받은 값을 같은 이름의 칸에 바로 넣는다
  //  [새 문법] http.Client? : null일 수도 있는 타입. 넘기지 않으면 null이다
  //  [새 문법] : _client = ... : 생성자의 본문보다 먼저 칸을 채우는 자리 (초기화 목록). final 칸은 여기서 채운다
  //  [새 문법] ?? : 앞의 값이 null이면 뒤의 값을 쓴다
  ApiClient({required this.baseUrl, http.Client? client})
    : _client = client ?? http.Client();

  //  부를 서버 주소 (끝에 /가 없다. 예: https://jjikmuk.com)
  final String baseUrl;
  //  [새 문법] 이름 앞의 _ : 이 파일 안에서만 쓰는 이름 (자바의 private과 비슷하다)
  final http.Client _client;

  //  서버가 이 시간 안에 답하지 않으면 실패로 본다
  //  [새 문법] static const : 빌드할 때 값이 정해지는 클래스의 상수 (자바의 static final과 비슷하다)
  static const Duration _timeout = Duration(seconds: 15);

  //  [사진 주소] 서버가 준 경로(/images/파일이름) 앞에 부른 서버 주소를 붙인다 (기획서 19.2절)
  String imageUrl(String path) {
    return '$baseUrl$path';
  }

  //  [피드 한 쪽] GET /api/posts?page=N
  //  [새 문법] Future<FeedPage> : 나중에 FeedPage를 돌려주는 값. async 함수는 Future를 돌려주고, 부르는 쪽은 await로 기다린다
  Future<FeedPage> fetchFeed(int page) async {
    final json = await _getJson('/api/posts?page=$page');
    return FeedPage.fromJson(json);
  }

  //  [글 하나] GET /api/posts/{id}. 없는 글이나 지운 글이면 ApiException(404)을 던진다
  Future<PostDetail> fetchPost(int id) async {
    final json = await _getJson('/api/posts/$id');
    return PostDetail.fromJson(json);
  }

  //  [앱 조회 기록] POST /api/posts/{id}/app-view (기획서 19.3절). 글 상세를 처음 열 때 한 번 부른다
  //  운영자가 참고하는 기록이라, 실패해도 화면에는 알리지 않고 개발 로그에만 남긴다
  Future<void> sendAppView(int id) async {
    try {
      final response = await _client
          .post(Uri.parse('$baseUrl/api/posts/$id/app-view'))
          .timeout(_timeout);
      if (response.statusCode != 204) {
        debugPrint('앱 조회 기록을 남기지 못했다: ${response.statusCode}');
      }
    } catch (error) {
      debugPrint('앱 조회 기록을 보내지 못했다: $error');
    }
  }

  //  [JSON 받기] GET으로 받아 JSON을 읽는다. 200이 아니면 ApiException을 던진다
  Future<Map<String, dynamic>> _getJson(String path) async {
    //  1. 서버에 묻는다
    final response = await _client
        .get(
          Uri.parse('$baseUrl$path'),
          headers: {'Accept': 'application/json'},
        )
        .timeout(_timeout);
    //  2. 응답 바이트를 UTF-8로 읽는다 (기획서 19.2절)
    //     서버는 Content-Type에 charset을 붙이지 않는다. http 패키지(1.6)는 그런 application/json을 UTF-8로 읽지만,
    //     Content-Type이 다르거나 없으면 latin1로 읽어 한글이 깨진다. 머리글에 기대지 않게 바이트를 직접 읽는다
    //     allowMalformed: UTF-8이 아닌 바이트(예: 다른 서버의 오류 화면)가 와도 멈추지 않고 읽는다
    final text = utf8.decode(response.bodyBytes, allowMalformed: true);
    //  3. 200이 아니면 서버가 보낸 오류 이름(예: POST_NOT_FOUND)을 담아 던진다
    if (response.statusCode != 200) {
      throw ApiException(response.statusCode, _errorCode(text));
    }
    return jsonDecode(text) as Map<String, dynamic>;
  }

  //  [오류 이름] 서버의 JSON 오류 {"code": "...", "message": "...", "traceId": "..."}에서 code를 꺼낸다. JSON이 아니면 null
  String? _errorCode(String text) {
    try {
      final json = jsonDecode(text);
      //  [새 문법] is : 값이 그 타입인지 본다 (자바의 instanceof). 맞으면 그 아래에서 그 타입으로 쓸 수 있다
      if (json is Map<String, dynamic> && json['code'] is String) {
        return json['code'] as String;
      } else {
        return null;
      }
    } catch (error) {
      return null;
    }
  }
}

//  [API 오류] 서버가 200이 아닌 답을 줬을 때 던진다
class ApiException implements Exception {
  ApiException(this.statusCode, this.code);

  //  HTTP 상태 (예: 404)
  final int statusCode;
  //  서버의 오류 이름 (예: POST_NOT_FOUND). 오류 JSON이 없으면 null
  final String? code;

  //  [새 문법] get : 칸처럼 괄호 없이 읽는 메서드. error.notFound처럼 부른다
  //  없는 글이나 지운 글인지
  bool get notFound => statusCode == 404;

  //  [새 문법] @override : 부모 클래스의 메서드를 다시 쓴다는 표시 (자바의 @Override와 같다)
  @override
  String toString() {
    return 'ApiException($statusCode, $code)';
  }
}
