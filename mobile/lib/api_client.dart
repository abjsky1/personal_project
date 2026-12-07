import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import 'feed_query.dart';
import 'models.dart';

// 찍먹 서버의 앱 API 셋을 부른다 (JM-90, 기획서 19.2절, 13절 JSON API 표)
// 앱 이름표(User-Agent)는 여기서 붙이지 않는다. 앱이 만드는 모든 연결에 main이 한 번에 붙인다 (AppHttpOverrides)
class ApiClient {
  // client: 테스트에서 가짜 서버(MockClient)를 넣을 수 있게 받는다. 앱에서는 넘기지 않아 진짜 연결을 쓴다
  ApiClient({required this.baseUrl, http.Client? client})
    : _client = client ?? http.Client();

  // 부를 서버 주소 (끝에 /가 없다. 예: https://jjikmuk.com)
  final String baseUrl;
  final http.Client _client;

  // 서버가 이 시간 안에 답하지 않으면 실패로 본다
  static const Duration _timeout = Duration(seconds: 15);

  // 서버가 준 경로(/images/파일이름) 앞에 부른 서버 주소를 붙인다 (기획서 19.2절)
  String imageUrl(String path) {
    return '$baseUrl$path';
  }

  // GET /api/posts?page=N. 조건(query)을 주면 검색어와 필터도 함께 보낸다 (JM-123)
  Future<FeedPage> fetchFeed(
    int page, {
    FeedQuery query = FeedQuery.none,
  }) async {
    // Uri.replace : 주소 뒤에 ?page=1&q=... 를 붙인다. 한글과 빈칸은 주소에 쓸 수 있는 글자로 바꿔 준다
    final uri = Uri.parse('$baseUrl/api/posts')
        .replace(queryParameters: query.toParameters(page));
    final json = await _getJson(uri);
    return FeedPage.fromJson(json);
  }

  // GET /api/tags. 필터 판을 처음 열 때 한 번 부른다 (JM-123)
  Future<TagCatalog> fetchTags() async {
    final json = await _getJson(Uri.parse('$baseUrl/api/tags'));
    return TagCatalog.fromJson(json);
  }

  // GET /api/posts/{id}. 없는 글이나 지운 글이면 ApiException(404)을 던진다
  Future<PostDetail> fetchPost(int id) async {
    final json = await _getJson(Uri.parse('$baseUrl/api/posts/$id'));
    return PostDetail.fromJson(json);
  }

  // GET /api/posts/{id}/comments?cursor=N (JM-128). 웹 글 상세의 댓글과 같은 댓글을 20개씩, 오래된 순으로 받는다
  // cursor가 없으면 처음부터, 있으면 그 번호 다음 댓글부터 (앞 쪽의 nextCursor를 그대로 보낸다)
  // 200이 아니면 ApiException을 던진다 (없는 글이나 지운 글이면 404)
  Future<CommentPage> fetchComments(int id, {int? cursor}) async {
    final uri = Uri.parse(
      '$baseUrl/api/posts/$id/comments',
    ).replace(queryParameters: cursor == null ? null : {'cursor': '$cursor'});
    final json = await _getJson(uri);
    return CommentPage.fromJson(json);
  }

  // POST /api/posts/{id}/app-view (기획서 19.3절). 글 상세를 처음 열 때 한 번 부른다
  // 운영자가 참고하는 기록이라, 실패해도 화면에는 알리지 않고 개발 로그에만 남긴다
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

  // POST /api/posts/{id}/like (JM-59, 웹과 같은 API). 좋아요를 1 올리고, 서버가 센 수를 돌려준다 (JM-127)
  // 200이 아니면 ApiException을 던진다: 한 글에 짧은 시간 동안 너무 많이 눌렸으면 429, 없는 글이나 지운 글이면 404
  Future<int> like(int id) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/like'),
          headers: {'Accept': 'application/json'},
        )
        .timeout(_timeout);
    final json = _readJson(response);
    return (json['likeCount'] as num).toInt();
  }

  // GET으로 받아 JSON을 읽는다. 200이 아니면 ApiException을 던진다
  Future<Map<String, dynamic>> _getJson(Uri uri) async {
    final response = await _client
        .get(uri, headers: {'Accept': 'application/json'})
        .timeout(_timeout);
    return _readJson(response);
  }

  // 서버의 답을 JSON으로 읽는다. 200이 아니면 ApiException을 던진다
  Map<String, dynamic> _readJson(http.Response response) {
    // 1. 응답 바이트를 UTF-8로 읽는다 (기획서 19.2절)
    //    서버는 Content-Type에 charset을 붙이지 않는다. http 패키지(1.6)는 그런 application/json을 UTF-8로 읽지만,
    //    Content-Type이 다르거나 없으면 latin1로 읽어 한글이 깨진다. 머리글에 기대지 않게 바이트를 직접 읽는다
    //    allowMalformed: UTF-8이 아닌 바이트(예: 다른 서버의 오류 화면)가 와도 멈추지 않고 읽는다
    final text = utf8.decode(response.bodyBytes, allowMalformed: true);
    // 2. 200이 아니면 서버가 보낸 오류 이름(예: POST_NOT_FOUND)을 담아 던진다
    if (response.statusCode != 200) {
      throw ApiException(response.statusCode, _errorCode(text));
    }
    return jsonDecode(text) as Map<String, dynamic>;
  }

  // 서버의 JSON 오류 {"code": "...", "message": "...", "traceId": "..."}에서 code를 꺼낸다. JSON이 아니면 null
  String? _errorCode(String text) {
    try {
      final json = jsonDecode(text);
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

// 서버가 200이 아닌 답을 줬을 때 던진다
class ApiException implements Exception {
  ApiException(this.statusCode, this.code);

  // HTTP 상태 (예: 404)
  final int statusCode;
  // 서버의 오류 이름 (예: POST_NOT_FOUND). 오류 JSON이 없으면 null
  final String? code;

  // 없는 글이나 지운 글인지
  bool get notFound => statusCode == 404;

  // 짧은 시간에 너무 많이 불렀는지 (좋아요가 한 글에 몰렸을 때 TOO_MANY_LIKES, JM-127)
  bool get tooMany => statusCode == 429;

  @override
  String toString() {
    return 'ApiException($statusCode, $code)';
  }
}
