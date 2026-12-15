import 'dart:async';

import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_section.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/my_page.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 앱의 내 글과 내 기록을 본다 (JM-140): API, 마이페이지의 탭 넷 (몸은 JM-144), 카드의 끼니와 나만 보기, 나만 보기 글의 상세
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final token = 'a' * 64;
  const postsKey = 'GET /api/me/posts?page=1';
  const daysKey = 'GET /api/me/days';

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 로그인한 API 연결과 가짜 서버
  ({FakeServer server, ApiClient api}) loggedIn() {
    final server = FakeServer();
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: token, nickname: '회원시험'),
      ),
    );
    return (server: server, api: api);
  }

  // 그 열쇠로 마지막에 받은 요청의 Authorization 머리글
  String? authOf(FakeServer server, String key) {
    final index = server.received.lastIndexOf(key);
    return server.requests[index].headers['Authorization'];
  }

  // 화면에 있는 사진의 주소별로, 그 사진을 받을 때 싣는 머리글 (나만 보기 글의 사진만 로그인 값을 싣는다)
  Map<String, Map<String, String>?> photoHeadersByUrl(WidgetTester tester) {
    final result = <String, Map<String, String>?>{};
    for (final image in tester.widgetList<Image>(find.byType(Image))) {
      final provider = image.image;
      if (provider is NetworkImage) {
        result[provider.url] = provider.headers;
      }
    }
    return result;
  }

  // 위젯이 없는 테스트에서, 보낸 요청이 가짜 서버에 닿고 받은 답을 앱이 처리할 때까지 기다린다
  Future<void> settle() async {
    for (var i = 0; i < 20; i++) {
      await Future<void>.delayed(Duration.zero);
    }
  }

  // 마이페이지를 띄운다. active는 아래 탭 막대에서 마이페이지 탭이 보이는지 (바꾸려면 setActive)
  Future<void Function(bool active)> showMyPage(
    WidgetTester tester,
    ApiClient api,
  ) async {
    // 테스트 화면을 세로로 길게 한다 (기본 800x600이면 내 기록의 아래쪽을 목록이 아직 그리지 않는다)
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    var active = true;
    late StateSetter setOuter;
    await tester.pumpWidget(
      MaterialApp(
        home: StatefulBuilder(
          builder: (context, setState) {
            setOuter = setState;
            return MyPage(api: api, active: active);
          },
        ),
      ),
    );
    await tester.pumpAndSettle();
    return (value) {
      setOuter(() => active = value);
    };
  }

  Future<void> openTab(WidgetTester tester, String name) async {
    await tester.tap(find.text(name));
    await tester.pumpAndSettle();
  }

  group('API', () {
    test(
      '분석 상태를 물을 때도 로그인 값을 싣는다 (서버는 나만 보기 글의 분석 상태를 글쓴 회원에게만 알려 준다)',
      () async {
        final (:server, :api) = loggedIn();
        server.answerJson('GET /api/posts/203/analysis', {'status': 'PENDING'});
        expect(await api.fetchAnalysisStatus(203), 'PENDING');
        expect(authOf(server, 'GET /api/posts/203/analysis'), 'Bearer $token');

        // 로그인하지 않았으면 싣지 않는다
        final guestServer = FakeServer();
        guestServer.answerJson('GET /api/posts/203/analysis', {
          'status': 'DONE',
        });
        final guest = ApiClient(
          baseUrl: 'https://test',
          client: guestServer.client(),
        );
        expect(await guest.fetchAnalysisStatus(203), 'DONE');
        expect(
          guestServer.requests.single.headers.containsKey('Authorization'),
          isFalse,
        );
      },
    );

    test('내 글과 내 기록은 로그인 값을 싣는다. 내 기록의 날짜는 줄 때만 보낸다', () async {
      final (:server, :api) = loggedIn();
      server.answerJson(
        'GET /api/me/posts?page=2',
        feedPageJson(
          [feedPostJson(25, meal: '저녁', privatePost: true)],
          page: 2,
          totalPages: 2,
          total: 25,
        ),
      );
      server.answerJson(daysKey, myDayJson());
      server.answerJson(
        '$daysKey?date=2026-12-09',
        myDayJson(day: '2026-12-09', today: false, nextDay: '2026-12-10'),
      );

      final page = await api.fetchMyPosts(2);
      expect(page.total, 25);
      expect(page.posts.single.mealLabel, '저녁');
      expect(page.posts.single.privatePost, isTrue);
      expect(authOf(server, 'GET /api/me/posts?page=2'), 'Bearer $token');

      final today = await api.fetchMyDay();
      expect(today.today, isTrue);
      expect(today.nextDay, isNull);
      expect(authOf(server, daysKey), 'Bearer $token');
      final before = await api.fetchMyDay('2026-12-09');
      expect(before.nextDay, '2026-12-10');
      expect(server.received, [
        'GET /api/me/posts?page=2',
        daysKey,
        '$daysKey?date=2026-12-09',
      ]);

      // 사진의 머리글: 나만 보기 글의 사진만 로그인 값을 싣는다. 로그아웃했으면 싣지 않는다
      expect(api.photoHeaders(true), {'Authorization': 'Bearer $token'});
      expect(api.photoHeaders(false), isNull);
      final guest = ApiClient(baseUrl: 'https://test', client: server.client());
      expect(guest.photoHeaders(true), isNull);
    });

    test('로그인이 끝났다는 답이면 휴대폰의 로그인을 지운다. 로그아웃했으면 보내지 않는다', () async {
      final (:server, :api) = loggedIn();
      server.answers[postsKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        loginEndedText,
      );

      await expectLater(
        api.fetchMyPosts(1),
        throwsA(
          isA<ApiException>()
              .having((error) => error.statusCode, 'statusCode', 401)
              .having((error) => error.code, 'code', 'LOGIN_EXPIRED'),
        ),
      );
      await settle();
      expect(api.session.loggedIn, isFalse);

      // 로그아웃한 뒤에는 보내지 않고 같은 오류를 던진다
      await expectLater(
        api.fetchMyDay(),
        throwsA(
          isA<ApiException>().having(
            (error) => error.code,
            'code',
            'LOGIN_EXPIRED',
          ),
        ),
      );
      expect(server.received, [postsKey]);
    });

    test('내 기록의 JSON을 읽는다. 끼니와 나만 보기가 없는 글(배포 전의 서버)은 null과 false로 읽는다', () {
      final day = MyDay.fromJson(
        myDayJson(
          totalKcal: 500,
          grams: [60, 30, 15],
          percents: [48, 24, 27],
          countedCount: 1,
          aiCount: 1,
          meals: [
            myMealJson('점심', 500, [myItemJson(31, kcal: 500, shownBy: 'AI')]),
            myMealJson('저녁', 0, [
              myItemJson(32, note: '분석 중', photoHeld: true, privatePost: true),
            ]),
          ],
          compare: dayCompareJson(),
          targetName: '감량 목표',
          comp: {
            'kcal': 2321,
            'percent': 22,
            'bar': 22,
            'measuredLabel': '12월 7일',
          },
          bodyHint: null,
          hasBody: true,
        ),
      );
      expect(day.dayLabel, '12월 10일 (목)');
      expect(day.totalKcal, 500);
      expect([day.carbsG, day.proteinG, day.fatG], [60, 30, 15]);
      expect(
        [day.carbsPercent, day.proteinPercent, day.fatPercent],
        [48, 24, 27],
      );
      expect(day.meals.map((meal) => meal.label), ['점심', '저녁']);
      final held = day.meals[1].items.single;
      expect(held.kcal, isNull);
      expect(held.thumbnailPath, isNull);
      expect(held.photoHeld, isTrue);
      expect(held.note, '분석 중');
      expect(held.privatePost, isTrue);
      final compare = day.compare!;
      expect(compare.targetKcal, 2000);
      expect(compare.kcalLine, '목표까지 1,500 kcal 남았어요');
      expect(compare.macros[1].name, '단백질');
      expect(compare.macros[1].gramTarget, '109 g 이상');
      expect(compare.macros[2].gramTarget, isNull);
      expect(day.comp!.measuredLabel, '12월 7일');
      expect(day.bodyHint, isNull);

      final old = feedPostJson(7)
        ..remove('mealLabel')
        ..remove('privatePost');
      final card = FeedPost.fromJson(old);
      expect(card.mealLabel, isNull);
      expect(card.privatePost, isFalse);
      final detail = PostDetail.fromJson(confirmedPostJson());
      expect(detail.mealLabel, isNull);
      expect(detail.privatePost, isFalse);
    });
  });

  group('마이페이지의 탭', () {
    testWidgets(
      '탭 넷은 내 글, 내 기록, 몸, 계정 차례이고, 글자를 크게 해도 탭 이름이 흐려지지 않는다 (1.3배까지, 양옆 여백 8)',
      (tester) async {
        final (:server, :api) = loggedIn();
        await showMyPage(tester, api);
        // 400 폭 휴대폰에 글자 크기 2배. 시험의 글꼴은 글자와 빈칸이 모두 글자 크기만큼 넓어서 "내 기록"이 휴대폰보다 넓다
        // (휴대폰의 글꼴이면 360 폭에서도 1.3배가 들어간다)
        tester.view.physicalSize = const Size(400, 800);
        tester.platformDispatcher.textScaleFactorTestValue = 2;
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        await tester.pumpAndSettle();

        final labels = ['내 글', '내 기록', '몸', '계정'];
        var left = -1.0;
        for (final label in labels) {
          final finder = find.descendant(
            of: find.byType(TabBar),
            matching: find.text(label),
          );
          final paragraph = tester.renderObject<RenderParagraph>(finder);
          expect(paragraph.debugHasOverflowShader, isFalse, reason: label);
          expect(
            paragraph.textScaler.scale(16),
            closeTo(16 * 1.3, 0.01),
            reason: label,
          );
          expect(
            tester.getTopLeft(finder).dx,
            greaterThan(left),
            reason: label,
          );
          left = tester.getTopLeft(finder).dx;
        }
      },
    );

    testWidgets(
      '내 글: 나만 보기 글도 피드와 같은 카드로. 사진 왼쪽 아래에 나만 보기와 끼니, 비회원의 글에는 띠가 없다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          postsKey,
          feedPageJson([
            feedPostJson(12, meal: '저녁', privatePost: true),
            feedPostJson(11, meal: '점심'),
            feedPostJson(10),
          ], totalPages: 1),
        );
        server.answerJson(
          'GET /api/me/posts?page=2',
          feedPageJson([], page: 2),
        );
        await showMyPage(tester, api);

        for (final text in [
          '내 글',
          '내 기록',
          '몸',
          '계정',
          '찍먹러12',
          '나만 보기',
          '저녁',
          '점심',
        ]) {
          expect(find.text(text), findsOneWidget, reason: text);
        }
        expect(find.byType(FeedCard), findsNWidgets(3));
        expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);
        expect(authOf(server, postsKey), 'Bearer $token');
        // 서버는 나만 보기 글의 사진을 글쓴 회원에게만 보내므로, 그 사진만 로그인 값을 싣고 받는다
        final photos = photoHeadersByUrl(tester);
        expect(photos['https://test/images/thumb-12.jpg'], {
          'Authorization': 'Bearer $token',
        });
        expect(
          photos,
          containsPair('https://test/images/thumb-11.jpg', isNull),
        );
        expect(
          photos,
          containsPair('https://test/images/thumb-10.jpg', isNull),
        );
        // 내 기록은 탭을 열 때 받는다
        expect(server.received, isNot(contains(daysKey)));
      },
    );

    testWidgets('내 글이 없으면 웹과 같은 안내. 다른 탭에 갔다가 돌아오면 1쪽부터 다시 받아 새 글이 보인다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([]));
      final setActive = await showMyPage(tester, api);
      expect(
        find.text('아직 올린 사진이 없어요.\n로그인한 채 올린 사진이 여기에 모여요.'),
        findsOneWidget,
      );

      // 피드 탭에서 글을 올리고 돌아왔다
      server.answerJson(postsKey, feedPageJson([feedPostJson(30, meal: '야식')]));
      server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
      setActive(false);
      await tester.pumpAndSettle();
      setActive(true);
      await tester.pumpAndSettle();
      expect(server.received.where((key) => key == postsKey).length, 2);
      expect(find.text('야식'), findsOneWidget);
      expect(find.textContaining('아직 올린 사진이 없어요.'), findsNothing);
    });

    testWidgets('내 글을 받다 로그인이 끝났다는 답이면 로그인 칸과 안내로 바뀐다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answers[postsKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        loginEndedText,
      );
      await showMyPage(tester, api);

      expect(find.text('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);
      expect(find.text('로그인'), findsOneWidget);
      expect(find.text('내 기록'), findsNothing);
      expect(find.byType(SnackBar), findsNothing);
    });

    testWidgets(
      '내 기록: 칼로리 줄의 딱지는 글자를 크게 해도 한 번만 커진다 (WidgetSpan이 키운 것을 또 키우지 않는다, JM-144 PR 전 검토)',
      (tester) async {
        tester.platformDispatcher.textScaleFactorTestValue = 2;
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        final (:server, :api) = loggedIn();
        server.answerJson(postsKey, feedPageJson([]));
        server.answerJson(
          daysKey,
          myDayJson(
            totalKcal: 2000,
            countedCount: 1,
            meals: [
              myMealJson('점심', 2000, [
                myItemJson(31, kcal: 2000, shownBy: 'AI'),
              ]),
            ],
            compare: dayCompareJson(
              eaten: 2000,
              percent: 100,
              bar: 100,
              status: '알맞아요',
              kcalLine: null,
              lackLine: null,
            ),
            targetName: '감량 목표',
            bodyHint: null,
            hasBody: true,
          ),
        );
        await showMyPage(tester, api);
        await tester.tap(find.text('내 기록'));
        await tester.pumpAndSettle();

        expect(find.text('알맞아요'), findsOneWidget);
        expect(
          tester.renderObject<RenderParagraph>(find.text('알맞아요')).textScaler,
          TextScaler.noScaling,
        );
      },
    );

    testWidgets('내 기록: 몸 정보가 있으면 오늘을 권장량과 견준다 (웹의 내 기록과 같은 줄)', (tester) async {
      // 화면 읽기 프로그램이 읽는 글(막대의 "권장량의 N%")을 테스트에서도 만들게 한다
      final semantics = tester.ensureSemantics();
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([]));
      server.answerJson(
        daysKey,
        myDayJson(
          totalKcal: 500,
          grams: [60, 30, 15],
          percents: [48, 24, 27],
          countedCount: 1,
          aiCount: 1,
          meals: [
            myMealJson('점심', 500, [myItemJson(31, kcal: 500, shownBy: 'AI')]),
          ],
          compare: dayCompareJson(),
          targetName: '감량 목표',
          bodyHint: null,
          hasBody: true,
        ),
      );
      await showMyPage(tester, api);
      await openTab(tester, '내 기록');

      expect(authOf(server, daysKey), 'Bearer $token');
      // 1. 날짜 옮기기: 오늘이라 다음 날로 갈 수 없고 [오늘로]가 없다
      expect(find.text('12월 10일 (목) 오늘'), findsOneWidget);
      expect(find.text('← 전날'), findsOneWidget);
      final next = tester.widget<TextButton>(
        find.ancestor(
          of: find.text('다음 날 →'),
          matching: find.byType(TextButton),
        ),
      );
      expect(next.onPressed, isNull);
      expect(find.text('오늘로'), findsNothing);
      // 2. 칼로리 줄과 막대, 남은 칼로리
      expect(
        find.text('500 / 2,000 kcal 25%', findRichText: true),
        findsOneWidget,
      );
      expect(find.bySemanticsLabel('권장량의 25%'), findsOneWidget);
      expect(find.text('목표까지 1,500 kcal 남았어요'), findsOneWidget);
      // 3. 탄단지 줄 셋: 이름, g, 비율과 권장 범위, 권장 g (지방은 없다). 오늘이라 한 마디가 없다
      for (final text in ['탄수화물', '60 g', '단백질', '30 g', '지방', '15 g']) {
        expect(find.text(text), findsOneWidget, reason: text);
      }
      expect(find.text('48% (55 ~ 65%)', findRichText: true), findsOneWidget);
      expect(find.text('24% (10 ~ 22%)', findRichText: true), findsOneWidget);
      expect(find.text('27% (15 ~ 30%)', findRichText: true), findsOneWidget);
      expect(find.text('권장 130 g 이상'), findsOneWidget);
      expect(find.text('권장 109 g 이상'), findsOneWidget);
      expect(find.text('알맞아요'), findsNothing);
      expect(find.text('단백질이 지금까지 30 g, 권장 109 g까지 79 g 남았어요'), findsOneWidget);
      // 4. 안내: AI 값, 비율, 섭취기준. 몸 정보를 다 넣어 몸 정보 안내는 없다
      expect(
        find.text('AI 값 1개 포함. 확정하지 않은 글은 AI의 첫 답으로 더했어요.'),
        findsOneWidget,
      );
      expect(find.textContaining('2025 한국인 영양소 섭취기준'), findsOneWidget);
      expect(find.textContaining('몸 정보'), findsNothing);
      // 5. 끼니 묶음: 끼니 이름과 칼로리, 글 줄의 칼로리와 꼬리표, 끝 안내
      expect(find.text('점심  500 kcal', findRichText: true), findsOneWidget);
      expect(find.text('500 kcal'), findsOneWidget);
      expect(find.text('AI'), findsOneWidget);
      // 끝 안내는 웹과 같은 글이다 (JM-143부터 앱의 글 화면에도 "끼니와 날짜"가 있다)
      expect(
        find.text(
          '끼니와 먹은 날은 글 화면의 "끼니와 날짜"에서 고쳐요. 여럿이 함께 먹은 상은 올릴 때 "AI가 낸 후보를 보고 내가 확정할게요"를 골라 내 몫의 양으로 확정해 주세요.',
        ),
        findsOneWidget,
      );
      expect(find.textContaining('웹의 글 화면'), findsNothing);
      semantics.dispose();
    });

    testWidgets('내 기록: 전날로 가면 지난 날의 한 마디와 체성분 기준 줄, [오늘로]를 누르면 오늘', (
      tester,
    ) async {
      // 화면 읽기 프로그램이 읽는 글(막대의 "권장량의 N%")을 테스트에서도 만들게 한다
      final semantics = tester.ensureSemantics();
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([]));
      server.answerJson(daysKey, myDayJson());
      server.answerJson(
        '$daysKey?date=2026-12-09',
        myDayJson(
          day: '2026-12-09',
          dayLabel: '12월 9일 (수)',
          today: false,
          previousDay: '2026-12-08',
          nextDay: '2026-12-10',
          totalKcal: 1200,
          grams: [100, 70, 50],
          percents: [37, 26, 42],
          countedCount: 2,
          meals: [
            myMealJson('점심', 700, [myItemJson(41, kcal: 700, shownBy: 'REAL')]),
            myMealJson('저녁', 500, [
              myItemJson(42, kcal: 500, shownBy: 'REAL', privatePost: true),
            ]),
          ],
          compare: dayCompareJson(
            eaten: 1200,
            target: 2300,
            percent: 52,
            bar: 52,
            status: '적어요',
            kcalLine: null,
            lackLine: null,
            macros: [
              macroRowJson(
                '탄수화물',
                100,
                37,
                55,
                65,
                status: '적어요',
                gramTarget: '130 g 이상',
                lacking: true,
              ),
              macroRowJson(
                '단백질',
                70,
                26,
                7,
                20,
                status: '많아요',
                gramTarget: '55 g 이상',
              ),
              macroRowJson('지방', 50, 42, 15, 30, status: '많아요'),
            ],
          ),
          targetName: '권장량',
          comp: {
            'kcal': 2321,
            'percent': 52,
            'bar': 52,
            'measuredLabel': '12월 7일',
          },
          bodyHint: null,
          hasBody: true,
        ),
      );
      await showMyPage(tester, api);
      await openTab(tester, '내 기록');
      expect(
        find.text('이날 먹은 기록이 없어요.\n로그인한 채 사진을 올리면 먹은 날과 끼니로 여기에 모여요.'),
        findsOneWidget,
      );

      // 오늘의 다음 날은 누를 수 없어 화면 읽기 프로그램이 읽지 않는다 (웹의 aria-hidden)
      expect(find.text('다음 날 →'), findsOneWidget);
      expect(find.bySemanticsLabel('다음 날 →'), findsNothing);

      await tester.tap(find.text('← 전날'));
      await tester.pumpAndSettle();
      expect(server.received.last, '$daysKey?date=2026-12-09');
      expect(find.text('12월 9일 (수)'), findsOneWidget);
      expect(find.text('오늘로'), findsOneWidget);
      expect(find.bySemanticsLabel('다음 날 →'), findsOneWidget);
      // [오늘로]는 웹의 보통 링크처럼 밑줄이 있고, 날짜 줄의 링크는 없다
      TextDecoration? decorationOf(String text) {
        final link = tester.widget<TextButton>(
          find.ancestor(of: find.text(text), matching: find.byType(TextButton)),
        );
        return link.style?.textStyle
            ?.resolve(const <WidgetState>{})
            ?.decoration;
      }

      expect(decorationOf('오늘로'), TextDecoration.underline);
      expect(decorationOf('← 전날'), isNull);
      // 지난 날: 칼로리의 한 마디(적어요)와 탄단지의 한 마디, 모자란 g은 "부족해요"
      // 한 마디 꼬리표는 글 안에 얹은 위젯이라 줄의 글자로는 앞부분만 찾는다
      expect(
        find.textContaining('1,200 / 2,300 kcal 52%', findRichText: true),
        findsOneWidget,
      );
      expect(find.text('적어요'), findsNWidgets(2));
      expect(find.text('많아요'), findsNWidgets(2));
      expect(find.text('부족해요'), findsOneWidget);
      expect(
        find.text('체성분 기준 2,321 kcal의 52% (12월 7일 측정)', findRichText: true),
        findsOneWidget,
      );
      // 측정일은 글자만 작고 색은 줄과 같다 (웹의 <small>에는 색이 없다)
      final compLine = tester.widget<RichText>(
        find.text('체성분 기준 2,321 kcal의 52% (12월 7일 측정)', findRichText: true),
      );
      final measured = <TextStyle?>[];
      compLine.text.visitChildren((span) {
        if (span is TextSpan && span.text == ' (12월 7일 측정)') {
          measured.add(span.style);
        }
        return true;
      });
      expect(measured.single?.fontSize, 12);
      expect(measured.single?.color, isNull);
      expect(find.bySemanticsLabel('체성분 기준의 52%'), findsOneWidget);
      expect(find.text('REAL'), findsNWidgets(2));
      expect(find.text('나만 보기'), findsOneWidget);
      // 모두 확정한 값이라 AI 안내가 없다
      expect(find.textContaining('AI 값'), findsNothing);

      // 다음 날 → 는 이제 누를 수 있고, [오늘로]는 오늘을 받는다
      await tester.tap(find.text('오늘로'));
      await tester.pumpAndSettle();
      expect(server.received.last, daysKey);
      expect(find.text('12월 10일 (목) 오늘'), findsOneWidget);
      semantics.dispose();
    });

    testWidgets(
      '내 기록: 기록이 없는 날은 하루 권장량 한 줄과 몸 정보 링크. 링크는 마이페이지의 몸 탭으로 옮긴다 (JM-144)',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(postsKey, feedPageJson([]));
        server.answerJson(
          daysKey,
          myDayJson(
            compare: dayCompareJson(
              counted: false,
              eaten: 0,
              percent: 0,
              bar: 0,
              kcalLine: '목표까지 2,000 kcal 남았어요',
              lackLine: null,
            ),
            targetName: '권장량',
            comp: {
              'kcal': 2321,
              'percent': 0,
              'bar': 0,
              'measuredLabel': '12월 7일',
            },
            bodyHint: '키와 몸무게를 넣으면 내 몸에 맞춰져요.',
            hasBody: true,
          ),
        );
        await showMyPage(tester, api);
        await openTab(tester, '내 기록');

        expect(
          find.text('하루 권장량 2,000 kcal, 체성분 기준 2,321 kcal'),
          findsOneWidget,
        );
        expect(
          find.text('키와 몸무게를 넣으면 내 몸에 맞춰져요. 몸 정보 고치기', findRichText: true),
          findsOneWidget,
        );
        // 기록이 없는 날에는 합계 상자가 없다
        expect(find.textContaining('비율은 탄단지를'), findsNothing);

        // 몸 탭으로 옮겨 몸을 받는다 (전에는 앱 안의 브라우저로 웹의 몸 탭을 열었다)
        server.answerJson('GET /api/me/body', myBodyJson());
        await tester.tapOnText(find.textRange.ofSubstring('몸 정보 고치기'));
        await tester.pumpAndSettle();
        expect(server.received.last, 'GET /api/me/body');
        expect(find.text('무엇을 바라나요'), findsOneWidget);
        expect(find.text('하루 권장량 2,000 kcal, 체성분 기준 2,321 kcal'), findsNothing);
      },
    );

    testWidgets(
      '내 기록: 권장량이 없으면 큰 합계와 탄단지 세 칸. 더하지 못한 글, 가린 사진. 글을 누르면 상세, 돌아오면 다시 받는다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(postsKey, feedPageJson([]));
        server.answerJson(
          daysKey,
          myDayJson(
            totalKcal: 1200,
            grams: [150, 60, 35],
            percents: [52, 21, 27],
            countedCount: 3,
            aiCount: 2,
            uncountedCount: 1,
            meals: [
              myMealJson('아침', 300, [
                myItemJson(51, kcal: 300, shownBy: 'AI', privatePost: true),
              ]),
              myMealJson('점심', 900, [
                myItemJson(52, kcal: 500, shownBy: 'AI'),
                myItemJson(203, kcal: 400, shownBy: 'REAL'),
              ]),
              myMealJson('저녁', 0, [
                myItemJson(54, note: '분석 중', photoHeld: true),
              ]),
            ],
          ),
        );
        server.answerJson('GET /api/posts/203', confirmedPostJson());
        server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
        server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
        await showMyPage(tester, api);
        await openTab(tester, '내 기록');

        expect(find.text('1,200 kcal', findRichText: true), findsOneWidget);
        final photos = photoHeadersByUrl(tester);
        expect(photos['https://test/images/thumb-51.jpg'], {
          'Authorization': 'Bearer $token',
        });
        expect(
          photos,
          containsPair('https://test/images/thumb-52.jpg', isNull),
        );
        for (final text in ['150 g', '60 g', '35 g', '52%', '21%', '27%']) {
          expect(find.text(text), findsOneWidget, reason: text);
        }
        expect(
          find.text('AI 값 2개 포함. 확정하지 않은 글은 AI의 첫 답으로 더했어요.'),
          findsOneWidget,
        );
        expect(
          find.text('계산에 넣지 못한 글 1개 (분석 중이거나 음식으로 보지 않은 글)'),
          findsOneWidget,
        );
        // 권장량이 없으니 섭취기준 안내가 없고, 몸 정보를 넣으라는 안내와 링크가 있다
        expect(find.textContaining('2025 한국인 영양소 섭취기준'), findsNothing);
        expect(
          find.text(
            '몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요. 몸 정보 넣기',
            findRichText: true,
          ),
          findsOneWidget,
        );
        expect(find.text('아침  300 kcal', findRichText: true), findsOneWidget);
        expect(find.text('점심  900 kcal', findRichText: true), findsOneWidget);
        expect(find.text('저녁  0 kcal', findRichText: true), findsOneWidget);
        expect(find.text('AI'), findsNWidgets(2));
        expect(find.text('REAL'), findsOneWidget);
        expect(find.text('분석 중'), findsOneWidget);
        expect(find.text('검토 중'), findsOneWidget);
        expect(find.text('나만 보기'), findsOneWidget);

        // 글을 누르면 상세. 돌아오면 그날을 다시 받는다 (상세에서 확정하거나 지웠을 수 있다)
        final before = server.received.where((key) => key == daysKey).length;
        await tester.tap(find.text('400 kcal'));
        await tester.pumpAndSettle();
        expect(find.byType(PostDetailPage), findsOneWidget);
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(
          server.received.where((key) => key == daysKey).length,
          before + 1,
        );
      },
    );

    testWidgets('내 기록을 받지 못하면 안내와 [다시 시도]', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([]));
      await showMyPage(tester, api);
      await openTab(tester, '내 기록');
      expect(find.text('내 기록을 불러오지 못했어요.'), findsOneWidget);

      server.answerJson(daysKey, myDayJson());
      await tester.tap(find.text('다시 시도'));
      await tester.pumpAndSettle();
      expect(find.text('12월 10일 (목) 오늘'), findsOneWidget);
    });

    testWidgets('마이페이지 안에서 탭을 오가면 고른 탭을 조용히 다시 받는다 (내 기록에서 지운 글이 내 글에서도 빠지게)', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(
        postsKey,
        feedPageJson([feedPostJson(12), feedPostJson(11)]),
      );
      server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
      server.answerJson(daysKey, myDayJson());
      await showMyPage(tester, api);
      int count(String key) => server.received.where((k) => k == key).length;
      expect(count(postsKey), 1);

      await openTab(tester, '내 기록');
      expect(count(daysKey), 1);
      expect(count(postsKey), 1);

      // 내 기록에서 글 12를 열어 지웠다 (서버의 내 글 1쪽이 바뀐다)
      server.answerJson(postsKey, feedPageJson([feedPostJson(11)]));
      await openTab(tester, '내 글');
      expect(count(postsKey), 2);
      expect(find.text('찍먹러12'), findsNothing);
      expect(find.text('찍먹러11'), findsOneWidget);

      await openTab(tester, '내 기록');
      expect(count(daysKey), 2);
      // 계정 탭은 받을 것이 없고, 다른 두 탭도 다시 받지 않는다
      await openTab(tester, '계정');
      expect(count(postsKey), 2);
      expect(count(daysKey), 2);
    });

    testWidgets('내 글을 당긴 채 내 기록 탭으로 가면, 받지 못해도 내 기록 위에 알림을 띄우지 않는다', (
      tester,
    ) async {
      const failed = '새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.';
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([feedPostJson(12)]));
      server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
      server.answerJson(daysKey, myDayJson());
      await showMyPage(tester, api);

      // 당김 표시가 돌고 있어 다 끝나기를 기다리지 않고, 정한 만큼만 화면을 넘긴다
      final posts = Completer<http.Response>();
      server.held[postsKey] = posts.future;
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      await tester.tap(find.text('내 기록'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      posts.complete(http.Response('', 500));
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      expect(find.text(failed), findsNothing);
      expect(find.text('12월 10일 (목) 오늘'), findsOneWidget);
      await tester.pumpAndSettle();
    });

    testWidgets(
      '내 글: 멀리 내려 보다 다른 탭에 다녀오면 1쪽만 받아 합친다. 받아 둔 쪽과 보던 자리를 두고, 새 글은 맨 위에, 지운 글은 빠진다',
      (tester) async {
        final (:server, :api) = loggedIn();
        // from부터 to까지, 번호가 큰 글부터 (서버의 내 글은 번호가 큰 글부터 24개씩)
        List<Map<String, dynamic>> postsDown(int from, int to) {
          final result = <Map<String, dynamic>>[];
          for (var id = from; id >= to; id--) {
            result.add(feedPostJson(id));
          }
          return result;
        }

        server.answerJson(
          postsKey,
          feedPageJson(postsDown(60, 37), totalPages: 2, total: 48),
        );
        server.answerJson(
          'GET /api/me/posts?page=2',
          feedPageJson(postsDown(36, 13), page: 2, totalPages: 2, total: 48),
        );
        server.answerJson(
          'GET /api/me/posts?page=3',
          feedPageJson([], page: 3, totalPages: 2, total: 48),
        );
        final setActive = await showMyPage(tester, api);
        int count(String key) => server.received.where((k) => k == key).length;
        // 맨 아래까지 내린다 (2쪽과 빈 3쪽까지 받는다)
        await tester.drag(find.byType(ListView), const Offset(0, -20000));
        await tester.pumpAndSettle();
        expect(find.text('찍먹러13'), findsOneWidget);
        expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);
        expect(count('GET /api/me/posts?page=2'), 1);

        // 다른 탭에 간 사이 글 61을 올리고 글 50을 지웠다
        server.answerJson(
          postsKey,
          feedPageJson(
            [...postsDown(61, 51), ...postsDown(49, 37)],
            totalPages: 2,
            total: 48,
          ),
        );
        setActive(false);
        await tester.pumpAndSettle();
        setActive(true);
        await tester.pumpAndSettle();
        expect(count(postsKey), 2);
        // 받아 둔 2쪽을 다시 받지 않고, 보던 자리(맨 아래)가 그대로다
        expect(count('GET /api/me/posts?page=2'), 1);
        expect(find.text('찍먹러13'), findsOneWidget);

        // 맨 위로 올리면 새 글이 있고, 지운 글은 없다
        await tester.drag(find.byType(ListView), const Offset(0, 20000));
        await tester.pumpAndSettle();
        expect(find.text('찍먹러61'), findsOneWidget);
        expect(find.text('찍먹러50'), findsNothing);
        expect(find.text('찍먹러49'), findsOneWidget);
      },
    );

    testWidgets('내 글: 다음 쪽에 이미 받은 글이 다시 오면 한 번만 보인다. 당겨서 새로 고치면 1쪽부터 다시 받는다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      const page2 = 'GET /api/me/posts?page=2';
      server.answerJson(
        postsKey,
        feedPageJson([feedPostJson(12), feedPostJson(11)], totalPages: 2),
      );
      // 그사이 글 하나를 올려 쪽이 한 칸 밀렸다: 2쪽에 글 11이 다시 온다
      server.answerJson(
        page2,
        feedPageJson([feedPostJson(11), feedPostJson(10)], page: 2),
      );
      server.answerJson('GET /api/me/posts?page=3', feedPageJson([], page: 3));
      await showMyPage(tester, api);
      expect(find.byType(FeedCard), findsNWidgets(3));
      expect(find.text('찍먹러11'), findsOneWidget);

      // 당겨서 새로 고치면 1쪽으로 바꾸고 다음 쪽을 다시 받는다
      server.answerJson(
        postsKey,
        feedPageJson([feedPostJson(13), feedPostJson(12)], totalPages: 2),
      );
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pumpAndSettle();
      expect(server.received.where((key) => key == postsKey).length, 2);
      expect(server.received.where((key) => key == page2).length, 2);
      expect(find.byType(FeedCard), findsNWidgets(4));
      expect(find.text('찍먹러13'), findsOneWidget);
    });

    testWidgets('내 글: 연 글이 없는 글이었으면(다른 곳에서 지움) 돌아왔을 때 그 카드가 빠져 있다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(
        postsKey,
        feedPageJson([feedPostJson(12), feedPostJson(11)]),
      );
      server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
      // 로그인한 채 받은 404라 로그인을 다시 묻는다 (아직 쓸 수 있는 로그인)
      server.answerJson('GET /api/me', {'nickname': '회원시험'});
      await showMyPage(tester, api);

      await tester.tap(find.text('찍먹러12'));
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.text('찍먹러12'), findsNothing);
      expect(find.text('찍먹러11'), findsOneWidget);
      expect(api.session.loggedIn, isTrue);
    });

    testWidgets('내 글을 당겨서 새로 고치다 로그인이 끝났다는 답이면 "새로 고치지 못했어요" 없이 로그인 칸으로 바뀐다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([feedPostJson(12)]));
      server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
      await showMyPage(tester, api);

      server.answers[postsKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        loginEndedText,
      );
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pumpAndSettle();
      expect(find.text('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);
      expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsNothing);
    });

    testWidgets('내 기록: 날짜를 옮기다 로그인이 끝났다는 답이면 알림 없이 로그인 칸으로 바뀐다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(postsKey, feedPageJson([]));
      server.answerJson(daysKey, myDayJson());
      server.answers['$daysKey?date=2026-12-09'] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        loginEndedText,
      );
      await showMyPage(tester, api);
      await openTab(tester, '내 기록');

      await tester.tap(find.text('← 전날'));
      await tester.pumpAndSettle();
      expect(find.text('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);
      expect(find.text('내 기록을 불러오지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
    });

    testWidgets(
      '내 기록: 지난 날을 보다 돌아오면 그날을 다시 받는다. 날짜를 옮기는 중이면 옮겨 가던 날, 옮기지 못했으면 보던 날. [다음 날]은 하루 뒤',
      (tester) async {
        final (:server, :api) = loggedIn();
        const day9 = '$daysKey?date=2026-12-09';
        const day8 = '$daysKey?date=2026-12-08';
        const day7 = '$daysKey?date=2026-12-07';
        final day9Json = myDayJson(
          day: '2026-12-09',
          dayLabel: '12월 9일 (수)',
          today: false,
          previousDay: '2026-12-08',
          nextDay: '2026-12-10',
        );
        server.answerJson(postsKey, feedPageJson([]));
        server.answerJson(daysKey, myDayJson());
        server.answerJson(day9, day9Json);
        server.answerJson(
          day8,
          myDayJson(
            day: '2026-12-08',
            dayLabel: '12월 8일 (화)',
            today: false,
            previousDay: '2026-12-07',
            nextDay: '2026-12-09',
          ),
        );
        final setActive = await showMyPage(tester, api);
        await openTab(tester, '내 기록');
        int count(String key) => server.received.where((k) => k == key).length;
        Future<void> leaveAndComeBack() async {
          setActive(false);
          await tester.pump();
          setActive(true);
        }

        // 1. 전날로 갔다가 다른 탭에 다녀오면 그날(12월 9일)을 다시 받는다
        await tester.tap(find.text('← 전날'));
        await tester.pumpAndSettle();
        await leaveAndComeBack();
        await tester.pumpAndSettle();
        expect(count(day9), 2);
        expect(count(daysKey), 1);
        expect(find.text('12월 9일 (수)'), findsOneWidget);

        // 2. 12월 8일을 받는 중에 다른 탭에 다녀오면 12월 8일을 받는다. 늦게 온 앞의 답은 버린다
        final slow = Completer<http.Response>();
        server.held[day8] = slow.future;
        await tester.tap(find.text('← 전날'));
        await tester.pump();
        await leaveAndComeBack();
        await tester.pumpAndSettle();
        expect(count(day8), 2);
        expect(count(day9), 2);
        expect(find.text('12월 8일 (화)'), findsOneWidget);
        slow.complete(jsonResponse(day9Json));
        await tester.pumpAndSettle();
        expect(find.text('12월 8일 (화)'), findsOneWidget);

        // 3. 12월 7일로 옮기지 못했으면(서버 오류) 보던 12월 8일을 다시 받는다
        await tester.tap(find.text('← 전날'));
        await tester.pumpAndSettle();
        expect(count(day7), 1);
        expect(find.text('내 기록을 불러오지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
        await leaveAndComeBack();
        await tester.pumpAndSettle();
        expect(count(day7), 1);
        expect(count(day8), 3);

        // 4. [다음 날 →]은 하루 뒤(12월 9일)
        await tester.tap(find.text('다음 날 →'));
        await tester.pumpAndSettle();
        expect(server.received.last, day9);
        expect(find.text('12월 9일 (수)'), findsOneWidget);
      },
    );
  });

  group('카드와 상세의 끼니와 나만 보기', () {
    testWidgets('피드 카드: 회원의 글에는 끼니 띠, 비회원의 글에는 없다', (tester) async {
      final api = ApiClient(
        baseUrl: 'https://test',
        client: FakeServer().client(),
      );
      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: Row(
              children: [
                Expanded(
                  child: FeedCard(
                    post: FeedPost.fromJson(feedPostJson(1, meal: '간식')),
                    api: api,
                    onTap: () {},
                  ),
                ),
                Expanded(
                  child: FeedCard(
                    post: FeedPost.fromJson(feedPostJson(2)),
                    api: api,
                    onTap: () {},
                  ),
                ),
              ],
            ),
          ),
        ),
      );
      expect(find.text('간식'), findsOneWidget);
      expect(find.text('나만 보기'), findsNothing);
    });

    testWidgets(
      '나만 보기 글의 상세: 조회수 대신 나만 보기, 끼니. 좋아요와 댓글이 없고 앱 조회 기록을 보내지 않는다. 당기면 댓글도 묻고, 공개로 바뀌었으면 댓글 칸이 나온다',
      (tester) async {
        final (:server, :api) = loggedIn();
        final json = confirmedPostJson()
          ..['mine'] = true
          ..['mealLabel'] = '저녁'
          ..['privatePost'] = true;
        server.answerJson('GET /api/posts/203', json);
        // 서버는 나만 보기 글의 댓글과 앱 조회 기록에 404로 답한다 (정하지 않은 주소는 404)
        tester.view.physicalSize = const Size(800, 3000);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.reset);
        await tester.pumpWidget(
          MaterialApp(home: PostDetailPage(api: api, postId: 203)),
        );
        await tester.pumpAndSettle();

        expect(find.text('나만 보기'), findsOneWidget);
        expect(find.text('저녁'), findsOneWidget);
        expect(find.text('조회 11'), findsNothing);
        expect(photoHeadersByUrl(tester)['https://test/images/big-203.jpg'], {
          'Authorization': 'Bearer $token',
        });
        expect(find.byType(LikeButton), findsNothing);
        expect(find.byType(CommentSection), findsNothing);
        // 나만 보기 글은 조회수를 세지 않아 앱 조회 기록을 보내지 않는다 (보내면 서버가 404로 답한다)
        expect(
          server.received,
          isNot(contains('POST /api/posts/203/app-view')),
        );

        int comments() => server.received
            .where((key) => key == 'GET /api/posts/203/comments')
            .length;
        final before = comments();
        // 당겨서 새로 고칠 때와 같은 일을 한다 (RefreshIndicator의 show)
        // 댓글도 함께 묻는다 (그사이 공개로 바뀌었을 수 있다). 나만 보기 글이라 댓글이 404여도 알리지 않는다
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(
          server.received.where((key) => key == 'GET /api/posts/203').length,
          2,
        );
        expect(comments(), before + 1);
        expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsNothing);

        // 웹에서 공개로 바꿨다: 다시 당기면 조회수, 좋아요와 댓글 칸이 나온다
        server.answerJson(
          'GET /api/posts/203',
          confirmedPostJson()
            ..['mine'] = true
            ..['mealLabel'] = '저녁',
        );
        server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(find.text('조회 11'), findsOneWidget);
        expect(find.text('나만 보기'), findsNothing);
        expect(find.byType(LikeButton), findsOneWidget);
        expect(find.byType(CommentSection), findsOneWidget);
        expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsNothing);
      },
    );

    testWidgets(
      '나만 보기 글의 사진이 여러 장이면 넘겨 보는 장마다 로그인 값을 싣고 받는다. 공개로 바뀌면 싣지 않고 다시 받는다 (JM-152 검토)',
      (tester) async {
        final (:server, :api) = loggedIn();
        Map<String, dynamic> threePhotos(bool privatePost) {
          return confirmedPostJson()
            ..['mine'] = true
            ..['privatePost'] = privatePost
            ..['imagePaths'] = [
              '/images/big-203.jpg',
              '/images/big-203-2.jpg',
              '/images/big-203-3.jpg',
            ];
        }

        server.answerJson('GET /api/posts/203', threePhotos(true));
        tester.view.physicalSize = const Size(800, 3000);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.reset);
        await tester.pumpWidget(
          MaterialApp(home: PostDetailPage(api: api, postId: 203)),
        );
        await tester.pumpAndSettle();
        final login = {'Authorization': 'Bearer $token'};
        expect(
          photoHeadersByUrl(tester)['https://test/images/big-203.jpg'],
          login,
        );
        await tester.tap(find.text('›'));
        await tester.pumpAndSettle();
        expect(
          photoHeadersByUrl(tester)['https://test/images/big-203-2.jpg'],
          login,
        );

        // 웹에서 공개로 바꿨다: 당기면 같은 사진을 로그인 값 없이 다시 받는다 (보던 장은 그대로)
        server.answerJson('GET /api/posts/203', threePhotos(false));
        server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(find.text('2 / 3'), findsOneWidget);
        expect(
          photoHeadersByUrl(tester),
          containsPair('https://test/images/big-203-2.jpg', isNull),
        );
      },
    );

    testWidgets(
      '로그인한 채 글이 없다는 답(404)을 받으면 로그인을 서버에 다시 묻는다. 끝났으면 휴대폰의 로그인을 지운다',
      (tester) async {
        // 로그인이 끝난 회원이 자기 나만 보기 글을 열면, 서버는 손님으로 읽어 404로 답한다
        final (:server, :api) = loggedIn();
        server.answers['GET /api/me'] = errorResponse(
          401,
          'LOGIN_EXPIRED',
          loginEndedText,
        );
        await tester.pumpWidget(
          MaterialApp(home: PostDetailPage(api: api, postId: 203)),
        );
        await tester.pumpAndSettle();

        expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
        expect(authOf(server, 'GET /api/me'), 'Bearer $token');
        expect(api.session.loggedIn, isFalse);
      },
    );

    testWidgets('공개 글의 상세: 닉네임 줄에 끼니와 조회수, 좋아요와 댓글이 있다', (tester) async {
      final (:server, :api) = loggedIn();
      final json = confirmedPostJson()..['mealLabel'] = '점심';
      server.answerJson('GET /api/posts/203', json);
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
      tester.view.physicalSize = const Size(800, 3000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(
        MaterialApp(home: PostDetailPage(api: api, postId: 203)),
      );
      await tester.pumpAndSettle();

      expect(find.text('점심'), findsOneWidget);
      expect(find.text('조회 11'), findsOneWidget);
      expect(find.text('나만 보기'), findsNothing);
      expect(find.byType(LikeButton), findsOneWidget);
      expect(find.byType(CommentSection), findsOneWidget);

      // 웹에서 나만 보기로 바꿨다: 다시 당기면 좋아요와 댓글 칸이 없어지고, 댓글이 404여도 알리지 않는다
      server.answerJson(
        'GET /api/posts/203',
        confirmedPostJson()
          ..['mine'] = true
          ..['mealLabel'] = '점심'
          ..['privatePost'] = true,
      );
      server.answers.remove('GET /api/posts/203/comments');
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pumpAndSettle();
      expect(find.text('나만 보기'), findsOneWidget);
      expect(find.byType(LikeButton), findsNothing);
      expect(find.byType(CommentSection), findsNothing);
      expect(find.text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsNothing);
    });
  });
}
