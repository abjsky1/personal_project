import 'dart:async';
import 'dart:convert';

import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

// 진짜 서버 대신 답하는 가짜 서버와, 서버의 답과 같은 모양의 JSON (JM-90)
// 모양은 2026-12-03에 실제 서버에서 받은 피드 1쪽과 글 203의 JSON을 따랐다. 닉네임, 메모, 사진 이름은 지어낸 값이다

// "GET /api/posts?page=1" 같은 열쇠로 답을 정해 두고, 받은 요청을 순서대로 적어 둔다
class FakeServer {
  // 열쇠마다의 답 (정하지 않은 주소는 404)
  final Map<String, http.Response> answers = {};
  // 받은 요청의 열쇠 (받은 순서)
  final List<String> received = [];
  // 받은 요청의 본문 (received와 같은 순서, 본문이 없으면 빈 글자). 댓글 쓰기가 보낸 JSON을 본다 (JM-129)
  // 사진을 올리는 요청(JM-130)은 본문에 사진 바이트가 들어 있어 UTF-8이 아닌 바이트는 바꿔 적는다 (글자 칸은 그대로 읽힌다)
  final List<String> bodies = [];
  // 받은 요청 그대로 (received와 같은 순서). 사진 올리기의 업로드 본문을 칸마다 나눠 본다 (JM-130, multipartParts)
  final List<http.Request> requests = [];
  // 붙잡아 둔 답 (테스트가 Completer로 원하는 때에 돌려준다). 한 번 쓰면 지워서, 같은 열쇠의 다음 요청은 answers로 답한다
  final Map<String, Future<http.Response>> held = {};
  // 다음 요청은 본문을 이만큼(바이트) 받은 뒤에 연결이 끊긴다 (JM-130 검토). 0이면 연결부터 안 된다 (인터넷이 꺼짐)
  // 서버에 닿지 않은 요청이라 received에는 적지 않는다. 한 번 쓰면 지운다
  int? cutAfterBytes;
  // cutAfterBytes와 함께 true면, 끊기는 대신 그 자리에서 멈춘다 (아주 느린 연결). 앱이 정한 시간에 끊으면(abortTrigger) 그때 끝난다
  bool stallInsteadOfCut = false;
  // 앱이 보내다 끊은(abortTrigger) 요청의 열쇠
  final List<String> aborted = [];

  void answerJson(String key, Object json, {int status = 200}) {
    answers[key] = jsonResponse(json, status: status);
  }

  // ApiClient에 넣을 http 연결. 요청을 적고, 정해 둔 답을 돌려준다
  // 열쇠의 주소 뒤 값은 사람이 읽는 글자로 바꿔 적는다: GET /api/posts?page=1&q=치킨&tag=KOREAN
  http.Client client() {
    return _FakeConnection(this, _server());
  }

  // 요청 줄의 열쇠 (예: POST /api/posts)
  static String keyOf(http.BaseRequest request) {
    final query = request.url.hasQuery
        ? '?${Uri.decodeQueryComponent(request.url.query)}'
        : '';
    return '${request.method} ${request.url.path}$query';
  }

  // 서버에 닿은 요청에 답한다 (본문을 다 받은 뒤)
  MockClient _server() {
    return MockClient((request) async {
      final key = keyOf(request);
      received.add(key);
      bodies.add(utf8.decode(request.bodyBytes, allowMalformed: true));
      requests.add(request);
      final waiting = held.remove(key);
      if (waiting != null) {
        return waiting;
      }
      return answers[key] ?? http.Response('', 404);
    });
  }
}

// 앱과 가짜 서버 사이의 연결 (JM-130 검토). 보통은 그대로 서버에 넘기고,
// cutAfterBytes가 있으면 본문을 그만큼만 받아 간 뒤 끊기거나(ClientException) 멈춘다 (진짜 연결처럼 앱의 abortTrigger로 끝난다)
class _FakeConnection extends http.BaseClient {
  _FakeConnection(this._fake, this._server);

  final FakeServer _fake;
  final MockClient _server;

  @override
  Future<http.StreamedResponse> send(http.BaseRequest request) async {
    final cut = _fake.cutAfterBytes;
    if (cut == null) {
      return _server.send(request);
    }
    _fake.cutAfterBytes = null;
    // 1. 본문을 cut 바이트까지 받아 간다 (진짜 연결도 보내기 직전에 finalize로 본문을 받는다)
    //    받던 흐름은 취소하지 않고 멈춰 둔다. 취소하면 본문을 만드는 쪽이 정리를 마치기를 기다리는데,
    //    테스트의 가짜 시간에서는 그 기다림이 끝나지 않는다 (await for의 break가 그렇다)
    final body = request.finalize();
    if (cut > 0) {
      final enough = Completer<void>();
      var got = 0;
      late final StreamSubscription<List<int>> reading;
      reading = body.listen(
        (chunk) {
          got += chunk.length;
          if (got >= cut && !enough.isCompleted) {
            reading.pause();
            enough.complete();
          }
        },
        onDone: () {
          if (!enough.isCompleted) {
            enough.complete();
          }
        },
      );
      await enough.future;
    }
    // 2. 멈춘다: 앱이 끊으면 진짜 연결(IOClient)처럼 RequestAbortedException으로 끝난다
    if (_fake.stallInsteadOfCut) {
      _fake.stallInsteadOfCut = false;
      if (request case http.Abortable(:final abortTrigger?)) {
        await abortTrigger;
        _fake.aborted.add(FakeServer.keyOf(request));
        throw http.RequestAbortedException(request.url);
      }
      return Completer<http.StreamedResponse>().future;
    }
    // 3. 끊긴다
    throw http.ClientException(
      cut == 0 ? 'Failed host lookup' : 'Connection reset by peer',
      request.url,
    );
  }
}

// 그 열쇠로 마지막에 받은 요청의 본문을 JSON으로 읽는다 (받지 않았으면 null)
Object? lastJsonBody(FakeServer server, String key) {
  final index = server.received.lastIndexOf(key);
  if (index < 0) {
    return null;
  }
  return jsonDecode(server.bodies[index]);
}

// 업로드 본문(multipart)의 칸 하나: 칸의 머리글과 내용 바이트 (JM-130)
class SentPart {
  SentPart(this.headers, this.bytes);

  // 예: content-disposition: form-data; name="nickname" 과 content-type 줄
  final String headers;
  final List<int> bytes;

  // 내용을 UTF-8 글자로
  String get text => utf8.decode(bytes);
}

// 업로드 본문을 칸 이름마다 나눈다 (JM-130). 같은 이름의 칸이 여럿이면 마지막 것 (여러 장의 사진은 multipartPartList)
Map<String, SentPart> multipartParts(http.Request request) {
  return {for (final (name, part) in multipartPartList(request)) name: part};
}

// 업로드 본문의 칸들을 보낸 차례대로 (JM-152: 사진 여러 장은 같은 이름 image로 한 장씩 간다)
// 머리글의 boundary로 자르고, 바이트는 latin1로 하나씩 그대로 옮긴다
List<(String, SentPart)> multipartPartList(http.Request request) {
  final boundary = request.headers['content-type']!.split('boundary=').last;
  final body = latin1.decode(request.bodyBytes);
  final parts = <(String, SentPart)>[];
  for (final chunk in body.split('--$boundary')) {
    // 맨 앞의 빈 조각과 맨 끝 표시(--)는 칸이 아니다
    if (chunk.isEmpty || chunk.startsWith('--')) {
      continue;
    }
    // 조각: \r\n머리글\r\n\r\n내용\r\n
    final headerEnd = chunk.indexOf('\r\n\r\n');
    final headers = chunk.substring(2, headerEnd);
    final content = chunk.substring(headerEnd + 4, chunk.length - 2);
    final name = RegExp(r'name="([^"]*)"').firstMatch(headers)!.group(1)!;
    parts.add((name, SentPart(headers, latin1.encode(content))));
  }
  return parts;
}

// 서버처럼 Content-Type에 charset 없이 UTF-8 바이트로 보낸다 (기획서 19.2절)
http.Response jsonResponse(Object json, {int status = 200}) {
  return http.Response.bytes(
    utf8.encode(jsonEncode(json)),
    status,
    headers: {'content-type': 'application/json'},
  );
}

// 글 하나. 바꾸고 싶은 값만 이름을 붙여 넘긴다
// 좋아요, 댓글, 조회수(likeCount, commentCount, viewCount)는 JM-124에서 더한 칸이다
// 끼니와 나만 보기(mealLabel, privatePost)는 JM-140에서 더한 칸이다. 비회원의 글은 끼니가 없다 (null)
// 사진 수(photoCount)는 JM-152에서 더한 칸이다. 2 이상이면 카드에 여러 장 그림이 얹힌다
Map<String, dynamic> feedPostJson(
  int id, {
  String status = 'DONE',
  double? kcal = 650.0,
  bool photoHeld = false,
  int likes = 0,
  int comments = 0,
  int views = 0,
  String createdAt = '2026-11-28T08:24:58Z',
  String? meal,
  bool privatePost = false,
  int photoCount = 1,
}) {
  return {
    'id': id,
    'nickname': '찍먹러$id',
    'thumbnailPath': photoHeld ? null : '/images/thumb-$id.jpg',
    'photoHeld': photoHeld,
    'analysisStatus': status,
    'totalKcal': kcal,
    'likeCount': likes,
    'commentCount': comments,
    'viewCount': views,
    'createdAt': createdAt,
    'mealLabel': meal,
    'privatePost': privatePost,
    'photoCount': photoCount,
  };
}

// total: 조건에 맞는 글의 수 (넘기지 않으면 이 쪽의 글 수)
Map<String, dynamic> feedPageJson(
  List<Map<String, dynamic>> posts, {
  int page = 1,
  int totalPages = 1,
  int? total,
}) {
  return {
    'posts': posts,
    'page': page,
    'totalPages': totalPages,
    'total': total ?? posts.length,
  };
}

// "내가 보고 확정"으로 올려 확정까지 한 글 (실제 글 203과 같은 값에, 뺀 음식 하나를 더했다)
// 음식: 생굴을 데친굴로 바꿈(CHANGED), 초고추장은 그대로(SAME), 레몬은 이 음식 아님(REMOVED)
// 좋아요 수(likeCount)는 JM-127에서 더한 칸이다. 조회수(11)와 다르게 두어 두 칸이 바뀌면 테스트가 틀린다
Map<String, dynamic> confirmedPostJson() {
  // JSON 글자로 바꿨다가 다시 읽어, 안쪽 Map까지 모두 Map<String, dynamic>으로 만든다 (테스트가 칸에 null을 넣을 수 있게)
  return _likeServer({
    'id': 203,
    'nickname': '굴 좋아',
    'memo': '저녁에 굴찜',
    'imagePath': '/images/big-203.jpg',
    'photoHeld': false,
    'createdAt': '2026-11-27T10:34:09Z',
    'viewCount': 11,
    'likeCount': 4,
    'analysis': {
      'status': 'DONE',
      'confirmMode': 'USER',
      'aiTotals': {
        'kcal': 212.4,
        'carbsG': 29.1,
        'proteinG': 17.2,
        'fatG': 3.0,
      },
      'confirmedTotals': {
        'kcal': 225.0,
        'carbsG': 28.2,
        'proteinG': 19.5,
        'fatG': 3.9,
      },
      'foods': [
        {
          'ai': _food('생굴', 180.0, 122.4),
          'confirmed': _food('데친굴', 180.0, 135.0),
          'change': 'CHANGED',
        },
        {
          'ai': _food('초고추장', 50.0, 90.0),
          'confirmed': _food('초고추장', 50.0, 90.0),
          'change': 'SAME',
        },
        {'ai': _food('레몬', 20.0, 6.0), 'confirmed': null, 'change': 'REMOVED'},
      ],
      'confidenceLabel': '높음',
      'comment': '접시에 담긴 생굴과 초고추장으로 추정했습니다.',
    },
  });
}

// "내가 보고 확정"으로 올려 아직 확정하지 않은 비회원의 글 (JM-135). 음식 둘에 후보 셋씩, 확정 칸의 재료가 있다
// 값은 서버 테스트(PostEditApiTest)의 찌개와 밥과 같다: AI의 첫 답은 김치찌개 400g 220kcal + 공기밥 210g 310.8kcal
// 닉네임과 메모는 지어낸 값이다
Map<String, dynamic> unconfirmedPostJson() {
  return _likeServer({
    'id': 203,
    'nickname': '찌개러',
    'memo': '점심 찌개',
    'imagePath': '/images/big-203.jpg',
    'photoHeld': false,
    'createdAt': '2026-12-09T03:10:00Z',
    'viewCount': 5,
    'likeCount': 1,
    'passwordPost': true,
    'analysis': {
      'status': 'DONE',
      'confirmMode': 'USER',
      'aiTotals': {
        'kcal': 530.8,
        'carbsG': 80.0,
        'proteinG': 23.7,
        'fatG': 10.6,
      },
      'confirmedTotals': null,
      'foods': [
        {
          'ai': _food('김치찌개', 400.0, 220.0),
          'confirmed': null,
          'change': 'NONE',
        },
        {'ai': _food('공기밥', 210.0, 310.8), 'confirmed': null, 'change': 'NONE'},
      ],
      'confidenceLabel': '보통',
      'comment': '1인분 기준으로 추정했습니다.',
      'confirmRows': [
        {
          'index': 0,
          'amountG': 400.0,
          'options': [
            {'value': '0', 'name': '김치찌개', 'kcalPer100g': 55.0},
            {'value': '1', 'name': '부대찌개', 'kcalPer100g': 85.0},
            {'value': '2', 'name': '순두부찌개', 'kcalPer100g': 48.0},
          ],
        },
        {
          'index': 1,
          'amountG': 210.0,
          'options': [
            {'value': '0', 'name': '공기밥', 'kcalPer100g': 148.0},
            {'value': '1', 'name': '잡곡밥', 'kcalPer100g': 150.0},
            {'value': '2', 'name': '볶음밥', 'kcalPer100g': 185.0},
          ],
        },
      ],
      'typedAllowed': true,
    },
  });
}

// 위의 글을 부대찌개 300g, 공기밥 105g으로 확정한 뒤의 답 (서버가 확정한 뒤에 주는 글. 255 + 155.4 = 410.4kcal)
// 확정은 한 번뿐이라 확정 칸의 재료는 빈 목록이다
Map<String, dynamic> confirmedAfterEditJson() {
  final json = unconfirmedPostJson();
  final analysis = json['analysis'] as Map<String, dynamic>;
  analysis['confirmedTotals'] = {
    'kcal': 410.4,
    'carbsG': 52.0,
    'proteinG': 18.0,
    'fatG': 15.5,
  };
  analysis['foods'] = _likeServer({
    'foods': [
      {
        'ai': _food('김치찌개', 400.0, 220.0),
        'confirmed': _food('부대찌개', 300.0, 255.0),
        'change': 'CHANGED',
      },
      {
        'ai': _food('공기밥', 210.0, 310.8),
        'confirmed': _food('공기밥', 105.0, 155.4),
        'change': 'CHANGED',
      },
    ],
  })['foods'];
  analysis['confirmRows'] = <Object>[];
  return json;
}

// 서버의 답을 앱이 읽을 때와 같은 타입으로 만든다 (jsonDecode는 Map<String, dynamic>을 만든다)
Map<String, dynamic> _likeServer(Map<String, dynamic> json) {
  return jsonDecode(jsonEncode(json)) as Map<String, dynamic>;
}

// 탄단지는 테스트에 쓰지 않아 정해 둔 값
Map<String, dynamic> _food(String name, double amountG, double kcal) {
  return {
    'name': name,
    'amountG': amountG,
    'kcal': kcal,
    'carbsG': 8.1,
    'proteinG': 15.7,
    'fatG': 2.7,
  };
}

// 댓글 하나 (JM-128, 서버의 AppComment와 같은 모양). 바꾸고 싶은 값만 이름을 붙여 넘긴다
// deletedMessage를 주면 지운 댓글이다: 닉네임, 내용, 시각은 null이고 안내 글만 있다 (서버와 같다)
// member: 회원이 단 댓글 (JM-142, passwordComment가 false). mine: 로그인 값을 실어 받은 회원 자신의 댓글
// 지운 댓글은 둘 다 false다 (서버와 같다)
Map<String, dynamic> commentJson(
  int id, {
  String? nickname,
  String content = '맛있어 보여요',
  String createdAt = '2026-11-28T09:05:00Z',
  String? deletedMessage,
  List<Map<String, dynamic>> replies = const [],
  bool member = false,
  bool mine = false,
}) {
  // 비회원의 댓글은 내 댓글일 수 없다 (서버는 회원 번호로 가른다). 서버가 줄 수 없는 답을 지어내지 않게 (PR 전 검토)
  assert(!mine || member, '비회원의 댓글은 mine일 수 없다');
  final deleted = deletedMessage != null;
  return {
    'id': id,
    'nickname': deleted ? null : nickname ?? '댓글러$id',
    'content': deleted ? null : content,
    'createdAt': deleted ? null : createdAt,
    'deletedMessage': deletedMessage,
    'replies': replies,
    'passwordComment': !deleted && !member,
    'mine': !deleted && mine,
  };
}

// 댓글 한 쪽 (JM-128, 서버의 AppCommentPage와 같은 모양)
// totalCount를 넘기지 않으면 이 쪽의 살아 있는 댓글과 답글의 수 (서버처럼 지운 댓글은 세지 않는다)
Map<String, dynamic> commentPageJson(
  List<Map<String, dynamic>> comments, {
  int? nextCursor,
  int? totalCount,
}) {
  var alive = 0;
  for (final comment in comments) {
    if (comment['deletedMessage'] == null) {
      alive++;
    }
    alive += (comment['replies'] as List).length;
  }
  return {
    'comments': comments,
    'nextCursor': nextCursor,
    'totalCount': totalCount ?? alive,
  };
}

// 서버의 GET /api/tags와 같은 모양 (묶음 셋만 줄여 둔다)
Map<String, dynamic> tagsJson() {
  return {
    'groups': [
      {
        'label': '종류',
        'tags': [
          {'value': 'MEAL', 'label': '식사'},
          {'value': 'SNACK', 'label': '간식'},
          {'value': 'DRINK', 'label': '음료'},
        ],
      },
      {
        'label': '나라',
        'tags': [
          {'value': 'KOREAN', 'label': '한식'},
          {'value': 'CHINESE', 'label': '중식'},
        ],
      },
      {
        'label': '맵기',
        'tags': [
          {'value': 'SPICY', 'label': '매움'},
          {'value': 'NOT_SPICY', 'label': '안 매움'},
        ],
      },
    ],
    'kcalStep': 200,
    'kcalTop': 3000,
  };
}

// 공지 목록의 한 줄 (JM-134, 서버의 AppNoticeSummary와 같은 모양). 지운 공지의 자리(deleted)는 번호만 있다
Map<String, dynamic> noticeRowJson(
  int id, {
  String? title,
  int views = 0,
  String date = '2026-12-09',
  bool deleted = false,
}) {
  if (deleted) {
    return {
      'id': id,
      'category': null,
      'title': null,
      'date': null,
      'views': 0,
      'deleted': true,
    };
  }
  return {
    'id': id,
    'category': '안내',
    'title': title ?? '공지 $id',
    'date': date,
    'views': views,
    'deleted': false,
  };
}

// 공지 목록 한 쪽 (서버의 AppNoticePage)
Map<String, dynamic> noticePageJson(
  List<Map<String, dynamic>> notices, {
  int page = 1,
  int totalPages = 1,
}) {
  return {'notices': notices, 'page': page, 'totalPages': totalPages};
}

// 공지 하나 (서버의 AppNoticeDetail): 문단, 점 목록 하나, 문단 (문단은 items가 빈 목록, 점 목록은 text가 빈 글자)
Map<String, dynamic> noticeJson(int id) {
  return {
    'id': id,
    'category': '안내',
    'title': '앱 시험 안내',
    'date': '2026-12-09',
    'views': 1234,
    'blocks': [
      {'text': '찍먹 앱을 시험하고 있어요.', 'items': <String>[]},
      {
        'text': '',
        'items': ['피드를 볼 수 있어요.', '공지와 피드백도 볼 수 있어요.'],
      },
      {'text': '감사합니다.', 'items': <String>[]},
    ],
  };
}

// 피드백 목록의 한 줄 (JM-134, 서버의 AppFeedbackSummary와 같은 모양). 지운 피드백의 자리(deleted)는 번호만 있다
Map<String, dynamic> feedbackRowJson(
  int id, {
  String? title,
  String progress = 'RECEIVED',
  String progressLabel = '접수',
  bool hasReply = false,
  bool deleted = false,
}) {
  if (deleted) {
    return {
      'id': id,
      'title': null,
      'progress': null,
      'progressLabel': null,
      'nickname': null,
      'createdAt': null,
      'hasReply': false,
      'deleted': true,
    };
  }
  return {
    'id': id,
    'title': title ?? '피드백 $id',
    'progress': progress,
    'progressLabel': progressLabel,
    'nickname': '남긴이$id',
    'createdAt': '2026-12-09T05:30:00Z',
    'hasReply': hasReply,
    'deleted': false,
  };
}

// 피드백 목록 한 쪽 (서버의 AppFeedbackPage)
Map<String, dynamic> feedbackPageJson(
  List<Map<String, dynamic>> feedbacks, {
  int page = 1,
  int totalPages = 1,
}) {
  return {'feedbacks': feedbacks, 'page': page, 'totalPages': totalPages};
}

// 피드백 하나 (서버의 AppFeedbackDetail). 내용은 두 줄이다
// member: 회원이 남긴 피드백 (JM-142, passwordFeedback이 false). mine: 로그인 값을 실어 받은 회원 자신의 피드백
Map<String, dynamic> feedbackJson(
  int id, {
  String progress = 'IN_PROGRESS',
  String progressLabel = '진행 중',
  List<Map<String, dynamic>> replies = const [],
  bool member = false,
  bool mine = false,
}) {
  // 비회원의 피드백은 내 피드백일 수 없다 (댓글과 같다)
  assert(!mine || member, '비회원의 피드백은 mine일 수 없다');
  return {
    'id': id,
    'title': '피드백 $id',
    'content': '첫 줄\n둘째 줄',
    'progress': progress,
    'progressLabel': progressLabel,
    'nickname': '남긴이$id',
    'createdAt': '2026-12-09T05:30:00Z',
    'replies': replies,
    'passwordFeedback': !member,
    'mine': mine,
  };
}

// 운영자 답변 하나 (서버의 AppFeedbackReply)
Map<String, dynamic> feedbackReplyJson(
  int id,
  String content, {
  String createdAt = '2026-12-09T07:00:00Z',
}) {
  return {'id': id, 'content': content, 'createdAt': createdAt};
}

// 서버의 JSON 오류 (code, message, traceId). 칸 검사 오류는 fieldErrors를 더 준다
http.Response errorResponse(
  int status,
  String code,
  String message, {
  List<Map<String, String>>? fieldErrors,
}) {
  return jsonResponse({
    'code': code,
    'message': message,
    'traceId': 'test',
    'fieldErrors': ?fieldErrors,
  }, status: status);
}

// 내 기록의 하루 (JM-140, GET /api/me/days). 바꾸고 싶은 값만 이름을 붙여 넘긴다
// 모양은 서버의 AppMyDay와 같다 (AppMyApiTest가 칸 이름을 본다). 기본은 기록도 몸 정보도 없는 오늘이다
Map<String, dynamic> myDayJson({
  String day = '2026-12-10',
  String dayLabel = '12월 10일 (목)',
  bool today = true,
  String previousDay = '2026-12-09',
  String? nextDay,
  int totalKcal = 0,
  List<int> grams = const [0, 0, 0],
  List<int> percents = const [0, 0, 0],
  int countedCount = 0,
  int aiCount = 0,
  int uncountedCount = 0,
  List<Map<String, dynamic>> meals = const [],
  Map<String, dynamic>? compare,
  String? targetName,
  Map<String, dynamic>? comp,
  String? bodyHint = '몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요.',
  bool hasBody = false,
}) {
  return {
    'day': day,
    'dayLabel': dayLabel,
    'today': today,
    'previousDay': previousDay,
    'nextDay': nextDay,
    'totalKcal': totalKcal,
    'carbsG': grams[0],
    'proteinG': grams[1],
    'fatG': grams[2],
    'carbsPercent': percents[0],
    'proteinPercent': percents[1],
    'fatPercent': percents[2],
    'countedCount': countedCount,
    'aiCount': aiCount,
    'uncountedCount': uncountedCount,
    'meals': meals,
    'compare': compare,
    'targetName': targetName,
    'comp': comp,
    'bodyHint': bodyHint,
    'hasBody': hasBody,
  };
}

// 내 기록의 끼니 하나와 글 하나 (JM-140)
Map<String, dynamic> myMealJson(
  String label,
  int kcal,
  List<Map<String, dynamic>> items,
) {
  return {'label': label, 'kcal': kcal, 'items': items};
}

// kcal이 없으면 더하지 못한 글이다 (note에 까닭)
Map<String, dynamic> myItemJson(
  int postId, {
  int? kcal,
  String? shownBy,
  String? note,
  bool photoHeld = false,
  bool privatePost = false,
}) {
  return {
    'postId': postId,
    'thumbnailPath': photoHeld ? null : '/images/thumb-$postId.jpg',
    'photoHeld': photoHeld,
    'kcal': kcal,
    'shownBy': shownBy,
    'note': note,
    'privatePost': privatePost,
  };
}

// 권장량과 견준 것 (서버의 DayCompare). 기본은 AppMyApiTest의 감량 목표 오늘과 같은 값이다:
// 2,000 kcal 목표에 점심 500 kcal (탄수화물 60 g, 단백질 30 g, 지방 15 g)
Map<String, dynamic> dayCompareJson({
  bool counted = true,
  int eaten = 500,
  int target = 2000,
  int percent = 25,
  int bar = 25,
  String? status,
  String? kcalLine = '목표까지 1,500 kcal 남았어요',
  List<Map<String, dynamic>>? macros,
  String? lackLine = '단백질이 지금까지 30 g, 권장 109 g까지 79 g 남았어요',
}) {
  return {
    'counted': counted,
    'eatenKcal': eaten,
    'targetKcal': target,
    'kcalPercent': percent,
    'kcalBar': bar,
    'kcalStatus': status,
    'kcalLine': kcalLine,
    'macros':
        macros ??
        [
          macroRowJson('탄수화물', 60, 48, 55, 65, gramTarget: '130 g 이상'),
          macroRowJson('단백질', 30, 24, 10, 22, gramTarget: '109 g 이상'),
          macroRowJson('지방', 15, 27, 15, 30),
        ],
    'lackLine': lackLine,
  };
}

// 탄단지 줄 하나 (서버의 DayCompare.MacroRow). 점 자리(dot)는 비율과 같게 둔다
Map<String, dynamic> macroRowJson(
  String name,
  int grams,
  int percent,
  int from,
  int to, {
  String? status,
  String? gramTarget,
  bool lacking = false,
}) {
  return {
    'name': name,
    'grams': grams,
    'percent': percent,
    'from': from,
    'to': to,
    'dot': percent,
    'status': status,
    'gramTarget': gramTarget,
    'lacking': lacking,
  };
}

// 마이페이지의 몸 (JM-144, GET /api/me/body). 바꾸고 싶은 값만 이름을 붙여 넘긴다
// 모양은 서버의 AppBodyPage와 같다 (AppBodyApiTest가 칸 이름을 본다). 기본은 몸 정보도 체성분 측정도 없는 회원이다
// form은 칸 이름과 저장한 값 (넘기지 않은 칸은 null). 출생 연도 칸의 범위는 2026년의 값이다
// compHint의 기본은 측정이 없는 회원의 안내다 (측정이 있으면 서버의 AppBodyPage.compHintOf가 고르는 문장이나 null을 넘긴다)
// 체성분 측정의 줄은 compRowJson, 그래프는 compChartJson으로 만든다 (JM-147)
Map<String, dynamic> myBodyJson({
  Map<String, dynamic>? target,
  String? nextHint = '몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요.',
  Map<String, String> form = const {},
  bool hasBody = false,
  String? consentedOn,
  String? weightCompHint,
  bool hasComps = false,
  String? compHint = '아직 넣은 측정이 없어요.',
  String? notice,
  List<Map<String, dynamic>> comps = const [],
  Map<String, dynamic>? compChart,
  String? compNotice,
}) {
  return {
    'target': target,
    'nextHint': nextHint,
    'form': {
      for (final name in [
        'sex',
        'birthYear',
        'heightCm',
        'weightKg',
        'workStyle',
        'exerciseBand',
        'strengthTraining',
        'goal',
      ])
        name: form[name],
    },
    'hasBody': hasBody,
    'consentedOn': consentedOn,
    'weightCompHint': weightCompHint,
    'hasComps': hasComps,
    'compHint': compHint,
    'yearFrom': 1906,
    'yearTo': 2012,
    'adultAge': 19,
    'choices': {
      'sex': [
        {'value': 'MALE', 'label': '남자'},
        {'value': 'FEMALE', 'label': '여자'},
      ],
      'workStyle': [
        {'value': 'SITTING', 'label': '하루 대부분 앉아서 지내요'},
        {'value': 'MOVING', 'label': '하루 대부분 서서 움직이거나 몸을 쓰는 일을 해요'},
      ],
      'exerciseBand': [
        {'value': 'NONE', 'label': '거의 안 해요'},
        {'value': 'UNDER_150', 'label': '주 150분 미만'},
        {'value': 'FROM_150_TO_300', 'label': '주 150 ~ 300분'},
        {'value': 'OVER_300', 'label': '주 300분 넘게'},
      ],
      'strengthTraining': [
        {'value': 'YES', 'label': '네'},
        {'value': 'NO', 'label': '아니요'},
      ],
      'goal': [
        {'value': 'MAINTAIN', 'label': '건강 유지'},
        {'value': 'LOSE', 'label': '감량'},
        {'value': 'MUSCLE', 'label': '근육 늘리기'},
      ],
    },
    'notice': notice,
    'comps': comps,
    'compChart': compChart,
    'compNotice': compNotice,
  };
}

// 체성분 측정 목록의 한 줄 (JM-147, 서버의 CompRow). 기본은 11월 9일 07:30의 InBody270S 직접 입력
Map<String, dynamic> compRowJson({
  int id = 140,
  String day = '11월 9일',
  String? time = '07:30',
  String? weight = '70.6',
  String? muscle = '30.4',
  String? fatPct = '21.8',
  String? device = 'InBody270S',
  String source = '직접 입력',
  bool flagged = false,
}) {
  return {
    'id': id,
    'day': day,
    'time': time,
    'weight': weight,
    'muscle': muscle,
    'fatPct': fatPct,
    'device': device,
    'source': source,
    'flagged': flagged,
  };
}

// 체성분 변화 그래프 (JM-147, 서버의 AppBodyPage.Chart). 기본은 측정 둘의 체중 그래프 하나 (AppBodyCompApiTest의 점 자리와 같은 모양)
Map<String, dynamic> compChartJson({
  String firstDay = '10월 12일',
  String lastDay = '11월 9일',
  List<Map<String, dynamic>>? series,
}) {
  return {
    'firstDay': firstDay,
    'lastDay': lastDay,
    'series':
        series ??
        [
          {
            'name': '체중',
            'latest': '70.6 kg',
            'change': '10월 12일보다 -0.8 kg',
            'dots': [
              {'x': 4.0, 'y': 14.0, 'label': '10월 12일 71.4 kg'},
              {'x': 96.0, 'y': 86.0, 'label': '11월 9일 70.6 kg'},
            ],
          },
        ],
  };
}

// 체성분 측정 하나 (JM-147, GET /api/me/body/compositions/{id}, 서버의 AppComp). form에 넘긴 칸만 값이 있다
// check의 기본은 맞춰 본 결과가 깨끗한 측정 (계산한 칸도 어긋난 검사도 없다)
Map<String, dynamic> compDetailJson({
  int id = 140,
  Map<String, String> form = const {
    'measuredDate': '2026-11-09',
    'measuredTime': '07:30',
    'weightKg': '70.6',
  },
  Map<String, dynamic>? check,
}) {
  return {
    'id': id,
    'form': {for (final name in compFormFields) name: form[name]},
    'check':
        check ?? {'computed': <String, String>{}, 'mismatches': <Object>[]},
  };
}

// 체성분 칸의 이름 (서버의 AppComp.FIELDS와 같은 차례)
const List<String> compFormFields = [
  'measuredDate',
  'measuredTime',
  'weightKg',
  'skeletalMuscleKg',
  'bodyFatKg',
  'bodyFatPct',
  'fatFreeMassKg',
  'bmrKcal',
  'visceralFatLevel',
  'waistCm',
  'waistHipRatio',
  'totalBodyWaterL',
  'proteinKg',
  'mineralKg',
  'bmi',
  'inbodyScore',
  'phaseAngleDeg',
  'deviceModel',
];

// 하루 권장량 (서버의 AppBodyPage.Target). 기본은 AppBodyApiTest의 감량 회원과 같은 문장이다:
// 40세 남 173.4 cm 68.0 kg, 근력운동 주 2회 이상, 감량 2,000 kcal
Map<String, dynamic> bodyTargetJson({
  int kcal = 2000,
  String? goalLabel = '감량',
  List<String> lines = const [
    '단백질 109 g 이상, 탄수화물 130 g 이상',
    '에너지 비율: 탄수화물 50 ~ 65%, 단백질 10 ~ 22%, 지방 15 ~ 30%',
  ],
  List<String> hints = const [
    '2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(저활동적)을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요.',
  ],
  List<String> goalNotes = const ['감량: 유지 칼로리 2,500 kcal에서 500 kcal 줄였어요.'],
  Map<String, dynamic>? comp,
}) {
  return {
    'kcal': kcal,
    'goalLabel': goalLabel,
    'lines': lines,
    'hints': hints,
    'goalNotes': goalNotes,
    'comp': comp,
  };
}

// 결과지 A를 읽은 칸 (JM-149, 서버 AppBodySheetApiTest의 결과지 A와 같은 값. 허리둘레는 읽지 못했다). 지어낸 값이다
const Map<String, String?> sheetFormA = {
  'measuredDate': '2026-11-19',
  'measuredTime': '20:50',
  'deviceModel': 'InBody270S',
  'weightKg': '68.0',
  'skeletalMuscleKg': '30.8',
  'bodyFatKg': '13.6',
  'bodyFatPct': '20.0',
  'fatFreeMassKg': '54.4',
  'bmrKcal': '1545',
  'visceralFatLevel': '6',
  'waistCm': null,
  'waistHipRatio': '0.88',
  'totalBodyWaterL': '40.0',
  'proteinKg': '10.8',
  'mineralKg': '3.66',
  'bmi': '22.6',
  'inbodyScore': '71',
  'phaseAngleDeg': '6.9',
};

// 결과지의 신체변화 줄 (JM-149, 서버의 AppSheet.History)
Map<String, dynamic> sheetHistoryJson(
  String when,
  String values, {
  bool importable = true,
  String? note,
}) {
  return {
    'when': when,
    'values': values,
    'importable': importable,
    'note': note,
  };
}

// 결과지 A의 신체변화: 지금 측정과 지난 측정 둘
final List<Map<String, dynamic>> sheetHistoryA = [
  sheetHistoryJson(
    '2026년 11월 19일 20:50',
    '체중 68.0 kg, 골격근량 30.8 kg, 체지방률 20.0%',
    importable: false,
    note: '지금 측정',
  ),
  sheetHistoryJson(
    '2026년 10월 27일 00:04',
    '체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%',
  ),
  sheetHistoryJson('2026년 9월 1일 08:10', '체중 69.0 kg, 골격근량 30.2 kg, 체지방률 22.0%'),
];

// 결과지에서 온 것 (JM-149, 서버의 AppSheet.Info). 기본은 결과지 A를 막 읽은 것 (열쇠는 지어낸 64글자)
Map<String, dynamic> sheetInfoJson({
  String? token =
      'b1b2b3b4b5b6b7b8b9b0c1c2c3c4c5c6c7c8c9c0d1d2d3d4d5d6d7d8d9d0e1e2',
  int read = 15,
  String? heightCm = '173.4',
  List<Map<String, dynamic>>? history,
  int importable = 2,
  bool hasComps = false,
}) {
  return {
    'token': token,
    'read': read,
    'heightCm': heightCm,
    'history': history ?? sheetHistoryA,
    'importable': importable,
    'hasComps': hasComps,
  };
}

// 결과지를 읽은 답 (JM-149, 서버의 AppSheet). 기본은 결과지 A: 틀린 칸도 어긋난 검사도 없다
Map<String, dynamic> appSheetJson({
  Map<String, String?> form = sheetFormA,
  List<Map<String, String>> fieldErrors = const [],
  Map<String, dynamic>? check = const {
    'computed': <String, String>{},
    'mismatches': <Object>[],
  },
  Map<String, dynamic>? sheet,
}) {
  return {
    'form': form,
    'fieldErrors': fieldErrors,
    'check': check,
    'sheet': sheet ?? sheetInfoJson(),
  };
}
