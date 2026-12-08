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

  // POST /api/posts/{id}/comments (JM-129). 웹 댓글 폼과 같은 세 칸을 보낸다
  // 201이 아니면 ApiException을 던진다: 칸 검사에 걸리면 400과 칸마다의 문구(fieldErrors, 웹 폼이 칸 아래에 보여 주는 문구),
  // 없는 글이나 지운 글이면 404 POST_NOT_FOUND
  // 서버는 201과 함께 단 댓글을 주지만 읽지 않는다. 글 상세가 목록을 다시 받아 보이므로, 읽다 틀려 남은 댓글을 실패로 알리는 일이 없게 한다
  Future<void> writeComment(int postId, CommentInput input) async {
    await _postCreated(
      Uri.parse('$baseUrl/api/posts/$postId/comments'),
      input.toJson(),
    );
  }

  // POST /api/posts/{id}/comments/{commentId}/replies (JM-129). commentId: 답글이 달릴 댓글
  // 보내는 값, 오류, 응답을 읽지 않는 것은 댓글 달기와 같고, 그 댓글이 지워졌으면 404 COMMENT_NOT_FOUND
  Future<void> writeReply(int postId, int commentId, CommentInput input) async {
    await _postCreated(
      Uri.parse('$baseUrl/api/posts/$postId/comments/$commentId/replies'),
      input.toJson(),
    );
  }

  // POST /api/posts/{id}/comments/{commentId}/delete (JM-129). 단 때의 비밀번호를 보내 댓글이나 답글을 지운다
  // 204가 아니면 ApiException을 던진다: 비밀번호가 틀리면 403 INVALID_PASSWORD(문구는 message, 웹과 같다),
  // 없거나 이미 지운 댓글이면 404 COMMENT_NOT_FOUND
  Future<void> deleteComment(int postId, int commentId, String password) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$postId/comments/$commentId/delete'),
          headers: _jsonHeaders,
          body: jsonEncode({'password': password}),
        )
        .timeout(_timeout);
    if (response.statusCode != 204) {
      throw _error(response);
    }
  }

  // 쓰기 요청의 머리글: JSON을 보내고 JSON으로 받는다
  static const Map<String, String> _jsonHeaders = {
    'Accept': 'application/json',
    'Content-Type': 'application/json',
  };

  // GET으로 받아 JSON을 읽는다. 200이 아니면 ApiException을 던진다
  Future<Map<String, dynamic>> _getJson(Uri uri) async {
    final response = await _client
        .get(uri, headers: {'Accept': 'application/json'})
        .timeout(_timeout);
    return _readJson(response);
  }

  // JSON을 보내고 201(새로 만듦)인지만 본다. 201이 아니면 ApiException을 던진다
  Future<void> _postCreated(Uri uri, Map<String, String> body) async {
    final response = await _client
        .post(uri, headers: _jsonHeaders, body: jsonEncode(body))
        .timeout(_timeout);
    if (response.statusCode != 201) {
      throw _error(response);
    }
  }

  // 서버의 답을 JSON으로 읽는다. 200이 아니면 ApiException을 던진다
  Map<String, dynamic> _readJson(http.Response response) {
    if (response.statusCode != 200) {
      throw _error(response);
    }
    return jsonDecode(_text(response)) as Map<String, dynamic>;
  }

  // 응답 바이트를 UTF-8로 읽는다 (기획서 19.2절)
  // 서버는 Content-Type에 charset을 붙이지 않는다. http 패키지(1.6)는 그런 application/json을 UTF-8로 읽지만,
  // Content-Type이 다르거나 없으면 latin1로 읽어 한글이 깨진다. 머리글에 기대지 않게 바이트를 직접 읽는다
  // allowMalformed: UTF-8이 아닌 바이트(예: 다른 서버의 오류 화면)가 와도 멈추지 않고 읽는다
  String _text(http.Response response) {
    return utf8.decode(response.bodyBytes, allowMalformed: true);
  }

  // 기다린 답이 아닐 때 던질 오류. 서버의 JSON 오류에서 이름(code), 문구(message), 칸마다의 문구(fieldErrors)를 꺼낸다
  // 서버의 오류 모양: {"code": "...", "message": "...", "traceId": "..."}
  // 칸 검사에 걸린 쓰기(JM-129)는 "fieldErrors": [{"field": "nickname", "message": "..."}]가 더 붙는다
  // JSON이 아니면(예: 옛 서버의 오류 화면) 상태만 담는다
  ApiException _error(http.Response response) {
    Object? json;
    try {
      json = jsonDecode(_text(response));
    } catch (error) {
      json = null;
    }
    if (json is! Map<String, dynamic>) {
      return ApiException(response.statusCode, null);
    }
    final code = json['code'];
    final message = json['message'];
    return ApiException(
      response.statusCode,
      code is String ? code : null,
      message: message is String ? message : null,
      fieldErrors: _fieldErrors(json['fieldErrors']),
    );
  }

  // [{"field": "nickname", "message": "..."}, ...]를 "칸 이름 → 문구들"로 묶는다 (한 칸에 문구가 둘일 수 있다)
  // 모양이 다른 것은 건너뛴다
  Map<String, List<String>> _fieldErrors(Object? list) {
    final grouped = <String, List<String>>{};
    if (list is! List) {
      return grouped;
    }
    for (final item in list) {
      if (item is Map && item['field'] is String && item['message'] is String) {
        grouped.putIfAbsent(item['field'] as String, () => []);
        grouped[item['field'] as String]!.add(item['message'] as String);
      }
    }
    return grouped;
  }
}

// 서버가 기다린 답(200, 201, 204)이 아닌 답을 줬을 때 던진다
class ApiException implements Exception {
  ApiException(
    this.statusCode,
    this.code, {
    this.message,
    this.fieldErrors = const {},
  });

  // HTTP 상태 (예: 404)
  final int statusCode;
  // 서버의 오류 이름 (예: POST_NOT_FOUND). 오류 JSON이 없으면 null
  final String? code;
  // 서버의 오류 문구 (예: "비밀번호가 맞지 않습니다."). 웹이 보여 주는 문구와 같다. 오류 JSON이 없으면 null (JM-129)
  final String? message;
  // 칸 검사에 걸린 쓰기의 칸마다의 문구 ("nickname" → ["닉네임을 입력해 주세요."]). 없으면 빈 Map (JM-129)
  final Map<String, List<String>> fieldErrors;

  // 없거나 지운 것인지 (글 화면에서는 글, 댓글 쓰기에서는 글이나 댓글. 어느 것인지는 code가 가른다)
  bool get notFound => statusCode == 404;

  // 짧은 시간에 너무 많이 불렀는지 (좋아요가 한 글에 몰렸을 때 TOO_MANY_LIKES, JM-127)
  bool get tooMany => statusCode == 429;

  @override
  String toString() {
    return 'ApiException($statusCode, $code)';
  }
}
