import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/my_account_tab.dart';
import 'package:jjikmuk/my_page.dart';
import 'package:jjikmuk/signup_pages.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 앱의 계정 설정을 본다 (JM-154): 계정 탭의 닉네임 바꾸기, 비밀번호 바꾸기 화면, 탈퇴 화면
// 서버의 규칙과 문구는 서버 테스트(AppAccountApiTest)가 본다. 여기서는 앱이 보내는 값, 서버의 문구를 놓는 자리, 로그인 값을 다루는 일을 본다
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final tokenA = 'a' * 64;
  final tokenB = 'b' * 64;
  const accountKey = 'GET /api/me/account';
  const nicknameKey = 'POST /api/me/account/nickname';
  const passwordKey = 'POST /api/me/account/password';
  const withdrawKey = 'POST /api/me/account/withdraw';
  const meKey = 'GET /api/me';
  const logoutKey = 'POST /api/logout';
  const changedNickname = '닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요.';
  const changedPassword = '비밀번호를 바꿨어요. 다른 기기의 로그인은 모두 끊었어요.';
  const noAnswer = '답을 받지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.';
  const maybeChanged =
      '비밀번호 바꾸기의 답을 받지 못했는데 로그인이 끝났어요. 비밀번호가 바뀌었을 수 있으니 새 비밀번호로 먼저 로그인해 보세요.';
  const maybeWithdrawn =
      '답을 받지 못했는데 로그인이 끝났어요. 탈퇴가 된 것으로 보여요. 그동안 찍먹을 써 주셔서 고마워요.';
  final expired = {
    'code': 'LOGIN_EXPIRED',
    'message': '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
    'traceId': 't',
  };

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 로그인한 API 연결과 가짜 서버. 마이페이지는 내 글 탭부터 받는다
  ({FakeServer server, ApiClient api}) loggedIn() {
    final server = FakeServer();
    server.answerJson('GET /api/me/posts?page=1', feedPageJson([]));
    server.answerJson(accountKey, accountJson('회원시험'));
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: tokenA, nickname: '회원시험'),
      ),
    );
    return (server: server, api: api);
  }

  // 마이페이지를 띄우고 계정 탭을 연다 (화면을 세로로 길게 해서 탭이 다 보이게 한다)
  Future<void> showAccountTab(WidgetTester tester, ApiClient api) async {
    tester.view.physicalSize = const Size(800, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(home: MyPage(api: api)));
    await tester.pumpAndSettle();
    await tester.tap(tabLabel('계정'));
    await tester.pumpAndSettle();
  }

  // 그 열쇠로 마지막에 받은 요청
  http.Request lastRequest(FakeServer server, String key) {
    return server.requests[server.received.lastIndexOf(key)];
  }

  // 이름표로 찾은 입력 칸
  Finder field(String label) {
    return find.descendant(
      of: find.byWidgetPredicate(
        (widget) => widget is CommentInputField && widget.label == label,
      ),
      matching: find.byType(TextField),
    );
  }

  String textOf(WidgetTester tester, String label) {
    return tester.widget<TextField>(field(label)).controller!.text;
  }

  Future<void> tapShown(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  double topOf(WidgetTester tester, Finder finder) {
    return tester.getTopLeft(finder).dy;
  }

  // 비밀번호 화면을 열고 세 칸을 채운다
  Future<void> openPassword(WidgetTester tester) async {
    await tapShown(tester, find.text('비밀번호 바꾸기'));
    await tester.enterText(field('지금 비밀번호'), 'old-pass-1234');
    await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
    await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
  }

  // 계정 탭을 위에서 당겨 새로 고친다 (RefreshIndicator의 show. 손으로 당길 때와 같은 일)
  Future<void> pullToRefresh(WidgetTester tester) async {
    final refreshed = tester
        .state<RefreshIndicatorState>(
          find.descendant(
            of: find.byType(MyAccountTab),
            matching: find.byType(RefreshIndicator),
          ),
        )
        .show();
    await tester.pumpAndSettle();
    await refreshed;
  }

  Finder greenButton(String text) {
    return find.widgetWithText(GreenButton, text);
  }

  group('계정 탭', () {
    testWidgets(
      '웹과 같은 차례(알림, 닉네임 님, 닉네임, 보안, 웹에만 있는 것, 로그아웃, 탈퇴)이고, 닉네임을 바꾸면 알림과 다음에 바꿀 때, 닉네임 님이 바뀐다',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);

        // 1. 받은 계정 탭: 닉네임 칸에 지금 닉네임, 안내는 하루에 한 번 (로그인 값을 실어 받는다)
        expect(
          lastRequest(server, accountKey).headers['Authorization'],
          'Bearer $tokenA',
        );
        expect(textOf(tester, '닉네임'), '회원시험');
        expect(shownText('하루에 한 번 바꿀 수 있어요.'), findsOneWidget);
        final order = [
          shownRich('회원시험 님'),
          find.text('닉네임'),
          field('닉네임'),
          greenButton('닉네임 바꾸기'),
          find.text('보안'),
          find.text('비밀번호 바꾸기'),
          shownText('휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹의 마이페이지에서 할 수 있어요.'),
          find.text('로그아웃'),
          find.text('탈퇴'),
        ];
        for (var i = 1; i < order.length; i++) {
          expect(
            topOf(tester, order[i - 1]),
            lessThan(topOf(tester, order[i])),
          );
        }
        // 안내 글은 낱말 가운데에서 줄을 바꾸지 않는다: keepWords가 글자 사이에 U+2060을 넣는다 (빼면 안드로이드에서 "비밀번 / 호"로 끊겼다)
        expect(
          find.byWidgetPredicate(
            (widget) =>
                widget is Text &&
                (widget.data ?? '').contains('\u2060') &&
                plain(widget.data) ==
                    '휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹의 마이페이지에서 할 수 있어요.',
          ),
          findsOneWidget,
        );

        // 2. 바꾼다: 쓴 그대로 보내고, 맨 위에 알림, 칸 아래에 다음에 바꿀 수 있는 때, 닉네임 님과 로그인 상태의 닉네임도 바뀐다
        server.answerJson(
          nicknameKey,
          accountJson('새닉네임', next: '12월 16일 22:10', notice: changedNickname),
        );
        await tester.enterText(field('닉네임'), ' 새닉네임 ');
        await tapShown(tester, greenButton('닉네임 바꾸기'));
        final sent = lastRequest(server, nicknameKey);
        expect(jsonDecode(sent.body), {'nickname': ' 새닉네임 '});
        expect(sent.headers['Authorization'], 'Bearer $tokenA');
        expect(shownText(changedNickname), findsOneWidget);
        expect(
          topOf(tester, shownText(changedNickname)),
          lessThan(topOf(tester, shownRich('새닉네임 님'))),
        );
        expect(shownText('12월 16일 22:10부터 다시 바꿀 수 있어요.'), findsOneWidget);
        expect(textOf(tester, '닉네임'), '새닉네임');
        expect(api.session.user!.nickname, '새닉네임');
        expect(api.session.token, tokenA);

        // 3. 바꾸지 못하면 칸 아래에 서버의 문구 (알림은 지운다). 칸에 쓴 것은 그대로
        server.answerJson(
          nicknameKey,
          fieldErrorJson('nickname', '닉네임은 하루에 한 번 바꿀 수 있어요.'),
          status: 400,
        );
        await tester.enterText(field('닉네임'), '또바꿈');
        await tapShown(tester, greenButton('닉네임 바꾸기'));
        expect(shownText(changedNickname), findsNothing);
        expect(shownText('닉네임은 하루에 한 번 바꿀 수 있어요.'), findsOneWidget);
        expect(
          topOf(tester, shownText('닉네임은 하루에 한 번 바꿀 수 있어요.')),
          greaterThan(topOf(tester, field('닉네임'))),
        );
        expect(textOf(tester, '닉네임'), '또바꿈');
        expect(api.session.user!.nickname, '새닉네임');
      },
    );

    testWidgets(
      '탭을 다시 고르면 조용히 다시 받는다: 고치지 않은 닉네임 칸은 서버의 닉네임으로 바뀌고, 고치던 칸은 그대로다. 받지 못하면 그대로 쓴다',
      (tester) async {
        final (:server, :api) = loggedIn();
        // 계정 API가 없는 서버(404)여도 칸과 안내는 로그인 상태의 닉네임과 기본 안내로 보인다
        server.answers.remove(accountKey);
        await showAccountTab(tester, api);
        expect(textOf(tester, '닉네임'), '회원시험');
        expect(shownText('하루에 한 번 바꿀 수 있어요.'), findsOneWidget);

        // 1. 웹에서 바꿨다: 다른 탭에 갔다 오면 칸도, 닉네임 님도 서버의 닉네임
        server.answerJson(
          accountKey,
          accountJson('웹에서바꿈', next: '12월 16일 9:05'),
        );
        await tester.tap(tabLabel('내 글'));
        await tester.pumpAndSettle();
        await tester.tap(tabLabel('계정'));
        await tester.pumpAndSettle();
        expect(textOf(tester, '닉네임'), '웹에서바꿈');
        expect(shownRich('웹에서바꿈 님'), findsOneWidget);
        expect(shownText('12월 16일 9:05부터 다시 바꿀 수 있어요.'), findsOneWidget);
        expect(api.session.user!.nickname, '웹에서바꿈');

        // 2. 고치던 칸은 다시 받아도 그대로 둔다. 다른 탭으로 넘기면 칸의 초점은 뗀다 (보이지 않는 칸에 글자가 들어가지 않게)
        await tester.enterText(field('닉네임'), '내가쓰는중');
        server.answerJson(accountKey, accountJson('또바꿈'));
        await tester.tap(tabLabel('내 글'));
        await tester.pumpAndSettle();
        expect(
          FocusManager.instance.primaryFocus?.context
              ?.findAncestorWidgetOfExactType<CommentInputField>(),
          isNull,
        );
        await tester.tap(tabLabel('계정'));
        await tester.pumpAndSettle();
        expect(textOf(tester, '닉네임'), '내가쓰는중');
        expect(shownRich('또바꿈 님'), findsOneWidget);
      },
    );

    testWidgets(
      '닉네임을 보내고 답을 받지 못하면 조용히 다시 받는다: 그대로면 연결을 보라고 하고, 바뀌어 있으면 바꾼 알림이다',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);

        // 1. 바뀌지 않았다: 칸 아래에 연결을 보라는 문구, 닉네임 님은 그대로
        server.cutAfterBytes = 0;
        await tester.enterText(field('닉네임'), '새닉네임');
        await tapShown(tester, greenButton('닉네임 바꾸기'));
        expect(shownText(noAnswer), findsOneWidget);
        expect(shownRich('회원시험 님'), findsOneWidget);

        // 2. 서버는 바꿨는데 답이 오지 않은 것처럼: 보내는 연결이 끊기고, 다시 받으면 바뀐 닉네임 (PR 전 검토)
        server.cutAfterBytes = 0;
        server.answerJson(
          accountKey,
          accountJson('새닉네임', next: '12월 16일 22:10'),
        );
        await tapShown(tester, greenButton('닉네임 바꾸기'));
        expect(shownText(noAnswer), findsNothing);
        expect(shownText(changedNickname), findsOneWidget);
        expect(shownRich('새닉네임 님'), findsOneWidget);
        expect(shownText('12월 16일 22:10부터 다시 바꿀 수 있어요.'), findsOneWidget);
        expect(api.session.user!.nickname, '새닉네임');

        // 3. 칸은 고치지 않은 칸이 되어, 웹에서 또 바꾸면 따라 바뀐다
        server.answerJson(
          accountKey,
          accountJson('웹에서또바꿈', next: '12월 16일 22:30'),
        );
        await tester.tap(tabLabel('내 글'));
        await tester.pumpAndSettle();
        await tester.tap(tabLabel('계정'));
        await tester.pumpAndSettle();
        expect(textOf(tester, '닉네임'), '웹에서또바꿈');
      },
    );

    testWidgets('보내는 동안 단추를 막고 다른 화면을 열지 않는다. 다른 탭으로 넘겨도 돌아오면 그 답의 문구가 있다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      // 대조: 보내기 전에는 당기면 다시 받는다
      final before = server.received.where((key) => key == accountKey).length;
      await pullToRefresh(tester);
      expect(
        server.received.where((key) => key == accountKey).length,
        before + 1,
      );
      final answer = Completer<http.Response>();
      server.held[nicknameKey] = answer.future;
      await tester.enterText(field('닉네임'), '남이쓰는이름');
      await tapShown(tester, greenButton('닉네임 바꾸기'));
      expect(
        tester.widget<GreenButton>(greenButton('바꾸는 중…')).onPressed,
        isNull,
      );
      // 두 요청이 겹치지 않게 비밀번호 바꾸기와 탈퇴는 열리지 않는다 (PR 전 검토)
      await tapShown(tester, find.text('비밀번호 바꾸기'));
      expect(find.byType(AccountPasswordPage), findsNothing);
      await tapShown(tester, find.text('탈퇴'));
      expect(find.byType(AccountWithdrawPage), findsNothing);
      // 답을 기다리는 동안 당겨서 새로 고쳐도 다시 받지 않는다 (바꾸기 전에 읽은 닉네임이 늦게 와 덮지 않게)
      final reads = server.received.where((key) => key == accountKey).length;
      await pullToRefresh(tester);
      expect(server.received.where((key) => key == accountKey).length, reads);

      // 탭을 넘긴 사이 답이 온다: 계정 탭은 버려지지 않고 남아 있다 (다른 회원 탭과 같다)
      await tester.tap(tabLabel('내 글'));
      await tester.pumpAndSettle();
      answer.complete(
        jsonResponse(
          fieldErrorJson('nickname', '다른 회원이 쓰고 있는 닉네임이에요.'),
          status: 400,
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(tabLabel('계정'));
      await tester.pumpAndSettle();
      expect(shownText('다른 회원이 쓰고 있는 닉네임이에요.'), findsOneWidget);
      expect(textOf(tester, '닉네임'), '남이쓰는이름');
    });

    testWidgets(
      '닉네임 칸과 탈퇴의 비밀번호 칸은 자판의 단추로 보내지 않는다 (아이폰은 자판을 내리는 길이 자판의 단추뿐이다)',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);
        // 보내지 않는 칸이라 자판의 단추는 [다음]이다: 누르면 초점이 다음으로 옮겨 가 자판만 내려간다
        Future<void> pressKeys(String label) async {
          expect(
            tester.widget<TextField>(field(label)).textInputAction,
            TextInputAction.next,
          );
          await tester.testTextInput.receiveAction(TextInputAction.next);
          await tester.pumpAndSettle();
          expect(tester.testTextInput.isVisible, isFalse);
          // [완료]를 보내는 자판이어도 보내지 않는다
          await tester.showKeyboard(field(label));
          await tester.testTextInput.receiveAction(TextInputAction.done);
          await tester.pumpAndSettle();
        }

        await tester.enterText(field('닉네임'), '단추로바꿈');
        await pressKeys('닉네임');
        expect(server.received, isNot(contains(nicknameKey)));
        await tapShown(tester, find.text('탈퇴'));
        await tester.enterText(field('비밀번호'), 'old-pass-1234');
        await pressKeys('비밀번호');
        expect(server.received, isNot(contains(withdrawKey)));
        expect(find.byType(AccountWithdrawPage), findsOneWidget);
        expect(api.session.loggedIn, isTrue);
      },
    );

    test('바꾸기 전에 읽은 답이 바꾸기의 답보다 늦게 와도 새 닉네임을 옛 닉네임으로 되돌리지 않는다', () async {
      final (:server, :api) = loggedIn();
      final staleAccount = Completer<http.Response>();
      final staleMe = Completer<http.Response>();
      server.held[accountKey] = staleAccount.future;
      server.held[meKey] = staleMe.future;
      final reading = api.fetchAccount();
      final checking = api.checkLogin();
      await Future<void>.delayed(Duration.zero);
      server.answerJson(
        nicknameKey,
        accountJson('새닉네임', notice: changedNickname),
      );
      await api.changeNickname('새닉네임');
      expect(api.session.user!.nickname, '새닉네임');
      staleAccount.complete(jsonResponse(accountJson('회원시험')));
      staleMe.complete(jsonResponse({'nickname': '회원시험'}));
      await reading;
      await checking;
      expect(api.session.user!.nickname, '새닉네임');

      // 바꾸기를 보낸 뒤에 시작한 읽기도, 바꾸기의 답보다 늦게 오면 넣지 않는다 (서버가 바꾸기보다 먼저 읽었을 수 있다)
      final changing = Completer<http.Response>();
      final during = Completer<http.Response>();
      server.held[nicknameKey] = changing.future;
      server.held[accountKey] = during.future;
      final change = api.changeNickname('또새닉네임');
      await Future<void>.delayed(Duration.zero);
      final readingDuring = api.fetchAccount();
      await Future<void>.delayed(Duration.zero);
      changing.complete(
        jsonResponse(accountJson('또새닉네임', notice: changedNickname)),
      );
      await change;
      during.complete(jsonResponse(accountJson('새닉네임')));
      await readingDuring;
      expect(api.session.user!.nickname, '또새닉네임');
    });
  });

  group('비밀번호 바꾸기', () {
    testWidgets('웹과 같은 칸과 안내. 바꾸면 새 로그인 값을 두고 계정 탭으로 돌아와 알림', (tester) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openPassword(tester);
      final order = [
        find.text('지금 비밀번호'),
        find.text('새 비밀번호'),
        shownText('8자 이상'),
        find.text('새 비밀번호 확인'),
        shownText('바꾸면 이 휴대폰만 남기고, 이 계정으로 로그인해 둔 다른 기기는 모두 로그아웃돼요.'),
        greenButton('비밀번호 바꾸기'),
        find.text('지금 비밀번호를 모르겠어요'),
      ];
      for (var i = 1; i < order.length; i++) {
        expect(topOf(tester, order[i - 1]), lessThan(topOf(tester, order[i])));
      }

      server.answerJson(passwordKey, {
        'token': tokenB,
        'nickname': '회원시험',
        'notice': changedPassword,
      });
      await tapShown(tester, greenButton('비밀번호 바꾸기'));
      final sent = lastRequest(server, passwordKey);
      expect(jsonDecode(sent.body), {
        'currentPassword': 'old-pass-1234',
        'password': 'new-pass-5678',
        'passwordAgain': 'new-pass-5678',
      });
      expect(sent.headers['Authorization'], 'Bearer $tokenA');
      // 계정 탭으로 돌아와 맨 위에 알림. 로그인 값은 새 값이고, 다음 요청은 새 값을 싣는다
      expect(find.byType(AccountPasswordPage), findsNothing);
      expect(shownText(changedPassword), findsOneWidget);
      expect(api.session.token, tokenB);
      expect(api.session.user!.nickname, '회원시험');
      await tester.tap(tabLabel('내 글'));
      await tester.pumpAndSettle();
      await tester.tap(tabLabel('계정'));
      await tester.pumpAndSettle();
      expect(
        lastRequest(server, accountKey).headers['Authorization'],
        'Bearer $tokenB',
      );
    });

    testWidgets(
      '닉네임 칸을 쓰다가 열고 바꾸고 돌아오면 칸에 초점이 없고, 지난 문구는 지워지고, 칸은 지금 닉네임이다 (초안에서 찾음)',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);
        server.answerJson(
          nicknameKey,
          fieldErrorJson('nickname', '닉네임은 하루에 한 번 바꿀 수 있어요.'),
          status: 400,
        );
        await tester.enterText(field('닉네임'), '쓰던닉네임');
        await tapShown(tester, greenButton('닉네임 바꾸기'));
        await tester.showKeyboard(field('닉네임'));
        expect(shownText('닉네임은 하루에 한 번 바꿀 수 있어요.'), findsOneWidget);

        await openPassword(tester);
        server.answerJson(passwordKey, {
          'token': tokenB,
          'nickname': '회원시험',
          'notice': changedPassword,
        });
        await tapShown(tester, greenButton('비밀번호 바꾸기'));
        expect(shownText(changedPassword), findsOneWidget);
        expect(shownText('닉네임은 하루에 한 번 바꿀 수 있어요.'), findsNothing);
        expect(textOf(tester, '닉네임'), '회원시험');
        expect(
          FocusManager.instance.primaryFocus?.context
              ?.findAncestorWidgetOfExactType<CommentInputField>(),
          isNull,
        );
      },
    );

    // 닉네임을 보낸 뒤 다른 화면에 갔다 오는 차례 (배포 뒤 사진에서 찾음). 화면마다 따로 두어, 고친 줄을 되돌리면 둘 다 따로 실패한다
    for (final (name, opener, page) in [
      ('비밀번호 바꾸기 화면', '비밀번호 바꾸기', AccountPasswordPage),
      ('탈퇴 화면', '탈퇴', AccountWithdrawPage),
    ]) {
      testWidgets(
        '닉네임을 보낸 뒤 $name에 갔다 와도 닉네임 칸에 초점이 돌아오지 않고 자판이 뜨지 않는다 (배포 뒤 사진에서 찾음)',
        (tester) async {
          final (:server, :api) = loggedIn();
          await showAccountTab(tester, api);
          server.answerJson(
            nicknameKey,
            fieldErrorJson('nickname', '지금 닉네임과 같아요.'),
            status: 400,
          );

          // 칸에 쓰고 [닉네임 바꾸기]를 누른다 (위의 초안 테스트와 달리 칸에 초점을 다시 주지 않고 다른 화면을 연다)
          await tester.enterText(field('닉네임'), '쓰던닉네임');
          expect(tester.testTextInput.isVisible, isTrue);
          await tapShown(tester, greenButton('닉네임 바꾸기'));
          expect(shownText('지금 닉네임과 같아요.'), findsOneWidget);
          expect(tester.testTextInput.isVisible, isFalse);

          // 그 화면을 열고 아무것도 하지 않고 돌아온다 (뒤로 단추: PopScope를 거친다)
          await tapShown(tester, find.text(opener));
          expect(find.byType(page), findsOneWidget);
          await tester.pageBack();
          await tester.pumpAndSettle();
          expect(find.byType(page), findsNothing);
          expect(
            FocusManager.instance.primaryFocus?.context
                ?.findAncestorWidgetOfExactType<CommentInputField>(),
            isNull,
          );
          expect(tester.testTextInput.isVisible, isFalse);
          expect(server.received.where((key) => key == nicknameKey).length, 1);
        },
      );
    }

    // 비밀번호 바꾸기 화면의 같은 차례는 위의 초안 테스트가 본다 (JM-159: 탈퇴 쪽의 호출을 지워도 실패하는 테스트가 없던 것)
    testWidgets('닉네임 칸을 쓰다가 탈퇴 화면에 갔다 와도 자판이 뜨지 않는다', (tester) async {
      final (server: _, :api) = loggedIn();
      await showAccountTab(tester, api);
      await tester.enterText(field('닉네임'), '쓰던닉네임');
      expect(tester.testTextInput.isVisible, isTrue);
      await tapShown(tester, find.text('탈퇴'));
      expect(find.byType(AccountWithdrawPage), findsOneWidget);
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.byType(AccountWithdrawPage), findsNothing);
      expect(
        FocusManager.instance.primaryFocus?.context
            ?.findAncestorWidgetOfExactType<CommentInputField>(),
        isNull,
      );
      expect(tester.testTextInput.isVisible, isFalse);
      expect(tester.widget<TextField>(field('닉네임')).controller!.text, '쓰던닉네임');
    });

    testWidgets('바꾸지 못하면 웹과 같은 자리에 서버의 문구이고 비밀번호 칸은 빈다. 로그인 값은 그대로', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openPassword(tester);
      server.answerJson(passwordKey, {
        'code': 'INVALID_REQUEST',
        'message': '입력값을 확인해 주세요.',
        'traceId': 't',
        'fieldErrors': [
          {
            'field': 'currentPassword',
            'message': '비밀번호가 맞지 않아요. 3번 더 틀리면 로그인이 막혀요.',
          },
          {
            'field': 'passwordFits',
            'message': '비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.',
          },
          {'field': 'passwordSame', 'message': '두 비밀번호가 달라요. 같게 적어 주세요.'},
          {'field': 'somethingNew', 'message': '앱이 아직 모르는 칸의 문구'},
        ],
      }, status: 400);
      await tapShown(tester, greenButton('비밀번호 바꾸기'));
      final wrong = shownText('비밀번호가 맞지 않아요. 3번 더 틀리면 로그인이 막혀요.');
      final fits = shownText('비밀번호가 너무 길어요. 한글은 24자까지 쓸 수 있어요.');
      final same = shownText('두 비밀번호가 달라요. 같게 적어 주세요.');
      final other = shownText('앱이 아직 모르는 칸의 문구');
      // 지금 비밀번호 아래, 새 비밀번호의 안내 아래, 확인 칸 아래, 단추 아래
      expect(
        topOf(tester, wrong),
        greaterThan(topOf(tester, field('지금 비밀번호'))),
      );
      expect(
        topOf(tester, wrong),
        lessThan(topOf(tester, find.text('새 비밀번호'))),
      );
      expect(
        topOf(tester, fits),
        greaterThan(topOf(tester, shownText('8자 이상'))),
      );
      expect(
        topOf(tester, fits),
        lessThan(topOf(tester, find.text('새 비밀번호 확인'))),
      );
      expect(
        topOf(tester, same),
        greaterThan(topOf(tester, field('새 비밀번호 확인'))),
      );
      expect(
        topOf(tester, other),
        greaterThan(topOf(tester, greenButton('비밀번호 바꾸기'))),
      );
      expect(textOf(tester, '지금 비밀번호'), isEmpty);
      expect(textOf(tester, '새 비밀번호'), isEmpty);
      expect(textOf(tester, '새 비밀번호 확인'), isEmpty);
      expect(api.session.token, tokenA);
    });

    testWidgets(
      '보내는 동안 단추를 막고 뒤로 가지 않는다. 로그인이 끝났다는 답(401)이면 마이페이지의 로그인 칸으로 돌아간다',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);
        await openPassword(tester);
        // 휴대폰처럼 "바꾸는 중…"을 그린 뒤에 답이 온다 (가짜 서버가 바로 답하면 그리기 전에 끝나 보지 못하던 것, PR 전 검토)
        final answer = Completer<http.Response>();
        server.held[passwordKey] = answer.future;
        await tapShown(tester, greenButton('비밀번호 바꾸기'));
        expect(
          tester.widget<GreenButton>(greenButton('바꾸는 중…')).onPressed,
          isNull,
        );
        await tester.binding.handlePopRoute();
        await tester.pumpAndSettle();
        expect(find.byType(AccountPasswordPage), findsOneWidget);
        answer.complete(jsonResponse(expired, status: 401));
        // 닫히는 동안 로그인 상태가 또 알려도(안내를 바꿈) 아래의 마이페이지까지 닫지 않는다
        await tester.pump();
        api.session.explainEnded(LoginSession.endedText);
        await tester.pumpAndSettle();
        expect(find.byType(AccountPasswordPage), findsNothing);
        expect(find.byType(MyPage), findsOneWidget);
        expect(api.session.loggedIn, isFalse);
        expect(find.text(LoginSession.endedText), findsOneWidget);
        expect(find.text('로그인'), findsOneWidget);
      },
    );

    testWidgets(
      '답을 받지 못하면 서버에 묻는다: 로그인이 끝났으면 바뀐 것이라 새 비밀번호로 로그인하라고 하고, 그대로면 연결을 보라고 한다',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);

        // 1. 그대로다 (로그인 값을 아직 쓸 수 있다): 화면에 남아 다시 누를 수 있다
        await openPassword(tester);
        server.cutAfterBytes = 0;
        server.answerJson(meKey, {'nickname': '회원시험'});
        await tapShown(tester, greenButton('비밀번호 바꾸기'));
        expect(find.byType(AccountPasswordPage), findsOneWidget);
        expect(
          shownText('답을 받지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'),
          findsOneWidget,
        );
        expect(
          lastRequest(server, meKey).headers['Authorization'],
          'Bearer $tokenA',
        );
        expect(api.session.token, tokenA);

        // 2. 바뀌었을 수 있다 (이 로그인 값도 끝났다): 묻는 동안은 "바꾸는 중…"이고, 끝났으면 로그인 칸으로 돌아가 알맞은 안내
        await tester.enterText(field('지금 비밀번호'), 'old-pass-1234');
        await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
        await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
        server.cutAfterBytes = 0;
        final asking = Completer<http.Response>();
        server.held[meKey] = asking.future;
        await tapShown(tester, greenButton('비밀번호 바꾸기'));
        expect(greenButton('바꾸는 중…'), findsOneWidget);
        expect(shownText(noAnswer), findsNothing);
        asking.complete(jsonResponse(expired, status: 401));
        await tester.pumpAndSettle();
        expect(find.byType(AccountPasswordPage), findsNothing);
        expect(api.session.loggedIn, isFalse);
        expect(find.text(maybeChanged), findsOneWidget);
      },
    );

    testWidgets('답을 받지 못하고 물어도 모르면, 다시 보낸 바꾸기의 401은 앞의 바꾸기가 닿은 것으로 본다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openPassword(tester);
      // 보내는 연결도, 묻는 연결도 답을 받지 못한다 (묻기는 서버의 오류)
      server.cutAfterBytes = 0;
      server.answers[meKey] = http.Response('', 502);
      await tapShown(tester, greenButton('비밀번호 바꾸기'));
      expect(find.byType(AccountPasswordPage), findsOneWidget);
      expect(shownText(noAnswer), findsOneWidget);
      // 다시 보낸다: 앞의 바꾸기로 옛 로그인 값이 끝나 401
      await tester.enterText(field('지금 비밀번호'), 'old-pass-1234');
      await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
      await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
      server.answerJson(passwordKey, expired, status: 401);
      await tapShown(tester, greenButton('비밀번호 바꾸기'));
      expect(find.byType(AccountPasswordPage), findsNothing);
      expect(find.text(maybeChanged), findsOneWidget);
    });

    test('바꾸는 사이 옛 로그인 값의 401이 먼저 와 로그인이 지워졌어도, 바꾸기의 답으로 온 새 값을 둔다', () async {
      final (:server, :api) = loggedIn();
      final answer = Completer<http.Response>();
      server.held[passwordKey] = answer.future;
      server.answers[logoutKey] = http.Response('', 204);
      final changing = api.changePassword(
        currentPassword: 'old-pass-1234',
        password: 'new-pass-5678',
        passwordAgain: 'new-pass-5678',
      );
      await Future<void>.delayed(Duration.zero);
      // 앱으로 돌아와 물은 확인이 서버가 바꾼 뒤에 닿아 401 (옛 값)
      server.answerJson(meKey, expired, status: 401);
      await api.checkLogin();
      expect(api.session.loggedIn, isFalse);
      answer.complete(
        jsonResponse({
          'token': tokenB,
          'nickname': '회원시험',
          'notice': changedPassword,
        }),
      );
      expect(await changing, changedPassword);
      await Future<void>.delayed(Duration.zero);
      expect(api.session.token, tokenB);
      expect(api.session.notice, isNull);
      expect(server.received, isNot(contains(logoutKey)));
    });

    test('답을 기다리는 사이 로그아웃했으면 새 로그인 값을 두지 않고 서버에 그 로그인을 끝내라고 알린다', () async {
      final (:server, :api) = loggedIn();
      final answer = Completer<http.Response>();
      server.held[passwordKey] = answer.future;
      server.answers[logoutKey] = http.Response('', 204);
      final changing = api.changePassword(
        currentPassword: 'old-pass-1234',
        password: 'new-pass-5678',
        passwordAgain: 'new-pass-5678',
      );
      await Future<void>.delayed(Duration.zero);
      await api.logout();
      answer.complete(
        jsonResponse({
          'token': tokenB,
          'nickname': '회원시험',
          'notice': changedPassword,
        }),
      );
      expect(await changing, changedPassword);
      await Future<void>.delayed(Duration.zero);
      expect(api.session.loggedIn, isFalse);
      // 로그아웃 둘: 이 휴대폰의 옛 값, 그리고 답으로 온 새 값
      final logouts = [
        for (var i = 0; i < server.received.length; i++)
          if (server.received[i] == logoutKey)
            server.requests[i].headers['Authorization'],
      ];
      expect(logouts, ['Bearer $tokenA', 'Bearer $tokenB']);
    });

    testWidgets('"지금 비밀번호를 모르겠어요"는 앱 안의 비밀번호 찾기를 연다 (JM-155)', (tester) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openPassword(tester);
      await tapShown(tester, find.text('지금 비밀번호를 모르겠어요'));
      expect(find.byType(FindPasswordPage), findsOneWidget);
      // 로그인한 채로 연다 (새 비밀번호를 정하기 전에는 이 휴대폰의 로그인을 그대로 둔다)
      expect(api.session.token, tokenA);
    });
  });

  test('실패 문구: 기능이 꺼짐(404), 서버의 문구, 문구 없는 실패, 답을 받지 못함', () {
    expect(
      accountFailureText(ApiException(404, 'NOT_FOUND'), AccountWork.withdraw),
      '지금은 탈퇴할 수 없어요. 잠시 뒤에 다시 시도해 주세요.',
    );
    expect(
      accountFailureText(
        ApiException(400, 'INVALID_REQUEST', message: '서버의 문구'),
        AccountWork.password,
      ),
      '서버의 문구',
    );
    expect(
      accountFailureText(ApiException(500, null), AccountWork.nickname),
      '닉네임을 바꾸지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
    );
    expect(accountFailureText(Exception('끊김'), AccountWork.password), noAnswer);
  });

  group('탈퇴', () {
    Future<void> openWithdraw(WidgetTester tester) async {
      await tapShown(tester, find.text('탈퇴'));
      await tester.enterText(field('비밀번호'), 'old-pass-1234');
    }

    Finder withdrawButton() {
      return find.widgetWithText(FilledButton, '탈퇴하기');
    }

    test('지워지는 것과 남는 것의 목록, 안내, 칸, 단추, 링크는 웹의 탈퇴 화면(account-withdraw.jsp)과 같은 글자다', () {
      final jsp = File(
        '../backend/src/main/webapp/WEB-INF/views/member/account-withdraw.jsp',
      ).readAsStringSync();
      // 두 목록을 제목에서 나눠 따로 견준다: 한 줄이 "바로 지워져요"에서 "남아요"로 옮겨 가도 걸린다 (PR 전 검토)
      List<String> itemsOf(String part) {
        return [
          for (final match in RegExp(r'<li>([^<]*)</li>').allMatches(part))
            match.group(1)!,
        ];
      }

      final parts = jsp.split('<strong>남아요</strong>');
      expect(parts, hasLength(2));
      expect(itemsOf(parts[0]), AccountWithdrawPage.deleted);
      expect(itemsOf(parts[1]), AccountWithdrawPage.kept);
      for (final text in [
        '<strong>바로 지워져요</strong>',
        '<strong>남아요</strong>',
        '탈퇴하면 이 아이디, 이메일, 닉네임은 다른 사람도 가입에 쓸 수 있어요.',
        '>비밀번호</label>',
        '탈퇴하기',
        '탈퇴하는 중…',
        '비밀번호를 모르겠어요',
      ]) {
        expect(jsp, contains(text));
      }
      final done = File(
        '../backend/src/main/webapp/WEB-INF/views/member/account-withdrawn.jsp',
      ).readAsStringSync();
      expect(done, contains('탈퇴를 마쳤어요. 그동안 찍먹을 써 주셔서 고마워요.'));
      expect(done, contains('가입하지 않아도 지금처럼 글을 보고 올릴 수 있어요.'));
    });

    testWidgets('비밀번호가 틀리면 칸 아래에 서버의 문구이고 칸은 빈다. 맞으면 "탈퇴했어요"이고 휴대폰의 로그인을 지운다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openWithdraw(tester);
      // 웹의 탈퇴 화면과 같은 글자가 앱 화면에 보인다 (위 테스트가 웹 화면과 견준 글자)
      for (final text in [
        '바로 지워져요',
        ...AccountWithdrawPage.deleted,
        '남아요',
        ...AccountWithdrawPage.kept,
        '탈퇴하면 이 아이디, 이메일, 닉네임은 다른 사람도 가입에 쓸 수 있어요.',
        '비밀번호를 모르겠어요',
      ]) {
        expect(shownText(text), findsOneWidget, reason: text);
      }
      expect(
        topOf(tester, shownText(AccountWithdrawPage.deleted.last)),
        lessThan(topOf(tester, shownText('남아요'))),
      );

      // 1. 틀림
      server.answerJson(
        withdrawKey,
        fieldErrorJson('password', '비밀번호가 맞지 않아요.'),
        status: 400,
      );
      await tapShown(tester, withdrawButton());
      expect(jsonDecode(lastRequest(server, withdrawKey).body), {
        'password': 'old-pass-1234',
      });
      expect(
        lastRequest(server, withdrawKey).headers['Authorization'],
        'Bearer $tokenA',
      );
      expect(shownText('비밀번호가 맞지 않아요.'), findsOneWidget);
      expect(
        topOf(tester, shownText('비밀번호가 맞지 않아요.')),
        greaterThan(topOf(tester, field('비밀번호'))),
      );
      expect(textOf(tester, '비밀번호'), isEmpty);
      expect(api.session.loggedIn, isTrue);

      // 2. 맞음: 탈퇴했어요 화면, 로그인은 지워졌고, 뒤로 가면 마이페이지의 로그인 칸 (끝났다는 안내는 없다)
      await tester.enterText(field('비밀번호'), 'old-pass-1234');
      server.answers[withdrawKey] = http.Response('', 204);
      await tapShown(tester, withdrawButton());
      expect(find.text('탈퇴했어요'), findsOneWidget);
      expect(shownText('탈퇴를 마쳤어요. 그동안 찍먹을 써 주셔서 고마워요.'), findsOneWidget);
      expect(shownText('가입하지 않아도 지금처럼 글을 보고 올릴 수 있어요.'), findsOneWidget);
      expect(api.session.loggedIn, isFalse);
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.text('로그인'), findsOneWidget);
      expect(find.text(LoginSession.endedText), findsNothing);
    });

    testWidgets(
      '답을 받지 못하면 서버에 묻는다: 묻는 동안은 "탈퇴하는 중…", 그대로면 연결을 보라고 하고, 로그인이 끝났으면 탈퇴한 것이다',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);
        await openWithdraw(tester);

        // 1. 그대로다: 묻는 동안은 문구 없이 "탈퇴하는 중…"이고 뒤로 가지 않는다 (PR 전 검토)
        server.cutAfterBytes = 0;
        final asking = Completer<http.Response>();
        server.held[meKey] = asking.future;
        await tapShown(tester, withdrawButton());
        expect(find.widgetWithText(FilledButton, '탈퇴하는 중…'), findsOneWidget);
        expect(shownText(noAnswer), findsNothing);
        await tester.binding.handlePopRoute();
        await tester.pumpAndSettle();
        expect(find.byType(AccountWithdrawPage), findsOneWidget);
        asking.complete(jsonResponse({'nickname': '회원시험'}));
        await tester.pumpAndSettle();
        expect(shownText(noAnswer), findsOneWidget);
        expect(withdrawButton(), findsOneWidget);
        expect(find.byType(AccountWithdrawPage), findsOneWidget);
        expect(api.session.loggedIn, isTrue);

        // 2. 탈퇴했다 (로그인 값이 지워졌다). 로그인 칸 위에 "로그인이 끝났어요"를 남기지 않는다 (탈퇴의 204와 같다)
        await tester.enterText(field('비밀번호'), 'old-pass-1234');
        server.cutAfterBytes = 0;
        server.answerJson(meKey, expired, status: 401);
        await tapShown(tester, withdrawButton());
        expect(find.text('탈퇴했어요'), findsOneWidget);
        expect(shownText(maybeWithdrawn), findsOneWidget);
        expect(shownText(noAnswer), findsNothing);
        expect(api.session.loggedIn, isFalse);
        expect(api.session.notice, isNull);
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.text('로그인'), findsOneWidget);
        expect(find.text(LoginSession.endedText), findsNothing);
      },
    );

    testWidgets(
      '탈퇴를 보내는 사이 다른 확인이 로그인이 끝났다는 답(401)을 받고 탈퇴의 답은 받지 못하면, 화면에 갇히지 않고 "탈퇴했어요"다',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);
        await openWithdraw(tester);
        final answer = Completer<http.Response>();
        server.held[withdrawKey] = answer.future;
        await tapShown(tester, withdrawButton());
        // 앱으로 돌아올 때의 확인(home_page의 checkLogin)이 서버가 탈퇴시킨 뒤에 닿아 401 (PR 전 검토의 반박에서 찾음)
        server.answerJson(meKey, expired, status: 401);
        api.checkLogin();
        await tester.pumpAndSettle();
        expect(api.session.loggedIn, isFalse);
        expect(find.byType(AccountWithdrawPage), findsOneWidget);
        // 탈퇴의 연결은 답 없이 끊긴다
        answer.completeError(http.ClientException('끊김'));
        await tester.pumpAndSettle();
        expect(find.text('탈퇴했어요'), findsOneWidget);
        expect(shownText(maybeWithdrawn), findsOneWidget);
        expect(api.session.notice, isNull);
        // 뒤로 갈 수 있다
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.byType(AccountWithdrawPage), findsNothing);
        expect(find.text('로그인'), findsOneWidget);
      },
    );

    testWidgets('답을 받지 못하고 물어도 모르면, 다시 보낸 탈퇴의 401은 앞의 탈퇴가 닿은 것으로 본다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openWithdraw(tester);
      server.cutAfterBytes = 0;
      server.answers[meKey] = http.Response('', 502);
      await tapShown(tester, withdrawButton());
      expect(shownText(noAnswer), findsOneWidget);
      await tester.enterText(field('비밀번호'), 'old-pass-1234');
      server.answerJson(withdrawKey, expired, status: 401);
      await tapShown(tester, withdrawButton());
      expect(find.text('탈퇴했어요'), findsOneWidget);
      expect(shownText(maybeWithdrawn), findsOneWidget);
      expect(api.session.notice, isNull);
    });

    testWidgets('로그인이 끝났다는 답(401)이면 마이페이지의 로그인 칸으로 돌아간다', (tester) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await openWithdraw(tester);
      // 휴대폰처럼 "탈퇴하는 중…"을 그린 뒤에 답이 온다 (PR 전 검토)
      final answer = Completer<http.Response>();
      server.held[withdrawKey] = answer.future;
      await tapShown(tester, withdrawButton());
      expect(find.widgetWithText(FilledButton, '탈퇴하는 중…'), findsOneWidget);
      answer.complete(jsonResponse(expired, status: 401));
      await tester.pumpAndSettle();
      expect(find.byType(AccountWithdrawPage), findsNothing);
      expect(find.text(LoginSession.endedText), findsOneWidget);
    });
  });

  // 비밀번호 바꾸기와 탈퇴의 "모르겠어요"로 연 비밀번호 찾기 (JM-155 PR 전 검토)
  group('찾기 화면에 갔다 오기', () {
    // 바꾸지 못한 바로 뒤에 찾기를 열고 돌아온다 (칸에 초점을 다시 주지 않는다). 화면마다 따로 두어, 고친 줄을 되돌리면 따로 실패한다
    for (final (name, open, key, wrong, link, page) in [
      (
        '비밀번호 바꾸기',
        '비밀번호 바꾸기',
        passwordKey,
        'currentPassword',
        '지금 비밀번호를 모르겠어요',
        AccountPasswordPage,
      ),
      ('탈퇴', '탈퇴', withdrawKey, 'password', '비밀번호를 모르겠어요', AccountWithdrawPage),
    ]) {
      testWidgets('$name를 하지 못한 뒤 찾기 화면에 갔다 와도 칸에 초점이 돌아오지 않고 자판이 뜨지 않는다', (
        tester,
      ) async {
        final (:server, :api) = loggedIn();
        await showAccountTab(tester, api);
        server.answerJson(
          key,
          fieldErrorJson(wrong, '비밀번호가 맞지 않아요.'),
          status: 400,
        );
        await tapShown(tester, find.text(open));
        expect(find.byType(page), findsOneWidget);
        if (page == AccountPasswordPage) {
          await tester.enterText(field('지금 비밀번호'), 'old-pass-1234');
          await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
          await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
        } else {
          await tester.enterText(field('비밀번호'), 'old-pass-1234');
        }
        expect(tester.testTextInput.isVisible, isTrue);
        await tapShown(
          tester,
          page == AccountPasswordPage
              ? greenButton('비밀번호 바꾸기')
              : find.widgetWithText(FilledButton, '탈퇴하기'),
        );
        expect(shownText('비밀번호가 맞지 않아요.'), findsOneWidget);
        expect(tester.testTextInput.isVisible, isFalse);

        await tapShown(tester, find.text(link));
        expect(find.byType(FindPasswordPage), findsOneWidget);
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.byType(FindPasswordPage), findsNothing);
        expect(find.byType(page), findsOneWidget);
        expect(
          FocusManager.instance.primaryFocus?.context
              ?.findAncestorWidgetOfExactType<CommentInputField>(),
          isNull,
        );
        expect(tester.testTextInput.isVisible, isFalse);
      });
    }

    testWidgets('찾기 화면에 있는 사이 로그인이 끝났으면 돌아올 때 비밀번호 바꾸기 화면도 닫고 로그인 칸이다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      await tapShown(tester, find.text('비밀번호 바꾸기'));
      await tapShown(tester, find.text('지금 비밀번호를 모르겠어요'));
      expect(find.byType(FindPasswordPage), findsOneWidget);
      // 다른 요청이 로그인이 끝났다는 답(401)을 받았다
      await api.session.expire(tokenA);
      await tester.pumpAndSettle();
      // 위에 찾기 화면이 있는 동안은 닫지 않는다
      expect(
        find.byType(AccountPasswordPage, skipOffstage: false),
        findsOneWidget,
      );
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.byType(FindPasswordPage), findsNothing);
      expect(find.byType(AccountPasswordPage), findsNothing);
      expect(find.byType(LoginForm), findsOneWidget);
      expect(find.text(LoginSession.endedText), findsOneWidget);
    });

    // 새 비밀번호를 정한 답 (서버의 AppLoggedIn에 notice)
    Map<String, dynamic> resetJson(String token, String nickname) {
      return {
        'token': token,
        'nickname': nickname,
        'notice': '새 비밀번호를 정했어요. 다른 기기의 로그인은 모두 끊었어요.',
      };
    }

    testWidgets(
      '로그인한 채 다른 계정의 비밀번호를 정하면 마이페이지의 탭을 새로 만든다 (앞 회원의 계정 탭이 남지 않게)',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          accountKey,
          accountJson('회원시험', next: '12월 17일 9:00'),
        );
        await showAccountTab(tester, api);
        expect(shownText('12월 17일 9:00부터 다시 바꿀 수 있어요.'), findsOneWidget);
        final posts = server.received
            .where((key) => key == 'GET /api/me/posts?page=1')
            .length;

        // 다른 회원(닉네임이 다름)의 새 로그인을 받았다 (계정 탭에서 연 비밀번호 찾기의 끝)
        server.answerJson(
          'POST /api/find/password/new',
          resetJson(tokenB, '다른회원'),
        );
        server.answerJson(accountKey, accountJson('다른회원'));
        await api.resetPassword(
          ticket: 'c' * 43,
          password: 'new-pass-5678',
          passwordAgain: 'new-pass-5678',
        );
        await tester.pumpAndSettle();
        expect(api.session.token, tokenB);
        // 탭을 새로 만들어 내 글 탭부터 다시 받는다. 앞 회원의 계정 탭 안내는 남지 않는다
        expect(
          server.received
              .where((key) => key == 'GET /api/me/posts?page=1')
              .length,
          posts + 1,
        );
        await tester.tap(tabLabel('계정'));
        await tester.pumpAndSettle();
        expect(shownText('12월 17일 9:00부터 다시 바꿀 수 있어요.'), findsNothing);
        expect(textOf(tester, '닉네임'), '다른회원');
      },
    );

    testWidgets('자기 계정의 비밀번호를 찾아 정하면 탭은 그대로 두어 계정 탭에 남는다', (tester) async {
      final (:server, :api) = loggedIn();
      await showAccountTab(tester, api);
      final accounts = server.received.where((key) => key == accountKey).length;

      server.answerJson(
        'POST /api/find/password/new',
        resetJson(tokenB, '회원시험'),
      );
      await api.resetPassword(
        ticket: 'c' * 43,
        password: 'new-pass-5678',
        passwordAgain: 'new-pass-5678',
      );
      await tester.pumpAndSettle();
      expect(api.session.token, tokenB);
      expect(find.byType(MyAccountTab), findsOneWidget);
      expect(
        server.received.where((key) => key == accountKey).length,
        accounts,
      );
    });
  });
}

// 계정 탭의 답 (서버의 AppAccount)
Map<String, dynamic> accountJson(
  String nickname, {
  String? next,
  String? notice,
}) {
  return {'nickname': nickname, 'nextNickname': next, 'notice': notice};
}

// 칸 하나의 400 답 (서버의 FieldErrorResponse)
Map<String, dynamic> fieldErrorJson(String field, String message) {
  return {
    'code': 'INVALID_REQUEST',
    'message': '입력값을 확인해 주세요.',
    'traceId': 't',
    'fieldErrors': [
      {'field': field, 'message': message},
    ],
  };
}

// 마이페이지 위 탭 막대의 탭
Finder tabLabel(String text) {
  return find.descendant(of: find.byType(TabBar), matching: find.text(text));
}

// 보이는 글자로 찾는다 (낱말 지키기 keepWords의 보이지 않는 글자 U+2060을 빼고 견준다)
String plain(String? text) {
  return (text ?? '').replaceAll('\u2060', '');
}

Finder shownText(String text) {
  return find.byWidgetPredicate(
    (widget) => widget is Text && plain(widget.data) == text,
  );
}

Finder shownRich(String text) {
  return find.byWidgetPredicate(
    (widget) => widget is RichText && plain(widget.text.toPlainText()) == text,
  );
}
