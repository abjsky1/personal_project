import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:jjikmuk/post_edit_forms.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 글 상세의 메모 수정, 글 삭제, 확정 칸을 본다 (JM-135, 웹 글 상세와 같은 칸과 문구)
void main() {
  setUp(() {
    LikedPosts.forgetSending();
  });

  // 글 203의 답을 정해 두고, 피드(글자 "피드") 위에 상세 화면을 연다. 지운 뒤 피드로 돌아가는 것을 본다
  // password: 이 앱에서 방금 올린 글이면 그때의 비밀번호
  // events: 상세가 피드에 알린 것 ("카드 빼기", 받은 글마다 "카드 칼로리 n")
  Future<({FakeServer server, List<String> events})> showPost(
    WidgetTester tester,
    Map<String, dynamic> json, {
    String? password,
  }) async {
    SharedPreferences.setMockInitialValues({});
    final server = FakeServer();
    server.answerJson('GET /api/posts/203', json);
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    // 테스트 화면을 세로로 길게 한다 (분석 칸 아래의 확정 칸까지 한 화면에 그린다)
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final events = <String>[];
    final navigator = GlobalKey<NavigatorState>();
    await tester.pumpWidget(
      MaterialApp(
        navigatorKey: navigator,
        home: const Scaffold(body: Text('피드')),
      ),
    );
    navigator.currentState!.push(
      MaterialPageRoute(
        builder: (context) => PostDetailPage(
          api: api,
          postId: 203,
          password: password,
          onGone: () => events.add('카드 빼기'),
          onLoaded: (post) {
            final analysis = post.analysis;
            final kcal =
                analysis?.confirmedTotals?.kcal ?? analysis?.aiTotals?.kcal;
            events.add('카드 칼로리 $kcal');
          },
        ),
      ),
    );
    await tester.pumpAndSettle();
    return (server: server, events: events);
  }

  // 칸 안에서 찾는다
  Finder inMemo(Finder finder) {
    return find.descendant(of: find.byType(MemoEditForm), matching: finder);
  }

  Finder inDelete(Finder finder) {
    return find.descendant(
      of: find.byType(CommentDeleteForm),
      matching: finder,
    );
  }

  Finder inConfirm(Finder finder) {
    return find.descendant(of: find.byType(ConfirmForm), matching: finder);
  }

  // 확정 칸의 고르는 칸(row번째 음식)에서 text를 고른다
  Future<void> pick(WidgetTester tester, int row, String text) async {
    await tester.tap(find.byType(DropdownButton<String>).at(row));
    await tester.pumpAndSettle();
    // 펼친 목록은 화면 맨 위에 그려져서 마지막으로 찾힌다 (고른 것은 단추 안에도 보인다)
    await tester.tap(find.text(text).last);
    await tester.pumpAndSettle();
  }

  // 그 주소로 보낸 요청의 수
  int sent(FakeServer server, String key) {
    return server.received.where((received) => received == key).length;
  }

  const memoKey = 'POST /api/posts/203/memo';
  const deleteKey = 'POST /api/posts/203/delete';
  const confirmKey = 'POST /api/posts/203/confirm';

  testWidgets('비회원의 글에는 "메모 수정", "글 삭제"와 확정 칸이 있다. 내 글이 아닌 회원의 글에는 없다', (
    tester,
  ) async {
    await showPost(tester, unconfirmedPostJson());
    expect(find.text('메모 수정'), findsOneWidget);
    expect(find.text('글 삭제'), findsOneWidget);
    expect(find.text('후보에서 고르거나 직접 적어서 확정하기'), findsOneWidget);
    // 처음에는 모두 접혀 있다 (방금 올린 글이 아니면 확정 칸도 접혀 있다, 웹과 같다)
    expect(find.byType(MemoEditForm), findsNothing);
    expect(find.byType(CommentDeleteForm), findsNothing);
    expect(find.byType(DropdownButton<String>), findsNothing);

    // 회원의 글 (passwordPost가 false, 로그인하지 않아 내 글이 아님): 후보가 있어도 고치는 칸이 하나도 없다
    // 로그인한 회원 자신의 글(mine)은 member_login_test.dart (JM-136)
    final member = unconfirmedPostJson();
    member['passwordPost'] = false;
    await showPost(tester, member);
    expect(find.text('메모 수정'), findsNothing);
    expect(find.text('글 삭제'), findsNothing);
    expect(find.text('후보에서 고르거나 직접 적어서 확정하기'), findsNothing);
  });

  testWidgets(
    '메모 수정: 펼치면 지금의 메모를 채우고 위의 메모는 숨는다. 빈 비밀번호는 보내지 않고, 틀리면 서버의 문구, 고치면 고친 메모로 바꾸고 접는다',
    (tester) async {
      final (:server, :events) = await showPost(tester, unconfirmedPostJson());
      await tester.tap(find.text('메모 수정'));
      await tester.pumpAndSettle();
      // 1. 메모 칸에 지금의 메모. 위의 메모 글자는 숨어서 한 번만 보인다 (웹과 같다)
      expect(inMemo(find.text('점심 찌개')), findsOneWidget);
      expect(find.text('점심 찌개'), findsOneWidget);
      expect(
        find.text('글을 올릴 때 넣은 비밀번호를 입력해 주세요. 메모를 비우고 저장하면 메모가 없어져요.'),
        findsOneWidget,
      );
      // "글 삭제"를 펼치면 메모 수정은 접힌다 (웹의 같은 name을 단 details)
      await tester.tap(find.text('글 삭제'));
      await tester.pumpAndSettle();
      expect(find.byType(MemoEditForm), findsNothing);
      expect(find.byType(CommentDeleteForm), findsOneWidget);
      await tester.tap(find.text('메모 수정'));
      await tester.pumpAndSettle();
      expect(find.byType(CommentDeleteForm), findsNothing);

      // 2. 빈 비밀번호: 보내지 않고 웹과 같은 문구
      final fields = inMemo(find.byType(TextField));
      await tester.enterText(fields.at(0), '저녁 찌개로 고침');
      await tester.tap(inMemo(find.text('저장')));
      await tester.pumpAndSettle();
      expect(find.text('비밀번호를 입력해 주세요.'), findsOneWidget);
      expect(sent(server, memoKey), 0);

      // 3. 틀린 비밀번호: 서버의 문구를 칸 아래에. 쓴 메모는 그대로
      server.answerJson(memoKey, {
        'code': 'INVALID_PASSWORD',
        'message': '비밀번호가 맞지 않습니다.',
        'traceId': 'a',
      }, status: 403);
      await tester.enterText(fields.at(1), '9999');
      await tester.tap(inMemo(find.text('저장')));
      await tester.pumpAndSettle();
      expect(find.text('비밀번호가 맞지 않습니다.'), findsOneWidget);
      expect(find.text('비밀번호를 입력해 주세요.'), findsNothing);
      expect(inMemo(find.text('저녁 찌개로 고침')), findsOneWidget);

      // 4. 맞는 비밀번호: 서버가 준 글(앞뒤 빈칸을 뗀 메모)로 바꾸고 칸을 접는다
      final fixed = unconfirmedPostJson();
      fixed['memo'] = '저녁 찌개로 고침';
      server.answerJson(memoKey, fixed);
      await tester.enterText(fields.at(1), '1234');
      await tester.tap(inMemo(find.text('저장')));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, memoKey), {
        'memo': '저녁 찌개로 고침',
        'password': '1234',
      });
      expect(find.byType(MemoEditForm), findsNothing);
      expect(find.text('저녁 찌개로 고침'), findsOneWidget);
      expect(find.text('점심 찌개'), findsNothing);
      expect(events.last, '카드 칼로리 530.8');

      // 5. 다시 펼치면 고친 메모가 채워져 있고, 비밀번호 칸은 비어 있다
      await tester.tap(find.text('메모 수정'));
      await tester.pumpAndSettle();
      expect(inMemo(find.text('저녁 찌개로 고침')), findsOneWidget);
      expect(
        tester
            .widget<TextField>(inMemo(find.byType(TextField)).at(1))
            .controller!
            .text,
        isEmpty,
      );
    },
  );

  testWidgets('메모 수정: 서버의 칸 문구(300자)를 칸 아래에 보인다', (tester) async {
    final (:server, :events) = await showPost(tester, unconfirmedPostJson());
    server.answerJson(memoKey, {
      'code': 'INVALID_REQUEST',
      'message': '요청 내용이 올바르지 않습니다.',
      'traceId': 'a',
      'fieldErrors': [
        {'field': 'memo', 'message': '메모는 300자까지 쓸 수 있어요.'},
      ],
    }, status: 400);
    await tester.tap(find.text('메모 수정'));
    await tester.pumpAndSettle();
    await tester.enterText(inMemo(find.byType(TextField)).at(1), '1234');
    await tester.tap(inMemo(find.text('저장')));
    await tester.pumpAndSettle();
    expect(find.text('메모는 300자까지 쓸 수 있어요.'), findsOneWidget);
    expect(find.byType(MemoEditForm), findsOneWidget);
  });

  testWidgets(
    '글 삭제: 빈 비밀번호는 보내지 않고, 묻는 창에서 취소하면 보내지 않는다. 틀리면 서버의 문구, 지우면 피드로 돌아가 카드를 뺀다',
    (tester) async {
      final (:server, :events) = await showPost(tester, unconfirmedPostJson());
      await tester.tap(find.text('글 삭제'));
      await tester.pumpAndSettle();

      // 1. 빈 비밀번호: 보내지 않고 묻지도 않는다
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      expect(find.text('비밀번호를 입력해 주세요.'), findsOneWidget);
      expect(find.text('정말 삭제할까요?'), findsNothing);

      // 2. 묻는 창 (웹의 confirm()과 같은 질문)에서 취소하면 보내지 않는다
      await tester.enterText(inDelete(find.byType(TextField)), '9999');
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      expect(find.text('정말 삭제할까요?'), findsOneWidget);
      await tester.tap(find.text('취소'));
      await tester.pumpAndSettle();
      expect(sent(server, deleteKey), 0);

      // 3. 틀린 비밀번호: 서버의 문구. 화면은 그대로
      server.answerJson(deleteKey, {
        'code': 'INVALID_PASSWORD',
        'message': '비밀번호가 맞지 않습니다.',
        'traceId': 'a',
      }, status: 403);
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, deleteKey), {'password': '9999'});
      expect(find.text('비밀번호가 맞지 않습니다.'), findsOneWidget);
      expect(find.text('찌개러'), findsOneWidget);
      expect(events, isNot(contains('카드 빼기')));

      // 4. 맞는 비밀번호: 지우는 동안 "삭제하는 중…", 지우면 피드로 돌아가고 카드를 뺀다
      final deleted = Completer<http.Response>();
      server.held[deleteKey] = deleted.future;
      await tester.enterText(inDelete(find.byType(TextField)), '1234');
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pump();
      expect(find.text('삭제하는 중…'), findsOneWidget);
      deleted.complete(http.Response('', 204));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, deleteKey), {'password': '1234'});
      expect(find.text('피드'), findsOneWidget);
      expect(find.text('찌개러'), findsNothing);
      expect(events, contains('카드 빼기'));
    },
  );

  testWidgets('글 삭제: 이미 지운 글(404)이면 안내 화면으로 바꾸고 카드를 뺀다', (tester) async {
    final (:server, :events) = await showPost(tester, unconfirmedPostJson());
    server.answerJson(deleteKey, {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'a',
    }, status: 404);
    await tester.tap(find.text('글 삭제'));
    await tester.pumpAndSettle();
    await tester.enterText(inDelete(find.byType(TextField)), '1234');
    await tester.tap(inDelete(find.text('삭제')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('확인'));
    await tester.pumpAndSettle();
    expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
    expect(events, contains('카드 빼기'));
  });

  testWidgets(
    '확정 칸: 음식마다 후보와 양과 칼로리, 합계. 고르거나 양을 고치면 다시 계산하고, 직접 적기는 이름 칸, 빼면 흐려진다',
    (tester) async {
      await showPost(tester, unconfirmedPostJson());
      await tester.tap(find.text('후보에서 고르거나 직접 적어서 확정하기'));
      await tester.pumpAndSettle();

      // 1. 처음: 음식마다 AI의 첫 답과 AI가 본 양 (김치찌개 400g 220kcal, 공기밥 210g 311kcal), 합계 531kcal
      expect(inConfirm(find.text('김치찌개 (AI의 첫 답)')), findsOneWidget);
      expect(inConfirm(find.text('공기밥 (AI의 첫 답)')), findsOneWidget);
      expect(inConfirm(find.text('400')), findsOneWidget);
      expect(inConfirm(find.text('210')), findsOneWidget);
      expect(inConfirm(find.text('220 kcal')), findsOneWidget);
      expect(inConfirm(find.text('311 kcal')), findsOneWidget);
      expect(inConfirm(find.text('합계 531 kcal')), findsOneWidget);
      expect(find.text('글을 올릴 때 넣은 비밀번호를 입력해 주세요.'), findsOneWidget);
      expect(
        find.text(
          '확정은 한 번만 할 수 있고, 확정한 뒤에는 바꿀 수 없어요. 후보에 없는 음식은 이름을 직접 적으면 AI가 사진과 함께 보고 다시 계산해요 (글마다 한 번).',
        ),
        findsOneWidget,
      );

      // 2. 고르는 칸의 선택지: 후보 셋, 직접 적기, 빼기 (웹과 같은 글)
      await tester.tap(find.byType(DropdownButton<String>).at(0));
      await tester.pumpAndSettle();
      for (final text in ['부대찌개', '순두부찌개', '후보에 없어요 (직접 적기)', '이 음식 아님 (빼기)']) {
        expect(find.text(text), findsWidgets, reason: text);
      }
      await tester.tap(find.text('부대찌개').last);
      await tester.pumpAndSettle();
      // 부대찌개 100g당 85kcal × 400g = 340
      expect(inConfirm(find.text('340 kcal')), findsOneWidget);
      expect(inConfirm(find.text('합계 651 kcal')), findsOneWidget);

      // 3. 양을 고치면 바로 다시 계산한다 (밥 105g: 148 × 1.05 = 155.4 → 155)
      await tester.enterText(inConfirm(find.byType(TextField)).at(1), '105');
      await tester.pump();
      expect(inConfirm(find.text('155 kcal')), findsOneWidget);
      expect(inConfirm(find.text('합계 495 kcal')), findsOneWidget);

      // 4. 직접 적기: 이름 칸이 생기고 그 줄의 칼로리 자리에는 안내, 합계는 나머지 뒤에 덧붙인다
      await pick(tester, 0, '후보에 없어요 (직접 적기)');
      expect(inConfirm(find.text('음식 이름 (예: 마라샹궈)')), findsOneWidget);
      expect(inConfirm(find.text('확정할 때 AI가 계산')), findsOneWidget);
      expect(inConfirm(find.text('합계 155 kcal + 직접 적은 음식')), findsOneWidget);

      // 5. 빼기: 양과 칼로리가 흐려지고 합계에서 빠진다. 남은 것이 직접 적은 음식뿐이면 합계 자리에 안내만
      await pick(tester, 1, '이 음식 아님 (빼기)');
      expect(inConfirm(find.text('합계 확정할 때 AI가 계산')), findsOneWidget);
      final riceAmount = inConfirm(find.byType(TextField)).at(2);
      expect(
        tester
            .widget<Opacity>(
              find
                  .ancestor(of: riceAmount, matching: find.byType(Opacity))
                  .first,
            )
            .opacity,
        0.4,
      );
    },
  );

  testWidgets('확정: 빈 비밀번호와 맞지 않는 양은 보내지 않는다. 묻는 창에서 확인하면 보내고, 확정한 글로 바꾼다', (
    tester,
  ) async {
    final (:server, :events) = await showPost(tester, unconfirmedPostJson());
    await tester.tap(find.text('후보에서 고르거나 직접 적어서 확정하기'));
    await tester.pumpAndSettle();
    final fields = inConfirm(find.byType(TextField));

    // 1. 빈 비밀번호
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    expect(find.text('비밀번호를 입력해 주세요.'), findsOneWidget);

    // 2. 양이 0이거나 5,000을 넘으면 서버와 같은 문구 (보내지 않고 묻지도 않는다)
    await tester.enterText(fields.at(2), '1234');
    for (final amount in ['0', '5001', '']) {
      await tester.enterText(fields.at(0), amount);
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      expect(find.text(invalidConfirmText), findsOneWidget, reason: amount);
      expect(find.byType(AlertDialog), findsNothing);
    }
    // 둘 다 빼도 막는다 (음식은 하나 이상)
    await tester.enterText(fields.at(0), '300');
    await pick(tester, 0, '이 음식 아님 (빼기)');
    await pick(tester, 1, '이 음식 아님 (빼기)');
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    expect(find.text(invalidConfirmText), findsOneWidget);
    expect(sent(server, confirmKey), 0);

    // 3. 부대찌개 300g, 공기밥 105g으로 고치고 누른다: 묻는 창에서 취소하면 보내지 않는다
    await pick(tester, 0, '부대찌개');
    await pick(tester, 1, '공기밥 (AI의 첫 답)');
    await tester.enterText(fields.at(1), '105');
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    expect(find.text('확정하면 다시 바꿀 수 없어요. 확정할까요?'), findsOneWidget);
    await tester.tap(find.text('취소'));
    await tester.pumpAndSettle();
    expect(sent(server, confirmKey), 0);

    // 4. 확인: 보내는 동안 "확정하는 중…", 확정하면 서버가 준 글로 바꾼다
    final answer = Completer<http.Response>();
    server.held[confirmKey] = answer.future;
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('확인'));
    await tester.pump();
    expect(find.text('확정하는 중…'), findsOneWidget);
    answer.complete(jsonResponse(confirmedAfterEditJson()));
    await tester.pumpAndSettle();
    expect(lastJsonBody(server, confirmKey), {
      'password': '1234',
      'foods': [
        {'pick': '1', 'amount': '300', 'name': ''},
        {'pick': '0', 'amount': '105', 'name': ''},
      ],
    });
    // REAL 줄이 생기고 확정 칸은 없어진다 (확정은 한 번뿐). 피드 카드의 칼로리도 확정한 값이 된다
    expect(find.byType(ConfirmForm), findsNothing);
    expect(find.text('410 kcal'), findsOneWidget);
    expect(find.text('REAL은 사진을 올린 사람이 확정한 값이에요.'), findsOneWidget);
    expect(events.last, '카드 칼로리 410.4');
  });

  testWidgets(
    '방금 올린 글: 확정 칸이 펼쳐져 있고, 비밀번호를 묻지 않고 그때의 비밀번호를 보낸다. 직접 적으면 "AI가 계산하는 중…"',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      // 처음부터 펼쳐져 있고 비밀번호 칸이 없다 (양 칸 둘뿐)
      expect(find.byType(DropdownButton<String>), findsNWidgets(2));
      expect(inConfirm(find.byType(TextField)), findsNWidgets(2));
      expect(find.text('이 앱에서 방금 올린 글이라 비밀번호 없이 확정할 수 있어요.'), findsOneWidget);
      expect(find.text('글을 올릴 때 넣은 비밀번호를 입력해 주세요.'), findsNothing);

      // 직접 적기: 이름이 없으면 보내지 않는다
      await pick(tester, 0, '후보에 없어요 (직접 적기)');
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      expect(find.text(invalidConfirmText), findsOneWidget);

      await tester.enterText(inConfirm(find.byType(TextField)).at(0), '마라샹궈');
      // 답을 붙잡아 두고 누른다 (AI의 답을 기다리는 동안)
      final answer = Completer<http.Response>();
      server.held[confirmKey] = answer.future;
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      // 직접 적은 음식이 있으면 직접 적기도 한 번뿐이라고 함께 묻는다
      expect(
        find.text('확정하면 다시 바꿀 수 없어요. 직접 적기도 글마다 한 번만 쓸 수 있어요. 확정할까요?'),
        findsOneWidget,
      );
      await tester.tap(find.text('확인'));
      await tester.pump();
      expect(find.text('AI가 계산하는 중…'), findsOneWidget);
      // 기다리는 동안 또 눌러도 보내지 않는다
      await tester.tap(find.text('AI가 계산하는 중…'));
      await tester.pump();
      expect(sent(server, confirmKey), 1);
      answer.complete(jsonResponse(confirmedAfterEditJson()));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, confirmKey), {
        'password': '4321',
        'foods': [
          {'pick': 'typed', 'amount': '400', 'name': '마라샹궈'},
          {'pick': '0', 'amount': '210', 'name': ''},
        ],
      });
      expect(find.byType(ConfirmForm), findsNothing);
    },
  );

  testWidgets(
    '직접 적은 것이 음식이 아니면 서버의 문구를 보이고, 글을 다시 받아 직접 적기 선택이 없어진다 (그 줄은 첫 후보로)',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      await pick(tester, 0, '후보에 없어요 (직접 적기)');
      await tester.enterText(inConfirm(find.byType(TextField)).at(0), '자동차');
      await tester.enterText(inConfirm(find.byType(TextField)).at(1), '300');
      const notFood =
          '직접 적은 이름을 AI가 음식으로 보지 않아서 확정하지 못했어요. 직접 적기는 글마다 한 번이라, 이제 후보에서 골라 확정해 주세요.';
      server.answerJson(confirmKey, {
        'code': 'TYPED_NOT_FOOD',
        'message': notFood,
        'traceId': 'a',
      }, status: 400);
      // 다시 받은 글: 직접 적기를 썼다 (typedAllowed false)
      final used = unconfirmedPostJson();
      (used['analysis'] as Map<String, dynamic>)['typedAllowed'] = false;
      server.answerJson('GET /api/posts/203', used);

      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();

      expect(find.text(notFood), findsOneWidget);
      expect(sent(server, 'GET /api/posts/203'), 2);
      // 직접 적기를 고른 줄은 첫 후보로 돌아가고 이름 칸이 없어진다. 적어 둔 양은 그대로
      expect(inConfirm(find.text('김치찌개 (AI의 첫 답)')), findsOneWidget);
      expect(inConfirm(find.text('음식 이름 (예: 마라샹궈)')), findsNothing);
      expect(inConfirm(find.text('300')), findsOneWidget);
      expect(
        find.text(
          '확정은 한 번만 할 수 있고, 확정한 뒤에는 바꿀 수 없어요. 직접 적기는 이미 한 번 써서, 이제 후보에서만 고를 수 있어요.',
        ),
        findsOneWidget,
      );
      await tester.tap(find.byType(DropdownButton<String>).at(0));
      await tester.pumpAndSettle();
      expect(find.text('후보에 없어요 (직접 적기)'), findsNothing);
    },
  );

  testWidgets('방금 올린 글인데 비밀번호가 맞지 않으면 비밀번호 칸을 보인다', (tester) async {
    final (:server, :events) = await showPost(
      tester,
      unconfirmedPostJson(),
      password: '4321',
    );
    server.answerJson(confirmKey, {
      'code': 'INVALID_PASSWORD',
      'message': '비밀번호가 맞지 않습니다.',
      'traceId': 'a',
    }, status: 403);
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('확인'));
    await tester.pumpAndSettle();
    expect(find.text('비밀번호가 맞지 않습니다.'), findsOneWidget);
    expect(inConfirm(find.byType(TextField)), findsNWidgets(3));
    expect(find.text('글을 올릴 때 넣은 비밀번호를 입력해 주세요.'), findsOneWidget);
  });

  testWidgets('이미 확정한 글(409)이면 화면 아래에 알리고 글을 다시 받는다 (확정 칸이 없어진다)', (
    tester,
  ) async {
    final (:server, :events) = await showPost(
      tester,
      unconfirmedPostJson(),
      password: '4321',
    );
    server.answerJson(confirmKey, {
      'code': 'ALREADY_CONFIRMED',
      'message': '이미 확정한 글입니다. 확정은 한 번만 할 수 있습니다.',
      'traceId': 'a',
    }, status: 409);
    server.answerJson('GET /api/posts/203', confirmedAfterEditJson());
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('확인'));
    await tester.pumpAndSettle();
    expect(find.text('이미 확정한 글입니다. 확정은 한 번만 할 수 있습니다.'), findsOneWidget);
    expect(find.byType(ConfirmForm), findsNothing);
    expect(find.text('410 kcal'), findsOneWidget);
  });

  testWidgets('확정의 답을 받지 못하면 확정됐는지 모른다고 알리고 글을 다시 받는다', (tester) async {
    final (:server, :events) = await showPost(
      tester,
      unconfirmedPostJson(),
      password: '4321',
    );
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    // 보내는 요청의 연결이 끊긴다 (서버에 닿지 않아 받은 요청에 적히지 않는다)
    server.cutAfterBytes = 0;
    await tester.tap(find.text('확인'));
    await tester.pumpAndSettle();
    // 다시 받은 글이 아직 확정 전이면 문구가 남고 다시 누를 수 있다
    expect(
      find.text('답을 받지 못해 확정됐는지 알 수 없어요. 확정되지 않았으면 다시 눌러 주세요.'),
      findsOneWidget,
    );
    expect(sent(server, 'GET /api/posts/203'), 2);
    expect(
      tester
          .widget<FilledButton>(
            find.ancestor(
              of: inConfirm(find.text('확정')),
              matching: find.byType(FilledButton),
            ),
          )
          .onPressed,
      isNotNull,
    );
  });

  // 확정 칸의 [확정] 단추 (보내는 중이면 "확정하는 중…" 글자라 찾지 못한다)
  FilledButton confirmButton(WidgetTester tester) {
    return tester.widget<FilledButton>(
      find.ancestor(
        of: inConfirm(find.text('확정')),
        matching: find.byType(FilledButton),
      ),
    );
  }

  // 직접 적기를 이미 쓴 글 (다시 받으면 직접 적기 선택이 없어진다)
  Map<String, dynamic> typedUsedJson() {
    final used = unconfirmedPostJson();
    (used['analysis'] as Map<String, dynamic>)['typedAllowed'] = false;
    return used;
  }

  const typedUsedText = '직접 적기는 글마다 한 번만 쓸 수 있어요. 후보에서 골라 확정해 주세요.';

  testWidgets(
    '묻는 창이 열린 사이에 글을 다시 받아 직접 적기가 닫혀도, 누른 때의 값(직접 적은 음식)을 보낸다. 고르지 않은 후보로 확정되지 않는다 (JM-135 검토)',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      await pick(tester, 0, '후보에 없어요 (직접 적기)');
      await tester.enterText(inConfirm(find.byType(TextField)).at(0), '마라샹궈');
      // 1. 당겨서 새로 고친다. 글의 답은 늦게 오고, 그 글은 직접 적기를 이미 쓴 글이다 (앞서 보낸 확정이 썼다)
      final late = Completer<http.Response>();
      server.held['GET /api/posts/203'] = late.future;
      await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
      await tester.pump(const Duration(seconds: 1));
      // 2. 확정을 누르면 직접 적기도 한 번뿐이라고 묻는다
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      expect(
        find.text('확정하면 다시 바꿀 수 없어요. 직접 적기도 글마다 한 번만 쓸 수 있어요. 확정할까요?'),
        findsOneWidget,
      );
      // 3. 묻는 창이 열린 사이에 글이 온다: 직접 적기를 고른 줄이 AI의 첫 답으로 돌아간다
      late.complete(jsonResponse(typedUsedJson()));
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      // 4. 확인하면 누른 때의 값을 보낸다. 서버는 직접 적기를 이미 썼다고 답한다
      server.answerJson(confirmKey, {
        'code': 'TYPED_ALREADY_USED',
        'message': typedUsedText,
        'traceId': 'a',
      }, status: 409);
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, confirmKey), {
        'password': '4321',
        'foods': [
          {'pick': 'typed', 'amount': '400', 'name': '마라샹궈'},
          {'pick': '0', 'amount': '210', 'name': ''},
        ],
      });
      expect(find.text(typedUsedText), findsOneWidget);
      expect(find.byType(ConfirmForm), findsOneWidget);
    },
  );

  testWidgets(
    '확정한 뒤에 늦게 온, 확정하기 전의 글로 되돌리지 않는다. 확정 칸이 다시 생기지 않고 카드의 칼로리도 그대로다 (JM-135 검토)',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      // 1. 당겨서 새로 고친다. 서버는 확정하기 전의 글을 만들었지만 답이 늦게 온다
      final late = Completer<http.Response>();
      server.held['GET /api/posts/203'] = late.future;
      await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
      await tester.pump(const Duration(seconds: 1));
      // 2. 그사이 확정한다
      server.answerJson(confirmKey, confirmedAfterEditJson());
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      await tester.tap(find.text('확인'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      expect(find.byType(ConfirmForm), findsNothing);
      expect(events.last, '카드 칼로리 410.4');
      // 3. 늦은 답이 와도 확정한 화면 그대로다
      late.complete(jsonResponse(unconfirmedPostJson()));
      await tester.pumpAndSettle();
      expect(find.byType(ConfirmForm), findsNothing);
      expect(find.text('410 kcal'), findsOneWidget);
      expect(events.last, '카드 칼로리 410.4');
    },
  );

  testWidgets(
    '이미 확정(409)이라는데 글을 다시 받지 못하면, 확정 칸이 남고 단추를 다시 누를 수 있다 (JM-135 검토)',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      server.answerJson(confirmKey, {
        'code': 'ALREADY_CONFIRMED',
        'message': '이미 확정한 글입니다. 확정은 한 번만 할 수 있습니다.',
        'traceId': 'a',
      }, status: 409);
      server.answers['GET /api/posts/203'] = http.Response('', 500);
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(find.text('이미 확정한 글입니다. 확정은 한 번만 할 수 있습니다.'), findsOneWidget);
      expect(find.byType(ConfirmForm), findsOneWidget);
      expect(find.text('확정하는 중…'), findsNothing);
      expect(confirmButton(tester).onPressed, isNotNull);
    },
  );

  testWidgets(
    '서버 앞단이 까닭 없이 502로 답하면 확정됐는지 모른다고 알리고 글을 다시 받는다 (확정한 뒤에 실패했을 수 있다, JM-135 검토)',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      server.answers[confirmKey] = http.Response(
        '<html>502 Bad Gateway</html>',
        502,
      );
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(
        find.text('답을 받지 못해 확정됐는지 알 수 없어요. 확정되지 않았으면 다시 눌러 주세요.'),
        findsOneWidget,
      );
      expect(sent(server, 'GET /api/posts/203'), 2);
    },
  );

  testWidgets(
    '직접 적은 음식을 보냈다면: 합계가 너무 큰 실패(AI의 답을 받은 뒤)에도 글을 다시 받고, 답을 받지 못하면 기다렸다가 당겨 보라고 한다 (JM-135 검토)',
    (tester) async {
      final (:server, :events) = await showPost(
        tester,
        unconfirmedPostJson(),
        password: '4321',
      );
      await pick(tester, 0, '후보에 없어요 (직접 적기)');
      await tester.enterText(inConfirm(find.byType(TextField)).at(0), '마라샹궈');

      // 1. 답을 받지 못함: 서버가 아직 AI의 답을 기다리고 있을 수 있다
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      server.cutAfterBytes = 0;
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(
        find.text(
          '답을 받지 못해 확정됐는지 알 수 없어요. 직접 적은 음식은 AI가 계산하는 데 30초쯤 걸릴 수 있으니, 잠시 뒤에 당겨서 확인해 주세요.',
        ),
        findsOneWidget,
      );
      expect(sent(server, 'GET /api/posts/203'), 2);

      // 2. 합계가 너무 큼: 직접 적기는 쓴 것이 되어, 다시 받은 글에서 그 줄은 AI의 첫 답으로 돌아간다
      server.answerJson(confirmKey, {
        'code': 'CONFIRMATION_TOO_LARGE',
        'message': '합계가 너무 커서 확정할 수 없어요. 양을 다시 확인해 주세요.',
        'traceId': 'a',
      }, status: 400);
      server.answerJson('GET /api/posts/203', typedUsedJson());
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(find.text('합계가 너무 커서 확정할 수 없어요. 양을 다시 확인해 주세요.'), findsOneWidget);
      expect(sent(server, 'GET /api/posts/203'), 3);
      expect(inConfirm(find.text('김치찌개 (AI의 첫 답)')), findsOneWidget);
    },
  );

  testWidgets('직접 적은 음식을 AI가 아직 계산하는 중(409)이면 서버의 문구를 칸 아래에 보인다', (
    tester,
  ) async {
    final (:server, :events) = await showPost(
      tester,
      unconfirmedPostJson(),
      password: '4321',
    );
    const inProgress = '직접 적은 음식을 AI가 아직 계산하고 있어요. 잠시 뒤에 새로 고쳐서 확정됐는지 확인해 주세요.';
    server.answerJson(confirmKey, {
      'code': 'TYPED_IN_PROGRESS',
      'message': inProgress,
      'traceId': 'a',
    }, status: 409);
    await tester.tap(inConfirm(find.text('확정')));
    await tester.pumpAndSettle();
    await tester.tap(find.text('확인'));
    await tester.pumpAndSettle();
    expect(find.text(inProgress), findsOneWidget);
    expect(find.byType(ConfirmForm), findsOneWidget);
    expect(confirmButton(tester).onPressed, isNotNull);
  });

  testWidgets(
    '당겨서 새로 고쳤더니 지운 글(404)이면 안내 화면으로 바꾸고 카드를 뺀다 (새로 고치지 못했다고 알리지 않는다)',
    (tester) async {
      final (:server, :events) = await showPost(tester, unconfirmedPostJson());
      final gone = {
        'code': 'POST_NOT_FOUND',
        'message': '게시글을 찾을 수 없습니다.',
        'traceId': 'a',
      };
      server.answerJson('GET /api/posts/203', gone, status: 404);
      server.answerJson('GET /api/posts/203/comments', gone, status: 404);
      await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
      expect(find.text('찌개러'), findsNothing);
      expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsNothing);
      expect(events, contains('카드 빼기'));
    },
  );

  // 그 칸에 초점이 있는지 (자판이 올라와 있는지)
  bool focusedIn(WidgetTester tester, Finder field) {
    return tester
        .widget<EditableText>(
          find.descendant(of: field, matching: find.byType(EditableText)),
        )
        .focusNode
        .hasFocus;
  }

  testWidgets('양 칸의 숫자 자판은 칸 밖을 누르면 내려간다 (아이폰의 숫자 자판에는 닫는 단추가 없다)', (
    tester,
  ) async {
    await showPost(tester, unconfirmedPostJson(), password: '4321');
    final amount = inConfirm(find.byType(TextField)).at(0);
    await tester.tap(amount);
    await tester.pump();
    expect(focusedIn(tester, amount), isTrue);
    expect(tester.testTextInput.isVisible, isTrue);
    // 칸 밖(안내 글)을 누르면 내려간다
    await tester.tap(find.text('이 앱에서 방금 올린 글이라 비밀번호 없이 확정할 수 있어요.'));
    await tester.pump();
    expect(focusedIn(tester, amount), isFalse);
    expect(tester.testTextInput.isVisible, isFalse);
    // 다른 양 칸을 누르면 초점만 옮긴다
    await tester.tap(amount);
    await tester.pump();
    await tester.tap(inConfirm(find.byType(TextField)).at(1));
    await tester.pump();
    expect(focusedIn(tester, inConfirm(find.byType(TextField)).at(1)), isTrue);
    expect(tester.testTextInput.isVisible, isTrue);
  });

  testWidgets(
    '확정과 글 삭제는 자판을 내리고 묻는다. 묻는 창을 닫아도 쓰던 칸에 초점이 돌아가 자판이 다시 올라오지 않는다',
    (tester) async {
      await showPost(tester, unconfirmedPostJson(), password: '4321');
      // 1. 확정: 직접 적는 이름을 쓰다가 바로 확정을 누른다
      await pick(tester, 0, '후보에 없어요 (직접 적기)');
      final name = inConfirm(find.byType(TextField)).at(0);
      await tester.enterText(name, '청국장');
      expect(focusedIn(tester, name), isTrue);
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      expect(find.byType(AlertDialog), findsOneWidget);
      expect(tester.testTextInput.isVisible, isFalse);
      await tester.tap(find.text('취소'));
      await tester.pumpAndSettle();
      expect(focusedIn(tester, name), isFalse);
      expect(tester.testTextInput.isVisible, isFalse);
      expect(inConfirm(find.text('청국장')), findsOneWidget);

      // 2. 글 삭제: 비밀번호를 쓰다가 바로 삭제를 누른다
      await tester.tap(find.text('글 삭제'));
      await tester.pumpAndSettle();
      final password = inDelete(find.byType(TextField));
      await tester.enterText(password, '4321');
      expect(focusedIn(tester, password), isTrue);
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      expect(find.text('정말 삭제할까요?'), findsOneWidget);
      await tester.tap(find.text('취소'));
      await tester.pumpAndSettle();
      expect(focusedIn(tester, password), isFalse);
      expect(tester.testTextInput.isVisible, isFalse);
    },
  );
}
