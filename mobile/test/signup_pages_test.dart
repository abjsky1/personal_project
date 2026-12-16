import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/my_page.dart';
import 'package:jjikmuk/signup_pages.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

// 앱 안의 회원가입과 아이디, 비밀번호 찾기 (JM-155). 가짜 서버로 화면과 API를 본다
// 서버의 답 모양은 서버의 AppSignupApiTest가 보는 것과 같다 (ticket, email, loginId, token, nickname, notice)
void main() {
  // 서버가 주는 표와 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final ticketA = 'c' * 64;
  final ticketB = 'd' * 64;
  final tokenA = 'a' * 64;
  final tokenB = 'b' * 64;
  const signupKey = 'POST /api/signup';
  const signupCodeKey = 'POST /api/signup/code';
  const signupResendKey = 'POST /api/signup/code/resend';
  const findIdKey = 'POST /api/find/id';
  const findKey = 'POST /api/find/password';
  const findCodeKey = 'POST /api/find/password/code';
  const findResendKey = 'POST /api/find/password/code/resend';
  const newPasswordKey = 'POST /api/find/password/new';
  const logoutKey = 'POST /api/logout';
  const noAnswer = '답을 받지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.';
  const resetNotice = '새 비밀번호를 정했어요. 다른 기기의 로그인은 모두 끊었어요.';

  // 보이는 글자로 찾는다 (낱말 지키기 keepWords의 보이지 않는 글자 U+2060을 빼고 견준다). 굵은 값이 든 줄(Text.rich)도 찾는다
  Finder shown(String text) {
    final joiner = String.fromCharCode(0x2060);
    return find.byWidgetPredicate((widget) {
      if (widget is! Text) {
        return false;
      }
      final data = widget.data ?? widget.textSpan?.toPlainText() ?? '';
      return data.replaceAll(joiner, '') == text;
    });
  }

  // 그 이름의 입력 칸
  Finder field(String label) {
    return find.descendant(
      of: find.byWidgetPredicate(
        (widget) => widget is CommentInputField && widget.label == label,
      ),
      matching: find.byType(TextField),
    );
  }

  Finder button(String text) {
    return find.widgetWithText(GreenButton, text);
  }

  Finder link(String text) {
    return find.widgetWithText(TextButton, text);
  }

  // 로그인하지 않은 마이페이지 (화면을 길게 두어 칸이 모두 보이게 한다)
  Future<({FakeServer server, ApiClient api})> showLogin(
    WidgetTester tester, {
    LoginUser? user,
  }) async {
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson('GET /api/me/posts?page=1', feedPageJson([]));
    server.answerJson('GET /api/me/days', myDayJson());
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(storage: MemoryLoginStorage(), user: user),
    );
    await tester.pumpWidget(MaterialApp(home: MyPage(api: api)));
    await tester.pumpAndSettle();
    return (server: server, api: api);
  }

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  // 가입 칸을 채운다 (아이디와 이메일에 앞뒤 빈칸을 넣어 앱이 떼는지 본다)
  Future<void> fillSignup(WidgetTester tester) async {
    await tester.enterText(field('아이디'), ' jmapp01 ');
    await tester.enterText(field('이메일'), ' JmApp01@Example.com ');
    await tester.enterText(field('비밀번호'), ' jjikmuk-1234 ');
    await tester.enterText(field('닉네임'), '앱가입');
    await tap(tester, find.byType(CheckboxListTile));
  }

  // 가입 코드 화면까지 간다
  Future<({FakeServer server, ApiClient api})> toSignupCode(
    WidgetTester tester,
  ) async {
    final shown = await showLogin(tester);
    shown.server.answerJson(signupKey, {
      'ticket': ticketA,
      'email': 'jmapp01@example.com',
    });
    await tap(tester, link('회원가입'));
    await fillSignup(tester);
    await tap(tester, button('코드 받기'));
    expect(find.byType(SignupCodePage), findsOneWidget);
    return shown;
  }

  // 비밀번호 찾기의 새 비밀번호 화면까지 간다
  Future<({FakeServer server, ApiClient api})> toNewPassword(
    WidgetTester tester,
  ) async {
    final shown = await showLogin(tester);
    shown.server.answerJson(findKey, {
      'ticket': ticketA,
      'email': 'jmapp01@example.com',
    });
    shown.server.answerJson(findCodeKey, {
      'ticket': ticketB,
      'loginId': 'jmapp01',
    });
    await tap(tester, link('비밀번호 찾기'));
    await tester.enterText(field('아이디'), 'jmapp01');
    await tester.enterText(field('가입한 이메일'), 'jmapp01@example.com');
    await tap(tester, button('코드 받기'));
    await tester.enterText(field('코드'), '123456');
    await tap(tester, button('확인'));
    expect(find.byType(NewPasswordPage), findsOneWidget);
    return shown;
  }

  group('API', () {
    test(
      '가입 시작: 아이디와 이메일의 앞뒤 빈칸만 떼고 로그인 값 없이 보낸다. 표는 개발 로그에 보이지 않는다',
      () async {
        final server = FakeServer();
        server.answerJson(signupKey, {
          'ticket': ticketA,
          'email': 'jmapp01@example.com',
        });
        final api = ApiClient(
          baseUrl: 'https://test',
          client: server.client(),
          session: LoginSession(
            storage: MemoryLoginStorage(),
            user: LoginUser(token: tokenA, nickname: '회원시험'),
          ),
        );

        final sent = await api.startSignup(
          loginId: ' jmapp01 ',
          email: ' JmApp01@Example.com ',
          password: ' jjikmuk-1234 ',
          nickname: ' 앱가입 ',
          over14: true,
        );

        expect(lastJsonBody(server, signupKey), {
          'loginId': 'jmapp01',
          'email': 'JmApp01@Example.com',
          'password': ' jjikmuk-1234 ',
          'nickname': ' 앱가입 ',
          'over14': true,
        });
        final request = server.requests.last;
        expect(request.headers['Authorization'], isNull);
        expect(request.headers['Content-Type'], startsWith('application/json'));
        expect(sent.ticket, ticketA);
        expect(sent.email, 'jmapp01@example.com');
        expect(sent.toString(), isNot(contains(ticketA)));
        expect(
          CodeChecked(ticket: ticketB, loginId: 'jmapp01').toString(),
          isNot(contains(ticketB)),
        );
      },
    );

    test('가입 코드: 맞으면 받은 로그인 값과 닉네임을 로그인 상태와 보관함에 둔다', () async {
      final server = FakeServer();
      server.answerJson(signupCodeKey, {'token': tokenA, 'nickname': '앱가입'});
      final storage = MemoryLoginStorage();
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(storage: storage),
      );

      await api.confirmSignup(ticketA, ' 123456 ');

      expect(lastJsonBody(server, signupCodeKey), {
        'ticket': ticketA,
        'code': '123456',
      });
      expect(api.session.token, tokenA);
      expect(api.session.user!.nickname, '앱가입');
      expect((await storage.read())!.token, tokenA);
      // 앞의 로그인이 없었으니 로그아웃은 보내지 않는다
      expect(server.received, isNot(contains(logoutKey)));
    });

    test('새 비밀번호: 받은 로그인으로 바꾸고, 앞의 다른 로그인은 서버에서 끝낸다', () async {
      final server = FakeServer();
      server.answerJson(newPasswordKey, {
        'token': tokenB,
        'nickname': '회원시험',
        'notice': resetNotice,
      });
      server.answers[logoutKey] = http.Response('', 204);
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          storage: MemoryLoginStorage(),
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );

      final notice = await api.resetPassword(
        ticket: ticketB,
        password: 'new-pass-5678',
        passwordAgain: 'new-pass-5678',
      );
      await Future<void>.delayed(Duration.zero);

      expect(notice, resetNotice);
      expect(lastJsonBody(server, newPasswordKey), {
        'ticket': ticketB,
        'password': 'new-pass-5678',
        'passwordAgain': 'new-pass-5678',
      });
      // 새 비밀번호는 로그인 값 없이 보낸다 (표가 누구인지 가린다)
      expect(
        server
            .requests[server.received.indexOf(newPasswordKey)]
            .headers['Authorization'],
        isNull,
      );
      expect(api.session.token, tokenB);
      final logout = server.requests[server.received.indexOf(logoutKey)];
      expect(logout.headers['Authorization'], 'Bearer $tokenA');
    });

    test('실패: 서버의 오류 이름과 문구를 그대로 던진다 (가입 없음 410)', () async {
      final server = FakeServer();
      server.answers[signupResendKey] = errorResponse(
        410,
        'SIGNUP_GONE',
        '진행 중인 가입이 없어요. 처음부터 다시 해 주세요.',
      );
      final api = ApiClient(baseUrl: 'https://test', client: server.client());

      await expectLater(
        api.resendSignupCode(ticketA),
        throwsA(
          isA<ApiException>()
              .having((error) => error.statusCode, 'statusCode', 410)
              .having((error) => error.code, 'code', 'SIGNUP_GONE'),
        ),
      );
    });

    test('실패 문구: 기능이 꺼짐(404), 서버의 문구, 문구 없는 실패, 답을 받지 못함', () {
      expect(
        memberFailureText(ApiException(404, 'NOT_FOUND'), MemberWork.signup),
        '지금은 가입할 수 없어요. 잠시 뒤에 다시 시도해 주세요.',
      );
      expect(
        memberFailureText(
          ApiException(400, 'INVALID_REQUEST', message: '서버의 문구'),
          MemberWork.findId,
        ),
        '서버의 문구',
      );
      expect(
        memberFailureText(ApiException(500, null), MemberWork.findPassword),
        '비밀번호를 찾지 못했어요. 잠시 뒤에 다시 시도해 주세요.',
      );
      expect(memberFailureText(Exception('끊김'), MemberWork.signup), noAnswer);
    });
  });

  group('회원가입', () {
    testWidgets('웹과 같은 칸과 안내. 칸이 틀리면 서버의 문구를 그 칸 아래에, 받아들여지면 코드 화면', (
      tester,
    ) async {
      final (:server, :api) = await showLogin(tester);
      await tap(tester, link('회원가입'));

      for (final text in [
        '사진 올리기와 댓글은 가입하지 않아도 할 수 있어요.',
        '로그인할 때만 써요. 영문 소문자와 숫자 4~20자이고, 다른 사람에게 보이지 않아요.',
        '6자리 코드를 보내요. 아이디나 비밀번호를 찾을 때도 써요.',
        '8자 이상',
        '다른 사람에게 보이는 이름이에요.',
        '만 14세 이상이에요',
        '이미 가입했나요?',
        '이용약관',
        '개인정보처리방침',
      ]) {
        expect(shown(text), findsOneWidget, reason: text);
      }
      // 이메일 칸은 이메일 자판, 아이디 칸은 영문 자판, 비밀번호 칸은 가린다
      expect(
        tester.widget<TextField>(field('이메일')).keyboardType,
        TextInputType.emailAddress,
      );
      expect(tester.widget<TextField>(field('이메일')).enableSuggestions, isFalse);
      expect(
        tester.widget<TextField>(field('아이디')).keyboardType,
        TextInputType.visiblePassword,
      );
      expect(tester.widget<TextField>(field('비밀번호')).obscureText, isTrue);

      // 1. 칸이 틀림: 칸마다 서버의 문구
      server.answers[signupKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '입력값을 확인해 주세요.',
        fieldErrors: [
          {'field': 'loginId', 'message': '이미 쓰고 있는 아이디예요.'},
          {'field': 'over14', 'message': '만 14세 이상만 가입할 수 있어요.'},
        ],
      );
      await tester.enterText(field('아이디'), 'jmapp01');
      await tap(tester, button('코드 받기'));
      expect(shown('이미 쓰고 있는 아이디예요.'), findsOneWidget);
      expect(shown('만 14세 이상만 가입할 수 있어요.'), findsOneWidget);
      expect(
        tester.getTopLeft(shown('이미 쓰고 있는 아이디예요.')).dy,
        lessThan(tester.getTopLeft(field('이메일')).dy),
      );
      expect(find.byType(SignupCodePage), findsNothing);

      // 2. 받아들여짐: 쓴 그대로(아이디와 이메일은 앞뒤 빈칸만 뗌) 보내고 코드 화면에 보낸 이메일
      server.answerJson(signupKey, {
        'ticket': ticketA,
        'email': 'jmapp01@example.com',
      });
      await fillSignup(tester);
      await tap(tester, button('코드 받기'));
      expect(lastJsonBody(server, signupKey), {
        'loginId': 'jmapp01',
        'email': 'JmApp01@Example.com',
        'password': ' jjikmuk-1234 ',
        'nickname': '앱가입',
        'over14': true,
      });
      expect(find.byType(SignupCodePage), findsOneWidget);
      expect(shown('jmapp01@example.com로 6자리 코드를 보냈어요.'), findsOneWidget);
      expect(
        shown('10분 안에 넣어 주세요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 피드백으로 알려 주세요.'),
        findsOneWidget,
      );
      // 코드 칸은 숫자 자판에 휴대폰의 코드 채우기
      final codeField = tester.widget<TextField>(field('코드'));
      expect(codeField.keyboardType, TextInputType.number);
      expect(codeField.autofillHints, [AutofillHints.oneTimeCode]);
    });

    testWidgets('보내는 동안은 단추가 "보내는 중…"이고 뒤로 가지 않는다', (tester) async {
      final (:server, :api) = await showLogin(tester);
      await tap(tester, link('회원가입'));
      await fillSignup(tester);
      final answer = Completer<http.Response>();
      server.held[signupKey] = answer.future;

      await tester.tap(button('코드 받기'));
      await tester.pump();
      expect(button('보내는 중…'), findsOneWidget);
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.byType(SignupPage), findsOneWidget);

      answer.complete(
        jsonResponse({'ticket': ticketA, 'email': 'jmapp01@example.com'}),
      );
      await tester.pumpAndSettle();
      expect(find.byType(SignupCodePage), findsOneWidget);
    });

    testWidgets('코드: 틀리면 칸 아래에, 다시 받으면 알림과 빈 칸, 맞으면 로그인한 마이페이지와 "가입을 마쳤어요."', (
      tester,
    ) async {
      final (:server, :api) = await toSignupCode(tester);

      // 1. 틀림
      server.answers[signupCodeKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '입력값을 확인해 주세요.',
        fieldErrors: [
          {'field': 'code', 'message': '코드가 달라요. 앞으로 4번 더 넣을 수 있어요.'},
        ],
      );
      await tester.enterText(field('코드'), '000000');
      await tap(tester, button('확인'));
      expect(shown('코드가 달라요. 앞으로 4번 더 넣을 수 있어요.'), findsOneWidget);
      expect(lastJsonBody(server, signupCodeKey), {
        'ticket': ticketA,
        'code': '000000',
      });

      // 2. 다시 받기: 서버의 알림, 칸 아래의 문구는 지우고 코드 칸은 비운다
      server.answerJson(signupResendKey, {
        'notice': '코드를 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.',
      });
      await tap(tester, link('코드 다시 받기'));
      expect(lastJsonBody(server, signupResendKey), {'ticket': ticketA});
      expect(shown('코드를 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.'), findsOneWidget);
      expect(shown('코드가 달라요. 앞으로 4번 더 넣을 수 있어요.'), findsNothing);
      expect(tester.widget<TextField>(field('코드')).controller!.text, isEmpty);

      // 3. 맞음
      server.answerJson(signupCodeKey, {'token': tokenA, 'nickname': '앱가입'});
      await tester.enterText(field('코드'), '123456');
      await tap(tester, button('확인'));
      expect(find.byType(SignupCodePage), findsNothing);
      expect(find.byType(SignupPage), findsNothing);
      expect(api.session.token, tokenA);
      expect(find.text('가입을 마쳤어요.'), findsOneWidget);
      expect(find.text('계정'), findsOneWidget);
    });

    testWidgets('가입이 없다는 답(410)이면 가입 칸으로 돌아가 그 문구를 보인다', (tester) async {
      final (:server, :api) = await toSignupCode(tester);
      server.answers[signupCodeKey] = errorResponse(
        410,
        'SIGNUP_GONE',
        '그사이 다른 사람이 같은 아이디나 닉네임으로 가입했어요. 다시 해 주세요.',
      );
      await tester.enterText(field('코드'), '123456');
      await tap(tester, button('확인'));

      expect(find.byType(SignupCodePage), findsNothing);
      expect(find.byType(SignupPage), findsOneWidget);
      expect(
        shown('그사이 다른 사람이 같은 아이디나 닉네임으로 가입했어요. 다시 해 주세요.'),
        findsOneWidget,
      );
      expect(api.session.loggedIn, isFalse);
    });

    testWidgets('답을 받지 못한 코드 뒤에 가입이 없다는 답이면, 가입이 끝났을 수 있다고 로그인 칸 위에 알린다', (
      tester,
    ) async {
      final (:server, :api) = await toSignupCode(tester);
      await tester.enterText(field('코드'), '123456');
      server.cutAfterBytes = 0;
      await tap(tester, button('확인'));
      expect(shown(noAnswer), findsOneWidget);
      expect(find.byType(SignupCodePage), findsOneWidget);

      server.answers[signupCodeKey] = errorResponse(
        410,
        'SIGNUP_GONE',
        '진행 중인 가입이 없어요. 처음부터 다시 해 주세요.',
      );
      await tap(tester, button('확인'));

      expect(find.byType(SignupPage), findsNothing);
      expect(
        find.text('앞서 보낸 코드로 가입이 이미 끝났을 수 있어요. 아이디와 비밀번호로 로그인해 보세요.'),
        findsOneWidget,
      );
      expect(button('로그인'), findsOneWidget);
    });
  });

  group('아이디 찾기', () {
    testWidgets('앞뒤 빈칸을 떼고 보내고, 보낸 이메일을 보인다. 다른 이메일로 찾기는 빈 칸으로, 로그인은 로그인 칸으로', (
      tester,
    ) async {
      final (:server, :api) = await showLogin(tester);
      await tap(tester, link('아이디 찾기'));
      expect(shown('이 이메일로 아이디를 보내요.'), findsOneWidget);
      expect(
        tester.widget<TextField>(field('가입한 이메일')).keyboardType,
        TextInputType.emailAddress,
      );

      // 1. 칸이 틀림
      server.answers[findIdKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '입력값을 확인해 주세요.',
        fieldErrors: [
          {'field': 'email', 'message': '이메일을 입력해 주세요.'},
        ],
      );
      await tap(tester, button('아이디 받기'));
      expect(shown('이메일을 입력해 주세요.'), findsOneWidget);

      // 2. 보냄
      server.answerJson(findIdKey, {'email': 'JmApp01@Example.com'});
      await tester.enterText(field('가입한 이메일'), ' JmApp01@Example.com ');
      await tap(tester, button('아이디 받기'));
      expect(lastJsonBody(server, findIdKey), {'email': 'JmApp01@Example.com'});
      expect(shown('JmApp01@Example.com로 메일을 보냈어요.'), findsOneWidget);
      expect(field('가입한 이메일'), findsNothing);

      // 3. 다른 이메일로 찾기
      await tap(tester, link('다른 이메일로 찾기'));
      expect(
        tester.widget<TextField>(field('가입한 이메일')).controller!.text,
        isEmpty,
      );

      // 4. 비밀번호 찾기로 바꾼다 (이 화면 대신)
      await tap(tester, link('비밀번호 찾기'));
      expect(find.byType(FindPasswordPage), findsOneWidget);
      expect(find.byType(FindIdPage), findsNothing);
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(button('로그인'), findsOneWidget);
    });
  });

  group('비밀번호 찾기', () {
    testWidgets(
      '아이디와 이메일, 코드, 새 비밀번호. 틀린 새 비밀번호는 칸을 비우고, 정하면 로그인한 마이페이지와 서버의 알림',
      (tester) async {
        final (:server, :api) = await toNewPassword(tester);
        expect(lastJsonBody(server, findKey), {
          'loginId': 'jmapp01',
          'email': 'jmapp01@example.com',
        });
        expect(lastJsonBody(server, findCodeKey), {
          'ticket': ticketA,
          'code': '123456',
        });
        expect(shown('아이디 jmapp01의 새 비밀번호를 정해요.'), findsOneWidget);
        expect(shown('코드를 확인했어요. 10분 안에 새 비밀번호를 정해 주세요.'), findsOneWidget);
        expect(shown('바꾸면 이 계정으로 로그인해 둔 다른 기기는 모두 로그아웃돼요.'), findsOneWidget);

        // 1. 두 칸이 다름
        server.answers[newPasswordKey] = errorResponse(
          400,
          'INVALID_REQUEST',
          '입력값을 확인해 주세요.',
          fieldErrors: [
            {'field': 'passwordSame', 'message': '새 비밀번호가 서로 달라요.'},
          ],
        );
        await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
        await tester.enterText(field('새 비밀번호 확인'), 'new-pass-0000');
        await tap(tester, button('비밀번호 바꾸기'));
        expect(shown('새 비밀번호가 서로 달라요.'), findsOneWidget);
        expect(
          tester.widget<TextField>(field('새 비밀번호')).controller!.text,
          isEmpty,
        );
        expect(
          tester.widget<TextField>(field('새 비밀번호 확인')).controller!.text,
          isEmpty,
        );

        // 2. 정함: 코드를 맞혀 받은 새 표로 보낸다
        server.answerJson(newPasswordKey, {
          'token': tokenB,
          'nickname': '회원시험',
          'notice': resetNotice,
        });
        await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
        await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
        await tap(tester, button('비밀번호 바꾸기'));
        expect(lastJsonBody(server, newPasswordKey), {
          'ticket': ticketB,
          'password': 'new-pass-5678',
          'passwordAgain': 'new-pass-5678',
        });
        expect(find.byType(NewPasswordPage), findsNothing);
        expect(find.byType(FindPasswordPage), findsNothing);
        expect(api.session.token, tokenB);
        expect(find.text(resetNotice), findsOneWidget);
      },
    );

    testWidgets(
      '코드 화면: 다시 받으면 알림. 맞힌 뒤 새 비밀번호 화면에서 돌아오면 다시 받기는 없고, 다시 맞히면 새 표로 보낸다',
      (tester) async {
        final (:server, :api) = await showLogin(tester);
        server.answerJson(findKey, {
          'ticket': ticketA,
          'email': 'jmapp01@example.com',
        });
        await tap(tester, link('비밀번호 찾기'));
        await tester.enterText(field('아이디'), 'jmapp01');
        await tester.enterText(field('가입한 이메일'), 'jmapp01@example.com');
        await tap(tester, button('코드 받기'));
        expect(find.byType(FindPasswordCodePage), findsOneWidget);
        expect(shown('jmapp01@example.com로 메일을 보냈어요.'), findsOneWidget);

        // 맞히기 전에는 다시 받는다
        server.answerJson(findResendKey, {
          'notice': '메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.',
        });
        await tap(tester, link('코드 다시 받기'));
        expect(lastJsonBody(server, findResendKey), {'ticket': ticketA});
        expect(shown('메일을 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요.'), findsOneWidget);

        // 맞히면 새 표. 서버는 맞힌 찾기의 다시 받기를 받지 않는다(410, 실제 서버와 같게 둔다)
        server.answerJson(findCodeKey, {
          'ticket': ticketB,
          'loginId': 'jmapp01',
        });
        server.answers[findResendKey] = errorResponse(
          410,
          'FIND_GONE',
          '진행 중인 비밀번호 찾기가 없어요. 처음부터 다시 해 주세요.',
        );
        await tester.enterText(field('코드'), '123456');
        await tap(tester, button('확인'));
        expect(lastJsonBody(server, findCodeKey), {
          'ticket': ticketA,
          'code': '123456',
        });
        expect(find.byType(NewPasswordPage), findsOneWidget);

        // 새 비밀번호 화면에서 돌아오면 다시 받기는 보이지 않는다 (JM-155 리뷰: 전에는 눌러서 첫 칸으로 튕겼다)
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.byType(FindPasswordCodePage), findsOneWidget);
        expect(link('코드 다시 받기'), findsNothing);
        expect(server.received.where((key) => key == findResendKey).length, 1);

        // [확인]을 다시 누르면 새 표로 보내 새 비밀번호 화면이 다시 열린다
        await tap(tester, button('확인'));
        expect(lastJsonBody(server, findCodeKey), {
          'ticket': ticketB,
          'code': '123456',
        });
        expect(find.byType(NewPasswordPage), findsOneWidget);
      },
    );

    testWidgets('새 비밀번호에서 찾기가 없다는 답(410)이면 처음 칸으로 돌아가 그 문구를 보인다', (
      tester,
    ) async {
      final (:server, :api) = await toNewPassword(tester);
      server.answers[newPasswordKey] = errorResponse(
        410,
        'FIND_GONE',
        '코드를 확인한 지 10분이 지났어요. 처음부터 다시 해 주세요.',
      );
      await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
      await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
      await tap(tester, button('비밀번호 바꾸기'));

      expect(find.byType(NewPasswordPage), findsNothing);
      expect(find.byType(FindPasswordCodePage), findsNothing);
      expect(find.byType(FindPasswordPage), findsOneWidget);
      expect(shown('코드를 확인한 지 10분이 지났어요. 처음부터 다시 해 주세요.'), findsOneWidget);
    });

    testWidgets('이미 바뀌었다는 답(409)이면 로그인 칸으로 돌아가 새 비밀번호로 로그인해 보라고 한다', (
      tester,
    ) async {
      final (:server, :api) = await toNewPassword(tester);
      server.answers[newPasswordKey] = errorResponse(
        409,
        'PASSWORD_ALREADY_RESET',
        '비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.',
      );
      await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
      await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
      await tap(tester, button('비밀번호 바꾸기'));

      expect(find.byType(FindPasswordPage), findsNothing);
      expect(
        find.text('비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.'),
        findsOneWidget,
      );
      expect(button('로그인'), findsOneWidget);
    });

    // 로그인한 채(계정 탭의 "모르겠어요") 연 찾기의 새 비밀번호 화면까지 간다
    Future<({FakeServer server, ApiClient api})> toNewPasswordLoggedIn(
      WidgetTester tester,
    ) async {
      final shown = await showLogin(
        tester,
        user: LoginUser(token: tokenA, nickname: '회원시험'),
      );
      shown.server.answerJson(findKey, {
        'ticket': ticketA,
        'email': 'jmapp01@example.com',
      });
      shown.server.answerJson(findCodeKey, {
        'ticket': ticketB,
        'loginId': 'jmapp01',
      });
      Navigator.of(tester.element(find.byType(MyPage))).push(
        MaterialPageRoute<void>(
          builder: (context) => FindPasswordPage(api: shown.api),
        ),
      );
      await tester.pumpAndSettle();
      await tester.enterText(field('아이디'), 'jmapp01');
      await tester.enterText(field('가입한 이메일'), 'jmapp01@example.com');
      await tap(tester, button('코드 받기'));
      await tester.enterText(field('코드'), '123456');
      await tap(tester, button('확인'));
      expect(find.byType(NewPasswordPage), findsOneWidget);
      await tester.enterText(field('새 비밀번호'), 'new-pass-5678');
      await tester.enterText(field('새 비밀번호 확인'), 'new-pass-5678');
      shown.server.answers[newPasswordKey] = errorResponse(
        409,
        'PASSWORD_ALREADY_RESET',
        '비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.',
      );
      return shown;
    }

    testWidgets(
      '로그인한 채 409면 먼저 서버에 묻고, 이 휴대폰의 로그인이 끝났으면 로그인 칸 위에 알린다 (JM-155 리뷰)',
      (tester) async {
        final (:server, :api) = await toNewPasswordLoggedIn(tester);
        // 자기 계정의 비밀번호가 이미 바뀌어(앞의 답을 받지 못함) 서버가 이 로그인도 끊었다
        server.answers['GET /api/me'] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
        );
        await tap(tester, button('비밀번호 바꾸기'));

        expect(server.received.where((key) => key == 'GET /api/me').length, 1);
        expect(api.session.loggedIn, isFalse);
        expect(find.byType(FindPasswordPage), findsNothing);
        expect(
          find.text('비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.'),
          findsOneWidget,
        );
        expect(button('로그인'), findsOneWidget);
      },
    );

    testWidgets('로그인한 채 409이고 로그인이 살아 있으면(다른 계정의 찾기) 마이페이지 아래에 잠깐 알린다', (
      tester,
    ) async {
      final (:server, :api) = await toNewPasswordLoggedIn(tester);
      server.answerJson('GET /api/me', {'nickname': '회원시험'});
      await tap(tester, button('비밀번호 바꾸기'));

      expect(server.received.where((key) => key == 'GET /api/me').length, 1);
      expect(api.session.token, tokenA);
      expect(find.byType(FindPasswordPage), findsNothing);
      expect(find.byType(SnackBar), findsOneWidget);
      expect(
        find.text('비밀번호가 이미 바뀌었을 수 있어요. 새 비밀번호로 로그인해 보세요.'),
        findsOneWidget,
      );
      expect(button('로그인'), findsNothing);
    });

    testWidgets('아이디 찾기로 바꾼다 (이 화면 대신)', (tester) async {
      await showLogin(tester);
      await tap(tester, link('비밀번호 찾기'));
      expect(
        shown('아이디와 가입한 이메일을 넣으면 그 이메일로 6자리 코드를 보내요. 코드를 넣고 새 비밀번호를 정해요.'),
        findsOneWidget,
      );
      await tap(tester, link('아이디 찾기'));
      expect(find.byType(FindIdPage), findsOneWidget);
      expect(find.byType(FindPasswordPage), findsNothing);
    });
  });
}
