import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/notice_pages.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

// 가짜 서버로 공지 목록과 상세를 본다 (JM-134): 웹과 같은 줄, 다음 쪽 받기, 새로 고침, 없는 공지
void main() {
  // 공지 목록 화면을 그리고 첫 답을 기다린다
  Future<void> showNotices(WidgetTester tester, FakeServer server) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(MaterialApp(home: NoticeListPage(api: api)));
    await tester.pumpAndSettle();
  }

  // 공지 상세 화면만 그린다. 번호마다 다른 열쇠를 달아, 한 테스트에서 다른 공지를 그리면 화면을 새로 만든다
  Future<void> showNotice(
    WidgetTester tester,
    FakeServer server,
    int id,
  ) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(
      MaterialApp(
        home: NoticeDetailPage(key: ValueKey(id), api: api, noticeId: id),
      ),
    );
    await tester.pumpAndSettle();
  }

  // 목록 한 줄의 제목 (웹처럼 낱말 가운데에서 줄을 바꾸지 않게 보이지 않는 글자가 들어 있다)
  Finder noticeTitle(String text) {
    return find.text(keepWords(text));
  }

  testWidgets('목록: 번호, [분류] 제목, 조회수(쉼표), 점 찍은 날짜. 지운 공지는 번호와 안내만이고 누를 수 없다', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson([
        noticeRowJson(3, title: '세 번째 공지', views: 1234),
        noticeRowJson(2, deleted: true),
        noticeRowJson(1, title: '첫 공지', views: 7, date: '2026-11-03'),
      ]),
    );
    await showNotices(tester, server);

    expect(find.text('공지'), findsOneWidget);
    expect(noticeTitle('[안내] 세 번째 공지'), findsOneWidget);
    expect(find.text('조회 1,234'), findsOneWidget);
    expect(find.text('2026.12.09'), findsOneWidget);
    expect(noticeTitle('[안내] 첫 공지'), findsOneWidget);
    expect(find.text('조회 7'), findsOneWidget);
    expect(find.text('2026.11.03'), findsOneWidget);
    for (final number in ['3', '2', '1']) {
      expect(find.text(number), findsOneWidget);
    }
    expect(find.text('삭제된 공지입니다.'), findsOneWidget);
    // 한 쪽뿐이라(totalPages 1) 2쪽은 부르지 않는다
    expect(server.received, ['GET /api/notices?page=1']);

    await tester.tap(find.text('삭제된 공지입니다.'));
    await tester.pumpAndSettle();
    expect(find.byType(NoticeDetailPage), findsNothing);
    expect(server.received, ['GET /api/notices?page=1']);
  });

  testWidgets('공지가 없으면 웹과 같은 안내', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson([], totalPages: 0),
    );
    await showNotices(tester, server);

    expect(find.text('아직 공지가 없어요.'), findsOneWidget);
    expect(server.received, ['GET /api/notices?page=1']);
  });

  testWidgets('첫 쪽을 받지 못하면 [다시 시도], 누르면 다시 받는다', (tester) async {
    final server = FakeServer();
    server.answers['GET /api/notices?page=1'] = errorResponse(
      500,
      'INTERNAL_ERROR',
      '잠시 뒤에 다시 시도해 주세요.',
    );
    await showNotices(tester, server);
    expect(find.text('공지를 불러오지 못했어요.'), findsOneWidget);

    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson([noticeRowJson(1)]),
    );
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(noticeTitle('[안내] 공지 1'), findsOneWidget);
    expect(find.text('공지를 불러오지 못했어요.'), findsNothing);
  });

  testWidgets('여러 쪽: 내리면 다음 쪽을 이어 받고, 앞 쪽과 겹친 번호는 거르고, 마지막 쪽에서 그만 받는다', (
    tester,
  ) async {
    final server = FakeServer();
    // 1쪽 45 ~ 26, 2쪽은 그사이 새 공지가 하나 생겨 26이 또 온다 (26 ~ 7), 3쪽 6 ~ 1
    List<Map<String, dynamic>> rows(int from, int to) {
      return [for (var id = from; id >= to; id--) noticeRowJson(id)];
    }

    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson(rows(45, 26), totalPages: 3),
    );
    server.answerJson(
      'GET /api/notices?page=2',
      noticePageJson(rows(26, 7), page: 2, totalPages: 3),
    );
    server.answerJson(
      'GET /api/notices?page=3',
      noticePageJson(rows(6, 1), page: 3, totalPages: 3),
    );
    await showNotices(tester, server);
    expect(server.received, ['GET /api/notices?page=1']);

    await tester.scrollUntilVisible(
      noticeTitle('[안내] 공지 1'),
      400,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.pumpAndSettle();
    expect(server.received, [
      'GET /api/notices?page=1',
      'GET /api/notices?page=2',
      'GET /api/notices?page=3',
    ]);
    // 두 번 온 26은 한 줄만
    await tester.scrollUntilVisible(
      noticeTitle('[안내] 공지 26'),
      -400,
      scrollable: find.byType(Scrollable).first,
    );
    expect(noticeTitle('[안내] 공지 26'), findsOneWidget);
  });

  testWidgets('당겨서 새로 고치면 1쪽부터 다시 받고, 받지 못하면 보던 목록을 두고 알린다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson([noticeRowJson(1)]),
    );
    await showNotices(tester, server);

    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson([noticeRowJson(2, title: '새 공지'), noticeRowJson(1)]),
    );
    await tester.fling(noticeTitle('[안내] 공지 1'), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(noticeTitle('[안내] 새 공지'), findsOneWidget);
    expect(noticeTitle('[안내] 공지 1'), findsOneWidget);

    server.answers['GET /api/notices?page=1'] = errorResponse(
      500,
      'INTERNAL_ERROR',
      '잠시 뒤에 다시 시도해 주세요.',
    );
    await tester.fling(noticeTitle('[안내] 새 공지'), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsOneWidget);
    expect(noticeTitle('[안내] 새 공지'), findsOneWidget);
    expect(
      server.received.where((key) => key == 'GET /api/notices?page=1').length,
      3,
    );
  });

  testWidgets('상세: [분류] 제목, 날짜와 조회수, 문단과 점 목록, [목록으로]를 누르면 목록으로 돌아간다', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/notices?page=1',
      noticePageJson([noticeRowJson(17, title: '앱 시험 안내', views: 1234)]),
    );
    server.answerJson('GET /api/notices/17', noticeJson(17));
    server.answers['POST /api/notices/17/app-view'] = http.Response('', 204);
    await showNotices(tester, server);

    await tester.tap(noticeTitle('[안내] 앱 시험 안내'));
    await tester.pumpAndSettle();
    expect(find.byType(NoticeDetailPage), findsOneWidget);
    expect(noticeTitle('[안내] 앱 시험 안내'), findsOneWidget);
    expect(find.text('2026.12.09'), findsOneWidget);
    expect(find.text('조회 1,234'), findsOneWidget);
    expect(find.text(keepWords('찍먹 앱을 시험하고 있어요.')), findsOneWidget);
    expect(find.text(keepWords('피드를 볼 수 있어요.')), findsOneWidget);
    expect(find.text(keepWords('공지와 피드백도 볼 수 있어요.')), findsOneWidget);
    expect(find.text('•'), findsNWidgets(2));
    expect(find.text(keepWords('감사합니다.')), findsOneWidget);
    // 본문은 받은 차례 그대로 위에서 아래로
    final first = tester.getTopLeft(find.text(keepWords('찍먹 앱을 시험하고 있어요.')));
    final item = tester.getTopLeft(find.text(keepWords('피드를 볼 수 있어요.')));
    final last = tester.getTopLeft(find.text(keepWords('감사합니다.')));
    expect(first.dy, lessThan(item.dy));
    expect(item.dy, lessThan(last.dy));
    // 점 목록의 글은 문단보다 22 안쪽에서 시작한다 (웹의 ul padding-left)
    expect(item.dx - first.dx, 22);
    // 앱에서 연 것은 웹의 조회수를 올리지 않고, 받은 뒤에 앱 조회 기록을 한 번 따로 보낸다 (기획서 19.3절, 글과 같다)
    expect(server.received, [
      'GET /api/notices?page=1',
      'GET /api/notices/17',
      'POST /api/notices/17/app-view',
    ]);

    await tester.ensureVisible(find.text('목록으로'));
    await tester.tap(find.text('목록으로'));
    await tester.pumpAndSettle();
    expect(find.byType(NoticeDetailPage), findsNothing);
    expect(noticeTitle('[안내] 앱 시험 안내'), findsOneWidget);
  });

  testWidgets('상세: 없거나 지운 공지는 안내, 받지 못하면 [다시 시도]. 앱 조회 기록은 받았을 때 한 번만', (
    tester,
  ) async {
    final server = FakeServer();
    server.answers['GET /api/notices/99'] = errorResponse(
      404,
      'NOTICE_NOT_FOUND',
      '공지를 찾을 수 없습니다.',
    );
    server.answers['POST /api/notices/17/app-view'] = http.Response('', 204);
    // 앱 조회 기록을 몇 번 보냈는지
    int appViews() {
      return server.received.where((key) => key.endsWith('/app-view')).length;
    }

    await showNotice(tester, server, 99);
    expect(find.text('없는 공지이거나 지운 공지예요.'), findsOneWidget);
    expect(find.text('다시 시도'), findsNothing);
    expect(appViews(), 0);

    server.answers['GET /api/notices/17'] = errorResponse(
      500,
      'INTERNAL_ERROR',
      '잠시 뒤에 다시 시도해 주세요.',
    );
    await showNotice(tester, server, 17);
    expect(find.text('공지를 불러오지 못했어요.'), findsOneWidget);
    expect(appViews(), 0);
    server.answerJson('GET /api/notices/17', noticeJson(17));
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(noticeTitle('[안내] 앱 시험 안내'), findsOneWidget);
    // 다시 시도해서 받았을 때 한 번 (받지 못한 두 번은 보내지 않았다)
    expect(server.received.last, 'POST /api/notices/17/app-view');
    expect(appViews(), 1);
  });
}
