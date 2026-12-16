import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/meal_fields.dart';
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/my_page.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:jjikmuk/post_edit_forms.dart';
import 'package:jjikmuk/signup_pages.dart';
import 'package:jjikmuk/upload_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 가짜 서버로 앱의 로그인을 본다 (JM-136): 로그인 상태, 마이페이지, 회원으로 올리기, 내 글 고치기
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final tokenA = 'a' * 64;
  final tokenB = 'b' * 64;
  const loginKey = 'POST /api/login';
  const logoutKey = 'POST /api/logout';
  const meKey = 'GET /api/me';

  // 그 열쇠로 마지막에 받은 요청의 Authorization 머리글 (없으면 null)
  String? authOf(FakeServer server, String key) {
    final index = server.received.lastIndexOf(key);
    return server.requests[index].headers['Authorization'];
  }

  // 위젯이 없는 테스트에서, 보낸 요청이 가짜 서버에 닿고 받은 답을 앱이 처리할 때까지 기다린다
  Future<void> settle() async {
    for (var i = 0; i < 20; i++) {
      await Future<void>.delayed(Duration.zero);
    }
  }

  group('로그인 상태와 API', () {
    test(
      '로그인: 아이디와 비밀번호를 JSON으로 보내고, 받은 로그인 값과 닉네임을 로그인 상태와 보관함에 남긴다',
      () async {
        final server = FakeServer();
        server.answerJson(loginKey, {'token': tokenA, 'nickname': '회원시험'});
        final storage = MemoryLoginStorage();
        final session = LoginSession(storage: storage);
        var changed = 0;
        session.addListener(() => changed++);
        final api = ApiClient(
          baseUrl: 'https://test',
          client: server.client(),
          session: session,
        );

        await api.login('jmapp', 'jjikmuk-1234');

        expect(lastJsonBody(server, loginKey), {
          'loginId': 'jmapp',
          'password': 'jjikmuk-1234',
        });
        // 로그인은 로그인 값을 싣지 않는다
        expect(authOf(server, loginKey), isNull);
        expect(session.loggedIn, isTrue);
        expect(session.token, tokenA);
        expect(session.user!.nickname, '회원시험');
        expect(changed, 1);
        expect((await storage.read())!.token, tokenA);
        // 개발 로그에 찍혀도 로그인 값은 보이지 않는다
        expect(session.user.toString(), isNot(contains(tokenA)));
      },
    );

    test('로그인 실패: 서버의 오류(문구 그대로)를 던지고 로그인 상태는 그대로다', () async {
      final server = FakeServer();
      server.answers[loginKey] = errorResponse(
        401,
        'LOGIN_FAILED',
        '아이디나 비밀번호가 맞지 않아요. 3번 더 틀리면 로그인이 막혀요.',
      );
      final api = ApiClient(baseUrl: 'https://test', client: server.client());

      await expectLater(
        api.login('jmapp', 'wrong'),
        throwsA(
          isA<ApiException>()
              .having((error) => error.code, 'code', 'LOGIN_FAILED')
              .having(
                (error) => error.message,
                'message',
                '아이디나 비밀번호가 맞지 않아요. 3번 더 틀리면 로그인이 막혀요.',
              ),
        ),
      );
      expect(api.session.loggedIn, isFalse);
    });

    test('로그아웃: 로그인 값을 실어 서버에 알리고, 알리지 못해도 휴대폰의 로그인을 지운다', () async {
      final server = FakeServer();
      server.answers[logoutKey] = http.Response('', 204);
      final storage = MemoryLoginStorage(
        LoginUser(token: tokenA, nickname: '회원시험'),
      );
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          storage: storage,
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );

      await api.logout();
      expect(server.received, [logoutKey]);
      expect(authOf(server, logoutKey), 'Bearer $tokenA');
      expect(api.session.loggedIn, isFalse);
      expect(await storage.read(), isNull);

      // 인터넷이 꺼져 알리지 못해도 이 휴대폰에서는 로그아웃한다 (보관함도 비운다)
      await api.session.save(LoginUser(token: tokenB, nickname: '회원시험'));
      expect((await storage.read())!.token, tokenB);
      server.cutAfterBytes = 0;
      await api.logout();
      expect(api.session.loggedIn, isFalse);
      expect(await storage.read(), isNull);
      // 로그인하지 않았으면 서버에 알리지 않는다
      await api.logout();
      expect(server.received, [logoutKey]);
    });

    test(
      '앱을 켤 때 묻기: 닉네임이 바뀌었으면 맞추고, 묻지 못하면 그대로 두고, 끝났으면(401) 지우고 마이페이지 안내를 남긴다',
      () async {
        final server = FakeServer();
        final api = ApiClient(
          baseUrl: 'https://test',
          client: server.client(),
          session: LoginSession(
            user: LoginUser(token: tokenA, nickname: '회원시험'),
          ),
        );

        // 1. 웹에서 닉네임을 바꿨다
        server.answerJson(meKey, {'nickname': '바뀐회원'});
        await api.checkLogin();
        expect(authOf(server, meKey), 'Bearer $tokenA');
        expect(api.session.user!.nickname, '바뀐회원');

        // 2. 묻지 못했다 (인터넷이 꺼짐): 그대로
        server.cutAfterBytes = 0;
        await api.checkLogin();
        expect(api.session.loggedIn, isTrue);

        // 3. 웹에서 다른 기기 모두 로그아웃을 했다
        server.answers[meKey] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
        );
        await api.checkLogin();
        expect(api.session.loggedIn, isFalse);
        expect(api.session.notice, '로그인이 끝났어요. 다시 로그인해 주세요.');

        // 4. 로그인하지 않았으면 묻지 않는다
        final asked = server.received.length;
        await api.checkLogin();
        expect(server.received.length, asked);
      },
    );

    test('로그인이 끝났다는 답이 늦게 와도, 그사이 다시 로그인한 새 로그인은 지우지 않는다', () async {
      final session = LoginSession(
        user: LoginUser(token: tokenA, nickname: '회원시험'),
      );
      await session.save(LoginUser(token: tokenB, nickname: '회원시험'));
      await session.expire(tokenA);
      expect(session.token, tokenB);
      expect(session.notice, isNull);
      await session.expire(tokenB);
      expect(session.loggedIn, isFalse);
    });

    test('로그아웃은 서버의 답을 기다리기 전에 휴대폰의 로그인을 지운다. 그사이 돌아온 401은 안내를 남기지 않고, 그사이 다시 로그인해도 지우지 않는다 (JM-136 검토)', () async {
      final server = FakeServer();
      const memoKey = 'POST /api/posts/203/memo';
      final memoAnswer = Completer<http.Response>();
      final logoutAnswer = Completer<http.Response>();
      server.held[memoKey] = memoAnswer.future;
      server.held[logoutKey] = logoutAnswer.future;
      final storage = MemoryLoginStorage(
        LoginUser(token: tokenA, nickname: '회원시험'),
      );
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          storage: storage,
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );

      // 1. 내 글의 메모를 보내 놓고(답을 기다리는 중) 로그아웃을 누른다 (약한 신호)
      final saving = api.updateMemo(203, '메모', null);
      await settle();
      final leaving = api.logout();
      await settle();
      expect(server.received, [memoKey, logoutKey]);
      expect(authOf(server, logoutKey), 'Bearer $tokenA');
      // 서버가 답하기 전에 이미 로그아웃한 모양이고 보관함도 비었다
      expect(api.session.loggedIn, isFalse);
      expect(await storage.read(), isNull);

      // 2. 앞의 메모가 401로 돌아와도 "로그인이 끝났어요" 안내를 남기지 않는다 (스스로 로그아웃했다)
      memoAnswer.complete(
        errorResponse(401, 'LOGIN_EXPIRED', '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.'),
      );
      await expectLater(saving, throwsA(isA<ApiException>()));
      expect(api.session.notice, isNull);

      // 3. 로그아웃의 답을 기다리는 사이 다시 로그인했다. 늦게 끝난 로그아웃은 새 로그인을 지우지 않는다
      await api.session.save(LoginUser(token: tokenB, nickname: '회원시험'));
      logoutAnswer.complete(http.Response('', 204));
      await leaving;
      expect(api.session.token, tokenB);
      expect((await storage.read())!.token, tokenB);
    });

    test('로그인 묻기가 겹치면 한 번만 묻는다. 묻는 사이 다시 로그인했으면 늦게 온 끝남(401)은 새 로그인을 지우지 않는다 (JM-136 검토)', () async {
      final server = FakeServer();
      final answer = Completer<http.Response>();
      server.held[meKey] = answer.future;
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );

      // 1. 앱으로 돌아올 때마다 묻는다: 앞의 물음이 끝나기 전이면 함께 기다린다
      final first = api.checkLogin();
      final second = api.checkLogin();
      await settle();
      expect(server.received, [meKey]);

      // 2. 묻는 사이 로그아웃하고 다른 계정으로 로그인했다. 앞의 로그인이 끝났다는 답은 새 로그인과 상관없다
      await api.session.save(LoginUser(token: tokenB, nickname: '다른회원'));
      answer.complete(
        errorResponse(401, 'LOGIN_EXPIRED', '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.'),
      );
      await Future.wait([first, second]);
      expect(api.session.token, tokenB);
      expect(api.session.notice, isNull);

      // 3. 물음이 끝난 뒤에 부르면 새로 묻는다 (새 로그인 값으로)
      server.answerJson(meKey, {'nickname': '다른회원'});
      await api.checkLogin();
      expect(server.received, [meKey, meKey]);
      expect(authOf(server, meKey), 'Bearer $tokenB');
    });

    test('앱을 켤 때(main의 restoreLogin): 남긴 로그인을 읽고 서버에 묻는다. 쓸 수 있으면 닉네임을 맞추고, 끝났으면(401) 지우고 마이페이지 안내를 남긴다', () async {
      // 1. 쓸 수 있는 로그인 (웹에서 닉네임을 바꿨다)
      final server = FakeServer();
      server.answerJson(meKey, {'nickname': '바뀐회원'});
      final kept = MemoryLoginStorage(
        LoginUser(token: tokenA, nickname: '회원시험'),
      );
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(storage: kept),
      );
      await api.restoreLogin();
      expect(authOf(server, meKey), 'Bearer $tokenA');
      expect(api.session.token, tokenA);
      expect(api.session.user!.nickname, '바뀐회원');
      expect((await kept.read())!.nickname, '바뀐회원');

      // 2. 끝난 로그인 (휴대폰을 꺼 둔 동안 웹에서 비밀번호를 바꿨다)
      final ended = FakeServer();
      ended.answers[meKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      final storage = MemoryLoginStorage(
        LoginUser(token: tokenB, nickname: '회원시험'),
      );
      final restarted = ApiClient(
        baseUrl: 'https://test',
        client: ended.client(),
        session: LoginSession(storage: storage),
      );
      await restarted.restoreLogin();
      await settle();
      expect(authOf(ended, meKey), 'Bearer $tokenB');
      expect(restarted.session.loggedIn, isFalse);
      expect(restarted.session.notice, LoginSession.endedText);
      expect(await storage.read(), isNull);

      // 3. 남긴 로그인이 없으면 묻지 않는다
      final empty = FakeServer();
      final fresh = ApiClient(
        baseUrl: 'https://test',
        client: empty.client(),
        session: LoginSession(storage: MemoryLoginStorage()),
      );
      await fresh.restoreLogin();
      expect(empty.received, isEmpty);
      expect(fresh.session.loggedIn, isFalse);
    });

    test('휴대폰에 남긴 로그인을 읽는 사이에 로그인했으면, 읽은 값으로 덮지 않는다', () async {
      final storage = _SlowStorage(LoginUser(token: tokenA, nickname: '옛로그인'));
      final session = LoginSession(storage: storage);
      final restoring = session.restore();
      await session.save(LoginUser(token: tokenB, nickname: '새로그인'));
      storage.answer.complete();
      await restoring;
      expect(session.token, tokenB);

      // 읽는 사이에 아무 일이 없었으면 남긴 로그인으로 로그인한 모양이 된다
      final again = LoginSession(
        storage: MemoryLoginStorage(LoginUser(token: tokenA, nickname: '옛로그인')),
      );
      await again.restore();
      expect(again.user!.nickname, '옛로그인');
    });

    test('글 상세는 로그인했으면 로그인 값을 싣고, 비회원 글의 비밀번호 고치기와 피드는 싣지 않는다', () async {
      final server = FakeServer();
      server.answerJson('GET /api/posts/203', unconfirmedPostJson());
      server.answerJson('POST /api/posts/203/memo', unconfirmedPostJson());
      server.answerJson('GET /api/posts?page=1', feedPageJson([]));
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );

      await api.fetchPost(203);
      await api.updateMemo(203, '메모', '1234');
      await api.fetchFeed(1);
      expect(authOf(server, 'GET /api/posts/203'), 'Bearer $tokenA');
      expect(authOf(server, 'POST /api/posts/203/memo'), isNull);
      expect(authOf(server, 'GET /api/posts?page=1'), isNull);

      // 비밀번호로 하는 삭제와 확정, 댓글, 좋아요, 공지, 피드백도 로그인했어도 싣지 않는다 (JM-136 검토)
      // 댓글 목록은 싣는다 (JM-142: 서버가 내 댓글인지 알려 준다). 닉네임과 비밀번호로 쓰는 댓글과 피드백은 싣지 않는다
      // 답은 보지 않는다 (가짜 서버가 답하지 않은 주소는 404): 보낸 머리글만 본다
      Future<void> send(Future<Object?> call) async {
        try {
          await call;
        } catch (_) {}
      }

      final before = server.received.length;
      await send(api.deletePost(203, '1234'));
      await send(
        api.confirmAnalysis(203, '1234', [
          ConfirmFood(pick: '0', amount: '200', name: ''),
        ]),
      );
      final comment = CommentInput(
        nickname: '손님',
        password: '1234',
        content: '맛있겠어요',
      );
      await send(api.writeComment(203, comment));
      await send(api.writeReply(203, 7, comment));
      await send(api.deleteComment(203, 7, '1234'));
      await send(api.like(203));
      await send(api.fetchNotices(1));
      await send(
        api.writeFeedback(
          FeedbackInput(
            title: '제목',
            content: '내용',
            nickname: '손님',
            password: '1234',
          ),
        ),
      );
      final sentKeys = server.received.sublist(before);
      expect(sentKeys, hasLength(8));
      for (final request in server.requests.sublist(before)) {
        expect(
          request.headers['Authorization'],
          isNull,
          reason: '${request.method} ${request.url.path}',
        );
      }
      await send(api.fetchComments(203));
      expect(authOf(server, 'GET /api/posts/203/comments'), 'Bearer $tokenA');

      // 로그인하지 않았으면 글 상세도 싣지 않는다. 내 글 고치기(비밀번호 null)는 보내지 않고 로그인이 끝났다고 알린다
      await api.session.clear();
      await api.fetchPost(203);
      expect(authOf(server, 'GET /api/posts/203'), isNull);
      final sent = server.received.length;
      await expectLater(
        api.updateMemo(203, '메모', null),
        throwsA(
          isA<ApiException>()
              .having((error) => error.code, 'code', 'LOGIN_EXPIRED')
              .having((error) => error.message, 'message', loginEndedText),
        ),
      );
      expect(server.received.length, sent);
    });
  });

  // 앱이 쓰는 휴대폰의 보관함. 플러그인 대신 메모리에 두는 가짜(setMockInitialValues)로 키체인과 앱 설정을 들여다본다
  group('휴대폰의 보관함 (SecureLoginStorage)', () {
    const server = 'https://jjikmuk.com';

    test('처음 쓸 때 지난 설치가 남긴 로그인을 지운다 (아이폰의 키체인은 앱을 지워도 남는다)', () async {
      final keychain = <String, String>{
        'login_token': tokenA,
        'login_nickname': '옛설치',
        'login_server': server,
      };
      FlutterSecureStorage.setMockInitialValues(keychain);
      SharedPreferences.setMockInitialValues({});
      final storage = SecureLoginStorage(server: server);

      expect(await storage.read(), isNull);
      expect(keychain, isEmpty);
      // 이 설치에서 쓰기 시작했다는 표시만 앱 설정에 남는다. 다음에 읽을 때는 지우지 않는다
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.getKeys(), {'login_storage_ready'});
      await storage.write(LoginUser(token: tokenB, nickname: '새설치'));
      expect((await storage.read())!.token, tokenB);
    });

    test('남기고 읽고 지운다. 로그인 값은 보관함에만 있고 앱 설정에는 없다', () async {
      final keychain = <String, String>{};
      FlutterSecureStorage.setMockInitialValues(keychain);
      SharedPreferences.setMockInitialValues({});
      final storage = SecureLoginStorage(server: server);

      await storage.write(LoginUser(token: tokenA, nickname: '회원시험'));
      expect(keychain, {
        'login_token': tokenA,
        'login_nickname': '회원시험',
        'login_server': server,
      });
      final saved = await storage.read();
      expect(saved!.token, tokenA);
      expect(saved.nickname, '회원시험');
      final prefs = await SharedPreferences.getInstance();
      expect(prefs.getKeys(), {'login_storage_ready'});

      await storage.clear();
      expect(keychain, isEmpty);
      expect(await storage.read(), isNull);
    });

    test('다른 서버가 준 로그인은 읽지 않고 지운다: 실제 서버에 로그인한 휴대폰에 로컬 서버를 부르는 빌드를 깔았을 때 (JM-136 검토)', () async {
      final keychain = <String, String>{};
      FlutterSecureStorage.setMockInitialValues(keychain);
      SharedPreferences.setMockInitialValues({});
      await SecureLoginStorage(server: server)
          .write(LoginUser(token: tokenA, nickname: '회원시험'));

      expect(
        await SecureLoginStorage(server: 'http://localhost:8080').read(),
        isNull,
      );
      expect(keychain, isEmpty);

      // 서버 주소를 남기기 전에 멈춘 쓰기(주소가 없음)도 읽지 않는다
      keychain.addAll({'login_token': tokenB, 'login_nickname': '회원시험'});
      expect(await SecureLoginStorage(server: server).read(), isNull);
      expect(keychain, isEmpty);
    });
  });

  group('마이페이지', () {
    // 마이페이지 탭 화면만 띄운다. 로그인하면 첫 탭(내 글)이 부르는 내 글 1쪽은 빈 목록으로 답한다 (JM-140)
    Future<({FakeServer server, ApiClient api})> showMyPage(
      WidgetTester tester, {
      LoginSession? session,
    }) async {
      final server = FakeServer();
      server.answerJson('GET /api/me/posts?page=1', feedPageJson([]));
      server.answerJson('GET /api/me/days', myDayJson());
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: session,
      );
      await tester.pumpWidget(MaterialApp(home: MyPage(api: api)));
      await tester.pumpAndSettle();
      return (server: server, api: api);
    }

    // 입력 칸 (0 아이디, 1 비밀번호)
    Finder field(int index) {
      return find.byType(TextField).at(index);
    }

    // 로그인한 마이페이지의 계정 탭을 연다 (JM-140: 로그인하면 내 글 탭부터 보인다)
    Future<void> openAccount(WidgetTester tester) async {
      await tester.tap(find.text('계정'));
      await tester.pumpAndSettle();
    }

    String fieldText(WidgetTester tester, int index) {
      return tester.widget<TextField>(field(index)).controller!.text;
    }

    testWidgets(
      '로그인 전: 웹과 같은 칸과 링크. 빈 칸은 보내지 않고, 틀리면 서버의 문구와 빈 비밀번호 칸, 맞으면 닉네임과 로그아웃, 로그아웃하면 다시 로그인 칸',
      (tester) async {
        final (:server, :api) = await showMyPage(tester);

        for (final text in [
          '마이페이지',
          '아이디',
          '비밀번호',
          '앱에서 로그인하면 30일 동안 로그인이 이어져요.',
          '로그인',
          '처음이세요?',
          '회원가입',
          '아이디 찾기',
          '비밀번호 찾기',
        ]) {
          expect(find.text(text), findsOneWidget, reason: text);
        }
        // 아이디 칸은 영문 자판(보이는 비밀번호 종류)에 추천 단어 없이, 비밀번호 칸은 가린다
        // 둘 다 휴대폰의 자동 채우기에 아이디와 비밀번호로 알린다
        final idField = tester.widget<TextField>(field(0));
        expect(idField.keyboardType, TextInputType.visiblePassword);
        expect(idField.enableSuggestions, isFalse);
        expect(idField.obscureText, isFalse);
        expect(idField.autofillHints, [AutofillHints.username]);
        final passwordField = tester.widget<TextField>(field(1));
        expect(passwordField.obscureText, isTrue);
        expect(passwordField.autofillHints, [AutofillHints.password]);

        // 1. 빈 칸: 보내지 않는다
        await tester.tap(find.text('로그인'));
        await tester.pumpAndSettle();
        expect(find.text('아이디와 비밀번호를 입력해 주세요.'), findsOneWidget);
        expect(server.received, isEmpty);

        // 2. 틀림: 서버의 문구를 보이고 비밀번호 칸을 비운다. 아이디는 그대로. 보내는 동안 단추는 "확인하는 중…"
        final answer = Completer<http.Response>();
        server.held[loginKey] = answer.future;
        await tester.enterText(field(0), 'jmapp');
        await tester.enterText(field(1), 'wrong');
        await tester.tap(find.text('로그인'));
        await tester.pump();
        expect(find.text('확인하는 중…'), findsOneWidget);
        await tester.tap(find.text('확인하는 중…'));
        await tester.pump();
        expect(server.received, [loginKey]);
        answer.complete(
          errorResponse(
            401,
            'LOGIN_FAILED',
            '아이디나 비밀번호가 맞지 않아요. 3번 더 틀리면 로그인이 막혀요.',
          ),
        );
        await tester.pumpAndSettle();
        expect(
          find.text('아이디나 비밀번호가 맞지 않아요. 3번 더 틀리면 로그인이 막혀요.'),
          findsOneWidget,
        );
        expect(fieldText(tester, 0), 'jmapp');
        expect(fieldText(tester, 1), isEmpty);

        // 3. 맞음: 탭 넷(내 글, 내 기록, 몸, 계정)이 나오고 내 글부터 보인다. 계정 탭에 닉네임 님과 [로그아웃] (JM-140, 몸은 JM-144)
        server.answerJson(loginKey, {'token': tokenA, 'nickname': '회원시험'});
        await tester.enterText(field(1), 'jjikmuk-1234');
        await tester.testTextInput.receiveAction(TextInputAction.done);
        await tester.pumpAndSettle();
        expect(
          find.text('아직 올린 사진이 없어요.\n로그인한 채 올린 사진이 여기에 모여요.'),
          findsOneWidget,
        );
        await openAccount(tester);
        expect(find.text('회원시험 님', findRichText: true), findsOneWidget);
        // 안내는 낱말 가운데에서 줄을 바꾸지 않는다 (보이지 않는 글자 U+2060을 빼고 견준다, JM-154)
        expect(
          find.byWidgetPredicate(
            (widget) =>
                widget is Text &&
                widget.data?.replaceAll('\u2060', '') ==
                    '이 앱에서는 닉네임과 비밀번호 없이 글을 올리고, 내 글은 비밀번호 없이 고치거나 지울 수 있어요.',
          ),
          findsOneWidget,
        );
        // 로그인 칸은 없고, 계정 탭의 닉네임 칸 하나에 지금 닉네임이 들어 있다 (JM-154)
        expect(find.byType(TextField), findsOneWidget);
        expect(fieldText(tester, 0), '회원시험');
        expect(api.session.token, tokenA);

        // 4. 로그아웃: 서버에 알리고 다시 로그인 칸 (지난 칸의 값은 남지 않는다)
        server.answers[logoutKey] = http.Response('', 204);
        // 계정 탭이 길어져(JM-154) 맨 아래 쪽의 [로그아웃]을 화면 안으로 끌어와 누른다
        await tester.ensureVisible(find.text('로그아웃'));
        await tester.pumpAndSettle();
        await tester.tap(find.text('로그아웃'));
        await tester.pumpAndSettle();
        expect(authOf(server, logoutKey), 'Bearer $tokenA');
        expect(find.text('로그인'), findsOneWidget);
        expect(fieldText(tester, 0), isEmpty);
        expect(api.session.loggedIn, isFalse);
      },
    );

    testWidgets('막힘(403)과 너무 자주(429)는 서버의 문구, 회원 기능이 없는 서버(404)와 끊긴 연결은 앱의 안내', (
      tester,
    ) async {
      final (:server, :api) = await showMyPage(tester);
      Future<void> tryLogin() async {
        await tester.enterText(field(0), 'jmapp');
        await tester.enterText(field(1), 'wrong');
        await tester.tap(find.text('로그인'));
        await tester.pumpAndSettle();
      }

      const blocked =
          '비밀번호를 10번 틀려서 로그인을 막았어요. 가입한 이메일로 안내를 보냈어요. 비밀번호 찾기에서 새 비밀번호를 정하면 다시 로그인할 수 있어요.';
      server.answers[loginKey] = errorResponse(403, 'LOGIN_LOCKED', blocked);
      await tryLogin();
      expect(find.text(blocked), findsOneWidget);

      server.answers[loginKey] = errorResponse(
        429,
        'TOO_MANY_LOGINS',
        '로그인을 너무 자주 했어요. 잠시 후 다시 해 주세요.',
      );
      await tryLogin();
      expect(find.text('로그인을 너무 자주 했어요. 잠시 후 다시 해 주세요.'), findsOneWidget);

      server.answers[loginKey] = errorResponse(404, 'NOT_FOUND', '없는 주소');
      await tryLogin();
      expect(find.text('지금은 로그인할 수 없어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);

      server.cutAfterBytes = 0;
      await tryLogin();
      expect(find.text('로그인하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'), findsOneWidget);
      expect(api.session.loggedIn, isFalse);
    });

    testWidgets('회원가입과 찾기는 앱 안의 화면을 열고(JM-155), 열 때 로그인하지 못한 까닭과 칸의 초점을 지운다', (
      tester,
    ) async {
      final (:server, :api) = await showMyPage(tester);
      server.answers[loginKey] = errorResponse(
        401,
        'LOGIN_FAILED',
        '아이디나 비밀번호가 맞지 않습니다.',
      );

      for (final (link, title) in [
        ('회원가입', SignupPage),
        ('아이디 찾기', FindIdPage),
        ('비밀번호 찾기', FindPasswordPage),
      ]) {
        // 로그인하지 못한 바로 뒤에 링크를 누른다 (칸에 초점을 다시 주지 않는다. JM-155 리뷰:
        // 화면 묶음의 초점만 떼던 때는 돌아오면 비밀번호 칸에 초점이 돌아와 자판이 떴다)
        await tester.enterText(field(0), 'jmapp');
        await tester.enterText(field(1), 'wrong-pass');
        expect(tester.testTextInput.isVisible, isTrue);
        await tester.tap(find.widgetWithText(GreenButton, '로그인'));
        await tester.pumpAndSettle();
        expect(find.text('아이디나 비밀번호가 맞지 않습니다.'), findsOneWidget);
        expect(tester.testTextInput.isVisible, isFalse);

        await tester.tap(find.widgetWithText(TextButton, link));
        await tester.pumpAndSettle();
        expect(find.byType(title), findsOneWidget, reason: link);
        // 웹 화면은 열지 않는다 (가입과 찾기는 로그인 없이 /api로 보낸다)
        expect(
          server.received.where((key) => !key.startsWith('POST /api/login')),
          isEmpty,
        );
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.byType(title), findsNothing);
        expect(find.text('아이디나 비밀번호가 맞지 않습니다.'), findsNothing);
        expect(
          FocusManager.instance.primaryFocus?.context
              ?.findAncestorWidgetOfExactType<CommentInputField>(),
          isNull,
          reason: link,
        );
        expect(tester.testTextInput.isVisible, isFalse, reason: link);
      }
    });

    testWidgets('다른 화면에서 로그인이 끝난 것을 알면 로그인 칸이 되고 안내가 보인다. 다시 로그인하면 안내는 사라진다', (
      tester,
    ) async {
      final (:server, :api) = await showMyPage(
        tester,
        session: LoginSession(
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );
      await openAccount(tester);
      expect(find.text('회원시험 님', findRichText: true), findsOneWidget);

      await api.session.expire(tokenA);
      await tester.pumpAndSettle();
      expect(find.text('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);
      expect(find.text('회원시험 님', findRichText: true), findsNothing);

      server.answerJson(loginKey, {'token': tokenB, 'nickname': '회원시험'});
      await tester.enterText(field(0), 'jmapp');
      await tester.enterText(field(1), 'jjikmuk-1234');
      await tester.tap(find.text('로그인'));
      await tester.pumpAndSettle();
      await openAccount(tester);
      expect(find.text('회원시험 님', findRichText: true), findsOneWidget);
      // 로그아웃해도 끝났다는 안내는 다시 나오지 않는다
      server.answers[logoutKey] = http.Response('', 204);
      await tester.ensureVisible(find.text('로그아웃'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('로그아웃'));
      await tester.pumpAndSettle();
      expect(find.text('로그인이 끝났어요. 다시 로그인해 주세요.'), findsNothing);
    });
  });

  group('회원으로 올리기', () {
    const uploadKey = 'POST /api/posts';
    final jpeg = PickedPhoto.of(
      Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10]),
    );

    // 피드(글자만 있는 화면) 위에 로그인한 앱의 사진 올리기 화면을 연다 (upload_page_test.dart의 showUpload와 같다)
    Future<({FakeServer server, FakePicker picker, ApiClient api})> showUpload(
      WidgetTester tester,
    ) async {
      final server = FakeServer();
      final picker = FakePicker();
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );
      tester.view.physicalSize = const Size(800, 3000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final navigator = GlobalKey<NavigatorState>();
      await tester.pumpWidget(
        MaterialApp(
          navigatorKey: navigator,
          home: const Scaffold(body: Text('피드')),
        ),
      );
      navigator.currentState!.push(
        MaterialPageRoute(
          builder: (context) => UploadPage(
            api: api,
            picker: picker,
            detailPage: (id, password) => Scaffold(
              appBar: AppBar(),
              body: Column(children: [Text('글 $id'), Text('비밀번호 $password')]),
            ),
            onFeedChanged: () {},
          ),
        ),
      );
      await tester.pumpAndSettle();
      return (server: server, picker: picker, api: api);
    }

    testWidgets(
      '로그인했으면 닉네임과 비밀번호 칸 대신 "닉네임 님의 글로 올려요". 로그인 값을 싣고 두 칸은 보내지 않는다',
      (tester) async {
        // 화면을 여는 사이에 시각의 끼니가 바뀌어도 맞게, 연 앞과 뒤의 값을 둘 다 받는다 (JM-143)
        final before = mealDayNow();
        final (:server, :picker, :api) = await showUpload(tester);
        final after = mealDayNow();
        expect(find.text('회원시험 님의 글로 올려요', findRichText: true), findsOneWidget);
        // 끼니와 먹은 날은 이제 이 화면에서 고른다 (JM-143): 예전 안내는 없다
        expect(
          find.text('끼니와 먹은 날은 올리는 때로 정해져요. 웹의 글 화면에서 고칠 수 있어요.'),
          findsNothing,
        );
        expect(find.text('끼니'), findsOneWidget);
        expect(find.text('먹은 날'), findsOneWidget);
        expect(find.text('누가 볼까요'), findsOneWidget);
        expect(find.text('닉네임'), findsNothing);
        expect(find.text('비밀번호'), findsNothing);
        // 입력 칸은 메모 하나다
        expect(find.byType(TextField), findsOneWidget);

        picker.next = jpeg;
        await tester.tap(find.text('앨범에서 고르기'));
        await tester.pumpAndSettle();
        await tester.enterText(find.byType(TextField), '회원 점심');
        server.answerJson(uploadKey, {'id': 401}, status: 201);
        await tester.tap(find.text('올리기'));
        await tester.pumpAndSettle();

        expect(find.text('글 401'), findsOneWidget);
        // 회원의 글은 비밀번호가 없다 (상세는 로그인으로 내 글인지 안다)
        expect(find.text('비밀번호 null'), findsOneWidget);
        final request = server.requests.single;
        expect(request.headers['Authorization'], 'Bearer $tokenA');
        final parts = multipartParts(request);
        expect(parts.containsKey('nickname'), isFalse);
        expect(parts.containsKey('password'), isFalse);
        expect(parts['memo']!.text, '회원 점심');
        // 고르지 않았으면 화면을 연 때의 끼니와 날, 모두에게 공개를 보낸다 (사진에 찍은 시각이 없다, JM-143)
        expect([before.meal, after.meal], contains(parts['meal']!.text));
        expect([
          mealDayText(before.day),
          mealDayText(after.day),
        ], contains(parts['eatenOn']!.text));
        expect(parts['visibility']!.text, 'PUBLIC');
      },
    );

    testWidgets('올리다 로그인이 끝났으면(401) 이 화면에 맞는 문구를 보이고, 닉네임과 비밀번호 칸이 다시 나온다', (
      tester,
    ) async {
      final (:server, :picker, :api) = await showUpload(tester);
      picker.next = jpeg;
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      server.answers[uploadKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();

      // 마이페이지로 가면 고른 사진이 없어지므로, 이 화면에서 비회원으로 올리는 길을 먼저 알린다 (JM-136 검토)
      expect(
        find.text(
          '로그인이 끝났어요. 닉네임과 비밀번호를 넣어 올리거나, 마이페이지에서 다시 로그인한 뒤 새로 올려 주세요.',
        ),
        findsOneWidget,
      );
      expect(find.text('닉네임'), findsOneWidget);
      expect(find.text('비밀번호'), findsOneWidget);
      expect(find.text('회원시험 님의 글로 올려요', findRichText: true), findsNothing);
      expect(api.session.loggedIn, isFalse);
      // 고른 사진과 단추는 그대로다: 닉네임과 비밀번호를 넣어 비회원으로 올릴 수 있다
      expect(find.text('올리기'), findsOneWidget);
    });

    testWidgets(
      '앞서 보낸 것이 올라갔을 수 있는데 로그인이 끝났으면, 다시 누르면 그 글이 열린다고 알린다. 비회원으로 다시 보내도 같은 열쇠다 (JM-136 검토)',
      (tester) async {
        final (:server, :picker, :api) = await showUpload(tester);
        picker.next = jpeg;
        await tester.tap(find.text('앨범에서 고르기'));
        await tester.pumpAndSettle();

        // 1. 회원으로 보냈는데 서버 앞단이 504로 답했다 (저장했을 수도 있다)
        server.answers[uploadKey] = http.Response('<html>504</html>', 504);
        await tester.tap(find.text('올리기'));
        await tester.pumpAndSettle();
        // 2. 다시 눌렀더니 그사이 로그인이 끝났다
        server.answers[uploadKey] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
        );
        await tester.tap(find.text('올리기'));
        await tester.pumpAndSettle();
        expect(
          find.text(
            '로그인이 끝났어요. 닉네임과 비밀번호를 넣고 [올리기]를 다시 눌러 주세요. 앞서 보낸 글이 올라갔으면 그 글이 열려요.',
          ),
          findsOneWidget,
        );

        // 3. 비회원으로 다시 보낸다. 같은 열쇠라 앞서 올라간 글(회원의 글 401)이 있으면 서버가 그 번호를 준다
        await tester.enterText(find.byType(TextField).at(0), '손님');
        await tester.enterText(find.byType(TextField).at(1), '1234');
        server.answerJson(uploadKey, {'id': 401}, status: 201);
        await tester.tap(find.text('올리기'));
        await tester.pumpAndSettle();
        expect(find.text('글 401'), findsOneWidget);
        // 앞서 올라갔을 수 있는 것은 비밀번호 없이(회원으로) 보냈으므로 넣은 비밀번호를 상세에 넘기지 않는다
        expect(find.text('비밀번호 null'), findsOneWidget);
        final keys = server.requests
            .map((request) => multipartParts(request)['uploadKey']!.text)
            .toSet();
        expect(server.requests, hasLength(3));
        expect(keys, hasLength(1));
        expect(server.requests.last.headers['Authorization'], isNull);
        expect(multipartParts(server.requests.last)['nickname']!.text, '손님');
      },
    );

    testWidgets(
      '로그인했는데 서버가 닉네임과 비밀번호 칸의 문구를 주면(로그인을 모르는 서버) 보이지 않는 칸 대신 단추 아래에 알린다 (JM-136 검토)',
      (tester) async {
        final (:server, :picker, :api) = await showUpload(tester);
        picker.next = jpeg;
        await tester.tap(find.text('앨범에서 고르기'));
        await tester.pumpAndSettle();
        server.answerJson(uploadKey, {
          'code': 'INVALID_REQUEST',
          'message': '요청 내용이 올바르지 않습니다.',
          'traceId': 'a1',
          'fieldErrors': [
            {'field': 'nickname', 'message': '닉네임을 입력해 주세요.'},
            {'field': 'password', 'message': '비밀번호는 4~20자로 입력해 주세요.'},
          ],
        }, status: 400);
        await tester.tap(find.text('올리기'));
        await tester.pumpAndSettle();

        expect(find.text('글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
        expect(find.text('닉네임을 입력해 주세요.'), findsNothing);
        expect(api.session.loggedIn, isTrue);
        expect(find.text('올리기'), findsOneWidget);
      },
    );
  });

  group('내 글 고치기', () {
    setUp(() {
      LikedPosts.forgetSending();
    });

    const memoKey = 'POST /api/posts/203/memo';
    const deleteKey = 'POST /api/posts/203/delete';
    const confirmKey = 'POST /api/posts/203/confirm';

    // 로그인한 회원 자신의 글 (회원의 글이라 비밀번호로 고치는 글이 아니다)
    Map<String, dynamic> minePostJson({bool mine = true}) {
      final json = unconfirmedPostJson();
      json['nickname'] = '회원시험';
      json['passwordPost'] = false;
      json['mine'] = mine;
      return json;
    }

    // 피드 위에 로그인한 앱의 글 203 상세를 연다 (post_edit_test.dart의 showPost와 같다)
    Future<({FakeServer server, ApiClient api, List<String> events})> showMine(
      WidgetTester tester,
    ) async {
      SharedPreferences.setMockInitialValues({});
      final server = FakeServer();
      server.answerJson('GET /api/posts/203', minePostJson());
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
      final api = ApiClient(
        baseUrl: 'https://test',
        client: server.client(),
        session: LoginSession(
          user: LoginUser(token: tokenA, nickname: '회원시험'),
        ),
      );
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
            onGone: () => events.add('카드 빼기'),
          ),
        ),
      );
      await tester.pumpAndSettle();
      return (server: server, api: api, events: events);
    }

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

    testWidgets(
      '내 글이면 비밀번호 칸 없이 메모 수정과 글 삭제가 있고, 확정 칸은 처음부터 펼쳐져 있다. 남의 글이면 없다',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester);
        expect(find.text('메모 수정'), findsOneWidget);
        expect(find.text('글 삭제'), findsOneWidget);
        // 확정 칸: 펼쳐져 있고 비밀번호 칸이 없다 (웹에서 로그인한 글쓴이가 보는 칸과 같다)
        expect(find.byType(DropdownButton<String>), findsNWidgets(2));
        expect(inConfirm(find.text('비밀번호')), findsNothing);
        expect(find.text('내 글이라 비밀번호 없이 확정할 수 있어요.'), findsOneWidget);
        // 글 상세는 로그인 값을 실어 받았다
        expect(authOf(server, 'GET /api/posts/203'), 'Bearer $tokenA');

        await tester.tap(find.text('메모 수정'));
        await tester.pumpAndSettle();
        expect(inMemo(find.byType(TextField)), findsOneWidget);
        expect(find.text('메모를 비우고 저장하면 메모가 없어져요.'), findsOneWidget);
        await tester.tap(find.text('글 삭제'));
        await tester.pumpAndSettle();
        expect(inDelete(find.byType(TextField)), findsNothing);
        expect(inDelete(find.text('삭제')), findsOneWidget);

        // 남의 회원 글 (mine이 false): 고치는 칸이 하나도 없다
        server.answerJson('GET /api/posts/203', minePostJson(mine: false));
        await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
        await tester.pumpAndSettle();
        expect(find.text('메모 수정'), findsNothing);
        expect(find.text('후보에서 고르거나 직접 적어서 확정하기'), findsNothing);
      },
    );

    testWidgets('내 글의 메모 수정, 확정, 삭제는 비밀번호 없이 로그인 값을 실어 보낸다', (tester) async {
      final (:server, :api, :events) = await showMine(tester);

      // 1. 메모: 본문에 비밀번호가 없다
      final fixed = minePostJson();
      fixed['memo'] = '회원으로 고친 메모';
      server.answerJson(memoKey, fixed);
      await tester.tap(find.text('메모 수정'));
      await tester.pumpAndSettle();
      await tester.enterText(inMemo(find.byType(TextField)), '회원으로 고친 메모');
      await tester.tap(inMemo(find.text('저장')));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, memoKey), {'memo': '회원으로 고친 메모'});
      expect(authOf(server, memoKey), 'Bearer $tokenA');
      expect(find.text('회원으로 고친 메모'), findsOneWidget);

      // 2. 확정: 묻는 창에서 확인을 누르면 음식만 보낸다
      final confirmed = confirmedAfterEditJson();
      confirmed['passwordPost'] = false;
      confirmed['mine'] = true;
      server.answerJson(confirmKey, confirmed);
      await tester.tap(inConfirm(find.text('확정')));
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      final body = lastJsonBody(server, confirmKey) as Map<String, dynamic>;
      expect(body.containsKey('password'), isFalse);
      expect(body['foods'], hasLength(2));
      expect(authOf(server, confirmKey), 'Bearer $tokenA');
      expect(find.byType(ConfirmForm), findsNothing);

      // 3. 삭제: 빈 JSON을 보내고 피드로 돌아간다
      server.answers[deleteKey] = http.Response('', 204);
      await tester.tap(find.text('글 삭제'));
      await tester.pumpAndSettle();
      await tester.tap(inDelete(find.text('삭제')));
      await tester.pumpAndSettle();
      expect(find.text('정말 삭제할까요?'), findsOneWidget);
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, deleteKey), <String, dynamic>{});
      expect(authOf(server, deleteKey), 'Bearer $tokenA');
      expect(events, ['카드 빼기']);
      expect(find.text('피드'), findsOneWidget);
    });

    testWidgets('내 글을 고치다 로그인이 끝났으면(401) 알리고, 글을 다시 받아 고치는 칸이 없어진다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester);
      server.answers[memoKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      // 로그인하지 않은 앱이 받는 글 (내 글이 아니다)
      server.answerJson('GET /api/posts/203', minePostJson(mine: false));
      await tester.tap(find.text('메모 수정'));
      await tester.pumpAndSettle();
      await tester.tap(inMemo(find.text('저장')));
      await tester.pumpAndSettle();

      expect(find.text('로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.'), findsOneWidget);
      expect(api.session.loggedIn, isFalse);
      expect(find.text('메모 수정'), findsNothing);
      expect(find.byType(ConfirmForm), findsNothing);
      // 다시 받은 글 상세에는 로그인 값을 싣지 않았다
      expect(authOf(server, 'GET /api/posts/203'), isNull);
    });

    testWidgets(
      '확정이나 삭제에서 내 글이 아니라는 답(403)이나 끝난 로그인(401)을 받아도 알리고 글을 다시 받는다. 403은 로그인을 지우지 않는다',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester);

        // 1. 확정: 403 NOT_POST_OWNER (로그인은 그대로)
        server.answers[confirmKey] = errorResponse(
          403,
          'NOT_POST_OWNER',
          '이 글을 쓴 회원으로 로그인해야 할 수 있습니다.',
        );
        server.answerJson('GET /api/posts/203', minePostJson(mine: false));
        await tester.tap(inConfirm(find.text('확정')));
        await tester.pumpAndSettle();
        await tester.tap(find.text('확인'));
        await tester.pumpAndSettle();
        expect(find.text('이 글을 쓴 회원으로 로그인해야 할 수 있습니다.'), findsOneWidget);
        expect(api.session.loggedIn, isTrue);
        expect(find.byType(ConfirmForm), findsNothing);
        expect(find.text('글 삭제'), findsNothing);

        // 2. 다시 내 글로 받은 뒤 삭제: 401 LOGIN_EXPIRED (로그인을 지우고, 피드의 카드는 빼지 않는다)
        server.answerJson('GET /api/posts/203', minePostJson());
        await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
        await tester.pumpAndSettle();
        ScaffoldMessenger.of(tester.element(find.byType(ListView)))
            .clearSnackBars();
        await tester.pumpAndSettle();
        server.answers[deleteKey] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
        );
        server.answerJson('GET /api/posts/203', minePostJson(mine: false));
        await tester.tap(find.text('글 삭제'));
        await tester.pumpAndSettle();
        await tester.tap(inDelete(find.text('삭제')));
        await tester.pumpAndSettle();
        await tester.tap(find.text('확인'));
        await tester.pumpAndSettle();
        expect(find.text('로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.'), findsOneWidget);
        expect(api.session.loggedIn, isFalse);
        expect(find.text('글 삭제'), findsNothing);
        expect(events, isEmpty);
        expect(authOf(server, 'GET /api/posts/203'), isNull);
      },
    );

    testWidgets(
      '앱으로 돌아와 로그인이 끝난 것을 알면(홈의 묻기) 누르기 전에 글을 다시 받아 고치는 칸을 없앤다. 메모 수정 칸을 연 동안 숨긴 메모도 다시 보인다 (JM-136 검토)',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester);
        await tester.tap(find.text('메모 수정'));
        await tester.pumpAndSettle();
        // 메모 수정 칸을 펼친 동안에는 메모 글이 칸 안에만 있다
        expect(inMemo(find.byType(TextField)), findsOneWidget);
        final sent = server.received.length;

        // 웹에서 "다른 기기 모두 로그아웃"을 했고, 앱으로 돌아와 물었더니 끝났다 (ApiClient.checkLogin이 부르는 것)
        server.answerJson('GET /api/posts/203', minePostJson(mine: false));
        await api.session.expire(tokenA);
        await tester.pumpAndSettle();

        // 댓글도 다시 받아 내 댓글인지 맞춘다 (JM-142). 둘 다 로그인 값 없이
        expect(server.received.sublist(sent), [
          'GET /api/posts/203',
          'GET /api/posts/203/comments',
        ]);
        expect(authOf(server, 'GET /api/posts/203'), isNull);
        expect(authOf(server, 'GET /api/posts/203/comments'), isNull);
        expect(find.text('메모 수정'), findsNothing);
        expect(find.byType(MemoEditForm), findsNothing);
        expect(find.byType(ConfirmForm), findsNothing);
        expect(find.text('점심 찌개'), findsOneWidget);

        // 닉네임만 바뀐 것(같은 로그인 값)은 다시 받지 않는다. 다시 로그인하면(앱을 켜자마자 연 화면이 로그인을 읽은 뒤와 같다) 고치는 칸이 다시 생긴다
        server.answerJson('GET /api/posts/203', minePostJson());
        await api.session.save(LoginUser(token: tokenB, nickname: '회원시험'));
        await tester.pumpAndSettle();
        expect(authOf(server, 'GET /api/posts/203'), 'Bearer $tokenB');
        expect(authOf(server, 'GET /api/posts/203/comments'), 'Bearer $tokenB');
        expect(find.text('메모 수정'), findsOneWidget);
        final again = server.received.length;
        await api.session.save(LoginUser(token: tokenB, nickname: '바뀐닉네임'));
        await tester.pumpAndSettle();
        expect(server.received.length, again);
      },
    );

    testWidgets(
      '로그인이 바뀌기 전에 보낸 새로 고침의 답이 늦게 와도, 바뀐 뒤에 받은 글(내 글 아님)을 덮지 않는다 (JM-136 검토)',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester);
        // 1. 당겨서 새로 고친다 (로그인 값을 실어 보냄). 그 답은 붙잡아 둔다
        final late = Completer<http.Response>();
        server.held['GET /api/posts/203'] = late.future;
        await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
        await tester.pump();
        await tester.pump(const Duration(seconds: 1));
        expect(authOf(server, 'GET /api/posts/203'), 'Bearer $tokenA');

        // 2. 그사이 로그인이 끝났다: 로그인 값 없이 다시 받아 내 글이 아니게 된다
        server.answerJson('GET /api/posts/203', minePostJson(mine: false));
        await api.session.expire(tokenA);
        await tester.pump();
        await tester.pump();
        expect(authOf(server, 'GET /api/posts/203'), isNull);

        // 3. 앞의 답(내 글)이 늦게 와도 쓰지 않는다
        late.complete(jsonResponse(minePostJson()));
        await tester.pumpAndSettle();
        expect(find.text('메모 수정'), findsNothing);
        expect(find.byType(ConfirmForm), findsNothing);
      },
    );
  });
}

// 읽기를 붙잡아 두는 보관함 (answer가 끝나야 남긴 로그인을 돌려준다)
class _SlowStorage implements LoginStorage {
  _SlowStorage(this._user);

  final LoginUser _user;
  final Completer<void> answer = Completer<void>();

  @override
  Future<LoginUser?> read() async {
    await answer.future;
    return _user;
  }

  @override
  Future<void> write(LoginUser user) async {}

  @override
  Future<void> clear() async {}
}
