import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/formats.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:jjikmuk/styles.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 글 상세의 댓글 칸을 본다 (JM-128): 댓글과 답글, 지운 댓글, 더 보기, 받지 못했을 때, 새로 고침
void main() {
  setUp(() {
    LikedPosts.forgetSending();
  });

  // 글 203과 그 댓글의 답을 정해 두고 상세 화면을 그린다
  // comments: GET /api/posts/203/comments의 답. held를 주면 댓글의 답을 붙잡아 두고, 다 그리기를 기다리지 않는다 (도는 표시가 멈추지 않아서)
  // 테스트 화면을 세로로 길게 해서 댓글 칸까지 한 번에 그린다 (상세 테스트와 같은 4000)
  Future<FakeServer> showComments(
    WidgetTester tester,
    Map<String, dynamic>? comments, {
    Completer<http.Response>? held,
    Size size = const Size(800, 4000),
  }) async {
    SharedPreferences.setMockInitialValues({});
    final server = FakeServer();
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    if (comments != null) {
      server.answerJson('GET /api/posts/203/comments', comments);
    }
    if (held != null) {
      server.held['GET /api/posts/203/comments'] = held.future;
    }
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(home: PostDetailPage(api: api, postId: 203)),
    );
    if (held == null) {
      await tester.pumpAndSettle();
    } else {
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
    }
    return server;
  }

  // 위에서 당겨 새로 고친다 (화면 높이 4000의 4분의 1보다 더 당긴다)
  Future<void> pullToRefresh(WidgetTester tester) async {
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    await tester.pumpAndSettle();
  }

  testWidgets('댓글과 답글: 제목의 수, 닉네임과 시각과 내용, 답글은 오래된 순으로 들여 쓴다', (tester) async {
    // 실제 글 62의 댓글과 같은 모양 (웹 before 사진의 댓글 3개)
    await showComments(
      tester,
      commentPageJson([
        commentJson(
          9,
          nickname: '캐네디언',
          content: '다섯남자들이다 !',
          createdAt: '2026-11-09T05:42:00Z',
          replies: [
            commentJson(10, nickname: '한남자', content: 'hi~'),
            commentJson(11, nickname: '두남자', content: 'hello~'),
          ],
        ),
      ]),
    );

    expect(find.text('댓글 3개'), findsOneWidget);
    expect(find.text('캐네디언'), findsOneWidget);
    // 단 시각(UTC)을 휴대폰의 시간대로 (한국이면 11월 9일 14:42, 웹과 같은 모양)
    expect(
      find.text(formatDetailTime(DateTime.utc(2026, 11, 9, 5, 42))),
      findsOneWidget,
    );
    expect(find.text('다섯남자들이다 !'), findsOneWidget);
    // 답글은 댓글보다 14 들여 쓴다 (웹의 .comment-replies: 왼쪽 선 2와 그 안쪽 12)
    final parentLeft = tester.getTopLeft(find.text('캐네디언')).dx;
    expect(tester.getTopLeft(find.text('한남자')).dx - parentLeft, 14);
    // 받은 순서대로 (오래된 순)
    expect(
      tester.getTopLeft(find.text('hi~')).dy,
      lessThan(tester.getTopLeft(find.text('hello~')).dy),
    );
    // 더 받을 댓글이 없으면 "댓글 더 보기"가 없다
    expect(find.text('댓글 더 보기'), findsNothing);
  });

  testWidgets('지운 댓글은 흐린 안내 글만, 남은 답글은 그 아래에 (웹과 같은 글)', (tester) async {
    await showComments(
      tester,
      commentPageJson([
        commentJson(
          20,
          deletedMessage: '작성자에 의해 삭제된 댓글입니다.',
          replies: [commentJson(21, content: '저는 남아요')],
        ),
        commentJson(
          22,
          deletedMessage: '관리자에 의해 삭제된 댓글입니다.',
          replies: [commentJson(23)],
        ),
      ]),
    );

    // 지운 댓글은 세지 않는다: 남은 답글 둘
    expect(find.text('댓글 2개'), findsOneWidget);
    final message = tester.widget<Text>(find.text('작성자에 의해 삭제된 댓글입니다.'));
    expect(message.style?.color, AppColors.faded);
    expect(find.text('관리자에 의해 삭제된 댓글입니다.'), findsOneWidget);
    expect(find.text('저는 남아요'), findsOneWidget);
    // 지운 댓글의 닉네임 자리는 없다 (답글 둘의 닉네임만)
    expect(find.textContaining('댓글러'), findsNWidgets(2));
  });

  testWidgets('댓글이 없으면 "댓글 0개"와 웹처럼 "첫 댓글을 남겨 보세요.", 그 아래에 쓰기 칸 (JM-129)', (
    tester,
  ) async {
    await showComments(tester, commentPageJson([]));

    expect(find.text('댓글 0개'), findsOneWidget);
    expect(find.text('첫 댓글을 남겨 보세요.'), findsOneWidget);
    expect(find.text('아직 댓글이 없어요.'), findsNothing);
    expect(find.text('댓글 남기기'), findsOneWidget);
    // 안내는 쓰기 칸 위에 있다
    expect(
      tester.getBottomLeft(find.text('첫 댓글을 남겨 보세요.')).dy,
      lessThan(tester.getTopLeft(find.text('닉네임')).dy),
    );
  });

  testWidgets('받는 동안은 제목 "댓글"과 도는 표시, 받으면 "댓글 N개"', (tester) async {
    final held = Completer<http.Response>();
    await showComments(tester, null, held: held);

    expect(find.text('굴 좋아'), findsOneWidget);
    expect(find.text('댓글'), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsOneWidget);

    held.complete(jsonResponse(commentPageJson([commentJson(1)])));
    await tester.pumpAndSettle();
    expect(find.text('댓글 1개'), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsNothing);
  });

  testWidgets('"댓글 더 보기"를 누르면 다음 쪽을 받아 아래에 붙이고, 끝까지 받으면 감춘다', (tester) async {
    final firstPage = [
      for (var id = 1; id <= 20; id++) commentJson(id, content: '댓글 $id'),
    ];
    final server = await showComments(
      tester,
      commentPageJson(firstPage, nextCursor: 20, totalCount: 22),
    );
    // 그사이 하나가 더 달려서 서버는 23개라고 답한다
    server.answerJson(
      'GET /api/posts/203/comments?cursor=20',
      commentPageJson([
        commentJson(21, content: '댓글 21'),
        commentJson(22, content: '댓글 22'),
      ], totalCount: 23),
    );
    expect(find.text('댓글 22개'), findsOneWidget);
    expect(find.text('댓글 21'), findsNothing);

    await tester.tap(find.text('댓글 더 보기'));
    await tester.pumpAndSettle();

    expect(server.received, contains('GET /api/posts/203/comments?cursor=20'));
    expect(find.text('댓글 1'), findsOneWidget);
    expect(find.text('댓글 22'), findsOneWidget);
    expect(
      tester.getTopLeft(find.text('댓글 20')).dy,
      lessThan(tester.getTopLeft(find.text('댓글 21')).dy),
    );
    expect(find.text('댓글 23개'), findsOneWidget);
    expect(find.text('댓글 더 보기'), findsNothing);
  });

  testWidgets('다음 쪽을 받지 못하면 그 자리에 안내와 [다시 시도], 다시 받으면 붙인다', (tester) async {
    final server = await showComments(
      tester,
      commentPageJson([commentJson(1)], nextCursor: 1, totalCount: 2),
    );
    server.answerJson('GET /api/posts/203/comments?cursor=1', {
      'code': 'INTERNAL_ERROR',
    }, status: 500);

    await tester.tap(find.text('댓글 더 보기'));
    await tester.pumpAndSettle();
    expect(find.text('더 불러오지 못했어요.'), findsOneWidget);
    expect(find.text('댓글 더 보기'), findsNothing);
    expect(find.text('댓글러1'), findsOneWidget);

    server.answerJson(
      'GET /api/posts/203/comments?cursor=1',
      commentPageJson([commentJson(2, content: '둘째 댓글')], totalCount: 2),
    );
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(find.text('둘째 댓글'), findsOneWidget);
    expect(find.text('더 불러오지 못했어요.'), findsNothing);
  });

  testWidgets(
    '첫 쪽을 받지 못하면(댓글 API가 없는 옛 서버의 HTML 404도) 글은 두고 댓글 칸에만 안내와 [다시 시도]',
    (tester) async {
      // 지금(JM-128 배포 전)의 서버는 이 주소에 웹의 오류 화면을 준다
      final oldServer = http.Response(
        '<!DOCTYPE html><title>문제가 생겼어요 - 찍먹</title>',
        404,
        headers: {'content-type': 'text/html;charset=UTF-8'},
      );
      final held = Completer<http.Response>();
      final server = await showComments(tester, null, held: held);
      held.complete(oldServer);
      await tester.pumpAndSettle();

      expect(find.text('굴 좋아'), findsOneWidget);
      expect(find.text('댓글'), findsOneWidget);
      expect(find.text('댓글을 불러오지 못했어요.'), findsOneWidget);

      server.answerJson(
        'GET /api/posts/203/comments',
        commentPageJson([commentJson(5, content: '이제 보여요')]),
      );
      await tester.tap(find.text('다시 시도'));
      await tester.pumpAndSettle();
      expect(find.text('댓글 1개'), findsOneWidget);
      expect(find.text('이제 보여요'), findsOneWidget);
    },
  );

  testWidgets('당겨서 새로 고치면 첫 쪽부터 다시 받아 바꾸고, 그 전에 누른 "더 보기"의 늦은 답은 버린다', (
    tester,
  ) async {
    final server = await showComments(
      tester,
      commentPageJson(
        [commentJson(1, content: '처음 댓글')],
        nextCursor: 1,
        totalCount: 2,
      ),
    );
    final lateAnswer = Completer<http.Response>();
    server.held['GET /api/posts/203/comments?cursor=1'] = lateAnswer.future;
    await tester.tap(find.text('댓글 더 보기'));
    await tester.pump();
    expect(find.byType(CircularProgressIndicator), findsOneWidget);

    // 그사이 처음 댓글은 지워지고 새 댓글이 달렸다
    server.answerJson(
      'GET /api/posts/203/comments',
      commentPageJson([commentJson(3, content: '새 댓글')]),
    );
    await pullToRefresh(tester);
    expect(find.text('새 댓글'), findsOneWidget);
    expect(find.text('처음 댓글'), findsNothing);
    expect(find.text('댓글 1개'), findsOneWidget);

    // 새로 고치기 전에 보낸 "더 보기"의 답이 늦게 와도 붙이지 않는다
    lateAnswer.complete(
      jsonResponse(
        commentPageJson([commentJson(2, content: '늦은 둘째 댓글')], totalCount: 2),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('늦은 둘째 댓글'), findsNothing);
    expect(find.text('댓글 1개'), findsOneWidget);
  });

  // 아래 두 테스트는 한 쪽에 댓글 2개씩이라고 치고(서버는 20개씩), 새로 고치는 동안 "댓글 더 보기"를 누른다
  // 새로 고친 첫 쪽의 답을 붙잡아 두고 당긴 뒤, 그동안 "더 보기"를 누른다. 두 답을 돌려줄 Completer를 돌려준다
  Future<(Completer<http.Response>, Completer<http.Response>)>
  moreDuringRefresh(WidgetTester tester, FakeServer server, int cursor) async {
    final refreshed = Completer<http.Response>();
    server.held['GET /api/posts/203/comments'] = refreshed.future;
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    final more = Completer<http.Response>();
    server.held['GET /api/posts/203/comments?cursor=$cursor'] = more.future;
    await tester.tap(find.text('댓글 더 보기'));
    await tester.pump();
    return (refreshed, more);
  }

  testWidgets(
    '새로 고치는 동안 누른 "더 보기"는, 그사이 첫 쪽의 댓글이 지워져 첫 쪽이 끝나는 자리가 바뀌었으면 붙이지 않는다 (같은 댓글이 두 번 보이지 않게)',
    (tester) async {
      // 댓글 1 ~ 4 가운데 첫 쪽(1, 2)을 보고 있다
      final server = await showComments(
        tester,
        commentPageJson(
          [commentJson(1, content: '첫째 댓글'), commentJson(2, content: '둘째 댓글')],
          nextCursor: 2,
          totalCount: 4,
        ),
      );
      final (refreshed, more) = await moreDuringRefresh(tester, server, 2);

      // 그사이 댓글 1이 (답글 없이) 지워져, 새로 받은 첫 쪽은 2, 3이고 3에서 끝난다
      refreshed.complete(
        jsonResponse(
          commentPageJson(
            [
              commentJson(2, content: '둘째 댓글'),
              commentJson(3, content: '셋째 댓글'),
            ],
            nextCursor: 3,
            totalCount: 3,
          ),
        ),
      );
      await tester.pump();
      // 늦게 온 "더 보기"의 답(2 다음부터: 3, 4)을 붙이면 셋째 댓글이 두 번 보인다. 버리고 단추를 다시 보인다
      more.complete(
        jsonResponse(
          commentPageJson([
            commentJson(3, content: '셋째 댓글'),
            commentJson(4, content: '넷째 댓글'),
          ], totalCount: 3),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('첫째 댓글'), findsNothing);
      expect(find.text('셋째 댓글'), findsOneWidget);
      expect(find.text('넷째 댓글'), findsNothing);
      expect(find.text('댓글 3개'), findsOneWidget);

      // 다시 누르면 새 첫 쪽이 끝난 3 다음부터 받는다
      server.answerJson(
        'GET /api/posts/203/comments?cursor=3',
        commentPageJson([commentJson(4, content: '넷째 댓글')], totalCount: 3),
      );
      await tester.tap(find.text('댓글 더 보기'));
      await tester.pumpAndSettle();
      expect(find.text('셋째 댓글'), findsOneWidget);
      expect(find.text('넷째 댓글'), findsOneWidget);
      expect(find.text('댓글 더 보기'), findsNothing);
    },
  );

  testWidgets(
    '여러 쪽을 본 뒤 새로 고치는 동안 누른 "더 보기"는, 첫 쪽으로 돌아간 목록에 붙이지 않는다 (사이의 댓글을 건너뛰지 않게)',
    (tester) async {
      // 댓글 1 ~ 6 가운데 둘째 쪽까지(1 ~ 4) 보고 있다
      final server = await showComments(
        tester,
        commentPageJson(
          [commentJson(1, content: '첫째 댓글'), commentJson(2, content: '둘째 댓글')],
          nextCursor: 2,
          totalCount: 6,
        ),
      );
      server.answerJson(
        'GET /api/posts/203/comments?cursor=2',
        commentPageJson(
          [commentJson(3, content: '셋째 댓글'), commentJson(4, content: '넷째 댓글')],
          nextCursor: 4,
          totalCount: 6,
        ),
      );
      await tester.tap(find.text('댓글 더 보기'));
      await tester.pumpAndSettle();
      expect(find.text('넷째 댓글'), findsOneWidget);

      final (refreshed, more) = await moreDuringRefresh(tester, server, 4);

      // 새로 고치면 목록은 첫 쪽(1, 2)으로 돌아간다
      refreshed.complete(
        jsonResponse(
          commentPageJson(
            [
              commentJson(1, content: '첫째 댓글'),
              commentJson(2, content: '둘째 댓글'),
            ],
            nextCursor: 2,
            totalCount: 6,
          ),
        ),
      );
      await tester.pump();
      // 늦게 온 "더 보기"의 답(4 다음부터: 5, 6)을 붙이면 3, 4를 건너뛰고, 끝까지 받았다고 보아 단추도 사라진다
      more.complete(
        jsonResponse(
          commentPageJson([
            commentJson(5, content: '다섯째 댓글'),
            commentJson(6, content: '여섯째 댓글'),
          ], totalCount: 6),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('둘째 댓글'), findsOneWidget);
      expect(find.text('셋째 댓글'), findsNothing);
      expect(find.text('다섯째 댓글'), findsNothing);
      expect(find.text('댓글 더 보기'), findsOneWidget);
    },
  );

  testWidgets('화면을 나간 뒤에 온 댓글의 답(첫 쪽, 더 보기)은 그리지 않고 오류도 내지 않는다', (
    tester,
  ) async {
    // 첫 쪽의 답을 붙잡아 둔 채 화면을 나간다
    final firstPage = Completer<http.Response>();
    await showComments(tester, null, held: firstPage);
    await tester.pumpWidget(const SizedBox());
    firstPage.complete(jsonResponse(commentPageJson([commentJson(1)])));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);

    // "더 보기"의 답을 붙잡아 둔 채 화면을 나간다
    final server = await showComments(
      tester,
      commentPageJson([commentJson(1)], nextCursor: 1, totalCount: 2),
    );
    final more = Completer<http.Response>();
    server.held['GET /api/posts/203/comments?cursor=1'] = more.future;
    await tester.tap(find.text('댓글 더 보기'));
    await tester.pump();
    await tester.pumpWidget(const SizedBox());
    more.complete(
      jsonResponse(commentPageJson([commentJson(2)], totalCount: 2)),
    );
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });

  testWidgets('200이어도 JSON이 아니면(와이파이 로그인 화면 같은 것) 글은 두고 댓글 칸에만 안내', (
    tester,
  ) async {
    final held = Completer<http.Response>();
    await showComments(tester, null, held: held);
    held.complete(
      http.Response(
        '<!DOCTYPE html><title>Wi-Fi login</title>',
        200,
        headers: {'content-type': 'text/html'},
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('굴 좋아'), findsOneWidget);
    expect(find.text('댓글을 불러오지 못했어요.'), findsOneWidget);
  });

  testWidgets('새로 고칠 때 댓글만 받지 못해도 보던 댓글을 두고 한 번 알린다', (tester) async {
    final server = await showComments(
      tester,
      commentPageJson([commentJson(1, content: '보던 댓글')]),
    );
    server.answerJson('GET /api/posts/203/comments', {
      'code': 'INTERNAL_ERROR',
    }, status: 500);

    await pullToRefresh(tester);
    expect(find.text('보던 댓글'), findsOneWidget);
    expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsOneWidget);
    expect(find.text('댓글을 불러오지 못했어요.'), findsNothing);

    // 알림이 저절로 닫힐 때까지 넘긴다
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
  });

  testWidgets('긴 닉네임과 줄바꿈, 끊을 곳이 없는 긴 글도 좁은 화면에서 넘치지 않는다', (tester) async {
    await showComments(
      tester,
      commentPageJson([
        commentJson(1, nickname: '닉네임이아주아주길어서스무자를다채운', content: '첫 줄\n둘째 줄'),
        commentJson(
          2,
          content: 'https://jjikmuk.com/posts/1234567890abcdefghijklmnopqrstuvwxyz0123456789',
        ),
      ]),
      size: const Size(320, 4000),
    );

    expect(tester.takeException(), isNull);
    // 쓴 사람이 넣은 줄바꿈을 그대로 둔다
    expect(find.text('첫 줄\n둘째 줄'), findsOneWidget);
    // 긴 글은 칸 안에서 줄을 바꾼다 (화면 폭 320에서 양옆 16씩 띄운 288 안)
    final long = tester.getRect(find.textContaining('https://jjikmuk.com'));
    expect(long.right, lessThanOrEqualTo(320 - 16));
    expect(long.height, greaterThan(30));
  });
}
