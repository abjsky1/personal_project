import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

//  [피드 화면 테스트] 가짜 서버로 카드, 다음 쪽 받기, 거르기, 새로 고침, 글 열기를 본다 (JM-90, 기획서 19.1절, 19.2절)
//  [새 문법] testWidgets와 WidgetTester : 화면을 테스트 안에서 그려 보고 누르는 테스트. pumpAndSettle은 그릴 것(움직임, 바뀐 화면)이 더 없을 때까지 화면을 거듭 그린다. 가짜 서버(MockClient)는 기다림 없이 답해서 그사이에 답이 온다
//  [새 문법] find와 findsOneWidget : 화면에서 위젯을 찾고, 몇 개 있어야 하는지 본다
void main() {
  //  [피드 띄우기] 가짜 서버를 부르는 피드 화면을 그리고 첫 답을 기다린다
  Future<void> showFeed(WidgetTester tester, FakeServer server) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(MaterialApp(home: FeedPage(api: api)));
    await tester.pumpAndSettle();
  }

  testWidgets('카드: 끝난 글은 칼로리, 분석 중인 글은 "분석 중", 가린 사진은 안내', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([
        feedPostJson(3, kcal: 1500.4),
        feedPostJson(2, status: 'PENDING', kcal: null),
        feedPostJson(1, status: 'NOT_FOOD', kcal: null, photoHeld: true),
      ]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);

    expect(find.text('찍먹러3'), findsOneWidget);
    expect(find.text('1,500 kcal'), findsOneWidget);
    expect(find.text('분석 중'), findsOneWidget);
    expect(find.text(keepWords('관리자가 사진을 검토 중입니다')), findsOneWidget);
    //  글이 적어 화면이 차지 않으므로 2쪽까지 받고, 빈 목록이라 끝 표시
    expect(server.received, ['GET /api/posts?page=1', 'GET /api/posts?page=2']);
    expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);
  });

  testWidgets('다음 쪽에 또 온 글은 한 번만 보이고, 빈 쪽을 받으면 그만 받는다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(10), feedPostJson(9), feedPostJson(8)]),
    );
    //  1쪽을 받은 뒤 새 글이 두 개 올라와서 8번이 2쪽으로 밀려 또 온 경우
    server.answerJson(
      'GET /api/posts?page=2',
      feedPageJson([feedPostJson(8), feedPostJson(7)], page: 2),
    );
    server.answerJson('GET /api/posts?page=3', feedPageJson([], page: 3));
    await showFeed(tester, server);

    expect(find.text('찍먹러8'), findsOneWidget);
    expect(find.text('찍먹러7'), findsOneWidget);
    expect(server.received, [
      'GET /api/posts?page=1',
      'GET /api/posts?page=2',
      'GET /api/posts?page=3',
    ]);
  });

  testWidgets('글이 많으면 아래 끝에 가까워질 때 다음 쪽을 받는다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      //  [새 문법] List.generate : 개수만큼 함수를 불러 목록을 만든다 (24개: 100번부터 77번까지)
      feedPageJson(
        List.generate(24, (index) => feedPostJson(100 - index)),
        totalPages: 2,
      ),
    );
    server.answerJson(
      'GET /api/posts?page=2',
      feedPageJson([feedPostJson(76)], page: 2, totalPages: 2),
    );
    server.answerJson('GET /api/posts?page=3', feedPageJson([], page: 3));
    await showFeed(tester, server);
    expect(server.received, ['GET /api/posts?page=1']);

    //  아래로 끝까지 내린다
    await tester.drag(find.byType(ListView), const Offset(0, -3000));
    await tester.pumpAndSettle();
    expect(server.received, contains('GET /api/posts?page=2'));
  });

  testWidgets('첫 쪽을 받지 못하면 안내와 다시 시도, 누르면 다시 받는다', (tester) async {
    final server = FakeServer();
    server.answers['GET /api/posts?page=1'] = http.Response('', 500);
    await showFeed(tester, server);
    expect(find.text('피드를 불러오지 못했어요.'), findsOneWidget);

    server.answerJson('GET /api/posts?page=1', feedPageJson([feedPostJson(5)]));
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(find.text('찍먹러5'), findsOneWidget);
  });

  testWidgets('위에서 당기면 1쪽부터 다시 받아 목록을 바꾼다 (새 글이 맨 앞, 지운 글은 빠짐)', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(5), feedPostJson(4)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);
    expect(find.text('찍먹러4'), findsOneWidget);

    //  그사이 6번이 올라오고 4번이 지워졌다
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(6), feedPostJson(5)]),
    );
    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(find.text('찍먹러4'), findsNothing);
    //  6번이 5번보다 왼쪽(같은 줄의 앞 칸)에 있다
    expect(
      tester.getTopLeft(find.text('찍먹러6')).dx,
      lessThan(tester.getTopLeft(find.text('찍먹러5')).dx),
    );
    expect(
      server.received.where((key) => key == 'GET /api/posts?page=1').length,
      2,
    );
  });

  testWidgets('다음 쪽을 받는 중에 새로 고침이 실패해도, 버린 쪽을 다시 받는다 (목록이 짧아 내릴 수 없을 때)', (
    tester,
  ) async {
    //  첫 2쪽 요청의 답은 붙잡아 두고, 새로 고침(두 번째 1쪽 요청)은 실패시킨다
    //  [새 문법] Completer : 나중에 값을 넣을 Future를 만든다. complete를 부를 때까지 기다리는 Future가 된다
    final heldPage2 = Completer<http.Response>();
    var page1Calls = 0;
    var page2Calls = 0;
    final client = MockClient((request) async {
      if (request.url.queryParameters['page'] == '1') {
        page1Calls++;
        if (page1Calls == 1) {
          return jsonResponse(feedPageJson([feedPostJson(5)]));
        } else {
          return http.Response('', 500);
        }
      } else {
        page2Calls++;
        if (page2Calls == 1) {
          return heldPage2.future;
        } else {
          return jsonResponse(feedPageJson([], page: 2));
        }
      }
    });
    final api = ApiClient(baseUrl: 'https://test', client: client);
    await tester.pumpWidget(MaterialApp(home: FeedPage(api: api)));
    //  1쪽을 그리고 나면 목록이 짧아 2쪽을 묻는다 (답은 붙잡혀 있다)
    await tester.pump();
    await tester.pump();
    expect(page2Calls, 1);

    //  당겨서 새로 고치지만 실패한다 → 버린 2쪽을 다시 받아 끝까지 간다
    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(page1Calls, 2);
    expect(page2Calls, 2);
    expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);

    //  붙잡혀 있던 첫 2쪽 답은 늦게 와도 버린다 (새로 고치기 전에 보낸 요청)
    heldPage2.complete(jsonResponse(feedPageJson([feedPostJson(4)], page: 2)));
    await tester.pumpAndSettle();
    expect(find.text('찍먹러4'), findsNothing);
  });

  testWidgets('카드를 누르면 글 상세로 가고, 앱 조회 기록을 보낸다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(203)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    await showFeed(tester, server);

    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();
    expect(find.text('굴 좋아'), findsOneWidget);
    expect(server.received, contains('POST /api/posts/203/app-view'));
  });
}
