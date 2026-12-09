import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import 'feed_query.dart';
import 'models.dart';

// 찍먹 서버의 앱 API를 부른다 (JM-90, 기획서 19.2절, 13절 JSON API 표)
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
  // 글 올리기는 사진(몇 MB)을 보내고 서버가 줄여 저장하기까지 기다리므로 더 길게 둔다 (JM-130)
  // 2MB 사진을 약한 신호(초당 140kbit 정도)에서도 보낼 수 있는 길이. 지나면 보내던 것을 끊는다 (uploadPost)
  static const Duration uploadTimeout = Duration(seconds: 120);
  // 확정은 직접 적은 음식이 있으면 서버가 AI에게 사진과 그 이름을 보내 답을 기다린다 (JM-135, 웹에서 35초쯤 걸린 적이 있다)
  // 서버가 AI를 기다리는 끝(연결 5초, 답 30초)보다 넉넉하게 둔다
  static const Duration confirmTimeout = Duration(seconds: 60);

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

  // GET /api/posts/{id}/analysis (JM-130). 분석 상태 글자만 받는다 (PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED)
  // 웹 글 상세가 분석이 끝났는지 2초마다 묻는 것과 같은 API다. 200이 아니면 ApiException을 던진다 (분석 기록이 없는 글이면 404)
  Future<String> fetchAnalysisStatus(int id) async {
    final json = await _getJson(Uri.parse('$baseUrl/api/posts/$id/analysis'));
    return json['status'] as String;
  }

  // POST /api/posts (JM-130). 웹 글쓰기 폼과 같은 칸을 업로드 모양(multipart)으로 보낸다: 사진(image)과 글자 칸들
  // 201이면 새 글의 번호를 돌려준다. 아니면 ApiException을 던진다:
  // 칸 검사나 사진 검사에 걸리면 400과 칸마다의 문구(fieldErrors, 웹 폼이 칸 아래에 보여 주는 문구),
  // 사진이 10MB를 넘으면 413 FILE_TOO_LARGE, 너무 자주 올리면 429 (웹과 같은 횟수 제한, 문구는 message)
  // 답을 받지 못하면(끊긴 연결, 2분 넘김) UploadInterrupted를 던진다. 본문을 다 보냈는지(sentAll)를 담는다
  // 한글이 든 글자 칸은 http 패키지가 UTF-8이라고 적어 보낸다
  Future<int> uploadPost(PostUpload upload) async {
    // 1. 2분이 지나면 보내던 것을 끊는다 (abortTrigger). 끊으면 아직 연결에 넘기지 않은 바이트는 더 보내지 않는다 (JM-130 검토)
    //    다만 이미 넘긴 바이트는 휴대폰 운영체제가 끊은 뒤에도 마저 보낸다. 안드로이드 에뮬레이터는 1MB 사진을 처음에 다 받아 두었고,
    //    앱이 끊고 2분 26초 뒤에 서버에 다 닿아 글이 생겼다 (JM-130 draft2). 그래서 다 넘긴 뒤 끊기면 "올라갔는지 모른다"로 본다 (sentAll)
    final deadline = Completer<void>();
    final timer = Timer(uploadTimeout, deadline.complete);
    final request = _UploadRequest(
      Uri.parse('$baseUrl/api/posts'),
      abortTrigger: deadline.future,
    );
    request.headers['Accept'] = 'application/json';
    request.fields.addAll(upload.fields());
    final photo = upload.photo;
    if (photo != null) {
      // 파일 이름이 있어야 서버가 글자 칸이 아니라 파일로 받는다
      request.files.add(
        http.MultipartFile.fromBytes(
          'image',
          photo.bytes,
          filename: photo.fileName,
        ),
      );
    }
    // 2. 보내기 시작해서 답을 다 받을 때까지를 한 번에 잰다
    //    timeout은 끊기를 따르지 않는 연결(테스트의 가짜 서버)에서도 2분에 멈추게 한다
    final http.Response response;
    try {
      response = await _client
          .send(request)
          .then(http.Response.fromStream)
          .timeout(uploadTimeout);
    } catch (error) {
      throw UploadInterrupted(sentAll: request.sentAll, cause: error);
    } finally {
      timer.cancel();
    }
    if (response.statusCode != 201) {
      throw _error(response);
    }
    final json = jsonDecode(_text(response)) as Map<String, dynamic>;
    return (json['id'] as num).toInt();
  }

  // POST /api/posts/{id}/app-view (기획서 19.3절). 글 상세를 처음 열 때 한 번 부른다
  Future<void> sendAppView(int id) {
    return _sendView(Uri.parse('$baseUrl/api/posts/$id/app-view'));
  }

  // 앱 조회 기록 하나를 보낸다 (글과 공지가 같이 쓴다)
  // 운영자가 참고하는 기록이라, 실패해도 화면에는 알리지 않고 개발 로그에만 남긴다
  Future<void> _sendView(Uri uri) async {
    try {
      final response = await _client.post(uri).timeout(_timeout);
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

  // POST /api/posts/{id}/memo (JM-135, 웹의 메모 수정과 같은 규칙). 메모와 글을 올릴 때 넣은 비밀번호를 보낸다
  // 200이면 고친 뒤의 글(GET /api/posts/{id}와 같은 모양)을 돌려준다. 앞뒤 빈칸은 서버가 떼고, 빈 메모는 메모가 없어진다
  // 200이 아니면 ApiException을 던진다: 칸 검사에 걸리면 400과 칸마다의 문구(memo, password, 웹과 같은 문구),
  // 비밀번호가 틀리면 403 INVALID_PASSWORD, 회원의 글이면 403 NOT_POST_OWNER, 없거나 지운 글이면 404 POST_NOT_FOUND
  Future<PostDetail> updateMemo(int id, String memo, String password) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/memo'),
          headers: _jsonHeaders,
          body: jsonEncode({'memo': memo, 'password': password}),
        )
        .timeout(_timeout);
    return PostDetail.fromJson(_readJson(response));
  }

  // POST /api/posts/{id}/delete (JM-135, 웹의 글 삭제와 같다). 글을 올릴 때 넣은 비밀번호를 보내 지운다
  // 204가 아니면 ApiException을 던진다: 비밀번호가 틀리면 403 INVALID_PASSWORD(문구는 message, 웹과 같다),
  // 회원의 글이면 403 NOT_POST_OWNER, 없거나 이미 지운 글이면 404 POST_NOT_FOUND
  Future<void> deletePost(int id, String password) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/delete'),
          headers: _jsonHeaders,
          body: jsonEncode({'password': password}),
        )
        .timeout(_timeout);
    if (response.statusCode != 204) {
      throw _error(response);
    }
  }

  // POST /api/posts/{id}/confirm (JM-135, 웹의 확정하기와 같은 규칙). 비밀번호와, 음식마다 고른 것, 양, 직접 적은 이름을 보낸다
  // 200이면 확정한 뒤의 글을 돌려준다 (REAL 줄이 생기고, 확정은 한 번뿐이라 확정 칸의 재료는 빈 목록이다)
  // 200이 아니면 ApiException을 던진다. 문구(message)는 웹이 확정 칸에 보여 주는 문구와 같다:
  // 비밀번호가 틀리면 403 INVALID_PASSWORD, 값이 맞지 않으면 400 INVALID_CONFIRMATION, 이미 확정했으면 409 ALREADY_CONFIRMED,
  // 직접 적기를 이미 썼으면 409 TYPED_ALREADY_USED, 직접 적은 것이 음식이 아니면 400 TYPED_NOT_FOOD,
  // AI가 계산하지 못했으면 502 TYPED_AI_FAILED나 503 TYPED_AI_UNAVAILABLE, 없거나 지운 글이면 404 POST_NOT_FOUND
  Future<PostDetail> confirmAnalysis(
    int id,
    String password,
    List<ConfirmFood> foods,
  ) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/confirm'),
          headers: _jsonHeaders,
          body: jsonEncode({
            'password': password,
            'foods': [for (final food in foods) food.toJson()],
          }),
        )
        .timeout(confirmTimeout);
    return PostDetail.fromJson(_readJson(response));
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

  // GET /api/notices?page=N (JM-134). 웹 공지 목록과 같은 줄을 20줄씩, 새 공지부터 받는다
  Future<NoticePage> fetchNotices(int page) async {
    final uri = Uri.parse('$baseUrl/api/notices')
        .replace(queryParameters: {'page': '$page'});
    final json = await _getJson(uri);
    return NoticePage.fromJson(json);
  }

  // GET /api/notices/{id} (JM-134). 없는 공지나 지운 공지면 ApiException(404 NOTICE_NOT_FOUND)을 던진다
  // 앱이 열어도 웹의 조회수는 오르지 않는다 (기획서 19.3절). 앱에서 본 것은 sendNoticeAppView로 따로 센다
  Future<NoticeDetail> fetchNotice(int id) async {
    final json = await _getJson(Uri.parse('$baseUrl/api/notices/$id'));
    return NoticeDetail.fromJson(json);
  }

  // POST /api/notices/{id}/app-view (JM-134, 기획서 19.3절). 공지 상세를 처음 열 때 한 번 부른다 (글과 같다)
  Future<void> sendNoticeAppView(int id) {
    return _sendView(Uri.parse('$baseUrl/api/notices/$id/app-view'));
  }

  // GET /api/feedbacks?page=N (JM-134). 웹 피드백 목록과 같은 글을 20개씩, 새 글부터 받는다
  Future<FeedbackPage> fetchFeedbacks(int page) async {
    final uri = Uri.parse('$baseUrl/api/feedbacks')
        .replace(queryParameters: {'page': '$page'});
    final json = await _getJson(uri);
    return FeedbackPage.fromJson(json);
  }

  // GET /api/feedbacks/{id} (JM-134). 없는 피드백이나 지운 피드백이면 ApiException(404 FEEDBACK_NOT_FOUND)을 던진다
  Future<FeedbackDetail> fetchFeedback(int id) async {
    final json = await _getJson(Uri.parse('$baseUrl/api/feedbacks/$id'));
    return FeedbackDetail.fromJson(json);
  }

  // POST /api/feedbacks (JM-134). 웹의 피드백 남기기 폼과 같은 네 칸을 보낸다. 201이면 남긴 피드백의 번호를 돌려준다
  // 201이 아니면 ApiException을 던진다: 칸 검사에 걸리면 400과 칸마다의 문구(fieldErrors, 웹 폼이 칸 아래에 보여 주는 문구)
  Future<int> writeFeedback(FeedbackInput input) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/feedbacks'),
          headers: _jsonHeaders,
          body: jsonEncode(input.toJson()),
        )
        .timeout(_timeout);
    if (response.statusCode != 201) {
      throw _error(response);
    }
    final json = jsonDecode(_text(response)) as Map<String, dynamic>;
    return (json['id'] as num).toInt();
  }

  // POST /api/feedbacks/{id}/delete (JM-134). 남길 때의 비밀번호를 보내 지운다
  // 204가 아니면 ApiException을 던진다: 비밀번호가 틀리면 403 INVALID_PASSWORD(문구는 message, 웹과 같다),
  // 없거나 이미 지운 피드백이면 404 FEEDBACK_NOT_FOUND
  Future<void> deleteFeedback(int id, String password) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/feedbacks/$id/delete'),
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

// 글 올리기의 답을 받지 못했을 때 던진다 (JM-130): 연결이 안 됨, 보내다 끊김, 2분 넘김
// sentAll: 본문(글자 칸과 사진)을 연결에 다 넘겼는지
// - false: 서버는 본문을 끝까지 받아야 글을 만든다 (서버 앞단 nginx가 본문을 다 받은 뒤에 넘기고, Tomcat도 다 읽은 뒤에 Controller를 부른다).
//   그래서 글은 올라가지 않았다. 인터넷이 꺼져 연결부터 안 된 경우도 여기다 (0바이트)
// - true: 서버가 다 받아 글을 만들었는데 답만 오지 않았을 수 있다. 운영체제가 아직 보내는 중이라 조금 뒤에 글이 생길 수도 있다
class UploadInterrupted implements Exception {
  UploadInterrupted({required this.sentAll, required this.cause});

  final bool sentAll;
  // 끊긴 이유 (연결 오류, 시간 넘김 등). 개발 로그에서 보려고 담아 둔다
  final Object cause;

  @override
  String toString() {
    return 'UploadInterrupted(sentAll: $sentAll, cause: $cause)';
  }
}

// 글 올리기 요청 (JM-130): 업로드 모양(multipart) 요청에 두 가지를 더한다
// 1. abortTrigger(http 패키지의 Abortable): 이 Future가 끝나면 연결이 보내던 것을 끊는다
// 2. sentBytes: 연결이 받아 간 본문의 바이트 수. 끊겼을 때 다 보냈는지(UploadInterrupted.sentAll) 가른다
//    연결은 운영체제가 보내려고 쌓아 두는 칸(버퍼)에 들어가는 만큼만 받아 간다 (사진을 다 넘기기 전에는 본문 끝의 경계 표시를 받아 가지 않는다).
//    그래서 다 받아 가지 않았으면 서버에도 본문 끝이 닿지 않았다. 그 칸이 크면 사진이 처음에 통째로 넘어간다 (에뮬레이터에서 1MB)
// with Abortable: 다른 클래스(MultipartRequest)를 이으면서 Abortable의 틀도 함께 갖춘다 (http 패키지의 AbortableMultipartRequest와 같은 모양)
class _UploadRequest extends http.MultipartRequest with http.Abortable {
  _UploadRequest(Uri url, {required this.abortTrigger}) : super('POST', url);

  @override
  final Future<void>? abortTrigger;

  int sentBytes = 0;

  // 본문을 다 넘겼는지. 본문 길이(contentLength)는 칸과 사진의 길이로 정해진다
  bool get sentAll => sentBytes >= contentLength;

  // 연결이 본문을 받아 갈 때마다 그 길이를 더한다
  // finalize: 보내기 직전에 http 패키지가 한 번 불러 본문(바이트의 흐름)을 받아 가는 메서드
  @override
  http.ByteStream finalize() {
    final body = super.finalize();
    return http.ByteStream(
      body.map((chunk) {
        sentBytes += chunk.length;
        return chunk;
      }),
    );
  }
}
