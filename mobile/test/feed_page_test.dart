import 'dart:async';

import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:jjikmuk/formats.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

// 가짜 서버로 카드, 다음 쪽 받기, 거르기, 새로 고침, 글 열기를 본다 (JM-90, 기획서 19.1절, 19.2절)
void main() {
  // 가짜 서버를 부르는 피드 화면을 그리고 첫 답을 기다린다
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
    // 글이 적어 화면이 차지 않으므로 2쪽까지 받고, 빈 목록이라 끝 표시
    expect(server.received, ['GET /api/posts?page=1', 'GET /api/posts?page=2']);
    expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);
  });

  // 카드 둘째 줄 (JM-124). 가짜 서버의 글은 따로 정하지 않으면 2026-11-28T08:24:58Z에 올린 글이다
  final cardDateText = formatCardDate(
    DateTime.utc(2026, 11, 28, 8, 24, 58),
    DateTime.now(),
  );
  final cardDate = find.text(cardDateText);

  // 숫자 칸을 화면 읽기 프로그램이 읽을 글(Semantics의 label)로 찾는다
  Finder statsLabeled(String label) {
    return find.byWidgetPredicate(
      (widget) => widget is Semantics && widget.properties.label == label,
    );
  }

  // 숫자 칸에 보이는 숫자들 (왼쪽부터). 아이콘과 띄우는 칸은 글 안에서 자리 표시 글자(U+FFFC)가 되므로 그 글자로 나눈다
  // 아이콘도 안에서 RichText로 그려져서, 맨 바깥의 RichText가 숫자 글이다
  List<String> visibleNumbers(WidgetTester tester, Finder stats) {
    final text = tester
        .widget<RichText>(
          find.descendant(of: stats, matching: find.byType(RichText)).first,
        )
        .text
        .toPlainText();
    return text
        .split(String.fromCharCode(PlaceholderSpan.placeholderCodeUnit))
        .where((part) => part.isNotEmpty)
        .toList();
  }

  // 글 하나만 있는 피드를 보여 준다 (2쪽은 빈 목록)
  Future<void> showOnePost(
    WidgetTester tester,
    Map<String, dynamic> post,
  ) async {
    final server = FakeServer();
    server.answerJson('GET /api/posts?page=1', feedPageJson([post]));
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);
  }

  testWidgets('카드 둘째 줄: 왼쪽에 좋아요, 댓글, 조회수, 오른쪽 끝에 날짜 (JM-124)', (tester) async {
    // 화면 읽기 프로그램이 카드를 어떻게 읽는지도 본다
    final semantics = tester.ensureSemantics();
    await showOnePost(
      tester,
      feedPostJson(5, likes: 3, comments: 1, views: 27),
    );

    final card = find.byType(FeedCard);
    final stats = statsLabeled('좋아요 3, 댓글 1, 조회 27');
    expect(stats, findsOneWidget);
    // 보이는 것: 하트, 말풍선, 눈 아이콘이 이 순서로 놓이고, 숫자도 같은 순서(좋아요, 댓글, 조회수)로 아이콘 뒤에 붙는다
    final heart = tester.getTopLeft(find.byIcon(Icons.favorite_border)).dx;
    final bubble = tester.getTopLeft(find.byIcon(Icons.chat_bubble_outline)).dx;
    final eye = tester.getTopLeft(find.byIcon(Icons.visibility_outlined)).dx;
    expect(heart < bubble && bubble < eye, isTrue);
    expect(visibleNumbers(tester, stats), ['3', '1', '27']);
    // 숫자는 카드의 왼쪽 끝에서 시작하고, 날짜는 카드의 오른쪽 끝에서 끝난다. 둘은 같은 줄이다
    expect(tester.getTopLeft(stats).dx, tester.getTopLeft(card).dx);
    expect(tester.getTopRight(cardDate).dx, tester.getTopRight(card).dx);
    expect(
      tester.getCenter(stats).dy,
      moreOrLessEquals(tester.getCenter(cardDate).dy, epsilon: 1),
    );
    // 화면 읽기 프로그램은 카드를 닉네임, 칼로리, 숫자, 날짜 순서로 읽는다 (아이콘 옆의 숫자를 따로 읽지 않는다)
    expect(
      tester.getSemantics(card).label,
      '찍먹러5\n650 kcal\n좋아요 3, 댓글 1, 조회 27\n$cardDateText',
    );
    semantics.dispose();
  });

  testWidgets('칸이 모자라면 숫자 쪽을 작게 그려 세 숫자를 모두 보이고, 날짜는 그대로 둔다 (JM-124)', (
    tester,
  ) async {
    // 아이폰 18 Pro의 화면(402 x 874)이라 카드 폭은 118이다
    tester.view.physicalSize = const Size(1206, 2622);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    // 지난해 글은 날짜가 25.12.31처럼 길다 (2027년이 되면 2026년의 글이 모두 이렇다). 숫자도 아주 크게
    final now = DateTime.now();
    final lastYear = DateTime.utc(now.year - 1, 12, 31, 3);
    await showOnePost(
      tester,
      feedPostJson(
        5,
        likes: 12345,
        comments: 6789,
        views: 1234567,
        createdAt: lastYear.toIso8601String(),
      ),
    );

    // 줄이 넘쳤으면 플러터가 오류를 낸다
    expect(tester.takeException(), isNull);
    // 날짜는 줄이지 않고 카드의 오른쪽 끝까지 다 보인다
    final card = find.byType(FeedCard);
    final date = find.text(formatCardDate(lastYear, now));
    expect(tester.getTopRight(date).dx, tester.getTopRight(card).dx);
    // 세 숫자가 모두 보이고(…로 줄이지 않는다), 숫자 글의 원래 폭이 칸보다 넓어 칸에 맞게 줄여 그렸다
    final stats = statsLabeled('좋아요 12345, 댓글 6789, 조회 1234567');
    expect(visibleNumbers(tester, stats), ['12345', '6789', '1234567']);
    final numbers = find
        .descendant(of: stats, matching: find.byType(RichText))
        .first;
    final paragraph = tester.renderObject<RenderParagraph>(numbers);
    expect(paragraph.size.width, greaterThan(tester.getSize(stats).width));
    // 줄여 그린 숫자 글은 날짜 앞에서 끝난다 (getRect는 줄인 뒤의 화면 자리)
    expect(
      tester.getRect(numbers).right,
      lessThanOrEqualTo(tester.getTopLeft(date).dx),
    );
  });

  testWidgets('서버가 숫자를 보내지 않으면(JM-124 배포 전) 둘째 줄에 날짜만 보인다', (tester) async {
    final old = feedPostJson(5);
    old.remove('likeCount');
    old.remove('commentCount');
    old.remove('viewCount');
    await showOnePost(tester, old);

    expect(find.byIcon(Icons.favorite_border), findsNothing);
    expect(
      tester.getTopRight(cardDate).dx,
      tester.getTopRight(find.byType(FeedCard)).dx,
    );
  });

  testWidgets('다음 쪽에 또 온 글은 한 번만 보이고, 빈 쪽을 받으면 그만 받는다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(10), feedPostJson(9), feedPostJson(8)]),
    );
    // 1쪽을 받은 뒤 새 글이 두 개 올라와서 8번이 2쪽으로 밀려 또 온 경우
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
      // 1쪽은 24개: 100번부터 77번까지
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

    // 아래로 끝까지 내린다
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

    // 그사이 6번이 올라오고 4번이 지워졌다
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(6), feedPostJson(5)]),
    );
    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(find.text('찍먹러4'), findsNothing);
    // 6번이 5번보다 왼쪽(같은 줄의 앞 칸)에 있다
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
    // 첫 2쪽 요청의 답은 붙잡아 두고, 새로 고침(두 번째 1쪽 요청)은 실패시킨다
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
    // 1쪽을 그리고 나면 목록이 짧아 2쪽을 묻는다 (답은 붙잡혀 있다)
    await tester.pump();
    await tester.pump();
    expect(page2Calls, 1);

    // 당겨서 새로 고치지만 실패한다 → 버린 2쪽을 다시 받아 끝까지 간다
    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(page1Calls, 2);
    expect(page2Calls, 2);
    expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);

    // 붙잡혀 있던 첫 2쪽 답은 늦게 와도 버린다 (새로 고치기 전에 보낸 요청)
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
