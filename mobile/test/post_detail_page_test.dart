import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

//  [글 상세 화면 테스트] 가짜 서버로 AI 줄과 REAL 줄, 음식 표, 상태마다의 안내, 앱 조회 기록을 본다 (JM-90, 기획서 19.1절, 19.3절)
//  [새 문법] testWidgets와 WidgetTester : 화면을 테스트 안에서 그려 보고 누르는 테스트. pumpAndSettle은 그릴 것(움직임, 바뀐 화면)이 더 없을 때까지 화면을 거듭 그린다. 가짜 서버(MockClient)는 기다림 없이 답해서 그사이에 답이 온다
//  [새 문법] find와 findsOneWidget : 화면에서 위젯을 찾고, 몇 개 있어야 하는지 본다
void main() {
  //  [상세 띄우기] 글 203의 답을 정해 두고 상세 화면을 그린다
  Future<FakeServer> showPost(
    WidgetTester tester,
    Map<String, dynamic> json, {
    int status = 200,
  }) async {
    final server = FakeServer();
    server.answerJson('GET /api/posts/203', json, status: status);
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    //  테스트 화면을 세로로 길게 한다 (기본 800x600이면 분석 칸이 화면 아래에 있어 목록이 아직 그리지 않는다)
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    //  [새 문법] addTearDown : 테스트가 끝나면 부를 정리 함수. 바꾼 화면 크기를 되돌린다
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(home: PostDetailPage(api: api, postId: 203)),
    );
    await tester.pumpAndSettle();
    return server;
  }

  //  [분석 바꾸기] 확정한 글의 JSON에서 분석 칸만 바꾼다
  Map<String, dynamic> withAnalysis(Map<String, Object?> changes) {
    final json = confirmedPostJson();
    (json['analysis'] as Map<String, dynamic>).addAll(changes);
    return json;
  }

  testWidgets('확정한 글: 닉네임 줄, 메모, AI 줄과 REAL 줄, 바꾼 음식, 그대로 둔 음식, 뺀 음식', (
    tester,
  ) async {
    await showPost(tester, confirmedPostJson());

    //  닉네임 줄과 메모
    expect(find.text('굴 좋아'), findsOneWidget);
    //  올린 시각(UTC 10:34)을 휴대폰의 시간대로 (한국이면 19:34). 기대하는 글자는 시간대의 차이로 따로 만든다
    final utc = DateTime.utc(2026, 11, 27, 10, 34, 9);
    final wall = utc.add(utc.toLocal().timeZoneOffset);
    final minute = wall.minute.toString().padLeft(2, '0');
    final hour = wall.hour.toString().padLeft(2, '0');
    expect(
      find.text('${wall.month}월 ${wall.day}일 $hour:$minute'),
      findsOneWidget,
    );
    expect(find.text('조회 11'), findsOneWidget);
    expect(find.text('저녁에 굴찜'), findsOneWidget);
    //  합계 두 줄 (212.4 → 212, 225.0 → 225)
    expect(find.text('212 kcal'), findsOneWidget);
    expect(find.text('225 kcal'), findsOneWidget);
    expect(find.text('AI'), findsOneWidget);
    //  REAL 꼬리표: 합계 줄, 바꾼 음식, 뺀 음식
    expect(find.text('REAL'), findsNWidgets(3));
    expect(find.text('확정 전'), findsNothing);
    //  음식 표
    expect(find.text('생굴'), findsOneWidget);
    expect(find.textContaining('데친굴'), findsOneWidget);
    expect(find.text('135 kcal'), findsOneWidget);
    expect(find.text('180g'), findsNWidgets(2));
    expect(find.text('초고추장 ✓ AI와 같음'), findsOneWidget);
    expect(find.textContaining('이 음식 아님 (뺌)'), findsOneWidget);
    expect(find.text('0 kcal'), findsOneWidget);
    //  설명과 안내
    expect(find.text('접시에 담긴 생굴과 초고추장으로 추정했습니다.'), findsOneWidget);
    expect(find.text('AI의 확신 정도: 높음'), findsOneWidget);
    expect(find.text('REAL은 사진을 올린 사람이 확정한 값이에요.'), findsOneWidget);
    expect(
      find.text('AI 추정치이며 실제와 다를 수 있습니다. 의료나 영양 상담을 대신하지 않습니다.'),
      findsOneWidget,
    );
  });

  testWidgets('"내가 보고 확정"인데 아직 확정하지 않은 글: REAL 줄에 "확정 전"', (tester) async {
    await showPost(
      tester,
      withAnalysis({
        'confirmedTotals': null,
        'foods': [
          {
            'ai': {
              'name': '생굴',
              'amountG': 180.0,
              'kcal': 122.4,
              'carbsG': 8.1,
              'proteinG': 15.7,
              'fatG': 2.7,
            },
            'confirmed': null,
            'change': 'NONE',
          },
        ],
      }),
    );

    expect(find.text('확정 전'), findsOneWidget);
    expect(find.text('REAL'), findsOneWidget);
    expect(find.text('REAL은 사진을 올린 사람이 확정하면 나와요.'), findsOneWidget);
  });

  testWidgets('AI가 바로 확정한 글: REAL 줄이 없다', (tester) async {
    await showPost(
      tester,
      withAnalysis({'confirmMode': 'AUTO', 'confirmedTotals': null}),
    );

    expect(find.text('AI'), findsOneWidget);
    expect(find.text('확정 전'), findsNothing);
    expect(find.textContaining('REAL은'), findsNothing);
  });

  testWidgets('앱 조회 기록은 처음 열 때 한 번만 보낸다 (당겨서 새로 고친 것은 세지 않는다)', (tester) async {
    final server = await showPost(tester, confirmedPostJson());
    expect(server.received, [
      'GET /api/posts/203',
      'POST /api/posts/203/app-view',
    ]);

    //  새로 고침은 화면 높이의 4분의 1보다 더 당겨야 한다 (테스트 화면 높이 4000)
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    await tester.pumpAndSettle();
    expect(server.received, [
      'GET /api/posts/203',
      'POST /api/posts/203/app-view',
      'GET /api/posts/203',
    ]);
  });

  testWidgets('없는 글이나 지운 글: 안내만, 앱 조회 기록은 보내지 않는다', (tester) async {
    final server = await showPost(tester, {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);

    expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
    expect(find.text('다시 시도'), findsNothing);
    expect(server.received, ['GET /api/posts/203']);
  });

  testWidgets('사진을 가린 글이 음식이 아닌 사진: 사진 대신 안내, 운영자 확인 안내', (tester) async {
    final json = withAnalysis({
      'status': 'NOT_FOOD',
      'aiTotals': null,
      'confirmedTotals': null,
      'foods': [],
    });
    json['photoHeld'] = true;
    json['imagePath'] = null;
    await showPost(tester, json);

    expect(find.text(keepWords('관리자가 사진을 검토 중입니다')), findsOneWidget);
    expect(find.text('사진에서 음식을 찾지 못했어요.'), findsOneWidget);
    expect(
      find.text(keepWords('관리자가 확인한 뒤에 사진을 보여 드리거나 글을 지워요.')),
      findsOneWidget,
    );
  });

  testWidgets('분석 중인 글: 웹과 같은 안내와 당겨서 다시 보라는 안내', (tester) async {
    await showPost(
      tester,
      withAnalysis({'status': 'PENDING', 'aiTotals': null}),
    );
    expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);
    expect(find.text('화면을 아래로 당기면 결과가 나왔는지 다시 봐요.'), findsOneWidget);
  });

  testWidgets('분석에 실패한 글', (tester) async {
    await showPost(
      tester,
      withAnalysis({'status': 'FAILED', 'aiTotals': null}),
    );
    expect(find.text('칼로리 분석에 실패했어요.'), findsOneWidget);
  });

  testWidgets('하루 분석 횟수가 다 차서 분석하지 못한 글', (tester) async {
    await showPost(
      tester,
      withAnalysis({'status': 'LIMIT_EXCEEDED', 'aiTotals': null}),
    );
    expect(find.text('오늘 분석 횟수가 다 차서 이 사진은 칼로리를 분석하지 못했어요.'), findsOneWidget);
  });
}
