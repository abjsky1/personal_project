import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/feed_query.dart';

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

  test('앱 조회 기록은 실패해도 던지지 않는다 (화면과 상관없는 기록)', () async {
    final api = ApiClient(
      baseUrl: 'https://test',
      client: MockClient((request) async => throw http.ClientException('끊김')),
    );
    await api.sendAppView(1);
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
}
