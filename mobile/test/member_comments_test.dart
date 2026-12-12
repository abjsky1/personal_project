import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/feedback_pages.dart';
import 'package:jjikmuk/feedback_write_page.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 로그인한 앱의 댓글, 답글, 피드백을 본다 (JM-142, 웹에서 로그인한 회원(JM-137)과 같은 칸과 문구)
// - 쓰기: 닉네임과 비밀번호 칸 없이 내용만, 로그인 값을 실어 보낸다
// - 지우기: 비회원의 것은 비밀번호로(로그인 값 없이), 내 것은 비밀번호 없이 물은 뒤, 남의 회원 것은 "삭제"가 없다
// - 로그인이 끝났으면(401) 닉네임과 비밀번호 칸이 다시 보이고 쓴 것은 그대로다
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final tokenA = 'a' * 64;
  const commentsKey = 'GET /api/posts/203/comments';
  const writeKey = 'POST /api/posts/203/comments';
  const feedbackListKey = 'GET /api/feedbacks?page=1';
  const feedbackWriteKey = 'POST /api/feedbacks';
  // 서버의 ErrorCode.LOGIN_EXPIRED 문구
  const loginEnded = '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.';

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 그 열쇠로 마지막에 받은 요청의 Authorization 머리글 (없으면 null)
  String? authOf(FakeServer server, String key) {
    final index = server.received.lastIndexOf(key);
    return server.requests[index].headers['Authorization'];
  }

  // 로그인한 앱
  ApiClient memberApi(FakeServer server) {
    return ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: tokenA, nickname: '회원시험'),
      ),
    );
  }

  // 로그인한 앱으로 글 203의 상세를 그린다 (comment_write_test.dart의 showPost와 같다)
  Future<({FakeServer server, ApiClient api})> showPost(
    WidgetTester tester,
    Map<String, dynamic> comments,
  ) async {
    final server = FakeServer();
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    server.answerJson(commentsKey, comments);
    final api = memberApi(server);
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(home: PostDetailPage(api: api, postId: 203)),
    );
    await tester.pumpAndSettle();
    return (server: server, api: api);
  }

  // 아래 댓글 쓰기 칸의 입력 칸들 (회원이면 댓글 하나, 아니면 닉네임, 비밀번호, 댓글)
  Finder writeFields() {
    return find.descendant(
      of: find.byType(CommentWriteForm),
      matching: find.byType(TextField),
    );
  }

  // 펼친 답글 칸의 입력 칸들
  Finder replyFields() {
    return find.descendant(
      of: find.byType(ReplyWriteForm),
      matching: find.byType(TextField),
    );
  }

  // 펼친 삭제 칸 안의 것
  Finder inDelete(Finder finder) {
    return find.descendant(
      of: find.byType(CommentDeleteForm),
      matching: finder,
    );
  }

  // 칸에 지금 쓰여 있는 글
  String textOf(WidgetTester tester, Finder field) {
    return tester.widget<TextField>(field).controller!.text;
  }

  // 칸에 초점이 있는지 (자판으로 친 글이 이 칸에 들어간다)
  bool focused(WidgetTester tester, Finder field) {
    return tester
        .widget<EditableText>(
          find.descendant(of: field, matching: find.byType(EditableText)),
        )
        .focusNode
        .hasFocus;
  }

  group('댓글과 답글', () {
    testWidgets('로그인했으면 쓰기 칸은 "댓글" 하나와 단추, 답글 칸은 답글 하나다. 내용만 로그인 값을 실어 보낸다', (
      tester,
    ) async {
      final (:server, :api) = await showPost(
        tester,
        commentPageJson([commentJson(9, content: '비회원 댓글')]),
      );
      // 댓글 목록도 로그인 값을 실어 받았다 (서버가 내 댓글인지 알려 준다)
      expect(authOf(server, commentsKey), 'Bearer $tokenA');
      // 웹에서 로그인한 회원의 칸과 같다: 닉네임, 비밀번호, 안내가 없다
      expect(writeFields(), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(CommentWriteForm),
          matching: find.text('닉네임'),
        ),
        findsNothing,
      );
      expect(find.text('댓글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'), findsNothing);
      expect(
        find.descendant(
          of: find.byType(CommentWriteForm),
          matching: find.text('댓글'),
        ),
        findsOneWidget,
      );

      // 1. 댓글: 내용만 보내고 로그인 값을 싣는다
      server.answers[writeKey] = jsonResponse(
        commentJson(10, member: true, mine: true),
        status: 201,
      );
      server.answerJson(
        commentsKey,
        commentPageJson([
          commentJson(9, content: '비회원 댓글'),
          commentJson(10, content: '회원으로 단 댓글', member: true, mine: true),
        ]),
      );
      await tester.enterText(writeFields(), '회원으로 단 댓글');
      await tester.tap(find.text('댓글 남기기'));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, writeKey), {'content': '회원으로 단 댓글'});
      expect(authOf(server, writeKey), 'Bearer $tokenA');
      expect(find.text('회원으로 단 댓글'), findsOneWidget);
      expect(textOf(tester, writeFields()), '');

      // 2. 답글: 답글 칸 하나에 안내도 없다. 내용만 보내고 로그인 값을 싣는다
      const replyKey = 'POST /api/posts/203/comments/9/replies';
      server.answers[replyKey] = jsonResponse(
        commentJson(11, member: true, mine: true),
        status: 201,
      );
      await tester.tap(find.text('답글').first);
      await tester.pumpAndSettle();
      expect(replyFields(), findsOneWidget);
      expect(find.text('답글을 지울 때 비밀번호가 필요해요. 잊으면 직접 지울 수 없어요.'), findsNothing);
      await tester.enterText(replyFields(), '회원으로 단 답글');
      await tester.tap(find.text('답글 남기기'));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, replyKey), {'content': '회원으로 단 답글'});
      expect(authOf(server, replyKey), 'Bearer $tokenA');
      expect(find.byType(ReplyWriteForm), findsNothing);
      expect(api.session.loggedIn, isTrue);
    });

    testWidgets(
      '지우기: 비회원 댓글은 비밀번호로(로그인 값 없이), 내 댓글은 비밀번호 없이 물은 뒤, 남의 회원 댓글과 답글에는 "삭제"가 없다',
      (tester) async {
        final (:server, :api) = await showPost(
          tester,
          commentPageJson([
            commentJson(
              9,
              content: '비회원 댓글',
              replies: [commentJson(12, content: '남의 회원 답글', member: true)],
            ),
            commentJson(10, content: '내 댓글', member: true, mine: true),
            commentJson(11, content: '남의 회원 댓글', member: true),
          ]),
        );
        // "답글"은 댓글 셋 모두에, "삭제"는 비회원 댓글과 내 댓글에만 (웹과 같다)
        expect(find.text('답글'), findsNWidgets(3));
        expect(find.text('삭제'), findsNWidgets(2));

        // 1. 내 댓글: 비밀번호 칸 없이 [삭제]만. 누르면 웹처럼 한 번 더 묻고, [취소]면 보내지 않는다
        const mineKey = 'POST /api/posts/203/comments/10/delete';
        await tester.tap(find.text('삭제').at(1));
        await tester.pumpAndSettle();
        expect(inDelete(find.byType(TextField)), findsNothing);
        await tester.tap(inDelete(find.text('삭제')));
        await tester.pumpAndSettle();
        expect(find.text('이 댓글을 지울까요?'), findsOneWidget);
        await tester.tap(find.text('취소'));
        await tester.pumpAndSettle();
        expect(server.received, isNot(contains(mineKey)));

        // [확인]이면 빈 JSON에 로그인 값을 실어 지우고, 목록을 다시 받는다
        server.answers[mineKey] = http.Response('', 204);
        server.answerJson(
          commentsKey,
          commentPageJson([
            commentJson(
              9,
              content: '비회원 댓글',
              replies: [commentJson(12, content: '남의 회원 답글', member: true)],
            ),
            commentJson(11, content: '남의 회원 댓글', member: true),
          ]),
        );
        await tester.tap(inDelete(find.text('삭제')));
        await tester.pumpAndSettle();
        await tester.tap(find.text('확인'));
        await tester.pumpAndSettle();
        expect(lastJsonBody(server, mineKey), <String, dynamic>{});
        expect(authOf(server, mineKey), 'Bearer $tokenA');
        expect(find.text('내 댓글'), findsNothing);
        expect(find.byType(CommentDeleteForm), findsNothing);

        // 2. 비회원 댓글: 로그인했어도 비밀번호 칸이 있고, 묻지 않고 비밀번호만 보낸다 (로그인 값은 싣지 않는다)
        const guestKey = 'POST /api/posts/203/comments/9/delete';
        server.answers[guestKey] = http.Response('', 204);
        await tester.tap(find.text('삭제'));
        await tester.pumpAndSettle();
        await tester.enterText(inDelete(find.byType(TextField)), '1234');
        await tester.tap(inDelete(find.text('삭제')));
        await tester.pumpAndSettle();
        expect(find.text('이 댓글을 지울까요?'), findsNothing);
        expect(lastJsonBody(server, guestKey), {'password': '1234'});
        expect(authOf(server, guestKey), isNull);
        expect(api.session.loggedIn, isTrue);
      },
    );

    testWidgets(
      '회원으로 달다가 로그인이 끝났으면(401) 세 칸이 다시 보이고 쓴 내용은 그대로다. 목록은 로그인 값 없이 다시 받는다',
      (tester) async {
        final (:server, :api) = await showPost(
          tester,
          commentPageJson([
            commentJson(10, content: '내 댓글', member: true, mine: true),
          ]),
        );
        server.answers[writeKey] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEnded,
        );
        // 로그인하지 않은 앱이 받는 목록: 내 댓글이 아니라 남의 회원 댓글이다
        server.answerJson(
          commentsKey,
          commentPageJson([commentJson(10, content: '내 댓글', member: true)]),
        );
        await tester.enterText(writeFields(), '회원으로 쓰던 댓글');
        await tester.tap(find.text('댓글 남기기'));
        await tester.pumpAndSettle();

        expect(api.session.loggedIn, isFalse);
        expect(writeFields(), findsNWidgets(3));
        expect(textOf(tester, writeFields().at(2)), '회원으로 쓰던 댓글');
        expect(find.text('댓글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'), findsOneWidget);
        expect(find.text(guestAgainText), findsOneWidget);
        // 목록을 로그인 값 없이 다시 받아 그 댓글의 "삭제"가 없어졌다
        expect(authOf(server, commentsKey), isNull);
        expect(find.text('삭제'), findsNothing);

        // 비회원으로 다시 남기면 세 칸을 보내고 로그인 값은 싣지 않는다
        server.answers[writeKey] = jsonResponse(commentJson(11), status: 201);
        await tester.enterText(writeFields().at(0), '손님');
        await tester.enterText(writeFields().at(1), '1234');
        await tester.tap(find.text('댓글 남기기'));
        await tester.pumpAndSettle();
        expect(lastJsonBody(server, writeKey), {
          'nickname': '손님',
          'password': '1234',
          'content': '회원으로 쓰던 댓글',
        });
        expect(authOf(server, writeKey), isNull);
        expect(find.text(guestAgainText), findsNothing);
      },
    );

    testWidgets('답글을 달다가 로그인이 끝났으면(401) 답글 칸에도 닉네임과 비밀번호가 다시 보이고 쓴 답글은 그대로다', (
      tester,
    ) async {
      final (:server, :api) = await showPost(
        tester,
        commentPageJson([commentJson(9)]),
      );
      const replyKey = 'POST /api/posts/203/comments/9/replies';
      server.answers[replyKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        loginEnded,
      );
      await tester.tap(find.text('답글'));
      await tester.pumpAndSettle();
      await tester.enterText(replyFields(), '회원으로 쓰던 답글');
      await tester.tap(find.text('답글 남기기'));
      await tester.pumpAndSettle();

      expect(api.session.loggedIn, isFalse);
      expect(replyFields(), findsNWidgets(3));
      expect(textOf(tester, replyFields().at(2)), '회원으로 쓰던 답글');
      expect(
        find.text('답글을 지울 때 비밀번호가 필요해요. 잊으면 직접 지울 수 없어요.'),
        findsOneWidget,
      );
      expect(
        find.descendant(
          of: find.byType(ReplyWriteForm),
          matching: find.text(guestAgainText),
        ),
        findsOneWidget,
      );
    });

    testWidgets(
      '내 댓글을 지우려는데 로그인이 끝났거나(401) 내 댓글이 아니라는 답(403)이면 삭제 칸을 접고 알린 뒤, 다시 받은 목록에서 "삭제"가 없어진다',
      (tester) async {
        final (:server, :api) = await showPost(
          tester,
          commentPageJson([
            commentJson(10, content: '내 댓글', member: true, mine: true),
            commentJson(11, content: '내 둘째 댓글', member: true, mine: true),
          ]),
        );
        Future<void> deleteMine(int index) async {
          await tester.tap(find.text('삭제').at(index));
          await tester.pumpAndSettle();
          await tester.tap(inDelete(find.text('삭제')));
          await tester.pumpAndSettle();
          await tester.tap(find.text('확인'));
          await tester.pumpAndSettle();
        }

        // 1. 내 댓글이 아니라는 답 (다른 기기에서 다른 아이디로 로그인한 사이 같은 드문 때): 로그인은 그대로, 목록을 다시 받는다
        server.answers['POST /api/posts/203/comments/10/delete'] =
            errorResponse(
              403,
              'NOT_COMMENT_OWNER',
              '이 댓글을 단 회원으로 로그인해야 지울 수 있습니다.',
            );
        server.answerJson(
          commentsKey,
          commentPageJson([
            commentJson(10, content: '내 댓글', member: true),
            commentJson(11, content: '내 둘째 댓글', member: true, mine: true),
          ]),
        );
        final before = server.received
            .where((key) => key == commentsKey)
            .length;
        await deleteMine(0);
        expect(find.text('이 댓글을 단 회원으로 로그인해야 지울 수 있습니다.'), findsOneWidget);
        expect(find.byType(CommentDeleteForm), findsNothing);
        expect(api.session.loggedIn, isTrue);
        expect(
          server.received.where((key) => key == commentsKey).length,
          before + 1,
        );
        expect(authOf(server, commentsKey), 'Bearer $tokenA');
        expect(find.text('삭제'), findsOneWidget);

        // 앞의 알림이 사라질 때까지 기다린다 (알림은 4초 뒤에 내려가고, 다음 알림은 그 뒤에 뜬다)
        await tester.pump(const Duration(seconds: 5));
        await tester.pumpAndSettle();
        expect(find.text('이 댓글을 단 회원으로 로그인해야 지울 수 있습니다.'), findsNothing);

        // 2. 로그인이 끝났다는 답: 휴대폰의 로그인을 지우고, 로그인 값 없이 다시 받은 목록에는 "삭제"가 없다
        server.answers['POST /api/posts/203/comments/11/delete'] =
            errorResponse(401, 'LOGIN_EXPIRED', loginEnded);
        server.answerJson(
          commentsKey,
          commentPageJson([
            commentJson(10, content: '내 댓글', member: true),
            commentJson(11, content: '내 둘째 댓글', member: true),
          ]),
        );
        await deleteMine(0);
        expect(find.text(loginEnded), findsOneWidget);
        expect(api.session.loggedIn, isFalse);
        expect(find.byType(CommentDeleteForm), findsNothing);
        expect(authOf(server, commentsKey), isNull);
        expect(find.text('삭제'), findsNothing);
        // 쓰기 칸도 비회원의 세 칸이 된다
        expect(writeFields(), findsNWidgets(3));
      },
    );

    testWidgets('내 답글도 비밀번호 칸 없이 물은 뒤 로그인 값으로 지운다 (남의 회원 댓글 아래의 내 답글)', (
      tester,
    ) async {
      final (:server, :api) = await showPost(
        tester,
        commentPageJson([
          commentJson(
            11,
            content: '남의 회원 댓글',
            member: true,
            replies: [
              commentJson(12, content: '내 답글', member: true, mine: true),
            ],
          ),
        ]),
      );
      // "삭제"는 내 답글에만 있다
      expect(find.text('삭제'), findsOneWidget);
      const replyDeleteKey = 'POST /api/posts/203/comments/12/delete';
      server.answers[replyDeleteKey] = http.Response('', 204);
      server.answerJson(
        commentsKey,
        commentPageJson([commentJson(11, content: '남의 회원 댓글', member: true)]),
      );
      await tester.tap(find.text('삭제'));
      await tester.pumpAndSettle();
      expect(inDelete(find.byType(TextField)), findsNothing);
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      expect(find.text('이 댓글을 지울까요?'), findsOneWidget);
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, replyDeleteKey), <String, dynamic>{});
      expect(authOf(server, replyDeleteKey), 'Bearer $tokenA');
      expect(find.text('내 답글'), findsNothing);
      expect(find.text('삭제'), findsNothing);
      expect(api.session.loggedIn, isTrue);
    });

    testWidgets(
      '로그인이 끝난 뒤 목록을 다시 받지 못해도 내 댓글의 "삭제"와 펼친 삭제 칸은 바로 없어진다 (비회원 댓글의 "삭제"는 그대로)',
      (tester) async {
        final (:server, :api) = await showPost(
          tester,
          commentPageJson([
            commentJson(9, content: '비회원 댓글'),
            commentJson(10, content: '내 댓글', member: true, mine: true),
          ]),
        );
        await tester.tap(find.text('삭제').at(1));
        await tester.pumpAndSettle();
        expect(find.byType(CommentDeleteForm), findsOneWidget);

        // 앱으로 돌아와 로그인이 끝난 것을 알았는데(홈의 checkLogin) 목록을 다시 받지 못했다
        server.answers[commentsKey] = http.Response('', 500);
        await api.session.expire(tokenA);
        await tester.pumpAndSettle();
        // 보던 목록은 그대로 두되, 비밀번호 칸 없는 "삭제"는 없앤다 (눌러도 로그인이 끝났다는 알림만 되풀이된다)
        expect(find.text('내 댓글'), findsOneWidget);
        expect(find.byType(CommentDeleteForm), findsNothing);
        expect(find.text('삭제'), findsOneWidget);
        expect(writeFields(), findsNWidgets(3));
      },
    );

    testWidgets('쓰던 칸의 초점은 로그인이 끝나 위에 닉네임과 비밀번호 칸이 생겨도 그 칸에 남는다 (댓글 칸과 답글 칸)', (
      tester,
    ) async {
      final (:server, :api) = await showPost(
        tester,
        commentPageJson([commentJson(9)]),
      );
      // 1. 댓글 칸: 쓰던 댓글 칸에 초점이 남고, 새로 생긴 닉네임 칸에는 초점이 없다
      await tester.enterText(writeFields(), '쓰던 댓글');
      expect(focused(tester, writeFields()), isTrue);
      await api.session.expire(tokenA);
      await tester.pumpAndSettle();
      expect(writeFields(), findsNWidgets(3));
      expect(textOf(tester, writeFields().at(0)), '');
      expect(textOf(tester, writeFields().at(2)), '쓰던 댓글');
      expect(focused(tester, writeFields().at(2)), isTrue);
      expect(focused(tester, writeFields().at(0)), isFalse);

      // 2. 답글 칸: 다시 로그인해 답글을 쓰다가 로그인이 끝나도 쓰던 답글 칸에 초점이 남는다
      await api.session.save(LoginUser(token: tokenA, nickname: '회원시험'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('답글'));
      await tester.pumpAndSettle();
      await tester.enterText(replyFields(), '쓰던 답글');
      expect(focused(tester, replyFields()), isTrue);
      await api.session.expire(tokenA);
      await tester.pumpAndSettle();
      expect(replyFields(), findsNWidgets(3));
      expect(textOf(tester, replyFields().at(2)), '쓰던 답글');
      expect(focused(tester, replyFields().at(2)), isTrue);
      // 보낸 것은 없다
      expect(server.received, isNot(contains(writeKey)));
    });

    testWidgets(
      '당겨서 새로 고치면 로그인도 서버에 다시 묻는다. 끝났으면(401) 쓰기 칸이 비회원의 세 칸이 되고 내 댓글의 "삭제"가 없어진다',
      (tester) async {
        final (:server, :api) = await showPost(
          tester,
          commentPageJson([
            commentJson(10, content: '내 댓글', member: true, mine: true),
          ]),
        );
        // 앱을 켜 둔 사이 웹에서 로그아웃했다 (끝난 로그인 값의 읽기는 비회원의 답이다)
        server.answers['GET /api/me'] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEnded,
        );
        server.answerJson(
          commentsKey,
          commentPageJson([commentJson(10, content: '내 댓글', member: true)]),
        );
        final refreshed = tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        await refreshed;

        expect(authOf(server, 'GET /api/me'), 'Bearer $tokenA');
        expect(api.session.loggedIn, isFalse);
        expect(writeFields(), findsNWidgets(3));
        expect(find.text('삭제'), findsNothing);
        expect(authOf(server, commentsKey), isNull);

        // 로그인하지 않았으면 다시 당겨도 묻지 않는다
        final again = tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        await again;
        expect(
          server.received.where((key) => key == 'GET /api/me'),
          hasLength(1),
        );
      },
    );

    testWidgets(
      '회원의 답글이 로그인과 상관없는 일로 실패하면(지운 댓글, 404) 알리기만 하고 로그인과 쓰던 답글은 그대로다',
      (tester) async {
        final (:server, :api) = await showPost(
          tester,
          commentPageJson([commentJson(9)]),
        );
        const replyKey = 'POST /api/posts/203/comments/9/replies';
        server.answers[replyKey] = errorResponse(
          404,
          'COMMENT_NOT_FOUND',
          '댓글을 찾을 수 없습니다.',
        );
        await tester.tap(find.text('답글'));
        await tester.pumpAndSettle();
        await tester.enterText(replyFields(), '지운 댓글에 단 답글');
        await tester.tap(find.text('답글 남기기'));
        await tester.pumpAndSettle();

        expect(find.text('지운 댓글이라 답글을 달 수 없어요.'), findsOneWidget);
        expect(api.session.loggedIn, isTrue);
        expect(replyFields(), findsOneWidget);
        expect(textOf(tester, replyFields()), '지운 댓글에 단 답글');
        expect(writeFields(), findsOneWidget);
      },
    );
  });

  group('피드백', () {
    // 로그인한 앱으로 피드백 목록을 그린다 (feedback_pages_test.dart의 showList와 같다)
    Future<ApiClient> showList(WidgetTester tester, FakeServer server) async {
      final api = memberApi(server);
      tester.view.physicalSize = const Size(800, 2000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(MaterialApp(home: FeedbackListPage(api: api)));
      await tester.pumpAndSettle();
      return api;
    }

    Future<void> openFeedback(WidgetTester tester, String title) async {
      await tester.tap(find.textContaining(title, findRichText: true));
      await tester.pumpAndSettle();
    }

    // 쓰기 화면의 입력 칸들 (회원이면 제목, 내용. 아니면 닉네임, 비밀번호가 더 있다)
    Finder writeInputs() {
      return find.descendant(
        of: find.byType(FeedbackWritePage),
        matching: find.byType(TextField),
      );
    }

    Finder sendButton() {
      return find.descendant(
        of: find.byType(FeedbackWritePage),
        matching: find.byType(FilledButton),
      );
    }

    // 상세의 입력 칸 (지우는 칸의 비밀번호)
    Finder detailInputs() {
      return find.descendant(
        of: find.byType(FeedbackDetailPage),
        matching: find.byType(TextField),
      );
    }

    testWidgets(
      '남기기: 로그인했으면 닉네임과 비밀번호 칸 없이 제목과 내용만 로그인 값을 실어 보낸다. 로그인이 끝났으면(401) 두 칸이 다시 보이고 쓴 것은 그대로다',
      (tester) async {
        final server = FakeServer();
        server.answerJson(feedbackListKey, feedbackPageJson([]));
        final api = await showList(tester, server);
        await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
        await tester.pumpAndSettle();
        // 웹에서 로그인한 회원의 칸과 같다: 안내 둘, 제목, 내용, [남기기]
        expect(writeInputs(), findsNWidgets(2));
        expect(find.text('글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'), findsNothing);
        expect(
          find.text('누구나 볼 수 있는 게시판이에요. 연락처 같은 개인정보는 적지 말아 주세요.'),
          findsOneWidget,
        );

        // 1. 로그인이 끝났다는 답: 두 칸이 다시 보이고, 제목과 내용은 그대로, 단추 아래에 비회원으로 남기는 길
        server.answers[feedbackWriteKey] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEnded,
        );
        await tester.enterText(writeInputs().at(0), '회원 제목');
        await tester.enterText(writeInputs().at(1), '회원 내용');
        await tester.tap(sendButton());
        await tester.pumpAndSettle();
        expect(lastJsonBody(server, feedbackWriteKey), {
          'title': '회원 제목',
          'content': '회원 내용',
        });
        expect(authOf(server, feedbackWriteKey), 'Bearer $tokenA');
        expect(api.session.loggedIn, isFalse);
        expect(writeInputs(), findsNWidgets(4));
        expect(textOf(tester, writeInputs().at(0)), '회원 제목');
        expect(textOf(tester, writeInputs().at(1)), '회원 내용');
        expect(find.text('글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'), findsOneWidget);
        expect(find.text(guestAgainText), findsOneWidget);
        // 남지 않은 것이 확실한 실패라 목록은 다시 받지 않는다
        expect(
          server.received.where((key) => key == feedbackListKey),
          hasLength(1),
        );

        // 2. 비회원으로 다시 남기면 네 칸을 보내고 로그인 값은 싣지 않는다
        server.answers[feedbackWriteKey] = jsonResponse({
          'id': 31,
        }, status: 201);
        server.answerJson('GET /api/feedbacks/31', feedbackJson(31));
        await tester.enterText(writeInputs().at(2), '손님');
        await tester.enterText(writeInputs().at(3), 'pw1234');
        await tester.ensureVisible(sendButton());
        await tester.tap(sendButton());
        await tester.pumpAndSettle();
        expect(lastJsonBody(server, feedbackWriteKey), {
          'title': '회원 제목',
          'content': '회원 내용',
          'nickname': '손님',
          'password': 'pw1234',
        });
        expect(authOf(server, feedbackWriteKey), isNull);
        expect(find.byType(FeedbackDetailPage), findsOneWidget);
      },
    );

    testWidgets('남기기: 회원으로 남기면 그 피드백의 상세로 바뀐다 (내 피드백이라 비밀번호 칸 없는 [삭제])', (
      tester,
    ) async {
      final server = FakeServer();
      server.answerJson(feedbackListKey, feedbackPageJson([]));
      server.answers[feedbackWriteKey] = jsonResponse({'id': 32}, status: 201);
      server.answerJson(
        'GET /api/feedbacks/32',
        feedbackJson(32, member: true, mine: true),
      );
      await showList(tester, server);
      await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
      await tester.pumpAndSettle();
      await tester.enterText(writeInputs().at(0), '회원 제목');
      await tester.enterText(writeInputs().at(1), '회원 내용');
      await tester.tap(sendButton());
      await tester.pumpAndSettle();

      expect(find.byType(FeedbackDetailPage), findsOneWidget);
      expect(authOf(server, 'GET /api/feedbacks/32'), 'Bearer $tokenA');
      expect(detailInputs(), findsNothing);
      expect(find.widgetWithText(FilledButton, '삭제'), findsOneWidget);
    });

    testWidgets(
      '상세: 내 피드백은 비밀번호 없이 물은 뒤 로그인 값으로 지우고, 남의 회원 피드백에는 지우는 칸이 없다. 비회원 피드백은 비밀번호로 지운다',
      (tester) async {
        final server = FakeServer();
        server.answerJson(
          feedbackListKey,
          feedbackPageJson([
            feedbackRowJson(6),
            feedbackRowJson(7),
            feedbackRowJson(8),
          ]),
        );
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true, mine: true),
        );
        server.answerJson(
          'GET /api/feedbacks/7',
          feedbackJson(7, member: true),
        );
        server.answerJson('GET /api/feedbacks/8', feedbackJson(8));
        await showList(tester, server);

        // 1. 남의 회원 피드백: 지우는 칸이 없다 (상세도 로그인 값을 실어 받았다)
        await openFeedback(tester, '피드백 7');
        expect(authOf(server, 'GET /api/feedbacks/7'), 'Bearer $tokenA');
        expect(find.widgetWithText(FilledButton, '삭제'), findsNothing);
        expect(detailInputs(), findsNothing);
        await tester.pageBack();
        await tester.pumpAndSettle();

        // 2. 비회원 피드백: 로그인했어도 비밀번호로 지운다 (로그인 값은 싣지 않는다)
        await openFeedback(tester, '피드백 8');
        expect(detailInputs(), findsOneWidget);
        server.answers['POST /api/feedbacks/8/delete'] = http.Response('', 204);
        await tester.enterText(detailInputs(), 'pw1234');
        await tester.tap(find.widgetWithText(FilledButton, '삭제'));
        await tester.pumpAndSettle();
        await tester.tap(
          find.descendant(
            of: find.byType(AlertDialog),
            matching: find.text('삭제'),
          ),
        );
        await tester.pumpAndSettle();
        expect(lastJsonBody(server, 'POST /api/feedbacks/8/delete'), {
          'password': 'pw1234',
        });
        expect(authOf(server, 'POST /api/feedbacks/8/delete'), isNull);
        expect(find.byType(FeedbackDetailPage), findsNothing);
        // 알림이 사라질 때까지 기다린다 (3의 알림과 같은 문구라, 남아 있으면 3을 보지 않고 지나간다. PR 전 검토)
        expect(find.text('피드백을 지웠어요.'), findsOneWidget);
        await tester.pump(const Duration(seconds: 5));
        await tester.pumpAndSettle();
        expect(find.text('피드백을 지웠어요.'), findsNothing);

        // 3. 내 피드백: 비밀번호 칸 없이 [삭제]. 웹처럼 "정말 삭제할까요?"를 묻고, 빈 JSON에 로그인 값을 실어 지운다
        await openFeedback(tester, '피드백 6');
        expect(detailInputs(), findsNothing);
        server.answers['POST /api/feedbacks/6/delete'] = http.Response('', 204);
        await tester.tap(find.widgetWithText(FilledButton, '삭제'));
        await tester.pumpAndSettle();
        expect(find.text('정말 삭제할까요?'), findsOneWidget);
        await tester.tap(
          find.descendant(
            of: find.byType(AlertDialog),
            matching: find.text('삭제'),
          ),
        );
        await tester.pumpAndSettle();
        expect(
          lastJsonBody(server, 'POST /api/feedbacks/6/delete'),
          <String, dynamic>{},
        );
        expect(
          authOf(server, 'POST /api/feedbacks/6/delete'),
          'Bearer $tokenA',
        );
        expect(find.byType(FeedbackDetailPage), findsNothing);
        expect(find.text('피드백을 지웠어요.'), findsOneWidget);
      },
    );

    testWidgets(
      '상세: 내 피드백을 지우다 로그인이 끝났으면(401) 알리고, 로그인 값 없이 다시 받아 지우는 칸이 없어진다',
      (tester) async {
        final server = FakeServer();
        server.answerJson(
          feedbackListKey,
          feedbackPageJson([feedbackRowJson(6)]),
        );
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true, mine: true),
        );
        final api = await showList(tester, server);
        await openFeedback(tester, '피드백 6');

        server.answers['POST /api/feedbacks/6/delete'] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEnded,
        );
        // 로그인하지 않은 앱이 받는 상세: 남의 회원 피드백이다
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true),
        );
        await tester.tap(find.widgetWithText(FilledButton, '삭제'));
        await tester.pumpAndSettle();
        await tester.tap(
          find.descendant(
            of: find.byType(AlertDialog),
            matching: find.text('삭제'),
          ),
        );
        await tester.pumpAndSettle();

        expect(find.text(loginEnded), findsOneWidget);
        expect(api.session.loggedIn, isFalse);
        expect(find.byType(FeedbackDetailPage), findsOneWidget);
        expect(authOf(server, 'GET /api/feedbacks/6'), isNull);
        expect(find.widgetWithText(FilledButton, '삭제'), findsNothing);
      },
    );

    testWidgets(
      '상세: 내 피드백을 지우려는데 내 피드백이 아니라는 답(403)이면 알리고, 로그인은 그대로 다시 받아 지우는 칸이 없어진다',
      (tester) async {
        final server = FakeServer();
        server.answerJson(
          feedbackListKey,
          feedbackPageJson([feedbackRowJson(6)]),
        );
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true, mine: true),
        );
        final api = await showList(tester, server);
        await openFeedback(tester, '피드백 6');

        // 다른 기기에서 다른 아이디로 로그인한 사이 같은 드문 때
        const notOwner = '이 피드백을 남긴 회원으로 로그인해야 지울 수 있습니다.';
        server.answers['POST /api/feedbacks/6/delete'] = errorResponse(
          403,
          'NOT_FEEDBACK_OWNER',
          notOwner,
        );
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true),
        );
        final before = server.received
            .where((key) => key == 'GET /api/feedbacks/6')
            .length;
        await tester.tap(find.widgetWithText(FilledButton, '삭제'));
        await tester.pumpAndSettle();
        await tester.tap(
          find.descendant(
            of: find.byType(AlertDialog),
            matching: find.text('삭제'),
          ),
        );
        await tester.pumpAndSettle();

        expect(find.text(notOwner), findsOneWidget);
        expect(api.session.loggedIn, isTrue);
        expect(find.byType(FeedbackDetailPage), findsOneWidget);
        expect(
          server.received.where((key) => key == 'GET /api/feedbacks/6').length,
          before + 1,
        );
        expect(authOf(server, 'GET /api/feedbacks/6'), 'Bearer $tokenA');
        expect(find.widgetWithText(FilledButton, '삭제'), findsNothing);
      },
    );

    testWidgets('상세: 로그인이 끝난 뒤 다시 받지 못해도 내 피드백의 지우는 칸은 바로 없어진다', (
      tester,
    ) async {
      final server = FakeServer();
      server.answerJson(
        feedbackListKey,
        feedbackPageJson([feedbackRowJson(6)]),
      );
      server.answerJson(
        'GET /api/feedbacks/6',
        feedbackJson(6, member: true, mine: true),
      );
      final api = await showList(tester, server);
      await openFeedback(tester, '피드백 6');
      expect(find.widgetWithText(FilledButton, '삭제'), findsOneWidget);

      // 앱으로 돌아와 로그인이 끝난 것을 알았는데(홈의 checkLogin) 피드백을 다시 받지 못했다
      server.answers['GET /api/feedbacks/6'] = http.Response('', 500);
      await api.session.expire(tokenA);
      await tester.pumpAndSettle();
      expect(find.byType(FeedbackDetailPage), findsOneWidget);
      expect(find.widgetWithText(FilledButton, '삭제'), findsNothing);
    });

    testWidgets(
      '상세: 당겨서 새로 고치면 로그인도 서버에 다시 묻는다. 끝났으면(401) 내 피드백의 지우는 칸이 없어진다',
      (tester) async {
        final server = FakeServer();
        server.answerJson(
          feedbackListKey,
          feedbackPageJson([feedbackRowJson(6)]),
        );
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true, mine: true),
        );
        final api = await showList(tester, server);
        await openFeedback(tester, '피드백 6');

        server.answers['GET /api/me'] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEnded,
        );
        server.answerJson(
          'GET /api/feedbacks/6',
          feedbackJson(6, member: true),
        );
        final refreshed = tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        await refreshed;

        expect(authOf(server, 'GET /api/me'), 'Bearer $tokenA');
        expect(api.session.loggedIn, isFalse);
        expect(authOf(server, 'GET /api/feedbacks/6'), isNull);
        expect(find.widgetWithText(FilledButton, '삭제'), findsNothing);
      },
    );

    testWidgets(
      '남기기: 앞서 보낸 것이 남았을 수도 있는데 로그인이 끝났으면(401) 목록을 먼저 보라는 말과 비회원으로 남기는 길을 함께 알린다',
      (tester) async {
        final server = FakeServer();
        server.answerJson(feedbackListKey, feedbackPageJson([]));
        final api = await showList(tester, server);
        await tester.tap(find.widgetWithText(FilledButton, '피드백 남기기'));
        await tester.pumpAndSettle();

        // 1. 답을 받지 못함 (서버 앞단의 502): 남았는지 모른다
        server.answers[feedbackWriteKey] = http.Response('', 502);
        await tester.enterText(writeInputs().at(0), '회원 제목');
        await tester.enterText(writeInputs().at(1), '회원 내용');
        await tester.tap(sendButton());
        await tester.pumpAndSettle();
        expect(
          find.text('답을 받지 못해 피드백이 남았는지 알 수 없어요. 목록에 없으면 다시 남겨 주세요.'),
          findsOneWidget,
        );
        expect(api.session.loggedIn, isTrue);

        // 2. 다시 누르니 로그인이 끝났다는 답: 두 칸이 생긴 까닭과, 앞서 보낸 것을 목록에서 먼저 보라는 말을 함께
        server.answers[feedbackWriteKey] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEnded,
        );
        await tester.tap(sendButton());
        await tester.pumpAndSettle();
        expect(api.session.loggedIn, isFalse);
        expect(writeInputs(), findsNWidgets(4));
        expect(
          find.text(
            '로그인이 끝났어요. 앞서 보낸 피드백이 목록에 없으면 닉네임과 비밀번호를 넣어 남기거나, 마이페이지에서 다시 로그인한 뒤 남겨 주세요.',
          ),
          findsOneWidget,
        );
        expect(find.text(guestAgainText), findsNothing);
      },
    );
  });
}
