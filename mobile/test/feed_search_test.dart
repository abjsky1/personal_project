import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:jjikmuk/filter_sheet.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 가짜 서버로 검색 칸, 결과 줄, 필터 판, 필터 단추의 수를 본다 (JM-123)
void main() {
  // 글 상세가 읽는 휴대폰의 좋아요 기록을 테스트마다 비운다 (JM-127)
  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  // 조건 없는 피드 1쪽(글 셋)과 2쪽(빈 목록), 태그 목록
  FakeServer serverWithFeed() {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(3), feedPostJson(2), feedPostJson(1)]),
    );
    server.answerJson(
      'GET /api/posts?page=2',
      feedPageJson([], page: 2, total: 3),
    );
    server.answerJson('GET /api/tags', tagsJson());
    return server;
  }

  Future<void> showFeed(WidgetTester tester, FakeServer server) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(
      MaterialApp(
        home: FeedPage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pumpAndSettle();
  }

  // 위 막대의 돋보기를 눌러 검색 칸을 열고(이미 열려 있으면 그대로), 글자를 쓰고 [찾기]를 누른다
  Future<void> search(WidgetTester tester, String text) async {
    if (find.byType(TextField).evaluate().isEmpty) {
      await tester.tap(find.byTooltip('검색'));
      await tester.pumpAndSettle();
    }
    await tester.enterText(find.byType(TextField), text);
    await tester.tap(find.text('찾기'));
    await tester.pumpAndSettle();
  }

  // 위 막대의 필터 단추를 눌러 판을 연다 (고른 조건이 있으면 단추의 이름이 "필터 (N개 고름)")
  Future<void> openFilter(WidgetTester tester, {String tooltip = '필터'}) async {
    await tester.tap(find.byTooltip(tooltip));
    await tester.pumpAndSettle();
  }

  // 칼로리 막대의 손잡이를 끄는 대신 막대가 받는 값(onChanged)을 바로 넣는다 (손가락으로 200 단위를 맞추는 것과 같은 값)
  Future<void> slide(WidgetTester tester, double start, double end) async {
    tester.widget<RangeSlider>(find.byType(RangeSlider)).onChanged!(
      RangeValues(start, end),
    );
    await tester.pump();
  }

  testWidgets('찾으면 검색어로 1쪽부터 받고 결과 줄이 나온다. 전체 보기를 누르면 피드로 돌아간다', (
    tester,
  ) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&q=치킨',
      feedPageJson([feedPostJson(10), feedPostJson(11)], total: 2),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨',
      feedPageJson([], page: 2, total: 2),
    );
    await showFeed(tester, server);

    await search(tester, '치킨');
    expect(server.received, contains('GET /api/posts?page=1&q=치킨'));
    expect(find.text("'치킨' 검색 결과 2개"), findsOneWidget);
    expect(find.text('찍먹러10'), findsOneWidget);
    expect(find.text('찍먹러1'), findsNothing);

    await tester.tap(find.text('전체 보기'));
    await tester.pumpAndSettle();
    expect(find.text('찍먹러1'), findsOneWidget);
    expect(find.text('찍먹러10'), findsNothing);
    expect(find.textContaining('검색 결과'), findsNothing);
    // 위 막대도 제목으로 돌아간다 (검색 칸이 닫힌다)
    expect(find.byType(TextField), findsNothing);
    expect(find.text('찍먹'), findsOneWidget);
  });

  testWidgets('검색 막대의 뒤로 화살표를 누르면 검색어만 지우고, 고른 필터는 남긴다', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&tag=SPICY',
      feedPageJson([feedPostJson(20), feedPostJson(21)], total: 2),
    );
    server.answerJson(
      'GET /api/posts?page=2&tag=SPICY',
      feedPageJson([], page: 2, total: 2),
    );
    server.answerJson(
      'GET /api/posts?page=1&q=치킨&tag=SPICY',
      feedPageJson([feedPostJson(21)], total: 1),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨&tag=SPICY',
      feedPageJson([], page: 2, total: 1),
    );
    await showFeed(tester, server);
    // 1. 매움을 걸고, 치킨으로 찾는다
    await tester.tap(find.byTooltip('필터'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('매움'));
    await tester.pump();
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    await search(tester, '치킨');
    expect(find.text("'치킨' 검색 결과 1개 (필터: 매움)"), findsOneWidget);

    // 2. 뒤로 화살표: 제목 막대로 돌아가고, 매움만 걸린 결과
    await tester.tap(find.byTooltip('검색 닫기'));
    await tester.pumpAndSettle();
    expect(find.byType(TextField), findsNothing);
    expect(find.text('필터: 매움 글 2개'), findsOneWidget);
    expect(find.byTooltip('필터 (1개 고름)'), findsOneWidget);
  });

  testWidgets('찾은 글이 없으면 웹과 같은 안내', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&q=없는음식',
      feedPageJson([], total: 0),
    );
    await showFeed(tester, server);

    await search(tester, '없는음식');
    expect(find.text("'없는음식' 검색 결과 0개"), findsOneWidget);
    expect(find.text('찾은 글이 없어요.\n음식 이름의 일부만 쳐 보세요 (예: 찌개)'), findsOneWidget);
  });

  testWidgets('필터: 태그 목록은 처음 열 때 한 번만 받고, 고른 태그로 받고, 단추에 고른 수가 붙는다', (
    tester,
  ) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&tag=KOREAN&tag=SPICY',
      feedPageJson([feedPostJson(7)], total: 5),
    );
    server.answerJson(
      'GET /api/posts?page=2&tag=KOREAN&tag=SPICY',
      feedPageJson([], page: 2, total: 5),
    );
    await showFeed(tester, server);

    // 1. 판을 열면 태그 목록을 받아 묶음과 칩을 그린다
    await tester.tap(find.byTooltip('필터'));
    await tester.pumpAndSettle();
    expect(find.text('나라'), findsOneWidget);
    // 2. 매움을 먼저 눌러도 주소는 서버의 순서(나라, 맵기)다
    await tester.tap(find.text('매움'));
    await tester.tap(find.text('한식'));
    await tester.pump();
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(
      server.received,
      contains('GET /api/posts?page=1&tag=KOREAN&tag=SPICY'),
    );
    expect(find.byTooltip('필터 (2개 고름)'), findsOneWidget);
    expect(find.text('필터: 한식, 매움 글 5개'), findsOneWidget);

    // 3. 다시 열면 태그 목록을 또 받지 않고, 지금 걸린 필터에서 시작한다
    await tester.tap(find.byTooltip('필터 (2개 고름)'));
    await tester.pumpAndSettle();
    expect(server.received.where((key) => key == 'GET /api/tags').length, 1);
    expect(
      tester.widget<FilterChip>(find.widgetWithText(FilterChip, '한식')).selected,
      isTrue,
    );
    // 4. 초기화하고 적용하면 조건 없는 피드
    await tester.tap(find.text('초기화'));
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(find.byTooltip('필터'), findsOneWidget);
    expect(find.text('찍먹러1'), findsOneWidget);
    expect(find.textContaining('필터:'), findsNothing);
  });

  testWidgets('검색어와 필터를 함께 쓰고, 필터 지우기를 누르면 검색어만 남는다', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&q=치킨',
      feedPageJson([feedPostJson(10), feedPostJson(11)], total: 2),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨',
      feedPageJson([], page: 2, total: 2),
    );
    server.answerJson(
      'GET /api/posts?page=1&q=치킨&tag=SPICY',
      feedPageJson([feedPostJson(11)], total: 1),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨&tag=SPICY',
      feedPageJson([], page: 2, total: 1),
    );
    await showFeed(tester, server);
    await search(tester, '치킨');

    await tester.tap(find.byTooltip('필터'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('매움'));
    await tester.pump();
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(find.text("'치킨' 검색 결과 1개 (필터: 매움)"), findsOneWidget);

    await tester.tap(find.text('필터 지우기'));
    await tester.pumpAndSettle();
    expect(find.text("'치킨' 검색 결과 2개"), findsOneWidget);
    expect(
      server.received
          .where((key) => key == 'GET /api/posts?page=1&q=치킨')
          .length,
      2,
    );
  });

  testWidgets('칼로리 막대: 고른 범위를 글로 보여 주고, 서버와 같은 규칙으로 보내고, 결과 줄에 이름이 나온다', (
    tester,
  ) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&kcalMin=400&kcalMax=800',
      feedPageJson([feedPostJson(8)], total: 1),
    );
    server.answerJson(
      'GET /api/posts?page=2&kcalMin=400&kcalMax=800',
      feedPageJson([], page: 2, total: 1),
    );
    await showFeed(tester, server);
    await tester.tap(find.byTooltip('필터'));
    await tester.pumpAndSettle();

    // 1. 처음에는 범위가 없다: 왼쪽 끝 0, 오른쪽 끝 "제한 없음"
    expect(find.text('전체'), findsOneWidget);
    // 2. 같은 칸에 두 손잡이를 두면 그 숫자부터 한 칸 (서버와 같다)
    await slide(tester, 600, 600);
    expect(find.text('600 ~ 800 kcal'), findsOneWidget);
    // 3. 오른쪽 손잡이가 맨 끝(3200)이면 위 끝이 없다
    await slide(tester, 400, 3200);
    expect(find.text('400 kcal 이상'), findsOneWidget);
    // 4. 왼쪽 손잡이를 맨 끝까지 밀면 3000 이상
    await slide(tester, 3200, 3200);
    expect(find.text('3000 kcal 이상'), findsOneWidget);
    // 5. 400 ~ 800을 골라 적용하면 그 범위로 받는다
    await slide(tester, 400, 800);
    expect(find.text('400 ~ 800 kcal'), findsOneWidget);
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();

    expect(
      server.received,
      contains('GET /api/posts?page=1&kcalMin=400&kcalMax=800'),
    );
    expect(find.text('필터: 400 ~ 800 kcal 글 1개'), findsOneWidget);
  });

  testWidgets('태그 목록을 받지 못하면 판을 열지 않고 알린다', (tester) async {
    final server = serverWithFeed();
    server.answers['GET /api/tags'] = http.Response('', 500);
    await showFeed(tester, server);

    await tester.tap(find.byTooltip('필터'));
    await tester.pumpAndSettle();
    expect(find.text('필터를 불러오지 못했어요. 잠시 뒤에 다시 눌러 주세요.'), findsOneWidget);
    expect(find.text('적용'), findsNothing);
  });

  testWidgets('칼로리 범위를 다듬은 값으로 보내고, 다시 열면 고른 범위에서 시작하고, 초기화하면 모두 지운다', (
    tester,
  ) async {
    final server = serverWithFeed();
    for (final condition in [
      'kcalMin=600&kcalMax=800',
      'tag=SPICY&kcalMax=200',
    ]) {
      server.answerJson(
        'GET /api/posts?page=1&$condition',
        feedPageJson([feedPostJson(8)], total: 1),
      );
      server.answerJson(
        'GET /api/posts?page=2&$condition',
        feedPageJson([], page: 2, total: 1),
      );
    }
    await showFeed(tester, server);

    // 1. 같은 칸에 두 손잡이를 두고 적용하면 그 숫자부터 한 칸으로 보낸다
    await openFilter(tester);
    await slide(tester, 600, 600);
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(
      server.received,
      contains('GET /api/posts?page=1&kcalMin=600&kcalMax=800'),
    );
    expect(find.text('필터: 600 ~ 800 kcal 글 1개'), findsOneWidget);

    // 2. 다시 열면 고른 범위에서 시작한다
    await openFilter(tester, tooltip: '필터 (1개 고름)');
    expect(find.text('600 ~ 800 kcal'), findsOneWidget);
    // 3. 오른쪽 손잡이를 0까지 당기면 200에서 멈춘다 (웹의 최대 칸은 200부터다. 0을 보내면 서버가 버린다)
    await slide(tester, 0, 0);
    expect(find.text('200 kcal 미만'), findsOneWidget);
    await tester.tap(find.text('매움'));
    await tester.pump();
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(
      server.received,
      contains('GET /api/posts?page=1&tag=SPICY&kcalMax=200'),
    );
    expect(find.text('필터: 매움, 200 kcal 미만 글 1개'), findsOneWidget);

    // 4. 초기화하면 태그와 칼로리 범위를 모두 지운다
    await openFilter(tester, tooltip: '필터 (2개 고름)');
    await tester.tap(find.text('초기화'));
    await tester.pump();
    expect(find.text('전체'), findsOneWidget);
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(find.byTooltip('필터'), findsOneWidget);
    expect(find.textContaining('필터:'), findsNothing);
    expect(find.text('찍먹러1'), findsOneWidget);
  });

  testWidgets('필터에 맞는 글이 없으면 웹과 같은 안내', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&tag=SPICY',
      feedPageJson([], total: 0),
    );
    await showFeed(tester, server);

    await openFilter(tester);
    await tester.tap(find.text('매움'));
    await tester.pump();
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(find.text('필터: 매움 글 0개'), findsOneWidget);
    expect(find.text('고른 것에 맞는 글이 없어요.\n고른 것을 하나씩 빼 보세요'), findsOneWidget);
  });

  testWidgets('찾으면 칸에 다듬은 검색어가 남고, 찾기 전에 쓴 글자는 필터를 바꿔도 남는다', (tester) async {
    final server = serverWithFeed();
    for (final condition in ['q=치킨', 'q=치킨&tag=SPICY']) {
      server.answerJson(
        'GET /api/posts?page=1&$condition',
        feedPageJson([feedPostJson(10)], total: 1),
      );
      server.answerJson(
        'GET /api/posts?page=2&$condition',
        feedPageJson([], page: 2, total: 1),
      );
    }
    await showFeed(tester, server);
    String fieldText() =>
        tester.widget<TextField>(find.byType(TextField)).controller!.text;

    // 1. 앞뒤 빈칸(NBSP 포함)을 떼고 찾고, 칸에도 다듬은 검색어가 남는다
    await search(tester, ' 치킨\u00A0');
    expect(server.received, contains('GET /api/posts?page=1&q=치킨'));
    expect(fieldText(), '치킨');
    // 2. [찾기]를 누르지 않고 피자라고 쓴 채 필터를 고르면, 치킨과 매움으로 받고 칸의 피자는 남는다
    await tester.enterText(find.byType(TextField), '피자');
    await openFilter(tester);
    await tester.tap(find.text('매움'));
    await tester.pump();
    await tester.tap(find.text('적용'));
    await tester.pumpAndSettle();
    expect(server.received, contains('GET /api/posts?page=1&q=치킨&tag=SPICY'));
    expect(find.text("'치킨' 검색 결과 1개 (필터: 매움)"), findsOneWidget);
    expect(fieldText(), '피자');
    // 3. 전체 보기를 누르면 칸을 비운다 (검색 칸을 다시 열어도 빈칸)
    await tester.tap(find.text('전체 보기'));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('검색'));
    await tester.pumpAndSettle();
    expect(fieldText(), '');
    // 4. 찾지 않고 쓴 글자는 뒤로 화살표로 닫을 때 지운다
    await tester.enterText(find.byType(TextField), '피자');
    await tester.tap(find.byTooltip('검색 닫기'));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('검색'));
    await tester.pumpAndSettle();
    expect(fieldText(), '');
  });

  testWidgets('첫 쪽을 받는 중에 찾으면 바로 검색어로 받고, 늦게 온 앞의 답은 버린다', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&q=치킨',
      feedPageJson([feedPostJson(10)], total: 1),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨',
      feedPageJson([], page: 2, total: 1),
    );
    // 1. 첫 피드 1쪽의 답을 붙잡아 둔 채로 연다 (받는 중 표시가 계속 돌아서 pumpAndSettle 대신 pump)
    final firstPage = Completer<http.Response>();
    server.held['GET /api/posts?page=1'] = firstPage.future;
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(
      MaterialApp(
        home: FeedPage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pump();
    await tester.tap(find.byTooltip('검색'));
    await tester.pump();
    await tester.enterText(find.byType(TextField), '치킨');

    // 2. 찾으면 받는 중이던 답을 기다리지 않고 치킨의 1쪽을 받는다
    await tester.tap(find.text('찾기'));
    await tester.pumpAndSettle();
    expect(find.text("'치킨' 검색 결과 1개"), findsOneWidget);
    expect(find.text('찍먹러10'), findsOneWidget);
    // 3. 앞 조건(조건 없는 피드)의 답이 늦게 와도 붙이지 않는다
    firstPage.complete(
      jsonResponse(
        feedPageJson([feedPostJson(3), feedPostJson(2), feedPostJson(1)]),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.text('찍먹러3'), findsNothing);
    expect(find.text('찍먹러10'), findsOneWidget);
  });

  testWidgets('검색 중에 당겨서 새로 고치면 검색어로 1쪽부터 다시 받는다', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&q=치킨',
      feedPageJson([feedPostJson(10)], total: 1),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨',
      feedPageJson([], page: 2, total: 1),
    );
    await showFeed(tester, server);
    await search(tester, '치킨');
    server.received.clear();

    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(server.received.first, 'GET /api/posts?page=1&q=치킨');
    expect(find.text("'치킨' 검색 결과 1개"), findsOneWidget);
    expect(find.text('찍먹러10'), findsOneWidget);
  });

  testWidgets('태그 목록을 받는 중에 필터를 또 눌러도 한 번만 받고 판은 하나만 열린다', (tester) async {
    final server = serverWithFeed();
    final tags = Completer<http.Response>();
    server.held['GET /api/tags'] = tags.future;
    await showFeed(tester, server);

    await tester.tap(find.byTooltip('필터'));
    await tester.pump();
    await tester.tap(find.byTooltip('필터'));
    await tester.pump();
    tags.complete(jsonResponse(tagsJson()));
    await tester.pumpAndSettle();
    expect(server.received.where((key) => key == 'GET /api/tags').length, 1);
    expect(find.byType(FilterSheet), findsOneWidget);
  });

  testWidgets('태그 목록을 받는 사이에 글을 열면 그 위에 필터 판을 열지 않는다', (tester) async {
    final server = serverWithFeed();
    final tags = Completer<http.Response>();
    server.held['GET /api/tags'] = tags.future;
    await showFeed(tester, server);

    // 1. 필터를 누르고, 태그 목록이 오기 전에 글을 연다
    await tester.tap(find.byTooltip('필터'));
    await tester.pump();
    await tester.tap(find.text('찍먹러3'));
    await tester.pumpAndSettle();
    tags.complete(jsonResponse(tagsJson()));
    await tester.pumpAndSettle();
    expect(find.byType(FilterSheet), findsNothing);
    // 2. 피드로 돌아와 다시 누르면 받아 둔 목록으로 바로 연다
    await tester.pageBack();
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('필터'));
    await tester.pumpAndSettle();
    expect(find.byType(FilterSheet), findsOneWidget);
    expect(server.received.where((key) => key == 'GET /api/tags').length, 1);
  });

  testWidgets('검색 중에 안드로이드의 뒤로 단추를 누르면 앱을 닫지 않고 검색을 닫는다', (tester) async {
    final server = serverWithFeed();
    server.answerJson(
      'GET /api/posts?page=1&q=치킨',
      feedPageJson([feedPostJson(10)], total: 1),
    );
    server.answerJson(
      'GET /api/posts?page=2&q=치킨',
      feedPageJson([], page: 2, total: 1),
    );
    await showFeed(tester, server);
    await search(tester, '치킨');

    // 운영체제가 뒤로 단추를 알릴 때와 같은 신호
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.byType(TextField), findsNothing);
    expect(find.text('찍먹러1'), findsOneWidget);
    expect(find.textContaining('검색 결과'), findsNothing);
  });
}
