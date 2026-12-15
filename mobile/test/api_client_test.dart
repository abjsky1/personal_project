import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/feed_query.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/models.dart';

import 'fake_server.dart';

// 가짜 서버로 부르는 주소, 한글 읽기, 오류를 본다 (JM-90, 기획서 19.2절)
void main() {
  test('Content-Type이 없거나 charset이 없어도 한글을 UTF-8로 읽는다', () async {
    final body = utf8.encode(jsonEncode(feedPageJson([feedPostJson(1)])));
    for (final headers in [
      {'content-type': 'application/json'},
      <String, String>{},
    ]) {
      final api = ApiClient(
        baseUrl: 'https://test',
        client: MockClient(
          (request) async => http.Response.bytes(body, 200, headers: headers),
        ),
      );
      final page = await api.fetchFeed(1);
      expect(page.posts.single.nickname, '찍먹러1');
    }

    // Content-Type이 없는 같은 바이트를 http 패키지가 그대로 읽으면(latin1) 한글이 깨진다: 바이트를 직접 읽는 까닭
    final response = http.Response.bytes(body, 200);
    expect(response.body.contains('찍먹러1'), isFalse);
  });

  test('부르는 주소: 피드 쪽 번호, 글 번호, 앱 조회 기록', () async {
    final server = FakeServer();
    server.answerJson('GET /api/posts?page=3', feedPageJson([], page: 3));
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    await api.fetchFeed(3);
    await api.fetchPost(203);
    await api.sendAppView(203);
    expect(server.received, [
      'GET /api/posts?page=3',
      'GET /api/posts/203',
      'POST /api/posts/203/app-view',
    ]);
  });

  test('조건을 주면 검색어, 태그(여럿), 칼로리 범위를 주소에 붙이고, 태그 목록을 부른다 (JM-123)', () async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1&q=치즈 떡볶이&tag=KOREAN&tag=SPICY&kcalMin=400',
      feedPageJson([feedPostJson(1)], total: 1),
    );
    server.answerJson('GET /api/tags', tagsJson());
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    final page = await api.fetchFeed(
      1,
      query: const FeedQuery(
        text: '치즈 떡볶이',
        tags: ['KOREAN', 'SPICY'],
        kcalMin: 400,
      ),
    );
    final tags = await api.fetchTags();
    expect(page.total, 1);
    expect(tags.groups.length, 3);
    expect(server.received, [
      'GET /api/posts?page=1&q=치즈 떡볶이&tag=KOREAN&tag=SPICY&kcalMin=400',
      'GET /api/tags',
    ]);
  });

  test('없는 글은 404 ApiException과 서버의 오류 이름', () async {
    final server = FakeServer();
    server.answerJson('GET /api/posts/999', {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    await expectLater(
      api.fetchPost(999),
      throwsA(
        isA<ApiException>()
            .having((error) => error.notFound, 'notFound', isTrue)
            .having((error) => error.code, 'code', 'POST_NOT_FOUND'),
      ),
    );
  });

  test('좋아요: POST로 보내고 서버가 센 수를 돌려준다 (JM-127)', () async {
    final server = FakeServer();
    server.answerJson('POST /api/posts/203/like', {'likeCount': 6});
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    expect(await api.like(203), 6);
    expect(server.received, ['POST /api/posts/203/like']);
  });

  test('좋아요가 한 글에 몰리면 429 ApiException, 없는 글이면 404 (JM-127)', () async {
    final server = FakeServer();
    server.answerJson('POST /api/posts/1/like', {
      'code': 'TOO_MANY_LIKES',
      'message': '이 글에 좋아요가 한꺼번에 너무 많이 눌렸습니다. 잠시 후 다시 눌러 주세요.',
      'traceId': 'abc',
    }, status: 429);
    server.answerJson('POST /api/posts/2/like', {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    await expectLater(
      api.like(1),
      throwsA(
        isA<ApiException>()
            .having((error) => error.tooMany, 'tooMany', isTrue)
            .having((error) => error.notFound, 'notFound', isFalse)
            .having((error) => error.code, 'code', 'TOO_MANY_LIKES'),
      ),
    );
    await expectLater(
      api.like(2),
      throwsA(
        isA<ApiException>()
            .having((error) => error.notFound, 'notFound', isTrue)
            .having((error) => error.tooMany, 'tooMany', isFalse),
      ),
    );
  });

  test('앱 조회 기록은 실패해도 던지지 않는다 (화면과 상관없는 기록, 글과 공지)', () async {
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async => throw http.ClientException('끊김')),
    );
    await api.sendAppView(1);
    await api.sendNoticeAppView(1);
  });

  test('사진 경로 앞에 서버 주소를 붙인다', () {
    final api = ApiClient(baseUrl: 'https://jjikmuk.com');
    expect(api.imageUrl('/images/a.jpg'), 'https://jjikmuk.com/images/a.jpg');
  });

  test('댓글: 첫 쪽은 cursor 없이, 다음 쪽은 앞 쪽의 nextCursor를 붙여 부른다 (JM-128)', () async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts/203/comments',
      commentPageJson([commentJson(1)], nextCursor: 1, totalCount: 2),
    );
    server.answerJson(
      'GET /api/posts/203/comments?cursor=1',
      commentPageJson([commentJson(2)], totalCount: 2),
    );
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    final first = await api.fetchComments(203);
    final second = await api.fetchComments(203, cursor: first.nextCursor);
    expect(first.comments.single.id, 1);
    expect(second.comments.single.id, 2);
    expect(second.nextCursor, isNull);
    expect(server.received, [
      'GET /api/posts/203/comments',
      'GET /api/posts/203/comments?cursor=1',
    ]);
  });

  test('댓글: 없는 글은 POST_NOT_FOUND, 댓글 API가 없는 옛 서버의 HTML 404는 오류 이름 없이 던진다 (JM-128)', () async {
    final server = FakeServer();
    server.answerJson('GET /api/posts/1/comments', {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);
    server.answers['GET /api/posts/2/comments'] = http.Response(
      '<!DOCTYPE html><title>문제가 생겼어요 - 찍먹</title>',
      404,
      headers: {'content-type': 'text/html;charset=UTF-8'},
    );
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    await expectLater(
      api.fetchComments(1),
      throwsA(
        isA<ApiException>().having((e) => e.code, 'code', 'POST_NOT_FOUND'),
      ),
    );
    await expectLater(
      api.fetchComments(2),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 404)
            .having((e) => e.code, 'code', isNull),
      ),
    );
  });

  test(
    '댓글 쓰기: 세 칸을 JSON으로 보내고 201이면 끝 (본문은 읽지 않아 깨져도 된다). 답글은 그 댓글의 주소로 (JM-129)',
    () async {
      final sent = <http.Request>[];
      final api = ApiClient(
        baseUrl: 'https://test',
        client: MockClient((request) async {
          sent.add(request);
          // 앱은 단 댓글을 읽지 않고 목록을 다시 받는다. 본문이 깨져 있어도 201이면 단 것이다
          return http.Response('{not json', 201);
        }),
      );

      await api.writeComment(
        203,
        CommentInput(nickname: '새댓글', password: '1234', content: '잘 먹었어요'),
      );
      await api.writeReply(
        203,
        9,
        CommentInput(nickname: '답글러', password: '5678', content: '저도요'),
      );

      expect(sent.map((request) => '${request.method} ${request.url}'), [
        'POST https://test/api/posts/203/comments',
        'POST https://test/api/posts/203/comments/9/replies',
      ]);
      for (final request in sent) {
        expect(request.headers['content-type'], startsWith('application/json'));
        expect(request.headers['accept'], 'application/json');
      }
      expect(jsonDecode(sent[0].body), {
        'nickname': '새댓글',
        'password': '1234',
        'content': '잘 먹었어요',
      });
      expect(jsonDecode(sent[1].body), {
        'nickname': '답글러',
        'password': '5678',
        'content': '저도요',
      });
    },
  );

  test(
    '댓글 지우기: 비밀번호를 JSON으로 보내고 204면 끝. 쓰기 요청은 JSON이라고 알린다 (JM-129)',
    () async {
      late http.Request sent;
      final api = ApiClient(
        baseUrl: 'https://test',
        client: MockClient((request) async {
          sent = request;
          return http.Response('', 204);
        }),
      );

      await api.deleteComment(203, 9, '비번 1234');

      expect(sent.method, 'POST');
      expect(
        sent.url.toString(),
        'https://test/api/posts/203/comments/9/delete',
      );
      expect(sent.headers['content-type'], startsWith('application/json'));
      expect(sent.headers['accept'], 'application/json');
      expect(jsonDecode(sent.body), {'password': '비번 1234'});
    },
  );

  test('쓰기 오류: 칸 검사의 문구를 칸마다 모으고(한 칸에 둘도), 서버의 문구도 읽는다. 옛 서버의 405 화면은 이름 없이 (JM-129)', () async {
    final server = FakeServer();
    server.answerJson('POST /api/posts/1/comments', {
      'code': 'INVALID_REQUEST',
      'message': '요청 내용이 올바르지 않습니다.',
      'traceId': 'abc',
      'fieldErrors': [
        {'field': 'password', 'message': '비밀번호는 4~20자로 입력해 주세요.'},
        {'field': 'nickname', 'message': '닉네임을 입력해 주세요.'},
        {'field': 'password', 'message': '두 번째 문구'},
        {'field': 7, 'message': '모양이 다른 것은 건너뛴다'},
      ],
    }, status: 400);
    server.answers['POST /api/posts/2/comments'] = http.Response(
      '<!DOCTYPE html><title>문제가 생겼어요 - 찍먹</title>',
      405,
      headers: {'content-type': 'text/html;charset=UTF-8'},
    );
    server.answerJson('POST /api/posts/3/comments/9/delete', {
      'code': 'INVALID_PASSWORD',
      'message': '비밀번호가 맞지 않습니다.',
      'traceId': 'abc',
    }, status: 403);
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    final input = CommentInput(nickname: '', password: '12', content: '맛있다');

    await expectLater(
      api.writeComment(1, input),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 400)
            .having((e) => e.code, 'code', 'INVALID_REQUEST')
            .having((e) => e.message, 'message', '요청 내용이 올바르지 않습니다.')
            .having((e) => e.fieldErrors, 'fieldErrors', {
              'password': ['비밀번호는 4~20자로 입력해 주세요.', '두 번째 문구'],
              'nickname': ['닉네임을 입력해 주세요.'],
            })
            // 오류 JSON 전체도 둔다 (체성분 저장의 맞춰 본 결과 "check"를 읽는다, JM-147)
            .having((e) => e.body?['traceId'], 'body', 'abc'),
      ),
    );
    await expectLater(
      api.writeComment(2, input),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 405)
            .having((e) => e.code, 'code', isNull)
            .having((e) => e.message, 'message', isNull)
            .having((e) => e.fieldErrors, 'fieldErrors', isEmpty)
            .having((e) => e.body, 'body', isNull),
      ),
    );
    await expectLater(
      api.deleteComment(3, 9, '0000'),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 403)
            .having((e) => e.code, 'code', 'INVALID_PASSWORD')
            .having((e) => e.message, 'message', '비밀번호가 맞지 않습니다.'),
      ),
    );
  });

  test('메모 수정, 글 삭제, 확정: 주소와 JSON 본문, 고친 뒤의 글을 읽는다 (JM-135)', () async {
    final sent = <http.Request>[];
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async {
        sent.add(request);
        if (request.url.path.endsWith('/delete')) {
          return http.Response('', 204);
        } else if (request.url.path.endsWith('/confirm')) {
          return jsonResponse(confirmedAfterEditJson());
        } else {
          final json = unconfirmedPostJson();
          json['memo'] = '고친 메모';
          return jsonResponse(json);
        }
      }),
    );

    final memoPost = await api.updateMemo(203, '고친 메모', '1234');
    await api.deletePost(203, '5678');
    final confirmed = await api.confirmAnalysis(203, '1234', [
      ConfirmFood(pick: '1', amount: '300', name: ''),
      ConfirmFood(pick: 'typed', amount: '105', name: '현미밥'),
    ]);

    expect(memoPost.memo, '고친 메모');
    expect(confirmed.analysis!.confirmedTotals!.kcal, 410.4);
    expect(confirmed.analysis!.confirmRows, isEmpty);
    expect(sent.map((request) => '${request.method} ${request.url}'), [
      'POST https://test/api/posts/203/memo',
      'POST https://test/api/posts/203/delete',
      'POST https://test/api/posts/203/confirm',
    ]);
    for (final request in sent) {
      expect(request.headers['content-type'], startsWith('application/json'));
      expect(request.headers['accept'], 'application/json');
    }
    expect(jsonDecode(sent[0].body), {'memo': '고친 메모', 'password': '1234'});
    expect(jsonDecode(sent[1].body), {'password': '5678'});
    expect(jsonDecode(sent[2].body), {
      'password': '1234',
      'foods': [
        {'pick': '1', 'amount': '300', 'name': ''},
        {'pick': 'typed', 'amount': '105', 'name': '현미밥'},
      ],
    });
    // 확정은 AI를 기다릴 수 있어서 다른 요청(15초)보다 길게 기다린다
    expect(ApiClient.confirmTimeout, const Duration(seconds: 60));
  });

  test('메모 수정, 글 삭제, 확정의 오류: 칸 문구, 서버의 문구와 오류 이름 (JM-135)', () async {
    final answers = <http.Response>[
      jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'a',
        'fieldErrors': [
          {'field': 'memo', 'message': '메모는 300자까지 쓸 수 있어요.'},
        ],
      }, status: 400),
      jsonResponse({
        'code': 'INVALID_PASSWORD',
        'message': '비밀번호가 맞지 않습니다.',
        'traceId': 'b',
      }, status: 403),
      jsonResponse({
        'code': 'TYPED_NOT_FOOD',
        'message': '직접 적은 이름을 AI가 음식으로 보지 않아서 확정하지 못했어요.',
        'traceId': 'c',
      }, status: 400),
    ];
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async => answers.removeAt(0)),
    );

    try {
      await api.updateMemo(203, '가' * 301, '1234');
      fail('고쳐지면 안 된다');
    } on ApiException catch (error) {
      expect(error.statusCode, 400);
      expect(error.fieldErrors, {
        'memo': ['메모는 300자까지 쓸 수 있어요.'],
      });
    }
    try {
      await api.deletePost(203, '9999');
      fail('지워지면 안 된다');
    } on ApiException catch (error) {
      expect(error.statusCode, 403);
      expect(error.code, 'INVALID_PASSWORD');
      expect(error.message, '비밀번호가 맞지 않습니다.');
    }
    try {
      await api.confirmAnalysis(203, '1234', [
        ConfirmFood(pick: 'typed', amount: '300', name: '자동차'),
      ]);
      fail('확정되면 안 된다');
    } on ApiException catch (error) {
      expect(error.code, 'TYPED_NOT_FOOD');
      expect(error.message, startsWith('직접 적은 이름을'));
    }
  });

  test('글 올리기: 업로드 모양으로 글자 칸과 사진을 보내고 새 글 번호를 받는다 (JM-130)', () async {
    final sent = <http.Request>[];
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async {
        sent.add(request);
        return jsonResponse({'id': 312}, status: 201);
      }),
    );
    // 파일 이름은 앞의 바이트로 정한다: PNG 머리(89 50 4E 47)면 photo.png, 그 밖은 photo.jpg
    final jpeg = PickedPhoto.of(
      Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x80]),
    );
    final png = PickedPhoto.of(
      Uint8List.fromList([0x89, 0x50, 0x4E, 0x47, 0x0D]),
    );
    expect(jpeg.fileName, 'photo.jpg');
    expect(png.fileName, 'photo.png');

    final id = await api.uploadPost(
      PostUpload(
        photos: [jpeg],
        nickname: '앱러',
        password: '1234',
        memo: '점심',
        locationConsent: true,
        uploadKey: '0123456789abcdef0123456789abcdef',
        confirmMode: 'USER',
      ),
    );

    expect(id, 312);
    final request = sent.single;
    expect('${request.method} ${request.url}', 'POST https://test/api/posts');
    expect(
      request.headers['content-type'],
      startsWith('multipart/form-data; boundary='),
    );
    expect(request.headers['accept'], 'application/json');
    final parts = multipartParts(request);
    expect(
      parts.keys,
      unorderedEquals([
        'nickname',
        'password',
        'memo',
        'locationConsent',
        'uploadKey',
        'confirmMode',
        'image',
      ]),
    );
    expect(parts['nickname']!.text, '앱러');
    expect(parts['password']!.text, '1234');
    expect(parts['memo']!.text, '점심');
    expect(parts['locationConsent']!.text, 'true');
    // 올리기 열쇠 (JM-131): 받은 그대로 보낸다
    expect(parts['uploadKey']!.text, '0123456789abcdef0123456789abcdef');
    // 칼로리 확정 방식 (JM-135): 고른 그대로 보낸다
    expect(parts['confirmMode']!.text, 'USER');
    // 한글이 든 칸에는 UTF-8이라고 적는다 (서버가 글자를 바르게 읽는다)
    expect(parts['nickname']!.headers, contains('charset=utf-8'));
    // 사진은 파일 이름이 있는 칸이고, 바이트를 그대로 보낸다
    expect(parts['image']!.headers, contains('filename="photo.jpg"'));
    expect(parts['image']!.bytes, jpeg.bytes);
  });

  test('글 올리기: 사진을 고르지 않으면 사진 칸 없이 보내고, 동의하지 않으면 false, 확정 방식을 정하지 않으면 AUTO (JM-130, JM-135)', () async {
    final sent = <http.Request>[];
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async {
        sent.add(request);
        return jsonResponse({'id': 7}, status: 201);
      }),
    );
    await api.uploadPost(
      PostUpload(
        photos: const [],
        nickname: '',
        password: '',
        memo: '',
        locationConsent: false,
        uploadKey: '0123456789abcdef0123456789abcdef',
      ),
    );
    final parts = multipartParts(sent.single);
    expect(
      parts.keys,
      unorderedEquals([
        'nickname',
        'password',
        'memo',
        'locationConsent',
        'uploadKey',
        'confirmMode',
      ]),
    );
    expect(parts['locationConsent']!.text, 'false');
    expect(parts['confirmMode']!.text, 'AUTO');
  });

  test('글 올리기 오류: 칸 문구, 사진이 크면 413(서버 JSON과 nginx의 HTML), 너무 자주 올리면 429와 문구 (JM-130)', () async {
    final answers = <http.Response>[
      jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'a1',
        'fieldErrors': [
          {'field': 'image', 'message': '사진을 골라 주세요.'},
          {'field': 'nickname', 'message': '닉네임을 입력해 주세요.'},
        ],
      }, status: 400),
      jsonResponse({
        'code': 'FILE_TOO_LARGE',
        'message': '사진은 10MB까지 올릴 수 있습니다.',
        'traceId': 'a2',
      }, status: 413),
      http.Response(
        '<html><body>413 Request Entity Too Large</body></html>',
        413,
      ),
      jsonResponse({
        'code': 'TOO_MANY_UPLOADS_TODAY',
        'message': '오늘은 더 올릴 수 없습니다. 내일 다시 올려 주세요.',
        'traceId': 'a3',
      }, status: 429),
    ];
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async => answers.removeAt(0)),
    );
    final upload = PostUpload(
      photos: const [],
      nickname: '',
      password: '1234',
      memo: '',
      locationConsent: false,
      uploadKey: '0123456789abcdef0123456789abcdef',
    );

    await expectLater(
      api.uploadPost(upload),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 400)
            .having((e) => e.fieldErrors, 'fieldErrors', {
              'image': ['사진을 골라 주세요.'],
              'nickname': ['닉네임을 입력해 주세요.'],
            }),
      ),
    );
    await expectLater(
      api.uploadPost(upload),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 413)
            .having((e) => e.code, 'code', 'FILE_TOO_LARGE'),
      ),
    );
    await expectLater(
      api.uploadPost(upload),
      throwsA(
        isA<ApiException>()
            .having((e) => e.statusCode, 'statusCode', 413)
            .having((e) => e.code, 'code', isNull),
      ),
    );
    await expectLater(
      api.uploadPost(upload),
      throwsA(
        isA<ApiException>()
            .having((e) => e.tooMany, 'tooMany', isTrue)
            .having(
              (e) => e.message,
              'message',
              '오늘은 더 올릴 수 없습니다. 내일 다시 올려 주세요.',
            ),
      ),
    );
  });

  test(
    '분석 상태: GET /api/posts/{id}/analysis의 상태 글자, 기록이 없으면 404 (JM-130)',
    () async {
      final server = FakeServer();
      server.answerJson('GET /api/posts/203/analysis', {'status': 'DONE'});
      final api = ApiClient(baseUrl: 'https://test', client: server.client());

      expect(await api.fetchAnalysisStatus(203), 'DONE');
      await expectLater(
        api.fetchAnalysisStatus(1),
        throwsA(
          isA<ApiException>().having((e) => e.notFound, 'notFound', isTrue),
        ),
      );
      expect(server.received, [
        'GET /api/posts/203/analysis',
        'GET /api/posts/1/analysis',
      ]);
    },
  );

  test('공지와 피드백: 쪽 번호와 글 번호로 부르고 읽는다. 공지의 앱 조회 기록. 없는 공지는 404 NOTICE_NOT_FOUND (JM-134)', () async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/notices?page=2',
      noticePageJson([noticeRowJson(3)], page: 2, totalPages: 2),
    );
    server.answerJson('GET /api/notices/17', noticeJson(17));
    server.answers['POST /api/notices/17/app-view'] = http.Response('', 204);
    server.answerJson(
      'GET /api/feedbacks?page=1',
      feedbackPageJson([feedbackRowJson(6)]),
    );
    server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
    server.answers['GET /api/notices/99'] = errorResponse(
      404,
      'NOTICE_NOT_FOUND',
      '공지를 찾을 수 없습니다.',
    );
    final api = ApiClient(baseUrl: 'https://test', client: server.client());

    expect((await api.fetchNotices(2)).notices.single.id, 3);
    expect((await api.fetchNotice(17)).title, '앱 시험 안내');
    await api.sendNoticeAppView(17);
    expect((await api.fetchFeedbacks(1)).feedbacks.single.nickname, '남긴이6');
    expect((await api.fetchFeedback(6)).content, '첫 줄\n둘째 줄');
    await expectLater(
      api.fetchNotice(99),
      throwsA(
        isA<ApiException>()
            .having((error) => error.statusCode, 'statusCode', 404)
            .having((error) => error.code, 'code', 'NOTICE_NOT_FOUND'),
      ),
    );
    expect(server.received, [
      'GET /api/notices?page=2',
      'GET /api/notices/17',
      'POST /api/notices/17/app-view',
      'GET /api/feedbacks?page=1',
      'GET /api/feedbacks/6',
      'GET /api/notices/99',
    ]);
    // 읽기는 JSON으로 달라고 한다 (오류도 JSON으로 온다)
    expect(server.requests.first.headers['Accept'], 'application/json');
  });

  test(
    '피드백 남기기: 네 칸을 JSON으로 보내고 201의 번호를 받는다. 칸 검사는 칸마다의 문구 (JM-134)',
    () async {
      final server = FakeServer();
      server.answers['POST /api/feedbacks'] = jsonResponse({
        'id': 31,
      }, status: 201);
      final api = ApiClient(baseUrl: 'https://test', client: server.client());
      final input = FeedbackInput(
        title: '앱 제목',
        content: '앱 내용',
        nickname: '앱닉',
        password: 'pw1234',
      );

      expect(await api.writeFeedback(input), 31);
      expect(lastJsonBody(server, 'POST /api/feedbacks'), {
        'title': '앱 제목',
        'content': '앱 내용',
        'nickname': '앱닉',
        'password': 'pw1234',
      });
      final headers = server.requests.single.headers;
      expect(headers['Accept'], 'application/json');
      expect(headers['content-type'], startsWith('application/json'));

      server.answers['POST /api/feedbacks'] = errorResponse(
        400,
        'INVALID_REQUEST',
        '입력값이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'title', 'message': '제목을 입력해 주세요.'},
          {'field': 'password', 'message': '비밀번호는 4~20자로 입력해 주세요.'},
        ],
      );
      await expectLater(
        api.writeFeedback(input),
        throwsA(
          isA<ApiException>()
              .having((error) => error.statusCode, 'statusCode', 400)
              .having((error) => error.fieldErrors, 'fieldErrors', {
                'title': ['제목을 입력해 주세요.'],
                'password': ['비밀번호는 4~20자로 입력해 주세요.'],
              }),
        ),
      );
    },
  );

  test(
    '피드백 지우기: 비밀번호를 JSON으로 보내고 204. 틀리면 403과 서버의 문구, 없으면 404 (JM-134)',
    () async {
      final server = FakeServer();
      server.answers['POST /api/feedbacks/6/delete'] = http.Response('', 204);
      server.answers['POST /api/feedbacks/7/delete'] = errorResponse(
        403,
        'INVALID_PASSWORD',
        '비밀번호가 맞지 않습니다.',
      );
      server.answers['POST /api/feedbacks/8/delete'] = errorResponse(
        404,
        'FEEDBACK_NOT_FOUND',
        '피드백을 찾을 수 없습니다.',
      );
      final api = ApiClient(baseUrl: 'https://test', client: server.client());

      await api.deleteFeedback(6, 'pw1234');
      expect(lastJsonBody(server, 'POST /api/feedbacks/6/delete'), {
        'password': 'pw1234',
      });
      await expectLater(
        api.deleteFeedback(7, 'wrong'),
        throwsA(
          isA<ApiException>()
              .having((error) => error.statusCode, 'statusCode', 403)
              .having((error) => error.code, 'code', 'INVALID_PASSWORD')
              .having((error) => error.message, 'message', '비밀번호가 맞지 않습니다.'),
        ),
      );
      await expectLater(
        api.deleteFeedback(8, 'pw1234'),
        throwsA(
          isA<ApiException>().having(
            (error) => error.code,
            'code',
            'FEEDBACK_NOT_FOUND',
          ),
        ),
      );
    },
  );

  test('결과지 사진 읽기: 업로드 모양의 photo로 가린 사진을 보내고, 확인 화면의 값을 읽는다 (JM-149)', () async {
    final server = FakeServer();
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: 'a' * 64, nickname: '회원시험'),
      ),
    );
    server.answerJson(
      'POST /api/me/body/sheet/read',
      appSheetJson(
        fieldErrors: [
          {
            'field': 'bmrKcal',
            'message': '기초대사량은 500 ~ 5,000 kcal 사이로, 정수로 적어 주세요.',
          },
        ],
        check: null,
        sheet: sheetInfoJson(heightCm: null, importable: 0, history: []),
      ),
    );
    final jpeg = Uint8List.fromList([0xFF, 0xD8, 0xFF, 0x00, 0x80, 0xFE]);
    final sheet = await api.readSheet(jpeg);

    final sent = server.requests.single;
    expect(sent.headers['authorization'], 'Bearer ${'a' * 64}');
    final parts = multipartParts(sent);
    expect(parts.keys, ['photo']);
    expect(parts['photo']!.headers, contains('filename="sheet.jpg"'));
    expect(parts['photo']!.bytes, jpeg);
    // 읽은 값: 칸 (읽지 못한 칸은 null), 처음부터 검사한 칸의 문구, 칸 검사에 걸려 맞춰 보지 않았다 (check가 null)
    expect(sheet.form['inbodyScore'], '71');
    expect(sheet.form.containsKey('waistCm'), isTrue);
    expect(sheet.form['waistCm'], isNull);
    expect(sheet.fieldErrors, {
      'bmrKcal': ['기초대사량은 500 ~ 5,000 kcal 사이로, 정수로 적어 주세요.'],
    });
    expect(sheet.check, isNull);
    expect(sheet.info.token, hasLength(64));
    expect(sheet.info.read, 15);
    expect(sheet.info.heightCm, isNull);
    expect(sheet.info.history, isEmpty);
    expect(sheet.info.importable, 0);
    expect(sheet.info.hasComps, isFalse);

    // 신체변화의 줄: 날짜, 값, 가져올 수 있는지, 까닭
    server.answerJson('POST /api/me/body/sheet/read', appSheetJson());
    final full = await api.readSheet(jpeg);
    expect(full.check!.mismatches, isEmpty);
    expect(full.info.history.map((row) => row.note), ['지금 측정', null, null]);
    expect(full.info.history.map((row) => row.importable), [false, true, true]);
    expect(full.info.history[1].when, '2026년 10월 27일 00:04');
    expect(full.info.history[1].values, '체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%');
  });

  test('결과지 사진 읽기의 오류: 서버의 이름과 문구, 끝난 로그인은 휴대폰의 로그인도 지운다 (JM-149)', () async {
    final server = FakeServer();
    final session = LoginSession(
      user: LoginUser(token: 'a' * 64, nickname: '회원시험'),
    );
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: session,
    );
    final jpeg = Uint8List.fromList([0xFF, 0xD8, 0xFF]);
    server.answerJson('POST /api/me/body/sheet/read', {
      'code': 'BODY_SHEET_NOT_SHEET',
      'message': '체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요.',
      'traceId': 't1',
    }, status: 400);
    await expectLater(
      api.readSheet(jpeg),
      throwsA(
        isA<ApiException>()
            .having((error) => error.statusCode, 'statusCode', 400)
            .having((error) => error.code, 'code', 'BODY_SHEET_NOT_SHEET'),
      ),
    );
    expect(session.token, 'a' * 64);

    server.answerJson('POST /api/me/body/sheet/read', {
      'code': 'LOGIN_EXPIRED',
      'message': loginEndedText,
      'traceId': 't2',
    }, status: 401);
    await expectLater(api.readSheet(jpeg), throwsA(isA<ApiException>()));
    expect(session.token, isNull);
    // 로그아웃한 뒤에는 보내지 않고 같은 오류
    await expectLater(
      api.readSheet(jpeg),
      throwsA(
        isA<ApiException>().having(
          (error) => error.code,
          'code',
          'LOGIN_EXPIRED',
        ),
      ),
    );
    expect(server.received, hasLength(2));
  });

  test(
    '결과지 확인의 저장: 칸과 읽은 값의 열쇠, 지난 측정, 동의, 이대로 저장을 JSON으로 보내고 몸을 읽는다 (JM-149)',
    () async {
      final server = FakeServer();
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          user: LoginUser(token: 'a' * 64, nickname: '회원시험'),
        ),
      );
      server.answerJson(
        'POST /api/me/body/sheet/save',
        myBodyJson(
          hasComps: true,
          compHint: null,
          comps: [compRowJson(source: '결과지 사진')],
          compNotice: '체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요.',
        ),
      );
      final body = await api.saveSheet(
        'c' * 64,
        {
          'measuredDate': '2026-11-19',
          'measuredTime': null,
          'weightKg': '68.0',
        },
        history: true,
        consent: true,
        accept: false,
      );
      expect(body.compNotice, '체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요.');
      final sent = server.requests.single;
      expect(sent.headers['authorization'], 'Bearer ${'a' * 64}');
      expect(sent.headers['content-type'], startsWith('application/json'));
      expect(jsonDecode(sent.body), {
        'measuredDate': '2026-11-19',
        'measuredTime': null,
        'weightKg': '68.0',
        'read': 'c' * 64,
        'history': true,
        'consent': true,
        'accept': false,
      });

      // 읽은 값이 사라졌으면 열쇠 없이 (null)
      await api.saveSheet(
        null,
        {'measuredDate': '2026-11-19'},
        history: false,
        consent: false,
        accept: true,
      );
      final again =
          jsonDecode(server.requests.last.body) as Map<String, dynamic>;
      expect(again['read'], isNull);
      expect(again.containsKey('read'), isTrue);
      expect(again['accept'], isTrue);
    },
  );
}
