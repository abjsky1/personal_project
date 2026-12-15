import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';
import 'like_finders.dart';

// 가짜 서버로 AI 줄과 REAL 줄, 음식 표, 상태마다의 안내, 앱 조회 기록, 좋아요를 본다 (JM-90, JM-127, 기획서 19.1절, 19.3절)
void main() {
  // 보내는 중인 좋아요(앱이 켜져 있는 동안의 기억)를 테스트마다 비운다 (JM-127)
  setUp(() {
    LikedPosts.forgetSending();
  });

  // 글 203의 답을 정해 두고 상세 화면을 그린다. 댓글은 없는 글로 답한다 (댓글 칸의 테스트는 post_comments_test.dart, JM-128)
  // stored: 휴대폰에 남아 있는 값 (예: 전에 좋아요를 누른 기록 {'liked:203': true}). 테스트마다 새로 정한다
  // recordView: 앱 조회 기록을 보낼지 (방금 올린 글의 상세는 false, JM-130)
  Future<FakeServer> showPost(
    WidgetTester tester,
    Map<String, dynamic> json, {
    int status = 200,
    Map<String, Object> stored = const {},
    bool recordView = true,
  }) async {
    SharedPreferences.setMockInitialValues(stored);
    final server = FakeServer();
    server.answerJson('GET /api/posts/203', json, status: status);
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    // 테스트 화면을 세로로 길게 한다 (기본 800x600이면 분석 칸이 화면 아래에 있어 목록이 아직 그리지 않는다)
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        home: PostDetailPage(api: api, postId: 203, recordView: recordView),
      ),
    );
    await tester.pumpAndSettle();
    return server;
  }

  // 확정한 글의 JSON에서 분석 칸만 바꾼다
  Map<String, dynamic> withAnalysis(Map<String, Object?> changes) {
    final json = confirmedPostJson();
    (json['analysis'] as Map<String, dynamic>).addAll(changes);
    return json;
  }

  testWidgets('확정한 글: 닉네임 줄, 메모, AI 줄과 REAL 줄, 바꾼 음식, 그대로 둔 음식, 뺀 음식', (
    tester,
  ) async {
    await showPost(tester, confirmedPostJson());

    // 닉네임 줄과 메모
    expect(find.text('굴 좋아'), findsOneWidget);
    // 올린 시각(UTC 10:34)을 휴대폰의 시간대로 (한국이면 19:34). 기대하는 글자는 시간대의 차이로 따로 만든다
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
    // 합계 두 줄 (212.4 → 212, 225.0 → 225)
    expect(find.text('212 kcal'), findsOneWidget);
    expect(find.text('225 kcal'), findsOneWidget);
    expect(find.text('AI'), findsOneWidget);
    // REAL 꼬리표: 합계 줄, 바꾼 음식, 뺀 음식
    expect(find.text('REAL'), findsNWidgets(3));
    expect(find.text('확정 전'), findsNothing);
    // 음식 표
    expect(find.text('생굴'), findsOneWidget);
    expect(find.textContaining('데친굴'), findsOneWidget);
    expect(find.text('135 kcal'), findsOneWidget);
    expect(find.text('180g'), findsNWidgets(2));
    expect(find.text('초고추장 ✓ AI와 같음'), findsOneWidget);
    expect(find.textContaining('이 음식 아님 (뺌)'), findsOneWidget);
    expect(find.text('0 kcal'), findsOneWidget);
    // 설명과 안내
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
    // 글과 댓글은 함께 부르고(JM-128), 앱 조회 기록은 글을 받은 뒤에 보낸다
    expect(server.received, [
      'GET /api/posts/203',
      'GET /api/posts/203/comments',
      'POST /api/posts/203/app-view',
    ]);

    // 새로 고침은 화면 높이의 4분의 1보다 더 당겨야 한다 (테스트 화면 높이 4000)
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    await tester.pumpAndSettle();
    expect(server.received, [
      'GET /api/posts/203',
      'GET /api/posts/203/comments',
      'POST /api/posts/203/app-view',
      'GET /api/posts/203',
      'GET /api/posts/203/comments',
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
    // 댓글은 글과 함께 불렀지만(JM-128), 글이 없으니 댓글 칸도 그리지 않는다
    expect(server.received, [
      'GET /api/posts/203',
      'GET /api/posts/203/comments',
    ]);
    expect(find.text('댓글'), findsNothing);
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

  // ---- 사진 여러 장 (JM-152): 넘겨 보기, 웹 글 화면과 같다 ----

  // 글에 사진 3장의 주소를 단다 (서버의 imagePaths, 올린 차례대로)
  Map<String, dynamic> threePhotos(Map<String, dynamic> json) {
    json['imagePaths'] = [
      '/images/big-203.jpg',
      '/images/big-203-2.jpg',
      '/images/big-203-3.jpg',
    ];
    return json;
  }

  // 넘겨 보기 안에 지금 그려진 사진들의 주소
  List<String> shownPhotos(WidgetTester tester) {
    return tester
        .widgetList<Image>(
          find.descendant(
            of: find.byType(DetailPhotoSlider),
            matching: find.byType(Image),
          ),
        )
        .map((image) => (image.image as NetworkImage).url)
        .toList();
  }

  // 화살표가 보이는지 (끝 장의 화살표는 자리에 남고 보이지 않는다, JM-152 검토)
  bool arrowShown(WidgetTester tester, String text) {
    final opacity = tester.widget<Opacity>(
      find.ancestor(of: find.text(text), matching: find.byType(Opacity)).first,
    );
    return opacity.opacity == 1;
  }

  testWidgets(
    '사진이 여러 장인 글: 첫 장부터 "1 / 3"이고, 화살표나 손가락으로 넘긴다. 끝에서는 그쪽 화살표가 보이지 않는다 (JM-152)',
    (tester) async {
      final semantics = tester.ensureSemantics();
      await showPost(tester, threePhotos(confirmedPostJson()));

      final slider = find.byType(DetailPhotoSlider);
      expect(slider, findsOneWidget);
      expect(find.byType(DetailPhoto), findsNothing);
      expect(find.text('1 / 3'), findsOneWidget);
      expect(arrowShown(tester, '‹'), isFalse);
      expect(arrowShown(tester, '›'), isTrue);
      expect(shownPhotos(tester), ['https://test/images/big-203.jpg']);
      // 화면 읽기 프로그램: 사진은 "음식 사진 3장 중 1번째"(받지 못한 회색 칸도 같은 이름, common_widgets_test),
      //   이름표는 "사진 3장 중 1번째", 화살표는 "다음 사진" 단추
      expect(
        tester
            .widget<Image>(
              find.descendant(of: slider, matching: find.byType(Image)),
            )
            .semanticLabel,
        '음식 사진 3장 중 1번째',
      );
      expect(
        tester.widget<Text>(find.text('1 / 3')).semanticsLabel,
        '사진 3장 중 1번째',
      );
      expect(
        tester.getSemantics(find.bySemanticsLabel('다음 사진')),
        isSemantics(label: '다음 사진', isButton: true, hasTapAction: true),
      );
      // 보이는 동그라미는 36, 칸의 오른쪽 끝에서 8 안쪽. 누르는 자리는 48
      final circle = tester.getRect(
        find
            .ancestor(of: find.text('›'), matching: find.byType(Container))
            .first,
      );
      expect(circle.size, const Size(36, 36));
      expect(circle.right, moreOrLessEquals(tester.getRect(slider).right - 8));
      expect(
        tester
            .getSize(
              find
                  .ancestor(
                    of: find.text('›'),
                    matching: find.byType(GestureDetector),
                  )
                  .first,
            )
            .width,
        48,
      );
      // 사진의 크기를 모르면(이 테스트에서는 받지 못한다) 화면 폭에 맞춘 4:3 칸
      final box = tester.getSize(slider);
      expect(box.height, moreOrLessEquals(box.width * 3 / 4));

      // 다음 화살표: 둘째 장, 양쪽 화살표
      await tester.tap(find.text('›'));
      await tester.pumpAndSettle();
      expect(find.text('2 / 3'), findsOneWidget);
      expect(arrowShown(tester, '‹'), isTrue);
      expect(arrowShown(tester, '›'), isTrue);
      expect(shownPhotos(tester), ['https://test/images/big-203-2.jpg']);

      // 손가락으로 왼쪽으로 밀면 마지막 장: 다음 화살표가 보이지 않는다
      await tester.fling(slider, const Offset(-300, 0), 1000);
      await tester.pumpAndSettle();
      expect(find.text('3 / 3'), findsOneWidget);
      expect(arrowShown(tester, '›'), isFalse);
      expect(shownPhotos(tester), ['https://test/images/big-203-3.jpg']);

      // 마지막 장에서 더 밀어도 그대로, 이전 화살표로 돌아간다
      await tester.fling(slider, const Offset(-300, 0), 1000);
      await tester.pumpAndSettle();
      expect(find.text('3 / 3'), findsOneWidget);
      await tester.tap(find.text('‹'));
      await tester.pumpAndSettle();
      expect(find.text('2 / 3'), findsOneWidget);
      semantics.dispose();
    },
  );

  testWidgets('사진이 한 장인 글은 예전처럼 큰 사진 하나, 넘겨 보기의 이름표와 화살표가 없다 (JM-152)', (
    tester,
  ) async {
    final json = confirmedPostJson();
    json['imagePaths'] = ['/images/big-203.jpg'];
    await showPost(tester, json);

    expect(find.byType(DetailPhoto), findsOneWidget);
    expect(find.byType(DetailPhotoSlider), findsNothing);
    expect(find.text('1 / 1'), findsNothing);
    expect(find.text('›'), findsNothing);
  });

  testWidgets('넘겨 본 뒤 분석이 끝나 글을 다시 받아도 보던 장에 그대로다 (JM-152)', (tester) async {
    final server = await showPost(
      tester,
      threePhotos(withAnalysis({'status': 'PENDING', 'aiTotals': null})),
    );
    await tester.tap(find.text('›'));
    await tester.pumpAndSettle();
    expect(find.text('2 / 3'), findsOneWidget);

    server.answerJson('GET /api/posts/203/analysis', {'status': 'DONE'});
    server.answerJson('GET /api/posts/203', threePhotos(confirmedPostJson()));
    await tester.pump(const Duration(seconds: 2));
    await tester.pumpAndSettle();
    expect(find.textContaining('데친굴'), findsOneWidget);
    expect(find.text('2 / 3'), findsOneWidget);
    expect(shownPhotos(tester), ['https://test/images/big-203-2.jpg']);
  });

  // ---- 분석 중인 글: 2초마다 분석이 끝났는지 묻는다 (JM-130, 웹 글 상세와 같다) ----

  const statusKey = 'GET /api/posts/203/analysis';

  // 분석 상태를 물은 횟수
  int statusAsks(FakeServer server) {
    return server.received.where((key) => key == statusKey).length;
  }

  Map<String, dynamic> pendingPost() {
    return withAnalysis({'status': 'PENDING', 'aiTotals': null});
  }

  testWidgets('분석 중인 글: 웹과 같은 안내, 2초마다 묻고 끝나면 글을 다시 받아 결과를 보인다 (JM-130)', (
    tester,
  ) async {
    final server = await showPost(tester, pendingPost());
    expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);
    expect(statusAsks(server), 0);

    // 2초 뒤 처음 묻는다: 아직 분석 중
    server.answerJson(statusKey, {'status': 'PENDING'});
    await tester.pump(const Duration(seconds: 2));
    expect(statusAsks(server), 1);
    // 묻지 못해도(서버 오류) 다음 차례에 다시 묻는다
    server.answers[statusKey] = http.Response('', 500);
    await tester.pump(const Duration(seconds: 2));
    expect(statusAsks(server), 2);

    // 분석이 끝났다: 상태를 묻고, 글을 다시 받아 결과(바꾼 음식 데친굴)를 그린다
    server.answerJson(statusKey, {'status': 'DONE'});
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    await tester.pump(const Duration(seconds: 2));
    await tester.pumpAndSettle();
    expect(statusAsks(server), 3);
    expect(find.text('칼로리를 분석하고 있어요…'), findsNothing);
    expect(find.textContaining('데친굴'), findsOneWidget);

    // 끝난 뒤에는 더 묻지 않는다. 앱 조회 기록은 처음 한 번뿐이다
    await tester.pump(const Duration(seconds: 10));
    expect(statusAsks(server), 3);
    expect(
      server.received.where((key) => key == 'POST /api/posts/203/app-view'),
      hasLength(1),
    );
  });

  testWidgets(
    '60초(30번)를 물어도 끝나지 않으면 오래 걸린다고 알리고 멈춘다. 당겨서 새로 고치면 다시 묻는다 (JM-130)',
    (tester) async {
      final server = await showPost(tester, pendingPost());
      server.answerJson(statusKey, {'status': 'PENDING'});

      for (var i = 0; i < 30; i++) {
        await tester.pump(const Duration(seconds: 2));
      }
      expect(statusAsks(server), 30);
      expect(
        find.text('분석이 오래 걸리고 있어요. 잠시 후 화면을 아래로 당겨 새로 고쳐 주세요.'),
        findsOneWidget,
      );
      expect(find.text('칼로리를 분석하고 있어요…'), findsNothing);

      // 멈춘 뒤에는 묻지 않는다
      await tester.pump(const Duration(seconds: 10));
      expect(statusAsks(server), 30);

      // 당겨서 새로 고쳤는데 아직 분석 중이면 안내를 되돌리고 다시 묻는다 (웹은 새로 열면 다시 묻는다)
      // (당기는 움직임이 끝나는 데 걸린 시간에 따라 첫 물음이 그 안에 올 수도 있어 "더 물었다"만 본다)
      await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
      await tester.pumpAndSettle();
      expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);
      await tester.pump(const Duration(seconds: 2));
      expect(statusAsks(server), greaterThan(30));
    },
  );

  testWidgets('묻는 사이에 글이 지워지면(404) 더 묻지 않는다 (JM-130 검토)', (tester) async {
    final server = await showPost(tester, pendingPost());
    server.answerJson(statusKey, {
      'code': 'NOT_FOUND',
      'message': '요청한 대상을 찾을 수 없습니다.',
      'traceId': 'a',
    }, status: 404);
    await tester.pump(const Duration(seconds: 2));
    expect(statusAsks(server), 1);
    // 글을 한 번 받아 지운 글인지 본다. 이 글은 아직 있어서 화면을 그대로 둔다 (JM-135 검토)
    expect(
      server.received.where((key) => key == 'GET /api/posts/203'),
      hasLength(2),
    );

    await tester.pump(const Duration(seconds: 10));
    expect(statusAsks(server), 1);
    // 오래 걸린다는 안내로 바꾸지 않는다 (60초를 다 물은 것이 아니다)
    expect(find.textContaining('오래 걸리고 있어요'), findsNothing);
  });

  testWidgets(
    '묻는 사이에 글이 지워져 글도 없으면(404) 분석 중인 채로 두지 않고 지운 글이라는 안내로 바꾼다 (JM-135 검토)',
    (tester) async {
      final server = await showPost(tester, pendingPost());
      server.answerJson(statusKey, {
        'code': 'NOT_FOUND',
        'message': '요청한 대상을 찾을 수 없습니다.',
        'traceId': 'a',
      }, status: 404);
      server.answerJson('GET /api/posts/203', {
        'code': 'POST_NOT_FOUND',
        'message': '게시글을 찾을 수 없습니다.',
        'traceId': 'a',
      }, status: 404);
      await tester.pump(const Duration(seconds: 2));
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
      expect(find.text('칼로리를 분석하고 있어요…'), findsNothing);
      await tester.pump(const Duration(seconds: 10));
      expect(statusAsks(server), 1);
    },
  );

  testWidgets(
    '분석이 끝났다는데 다시 받은 글이 아직 분석 중이면, 멈추지 않고 다음 차례에 다시 묻는다 (JM-130 검토)',
    (tester) async {
      final server = await showPost(tester, pendingPost());
      // 상태는 끝났다고 하는데, 글은 아직 분석 중으로 온다 (상태와 글이 잠깐 어긋남)
      server.answerJson(statusKey, {'status': 'DONE'});
      await tester.pump(const Duration(seconds: 2));
      await tester.pump();
      expect(statusAsks(server), 1);
      expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);

      // 다음 차례에 다시 묻고, 이번에는 끝난 글이 온다
      server.answerJson('GET /api/posts/203', confirmedPostJson());
      await tester.pump(const Duration(seconds: 2));
      await tester.pumpAndSettle();
      expect(statusAsks(server), 2);
      expect(find.textContaining('데친굴'), findsOneWidget);
      await tester.pump(const Duration(seconds: 10));
      expect(statusAsks(server), 2);
    },
  );

  testWidgets('상태의 답을 기다리는 사이에 화면을 나가면, 답이 와도 오류 없이 더 부르지 않는다 (JM-130 검토)', (
    tester,
  ) async {
    final server = await showPost(tester, pendingPost());
    final answer = Completer<http.Response>();
    server.held[statusKey] = answer.future;
    await tester.pump(const Duration(seconds: 2));
    expect(statusAsks(server), 1);
    final before = server.received.length;

    await tester.pumpWidget(const MaterialApp(home: SizedBox()));
    answer.complete(jsonResponse({'status': 'DONE'}));
    await tester.pump(const Duration(seconds: 10));

    expect(server.received, hasLength(before));
    expect(tester.takeException(), isNull);
  });

  testWidgets('분석이 끝난 글은 묻지 않는다 (JM-130)', (tester) async {
    final server = await showPost(tester, confirmedPostJson());
    await tester.pump(const Duration(seconds: 10));
    expect(statusAsks(server), 0);
  });

  testWidgets('묻는 사이에 화면을 나가면 더 묻지 않는다 (JM-130)', (tester) async {
    final server = await showPost(tester, pendingPost());
    server.answerJson(statusKey, {'status': 'PENDING'});
    await tester.pump(const Duration(seconds: 2));
    expect(statusAsks(server), 1);

    await tester.pumpWidget(const MaterialApp(home: SizedBox()));
    await tester.pump(const Duration(seconds: 10));
    expect(statusAsks(server), 1);
  });

  testWidgets('방금 올린 글의 상세(recordView: false)는 앱 조회 기록을 보내지 않는다 (JM-130)', (
    tester,
  ) async {
    final server = await showPost(
      tester,
      confirmedPostJson(),
      recordView: false,
    );
    expect(server.received, [
      'GET /api/posts/203',
      'GET /api/posts/203/comments',
    ]);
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

  testWidgets(
    '좋아요: 분석 칸 아래에 숫자와 빈 하트, 누르면 서버가 센 수와 채운 하트, 다시 누를 수 없다 (JM-127)',
    (tester) async {
      final server = await showPost(tester, confirmedPostJson());
      // 그사이 다른 사람이 누른 것까지 서버가 센다: 4에서 6으로
      server.answerJson('POST /api/posts/203/like', {'likeCount': 6});

      expect(find.text('좋아요 4'), findsOneWidget);
      expect(heart(Icons.favorite_border), findsOneWidget);
      // 분석 칸의 마지막 안내 아래에 있다 (웹과 같은 자리)
      expect(
        tester.getTopLeft(find.text('좋아요 4')).dy,
        greaterThan(
          tester
              .getBottomLeft(
                find.text('AI 추정치이며 실제와 다를 수 있습니다. 의료나 영양 상담을 대신하지 않습니다.'),
              )
              .dy,
        ),
      );

      await tester.tap(likeTap());
      await tester.pumpAndSettle();
      expect(find.text('좋아요 6'), findsOneWidget);
      expect(heart(Icons.favorite), findsOneWidget);
      expect(heart(Icons.favorite_border), findsNothing);
      // 휴대폰에 남겼다 (웹의 브라우저 저장소와 같은 열쇠)
      final store = await SharedPreferences.getInstance();
      expect(store.getBool('liked:203'), isTrue);

      // 또 눌러도 보내지 않는다 (취소도 없다)
      await tester.tap(likeTap());
      await tester.pumpAndSettle();
      expect(likesSent(server), 1);
      expect(find.text('좋아요 6'), findsOneWidget);
    },
  );

  testWidgets('전에 이 휴대폰에서 누른 글은 처음부터 채운 하트이고 누를 수 없다 (JM-127)', (tester) async {
    final server = await showPost(
      tester,
      confirmedPostJson(),
      stored: {'liked:203': true},
    );
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});

    expect(find.text('좋아요 4'), findsOneWidget);
    expect(heart(Icons.favorite), findsOneWidget);
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(likesSent(server), 0);
    expect(find.text('좋아요 4'), findsOneWidget);
  });

  testWidgets('다른 글을 누른 기록은 이 글과 상관없다 (JM-127)', (tester) async {
    final server = await showPost(
      tester,
      confirmedPostJson(),
      stored: {'liked:20': true, 'liked:2031': true},
    );
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});

    expect(heart(Icons.favorite_border), findsOneWidget);
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(likesSent(server), 1);
    expect(find.text('좋아요 5'), findsOneWidget);
  });

  testWidgets('좋아요가 한 글에 몰리면(429) 웹과 같은 안내, 숫자는 그대로이고 다시 누를 수 있다 (JM-127)', (
    tester,
  ) async {
    final server = await showPost(tester, confirmedPostJson());
    server.answerJson('POST /api/posts/203/like', {
      'code': 'TOO_MANY_LIKES',
      'message': '이 글에 좋아요가 한꺼번에 너무 많이 눌렸습니다. 잠시 후 다시 눌러 주세요.',
      'traceId': 'abc',
    }, status: 429);

    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(find.text('지금은 이 글에 좋아요가 몰려 있어요. 잠시 후 다시 눌러 주세요.'), findsOneWidget);
    expect(find.text('좋아요 4'), findsOneWidget);
    expect(heart(Icons.favorite_border), findsOneWidget);
    final store = await SharedPreferences.getInstance();
    expect(store.getBool('liked:203'), isNull);

    // 다시 누를 수 있다. 이번에는 오른다
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(likesSent(server), 2);
    expect(find.text('좋아요 5'), findsOneWidget);
    expect(heart(Icons.favorite), findsOneWidget);
  });

  testWidgets('없는 글이나 지운 글이면(404) 안내한다 (JM-127)', (tester) async {
    final server = await showPost(tester, confirmedPostJson());
    server.answerJson('POST /api/posts/203/like', {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);

    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
    expect(find.text('좋아요 4'), findsOneWidget);
    expect(heart(Icons.favorite_border), findsOneWidget);
  });

  testWidgets('답을 기다리는 동안 또 눌러도 한 번만 보내고, 연결이 끊기면 안내하고 다시 누를 수 있다 (JM-127)', (
    tester,
  ) async {
    final server = await showPost(tester, confirmedPostJson());
    final answer = Completer<http.Response>();
    server.held['POST /api/posts/203/like'] = answer.future;

    await tester.tap(likeTap());
    await tester.pump();
    await tester.tap(likeTap());
    await tester.pump();
    expect(likesSent(server), 1);
    // 기다리는 동안은 아직 빈 하트와 그 전의 숫자
    expect(find.text('좋아요 4'), findsOneWidget);
    expect(heart(Icons.favorite_border), findsOneWidget);

    answer.completeError(http.ClientException('끊김'));
    await tester.pumpAndSettle();
    expect(find.text('좋아요를 보내지 못했어요. 잠시 뒤에 다시 눌러 주세요.'), findsOneWidget);
    expect(find.text('좋아요 4'), findsOneWidget);

    // 붙잡아 둔 답은 한 번 쓰면 지워져서, 이번에는 정해 둔 답이 온다
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(likesSent(server), 2);
    expect(find.text('좋아요 5'), findsOneWidget);
  });

  testWidgets(
    '서버가 좋아요 수를 보내지 않으면(JM-127 배포 전) 숫자 없이 "좋아요", 누르면 서버가 센 수 (JM-127)',
    (tester) async {
      final json = confirmedPostJson();
      json.remove('likeCount');
      final server = await showPost(tester, json);
      server.answerJson('POST /api/posts/203/like', {'likeCount': 1});

      expect(find.text('좋아요'), findsOneWidget);
      await tester.tap(likeTap());
      await tester.pumpAndSettle();
      expect(find.text('좋아요 1'), findsOneWidget);
    },
  );

  testWidgets('화면 읽기 프로그램: "좋아요 4" 단추, 누른 뒤에는 선택됨이고 누를 수 없다 (JM-127)', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    final server = await showPost(tester, confirmedPostJson());
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});

    expect(
      tester.getSemantics(likeTap()),
      isSemantics(
        label: '좋아요 4',
        isButton: true,
        isEnabled: true,
        hasTapAction: true,
        isSelected: false,
      ),
    );
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(
      tester.getSemantics(likeTap()),
      isSemantics(
        label: '좋아요 5',
        isButton: true,
        isEnabled: false,
        hasTapAction: false,
        isSelected: true,
      ),
    );
    semantics.dispose();
  });

  testWidgets('새로 고친 글이 좋아요의 답보다 늦게 와서 더 작은 수를 가져와도 수를 줄이지 않는다 (JM-127)', (
    tester,
  ) async {
    final server = await showPost(tester, confirmedPostJson());
    server.answerJson('POST /api/posts/203/like', {'likeCount': 6});
    // 당겨서 새로 고친 답은 붙잡아 둔다 (좋아요를 누르기 전에 서버가 읽은 4)
    final refreshed = Completer<http.Response>();
    server.held['GET /api/posts/203'] = refreshed.future;
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    // 새로 고침 표시가 도는 동안은 화면이 멈추지 않아서, pumpAndSettle 대신 시간을 정해 넘긴다
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    expect(
      server.received.where((key) => key == 'GET /api/posts/203'),
      hasLength(2),
    );

    // 새로 고침의 답을 기다리는 사이에 좋아요를 누른다
    await tester.tap(likeTap());
    await tester.pump();
    await tester.pump();
    expect(find.text('좋아요 6'), findsOneWidget);

    // 늦게 온 새로 고침의 답(4)으로 수를 줄이지 않는다 (좋아요는 취소가 없다)
    refreshed.complete(jsonResponse(confirmedPostJson()));
    await tester.pumpAndSettle();
    expect(find.text('좋아요 6'), findsOneWidget);
    expect(heart(Icons.favorite), findsOneWidget);
  });

  testWidgets('좋아요의 답이 새로 고친 글보다 늦게 와서 더 작은 수를 가져와도 수를 줄이지 않는다 (JM-127)', (
    tester,
  ) async {
    final server = await showPost(tester, confirmedPostJson());
    final answer = Completer<http.Response>();
    server.held['POST /api/posts/203/like'] = answer.future;
    await tester.tap(likeTap());
    await tester.pump();

    // 답을 기다리는 사이에 새로 고친 글에는 다른 사람들의 좋아요까지 7
    final json = confirmedPostJson();
    json['likeCount'] = 7;
    server.answerJson('GET /api/posts/203', json);
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    await tester.pumpAndSettle();
    expect(find.text('좋아요 7'), findsOneWidget);

    // 늦게 온 좋아요의 답(6)으로 수를 줄이지 않고 하트만 채운다
    answer.complete(jsonResponse({'likeCount': 6}));
    await tester.pumpAndSettle();
    expect(find.text('좋아요 7'), findsOneWidget);
    expect(heart(Icons.favorite), findsOneWidget);
  });

  testWidgets('누르는 자리는 위아래로 넓혀 48 이상이고, 보이는 단추는 전처럼 분석 칸 아래 20에 있다 (JM-127)', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    final server = await showPost(tester, confirmedPostJson());
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});

    // 안드로이드의 기준: 누르는 것은 가로세로 48 이상 (플러터의 기본 단추와 같다)
    await expectLater(tester, meetsGuideline(androidTapTargetGuideline));
    // 보이는 단추는 48보다 낮다
    final visible = tester.getRect(likeTap());
    expect(visible.height, lessThan(48));
    expect(
      visible.top - tester.getBottomLeft(find.byType(AnalysisSection)).dy,
      closeTo(20, 0.5),
    );

    // 보이는 단추의 위 테두리보다 3만큼 위를 눌러도 보낸다
    await tester.tapAt(visible.topLeft + const Offset(20, -3));
    await tester.pumpAndSettle();
    expect(likesSent(server), 1);
    expect(find.text('좋아요 5'), findsOneWidget);
    semantics.dispose();
  });

  testWidgets('글자를 아주 크게 키운 좁은 화면에서도 좋아요 단추는 넘치지 않고 글자가 줄을 바꾼다 (JM-127)', (
    tester,
  ) async {
    // 360 폭 안드로이드에 글자 크기 3.1배 (아이폰의 가장 큰 접근성 글자 크기와 비슷하다)
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    tester.platformDispatcher.textScaleFactorTestValue = 3.1;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    // 글 상세와 같은 양옆 띄움 16의 목록에 단추만 그린다
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: ListView(
            padding: const EdgeInsets.all(16),
            children: [LikeButton(count: 1234, liked: false, onPressed: () {})],
          ),
        ),
      ),
    );

    expect(tester.takeException(), isNull);
    expect(find.text('좋아요 1234'), findsOneWidget);
    expect(tester.getRect(likeTap()).right, lessThanOrEqualTo(360 - 16));
  });

  testWidgets('답을 기다리는 사이에 화면을 나간 뒤 실패해도 오류 없이 넘어가고, 휴대폰에 남기지 않는다 (JM-127)', (
    tester,
  ) async {
    final server = await showPost(tester, confirmedPostJson());
    final answer = Completer<http.Response>();
    server.held['POST /api/posts/203/like'] = answer.future;
    await tester.tap(likeTap());
    await tester.pump();

    // 화면을 나간다 (상세 화면이 없어진다)
    await tester.pumpWidget(const SizedBox());
    answer.completeError(http.ClientException('끊김'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    final store = await SharedPreferences.getInstance();
    expect(store.getBool('liked:203'), isNull);
  });
}
