import 'dart:async';
import 'dart:io';
import 'dart:typed_data';

import 'package:flutter/semantics.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:image/image.dart' as img;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/comp_form_page.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:jjikmuk/filter_sheet.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/meal_fields.dart';
import 'package:jjikmuk/models.dart' hide FeedPage;
import 'package:jjikmuk/my_account_tab.dart';
import 'package:jjikmuk/my_page.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:jjikmuk/post_edit_forms.dart';
import 'package:jjikmuk/signup_pages.dart';
import 'package:jjikmuk/upload_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 칸에 쓰다가 다른 화면이나 창을 열었다 닫아도 그 칸에 초점이 돌아와 자판이 다시 뜨지 않는지 본다 (JM-159)
// 계정 탭(JM-154)과, 로그인이나 비밀번호 바꾸기를 하지 못한 뒤의 찾기(JM-155)는 그 화면의 테스트가 본다
// 초점을 다루는 테스트는 "칸에 초점이 있는 채로 여는" 차례와 "보내거나 골라 한 번 뗀 뒤에 여는" 차례를 모두 지난다
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final token = 'a' * 64;

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 로그인한 API 연결
  ApiClient memberApi(FakeServer server) {
    return ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: token, nickname: '회원시험'),
      ),
    );
  }

  // 한국어로 둔 앱 (main.dart와 같다: 날짜와 시각 창이 한국어). 화면을 세로로 길게 해서 모두 보이게 한다
  Future<void> show(WidgetTester tester, Widget home) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        supportedLocales: const [Locale('ko')],
        locale: const Locale('ko'),
        home: home,
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tapShown(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  // 화면 읽기 프로그램(TalkBack, VoiceOver)이 단추를 누르는 길: 손가락이 화면에 닿지 않아 칸의 "밖을 누르면"(onTapOutside)이 불리지 않는다
  Future<void> readerTap(WidgetTester tester, String label) async {
    await tester.ensureVisible(
      find.ancestor(
        of: find.text(label),
        matching: find.byWidgetPredicate(
          (widget) => widget is ButtonStyleButton,
        ),
      ),
    );
    await tester.pumpAndSettle();
    // 같은 글자의 제목도 있어서(몸 정보 지우기) 누를 수 있는 것만 고른다
    tester.semantics.tap(
      find.semantics.byPredicate((node) {
        final data = node.getSemanticsData();
        return data.label == label && data.hasAction(SemanticsAction.tap);
      }),
    );
    await tester.pumpAndSettle();
  }

  // 이름표로 찾은 입력 칸
  Finder input(String label) {
    return find.descendant(
      of: find.byWidgetPredicate(
        (widget) => widget is CommentInputField && widget.label == label,
      ),
      matching: find.byType(TextField),
    );
  }

  // 칸에 쓴다. 쓰는 동안은 초점이 있고 자판이 보인다 (테스트가 정말 그 차례를 지나는지)
  Future<void> write(WidgetTester tester, Finder field, String text) async {
    await tester.ensureVisible(field);
    await tester.pumpAndSettle();
    await tester.enterText(field, text);
    await tester.pump();
    expect(tester.testTextInput.isVisible, isTrue);
  }

  // 초점이 어느 입력 칸에도 없고 자판이 보이지 않는다
  void expectNoKeyboard(WidgetTester tester) {
    expect(
      FocusManager.instance.primaryFocus?.context
          ?.findAncestorWidgetOfExactType<TextField>(),
      isNull,
    );
    expect(tester.testTextInput.isVisible, isFalse);
  }

  // 칸에 쓴 글자가 그대로 남았는지
  void expectText(WidgetTester tester, Finder field, String text) {
    expect(tester.widget<TextField>(field).controller!.text, text);
  }

  // 열린 날짜 창이나 시각 창, 묻는 창을 [취소]로 닫는다
  Future<void> cancel(WidgetTester tester, Type window) async {
    expect(find.byType(window), findsOneWidget);
    await tester.tap(find.text('취소'));
    await tester.pumpAndSettle();
    expect(find.byType(window), findsNothing);
  }

  group('피드의 검색 칸', () {
    // 조건 없는 피드와 '치킨'으로 찾은 피드 (글 하나씩), 글 203의 상세
    Future<FakeServer> showSearch(WidgetTester tester) async {
      final server = FakeServer();
      for (final query in ['', '&q=치킨', '&q=치킨&tag=SPICY', '&tag=SPICY']) {
        server.answerJson(
          'GET /api/posts?page=1$query',
          feedPageJson([feedPostJson(203)], total: 1),
        );
        server.answerJson(
          'GET /api/posts?page=2$query',
          feedPageJson([], page: 2, total: 1),
        );
      }
      server.answerJson('GET /api/tags', tagsJson());
      server.answerJson('GET /api/posts/203', confirmedPostJson());
      server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      final api = ApiClient(baseUrl: 'https://test', client: server.client());
      await show(tester, FeedPage(api: api, picker: FakePicker()));
      await tester.tap(find.byTooltip('검색'));
      await tester.pumpAndSettle();
      return server;
    }

    // 글을 열었다가 뒤로 단추로 돌아온다
    Future<void> openPostAndBack(WidgetTester tester) async {
      await tapShown(tester, find.text('찍먹러203'));
      expect(find.byType(PostDetailPage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(PostDetailPage), findsNothing);
    }

    testWidgets('찾은 뒤 글을 열었다 돌아온다', (tester) async {
      await showSearch(tester);
      await write(tester, find.byType(TextField), '치킨');
      await tester.tap(find.text('찾기'));
      await tester.pumpAndSettle();
      expectNoKeyboard(tester);
      await openPostAndBack(tester);
      expectNoKeyboard(tester);
      expectText(tester, find.byType(TextField), '치킨');
    });

    testWidgets('쓰다가 찾지 않고 글을 열었다 돌아온다', (tester) async {
      await showSearch(tester);
      await write(tester, find.byType(TextField), '치킨');
      await openPostAndBack(tester);
      expectNoKeyboard(tester);
      expectText(tester, find.byType(TextField), '치킨');
    });

    testWidgets('쓰다가 필터 판을 열었다 고르지 않고 닫는다', (tester) async {
      await showSearch(tester);
      await write(tester, find.byType(TextField), '치킨');
      await tester.tap(find.byTooltip('필터'));
      await tester.pumpAndSettle();
      expect(find.byType(FilterSheet), findsOneWidget);
      await tester.tapAt(const Offset(400, 5));
      await tester.pumpAndSettle();
      expect(find.byType(FilterSheet), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, find.byType(TextField), '치킨');
    });

    // 처음 누른 [필터]는 태그 목록을 받은 뒤에 판을 연다. 그사이 검색 칸을 다시 누를 수 있다 (PR 전 검토)
    testWidgets('태그 목록을 받는 사이 검색 칸을 다시 누른 뒤 열린 필터 판을 닫는다', (tester) async {
      final server = await showSearch(tester);
      final tags = Completer<http.Response>();
      server.held['GET /api/tags'] = tags.future;
      await tester.tap(find.byTooltip('필터'));
      await tester.pump();
      await write(tester, find.byType(TextField), '치킨');
      tags.complete(jsonResponse(tagsJson()));
      await tester.pumpAndSettle();
      expect(find.byType(FilterSheet), findsOneWidget);
      await tester.tapAt(const Offset(400, 5));
      await tester.pumpAndSettle();
      expect(find.byType(FilterSheet), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, find.byType(TextField), '치킨');
    });

    testWidgets('쓰다가 필터를 적용한 뒤 글을 열었다 돌아온다', (tester) async {
      await showSearch(tester);
      await write(tester, find.byType(TextField), '치킨');
      await tester.tap(find.byTooltip('필터'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('매움'));
      await tester.pump();
      await tester.tap(find.text('적용'));
      await tester.pumpAndSettle();
      expectNoKeyboard(tester);
      await openPostAndBack(tester);
      expectNoKeyboard(tester);
    });
  });

  group('사진 올리기의 메모 칸', () {
    const uploadKey = 'POST /api/posts';

    Future<({FakeServer server, FakePicker picker})> showUpload(
      WidgetTester tester,
    ) async {
      final server = FakeServer();
      final picker = FakePicker();
      picker.next = PickedPhoto.of(
        Uint8List.fromList(img.encodePng(img.Image(width: 2, height: 2))),
      );
      await show(
        tester,
        UploadPage(
          api: memberApi(server),
          picker: picker,
          detailPage: (id, password) => Text('글 $id'),
          onFeedChanged: () {},
        ),
      );
      return (server: server, picker: picker);
    }

    // 먹은 날 창을 열었다 닫는다 (칸은 글자 폭만큼이라 칸 안의 누르는 자리를 누른다)
    Future<void> openDayAndCancel(WidgetTester tester) async {
      await tapShown(
        tester,
        find.descendant(
          of: find.byType(MealDayBox),
          matching: find.byType(InkWell),
        ),
      );
      await cancel(tester, DatePickerDialog);
    }

    testWidgets('쓰고 사진을 고른 뒤 먹은 날 창을 열었다 닫는다', (tester) async {
      final (server: _, :picker) = await showUpload(tester);
      await write(tester, input('메모'), '점심 메모');
      await tapShown(tester, find.text('앨범에서 고르기'));
      expect(picker.asked.length, 1);
      expectNoKeyboard(tester);
      await openDayAndCancel(tester);
      expectNoKeyboard(tester);
      expectText(tester, input('메모'), '점심 메모');
    });

    testWidgets('올리지 못한 뒤 먹은 날 창을 열었다 닫는다', (tester) async {
      final (:server, picker: _) = await showUpload(tester);
      await tapShown(tester, find.text('앨범에서 고르기'));
      server.answers[uploadKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '입력값을 확인해 주세요.',
        fieldErrors: [
          {'field': 'memo', 'message': '메모는 300자까지 쓸 수 있어요.'},
        ],
      );
      await write(tester, input('메모'), '점심 메모');
      await tapShown(tester, find.widgetWithText(FilledButton, '올리기'));
      expect(server.received, contains(uploadKey));
      expectNoKeyboard(tester);
      await openDayAndCancel(tester);
      expectNoKeyboard(tester);
      expectText(tester, input('메모'), '점심 메모');
    });
  });

  group('글 상세의 댓글 칸', () {
    const commentsKey = 'GET /api/posts/203/comments';
    const writeKey = 'POST /api/posts/203/comments';
    const replyKey = 'POST /api/posts/203/comments/9/replies';
    const deleteKey = 'POST /api/posts/203/comments/9/delete';

    const guestDeleteKey = 'POST /api/posts/203/comments/8/delete';

    // 회원이 단 내 댓글(지울 때 비밀번호 대신 묻는 창이 열린다)과 비회원 댓글(비밀번호로 지운다)이 있는 글
    Future<FakeServer> showPost(WidgetTester tester) async {
      final server = FakeServer();
      server.answerJson('GET /api/posts/203', confirmedPostJson());
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      server.answerJson(
        commentsKey,
        commentPageJson([
          commentJson(9, content: '내 댓글', member: true, mine: true),
          commentJson(8, content: '비회원 댓글'),
        ]),
      );
      await show(tester, PostDetailPage(api: memberApi(server), postId: 203));
      return server;
    }

    Finder fieldIn(Type form) {
      return find.descendant(
        of: find.byType(form),
        matching: find.byType(TextField),
      );
    }

    // 내 댓글의 "삭제"를 펼치고 묻는 창을 열었다 닫는다
    Future<void> openDeleteAndCancel(WidgetTester tester) async {
      if (find.byType(CommentDeleteForm).evaluate().isEmpty) {
        await tapShown(tester, find.text('삭제').first);
      }
      await tapShown(
        tester,
        find.descendant(
          of: find.byType(CommentDeleteForm),
          matching: find.widgetWithText(InkWell, '삭제'),
        ),
      );
      await cancel(tester, AlertDialog);
    }

    final refused = errorResponse(
      400,
      'INVALID_REQUEST',
      '입력값을 확인해 주세요.',
      fieldErrors: [
        {'field': 'content', 'message': '1000자까지 쓸 수 있어요.'},
      ],
    );

    testWidgets('댓글을 쓰다가 묻는 창을 열었다 닫는다', (tester) async {
      await showPost(tester);
      await write(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      await openDeleteAndCancel(tester);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });

    testWidgets('댓글을 단 뒤 묻는 창을 열었다 닫는다', (tester) async {
      final server = await showPost(tester);
      server.answers[writeKey] = jsonResponse(
        commentJson(10, member: true, mine: true),
        status: 201,
      );
      await write(tester, fieldIn(CommentWriteForm), '새 댓글');
      await tapShown(tester, find.text('댓글 남기기'));
      expect(server.received, contains(writeKey));
      expectNoKeyboard(tester);
      await openDeleteAndCancel(tester);
      expectNoKeyboard(tester);
    });

    testWidgets('댓글을 달지 못한 뒤 묻는 창을 열었다 닫는다', (tester) async {
      final server = await showPost(tester);
      server.answers[writeKey] = refused;
      await write(tester, fieldIn(CommentWriteForm), '새 댓글');
      await tapShown(tester, find.text('댓글 남기기'));
      expect(server.received, contains(writeKey));
      expectNoKeyboard(tester);
      await openDeleteAndCancel(tester);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '새 댓글');
    });

    testWidgets('댓글을 쓰다가 답글을 단 뒤 묻는 창을 열었다 닫는다', (tester) async {
      final server = await showPost(tester);
      server.answers[replyKey] = jsonResponse(
        commentJson(11, member: true, mine: true),
        status: 201,
      );
      await write(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      await tapShown(tester, find.text('답글').first);
      await write(tester, fieldIn(ReplyWriteForm), '새 답글');
      await tapShown(tester, find.text('답글 남기기'));
      expect(server.received, contains(replyKey));
      expectNoKeyboard(tester);
      await openDeleteAndCancel(tester);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });

    testWidgets('댓글을 쓰다가 비밀번호로 댓글을 지운 뒤 묻는 창을 열었다 닫는다', (tester) async {
      final server = await showPost(tester);
      server.answers[guestDeleteKey] = http.Response('', 204);
      await write(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      await tapShown(tester, find.text('삭제').last);
      await write(tester, fieldIn(CommentDeleteForm), '1234');
      await tapShown(
        tester,
        find.descendant(
          of: find.byType(CommentDeleteForm),
          matching: find.widgetWithText(InkWell, '삭제'),
        ),
      );
      expect(server.received, contains(guestDeleteKey));
      expect(find.byType(CommentDeleteForm), findsNothing);
      expectNoKeyboard(tester);
      await openDeleteAndCancel(tester);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });

    testWidgets('댓글을 쓰다가 내 댓글을 지운 뒤에도 자판이 뜨지 않는다', (tester) async {
      final server = await showPost(tester);
      server.answers[deleteKey] = http.Response('', 204);
      await write(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      await tapShown(tester, find.text('삭제').first);
      await tapShown(
        tester,
        find.descendant(
          of: find.byType(CommentDeleteForm),
          matching: find.widgetWithText(InkWell, '삭제'),
        ),
      );
      expect(find.byType(AlertDialog), findsOneWidget);
      await tester.tap(
        find
            .descendant(
              of: find.byType(AlertDialog),
              matching: find.byType(TextButton),
            )
            .last,
      );
      await tester.pumpAndSettle();
      expect(server.received, contains(deleteKey));
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });
  });

  // 펼친 칸을 접으면 그 칸이 없어지면서, 화면이 기억한 앞의 칸(쓰던 댓글)으로 초점이 옮겨 가 자판이 뜬다 (PR 전 검토)
  group('글 상세에서 펼친 칸을 접는다', () {
    Finder fieldIn(Type form) {
      return find
          .descendant(of: find.byType(form), matching: find.byType(TextField))
          .first;
    }

    // 쓰던 댓글이 있는 글 (비회원의 댓글 하나)
    Future<FakeServer> showPost(
      WidgetTester tester,
      Map<String, dynamic> post,
    ) async {
      final server = FakeServer();
      server.answerJson('GET /api/posts/203', post);
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      server.answerJson(
        'GET /api/posts/203/comments',
        commentPageJson([commentJson(8, content: '비회원 댓글')]),
      );
      await show(tester, PostDetailPage(api: memberApi(server), postId: 203));
      await write(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      return server;
    }

    Map<String, dynamic> myPost() {
      return confirmedPostJson()
        ..['mine'] = true
        ..['meal'] = 'LUNCH'
        ..['eatenOn'] = '2026-12-19';
    }

    testWidgets('답글 칸에 쓰다가', (tester) async {
      await showPost(tester, confirmedPostJson());
      await tapShown(tester, find.text('답글').first);
      await write(tester, fieldIn(ReplyWriteForm), '쓰던 답글');
      await tapShown(tester, find.text('답글').first);
      expect(find.byType(ReplyWriteForm), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      // 다시 펼치면 쓰던 답글이 그대로 있다
      await tapShown(tester, find.text('답글').first);
      expectText(tester, fieldIn(ReplyWriteForm), '쓰던 답글');
    });

    testWidgets('메모 수정 칸에 쓰다가', (tester) async {
      await showPost(tester, myPost());
      await tapShown(tester, find.text('메모 수정'));
      await write(tester, fieldIn(MemoEditForm), '고치던 메모');
      await tapShown(tester, find.text('메모 수정'));
      expect(find.byType(MemoEditForm), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });

    testWidgets('메모 수정 칸에 쓰다가 글 삭제를 펼친다', (tester) async {
      await showPost(tester, myPost());
      await tapShown(tester, find.text('메모 수정'));
      await write(tester, fieldIn(MemoEditForm), '고치던 메모');
      await tapShown(tester, find.text('글 삭제'));
      expect(find.byType(MemoEditForm), findsNothing);
      expectNoKeyboard(tester);
    });

    testWidgets('확정 칸에서 음식을 고른 뒤', (tester) async {
      const toggle = '후보에서 고르거나 직접 적어서 확정하기';
      await showPost(tester, unconfirmedPostJson());
      await tapShown(tester, find.text(toggle));
      await write(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
      await tapShown(tester, find.byType(DropdownButton<String>).first);
      await tester.tap(find.text('이 음식 아님 (빼기)').last);
      await tester.pumpAndSettle();
      await tapShown(tester, find.text(toggle));
      expect(find.byType(DropdownButton<String>), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });

    testWidgets('댓글을 쓰다가 끼니와 날짜의 먹은 날 창을 열었다 닫는다', (tester) async {
      await showPost(tester, myPost());
      await tapShown(tester, find.textContaining('끼니와 날짜'));
      await tapShown(
        tester,
        find.descendant(
          of: find.byType(MealDayBox),
          matching: find.byType(InkWell),
        ),
      );
      await cancel(tester, DatePickerDialog);
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(CommentWriteForm), '쓰던 댓글');
    });

    testWidgets('메모를 고치지 못하면 자판이 내려가 있다', (tester) async {
      const memoKey = 'POST /api/posts/203/memo';
      final server = await showPost(tester, myPost());
      server.answers[memoKey] = http.Response('', 500);
      await tapShown(tester, find.text('메모 수정'));
      await write(tester, fieldIn(MemoEditForm), '고치던 메모');
      await tapShown(
        tester,
        find.descendant(
          of: find.byType(MemoEditForm),
          matching: find.text('저장'),
        ),
      );
      expect(server.received, contains(memoKey));
      expectNoKeyboard(tester);
      expectText(tester, fieldIn(MemoEditForm), '고치던 메모');
    });
  });

  // 늦게 온 답을 받은 화면이 맨 위가 아니면, 위의 화면에서 쓰던 칸의 자판을 내리지 않는다 (PR 전 검토)
  group('답을 기다리는 사이 다른 칸에 쓴다', () {
    const uploadKey = 'POST /api/posts';

    // 피드에서 사진 올리기를 열어 올리는 중("올리는 중…")까지 간다. 답은 붙잡아 둔다
    Future<Completer<http.Response>> upload(WidgetTester tester) async {
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([feedPostJson(203)], total: 1),
      );
      server.answerJson('GET /api/posts/203', confirmedPostJson());
      server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      final answer = Completer<http.Response>();
      server.held[uploadKey] = answer.future;
      final picker = FakePicker();
      picker.next = PickedPhoto.of(
        Uint8List.fromList(img.encodePng(img.Image(width: 2, height: 2))),
      );
      await show(tester, FeedPage(api: memberApi(server), picker: picker));
      await tapShown(tester, find.text('사진 올리기'));
      await tapShown(tester, find.text('앨범에서 고르기'));
      await tester.tap(find.widgetWithText(FilledButton, '올리기'));
      await tester.pump();
      expect(find.text('올리는 중…'), findsOneWidget);
      expect(server.received, contains(uploadKey));
      return answer;
    }

    for (final (name, answered) in [
      ('올렸다는', jsonResponse({'id': 204}, status: 201)),
      ('받지 못했다는', http.Response('', 504)),
    ]) {
      testWidgets('다른 글에 댓글을 쓰는 사이 $name 답이 온다', (tester) async {
        final answer = await upload(tester);
        await tester.tap(find.byType(BackButton));
        await tester.pumpAndSettle();
        await tapShown(tester, find.text('찍먹러203'));
        final comment = find.descendant(
          of: find.byType(CommentWriteForm),
          matching: find.byType(TextField),
        );
        await write(tester, comment, '쓰는 중인 댓글');
        answer.complete(answered);
        await tester.pumpAndSettle();
        expect(tester.testTextInput.isVisible, isTrue);
        expectText(tester, comment, '쓰는 중인 댓글');
      });
    }

    testWidgets('올리는 화면에서 메모를 쓰는 사이 받지 못했다는 답이 온다', (tester) async {
      final answer = await upload(tester);
      await write(tester, input('메모'), '덧붙이는 메모');
      answer.complete(http.Response('', 504));
      await tester.pumpAndSettle();
      expect(tester.testTextInput.isVisible, isTrue);
      expectText(tester, input('메모'), '덧붙이는 메모');
    });
  });

  // 숫자 칸(체중 등)은 칸 밖을 누르면 스스로 초점을 뗀다 (CommentInputField의 onTapOutside). 그래서 글자 칸인 기종으로 본다
  group('체성분 입력의 기종 칸', () {
    const createKey = 'POST /api/me/body/compositions';

    const compDeleteKey = 'POST /api/me/body/compositions/140/delete';

    // compId: 고치는 측정 (없으면 새로 넣기)
    Future<FakeServer> showForm(WidgetTester tester, {int? compId}) async {
      final server = FakeServer();
      server.answerJson('GET /api/me/body/compositions/140', compDetailJson());
      server.answers[compDeleteKey] = http.Response('', 500);
      server.answers[createKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '요청 내용이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'weightKg', 'message': '체중은 20 ~ 300 kg으로 넣어 주세요.'},
        ],
      );
      await show(
        tester,
        CompFormPage(api: memberApi(server), hasComps: true, compId: compId),
      );
      // 기종 칸은 접혀 있는 "더 보기"의 맨 아래에 있다
      await tapShown(
        tester,
        find.byWidgetPredicate(
          (widget) =>
              widget is Text &&
              (widget.data ?? '')
                  .replaceAll(String.fromCharCode(0x2060), '')
                  .startsWith('더 보기'),
        ),
      );
      return server;
    }

    for (final (name, window, index) in [
      ('검사일 창', DatePickerDialog, 0),
      ('검사 시각 창', TimePickerDialog, 1),
    ]) {
      Future<void> openAndCancel(WidgetTester tester) async {
        final boxes = find.byWidgetPredicate(
          (widget) => widget.runtimeType.toString() == '_WhenBox',
        );
        await tapShown(
          tester,
          find
              .descendant(of: boxes.at(index), matching: find.byType(InkWell))
              .first,
        );
        await cancel(tester, window);
      }

      testWidgets('쓰다가 $name을 열었다 닫는다', (tester) async {
        await showForm(tester);
        await write(tester, input('기종'), 'InBody');
        await openAndCancel(tester);
        expectNoKeyboard(tester);
        expectText(tester, input('기종'), 'InBody');
      });

      testWidgets('측정을 지우지 못한 뒤 $name을 열었다 닫는다', (tester) async {
        final server = await showForm(tester, compId: 140);
        await write(tester, input('기종'), 'InBody');
        await tapShown(tester, find.widgetWithText(OutlinedButton, '측정 지우기'));
        expect(server.received, contains(compDeleteKey));
        expectNoKeyboard(tester);
        await openAndCancel(tester);
        expectNoKeyboard(tester);
        expectText(tester, input('기종'), 'InBody');
      });

      testWidgets('저장하지 못한 뒤 $name을 열었다 닫는다', (tester) async {
        final server = await showForm(tester);
        await write(tester, input('기종'), 'InBody');
        await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
        expect(server.received, contains(createKey));
        expectNoKeyboard(tester);
        await openAndCancel(tester);
        expectNoKeyboard(tester);
        expectText(tester, input('기종'), 'InBody');
      });
    }

    testWidgets('결과지를 확인하며 쓰다가 결과지 사진을 열었다 닫는다', (tester) async {
      await show(
        tester,
        CompFormPage(
          api: memberApi(FakeServer()),
          hasComps: true,
          sheet: AppSheet.fromJson(appSheetJson()),
          sheetPhoto: Uint8List.fromList(
            img.encodePng(img.Image(width: 30, height: 40)),
          ),
        ),
      );
      await write(tester, input('기종'), 'InBody');
      await tapShown(tester, find.text('결과지 사진 보기'));
      final close = find.widgetWithText(OutlinedButton, '닫기');
      expect(close, findsOneWidget);
      await tester.tap(close);
      await tester.pumpAndSettle();
      expect(close, findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, input('기종'), 'InBody');
    });
  });

  // 몸 탭은 숫자 칸뿐이라 손가락으로 단추를 누르면 칸이 스스로 초점을 뗀다
  // 화면 읽기 프로그램으로 누를 때는 그 길을 지나지 않으므로, 단추마다 그 길로 본다 (readerTap)
  group('몸 탭의 숫자 칸을 화면 읽기 프로그램으로 쓸 때', () {
    const saveKey = 'POST /api/me/body';
    const deleteKey = 'POST /api/me/body/delete';
    const deleteAllKey = 'POST /api/me/body/compositions/delete-all';

    // 저장한 몸 정보와 측정 하나가 있는 몸 탭. 저장과 지우기는 모두 실패해 칸이 그대로 남는다
    Future<FakeServer> showBody(WidgetTester tester) async {
      final server = FakeServer();
      server.answerJson('GET /api/me/posts?page=1', feedPageJson([]));
      server.answerJson(
        'GET /api/me/body',
        myBodyJson(hasBody: true, hasComps: true, comps: [compRowJson()]),
      );
      server.answers[saveKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '입력값을 확인해 주세요.',
        fieldErrors: [
          {'field': 'heightCm', 'message': '키는 100 ~ 250 cm로 넣어 주세요.'},
        ],
      );
      server.answers[deleteKey] = http.Response('', 500);
      server.answers[deleteAllKey] = http.Response('', 500);
      await show(tester, MyPage(api: memberApi(server)));
      await tester.tap(find.text('몸'));
      await tester.pumpAndSettle();
      await write(tester, input('키 (cm)'), '17');
      return server;
    }

    // [직접 입력]으로 체성분 화면을 열었다가 뒤로 단추로 돌아온다
    Future<void> openFormAndBack(WidgetTester tester) async {
      await readerTap(tester, '직접 입력');
      expect(find.byType(CompFormPage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(CompFormPage), findsNothing);
    }

    testWidgets('쓰다가 체성분 화면에 갔다 온다', (tester) async {
      await showBody(tester);
      await openFormAndBack(tester);
      expectNoKeyboard(tester);
      expectText(tester, input('키 (cm)'), '17');
    });

    // 다른 탭으로 넘겨도 몸 탭은 버리지 않아, 초점을 떼지 않으면 보이지 않는 칸에 글자가 들어간다 (PR 전 검토. 계정 탭과 같다)
    testWidgets('쓰다가 내 글 탭으로 넘긴다', (tester) async {
      await showBody(tester);
      tester.semantics.tap(
        find.semantics.byPredicate((node) {
          final data = node.getSemanticsData();
          return data.label.startsWith('내 글') &&
              data.hasAction(SemanticsAction.tap);
        }),
      );
      await tester.pumpAndSettle();
      expect(input('키 (cm)').hitTestable(), findsNothing);
      expectNoKeyboard(tester);
      await tester.tap(find.text('몸'));
      await tester.pumpAndSettle();
      expectNoKeyboard(tester);
      expectText(tester, input('키 (cm)'), '17');
    });

    for (final (button, key) in [
      ('저장', saveKey),
      ('몸 정보 지우기', deleteKey),
      ('체성분 모두 지우기', deleteAllKey),
    ]) {
      testWidgets('[$button]이 안 된 뒤 체성분 화면에 갔다 온다', (tester) async {
        final server = await showBody(tester);
        await readerTap(tester, button);
        expect(server.received, contains(key));
        expectNoKeyboard(tester);
        await openFormAndBack(tester);
        expectNoKeyboard(tester);
        expectText(tester, input('키 (cm)'), '17');
      });
    }
  });

  group('회원가입과 비밀번호 찾기', () {
    final ticket = {'ticket': 'c' * 64, 'email': 'jmapp01@example.com'};

    testWidgets('가입 칸에 쓰고 코드 화면에 갔다 온다', (tester) async {
      final server = FakeServer();
      server.answerJson('POST /api/signup', ticket);
      await show(
        tester,
        SignupPage(
          api: ApiClient(baseUrl: 'https://test', client: server.client()),
        ),
      );
      await write(tester, input('닉네임'), '앱가입');
      await tapShown(tester, find.text('코드 받기'));
      expect(find.byType(SignupCodePage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(SignupCodePage), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, input('닉네임'), '앱가입');
    });

    testWidgets('비밀번호 찾기 칸에 쓰고 코드 화면에 갔다 온다', (tester) async {
      final server = FakeServer();
      server.answerJson('POST /api/find/password', ticket);
      await show(
        tester,
        FindPasswordPage(
          api: ApiClient(baseUrl: 'https://test', client: server.client()),
        ),
      );
      await write(tester, input('가입한 이메일'), 'jmapp01@example.com');
      await tapShown(tester, find.text('코드 받기'));
      expect(find.byType(FindPasswordCodePage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(FindPasswordCodePage), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, input('가입한 이메일'), 'jmapp01@example.com');
    });

    // 코드 칸은 숫자 칸이라 [확인]을 손가락으로 누르면 스스로 초점을 뗀다. 몸 탭처럼 화면 읽기 프로그램으로 누른다
    testWidgets('코드를 쓰고 화면 읽기 프로그램으로 보낸 뒤 새 비밀번호 화면에 갔다 온다', (tester) async {
      final server = FakeServer();
      server.answerJson('POST /api/find/password', ticket);
      server.answerJson('POST /api/find/password/code', {
        'ticket': 'd' * 64,
        'loginId': 'jmapp01',
      });
      await show(
        tester,
        FindPasswordPage(
          api: ApiClient(baseUrl: 'https://test', client: server.client()),
        ),
      );
      await write(tester, input('가입한 이메일'), 'jmapp01@example.com');
      await tapShown(tester, find.text('코드 받기'));
      await write(tester, input('코드'), '123456');
      await readerTap(tester, '확인');
      expect(find.byType(NewPasswordPage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(NewPasswordPage), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, input('코드'), '123456');
    });

    testWidgets('로그인 칸에 쓰다가 회원가입에 갔다 온다', (tester) async {
      await show(
        tester,
        MyPage(
          api: ApiClient(
            baseUrl: 'https://test',
            client: FakeServer().client(),
          ),
        ),
      );
      await write(tester, input('아이디'), 'jmapp01');
      await tapShown(tester, find.text('회원가입'));
      expect(find.byType(SignupPage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(SignupPage), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, input('아이디'), 'jmapp01');
    });

    testWidgets('비밀번호 바꾸기 칸에 쓰다가 비밀번호 찾기에 갔다 온다', (tester) async {
      await show(tester, AccountPasswordPage(api: memberApi(FakeServer())));
      await write(tester, input('새 비밀번호'), 'new-pass-5678');
      await tapShown(tester, find.text('지금 비밀번호를 모르겠어요'));
      expect(find.byType(FindPasswordPage), findsOneWidget);
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(FindPasswordPage), findsNothing);
      expectNoKeyboard(tester);
      expectText(tester, input('새 비밀번호'), 'new-pass-5678');
    });

    // 약관은 앱 안의 브라우저로 열린다 (PR 전 검토). 앱의 화면이 아니라서 초점이 저절로 옮겨 가지 않는다: 열 때 떼어 둔다
    testWidgets('가입 칸에 쓰다가 이용약관을 연다', (tester) async {
      final before = openWebPage;
      addTearDown(() => openWebPage = before);
      var opened = 0;
      openWebPage = (uri) async {
        opened++;
        return true;
      };
      await show(
        tester,
        SignupPage(
          api: ApiClient(
            baseUrl: 'https://test',
            client: FakeServer().client(),
          ),
        ),
      );
      await write(tester, input('닉네임'), '앱가입');
      await tapShown(tester, find.text('이용약관'));
      expect(opened, 1);
      expectNoKeyboard(tester);
      expectText(tester, input('닉네임'), '앱가입');
    });
  });

  // 화면 묶음(scope)의 초점만 떼면 화면이 칸을 기억해 자판이 다시 뜬다. 새 화면을 만들 때 옛 줄이 다시 들어오지 않게 코드를 본다
  // 초점을 떼는 일은 common_widgets.dart의 forgetFocus 한 곳에만 둔다 (화면마다 사본이 생기지 않게)
  test('앱의 코드는 forgetFocus로만 초점을 뗀다', () {
    final comment = RegExp(r'//.*');
    final direct = RegExp(
      r'FocusScope\s*\.of\([^)]*\)\s*\.unfocus\b|primaryFocus\s*\??\s*\.unfocus\b',
    );
    final found = [
      for (final file in Directory(
        'lib',
      ).listSync(recursive: true).whereType<File>())
        if (file.path.endsWith('.dart') &&
            direct.hasMatch(file.readAsStringSync().replaceAll(comment, '')))
          file.path,
    ];
    expect(found, ['lib/common_widgets.dart']);
  });
}
