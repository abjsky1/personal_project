import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/formats.dart';
import 'package:jjikmuk/comp_form_page.dart';
import 'package:jjikmuk/comp_sheet_page.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/my_body_tab.dart';
import 'package:jjikmuk/my_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 앱의 몸 탭을 본다 (JM-144): API, 권장량 상자의 문장, 칸의 값, 저장과 칸 문구, 지우기, 당겨서 새로 고침
// 문장과 문구는 서버가 웹과 같은 글자로 보낸다 (서버의 AppBodyApiTest, BodyScreensTest가 본다). 여기서는 앱이 받은 그대로 그리는지 본다
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final token = 'a' * 64;
  const postsKey = 'GET /api/me/posts?page=1';
  const bodyKey = 'GET /api/me/body';
  const saveKey = 'POST /api/me/body';
  const deleteKey = 'POST /api/me/body/delete';
  const blank = '한 칸 이상 넣어 주세요. 몸 정보를 모두 지우려면 아래의 "몸 정보 지우기"를 눌러 주세요.';
  // 저장한 몸 정보 (40세 남 173.4 cm 68 kg, 근력운동 주 2회 이상, 감량). 서버는 68.0을 68로 돌려준다
  const savedForm = {
    'sex': 'MALE',
    'birthYear': '1986',
    'heightCm': '173.4',
    'weightKg': '68',
    'strengthTraining': 'YES',
    'goal': 'LOSE',
  };

  const ended = '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.';
  // 저장한 몸 정보가 있는 회원의 몸 (savedForm, 감량 2,000 kcal)
  Map<String, dynamic> savedBodyJson({int kcal = 2000, String? notice}) {
    return myBodyJson(
      target: bodyTargetJson(kcal: kcal),
      nextHint: null,
      form: savedForm,
      hasBody: true,
      consentedOn: '2026년 12월 10일',
      notice: notice,
    );
  }

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 로그인한 API 연결과 가짜 서버. 마이페이지는 내 글 탭부터 받는다
  ({FakeServer server, ApiClient api}) loggedIn() {
    final server = FakeServer();
    server.answerJson(postsKey, feedPageJson([]));
    final api = ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: token, nickname: '회원시험'),
      ),
    );
    return (server: server, api: api);
  }

  // 그 열쇠로 마지막에 받은 요청
  http.Request lastRequest(FakeServer server, String key) {
    return server.requests[server.received.lastIndexOf(key)];
  }

  // 마이페이지를 띄우고 몸 탭을 연다 (화면을 세로로 길게 해서 몸 탭이 거의 다 보이게 한다)
  Future<void> showBodyTab(WidgetTester tester, ApiClient api) async {
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(home: MyPage(api: api)));
    await tester.pumpAndSettle();
    await tester.tap(find.text('몸'));
    await tester.pumpAndSettle();
  }

  // 보이는 글자로 찾는다. 몸 탭의 긴 글은 낱말 지키기(keepWords)로 보이지 않는 글자(U+2060)가 들어 있어 빼고 견준다
  String plain(String? text) {
    return (text ?? '').replaceAll('\u2060', '');
  }

  Finder shownText(String text) {
    return find.byWidgetPredicate(
      (widget) => widget is Text && plain(widget.data) == text,
    );
  }

  Finder shownContaining(String part) {
    return find.byWidgetPredicate(
      (widget) => widget is Text && plain(widget.data).contains(part),
    );
  }

  // 체성분 변화 그래프 묶음 (화면 읽기에 알리는 이름으로 찾는다. 그래프의 CustomPaint는 몸 정보의 칸과 단추도 써서 그것으로는 찾을 수 없다)
  Finder compCharts() {
    return find.byWidgetPredicate(
      (widget) =>
          widget is Semantics &&
          widget.properties.label == '체성분 변화 (최근 측정 8번까지)',
    );
  }

  // 여러 조각으로 된 글 (칼로리 줄, 체성분 안내와 링크)
  Finder shownRich(String text, {bool whole = true}) {
    return find.byWidgetPredicate((widget) {
      if (widget is! RichText) {
        return false;
      }
      final shown = plain(widget.text.toPlainText());
      return whole ? shown == text : shown.contains(text);
    });
  }

  // 이름표로 찾은 입력 칸 (출생 연도, 키 (cm), 몸무게 (kg))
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

  // 고르는 묶음마다 고른 값 (성별, 하루를 어떻게 보내나요, 운동, 근력운동, 목표 차례)
  List<String?> picked(WidgetTester tester) {
    return tester
        .widgetList<RadioGroup<String>>(find.byType(RadioGroup<String>))
        .map((group) => group.groupValue)
        .toList();
  }

  Future<void> tapShown(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  // 위에서부터의 자리 (화면에 보이는 차례를 견준다)
  double topOf(WidgetTester tester, Finder finder) {
    return tester.getTopLeft(finder).dy;
  }

  // 마이페이지 위 탭 막대의 탭 (같은 글자가 탭 안에도 있을 수 있어 탭 막대 안에서 찾는다)
  Finder tabLabel(String text) {
    return find.descendant(of: find.byType(TabBar), matching: find.text(text));
  }

  // 마이페이지의 탭 상태 (지금 고른 탭과 옆으로 넘기는 정도)
  TabController tabsOf(WidgetTester tester) {
    return DefaultTabController.of(tester.element(find.byType(TabBarView)));
  }

  // 마이페이지의 탭 화면(TabBarView 안의 PageView)이 움직일 때마다 그 자리를 적는다 (JM-147 PR 전 검토)
  // 몸 탭의 목록만 움직여야 하는 곳에서 비어 있어야 한다 (탭 화면이 잠깐 끌려갔다 돌아와도 적힌다)
  // 체성분 화면이 위에 덮여 있을 때도 부르므로 가려진 마이페이지에서도 찾는다 (skipOffstage)
  List<double> watchTabPages(WidgetTester tester) {
    final moves = <double>[];
    final position = tester
        .state<ScrollableState>(
          find
              .descendant(
                of: find.byType(TabBarView, skipOffstage: false),
                matching: find.byType(Scrollable, skipOffstage: false),
                skipOffstage: false,
              )
              .first,
        )
        .position;
    void record() => moves.add(position.pixels);
    position.addListener(record);
    addTearDown(() => position.removeListener(record));
    return moves;
  }

  // 보통 휴대폰 크기(400 x 800)로 몸 탭을 열고 [저장]이 보이게 내린다 (맨 위의 상자와 알림은 화면 밖)
  Future<void> showScrolledToSave(WidgetTester tester, ApiClient api) async {
    tester.view.physicalSize = const Size(400, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(home: MyPage(api: api)));
    await tester.pumpAndSettle();
    await tester.tap(find.text('몸'));
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(
      shownText('저장'),
      200,
      scrollable: find
          .descendant(
            of: find.byType(MyBodyTab),
            matching: find.byType(Scrollable),
          )
          .first,
    );
    await tester.pumpAndSettle();
    expect(
      shownRich('하루 2,000 kcal', whole: false).hitTestable(),
      findsNothing,
    );
  }

  // 칸 검사에 걸린 저장의 답 (칸 이름과 문구의 짝들)
  http.Response fieldErrorsResponse(List<List<String>> errors) {
    return errorResponse(
      400,
      'INVALID_REQUEST',
      '요청 내용이 올바르지 않습니다.',
      fieldErrors: [
        for (final error in errors) {'field': error[0], 'message': error[1]},
      ],
    );
  }

  // 그 마디 아래의 마디 수 (화면 읽기 프로그램의 묶음 안에 무엇이 들어 있는지)
  int descendantsOf(SemanticsNode node) {
    var count = 0;
    node.visitChildren((child) {
      count += 1 + descendantsOf(child);
      return true;
    });
    return count;
  }

  group('API', () {
    test('몸을 받고, 저장하고, 지울 때 로그인 값을 싣는다. 저장은 칸의 값과 동의를 JSON으로 보낸다', () async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, myBodyJson());
      server.answerJson(
        saveKey,
        myBodyJson(
          target: bodyTargetJson(),
          nextHint: null,
          form: savedForm,
          hasBody: true,
          consentedOn: '2026년 12월 14일',
          notice: '몸 정보를 저장했어요.',
        ),
      );
      server.answerJson(deleteKey, myBodyJson(notice: '몸 정보를 지웠어요.'));

      final body = await api.fetchBody();
      expect(body.target, isNull);
      expect(body.hasBody, isFalse);
      expect(body.choices.goal.map((choice) => choice.label), [
        '건강 유지',
        '감량',
        '근육 늘리기',
      ]);
      expect(
        lastRequest(server, bodyKey).headers['Authorization'],
        'Bearer $token',
      );

      final saved = await api.saveBody(
        const BodyValues(sex: 'MALE', birthYear: '1986', heightCm: ''),
        consent: true,
      );
      expect(saved.notice, '몸 정보를 저장했어요.');
      expect(saved.target!.kcal, 2000);
      expect(saved.form.weightKg, '68');
      final save = lastRequest(server, saveKey);
      expect(save.headers['Authorization'], 'Bearer $token');
      expect(save.headers['Content-Type'], startsWith('application/json'));
      // 고르지 않은 칸은 null, 글자 칸은 쓴 그대로 (빈 칸은 빈 글자. 서버가 웹처럼 비운 칸으로 본다)
      expect(jsonDecode(save.body), {
        'sex': 'MALE',
        'birthYear': '1986',
        'heightCm': '',
        'weightKg': null,
        'workStyle': null,
        'exerciseBand': null,
        'strengthTraining': null,
        'goal': null,
        'consent': true,
      });

      final deleted = await api.deleteBody();
      expect(deleted.notice, '몸 정보를 지웠어요.');
      final delete = lastRequest(server, deleteKey);
      expect(delete.headers['Authorization'], 'Bearer $token');
      expect(delete.body, isEmpty);
    });

    test('로그인이 끝났다는 답이면 휴대폰의 로그인을 지운다', () async {
      final (:server, :api) = loggedIn();
      server.answers[saveKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      await expectLater(
        api.saveBody(const BodyValues(sex: 'MALE'), consent: true),
        throwsA(
          isA<ApiException>().having((e) => e.statusCode, 'statusCode', 401),
        ),
      );
      await Future<void>.delayed(Duration.zero);
      expect(api.session.loggedIn, isFalse);
    });
  });

  test('bodyFailureText: 회원 기능이 없는 서버, 서버의 문구, 문구 없는 실패, 끊긴 연결', () {
    final cases = <(Object, bool, String)>[
      (
        ApiException(404, 'NOT_FOUND'),
        false,
        '지금은 몸 정보를 저장할 수 없어요. 잠시 뒤에 다시 시도해 주세요.',
      ),
      (
        ApiException(404, 'NOT_FOUND'),
        true,
        '지금은 몸 정보를 지울 수 없어요. 잠시 뒤에 다시 시도해 주세요.',
      ),
      (
        ApiException(503, 'BUSY', message: '잠시 뒤에 다시 시도해 주세요.'),
        false,
        '잠시 뒤에 다시 시도해 주세요.',
      ),
      (ApiException(500, null), false, '몸 정보를 저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.'),
      (ApiException(500, null), true, '몸 정보를 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.'),
      (Exception('끊김'), false, '몸 정보를 저장하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'),
      (Exception('끊김'), true, '몸 정보를 지우지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'),
    ];
    for (final (error, deleting, text) in cases) {
      expect(
        bodyFailureText(error, deleting: deleting),
        text,
        reason: '$error $deleting',
      );
    }
  });

  group('몸 탭', () {
    testWidgets(
      '몸 정보가 없으면: 아직 권장량이 없어요, 넣으라는 안내, 웹과 같은 빈 칸과 고르는 칸, 동의 칸. 지우기 칸은 없다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, myBodyJson());
        await showBodyTab(tester, api);

        expect(
          lastRequest(server, bodyKey).headers['Authorization'],
          'Bearer $token',
        );
        for (final text in [
          '아직 권장량이 없어요',
          '몸 정보를 넣으면 하루 권장량과 견줘 볼 수 있어요.',
          '건강한 성인의 기준이며, 의료나 영양 상담을 대신하지 않아요. 임신 중이거나 수유 중, 질환으로 식사를 조절하고 있다면 이 값을 쓰지 말아 주세요.',
          '몸 정보',
          '모든 칸을 비워 둘 수 있어요. 넣은 만큼 권장량이 맞춰져요. 나만 보고, 다른 회원에게도 운영자 화면에도 나오지 않아요.',
          '성별',
          '남자',
          '여자',
          '출생 연도',
          '1906 ~ 2012. 섭취기준의 연령 구간을 고르는 데만 써요. 권장량은 19세 이상부터 나와요.',
          '키 (cm)',
          '몸무게 (kg)',
          '활동',
          '하루를 어떻게 보내나요',
          '하루 대부분 앉아서 지내요',
          '하루 대부분 서서 움직이거나 몸을 쓰는 일을 해요',
          '빠르게 걷기 이상의 운동',
          '거의 안 해요',
          '주 150분 미만',
          '주 150 ~ 300분',
          '주 300분 넘게',
          '근력운동을 주 2회 이상 하나요',
          '네',
          '아니요',
          '근력운동은 칼로리에는 쓰지 않고, 목표가 근육 늘리기나 감량일 때 단백질에 써요.',
          '목표',
          '무엇을 바라나요',
          '건강 유지',
          '감량',
          '근육 늘리기',
          '고르지 않으면 건강 유지예요. 감량은 하루 500 kcal를 덜고(1,200 kcal 아래로는 줄이지 않아요), 근육 늘리기는 칼로리는 그대로 두고 단백질을 늘려요. 키와 몸무게를 넣어야 반영돼요.',
          '몸 정보(성별, 출생 연도, 키, 몸무게, 활동, 목표)를 내 하루 권장량을 계산하는 데 쓰는 것에 동의해요. (필수)',
          '찍먹 서버에만 저장하고 AI에는 보내지 않아요. 아래의 "몸 정보 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
          '저장',
          '체성분',
        ]) {
          expect(shownText(text), findsOneWidget, reason: text);
        }
        // 칸은 비어 있고 고른 것도 없다. 칸 안의 흐린 글자는 웹의 placeholder와 같다
        for (final label in ['출생 연도', '키 (cm)', '몸무게 (kg)']) {
          expect(textOf(tester, label), isEmpty, reason: label);
        }
        for (final hint in ['예: 1990', '예: 170.5', '예: 65.2']) {
          expect(shownText(hint), findsOneWidget, reason: hint);
        }
        expect(picked(tester), [null, null, null, null, null]);
        expect(find.byType(CheckboxListTile), findsOneWidget);
        // 지우기 칸이 없다 (웹과 같다)
        expect(shownText('몸 정보 지우기'), findsNothing);
        expect(find.widgetWithText(OutlinedButton, '몸 정보 지우기'), findsNothing);
      },
    );

    testWidgets(
      '권장량이 있으면 받은 문장을 그대로: 칼로리와 목표, 두 줄, 구한 법, 목표의 문구, 체성분 기준 줄. 칸에는 저장한 값',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          bodyKey,
          myBodyJson(
            target: bodyTargetJson(
              hints: const [
                '2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(저활동적)을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요.',
                '몸무게는 12월 11일 체성분 측정의 69.0 kg을 넣었어요. 몸 정보에 넣은 몸무게(68.0 kg)보다 최근이라서예요.',
              ],
              comp: {
                'kcal': 1896,
                'hint': '12월 11일 측정의 기초대사량 1,580 kcal(결과지의 값)에 활동(저활동적)의 PAL 1.5를 곱했어요. 감량으로 474 kcal를 줄였어요. 근육이 많으면 높게, 체지방이 많으면 낮게 나와요. 위의 권장량이 기준이고, 이 값은 내 체성분으로 본 참고 값이에요.',
              },
            ),
            nextHint: null,
            form: savedForm,
            hasBody: true,
            consentedOn: '2026년 12월 10일',
            weightCompHint: '권장량에는 더 최근인 12월 11일 체성분 측정의 체중(69.0 kg)을 넣고 있어요. 몸무게를 새로 넣어 저장하면 그 값을 써요.',
            hasComps: true,
          ),
        );
        await showBodyTab(tester, api);

        // 칼로리 숫자는 크게, 목표는 칼로리 옆의 알약 (목표 칸의 "감량"과 둘)
        expect(shownRich('하루 2,000 kcal', whole: false), findsOneWidget);
        expect(shownText('감량'), findsNWidgets(2));
        for (final text in [
          '단백질 109 g 이상, 탄수화물 130 g 이상',
          '에너지 비율: 탄수화물 50 ~ 65%, 단백질 10 ~ 22%, 지방 15 ~ 30%',
          '2025 한국인 영양소 섭취기준의 식에 내 나이, 키, 몸무게와 활동(저활동적)을 넣었어요. 섭취기준처럼 100 kcal 단위로 버려요.',
          '몸무게는 12월 11일 체성분 측정의 69.0 kg을 넣었어요. 몸 정보에 넣은 몸무게(68.0 kg)보다 최근이라서예요.',
          '감량: 유지 칼로리 2,500 kcal에서 500 kcal 줄였어요.',
          '12월 11일 측정의 기초대사량 1,580 kcal(결과지의 값)에 활동(저활동적)의 PAL 1.5를 곱했어요. 감량으로 474 kcal를 줄였어요. 근육이 많으면 높게, 체지방이 많으면 낮게 나와요. 위의 권장량이 기준이고, 이 값은 내 체성분으로 본 참고 값이에요.',
          '권장량에는 더 최근인 12월 11일 체성분 측정의 체중(69.0 kg)을 넣고 있어요. 몸무게를 새로 넣어 저장하면 그 값을 써요.',
          '2026년 12월 10일에 몸 정보에 동의했어요.',
          '넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요. 체성분 측정은 따로 동의했으니 위의 "체성분 모두 지우기"로 따로 지워요.',
        ]) {
          expect(shownText(text), findsOneWidget, reason: text);
        }
        expect(shownRich('체성분 기준 하루 1,896 kcal'), findsOneWidget);
        // 권장량이 있으니 "아직 권장량이 없어요"가 없고, 다 넣어 다음 안내도 없다 (체성분 칸의 안내는 늘 있다)
        expect(shownText('아직 권장량이 없어요'), findsNothing);
        expect(
          find.byWidgetPredicate(
            (widget) =>
                widget is Text &&
                plain(widget.data).contains('넣으면') &&
                !plain(widget.data).startsWith('인바디 같은 체성분'),
          ),
          findsNothing,
        );
        // 상자의 차례: 칼로리, 두 줄, 구한 법, 목표의 문구, 체성분 기준 줄, 건강한 성인의 기준
        final order = [
          shownRich('하루 2,000 kcal', whole: false),
          shownText('단백질 109 g 이상, 탄수화물 130 g 이상'),
          shownContaining('2025 한국인 영양소 섭취기준의 식에'),
          shownText('감량: 유지 칼로리 2,500 kcal에서 500 kcal 줄였어요.'),
          shownRich('체성분 기준 하루 1,896 kcal'),
          shownContaining('건강한 성인의 기준이며'),
        ].map((finder) => topOf(tester, finder)).toList();
        expect(order, [...order]..sort());

        // 칸에는 저장한 값 (몸무게는 서버가 준 68), 동의 칸 대신 동의한 날, 지우기 칸
        expect(textOf(tester, '출생 연도'), '1986');
        expect(textOf(tester, '키 (cm)'), '173.4');
        expect(textOf(tester, '몸무게 (kg)'), '68');
        expect(picked(tester), ['MALE', null, null, 'YES', 'LOSE']);
        expect(find.byType(CheckboxListTile), findsNothing);
        expect(shownText('몸 정보 지우기'), findsNWidgets(2));
      },
    );

    testWidgets(
      '저장: 칸에 넣은 그대로와 동의를 보내고, 받은 몸으로 상자와 칸을 다시 그리고 맨 위에 알림. 동의 칸은 동의한 날로',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, myBodyJson());
        server.answerJson(
          saveKey,
          myBodyJson(
            target: bodyTargetJson(),
            nextHint: null,
            form: savedForm,
            hasBody: true,
            consentedOn: '2026년 12월 14일',
            notice: '몸 정보를 저장했어요.',
          ),
        );
        await showBodyTab(tester, api);

        await tapShown(tester, shownText('남자'));
        await tester.enterText(field('출생 연도'), '1986');
        await tester.enterText(field('키 (cm)'), '173.4');
        await tester.enterText(field('몸무게 (kg)'), '68.0');
        await tapShown(tester, shownText('네'));
        await tapShown(tester, shownText('감량'));
        await tapShown(tester, find.byType(CheckboxListTile));
        expect(picked(tester), ['MALE', null, null, 'YES', 'LOSE']);
        await tapShown(tester, shownText('저장'));

        expect(jsonDecode(lastRequest(server, saveKey).body), {
          'sex': 'MALE',
          'birthYear': '1986',
          'heightCm': '173.4',
          'weightKg': '68.0',
          'workStyle': null,
          'exerciseBand': null,
          'strengthTraining': 'YES',
          'goal': 'LOSE',
          'consent': true,
        });
        // 맨 위에 알림, 상자에 권장량, 칸에는 서버가 돌려준 값 (68.0은 68), 동의 칸 대신 동의한 날과 지우기 칸
        expect(shownText('몸 정보를 저장했어요.'), findsOneWidget);
        expect(
          topOf(tester, shownText('몸 정보를 저장했어요.')),
          lessThan(topOf(tester, shownRich('하루 2,000 kcal', whole: false))),
        );
        expect(textOf(tester, '몸무게 (kg)'), '68');
        expect(shownText('2026년 12월 14일에 몸 정보에 동의했어요.'), findsOneWidget);
        expect(find.byType(CheckboxListTile), findsNothing);
        expect(shownText('몸 정보 지우기'), findsNWidgets(2));

        // 몸 정보가 있으면 동의를 보내지 않는다 (서버도 다시 묻지 않는다). 다시 저장하는 동안에는 알림을 지운다
        final held = Completer<http.Response>();
        server.held[saveKey] = held.future;
        await tester.tap(shownText('저장'));
        await tester.pump();
        expect(shownText('저장하는 중…'), findsOneWidget);
        expect(shownText('몸 정보를 저장했어요.'), findsNothing);
        // 저장하는 동안 지우기 단추와 체성분의 [직접 입력]도 막는다
        for (final text in ['몸 정보 지우기', '직접 입력']) {
          expect(
            tester
                .widget<OutlinedButton>(
                  find.widgetWithText(OutlinedButton, text),
                )
                .onPressed,
            isNull,
            reason: text,
          );
        }
        held.complete(
          jsonResponse(
            myBodyJson(
              target: bodyTargetJson(),
              nextHint: null,
              form: savedForm,
              hasBody: true,
              consentedOn: '2026년 12월 14일',
              notice: '몸 정보를 저장했어요.',
            ),
          ),
        );
        await tester.pumpAndSettle();
        expect(
          jsonDecode(lastRequest(server, saveKey).body)['consent'],
          isFalse,
        );
        expect(shownText('몸 정보를 저장했어요.'), findsOneWidget);
      },
    );

    testWidgets(
      '칸 문구: 빈 폼은 폼 맨 위에, 칸마다는 그 칸 아래에, 처음 저장의 동의는 동의 칸 아래에. 쓴 것은 그대로 둔다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, myBodyJson());
        await showBodyTab(tester, api);

        // 1. 모든 칸이 빈 폼: 폼 전체의 문구가 "몸 정보" 제목 위에
        server.answers[saveKey] = errorResponse(
          400,
          'INVALID_REQUEST',
          '요청 내용이 올바르지 않습니다.',
          fieldErrors: [
            {'field': 'form', 'message': blank},
          ],
        );
        await tapShown(tester, shownText('저장'));
        expect(shownText(blank), findsOneWidget);
        expect(
          topOf(tester, shownText(blank)),
          lessThan(topOf(tester, shownText('몸 정보'))),
        );
        expect(
          topOf(tester, shownText(blank)),
          greaterThan(topOf(tester, shownText('아직 권장량이 없어요'))),
        );

        // 2. 칸마다: 그 칸의 안내 아래에. 쓴 것은 그대로
        server.answers[saveKey] = errorResponse(
          400,
          'INVALID_REQUEST',
          '요청 내용이 올바르지 않습니다.',
          fieldErrors: [
            {
              'field': 'birthYear',
              'message': '출생 연도는 1906 ~ 2012 사이의 네 자리 숫자로 적어 주세요.',
            },
            {
              'field': 'heightCm',
              'message': '키는 100 ~ 230 cm 사이로, 소수 첫째 자리까지 적어 주세요.',
            },
          ],
        );
        await tester.enterText(field('출생 연도'), '2020');
        // 칸은 웹처럼 5자까지라, 범위 밖의 값으로 서버의 문구를 받는다
        await tester.enterText(field('키 (cm)'), '99.9');
        await tapShown(tester, shownText('저장'));
        expect(shownText(blank), findsNothing);
        final yearError = shownText('출생 연도는 1906 ~ 2012 사이의 네 자리 숫자로 적어 주세요.');
        final heightError = shownText(
          '키는 100 ~ 230 cm 사이로, 소수 첫째 자리까지 적어 주세요.',
        );
        expect(yearError, findsOneWidget);
        expect(heightError, findsOneWidget);
        expect(
          topOf(tester, yearError),
          greaterThan(topOf(tester, shownContaining('1906 ~ 2012. 섭취기준의'))),
        );
        expect(
          topOf(tester, yearError),
          lessThan(topOf(tester, shownText('키 (cm)'))),
        );
        expect(
          topOf(tester, heightError),
          greaterThan(topOf(tester, field('키 (cm)'))),
        );
        expect(
          topOf(tester, heightError),
          lessThan(topOf(tester, shownText('활동'))),
        );
        expect(textOf(tester, '출생 연도'), '2020');
        expect(textOf(tester, '키 (cm)'), '99.9');

        // 3. 처음 저장인데 동의하지 않았다: 동의 칸의 안내 아래에
        server.answers[saveKey] = errorResponse(
          400,
          'INVALID_REQUEST',
          '요청 내용이 올바르지 않습니다.',
          fieldErrors: [
            {'field': 'consent', 'message': '몸 정보를 저장하려면 동의가 필요해요.'},
          ],
        );
        await tapShown(tester, shownText('저장'));
        final consentError = shownText('몸 정보를 저장하려면 동의가 필요해요.');
        expect(consentError, findsOneWidget);
        expect(yearError, findsNothing);
        expect(
          topOf(tester, consentError),
          greaterThan(topOf(tester, shownContaining('찍먹 서버에만 저장하고'))),
        );
        expect(
          topOf(tester, consentError),
          lessThan(topOf(tester, shownText('저장'))),
        );
        expect(
          jsonDecode(lastRequest(server, saveKey).body)['consent'],
          isFalse,
        );
      },
    );

    testWidgets('몸 정보가 있다고 받았는데 그사이 지워져 서버가 동의를 물으면 동의 칸이 다시 보이고, 동의하면 보낸다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(
        bodyKey,
        myBodyJson(
          target: bodyTargetJson(),
          nextHint: null,
          form: savedForm,
          hasBody: true,
          consentedOn: '2026년 12월 10일',
        ),
      );
      await showBodyTab(tester, api);
      expect(find.byType(CheckboxListTile), findsNothing);

      server.answers[saveKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '요청 내용이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'consent', 'message': '몸 정보를 저장하려면 동의가 필요해요.'},
        ],
      );
      await tapShown(tester, shownText('저장'));
      expect(shownText('몸 정보를 저장하려면 동의가 필요해요.'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsOneWidget);
      expect(shownText('2026년 12월 10일에 몸 정보에 동의했어요.'), findsNothing);

      server.answerJson(
        saveKey,
        myBodyJson(
          target: bodyTargetJson(),
          nextHint: null,
          form: savedForm,
          hasBody: true,
          consentedOn: '2026년 12월 14일',
          notice: '몸 정보를 저장했어요.',
        ),
      );
      await tapShown(tester, find.byType(CheckboxListTile));
      await tapShown(tester, shownText('저장'));
      expect(jsonDecode(lastRequest(server, saveKey).body)['consent'], isTrue);
      expect(shownText('몸 정보를 저장했어요.'), findsOneWidget);
      expect(shownText('2026년 12월 14일에 몸 정보에 동의했어요.'), findsOneWidget);
    });

    testWidgets('저장하지 못하면 [저장] 아래에 문구: 서버의 실패와 끊긴 연결. 쓴 것은 그대로', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, myBodyJson());
      await showBodyTab(tester, api);
      await tester.enterText(field('키 (cm)'), '170.5');

      server.answers[saveKey] = http.Response('', 500);
      await tapShown(tester, shownText('저장'));
      const failed = '몸 정보를 저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
      expect(shownText(failed), findsOneWidget);
      expect(
        topOf(tester, shownText(failed)),
        greaterThan(topOf(tester, shownText('저장'))),
      );

      server.cutAfterBytes = 0;
      await tapShown(tester, shownText('저장'));
      expect(shownText(failed), findsNothing);
      expect(
        shownText('몸 정보를 저장하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'),
        findsOneWidget,
      );
      expect(textOf(tester, '키 (cm)'), '170.5');
    });

    testWidgets('저장하다 로그인이 끝났으면 마이페이지가 로그인 칸으로 바뀐다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, myBodyJson());
      server.answers[saveKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      await showBodyTab(tester, api);
      await tapShown(tester, shownText('저장'));

      expect(api.session.loggedIn, isFalse);
      expect(shownText('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);
      expect(shownText('아이디'), findsOneWidget);
      expect(shownText('몸'), findsNothing);
    });

    testWidgets('지우기: 묻지 않고 바로 지운다. 지우면 빈 칸과 맨 위의 알림, 동의 칸이 다시 보이고 지우기 칸은 없다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(
        bodyKey,
        myBodyJson(
          target: bodyTargetJson(),
          nextHint: null,
          form: savedForm,
          hasBody: true,
          consentedOn: '2026년 12월 10일',
        ),
      );
      await showBodyTab(tester, api);
      // 체성분 측정이 없으면 따로 지운다는 말이 없다
      expect(
        shownText('넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요.'),
        findsOneWidget,
      );

      // 1. 지우지 못하면 단추 아래에 문구
      server.cutAfterBytes = 0;
      await tapShown(tester, find.widgetWithText(OutlinedButton, '몸 정보 지우기'));
      expect(
        shownText('몸 정보를 지우지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'),
        findsOneWidget,
      );
      expect(textOf(tester, '출생 연도'), '1986');

      // 2. 지운다
      server.answerJson(deleteKey, myBodyJson(notice: '몸 정보를 지웠어요.'));
      await tapShown(tester, find.widgetWithText(OutlinedButton, '몸 정보 지우기'));
      expect(server.received.where((key) => key == deleteKey), hasLength(1));
      expect(
        lastRequest(server, deleteKey).headers['Authorization'],
        'Bearer $token',
      );
      expect(shownText('몸 정보를 지웠어요.'), findsOneWidget);
      expect(shownText('아직 권장량이 없어요'), findsOneWidget);
      expect(textOf(tester, '출생 연도'), isEmpty);
      expect(textOf(tester, '몸무게 (kg)'), isEmpty);
      expect(picked(tester), [null, null, null, null, null]);
      expect(find.byType(CheckboxListTile), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, '몸 정보 지우기'), findsNothing);
    });

    testWidgets(
      '처음 받지 못하면 가운데 안내와 [다시 시도]. 당기면 새로 받되, 칸에 쓰던 것이 있으면 칸은 그대로 두고 상자만 바꾼다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answers[bodyKey] = http.Response('', 500);
        await showBodyTab(tester, api);
        expect(shownText('몸 정보를 불러오지 못했어요.'), findsOneWidget);

        Map<String, dynamic> saved(Map<String, String> form, int kcal) {
          return myBodyJson(
            target: bodyTargetJson(kcal: kcal),
            nextHint: null,
            form: form,
            hasBody: true,
            consentedOn: '2026년 12월 10일',
          );
        }

        server.answerJson(bodyKey, saved(savedForm, 2000));
        await tester.tap(shownText('다시 시도'));
        await tester.pumpAndSettle();
        expect(textOf(tester, '키 (cm)'), '173.4');

        // 웹에서 키를 175로 고쳐 권장량이 2,100이 됐다. 앱에서는 키 칸에 180을 쓰던 중에 당긴다
        final fromWeb = {...savedForm, 'heightCm': '175'};
        server.answerJson(bodyKey, saved(fromWeb, 2100));
        await tester.enterText(field('키 (cm)'), '180');
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(server.received.where((key) => key == bodyKey), hasLength(3));
        expect(shownRich('하루 2,100 kcal', whole: false), findsOneWidget);
        expect(textOf(tester, '키 (cm)'), '180');

        // 쓰던 칸을 받은 값(175)으로 되돌려 고친 것이 없으면, 당길 때 칸도 받은 값으로 바꾼다 (웹에서 몸무게를 70으로)
        await tester.enterText(field('키 (cm)'), '175');
        server.answerJson(bodyKey, saved({...fromWeb, 'weightKg': '70'}, 2200));
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(shownRich('하루 2,200 kcal', whole: false), findsOneWidget);
        expect(textOf(tester, '몸무게 (kg)'), '70');

        // 고른 것을 바꿔도 고친 것이다 (목표를 건강 유지로): 칸은 그대로
        await tapShown(tester, shownText('건강 유지'));
        server.answerJson(bodyKey, saved({...fromWeb, 'weightKg': '71'}, 2300));
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(shownRich('하루 2,300 kcal', whole: false), findsOneWidget);
        expect(textOf(tester, '몸무게 (kg)'), '70');
        expect(picked(tester).last, 'MAINTAIN');

        // 당겨서 받지 못하면 보던 것을 두고 알린다
        server.answers[bodyKey] = http.Response('', 500);
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(shownText('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsOneWidget);
        expect(textOf(tester, '몸무게 (kg)'), '70');
      },
    );

    testWidgets('키와 몸무게 칸은 숫자와 점만 받는다. 쉼표는 점으로 바꾸고 다른 글자는 빼고 넣는다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, myBodyJson());
      await showBodyTab(tester, api);

      await tester.enterText(field('키 (cm)'), '170,5');
      expect(textOf(tester, '키 (cm)'), '170.5');
      // 영어 O는 빼고 넣는다
      await tester.enterText(field('키 (cm)'), '17O');
      expect(textOf(tester, '키 (cm)'), '17');
      // 붙여 넣은 "170 cm"는 170 (전에는 통째로 버렸다)
      await tester.enterText(field('키 (cm)'), '170 cm');
      expect(textOf(tester, '키 (cm)'), '170');
      await tester.enterText(field('몸무게 (kg)'), '65,2kg');
      expect(textOf(tester, '몸무게 (kg)'), '65.2');
      // 출생 연도는 숫자만
      await tester.enterText(field('출생 연도'), '19a9');
      expect(textOf(tester, '출생 연도'), '199');
    });

    testWidgets(
      '결과지 사진으로 넣기 (JM-149): 앱 안의 결과지 사진 화면을 연다. 그냥 돌아오면 한 번 다시 받고, 거기서 저장하면 받은 몸을 그린다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, myBodyJson());
        await showBodyTab(tester, api);

        // 측정이 없는 회원: 안내, 두 단추, 서버가 고른 안내. 그래프와 목록, 모두 지우기는 없다
        expect(
          shownText(
            '인바디 같은 체성분 결과지의 값을 넣으면 변화를 보고, 체성분 기준 하루 칼로리를 함께 볼 수 있어요. 나만 봐요. 결과지 사진으로 넣을 때만 회원번호를 가린 사진을 AI가 읽어요.',
          ),
          findsOneWidget,
        );
        expect(shownText('아직 넣은 측정이 없어요.'), findsOneWidget);
        expect(find.widgetWithText(OutlinedButton, '직접 입력'), findsOneWidget);
        expect(shownText('체성분 모두 지우기'), findsNothing);
        // 그래프가 없다 (PR 전 검토: 전에는 CustomPaint가 있는지 봐서 몸 정보의 칸 때문에 늘 통과했고,
        // 그래프의 이름 줄은 여러 조각의 글이라 shownContaining으로는 찾지 못했다)
        expect(compCharts(), findsNothing);
        expect(shownRich('체중 ', whole: false), findsNothing);
        final reads = server.received.where((key) => key == bodyKey).length;

        // 앱 안의 결과지 사진 화면이 열린다 (웹 화면을 열지 않는다)
        await tapShown(
          tester,
          find.widgetWithText(FilledButton, '결과지 사진으로 넣기'),
        );
        expect(find.byType(CompSheetPage), findsOneWidget);
        expect(
          find.widgetWithText(PhotoPickButton, '앨범에서 고르기'),
          findsOneWidget,
        );

        // 그냥 돌아오면(뒤로) 한 번 조용히 다시 받는다 (직접 입력 화면과 같다)
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.byType(CompSheetPage), findsNothing);
        expect(
          server.received.where((key) => key == bodyKey).length,
          reads + 1,
        );

        // "사진 없이 직접 입력"으로 저장하면 결과지 사진 화면도 닫히고, 받은 몸으로 목록과 체성분의 알림
        await tapShown(
          tester,
          find.widgetWithText(FilledButton, '결과지 사진으로 넣기'),
        );
        await tapShown(tester, find.text('사진 없이 직접 입력'));
        expect(find.byType(CompFormPage), findsOneWidget);
        expect(find.text('체성분 직접 입력'), findsOneWidget);
        server.answerJson(
          'POST /api/me/body/compositions',
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: [
              compRowJson(time: null, device: null, muscle: null, fatPct: null),
            ],
            compNotice: '체성분 측정을 저장했어요.',
          ),
        );
        await tester.enterText(
          find.descendant(
            of: find.byWidgetPredicate(
              (widget) =>
                  widget is CommentInputField && widget.label == '체중 (kg)',
            ),
            matching: find.byType(TextField),
          ),
          '70.6',
        );
        await tapShown(
          tester,
          find.descendant(
            of: find.byType(CompFormPage),
            matching: find.byType(CheckboxListTile),
          ),
        );
        await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
        expect(find.byType(CompFormPage), findsNothing);
        expect(find.byType(CompSheetPage), findsNothing);
        expect(shownText('체성분 측정을 저장했어요.'), findsOneWidget);
        expect(shownRich('11월 9일 직접 입력'), findsOneWidget);
        // 받은 몸을 그렸으니 더 받지 않았다
        expect(
          server.received.where((key) => key == bodyKey).length,
          reads + 1,
        );
      },
    );

    // ---- JM-144 PR 전 검토에서 더한 것 ----

    testWidgets('몸을 받다 로그인이 끝났다는 답이면 [다시 시도] 대신 로그인 칸과 안내로 바뀐다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answers[bodyKey] = errorResponse(401, 'LOGIN_EXPIRED', ended);
      await showBodyTab(tester, api);

      expect(api.session.loggedIn, isFalse);
      expect(shownText('로그인이 끝났어요. 다시 로그인해 주세요.'), findsOneWidget);
      expect(shownText('아이디'), findsOneWidget);
      expect(shownText('몸 정보를 불러오지 못했어요.'), findsNothing);
    });

    testWidgets('지우다 로그인이 끝났으면 로그인 칸으로 바뀐다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      server.answers[deleteKey] = errorResponse(401, 'LOGIN_EXPIRED', ended);
      await showBodyTab(tester, api);
      await tapShown(tester, find.widgetWithText(OutlinedButton, '몸 정보 지우기'));

      expect(api.session.loggedIn, isFalse);
      expect(shownText('아이디'), findsOneWidget);
      expect(shownText('몸'), findsNothing);
    });

    testWidgets('당겨서 새로 고치다 로그인이 끝났으면 "새로 고치지 못했어요" 없이 로그인 칸으로 바뀐다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      server.answers[bodyKey] = errorResponse(401, 'LOGIN_EXPIRED', ended);
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pumpAndSettle();
      expect(api.session.loggedIn, isFalse);
      expect(find.byType(SnackBar), findsNothing);
      expect(shownText('아이디'), findsOneWidget);
    });

    testWidgets('당겨서 받는 사이에 저장하면, 늦게 온 받기의 답(저장 전의 몸)은 버린다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      // 당김 표시가 돌고 있어 다 끝나기를 기다리지 않고, 정한 만큼만 화면을 넘긴다
      final pulled = Completer<http.Response>();
      server.held[bodyKey] = pulled.future;
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));

      // 받는 사이에 목표를 건강 유지로 바꿔 저장한다 (저장의 답이 먼저 온다)
      server.answerJson(
        saveKey,
        myBodyJson(
          target: bodyTargetJson(kcal: 2500, goalLabel: null, goalNotes: []),
          nextHint: null,
          form: {...savedForm, 'goal': 'MAINTAIN'},
          hasBody: true,
          consentedOn: '2026년 12월 10일',
          notice: '몸 정보를 저장했어요.',
        ),
      );
      await tester.tap(shownText('건강 유지'));
      await tester.pump();
      await tester.tap(shownText('저장'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      expect(shownText('몸 정보를 저장했어요.'), findsOneWidget);

      // 늦게 온 받기의 답은 저장 전의 몸이다: 버린다
      pulled.complete(jsonResponse(savedBodyJson()));
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      expect(shownText('몸 정보를 저장했어요.'), findsOneWidget);
      expect(shownRich('하루 2,500 kcal'), findsOneWidget);
      expect(picked(tester).last, 'MAINTAIN');
      await tester.pumpAndSettle();
    });

    testWidgets('다시 저장하거나 지우면 전의 문구를 지운다 (칸의 문구 뒤의 서버 실패, 지우기 실패 뒤의 저장 실패)', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);
      const height = '키는 50 ~ 250 cm로 넣어 주세요.';
      const saveFailed = '몸 정보를 저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
      const deleteFailed = '몸 정보를 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.';

      server.answers[saveKey] = fieldErrorsResponse([
        ['heightCm', height],
      ]);
      await tapShown(tester, shownText('저장'));
      expect(shownText(height), findsOneWidget);

      server.answers[saveKey] = http.Response('', 500);
      await tapShown(tester, shownText('저장'));
      expect(shownText(height), findsNothing);
      expect(shownText(saveFailed), findsOneWidget);

      // 지우기에 실패하면 저장의 문구는 없다
      server.answers[deleteKey] = http.Response('', 500);
      await tapShown(tester, find.widgetWithText(OutlinedButton, '몸 정보 지우기'));
      expect(shownText(deleteFailed), findsOneWidget);
      expect(shownText(saveFailed), findsNothing);

      // 그 뒤 저장에 실패하면 지우기의 문구는 없다 (두 문구에 같은 자리 표시를 달지 않는다)
      await tapShown(tester, shownText('저장'));
      expect(tester.takeException(), isNull);
      expect(shownText(deleteFailed), findsNothing);
      expect(shownText(saveFailed), findsOneWidget);
    });

    testWidgets('동의하고 저장한 뒤 지우면 동의 칸은 다시 빈 칸이고, 그대로 저장하면 동의를 보내지 않는다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, myBodyJson());
      await showBodyTab(tester, api);

      server.answerJson(saveKey, savedBodyJson(notice: '몸 정보를 저장했어요.'));
      await tapShown(tester, find.byType(CheckboxListTile));
      await tapShown(tester, shownText('저장'));
      expect(jsonDecode(lastRequest(server, saveKey).body)['consent'], isTrue);

      server.answerJson(deleteKey, myBodyJson(notice: '몸 정보를 지웠어요.'));
      await tapShown(tester, find.widgetWithText(OutlinedButton, '몸 정보 지우기'));
      expect(
        tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value,
        isFalse,
      );

      server.answers[saveKey] = fieldErrorsResponse([
        ['consent', '몸 정보를 저장하려면 동의가 필요해요.'],
      ]);
      await tapShown(tester, shownText('저장'));
      expect(jsonDecode(lastRequest(server, saveKey).body)['consent'], isFalse);
    });

    testWidgets('칸 검사의 문구는 열 칸 모두 그 칸 아래에 하나씩, 위에서부터 칸의 차례로 보인다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, myBodyJson());
      await showBodyTab(tester, api);

      // 칸 이름, 문구, 그 문구 바로 위에 있어야 할 글 (칸의 마지막 고르는 이름이나 안내)
      const fields = [
        ['form', '폼 전체의 문구', ''],
        ['sex', '성별의 문구', '여자'],
        [
          'birthYear',
          '출생 연도의 문구',
          '1906 ~ 2012. 섭취기준의 연령 구간을 고르는 데만 써요. 권장량은 19세 이상부터 나와요.',
        ],
        ['heightCm', '키의 문구', '키 (cm)'],
        ['weightKg', '몸무게의 문구', '몸무게 (kg)'],
        ['workStyle', '하루를 보내는 모양의 문구', '하루 대부분 서서 움직이거나 몸을 쓰는 일을 해요'],
        ['exerciseBand', '운동의 문구', '주 300분 넘게'],
        [
          'strengthTraining',
          '근력운동의 문구',
          '근력운동은 칼로리에는 쓰지 않고, 목표가 근육 늘리기나 감량일 때 단백질에 써요.',
        ],
        [
          'goal',
          '목표의 문구',
          '고르지 않으면 건강 유지예요. 감량은 하루 500 kcal를 덜고(1,200 kcal 아래로는 줄이지 않아요), 근육 늘리기는 칼로리는 그대로 두고 단백질을 늘려요. 키와 몸무게를 넣어야 반영돼요.',
        ],
        [
          'consent',
          '동의의 문구',
          '찍먹 서버에만 저장하고 AI에는 보내지 않아요. 아래의 "몸 정보 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
        ],
      ];
      server.answers[saveKey] = fieldErrorsResponse([
        for (final field in fields) [field[0], field[1]],
      ]);
      await tapShown(tester, shownText('저장'));

      var above = -1.0;
      for (final [name, message, before] in fields) {
        expect(shownText(message), findsOneWidget, reason: name);
        final top = topOf(tester, shownText(message));
        expect(top, greaterThan(above), reason: '$name은 앞 칸의 문구 아래');
        if (before.isNotEmpty) {
          expect(
            top,
            greaterThan(topOf(tester, shownText(before).last)),
            reason: '$name은 "$before" 아래',
          );
        }
        above = top;
      }
      // 폼 전체의 문구는 폼 맨 위 (몸 정보 제목 위), 동의의 문구는 [저장] 위
      expect(
        topOf(tester, shownText('폼 전체의 문구')),
        lessThan(topOf(tester, shownText('몸 정보'))),
      );
      expect(
        topOf(tester, shownText('동의의 문구')),
        lessThan(topOf(tester, shownText('저장'))),
      );
    });

    testWidgets('고르는 칸마다 고른 값을 그 칸의 이름으로 보낸다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      await tapShown(tester, shownText('여자'));
      await tapShown(tester, shownText('하루 대부분 서서 움직이거나 몸을 쓰는 일을 해요'));
      await tapShown(tester, shownText('주 150 ~ 300분'));
      await tapShown(tester, shownText('아니요'));
      await tapShown(tester, shownText('근육 늘리기'));
      server.answerJson(saveKey, savedBodyJson(notice: '몸 정보를 저장했어요.'));
      await tapShown(tester, shownText('저장'));

      final sent =
          jsonDecode(lastRequest(server, saveKey).body) as Map<String, dynamic>;
      expect(sent['sex'], 'FEMALE');
      expect(sent['workStyle'], 'MOVING');
      expect(sent['exerciseBand'], 'FROM_150_TO_300');
      expect(sent['strengthTraining'], 'NO');
      expect(sent['goal'], 'MUSCLE');
    });

    testWidgets('앱이 모르는 칸 이름의 문구는 [저장] 아래에 보인다 (서버가 칸을 더했을 때)', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);
      const height = '키는 50 ~ 250 cm로 넣어 주세요.';
      const waist = '허리둘레를 다시 확인해 주세요.';

      server.answers[saveKey] = fieldErrorsResponse([
        ['heightCm', height],
        ['waist', waist],
      ]);
      await tapShown(tester, shownText('저장'));
      expect(shownText(height), findsOneWidget);
      expect(shownText(waist), findsOneWidget);
      expect(
        topOf(tester, shownText(waist)),
        greaterThan(topOf(tester, shownText('저장'))),
      );

      // 모르는 칸의 문구만 오면 서버의 일반 문구가 아니라 그 문구를 [저장] 아래에
      server.answers[saveKey] = fieldErrorsResponse([
        ['waist', waist],
      ]);
      await tapShown(tester, shownText('저장'));
      expect(shownText(waist), findsOneWidget);
      expect(shownText(height), findsNothing);
      expect(shownText('요청 내용이 올바르지 않습니다.'), findsNothing);
    });

    testWidgets('서버가 동의를 물은 뒤 다른 칸의 문구로 다시 실패해도 동의 칸이 남는다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      // 그사이 웹에서 지워 서버가 동의를 묻는다. 지운 뒤의 몸을 다시 받다가 실패했다 (보던 상자는 그대로)
      server.answers[saveKey] = fieldErrorsResponse([
        ['consent', '몸 정보를 저장하려면 동의가 필요해요.'],
      ]);
      server.answers[bodyKey] = http.Response('', 500);
      await tapShown(tester, shownText('저장'));
      expect(find.byType(CheckboxListTile), findsOneWidget);

      server.answers[saveKey] = fieldErrorsResponse([
        ['heightCm', '키는 50 ~ 250 cm로 넣어 주세요.'],
      ]);
      await tapShown(tester, shownText('저장'));
      expect(shownText('키는 50 ~ 250 cm로 넣어 주세요.'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsOneWidget);
      expect(find.byType(SnackBar), findsNothing);
    });

    testWidgets(
      '몸 정보가 있다고 알았는데 서버가 동의를 물으면, 상자와 지우기 칸을 다시 받는다 (칸에 쓴 것과 문구는 그대로)',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, savedBodyJson());
        await showBodyTab(tester, api);
        expect(find.widgetWithText(OutlinedButton, '몸 정보 지우기'), findsOneWidget);

        await tester.enterText(field('키 (cm)'), '180');
        server.answers[saveKey] = fieldErrorsResponse([
          ['consent', '몸 정보를 저장하려면 동의가 필요해요.'],
        ]);
        server.answerJson(bodyKey, myBodyJson());
        await tapShown(tester, shownText('저장'));

        expect(server.received.where((key) => key == bodyKey), hasLength(2));
        expect(shownText('아직 권장량이 없어요'), findsOneWidget);
        expect(find.widgetWithText(OutlinedButton, '몸 정보 지우기'), findsNothing);
        expect(shownText('2026년 12월 10일에 몸 정보에 동의했어요.'), findsNothing);
        expect(textOf(tester, '키 (cm)'), '180');
        expect(textOf(tester, '출생 연도'), '1986');
        expect(shownText('몸 정보를 저장하려면 동의가 필요해요.'), findsOneWidget);
        expect(find.byType(CheckboxListTile), findsOneWidget);
      },
    );

    testWidgets('다른 탭에 갔다가 돌아오면 조용히 다시 받는다. 칸에 쓰던 것은 그대로 두고 상자만 바꾼다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      await tester.enterText(field('키 (cm)'), '180');
      server.answerJson(bodyKey, savedBodyJson(kcal: 2100));
      await tester.tap(tabLabel('계정'));
      await tester.pumpAndSettle();
      await tester.tap(tabLabel('몸'));
      await tester.pumpAndSettle();

      expect(server.received.where((key) => key == bodyKey), hasLength(2));
      expect(textOf(tester, '키 (cm)'), '180');
      expect(shownRich('하루 2,100 kcal', whole: false), findsOneWidget);
    });

    testWidgets('몸 탭을 당긴 채 계정 탭으로 가면, 받지 못해도 계정 위에 알림을 띄우지 않는다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      final pulled = Completer<http.Response>();
      server.held[bodyKey] = pulled.future;
      tester.state<RefreshIndicatorState>(find.byType(RefreshIndicator)).show();
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      await tester.tap(tabLabel('계정'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 500));
      pulled.complete(http.Response('', 500));
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      expect(shownText('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.'), findsNothing);
      await tester.pumpAndSettle();
    });

    testWidgets('저장하는 중에 계정 탭으로 가면, 저장의 답이 와도 계정 탭에 머물고, 돌아오면 저장한 뒤의 상자가 보인다', (
      tester,
    ) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showScrolledToSave(tester, api);

      final saving = Completer<http.Response>();
      server.held[saveKey] = saving.future;
      await tester.tap(shownText('저장'));
      await tester.pump();
      await tester.tap(tabLabel('계정'));
      await tester.pumpAndSettle();
      saving.complete(
        jsonResponse(savedBodyJson(kcal: 2100, notice: '몸 정보를 저장했어요.')),
      );
      await tester.pumpAndSettle();

      // 탭 화면은 넘어가지 않는다 (몸 탭의 목록만 맨 위의 알림 쪽으로 움직인다)
      expect(tabsOf(tester).index, 3);
      expect(
        shownText('휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹의 마이페이지에서 할 수 있어요.')
            .hitTestable(),
        findsOneWidget,
      );

      // 돌아오면 조용히 다시 받고, 목록의 맨 위에 저장한 뒤의 상자가 보인다 ([저장] 자리에 머물지 않는다)
      server.answerJson(bodyKey, savedBodyJson(kcal: 2100));
      await tester.tap(tabLabel('몸'));
      await tester.pumpAndSettle();
      expect(
        shownRich('하루 2,100 kcal', whole: false).hitTestable(),
        findsOneWidget,
      );
    });

    testWidgets(
      '저장의 답이 탭을 옆으로 넘기는 중에 와도 넘기던 손가락은 그대로이고, 몸 탭으로 되돌아오면 맨 위의 알림이 보인다',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, savedBodyJson());
        await showScrolledToSave(tester, api);

        final saving = Completer<http.Response>();
        server.held[saveKey] = saving.future;
        await tester.tap(shownText('저장'));
        await tester.pump();

        // 손가락을 왼쪽으로 끌어 계정 탭 쪽으로 넘기는 중 (아직 떼지 않았다. 폭 400의 3할)
        final gesture = await tester.startGesture(
          tester.getCenter(find.byType(TabBarView)),
        );
        await gesture.moveBy(const Offset(-60, 0));
        await tester.pump();
        await gesture.moveBy(const Offset(-60, 0));
        await tester.pump();
        final dragged = tabsOf(tester).offset;
        expect(dragged, greaterThan(0));

        saving.complete(jsonResponse(savedBodyJson(notice: '몸 정보를 저장했어요.')));
        await tester.pumpAndSettle();
        // 몸 탭의 목록만 움직이고 탭 화면은 손가락이 끈 자리 그대로다
        expect(tabsOf(tester).offset, dragged);

        // 반을 넘기지 않고 떼면 몸 탭으로 되돌아온다. 목록은 이미 맨 위의 알림 쪽으로 움직여 있다
        await gesture.up();
        await tester.pumpAndSettle();
        expect(tabsOf(tester).index, 2);
        expect(shownText('몸 정보를 저장했어요.').hitTestable(), findsOneWidget);
      },
    );

    testWidgets('저장하는 중에는 [저장]을 다시 눌러도 한 번만 보내고, 칸을 누를 수 없다', (tester) async {
      final (:server, :api) = loggedIn();
      server.answerJson(bodyKey, savedBodyJson());
      await showBodyTab(tester, api);

      final saving = Completer<http.Response>();
      server.held[saveKey] = saving.future;
      await tester.tap(shownText('저장'));
      await tester.pump();
      expect(shownText('저장하는 중…'), findsOneWidget);
      await tester.tap(shownText('저장하는 중…'), warnIfMissed: false);
      await tester.pump();
      // 고르는 칸을 눌러도 바뀌지 않는다 (답이 칸을 서버의 값으로 다시 채우므로)
      await tester.tap(shownText('여자'), warnIfMissed: false);
      await tester.pump();
      expect(picked(tester).first, 'MALE');

      saving.complete(jsonResponse(savedBodyJson(notice: '몸 정보를 저장했어요.')));
      await tester.pumpAndSettle();
      expect(server.received.where((key) => key == saveKey), hasLength(1));
      expect(shownText('몸 정보를 저장했어요.'), findsOneWidget);
    });

    testWidgets(
      '칼로리 옆의 목표 알약은 글자를 크게 해도 한 번만 커진다 (WidgetSpan이 키운 것을 또 키우지 않는다)',
      (tester) async {
        tester.platformDispatcher.textScaleFactorTestValue = 2;
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, savedBodyJson());
        await showBodyTab(tester, api);

        // 알약의 글자는 배율 없이 그리고, 알약 전체를 WidgetSpan이 2배로 키운다
        expect(
          tester.renderObject<RenderParagraph>(find.text('감량')).textScaler,
          TextScaler.noScaling,
        );
        expect(
          tester.getSize(find.text('감량')).height,
          lessThan(13.6 * 2 * 1.5),
        );
      },
    );

    testWidgets(
      '고르는 묶음은 화면 읽기 프로그램에 이름(성별 등)이 붙은 한 묶음이다 (웹의 fieldset과 legend)',
      (tester) async {
        final semantics = tester.ensureSemantics();
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, myBodyJson());
        await showBodyTab(tester, api);

        for (final legend in [
          '성별',
          '하루를 어떻게 보내나요',
          '빠르게 걷기 이상의 운동',
          '근력운동을 주 2회 이상 하나요',
          '무엇을 바라나요',
        ]) {
          final group = tester.getSemantics(
            find.bySemanticsLabel(legend).first,
          );
          expect(descendantsOf(group), greaterThanOrEqualTo(2), reason: legend);
        }
        semantics.dispose();
      },
    );

    // ---- JM-147 체성분 ----

    const compsKey = 'POST /api/me/body/compositions';
    const deleteAllKey = 'POST /api/me/body/compositions/delete-all';

    testWidgets(
      '체성분 목록과 그래프 (JM-147): 받은 줄과 그래프를 그대로 그리고, 점은 받은 % 자리, 점을 누르면 날짜와 값',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          bodyKey,
          myBodyJson(
            hasComps: true,
            compHint: '제지방량이나 기초대사량(또는 체중과 체지방률)을 넣으면 체성분 기준 하루 칼로리가 나와요.',
            comps: [
              compRowJson(flagged: true),
              compRowJson(
                id: 139,
                day: '2025년 10월 12일',
                time: null,
                weight: null,
                muscle: '30.2',
                fatPct: null,
                device: null,
                source: '지난 측정',
              ),
            ],
            compChart: compChartJson(
              series: [
                {
                  'name': '체중',
                  'latest': '70.6 kg',
                  'change': '10월 12일보다 -0.8 kg',
                  'dots': [
                    {'x': 4.0, 'y': 14.0, 'label': '10월 12일 71.4 kg'},
                    {'x': 96.0, 'y': 86.0, 'label': '11월 9일 70.6 kg'},
                  ],
                },
                {
                  'name': '골격근량',
                  'latest': '30.4 kg',
                  'change': '10월 12일보다 +0.2 kg',
                  'dots': [
                    {'x': 4.0, 'y': 86.0, 'label': '10월 12일 30.2 kg'},
                    {'x': 96.0, 'y': 14.0, 'label': '11월 9일 30.4 kg'},
                  ],
                },
              ],
            ),
          ),
        );
        await showBodyTab(tester, api);

        // 그래프: 이름, 가장 최근 값, 첫 점과의 차이 (웹의 figcaption과 같은 차례)
        // 그래프 묶음은 측정이 없을 때 "없다"를 보는 찾기와 같은 찾기로 찾는다 (그 찾기가 그래프를 찾는다는 대조.
        // 이름 줄은 바로 아래의 shownRich가 찾는다: 측정이 없을 때 보는 shownRich('체중 ', whole: false)는 이 줄과 측정 줄을 모두 찾는다)
        expect(compCharts(), findsOneWidget);
        expect(shownRich('체중 70.6 kg 10월 12일보다 -0.8 kg'), findsOneWidget);
        expect(shownRich('골격근량 30.4 kg 10월 12일보다 +0.2 kg'), findsOneWidget);
        expect(shownText('10월 12일'), findsOneWidget);
        expect(shownText('11월 9일'), findsOneWidget);
        // 점은 그래프 상자 안의 % 자리 (가운데가 그 자리. 누를 자리 24의 가운데)
        final plot = find.ancestor(
          of: find.byTooltip('10월 12일 71.4 kg'),
          matching: find.byType(Stack),
        );
        final box = tester.getRect(plot.first);
        final first = tester.getCenter(find.byTooltip('10월 12일 71.4 kg'));
        final last = tester.getCenter(find.byTooltip('11월 9일 70.6 kg'));
        expect(first.dx - box.left, closeTo(box.width * 0.04, 0.01));
        expect(first.dy - box.top, closeTo(box.height * 0.14, 0.01));
        expect(last.dx - box.left, closeTo(box.width * 0.96, 0.01));
        expect(last.dy - box.top, closeTo(box.height * 0.86, 0.01));
        // 그래프 상자는 웹의 .comp-plot처럼 높이 56 (아래 선 1을 빼면 55)
        expect(box.height, 55);
        // 점을 누르면 날짜와 값이 뜬다 (웹은 마우스를 올리면)
        await tester.tap(find.byTooltip('11월 9일 70.6 kg'));
        await tester.pump(const Duration(milliseconds: 100));
        expect(find.text('11월 9일 70.6 kg'), findsOneWidget);
        await tester.pumpAndSettle(const Duration(seconds: 2));

        // 목록: 날과 시각, 기종, 넣은 방법, 걸린 채 저장했으면 "확인". 그 아래 세 값 (비웠으면 "-")
        expect(
          shownRich('11월 9일 07:30 InBody270S 직접 입력 \uFFFC'),
          findsOneWidget,
        );
        expect(
          shownText('체중 70.6 kg, 골격근량 30.4 kg, 체지방률 21.8%'),
          findsOneWidget,
        );
        expect(shownRich('2025년 10월 12일 지난 측정'), findsOneWidget);
        expect(shownText('체중 -, 골격근량 30.2 kg, 체지방률 -'), findsOneWidget);
        expect(find.byType(CompFlagTag), findsOneWidget);
        // 목록 아래에 서버가 고른 안내, 그 아래 모두 지우기 (측정 수를 적는다)
        expect(
          shownText('제지방량이나 기초대사량(또는 체중과 체지방률)을 넣으면 체성분 기준 하루 칼로리가 나와요.'),
          findsOneWidget,
        );
        expect(
          shownText('체성분 측정 2개를 모두 지울게요 (동의를 거두는 것과 같아요)'),
          findsOneWidget,
        );
        // 웹과 같은 차례: 안내, 두 단추, 그래프, 목록, 목록 아래 안내, 모두 지우기
        final order = [
          shownContaining('인바디 같은 체성분 결과지의 값을 넣으면'),
          find.widgetWithText(FilledButton, '결과지 사진으로 넣기'),
          shownRich('체중 70.6 kg 10월 12일보다 -0.8 kg'),
          shownText('10월 12일'),
          shownRich('11월 9일 07:30 InBody270S 직접 입력 \uFFFC'),
          shownRich('2025년 10월 12일 지난 측정'),
          shownContaining('제지방량이나 기초대사량'),
          shownContaining('체성분 측정 2개를'),
          find.widgetWithText(OutlinedButton, '체성분 모두 지우기'),
        ];
        for (var i = 1; i < order.length; i++) {
          expect(
            topOf(tester, order[i]),
            greaterThan(topOf(tester, order[i - 1])),
            reason: '$i',
          );
        }
      },
    );

    testWidgets(
      '[직접 입력] (JM-147): 체성분 화면에서 저장하고 돌아오면 받은 몸으로 목록과 체성분의 알림. 몸 정보 칸에 쓰던 것은 그대로',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(bodyKey, savedBodyJson());
        await showBodyTab(tester, api);
        // 몸 정보 칸에 쓰던 것 (저장하지 않았다)
        await tester.enterText(field('키 (cm)'), '175');

        await tapShown(tester, find.widgetWithText(OutlinedButton, '직접 입력'));
        expect(find.byType(CompFormPage), findsOneWidget);
        expect(find.text('체성분 직접 입력'), findsOneWidget);
        // 측정이 없는 회원이라 동의 칸이 있다
        expect(
          find.descendant(
            of: find.byType(CompFormPage),
            matching: find.byType(CheckboxListTile),
          ),
          findsOneWidget,
        );

        server.answerJson(
          compsKey,
          myBodyJson(
            target: bodyTargetJson(),
            nextHint: null,
            form: savedForm,
            hasBody: true,
            consentedOn: '2026년 12월 10일',
            hasComps: true,
            compHint: null,
            comps: [
              compRowJson(time: null, device: null, muscle: null, fatPct: null),
            ],
            compNotice: '체성분 측정을 저장했어요.',
          ),
        );
        await tester.enterText(
          find.descendant(
            of: find.byWidgetPredicate(
              (widget) =>
                  widget is CommentInputField && widget.label == '체중 (kg)',
            ),
            matching: find.byType(TextField),
          ),
          '70.6',
        );
        await tapShown(
          tester,
          find.descendant(
            of: find.byType(CompFormPage),
            matching: find.byType(CheckboxListTile),
          ),
        );
        await tapShown(tester, find.widgetWithText(FilledButton, '저장'));

        // 체성분 화면을 닫고 몸 탭으로 돌아왔다
        expect(find.byType(CompFormPage), findsNothing);
        final sent = lastRequest(server, compsKey);
        expect(sent.headers['authorization'], 'Bearer $token');
        final json = jsonDecode(sent.body) as Map<String, dynamic>;
        expect(json['weightKg'], '70.6');
        expect(json['consent'], isTrue);
        expect(json['accept'], isFalse);
        // 체성분 칸 맨 위의 알림과 새 줄
        expect(shownText('체성분 측정을 저장했어요.'), findsOneWidget);
        expect(shownRich('11월 9일 직접 입력'), findsOneWidget);
        expect(shownText('체중 70.6 kg, 골격근량 -, 체지방률 -'), findsOneWidget);
        // 몸 정보 칸에 쓰던 것은 그대로, 몸 탭 맨 위의 알림은 없다
        expect(textOf(tester, '키 (cm)'), '175');
        expect(shownText('몸 정보를 저장했어요.'), findsNothing);
        // 다시 받으면 알림은 사라진다 (웹의 알림도 한 번 보이고 사라진다)
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(shownText('체성분 측정을 저장했어요.'), findsNothing);
      },
    );

    testWidgets(
      '아래쪽 측정을 고치고 돌아오면 체성분 칸의 제목을 화면 맨 위로 옮기고 그 아래에 알림 (JM-147, 웹은 #body-comps로 돌아와 제목이 맨 위에 온다)',
      (tester) async {
        final (:server, :api) = loggedIn();
        final rows = [
          for (var i = 0; i < 6; i++)
            compRowJson(id: 140 + i, day: '11월 ${9 + i}일'),
        ];
        server.answerJson(
          bodyKey,
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: rows,
            compChart: compChartJson(),
          ),
        );
        server.answerJson(
          'GET /api/me/body/compositions/145',
          compDetailJson(id: 145),
        );
        server.answerJson(
          'POST /api/me/body/compositions/145',
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: rows,
            compChart: compChartJson(),
            compNotice: '측정을 고쳤어요.',
          ),
        );
        await showBodyTab(tester, api);
        // 폰 크기의 화면에서 맨 아래 줄을 눌러 고친다 (체성분 칸의 제목은 화면 위로 지나갔다)
        tester.view.physicalSize = const Size(400, 800);
        await tester.pumpAndSettle();
        await tapShown(tester, shownRich('11월 14일 07:30 InBody270S 직접 입력'));
        await tapShown(tester, find.widgetWithText(FilledButton, '저장'));

        expect(find.byType(CompFormPage), findsNothing);
        final viewport = tester.getRect(
          find
              .descendant(
                of: find.byType(MyBodyTab),
                matching: find.byType(Scrollable),
              )
              .first,
        );
        expect(tester.getRect(shownText('체성분')).top, viewport.top);
        expect(
          tester.getRect(shownText('측정을 고쳤어요.')).bottom,
          lessThanOrEqualTo(viewport.bottom),
        );

        // 몸 탭 맨 위로 올렸다가 [직접 입력]이 보일 때까지만 내려 누른다 (단추는 화면 아래 끝, 제목은 그 위 화면 아래쪽에 보인다)
        // 넣고 돌아와도 제목을 맨 위로 옮겨, 알림과 단추 아래의 그래프와 새 줄이 보인다
        final list = find
            .descendant(
              of: find.byType(MyBodyTab),
              matching: find.byType(Scrollable),
            )
            .first;
        tester.state<ScrollableState>(list).position.jumpTo(0);
        await tester.pumpAndSettle();
        server.answerJson(
          'POST /api/me/body/compositions',
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: rows,
            compChart: compChartJson(),
            compNotice: '체성분 측정을 저장했어요.',
          ),
        );
        final add = find.widgetWithText(OutlinedButton, '직접 입력');
        // 조금씩 끌어 내린다 (scrollUntilVisible은 끝에 찾은 것을 맨 위로 맞춰 쓰지 않는다)
        while (add.hitTestable().evaluate().isEmpty) {
          await tester.drag(list, const Offset(0, -100));
          await tester.pumpAndSettle();
        }
        expect(
          tester.getRect(shownText('체성분')).top,
          greaterThan(viewport.top + 100),
        );
        await tester.tap(add);
        await tester.pumpAndSettle();
        await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
        expect(find.byType(CompFormPage), findsNothing);
        expect(tester.getRect(shownText('체성분')).top, viewport.top);
        expect(
          tester.getRect(shownText('체성분 측정을 저장했어요.')).bottom,
          lessThanOrEqualTo(viewport.bottom),
        );
      },
    );

    testWidgets(
      '측정 줄을 누르면 그 측정의 화면 (JM-147). 그냥 뒤로 돌아오면 조용히 다시 받는다 (그사이 바뀐 것이 보이게)',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          bodyKey,
          myBodyJson(hasComps: true, compHint: null, comps: [compRowJson()]),
        );
        server.answerJson(
          'GET /api/me/body/compositions/140',
          compDetailJson(),
        );
        await showBodyTab(tester, api);
        final reads = server.received.where((key) => key == bodyKey).length;

        await tapShown(tester, shownRich('11월 9일 07:30 InBody270S 직접 입력'));
        expect(find.byType(CompFormPage), findsOneWidget);
        expect(find.text('체성분 측정'), findsOneWidget);
        expect(
          lastRequest(
            server,
            'GET /api/me/body/compositions/140',
          ).headers['authorization'],
          'Bearer $token',
        );

        // 그사이 웹에서 지웠다
        server.answerJson(bodyKey, myBodyJson());
        await tester.pageBack();
        await tester.pumpAndSettle();
        expect(find.byType(CompFormPage), findsNothing);
        expect(
          server.received.where((key) => key == bodyKey).length,
          reads + 1,
        );
        expect(shownRich('11월 9일 07:30 InBody270S 직접 입력'), findsNothing);
        expect(shownText('아직 넣은 측정이 없어요.'), findsOneWidget);
      },
    );

    testWidgets(
      '체성분 모두 지우기 (JM-147): 칸에 표시하지 않으면 서버의 문구를 단추 아래에, 표시하면 지우고 빈 목록과 체성분의 알림',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          bodyKey,
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: [
              compRowJson(),
              compRowJson(id: 139, day: '10월 12일'),
            ],
            compChart: compChartJson(),
          ),
        );
        await showBodyTab(tester, api);

        // 칸에 표시하지 않고 누르면 서버가 지우지 않고 칸의 문구를 준다
        server.answers[deleteAllKey] = errorResponse(
          400,
          'INVALID_REQUEST',
          '요청 내용이 올바르지 않습니다.',
          fieldErrors: [
            {'field': 'confirm', 'message': '모두 지우려면 확인 칸에 표시해 주세요.'},
          ],
        );
        await tapShown(
          tester,
          find.widgetWithText(OutlinedButton, '체성분 모두 지우기'),
        );
        expect(jsonDecode(lastRequest(server, deleteAllKey).body), {
          'confirm': false,
        });
        // 본문을 JSON으로 알린다 (PR 전 검토: 서버는 @RequestBody라 JSON이 아니면 모두 지우기를 받지 않는데, 가짜 서버는 머리글을 보지 않는다)
        final deleteAllHeaders = lastRequest(server, deleteAllKey).headers;
        expect(
          deleteAllHeaders['content-type'],
          startsWith('application/json'),
        );
        expect(deleteAllHeaders['authorization'], 'Bearer $token');
        expect(shownText('모두 지우려면 확인 칸에 표시해 주세요.'), findsOneWidget);
        expect(
          shownText('체중 70.6 kg, 골격근량 30.4 kg, 체지방률 21.8%'),
          findsNWidgets(2),
        );

        // 표시하고 누르면 지운다. 지우는 동안 단추는 "지우는 중…"
        final held = Completer<http.Response>();
        server.held[deleteAllKey] = held.future;
        await tapShown(
          tester,
          find.ancestor(
            of: shownText('체성분 측정 2개를 모두 지울게요 (동의를 거두는 것과 같아요)'),
            matching: find.byType(CheckboxListTile),
          ),
        );
        await tester.tap(find.widgetWithText(OutlinedButton, '체성분 모두 지우기'));
        await tester.pump();
        expect(find.widgetWithText(OutlinedButton, '지우는 중…'), findsOneWidget);
        expect(shownText('모두 지우려면 확인 칸에 표시해 주세요.'), findsNothing);
        expect(
          tester
              .widget<OutlinedButton>(
                find.widgetWithText(OutlinedButton, '직접 입력'),
              )
              .onPressed,
          isNull,
        );
        held.complete(
          jsonResponse(myBodyJson(compNotice: '체성분 측정 2개를 모두 지웠어요.')),
        );
        await tester.pumpAndSettle();
        expect(jsonDecode(lastRequest(server, deleteAllKey).body), {
          'confirm': true,
        });
        expect(shownText('체성분 측정 2개를 모두 지웠어요.'), findsOneWidget);
        expect(shownText('아직 넣은 측정이 없어요.'), findsOneWidget);
        expect(shownContaining('체중 70.6 kg'), findsNothing);
        expect(shownText('체성분 모두 지우기'), findsNothing);
        expect(find.byTooltip('10월 12일 71.4 kg'), findsNothing);
      },
    );

    testWidgets(
      '그래프 아래의 날이 해를 달고 글자가 커도 넘치지 않고, 두 날은 제 칸 안에서 줄을 바꾼다 (JM-147 PR 전 검토, 웹의 .comp-axis와 같다)',
      (tester) async {
        final (:server, :api) = loggedIn();
        // 올해가 아닌 날은 해를 단다 (CompChart.dayLabel). 좁은 휴대폰에 글자 크기 2배
        server.answerJson(
          bodyKey,
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: [
              compRowJson(),
              compRowJson(id: 139, day: '10월 12일'),
            ],
            compChart: compChartJson(
              firstDay: '2025년 12월 20일',
              lastDay: '2026년 1월 3일',
            ),
          ),
        );
        tester.platformDispatcher.textScaleFactorTestValue = 2;
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        await showBodyTab(tester, api);
        tester.view.physicalSize = const Size(360, 3000);
        await tester.pumpAndSettle();

        // 넘치면 그리는 중에 실패가 난다 (전에는 두 날이 한 줄에 다 들어가지 않아 오른쪽으로 넘쳤다)
        expect(tester.takeException(), isNull);
        final first = tester.getRect(shownText('2025년 12월 20일'));
        final last = tester.getRect(shownText('2026년 1월 3일'));
        final plot = tester.getRect(compCharts());
        // 두 날은 그래프의 폭 안에, 첫 날은 왼쪽 끝, 끝 날은 오른쪽에 (웹의 justify-content: space-between)
        expect(first.left, plot.left);
        expect(last.right, lessThanOrEqualTo(plot.right));
        expect(last.left, greaterThanOrEqualTo(first.right));
        // 제 칸 안에서 줄을 바꿨다 (한 줄 높이보다 높다)
        expect(first.height, greaterThan(12.8 * 2 * 1.5));
      },
    );

    testWidgets(
      '몸 정보 칸에 쓰던 것이 있어도, 다시 받으면 모두 지우기의 실패 문구는 지운다 (칸은 그대로. JM-147 PR 전 검토)',
      (tester) async {
        final (:server, :api) = loggedIn();
        final withComps = myBodyJson(
          hasComps: true,
          compHint: null,
          comps: [compRowJson()],
        );
        server.answerJson(bodyKey, withComps);
        await showBodyTab(tester, api);
        // 몸 정보 칸에 쓰던 것이 있다 (다시 받아도 칸은 그대로 둔다)
        await tester.enterText(field('키 (cm)'), '181');
        await tester.pump();
        // 모두 지우다 실패해 단추 아래에 문구
        server.answers[deleteAllKey] = http.Response('', 500);
        await tapShown(
          tester,
          find.widgetWithText(OutlinedButton, '체성분 모두 지우기'),
        );
        const failed = '측정을 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
        expect(shownText(failed), findsOneWidget);

        // 당겨서 다시 받으면 칸은 그대로, 체성분 칸의 문구는 사라진다
        server.answerJson(bodyKey, withComps);
        tester
            .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
            .show();
        await tester.pumpAndSettle();
        expect(textOf(tester, '키 (cm)'), '181');
        expect(shownText(failed), findsNothing);
      },
    );

    testWidgets(
      '모두 지우는 중에 계정 탭으로 가면, 지운 답이 와도 계정 탭에 머물고 탭 화면은 움직이지 않는다 (JM-147 PR 전 검토)',
      (tester) async {
        final (:server, :api) = loggedIn();
        server.answerJson(
          bodyKey,
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: [
              compRowJson(),
              compRowJson(id: 139, day: '10월 12일'),
            ],
            compChart: compChartJson(),
          ),
        );
        await showBodyTab(tester, api);
        await tapShown(
          tester,
          find.ancestor(
            of: shownText('체성분 측정 2개를 모두 지울게요 (동의를 거두는 것과 같아요)'),
            matching: find.byType(CheckboxListTile),
          ),
        );
        final held = Completer<http.Response>();
        server.held[deleteAllKey] = held.future;
        await tester.tap(find.widgetWithText(OutlinedButton, '체성분 모두 지우기'));
        await tester.pump();
        await tester.tap(tabLabel('계정'));
        await tester.pumpAndSettle();
        expect(tabsOf(tester).index, 3);

        final pages = watchTabPages(tester);
        held.complete(
          jsonResponse(myBodyJson(compNotice: '체성분 측정 2개를 모두 지웠어요.')),
        );
        await tester.pumpAndSettle();
        // 계정 탭에 머문다 (PR 전 검토: 제목을 맨 위로 옮기다 탭 화면까지 몸 탭 쪽으로 끌려 돌아갔다)
        expect(pages, isEmpty);
        expect(tabsOf(tester).index, 3);
        expect(
          shownText('휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹의 마이페이지에서 할 수 있어요.')
              .hitTestable(),
          findsOneWidget,
        );

        // 몸 탭으로 돌아오면 조용히 다시 받고, 지운 뒤의 빈 목록이 보인다
        server.answerJson(bodyKey, myBodyJson());
        await tester.tap(tabLabel('몸'));
        await tester.pumpAndSettle();
        expect(tabsOf(tester).index, 2);
        expect(shownText('아직 넣은 측정이 없어요.'), findsOneWidget);
      },
    );

    testWidgets(
      '앱이 스스로 가진 글자(제목, 칸 이름, 안내, 동의, 단추, 칸의 예)는 웹의 몸 화면(my-body.jsp)과 같은 글자다',
      (tester) async {
        // JSP의 글자: 주석을 빼고, EL과 태그를 빈칸으로 바꾸고, 빈칸을 하나로. 칸의 예(placeholder)는 태그 안에 있어 따로 더한다
        // (CI도 저장소 전체를 받아 mobile에서 시험을 돌리므로 ../backend의 파일을 읽을 수 있다)
        final jsp = File(
          '../backend/src/main/webapp/WEB-INF/views/member/my-body.jsp',
        ).readAsStringSync();
        final placeholders = RegExp(r'placeholder="([^"]*)"')
            .allMatches(jsp)
            .map((match) => match.group(1)!)
            .join(' ');
        final jspText =
            '${jsp.replaceAll(RegExp(r'<%--[\s\S]*?--%>'), ' ').replaceAll(RegExp(r'\$\{[^}]*\}'), ' ').replaceAll(RegExp(r'<[^>]+>'), ' ')} $placeholders'
                .replaceAll(RegExp(r'\s+'), ' ');
        // EL 안의 글자 (체성분 줄의 ' kg', '%', 비었을 때의 '-'). 웹이 값에 붙이는 글자라 서버가 보낸 값처럼 뺀다 (JM-147)
        final elWords = [
          for (final el in RegExp(r'\$\{[^}]*\}').allMatches(jsp))
            for (final word in RegExp(r"'([^']+)'").allMatches(el.group(0)!))
              word.group(1)!,
        ];

        // 앱에만 있는 글 (까닭)
        const appOnly = [
          // 웹은 목록의 점을 CSS로 그린다
          '•',
        ];
        final checked = <String>{};

        // 서버가 보낸 값(글자, 숫자와 쉼표 찍은 숫자)과 앱에만 있는 글을 빼고 남은 조각이 JSP의 글자에 있어야 한다
        Future<void> compare(Map<String, dynamic> json) async {
          // 앞의 화면을 버린다 (같은 자리의 마이페이지면 몸 탭의 상태가 남는다)
          await tester.pumpWidget(const SizedBox());
          final (:server, :api) = loggedIn();
          server.answerJson(bodyKey, json);
          await showBodyTab(tester, api);
          final sent = <String>{};
          final numbers = <String>{};
          void collect(Object? value) {
            if (value is String) {
              sent.add(value);
            } else if (value is int) {
              numbers.addAll(['$value', formatCount(value)]);
            } else if (value is Map) {
              value.values.forEach(collect);
            } else if (value is List) {
              value.forEach(collect);
            }
          }

          collect(json);
          // 모두 지우기 칸의 측정 수 (웹은 목록의 수를 EL로 쓴다)
          numbers.add('${(json['comps'] as List).length}');
          // 긴 것부터 뺀다 (WidgetSpan의 자리 글자 U+FFFC도 뺀다). 숫자는 앞뒤가 숫자가 아닐 때만 뺀다 (칸의 예 1990 안의 19는 두게)
          final removed = <Pattern>[
            ...(<String>[...sent, ...elWords, ...appOnly, '\uFFFC']
              ..sort((a, b) => b.length.compareTo(a.length))),
            for (final number
                in numbers.toList()
                  ..sort((a, b) => b.length.compareTo(a.length)))
              RegExp('(?<![0-9,])${RegExp.escape(number)}(?![0-9,])'),
          ];
          final shown = tester.widgetList<RichText>(
            find.descendant(
              of: find.byType(MyBodyTab),
              matching: find.byType(RichText),
            ),
          );
          for (final widget in shown) {
            final whole = plain(widget.text.toPlainText());
            var text = whole;
            for (final part in removed) {
              text = text.replaceAll(part, '\u0000');
            }
            for (final piece in text.split('\u0000')) {
              final fragment = piece.trim();
              if (fragment.isNotEmpty) {
                expect(jspText, contains(fragment), reason: whole);
                checked.add(fragment);
              }
            }
          }
        }

        // 몸 정보가 없는 회원 (동의 칸, 측정이 없다는 안내)
        await compare(myBodyJson());
        // 몸 정보와 체성분 측정이 있는 회원 (권장량 상자, 체성분 기준 줄, 몸무게 칸 아래 안내, 동의한 날, 몸 정보 지우기,
        // 체성분의 알림, 그래프, 목록 (비운 값, 기종이 없는 줄, "확인"), 모두 지우기)
        await compare(
          myBodyJson(
            target: bodyTargetJson(
              comp: {
                'kcal': 1896,
                'hint': '12월 11일 측정의 기초대사량 1,580 kcal(결과지의 값)에 활동(저활동적)의 PAL 1.5를 곱했어요.',
              },
            ),
            nextHint: null,
            form: savedForm,
            hasBody: true,
            consentedOn: '2026년 12월 10일',
            weightCompHint: '권장량에는 더 최근인 12월 11일 체성분 측정의 체중(69.0 kg)을 넣고 있어요. 몸무게를 새로 넣어 저장하면 그 값을 써요.',
            hasComps: true,
            compHint: null,
            compNotice: '체성분 측정을 저장했어요.',
            // 넣은 방법은 단추의 글자(직접 입력, 결과지 사진으로 넣기)와 겹치지 않는 것으로 (서버가 보낸 글자라 빼고 견준다)
            comps: [
              compRowJson(
                id: 141,
                day: '12월 11일',
                time: null,
                device: null,
                muscle: null,
                source: '지난 측정',
              ),
              compRowJson(flagged: true, source: '지난 측정'),
            ],
            compChart: compChartJson(),
          ),
        );

        // 빠뜨리지 않고 견줬는지 (앞의 두 화면에 늘 있는 글)
        expect(
          checked,
          containsAll([
            '아직 권장량이 없어요',
            '하루',
            '체성분 기준 하루',
            '건강한 성인의 기준이며, 의료나 영양 상담을 대신하지 않아요. 임신 중이거나 수유 중, 질환으로 식사를 조절하고 있다면 이 값을 쓰지 말아 주세요.',
            '몸 정보',
            '모든 칸을 비워 둘 수 있어요. 넣은 만큼 권장량이 맞춰져요. 나만 보고, 다른 회원에게도 운영자 화면에도 나오지 않아요.',
            '출생 연도',
            '예: 1990',
            '키 (cm)',
            '예: 170.5',
            '몸무게 (kg)',
            '예: 65.2',
            '하루를 어떻게 보내나요',
            '빠르게 걷기 이상의 운동',
            '근력운동을 주 2회 이상 하나요',
            '무엇을 바라나요',
            '몸 정보(성별, 출생 연도, 키, 몸무게, 활동, 목표)를 내 하루 권장량을 계산하는 데 쓰는 것에 동의해요. (필수)',
            '찍먹 서버에만 저장하고 AI에는 보내지 않아요. 아래의 "몸 정보 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
            '에 몸 정보에 동의했어요.',
            '저장',
            '체성분',
            // 체성분 측정이 있는 회원은 따로 지우라는 문장이 붙는다 (JM-147)
            '넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요. 체성분 측정은 따로 동의했으니 위의 "체성분 모두 지우기"로 따로 지워요.',
            // 체성분 (JM-147). 그래프의 이름(체중 등)은 서버가 보낸 글자라 빠진다
            '인바디 같은 체성분 결과지의 값을 넣으면 변화를 보고, 체성분 기준 하루 칼로리를 함께 볼 수 있어요. 나만 봐요. 결과지 사진으로 넣을 때만 회원번호를 가린 사진을 AI가 읽어요.',
            '결과지 사진으로 넣기',
            '직접 입력',
            ', 골격근량',
            ', 체지방률',
            '확인',
            '체성분 측정',
            '개를 모두 지울게요 (동의를 거두는 것과 같아요)',
            '체성분 모두 지우기',
          ]),
        );
      },
    );
  });
}
