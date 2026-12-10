import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/home_page.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/notice_pages.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 가짜 서버로 첫 화면의 아래 탭 막대를 본다 (JM-134): 탭마다 처음 열 때만 받기, 탭을 오가도 남는 상태, 안드로이드의 뒤로 단추
// 넷째 탭 마이페이지는 JM-136
void main() {
  // 글 상세가 읽는 휴대폰의 좋아요 기록을 테스트마다 비운다 (JM-127)
  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  const feedKey = 'GET /api/posts?page=1';
  const noticesKey = 'GET /api/notices?page=1';
  const feedbacksKey = 'GET /api/feedbacks?page=1';

  // 피드(글 셋), 공지 하나, 피드백 하나
  FakeServer serverWithBoards() {
    final server = FakeServer();
    server.answerJson(
      feedKey,
      feedPageJson([feedPostJson(3), feedPostJson(2), feedPostJson(1)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson(
      noticesKey,
      noticePageJson([noticeRowJson(1, title: '첫 공지')]),
    );
    server.answerJson('GET /api/notices/1', noticeJson(1));
    server.answers['POST /api/notices/1/app-view'] = http.Response('', 204);
    server.answerJson(
      feedbacksKey,
      feedbackPageJson([feedbackRowJson(1, title: '첫 피드백')]),
    );
    return server;
  }

  Future<void> showHome(WidgetTester tester, FakeServer server) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(
      MaterialApp(
        home: HomePage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pumpAndSettle();
  }

  // 아래 탭 막대에서 그 이름의 탭을 누른다
  Future<void> tapTab(WidgetTester tester, String label) async {
    await tester.tap(
      find.descendant(
        of: find.byType(NavigationBar),
        matching: find.text(label),
      ),
    );
    await tester.pumpAndSettle();
  }

  // 공지 목록의 "[안내] 첫 공지" 줄 (낱말 가운데에서 줄을 바꾸지 않게 보이지 않는 글자가 들어 있다)
  final firstNotice = find.text(keepWords('[안내] 첫 공지'));
  // 피드 카드 (가짜 서버의 글 3의 닉네임). 숨은 탭의 것은 찾지 않는다
  final feedCard = find.text('찍먹러3');

  // 운영체제가 안드로이드의 뒤로 단추를 알릴 때와 같은 신호를 보낸다
  Future<void> pressBack(WidgetTester tester) async {
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
  }

  testWidgets(
    '탭 막대: 피드, 공지, 피드백, 마이페이지. 처음에는 피드만 받고, 공지와 피드백은 처음 누를 때 받는다. 탭을 오가도 다시 받지 않는다',
    (tester) async {
      final server = serverWithBoards();
      await showHome(tester, server);

      final bar = find.byType(NavigationBar);
      for (final label in ['피드', '공지', '피드백', '마이페이지']) {
        expect(
          find.descendant(of: bar, matching: find.text(label)),
          findsOneWidget,
        );
      }
      expect(feedCard, findsOneWidget);
      expect(server.received, [feedKey, 'GET /api/posts?page=2']);

      await tapTab(tester, '공지');
      expect(firstNotice, findsOneWidget);
      expect(feedCard, findsNothing);
      expect(server.received.last, noticesKey);

      await tapTab(tester, '피드백');
      expect(find.textContaining('첫 피드백', findRichText: true), findsOneWidget);
      expect(firstNotice, findsNothing);
      expect(server.received.last, feedbacksKey);

      // 피드로 돌아갔다가 공지로 가도 받아 둔 목록 그대로 (다시 받지 않는다)
      await tapTab(tester, '피드');
      expect(feedCard, findsOneWidget);
      await tapTab(tester, '공지');
      expect(firstNotice, findsOneWidget);
      expect(server.received, [
        feedKey,
        'GET /api/posts?page=2',
        noticesKey,
        feedbacksKey,
      ]);

      // 마이페이지 (JM-136): 로그인하지 않았으면 로그인 칸. 서버에는 아무것도 묻지 않는다
      await tapTab(tester, '마이페이지');
      expect(
        find.descendant(of: find.byType(AppBar), matching: find.text('마이페이지')),
        findsOneWidget,
      );
      expect(find.text('처음이세요?'), findsOneWidget);
      expect(server.received.length, 4);
    },
  );

  // 다른 앱에 갔다가 돌아오는 순서 (resumed → inactive → hidden → paused → hidden → inactive → resumed)
  void leaveAndComeBack(WidgetTester tester) {
    for (final state in [
      AppLifecycleState.inactive,
      AppLifecycleState.hidden,
      AppLifecycleState.paused,
      AppLifecycleState.hidden,
      AppLifecycleState.inactive,
      AppLifecycleState.resumed,
    ]) {
      tester.binding.handleAppLifecycleStateChanged(state);
    }
  }

  testWidgets(
    '앱으로 돌아오면 로그인을 서버에 다시 묻는다 (JM-136). 끝났으면 마이페이지에 알림, 로그인하지 않았으면 묻지 않는다',
    (tester) async {
      const meKey = 'GET /api/me';
      final server = serverWithBoards();
      final session = LoginSession(
        user: LoginUser(token: 'a' * 64, nickname: '앱회원'),
      );
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: session,
      );
      await tester.pumpWidget(
        MaterialApp(
          home: HomePage(api: api, picker: FakePicker()),
        ),
      );
      await tester.pumpAndSettle();
      // 그 서버에 로그인을 물은 수 (피드는 첫 화면이 차지 않으면 다음 쪽도 받으므로 따로 센다)
      int asked() => server.received.where((key) => key == meKey).length;
      expect(asked(), 0);

      // 1. 그사이 웹에서 "다른 기기 모두 로그아웃"을 했다: 돌아오면 묻고, 끝났으니 로그인을 지운다
      server.answers[meKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      leaveAndComeBack(tester);
      await tester.pumpAndSettle();
      expect(asked(), 1);
      expect(
        server
            .requests[server.received.indexOf(meKey)]
            .headers['Authorization'],
        'Bearer ${'a' * 64}',
      );
      expect(session.loggedIn, isFalse);
      await tapTab(tester, '마이페이지');
      expect(find.text('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);

      // 2. 로그인하지 않은 채 또 돌아온다: 묻지 않는다
      leaveAndComeBack(tester);
      await tester.pumpAndSettle();
      expect(asked(), 1);
    },
  );

  testWidgets('로그인했으면 마이페이지 탭에 돌아올 때마다 내 글을 조용히 다시 받는다 (JM-140)', (
    tester,
  ) async {
    const myPostsKey = 'GET /api/me/posts?page=1';
    final server = serverWithBoards();
    server.answerJson(myPostsKey, feedPageJson([feedPostJson(12)]));
    server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: 'a' * 64, nickname: '앱회원'),
      ),
    );
    await tester.pumpWidget(
      MaterialApp(
        home: HomePage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pumpAndSettle();
    int myPosts() => server.received.where((key) => key == myPostsKey).length;
    expect(myPosts(), 0);

    await tapTab(tester, '마이페이지');
    expect(myPosts(), 1);
    expect(find.text('찍먹러12'), findsOneWidget);
    await tapTab(tester, '피드');
    expect(myPosts(), 1);
    await tapTab(tester, '마이페이지');
    expect(myPosts(), 2);
  });

  testWidgets('안드로이드의 뒤로 단추: 공지 탭이면 피드 탭으로 가고, 피드 탭에서는 막지 않는다 (앱이 닫힌다)', (
    tester,
  ) async {
    // 앱을 닫으라는 신호(SystemNavigator.pop)를 받아 적는다
    final closed = <String>[];
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      SystemChannels.platform,
      (call) async {
        if (call.method == 'SystemNavigator.pop') {
          closed.add(call.method);
        }
        return null;
      },
    );
    addTearDown(
      () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        SystemChannels.platform,
        null,
      ),
    );
    final server = serverWithBoards();
    await showHome(tester, server);
    await tapTab(tester, '공지');

    await pressBack(tester);
    expect(feedCard, findsOneWidget);
    expect(firstNotice, findsNothing);
    expect(closed, isEmpty);

    await pressBack(tester);
    expect(closed, ['SystemNavigator.pop']);
  });

  testWidgets('공지를 열면 상세가 탭 막대를 덮고, 뒤로 단추를 누르면 피드 탭이 아니라 공지 목록으로 돌아온다', (
    tester,
  ) async {
    final server = serverWithBoards();
    await showHome(tester, server);
    await tapTab(tester, '공지');

    await tester.tap(firstNotice);
    await tester.pumpAndSettle();
    expect(find.byType(NoticeDetailPage), findsOneWidget);
    expect(find.byType(NavigationBar), findsNothing);

    await pressBack(tester);
    expect(find.byType(NoticeDetailPage), findsNothing);
    expect(find.byType(NavigationBar), findsOneWidget);
    expect(firstNotice, findsOneWidget);
    expect(feedCard, findsNothing);
  });

  testWidgets(
    '피드 검색 막대를 연 채 공지 탭으로 가면 자판이 내려가고, 뒤로 단추는 피드 탭으로 가며 검색 막대는 그대로다',
    (tester) async {
      final server = serverWithBoards();
      await showHome(tester, server);
      await tester.tap(find.byTooltip('검색'));
      await tester.pumpAndSettle();
      expect(find.byType(TextField), findsOneWidget);
      expect(tester.testTextInput.isVisible, isTrue);

      await tapTab(tester, '공지');
      // 숨은 피드의 검색 칸은 보이지 않고 자판도 받지 않는다
      expect(find.byType(TextField), findsNothing);
      expect(tester.testTextInput.isVisible, isFalse);

      // 공지 탭의 뒤로 단추: 검색을 닫지 않고 피드 탭으로
      await pressBack(tester);
      expect(find.byType(TextField), findsOneWidget);
      expect(firstNotice, findsNothing);

      // 피드 탭에서 한 번 더 누르면 이번에는 검색을 닫는다 (피드만 있을 때와 같다)
      await pressBack(tester);
      expect(find.byType(TextField), findsNothing);
      expect(feedCard, findsOneWidget);
    },
  );

  testWidgets('당겨서 새로 고치다 다른 탭으로 가면, 받지 못해도 그 탭 위에 알림을 띄우지 않는다 (JM-134 검토)', (
    tester,
  ) async {
    const failed = '새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.';
    final server = serverWithBoards();
    await showHome(tester, server);
    await tapTab(tester, '공지');
    // 아래 탭 막대의 그 이름을 누르고, 탭이 바뀌는 만큼만 화면을 넘긴다 (당김 표시가 돌고 있어 다 끝나기를 기다리지 않는다)
    Future<void> switchTab(String label) async {
      await tester.tap(
        find.descendant(
          of: find.byType(NavigationBar),
          matching: find.text(label),
        ),
      );
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 300));
    }

    // 1. 공지 목록을 당긴 채 피드 탭으로 간다. 그 뒤에 서버가 답하지 못한다
    final notices = Completer<http.Response>();
    server.held[noticesKey] = notices.future;
    tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    await switchTab('피드');
    notices.complete(http.Response('', 500));
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    expect(find.text(failed), findsNothing);
    expect(feedCard, findsOneWidget);

    // 2. 피드도 같다: 당긴 채 공지 탭으로 가면 피드의 실패를 알리지 않는다
    final feed = Completer<http.Response>();
    server.held[feedKey] = feed.future;
    tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    await switchTab('공지');
    feed.complete(http.Response('', 500));
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    expect(find.text(failed), findsNothing);
    expect(firstNotice, findsOneWidget);
    await tester.pumpAndSettle();

    // 3. 보이는 탭에서 실패하면 알린다 (피드백 탭에서 당긴 채 그대로)
    await tapTab(tester, '피드백');
    server.answers[feedbacksKey] = http.Response('', 500);
    final refreshed = tester
        .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
        .show();
    await tester.pumpAndSettle();
    await refreshed;
    expect(find.text(failed), findsOneWidget);
  });
}
