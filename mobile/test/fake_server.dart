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
  final List<String> bodies = [];
  // 붙잡아 둔 답 (테스트가 Completer로 원하는 때에 돌려준다). 한 번 쓰면 지워서, 같은 열쇠의 다음 요청은 answers로 답한다
  final Map<String, Future<http.Response>> held = {};

  void answerJson(String key, Object json, {int status = 200}) {
    answers[key] = jsonResponse(json, status: status);
  }

  // ApiClient에 넣을 http 연결. 요청을 적고, 정해 둔 답을 돌려준다
  // 열쇠의 주소 뒤 값은 사람이 읽는 글자로 바꿔 적는다: GET /api/posts?page=1&q=치킨&tag=KOREAN
  MockClient client() {
    return MockClient((request) async {
      final query = request.url.hasQuery
          ? '?${Uri.decodeQueryComponent(request.url.query)}'
          : '';
      final key = '${request.method} ${request.url.path}$query';
      received.add(key);
      bodies.add(request.body);
      final waiting = held.remove(key);
      if (waiting != null) {
        return waiting;
      }
      return answers[key] ?? http.Response('', 404);
    });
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
Map<String, dynamic> feedPostJson(
  int id, {
  String status = 'DONE',
  double? kcal = 650.0,
  bool photoHeld = false,
  int likes = 0,
  int comments = 0,
  int views = 0,
  String createdAt = '2026-11-28T08:24:58Z',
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
Map<String, dynamic> commentJson(
  int id, {
  String? nickname,
  String content = '맛있어 보여요',
  String createdAt = '2026-11-28T09:05:00Z',
  String? deletedMessage,
  List<Map<String, dynamic>> replies = const [],
}) {
  final deleted = deletedMessage != null;
  return {
    'id': id,
    'nickname': deleted ? null : nickname ?? '댓글러$id',
    'content': deleted ? null : content,
    'createdAt': deleted ? null : createdAt,
    'deletedMessage': deletedMessage,
    'replies': replies,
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
