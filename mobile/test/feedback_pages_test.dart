import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/board_list.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/feedback_pages.dart';
import 'package:jjikmuk/feedback_write_page.dart';
import 'package:jjikmuk/formats.dart';
import 'package:jjikmuk/styles.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

// 가짜 서버로 피드백 목록, 상세, 남기기, 지우기를 본다 (JM-134): 웹과 같은 줄과 문구, 서버의 칸 문구, 목록 다시 받기
void main() {
  const listKey = 'GET /api/feedbacks?page=1';
  const writeKey = 'POST /api/feedbacks';
  // 가짜 서버의 피드백은 2026-12-09T05:30:00Z에 남긴 글, 답변은 07:00에 단 답변이다 (휴대폰의 시간대로 보인다)
  final writtenAt = formatDetailTime(DateTime.utc(2026, 12, 9, 5, 30));
  final repliedAt = formatDetailTime(DateTime.utc(2026, 12, 9, 7));

  // 피드백 목록 화면을 그리고 첫 답을 기다린다. 쓰기 칸까지 한 번에 보이게 화면을 세로로 길게 한다
  Future<void> showList(WidgetTester tester, FakeServer server) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    tester.view.physicalSize = const Size(800, 2000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(home: FeedbackListPage(api: api)));
    await tester.pumpAndSettle();
  }

  // 목록에서 그 제목의 줄을 눌러 상세로 간다 (배지와 제목, "답변 있음"이 한 문단이라 문단의 글자로 찾는다)
  Future<void> openFeedback(WidgetTester tester, String title) async {
    await tester.tap(find.textContaining(title, findRichText: true));
    await tester.pumpAndSettle();
  }

  // 상세의 비밀번호 칸 (지우는 칸)
  Finder passwordField() {
    return find.descendant(
      of: find.byType(FeedbackDetailPage),
      matching: find.byType(TextField),
    );
  }

  // 비밀번호를 쓰고 [삭제]를 누른 뒤, 물음에서 고른다 (sure: [삭제]를 누를지)
  Future<void> deleteWith(
    WidgetTester tester,
    String password, {
    bool sure = true,
  }) async {
    await tester.enterText(passwordField(), password);
    await tester.ensureVisible(find.widgetWithText(FilledButton, '삭제'));
    await tester.tap(find.widgetWithText(FilledButton, '삭제'));
    await tester.pumpAndSettle();
    expect(find.text('정말 삭제할까요?'), findsOneWidget);
    await tester.tap(
      find.descendant(
        of: find.byType(AlertDialog),
        matching: find.text(sure ? '삭제' : '취소'),
      ),
    );
    await tester.pumpAndSettle();
  }

  // 쓰기 화면의 입력 칸 (0 제목, 1 내용, 2 닉네임, 3 비밀번호)
  Finder writeField(int index) {
    return find
        .descendant(
          of: find.byType(FeedbackWritePage),
          matching: find.byType(TextField),
        )
        .at(index);
  }

  // 쓰기 화면의 네 칸을 채운다
  Future<void> fillWrite(WidgetTester tester) async {
    await tester.enterText(writeField(0), '앱에서 남긴 제목');
    await tester.enterText(writeField(1), '첫 줄\n둘째 줄');
    await tester.enterText(writeField(2), '앱닉');
    await tester.enterText(writeField(3), 'pw1234');
  }

  // 쓰기 화면의 [남기기]
  Finder sendButton() {
    return find.descendant(
      of: find.byType(FeedbackWritePage),
      matching: find.byType(FilledButton),
    );
  }

  testWidgets(
    '목록: 웹과 같은 안내, 번호, 처리 상태 배지(서버의 글자), 제목, "답변 있음", 닉네임과 시각, 지운 자리',
    (tester) async {
      final server = FakeServer();
      server.answerJson(
        listKey,
        feedbackPageJson([
          feedbackRowJson(
            7,
            title: '사진이 안 올라가요',
            progress: 'DONE',
            progressLabel: '반영 완료',
            hasReply: true,
          ),
          feedbackRowJson(6, deleted: true),
          feedbackRowJson(5, title: '글자가 작아요'),
        ]),
      );
      await showList(tester, server);

      expect(
        find.text(
          '불편한 점, 바라는 점, 글이나 댓글 삭제 요청을 남겨 주세요. 운영자가 보고 처리 상태와 답변을 남깁니다.',
        ),
        findsOneWidget,
      );
      expect(find.widgetWithText(FilledButton, '피드백 남기기'), findsOneWidget);
      // 배지와 제목, "답변 있음"은 한 문단이라 그 문단의 글자로 찾는다
      expect(
        find.textContaining('사진이 안 올라가요', findRichText: true),
        findsOneWidget,
      );
      expect(find.text('반영 완료'), findsOneWidget);
      // 답변이 없는 글에는 "답변 있음"이 없다: 하나뿐 (7번 글의 것)
      expect(find.text('답변 있음'), findsOneWidget);
      expect(find.text('남긴이7'), findsOneWidget);
      expect(find.text(writtenAt), findsNWidgets(2));
      expect(find.text('삭제된 피드백입니다.'), findsOneWidget);
      expect(find.text('접수'), findsOneWidget);
      for (final number in ['7', '6', '5']) {
        expect(find.text(number), findsOneWidget);
      }
      expect(server.received, [listKey]);

      // 지운 자리는 눌러도 아무 데도 가지 않는다
      await tester.tap(find.text('삭제된 피드백입니다.'));
      await tester.pumpAndSettle();
      expect(find.byType(FeedbackDetailPage), findsNothing);
    },
  );

  testWidgets('배지의 색은 처리 상태마다 웹과 같다 (모르는 상태는 접수와 같은 회색)', (tester) async {
    final expected = {
      'RECEIVED': (AppColors.receivedBack, AppColors.receivedText),
      'IN_PROGRESS': (AppColors.inProgressBack, AppColors.inProgressText),
      'DONE': (AppColors.doneBack, AppColors.doneText),
      'ON_HOLD': (AppColors.onHoldBack, AppColors.onHoldText),
      'NEW_STATE': (AppColors.receivedBack, AppColors.receivedText),
    };
    for (final entry in expected.entries) {
      await tester.pumpWidget(
        MaterialApp(
          home: ProgressBadge(progress: entry.key, label: entry.key),
        ),
      );
      final box = tester.widget<Container>(
        find.ancestor(
          of: find.text(entry.key),
          matching: find.byType(Container),
        ),
      );
      expect((box.decoration! as BoxDecoration).color, entry.value.$1);
      final text = tester.widget<Text>(find.text(entry.key));
      expect(text.style!.color, entry.value.$2);
    }
    expect(const Color(0xFFE8F5E9), AppColors.doneBack);
    expect(const Color(0xFF2E7D32), AppColors.doneText);
  });

  testWidgets('피드백이 없으면 웹과 같은 안내, 첫 쪽을 받지 못하면 [다시 시도]', (tester) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([], totalPages: 0));
    await showList(tester, server);
    expect(find.text('아직 피드백이 없어요.'), findsOneWidget);

    final broken = FakeServer();
    broken.answers[listKey] = http.Response('<html>502</html>', 502);
    await tester.pumpWidget(const SizedBox());
    await showList(tester, broken);
    expect(find.text('피드백을 불러오지 못했어요.'), findsOneWidget);
    broken.answerJson(listKey, feedbackPageJson([feedbackRowJson(1)]));
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(find.textContaining('피드백 1', findRichText: true), findsOneWidget);
  });

  testWidgets('상세: 배지, 제목, 닉네임과 시각, 줄바꿈 그대로의 내용, 운영자 답변을 달린 순서대로', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([feedbackRowJson(6)]));
    server.answerJson(
      'GET /api/feedbacks/6',
      feedbackJson(
        6,
        replies: [
          feedbackReplyJson(20, '확인했습니다.'),
          feedbackReplyJson(21, '반영했습니다.'),
        ],
      ),
    );
    await showList(tester, server);
    await openFeedback(tester, '피드백 6');

    final detail = find.byType(FeedbackDetailPage);
    expect(detail, findsOneWidget);
    expect(
      find.descendant(of: detail, matching: find.text('진행 중')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: detail, matching: find.text('피드백 6')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: detail, matching: find.text('남긴이6')),
      findsOneWidget,
    );
    expect(
      find.descendant(of: detail, matching: find.text(writtenAt)),
      findsOneWidget,
    );
    expect(find.text('첫 줄\n둘째 줄'), findsOneWidget);
    expect(find.text('운영자 답변'), findsNWidgets(2));
    expect(find.text(repliedAt), findsNWidgets(2));
    final first = tester.getTopLeft(find.text('확인했습니다.'));
    final second = tester.getTopLeft(find.text('반영했습니다.'));
    expect(first.dy, lessThan(second.dy));
    // 지우는 칸: 비밀번호 칸 하나와 빨간 [삭제]
    expect(passwordField(), findsOneWidget);
    final button = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '삭제'),
    );
    expect(
      button.style!.backgroundColor!.resolve(<WidgetState>{}),
      AppColors.danger,
    );
    expect(server.received, [listKey, 'GET /api/feedbacks/6']);
  });

  testWidgets('상세: 없거나 지운 피드백은 안내, 당겨서 새로 고치면 새로 달린 답변이 보인다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      listKey,
      feedbackPageJson([feedbackRowJson(6), feedbackRowJson(5)]),
    );
    server.answers['GET /api/feedbacks/5'] = errorResponse(
      404,
      'FEEDBACK_NOT_FOUND',
      '피드백을 찾을 수 없습니다.',
    );
    server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
    await showList(tester, server);

    await openFeedback(tester, '피드백 5');
    expect(find.text('없는 피드백이거나 지운 피드백이에요.'), findsOneWidget);
    // 목록에는 살아 있던 줄이라 목록을 다시 받는다 (돌아가면 지운 자리로 보이게)
    expect(server.received.where((key) => key == listKey).length, 2);
    await tester.pageBack();
    await tester.pumpAndSettle();

    await openFeedback(tester, '피드백 6');
    expect(find.text('운영자 답변'), findsNothing);
    server.answerJson(
      'GET /api/feedbacks/6',
      feedbackJson(6, replies: [feedbackReplyJson(20, '확인했습니다.')]),
    );
    // 당겨서 새로 고칠 때와 같은 일을 한다 (RefreshIndicator의 show). 화면을 넘겨야 끝나므로 기다리지 않고 먼저 넘긴다
    final refreshed = tester
        .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
        .show();
    await tester.pumpAndSettle();
    await refreshed;
    expect(find.text('확인했습니다.'), findsOneWidget);
  });

  testWidgets(
    '상세: 새로 고치지 못하면 보던 것을 두고 알린다. 그사이 지워졌으면(404) 안내로 바꾸고 목록을 다시 받는다',
    (tester) async {
      final server = FakeServer();
      server.answerJson(listKey, feedbackPageJson([feedbackRowJson(6)]));
      server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
      await showList(tester, server);
      await openFeedback(tester, '피드백 6');
      const failed = '새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.';

      // 1. 서버가 답하지 못함 (500): 보던 피드백과 지우는 칸을 그대로 두고 알린다
      server.answers['GET /api/feedbacks/6'] = http.Response('', 500);
      final refreshed = tester
          .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
          .show();
      await tester.pumpAndSettle();
      await refreshed;
      expect(find.text(failed), findsOneWidget);
      expect(find.text('피드백 6'), findsOneWidget);
      expect(passwordField(), findsOneWidget);
      expect(server.received.where((key) => key == listKey).length, 1);
      // 알림이 사라지기를 기다린다 (4초)
      await tester.pump(const Duration(seconds: 5));
      await tester.pumpAndSettle();
      expect(find.text(failed), findsNothing);

      // 2. 다른 곳(웹, 운영자, 다른 휴대폰)에서 지움 (404): 안내로 바꾸고 지우는 칸도 없앤다. 목록은 다시 받는다
      //    당김 표시가 화면과 함께 사라져 show()의 Future는 끝나지 않으므로 기다리지 않는다
      server.answers['GET /api/feedbacks/6'] = errorResponse(
        404,
        'FEEDBACK_NOT_FOUND',
        '피드백을 찾을 수 없습니다.',
      );
      server.answerJson(
        listKey,
        feedbackPageJson([feedbackRowJson(6, deleted: true)]),
      );
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pumpAndSettle();
      expect(find.text('없는 피드백이거나 지운 피드백이에요.'), findsOneWidget);
      expect(passwordField(), findsNothing);
      expect(find.text(failed), findsNothing);
      expect(server.received.where((key) => key == listKey).length, 2);
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.text('삭제된 피드백입니다.'), findsOneWidget);
    },
  );

  testWidgets('지우기: 비밀번호가 비었으면 보내지 않고, 물음에서 [취소]를 누르면 보내지 않는다', (tester) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([feedbackRowJson(6)]));
    server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
    await showList(tester, server);
    await openFeedback(tester, '피드백 6');

    await tester.tap(find.widgetWithText(FilledButton, '삭제'));
    await tester.pumpAndSettle();
    expect(find.text('정말 삭제할까요?'), findsNothing);
    expect(find.text('비밀번호를 입력해 주세요.'), findsOneWidget);

    await deleteWith(tester, 'pw1234', sure: false);
    expect(find.byType(FeedbackDetailPage), findsOneWidget);
    expect(server.received, [listKey, 'GET /api/feedbacks/6']);
    // 물음이 닫혀도 비밀번호 칸에 초점이 돌아가지 않는다 (자판이 다시 올라오지 않는다. JM-135에서 찾음)
    final editable = tester.widget<EditableText>(
      find.descendant(of: passwordField(), matching: find.byType(EditableText)),
    );
    expect(editable.focusNode.hasFocus, isFalse);
  });

  testWidgets(
    '지우기: 틀린 비밀번호는 서버의 문구, 서버가 지우지 못하면 다시 시도 문구. 이미 지운 글이면 목록으로 돌아가 알린다',
    (tester) async {
      final server = FakeServer();
      server.answerJson(listKey, feedbackPageJson([feedbackRowJson(6)]));
      server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
      server.answers['POST /api/feedbacks/6/delete'] = errorResponse(
        403,
        'INVALID_PASSWORD',
        '비밀번호가 맞지 않습니다.',
      );
      await showList(tester, server);
      await openFeedback(tester, '피드백 6');

      await deleteWith(tester, 'wrong');
      expect(find.text('비밀번호가 맞지 않습니다.'), findsOneWidget);
      expect(find.byType(FeedbackDetailPage), findsOneWidget);
      expect(lastJsonBody(server, 'POST /api/feedbacks/6/delete'), {
        'password': 'wrong',
      });
      // 틀린 비밀번호로는 목록을 다시 받지 않는다
      expect(server.received.where((key) => key == listKey).length, 1);

      // 서버가 지우지 못함 (500): 다시 누르라고 한다
      server.answers['POST /api/feedbacks/6/delete'] = http.Response('', 500);
      await deleteWith(tester, 'pw1234');
      expect(find.text('지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
      expect(find.byType(FeedbackDetailPage), findsOneWidget);
      expect(server.received.where((key) => key == listKey).length, 1);

      // 이미 지운 글 (앞서 보낸 것이 지웠는데 답만 받지 못한 때, 다른 곳에서 지운 때): 지운 것과 같이 목록으로 돌아가 알리고 다시 받는다
      server.answers['POST /api/feedbacks/6/delete'] = errorResponse(
        404,
        'FEEDBACK_NOT_FOUND',
        '피드백을 찾을 수 없습니다.',
      );
      server.answerJson(
        listKey,
        feedbackPageJson([feedbackRowJson(6, deleted: true)]),
      );
      await deleteWith(tester, 'pw1234');
      expect(find.byType(FeedbackDetailPage), findsNothing);
      expect(find.text('이미 지운 피드백이에요.'), findsOneWidget);
      expect(find.text('삭제된 피드백입니다.'), findsOneWidget);
      expect(server.received.where((key) => key == listKey).length, 2);
    },
  );

  testWidgets('지우기: 보내는 동안 "삭제하는 중…"이고, 지우면 목록으로 돌아가 1쪽부터 다시 받고 알린다', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(
      listKey,
      feedbackPageJson([feedbackRowJson(6), feedbackRowJson(5)]),
    );
    server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
    final answer = Completer<http.Response>();
    server.held['POST /api/feedbacks/6/delete'] = answer.future;
    await showList(tester, server);
    await openFeedback(tester, '피드백 6');

    await deleteWith(tester, 'pw1234');
    expect(find.widgetWithText(FilledButton, '삭제하는 중…'), findsOneWidget);
    final button = tester.widget<FilledButton>(
      find.widgetWithText(FilledButton, '삭제하는 중…'),
    );
    expect(button.onPressed, isNull);
    // 보내는 동안에는 비밀번호 칸의 완료(키보드)로도 다시 묻거나 보내지 않는다 (단추는 막혀 있고, 완료는 같은 막음을 지난다)
    tester.widget<TextField>(passwordField()).onSubmitted!('pw1234');
    await tester.pump();
    expect(find.text('정말 삭제할까요?'), findsNothing);

    server.answerJson(
      listKey,
      feedbackPageJson([feedbackRowJson(6, deleted: true), feedbackRowJson(5)]),
    );
    answer.complete(http.Response('', 204));
    await tester.pumpAndSettle();
    expect(find.byType(FeedbackDetailPage), findsNothing);
    expect(find.text('피드백을 지웠어요.'), findsOneWidget);
    expect(find.text('삭제된 피드백입니다.'), findsOneWidget);
    expect(server.received, [
      listKey,
      'GET /api/feedbacks/6',
      'POST /api/feedbacks/6/delete',
      listKey,
    ]);
  });

  testWidgets('지우기: 답을 기다리는 사이에 상세를 나갔으면 목록만 다시 받고 목록 화면은 닫지 않는다', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([feedbackRowJson(6)]));
    server.answerJson('GET /api/feedbacks/6', feedbackJson(6));
    final answer = Completer<http.Response>();
    server.held['POST /api/feedbacks/6/delete'] = answer.future;
    await showList(tester, server);
    await openFeedback(tester, '피드백 6');
    await deleteWith(tester, 'pw1234');

    await tester.pageBack();
    await tester.pump();
    answer.complete(http.Response('', 204));
    await tester.pumpAndSettle();
    expect(find.byType(FeedbackListPage), findsOneWidget);
    expect(find.byType(FeedbackDetailPage), findsNothing);
    expect(server.received.where((key) => key == listKey).length, 2);
  });

  testWidgets(
    '남기기: 웹과 같은 안내와 칸, 네 칸을 보내고, 남기면 그 피드백의 상세로 바뀌고 목록은 1쪽부터 다시 받는다',
    (tester) async {
      final server = FakeServer();
      server.answerJson(listKey, feedbackPageJson([feedbackRowJson(5)]));
      final answer = Completer<http.Response>();
      server.held[writeKey] = answer.future;
      server.answerJson('GET /api/feedbacks/31', feedbackJson(31));
      await showList(tester, server);

      await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
      await tester.pumpAndSettle();
      expect(find.byType(FeedbackWritePage), findsOneWidget);
      expect(
        find.text('누구나 볼 수 있는 게시판이에요. 연락처 같은 개인정보는 적지 말아 주세요.'),
        findsOneWidget,
      );
      expect(
        find.text('글이나 댓글의 비밀번호를 잊었다면 여기에 삭제를 요청해 주세요. 운영자가 확인하고 처리해요.'),
        findsOneWidget,
      );
      for (final label in ['제목', '내용', '닉네임', '비밀번호']) {
        expect(find.widgetWithText(Padding, label), findsWidgets);
      }
      expect(find.text('글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'), findsOneWidget);
      // 칸 길이는 웹의 maxlength와 같다
      final lengths = [
        for (var i = 0; i < 4; i++)
          tester.widget<TextField>(writeField(i)).maxLength,
      ];
      expect(lengths, [100, 2000, 20, 20]);
      expect(tester.widget<TextField>(writeField(3)).obscureText, isTrue);

      await fillWrite(tester);
      await tester.ensureVisible(sendButton());
      await tester.tap(sendButton());
      await tester.pump();
      expect(find.text('남기는 중…'), findsOneWidget);
      expect(tester.widget<FilledButton>(sendButton()).onPressed, isNull);
      // 보내는 동안에는 비밀번호 칸의 완료(키보드)로도 다시 보내지 않는다 (아래의 받은 요청에 남기기가 하나뿐)
      tester.widget<TextField>(writeField(3)).onSubmitted!('pw1234');
      await tester.pump();

      server.answerJson(
        listKey,
        feedbackPageJson([feedbackRowJson(31), feedbackRowJson(5)]),
      );
      answer.complete(jsonResponse({'id': 31}, status: 201));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, writeKey), {
        'title': '앱에서 남긴 제목',
        'content': '첫 줄\n둘째 줄',
        'nickname': '앱닉',
        'password': 'pw1234',
      });
      expect(find.byType(FeedbackWritePage), findsNothing);
      expect(find.byType(FeedbackDetailPage), findsOneWidget);
      expect(server.received, [
        listKey,
        writeKey,
        listKey,
        'GET /api/feedbacks/31',
      ]);

      // 뒤로 가면 쓰기 화면이 아니라 새 글이 맨 위에 있는 목록
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.byType(FeedbackWritePage), findsNothing);
      expect(find.textContaining('피드백 31', findRichText: true), findsOneWidget);
    },
  );

  testWidgets('남기기: 칸 검사의 문구를 칸마다 보이고 쓴 것은 그대로 둔다. 목록은 다시 받지 않는다', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([feedbackRowJson(5)]));
    server.answers[writeKey] = errorResponse(
      400,
      'INVALID_REQUEST',
      '입력값이 올바르지 않습니다.',
      fieldErrors: [
        {'field': 'title', 'message': '제목을 입력해 주세요.'},
        {'field': 'nickname', 'message': '회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.'},
        {'field': 'password', 'message': '비밀번호는 4~20자로 입력해 주세요.'},
      ],
    );
    await showList(tester, server);
    await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
    await tester.pumpAndSettle();
    await fillWrite(tester);
    await tester.ensureVisible(sendButton());
    await tester.tap(sendButton());
    await tester.pumpAndSettle();

    expect(find.text('제목을 입력해 주세요.'), findsOneWidget);
    expect(find.text('회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.'), findsOneWidget);
    expect(find.text('비밀번호는 4~20자로 입력해 주세요.'), findsOneWidget);
    // 문구는 그 칸 바로 아래에 (제목 칸 아래, 내용 칸 위)
    final titleBottom = tester.getBottomLeft(writeField(0)).dy;
    final message = tester.getTopLeft(find.text('제목을 입력해 주세요.')).dy;
    final contentTop = tester.getTopLeft(writeField(1)).dy;
    expect(message, greaterThanOrEqualTo(titleBottom));
    expect(message, lessThan(contentTop));
    expect(find.text('앱에서 남긴 제목'), findsOneWidget);
    expect(find.text('남기기'), findsOneWidget);
    expect(find.byType(FeedbackWritePage), findsOneWidget);
    expect(server.received.where((key) => key == listKey).length, 1);
  });

  testWidgets(
    '남기기: 서버가 거절하면 다시 시도 문구. 남았는지 모르면(502) 알리고 목록을 다시 받고, 나오면 한 번 더 받는다',
    (tester) async {
      const failed = '피드백을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
      const unsure = '답을 받지 못해 피드백이 남았는지 알 수 없어요. 목록에 없으면 다시 남겨 주세요.';
      final server = FakeServer();
      int listCount() => server.received.where((key) => key == listKey).length;
      server.answerJson(listKey, feedbackPageJson([feedbackRowJson(5)]));
      await showList(tester, server);
      await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
      await tester.pumpAndSettle();
      await fillWrite(tester);
      Future<void> send() async {
        await tester.ensureVisible(sendButton());
        await tester.tap(sendButton());
        await tester.pumpAndSettle();
      }

      // 1. 서버가 거절한 답 (칸 문구가 없는 400): 남지 않은 것이 확실해서 목록은 다시 받지 않는다
      server.answers[writeKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '잘못된 요청입니다.',
      );
      await send();
      expect(find.text(failed), findsOneWidget);
      expect(listCount(), 1);

      // 2. 서버 앞단의 502 (뒤의 서버가 남긴 뒤에 끊겼을 수 있다): 남았는지 모른다고 알리고 목록을 다시 받는다
      server.answers[writeKey] = http.Response('<html>502</html>', 502);
      await send();
      expect(find.text(unsure), findsOneWidget);
      expect(find.text(failed), findsNothing);
      expect(listCount(), 2);
      expect(find.text('남기기'), findsOneWidget);

      // 3. 그 뒤의 실패가 확실해도(500) 앞서 보낸 것이 남았을 수 있어서 같은 문구를 둔다 (목록은 다시 받지 않는다)
      server.answers[writeKey] = http.Response('', 500);
      await send();
      expect(find.text(unsure), findsOneWidget);
      expect(find.text(failed), findsNothing);
      expect(listCount(), 2);

      // 4. 쓰기 화면을 나오면 목록을 한 번 더 받는다: 늦게 남은 피드백(31)도 보인다
      server.answerJson(
        listKey,
        feedbackPageJson([feedbackRowJson(31), feedbackRowJson(5)]),
      );
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.byType(FeedbackWritePage), findsNothing);
      expect(listCount(), 3);
      expect(find.textContaining('피드백 31', findRichText: true), findsOneWidget);
    },
  );

  testWidgets('남기기: 답을 기다리는 사이에 쓰기 화면을 나갔으면 상세로 바꾸지 않고 목록만 다시 받는다', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([feedbackRowJson(5)]));
    final answer = Completer<http.Response>();
    server.held[writeKey] = answer.future;
    await showList(tester, server);
    await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
    await tester.pumpAndSettle();
    await fillWrite(tester);
    await tester.ensureVisible(sendButton());
    await tester.tap(sendButton());
    await tester.pump();

    // 남기는 중에 뒤로 간다. 나가는 중인 쓰기 화면은 아직 mounted다: 이때 상세로 바꾸면 아래의 목록 화면이 상세로 바뀐다
    await tester.pageBack();
    await tester.pump();
    server.answerJson(
      listKey,
      feedbackPageJson([feedbackRowJson(31), feedbackRowJson(5)]),
    );
    answer.complete(jsonResponse({'id': 31}, status: 201));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
    expect(find.byType(FeedbackListPage), findsOneWidget);
    expect(find.byType(FeedbackWritePage), findsNothing);
    expect(find.byType(FeedbackDetailPage), findsNothing);
    expect(find.textContaining('피드백 31', findRichText: true), findsOneWidget);
    expect(server.received, [listKey, writeKey, listKey]);
  });

  test('남았을 수도 있는 실패: 답을 받지 못함과 서버 앞단의 502, 504만 (JM-134)', () {
    expect(feedbackMaybeSaved(TimeoutException('15초')), isTrue);
    expect(feedbackMaybeSaved(http.ClientException('끊김')), isTrue);
    expect(feedbackMaybeSaved(ApiException(502, null)), isTrue);
    expect(feedbackMaybeSaved(ApiException(504, null)), isTrue);
    expect(feedbackMaybeSaved(ApiException(400, 'INVALID_REQUEST')), isFalse);
    expect(feedbackMaybeSaved(ApiException(500, 'INTERNAL_ERROR')), isFalse);
    expect(
      feedbackWriteFailureText(ApiException(500, 'INTERNAL_ERROR')),
      '피드백을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
    );
    expect(
      feedbackWriteFailureText(
        ApiException(500, 'INTERNAL_ERROR'),
        earlierMaybeSaved: true,
      ),
      '답을 받지 못해 피드백이 남았는지 알 수 없어요. 목록에 없으면 다시 남겨 주세요.',
    );
    expect(
      feedbackDeleteFailureText(ApiException(403, 'INVALID_PASSWORD')),
      '비밀번호가 맞지 않습니다.',
    );
  });

  testWidgets('쓰기 칸은 댓글 칸과 같은 입력 칸이다 (자동 채우기를 쓰지 않는 비밀번호)', (tester) async {
    final server = FakeServer();
    server.answerJson(listKey, feedbackPageJson([]));
    await showList(tester, server);
    await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
    await tester.pumpAndSettle();
    expect(
      find.descendant(
        of: find.byType(FeedbackWritePage),
        matching: find.byType(CommentInputField),
      ),
      findsNWidgets(4),
    );
    expect(tester.widget<TextField>(writeField(3)).enableSuggestions, isFalse);
  });
}
