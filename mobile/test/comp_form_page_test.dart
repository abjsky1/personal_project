import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:image/image.dart' as img;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/comp_form_page.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/meal_fields.dart';
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/styles.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

// 가짜 서버로 체성분 직접 입력과 측정 고치기 화면을 본다 (JM-147)
// 칸 검사와 맞춰 보기는 서버가 웹과 같은 규칙으로 한다 (서버의 AppBodyCompApiTest, BodyScreensTest가 본다)
// 여기서는 앱이 보내는 값과, 서버가 준 문구와 맞춰 본 결과를 웹의 화면처럼 그리는지 본다
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final token = 'a' * 64;
  const createKey = 'POST /api/me/body/compositions';
  const readKey = 'GET /api/me/body/compositions/140';
  const updateKey = 'POST /api/me/body/compositions/140';
  const deleteKey = 'POST /api/me/body/compositions/140/delete';
  // 체수분, 단백질, 무기질, 체지방량의 합이 체중과 어긋난 측정 (서버의 BodyCompCheck 1번 검사의 문구 모양)
  const mismatch =
      '체수분 + 단백질 + 무기질 + 체지방량(합 69.25 kg)이 체중(69.8 kg)과 0.3 kg 넘게 달라요.';
  const lookMessage =
      '어긋난 칸이 있어요. 결과지와 한 번 더 확인해 주세요. 결과지와 같으면 "이대로 저장"을 눌러 주세요.';
  final mismatchCheck = {
    'computed': {'bodyFatPct': '20.9', 'bmi': '22.8'},
    'mismatches': [
      {
        'no': 1,
        'message': mismatch,
        'fields': [
          'weightKg',
          'bodyFatKg',
          'totalBodyWaterL',
          'proteinKg',
          'mineralKg',
        ],
      },
    ],
  };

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

  http.Request lastRequest(FakeServer server, String key) {
    return server.requests[server.received.lastIndexOf(key)];
  }

  // 체성분 화면을 띄운다. 돌아갈 때 들고 간 몸을 popped에 적는다 (앞 화면의 [열기]를 눌러 연다)
  Future<List<MyBody?>> showPage(
    WidgetTester tester,
    ApiClient api, {
    bool hasComps = false,
    int? compId,
  }) async {
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final popped = <MyBody?>[];
    // 한국어로 둔 앱 (main.dart와 같다: 날짜와 시각 고르기 창이 한국어)
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        supportedLocales: const [Locale('ko')],
        locale: const Locale('ko'),
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () async {
                popped.add(
                  await Navigator.of(context).push<MyBody>(
                    MaterialPageRoute(
                      builder: (context) => CompFormPage(
                        api: api,
                        hasComps: hasComps,
                        compId: compId,
                      ),
                    ),
                  ),
                );
              },
              child: const Text('열기'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('열기'));
    await tester.pumpAndSettle();
    return popped;
  }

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
      (widget) =>
          widget is RichText && plain(widget.text.toPlainText()) == text,
    );
  }

  // 이름으로 찾은 칸 ("체중 (kg)", "기종")
  Finder fieldOf(String title) {
    return find.byWidgetPredicate(
      (widget) => widget is CommentInputField && widget.label == title,
    );
  }

  Finder input(String title) {
    return find.descendant(
      of: fieldOf(title),
      matching: find.byType(TextField),
    );
  }

  String textOf(WidgetTester tester, String title) {
    return tester.widget<TextField>(input(title)).controller!.text;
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

  // 모든 칸의 이름 (화면의 차례: 기본 넷, 연구항목 다섯, 더 보기 여섯과 기종)
  final allTitles = [
    for (final spec in [
      ...compBasicFields,
      ...compResearchFields,
      ...compMoreFields,
    ])
      spec.title,
    '기종',
  ];

  testWidgets(
    '넣기: 안내, 검사일(오늘)과 비운 검사 시각, 기본 칸 넷. 연구항목과 더 보기는 접혀 있고, 처음이면 동의 칸',
    (tester) async {
      final (:server, :api) = loggedIn();
      await showPage(tester, api);

      expect(find.text('체성분 직접 입력'), findsOneWidget);
      expect(
        shownText(
          '인바디 같은 체성분 결과지의 값을 옮겨 적어요. 검사일 말고는 비워 둘 수 있어요. 제지방량, 체지방률, BMI는 비워 두면 다른 칸으로 계산해 채워요 (BMI는 몸 정보의 키로).',
        ),
        findsOneWidget,
      );
      expect(shownText(mealDayBoxText(koreaToday())), findsOneWidget);
      expect(shownText('--:--'), findsOneWidget);
      expect(find.byTooltip('검사 시각 지우기'), findsNothing);
      // 기본 칸 넷만 보이고, 칸 안의 흐린 글자는 웹의 placeholder와 같다
      for (final spec in compBasicFields) {
        expect(fieldOf(spec.title), findsOneWidget, reason: spec.title);
        expect(shownText(spec.example), findsOneWidget, reason: spec.example);
      }
      for (final spec in [...compResearchFields, ...compMoreFields]) {
        expect(fieldOf(spec.title), findsNothing, reason: spec.title);
      }
      expect(fieldOf('기종'), findsNothing);
      // 처음 넣기라 동의 칸, [저장]만 (어긋난 검사가 없으니 [이대로 저장]과 상자는 없다). 지우기 칸도 없다
      expect(find.byType(CheckboxListTile), findsOneWidget);
      expect(
        shownText('체성분 측정값을 내 기록과 체성분 기준 하루 칼로리를 계산하는 데 쓰는 것에 동의해요. (필수)'),
        findsOneWidget,
      );
      expect(find.widgetWithText(FilledButton, '저장'), findsOneWidget);
      expect(shownText('이대로 저장'), findsNothing);
      expect(shownText('결과지와 한 번 더 확인해 주세요'), findsNothing);
      expect(shownText('이 측정 지우기'), findsNothing);
      // 받을 것이 없다
      expect(server.received, isEmpty);

      // 묶음의 제목을 누르면 펼친다 (웹의 details와 summary)
      await tapShown(
        tester,
        shownText('연구항목 (제지방량, 기초대사량, 내장지방레벨, 허리둘레, 복부지방률)'),
      );
      await tapShown(
        tester,
        shownText('더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)'),
      );
      for (final title in allTitles) {
        expect(fieldOf(title), findsOneWidget, reason: title);
      }
      // 화면의 차례 (웹과 같다): 묶음마다 칸은 둘씩 한 줄 (이름의 위가 같고 둘째가 오른쪽), 다음 줄은 그 아래. 기종은 맨 아래 한 줄
      double labelTop(String title) => topOf(tester, shownRich(title));
      var previous = double.negativeInfinity;
      for (final specs in [
        compBasicFields,
        compResearchFields,
        compMoreFields,
      ]) {
        for (var i = 0; i < specs.length; i += 2) {
          final top = labelTop(specs[i].title);
          expect(top, greaterThan(previous), reason: specs[i].title);
          if (i + 1 < specs.length) {
            expect(
              labelTop(specs[i + 1].title),
              top,
              reason: specs[i + 1].title,
            );
            expect(
              tester.getTopLeft(fieldOf(specs[i + 1].title)).dx,
              greaterThan(tester.getTopLeft(fieldOf(specs[i].title)).dx),
              reason: specs[i + 1].title,
            );
          }
          previous = top;
        }
      }
      expect(labelTop('기종'), greaterThan(previous));
      // 정수 칸은 숫자 자판에 숫자와 점만: 천 단위 쉼표와 다른 글자는 빼고 (서버도 쉼표를 빼고 본다),
      // 점은 남겨 서버가 웹과 같은 문구("… 정수로 적어 주세요.")로 막게 한다 (PR 전 검토: 점을 빼면 "6.5"가 말없이 65가 됐다)
      // 소수 칸은 소수 자판에 숫자와 점만 (쉼표는 점으로)
      expect(
        tester.widget<TextField>(input('기초대사량 (kcal)')).keyboardType,
        TextInputType.number,
      );
      await tester.enterText(input('기초대사량 (kcal)'), '1,545 kcal');
      expect(textOf(tester, '기초대사량 (kcal)'), '1545');
      await tester.enterText(input('기초대사량 (kcal)'), '1545.5');
      expect(textOf(tester, '기초대사량 (kcal)'), '1545.5');
      expect(
        tester.widget<TextField>(input('체중 (kg)')).keyboardType,
        const TextInputType.numberWithOptions(decimal: true),
      );
      await tester.enterText(input('체중 (kg)'), '68,5kg');
      expect(textOf(tester, '체중 (kg)'), '68.5');
      // 다시 누르면 접는다
      await tapShown(
        tester,
        shownText('더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)'),
      );
      expect(fieldOf('기종'), findsNothing);
    },
  );

  testWidgets(
    '저장: 칸에 쓴 그대로와 검사일, 고른 시각, 동의를 보내고, 받은 몸을 들고 돌아간다. 보내는 동안 단추는 "저장하는 중…"',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showPage(tester, api);

      // 검사일: 날짜 창은 2000년 1월 1일부터 오늘까지. 이번 달의 1일을 고른다 (오늘이 1일이면 그대로)
      final today = koreaToday();
      await tapShown(tester, shownText(mealDayBoxText(today)));
      final dayDialog = tester.widget<DatePickerDialog>(
        find.byType(DatePickerDialog),
      );
      expect(dayDialog.firstDate, DateTime(2000, 1, 1));
      expect(dayDialog.lastDate, today);
      expect(dayDialog.initialDate, today);
      // 창의 제목. 창 안에서 찾는다 (화면의 "검사일" 이름표가 창 아래에 남아 있어, 화면 전체에서 찾으면 늘 통과했다. PR 전 검토)
      expect(
        find.descendant(
          of: find.byType(DatePickerDialog),
          matching: find.text('검사일'),
        ),
        findsOneWidget,
      );
      await tester.tap(find.text('1'));
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      final picked = DateTime(today.year, today.month, 1);
      expect(shownText(mealDayBoxText(picked)), findsOneWidget);
      // 검사 시각: 시각 창은 24시간으로 (칸과 목록처럼 07:30). 한국의 지금 시각으로 열리고, 그대로 고른다
      String koreaMinute() => compTimeText(TimeOfDay.fromDateTime(koreaNow()));
      var before = koreaMinute();
      await tapShown(tester, shownText('--:--'));
      final timeDialog = find.byType(TimePickerDialog);
      expect(
        MediaQuery.of(tester.element(timeDialog)).alwaysUse24HourFormat,
        isTrue,
      );
      expect(
        find.descendant(of: timeDialog, matching: find.text('검사 시각')),
        findsOneWidget,
      );
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      final timeText = find.descendant(
        of: find.byType(CompFormPage),
        matching: find.byWidgetPredicate(
          (widget) =>
              widget is Text &&
              RegExp(r'^\d\d:\d\d$').hasMatch(widget.data ?? ''),
        ),
      );
      expect(timeText, findsOneWidget);
      expect(tester.widget<Text>(timeText).data, anyOf(before, koreaMinute()));
      // 고른 시각은 지울 수 있다. 다시 고른다
      await tapShown(tester, find.byTooltip('검사 시각 지우기'));
      expect(shownText('--:--'), findsOneWidget);
      expect(timeText, findsNothing);
      before = koreaMinute();
      await tapShown(tester, shownText('--:--'));
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      final againTime = tester.widget<Text>(timeText).data!;
      expect(againTime, anyOf(before, koreaMinute()));

      await tester.enterText(input('체중 (kg)'), '70.6');
      await tester.enterText(input('골격근량 (kg)'), '30.4');
      await tapShown(
        tester,
        shownText('더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)'),
      );
      await tester.enterText(input('기종'), 'InBody270S');
      await tapShown(tester, find.byType(CheckboxListTile));

      final held = Completer<http.Response>();
      server.held[createKey] = held.future;
      await tester.ensureVisible(find.widgetWithText(FilledButton, '저장'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(FilledButton, '저장'));
      await tester.pump();
      expect(find.widgetWithText(FilledButton, '저장하는 중…'), findsOneWidget);
      // 보내는 동안은 뒤로 단추도, 휴대폰의 뒤로(maybePop)도 화면을 닫지 않는다 (PR 전 검토: 나가면 받은 몸과 알림이 버려졌다)
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(
        await tester.state<NavigatorState>(find.byType(Navigator)).maybePop(),
        isTrue,
      );
      await tester.pumpAndSettle();
      expect(find.byType(CompFormPage), findsOneWidget);
      expect(popped, isEmpty);
      held.complete(
        jsonResponse(
          myBodyJson(
            hasComps: true,
            compHint: null,
            comps: [compRowJson()],
            compNotice: '체성분 측정을 저장했어요.',
          ),
        ),
      );
      await tester.pumpAndSettle();

      final sent = lastRequest(server, createKey);
      expect(sent.headers['authorization'], 'Bearer $token');
      expect(sent.headers['content-type'], startsWith('application/json'));
      final month = picked.month.toString().padLeft(2, '0');
      expect(jsonDecode(sent.body), {
        'measuredDate': '${picked.year}-$month-01',
        'measuredTime': againTime,
        'weightKg': '70.6',
        'skeletalMuscleKg': '30.4',
        'bodyFatKg': '',
        'bodyFatPct': '',
        'fatFreeMassKg': '',
        'bmrKcal': '',
        'visceralFatLevel': '',
        'waistCm': '',
        'waistHipRatio': '',
        'totalBodyWaterL': '',
        'proteinKg': '',
        'mineralKg': '',
        'bmi': '',
        'inbodyScore': '',
        'phaseAngleDeg': '',
        'deviceModel': 'InBody270S',
        'consent': true,
        'accept': false,
      });
      // 화면을 닫고, 받은 몸을 들고 돌아갔다
      expect(find.byType(CompFormPage), findsNothing);
      expect(popped.single!.compNotice, '체성분 측정을 저장했어요.');
      expect(popped.single!.comps.single.id, 140);
    },
  );

  testWidgets('칸 검사에 걸리면 칸마다 문구, 접힌 묶음의 칸이면 펼친다. 화면에 없는 칸의 문구는 [저장] 아래에', (
    tester,
  ) async {
    final (:server, :api) = loggedIn();
    // 측정이 있다고 알고 연다 (동의 칸이 없다)
    final popped = await showPage(tester, api, hasComps: true);
    expect(find.byType(CheckboxListTile), findsNothing);

    server.answers[createKey] = errorResponse(
      400,
      'INVALID_REQUEST',
      '요청 내용이 올바르지 않습니다.',
      fieldErrors: [
        {'field': 'measuredTime', 'message': '검사 시각이 지금보다 뒤예요.'},
        {'field': 'bmrKcal', 'message': '기초대사량은 500 ~ 4000 kcal로 넣어 주세요.'},
        {'field': 'newField', 'message': '앱이 아직 모르는 칸의 문구'},
      ],
    );
    await tapShown(tester, find.widgetWithText(FilledButton, '저장'));

    expect(popped, isEmpty);
    expect(shownText('검사 시각이 지금보다 뒤예요.'), findsOneWidget);
    // 연구항목이 펼쳐지고 그 칸 아래에 문구
    expect(fieldOf('기초대사량 (kcal)'), findsOneWidget);
    expect(
      topOf(tester, shownText('기초대사량은 500 ~ 4000 kcal로 넣어 주세요.')),
      greaterThan(topOf(tester, fieldOf('기초대사량 (kcal)'))),
    );
    // 더 보기는 그대로 접혀 있다
    expect(fieldOf('기종'), findsNothing);
    // 칸 검사의 문구에는 동의 칸이 나오지 않는다 (서버는 칸 검사에 걸리면 동의를 보기 전에 멈춘다)
    expect(find.byType(CheckboxListTile), findsNothing);
    expect(
      topOf(tester, shownText('앱이 아직 모르는 칸의 문구')),
      greaterThan(topOf(tester, find.widgetWithText(FilledButton, '저장'))),
    );
    // 다시 보내 저장되면 받은 몸을 들고 돌아간다
    server.answerJson(createKey, myBodyJson(hasComps: true, compHint: null));
    await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
    expect(popped, hasLength(1));
  });

  testWidgets(
    '측정이 있다고 알고 열었는데 서버가 동의를 물으면(그사이 모두 지움): 동의 칸과 문구, 맞춰 본 결과도 함께. 동의하고 [이대로 저장] (PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showPage(tester, api, hasComps: true);
      expect(find.byType(CheckboxListTile), findsNothing);

      // 서버가 실제로 주는 모양 (AppBodyCompApiTest): 칸 문구는 동의 하나, 맞춰 본 결과(check)는 늘 함께 온다.
      // 동의는 맞춰 본 뒤, 같은 검사일시와 어긋남을 보기 전에 묻기 때문에 어긋난 검사가 있을 수 있다
      const consentMessage = '체성분을 저장하려면 동의가 필요해요.';
      server.answers[createKey] = jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'test',
        'fieldErrors': [
          {'field': 'consent', 'message': consentMessage},
        ],
        'check': mismatchCheck,
      }, status: 400);
      await tester.enterText(input('체중 (kg)'), '69.8');
      await tester.enterText(input('체지방량 (kg)'), '14.6');
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));

      expect(popped, isEmpty);
      // 동의 칸과 그 아래 문구 (칸에 표시하지 않은 채)
      expect(find.byType(CheckboxListTile), findsOneWidget);
      expect(
        tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value,
        isFalse,
      );
      expect(shownText(consentMessage), findsOneWidget);
      // 맞춰 본 결과: 어긋난 검사의 상자, 노란 칸, 비워 두어 계산한 값, [이대로 저장] (웹도 checked가 있으면 그린다)
      expect(shownText(mismatch), findsOneWidget);
      expect(
        tester.widget<CommentInputField>(fieldOf('체중 (kg)')).flagged,
        isTrue,
      );
      expect(shownText('비워 두어 계산한 값: 20.9%'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, '이대로 저장'), findsOneWidget);

      // 동의하고 [이대로 저장]: 동의와 accept를 함께 보낸다
      server.answerJson(createKey, myBodyJson(hasComps: true, compHint: null));
      await tapShown(tester, find.byType(CheckboxListTile));
      await tapShown(tester, find.widgetWithText(OutlinedButton, '이대로 저장'));
      final json = jsonDecode(lastRequest(server, createKey).body);
      expect(json['consent'], isTrue);
      expect(json['accept'], isTrue);
      expect(json['weightKg'], '69.8');
      expect(popped, hasLength(1));
    },
  );

  testWidgets(
    '넣기의 답을 받지 못하면(504, 끊긴 연결) 저장됐는지 모른다고 하고, 그 뒤에 같은 검사일시의 문구가 나와도 목록을 보라고 한다 (PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showPage(tester, api, hasComps: true);
      await tester.enterText(input('체중 (kg)'), '68.0');
      // 서버가 거절한 답(500)은 저장되지 않은 것이 확실하다: 잠시 뒤에 다시
      server.answers[createKey] = http.Response('', 500);
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(shownText('체성분 측정을 저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
      expect(shownText(compMaybeSavedText), findsNothing);
      // 서버 앞단의 504: 뒤의 서버가 저장했을 수 있다
      server.answers[createKey] = http.Response(
        '<html>504 Gateway Time-out</html>',
        504,
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(shownText(compMaybeSavedText), findsOneWidget);
      expect(popped, isEmpty);
      // 다시 눌러 같은 검사일시라는 답이 오면: 검사일 아래에 서버의 문구, [저장] 아래에 목록을 보라는 문구가 그대로
      // (검사 시각을 넣어 또 넣으면 같은 측정이 둘 남는다)
      const duplicate = '이 검사일시의 측정이 이미 있어요. 목록에서 그 측정을 고치거나, 검사 시각을 넣어 주세요.';
      server.answers[createKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '요청 내용이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'measuredDate', 'message': duplicate},
        ],
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(shownText(duplicate), findsOneWidget);
      expect(shownText(compMaybeSavedText), findsOneWidget);
      expect(
        topOf(tester, shownText(compMaybeSavedText)),
        greaterThan(topOf(tester, find.widgetWithText(FilledButton, '저장'))),
      );
      // 그 뒤의 확실한 실패(500)에도 같은 문구 (앞서 보낸 것이 저장됐을 수 있다)
      server.answers[createKey] = http.Response('', 500);
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(shownText(compMaybeSavedText), findsOneWidget);
      expect(popped, isEmpty);

      // 화면을 나와(보내는 중이 아니면 뒤로 간다) 새로 연 화면에서 연결이 끊기면(인터넷이 꺼짐, 시간 초과와 같은 갈래) 처음부터 같은 문구
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(popped, [null]);
      await tester.tap(find.text('열기'));
      await tester.pumpAndSettle();
      expect(shownText(compMaybeSavedText), findsNothing);
      await tester.enterText(input('체중 (kg)'), '68.0');
      server.cutAfterBytes = 0;
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(shownText(compMaybeSavedText), findsOneWidget);
      expect(popped, [null]);
    },
  );

  testWidgets(
    '맞춰 보기에 걸리면: 폼 맨 위의 문구, 어긋난 검사의 상자, 노란 칸과 "확인", 비워 두어 계산한 값, [이대로 저장]은 accept',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showPage(tester, api, hasComps: true);

      server.answers[createKey] = jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'test',
        'fieldErrors': [
          {'field': 'form', 'message': lookMessage},
        ],
        'check': mismatchCheck,
      }, status: 400);
      await tester.enterText(input('체중 (kg)'), '69.8');
      await tester.enterText(input('체지방량 (kg)'), '14.6');
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));

      expect(popped, isEmpty);
      expect(shownText(lookMessage), findsOneWidget);
      expect(shownText('결과지와 한 번 더 확인해 주세요'), findsOneWidget);
      expect(shownText(mismatch), findsOneWidget);
      expect(
        shownText('결과지가 맞을 수도 있어요. 결과지와 같으면 "이대로 저장"을 눌러 주세요.'),
        findsOneWidget,
      );
      // 걸린 칸이 있는 더 보기가 펼쳐진다. 걸린 칸은 노랗고 이름 옆에 "확인"
      for (final title in [
        '체중 (kg)',
        '체지방량 (kg)',
        '체수분 (L)',
        '단백질 (kg)',
        '무기질 (kg)',
      ]) {
        expect(
          tester.widget<CommentInputField>(fieldOf(title)).flagged,
          isTrue,
          reason: title,
        );
        expect(shownRich('$title \uFFFC'), findsOneWidget, reason: title);
      }
      expect(
        tester.widget<CommentInputField>(fieldOf('골격근량 (kg)')).flagged,
        isFalse,
      );
      expect(find.byType(CompFlagTag), findsNWidgets(5));
      final decorator = tester.widget<InputDecorator>(
        find.descendant(
          of: fieldOf('체중 (kg)'),
          matching: find.byType(InputDecorator),
        ),
      );
      expect(decorator.decoration.fillColor, AppColors.flagBack);
      expect(
        (decorator.decoration.enabledBorder as OutlineInputBorder)
            .borderSide
            .color,
        AppColors.flagLine,
      );
      // 비워 두어 서버가 계산한 값 (%는 붙여, 다른 단위는 띄워)
      expect(shownText('비워 두어 계산한 값: 20.9%'), findsOneWidget);
      expect(shownText('비워 두어 계산한 값: 22.8 kg/m²'), findsOneWidget);
      // 칸에 쓰면 계산한 값은 숨긴다
      await tester.enterText(input('체지방률 (%)'), '21');
      await tester.pump();
      expect(shownText('비워 두어 계산한 값: 20.9%'), findsNothing);
      await tester.enterText(input('체지방률 (%)'), '');
      await tester.pump();
      expect(shownText('비워 두어 계산한 값: 20.9%'), findsOneWidget);
      // 차례: 폼의 문구, 상자, 검사일 (웹과 같다)
      expect(
        topOf(tester, shownText('결과지와 한 번 더 확인해 주세요')),
        greaterThan(topOf(tester, shownText(lookMessage))),
      );
      expect(
        topOf(tester, shownText('검사일')),
        greaterThan(topOf(tester, shownText(mismatch))),
      );

      // [이대로 저장]: 같은 칸에 accept를 실어 보낸다. 보내는 동안 누른 단추만 "저장하는 중…"
      final held = Completer<http.Response>();
      server.held[createKey] = held.future;
      await tester.ensureVisible(find.widgetWithText(OutlinedButton, '이대로 저장'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(OutlinedButton, '이대로 저장'));
      await tester.pump();
      expect(find.widgetWithText(OutlinedButton, '저장하는 중…'), findsOneWidget);
      expect(
        tester
            .widget<FilledButton>(find.widgetWithText(FilledButton, '저장'))
            .onPressed,
        isNull,
      );
      held.complete(jsonResponse(myBodyJson(hasComps: true, compHint: null)));
      await tester.pumpAndSettle();
      final json = jsonDecode(lastRequest(server, createKey).body);
      expect(json['accept'], isTrue);
      expect(json['weightKg'], '69.8');
      expect(popped, hasLength(1));
    },
  );

  testWidgets(
    '고치기: 받은 측정의 칸과 맞춰 본 결과 (웹의 측정 화면처럼), 고친 값을 그 측정으로 보낸다. 받지 못하면 [다시 시도]',
    (tester) async {
      final (:server, :api) = loggedIn();
      server.answers[readKey] = http.Response('', 500);
      final popped = await showPage(tester, api, hasComps: true, compId: 140);

      expect(find.text('체성분 측정'), findsOneWidget);
      expect(shownText('측정을 불러오지 못했어요.'), findsOneWidget);
      server.answerJson(
        readKey,
        compDetailJson(
          form: const {
            'measuredDate': '2026-11-23',
            'weightKg': '69.8',
            'skeletalMuscleKg': '30.6',
            'bodyFatKg': '14.6',
            'totalBodyWaterL': '40.1',
            'proteinKg': '10.8',
            'mineralKg': '3.75',
            'deviceModel': 'InBody270S',
          },
          check: mismatchCheck,
        ),
      );
      await tapShown(tester, find.text('다시 시도'));

      expect(
        lastRequest(server, readKey).headers['authorization'],
        'Bearer $token',
      );
      expect(shownText('2026. 11. 23.'), findsOneWidget);
      expect(shownText('--:--'), findsOneWidget);
      expect(textOf(tester, '체중 (kg)'), '69.8');
      expect(textOf(tester, '체지방률 (%)'), isEmpty);
      // 값이나 노란 칸이 있는 묶음은 펼쳐 둔다 (연구항목은 비어 있어 접힌 채)
      expect(fieldOf('기종'), findsOneWidget);
      expect(textOf(tester, '기종'), 'InBody270S');
      expect(fieldOf('제지방량 (kg)'), findsNothing);
      // 맞춰 본 결과: 상자와 [이대로 저장], 계산한 값. 측정이 있으니 동의 칸은 없다
      expect(shownText(mismatch), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, '이대로 저장'), findsOneWidget);
      expect(shownText('비워 두어 계산한 값: 20.9%'), findsOneWidget);
      expect(find.byType(CheckboxListTile), findsNothing);
      // 맨 아래 이 측정 지우기
      expect(shownText('이 측정 지우기'), findsOneWidget);
      expect(shownText('이 측정 한 줄을 바로 지워요. 되돌릴 수 없어요.'), findsOneWidget);

      server.answerJson(
        updateKey,
        myBodyJson(hasComps: true, compHint: null, compNotice: '측정을 고쳤어요.'),
      );
      await tester.enterText(input('체중 (kg)'), '70.1');
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      final json = jsonDecode(lastRequest(server, updateKey).body);
      // 고치기도 본문을 JSON으로 알린다 (PR 전 검토: 서버는 @RequestBody라 JSON이 아니면 받지 않는데, 가짜 서버는 머리글을 보지 않는다)
      expect(
        lastRequest(server, updateKey).headers['content-type'],
        startsWith('application/json'),
      );
      expect(json['measuredDate'], '2026-11-23');
      expect(json['measuredTime'], isNull);
      expect(json['weightKg'], '70.1');
      expect(json['bodyFatPct'], '');
      expect(json['consent'], isFalse);
      expect(json['accept'], isFalse);
      expect(popped.single!.compNotice, '측정을 고쳤어요.');
    },
  );

  testWidgets(
    '고치기를 열었는데 그사이 지운 측정이면 서버의 문구 (다시 시도 없이). 고치다 지웠으면 [저장] 아래에 서버의 문구',
    (tester) async {
      const gone = '측정을 찾을 수 없어요. 그사이 지웠을 수 있어요.';
      final (:server, :api) = loggedIn();
      server.answers[readKey] = errorResponse(404, 'BODY_COMP_NOT_FOUND', gone);
      await showPage(tester, api, hasComps: true, compId: 140);
      expect(shownText(gone), findsOneWidget);
      expect(find.text('다시 시도'), findsNothing);

      // 앱이 한국어라 뒤로 단추의 이름이 "뒤로"다 (pageBack은 "Back"을 찾는다)
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      server.answerJson(readKey, compDetailJson());
      await tester.tap(find.text('열기'));
      await tester.pumpAndSettle();
      server.answers[updateKey] = errorResponse(
        404,
        'BODY_COMP_NOT_FOUND',
        gone,
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(shownText(gone), findsOneWidget);
      // 회원 기능이 없는 서버의 404는 서버의 문구 대신 안내
      server.answers[updateKey] = errorResponse(
        404,
        'NOT_FOUND',
        '요청한 주소를 찾을 수 없습니다.',
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(
        shownText('지금은 체성분 측정을 저장할 수 없어요. 잠시 뒤에 다시 시도해 주세요.'),
        findsOneWidget,
      );
      // 답을 받지 못했으면 연결을 보라고 (인터넷이 꺼짐)
      server.cutAfterBytes = 0;
      await tapShown(tester, find.widgetWithText(FilledButton, '저장'));
      expect(
        shownText('체성분 측정을 저장하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'),
        findsOneWidget,
      );
    },
  );

  testWidgets('측정 지우기: 묻지 않고 바로 지우고, 받은 몸을 들고 돌아간다. 지우지 못하면 단추 아래에 문구', (
    tester,
  ) async {
    final (:server, :api) = loggedIn();
    server.answerJson(readKey, compDetailJson());
    final popped = await showPage(tester, api, hasComps: true, compId: 140);

    server.answers[deleteKey] = http.Response('', 500);
    await tapShown(tester, find.widgetWithText(OutlinedButton, '측정 지우기'));
    expect(shownText('측정을 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
    expect(popped, isEmpty);

    final held = Completer<http.Response>();
    server.held[deleteKey] = held.future;
    await tester.tap(find.widgetWithText(OutlinedButton, '측정 지우기'));
    await tester.pump();
    expect(find.widgetWithText(OutlinedButton, '지우는 중…'), findsOneWidget);
    // 지우는 동안도 뒤로 가지 않는다
    await tester.tap(find.byType(BackButton));
    await tester.pumpAndSettle();
    expect(find.byType(CompFormPage), findsOneWidget);
    expect(popped, isEmpty);
    expect(
      tester
          .widget<FilledButton>(find.widgetWithText(FilledButton, '저장'))
          .onPressed,
      isNull,
    );
    held.complete(jsonResponse(myBodyJson(compNotice: '측정을 지웠어요.')));
    await tester.pumpAndSettle();
    expect(
      lastRequest(server, deleteKey).headers['authorization'],
      'Bearer $token',
    );
    expect(lastRequest(server, deleteKey).body, isEmpty);
    expect(popped.single!.compNotice, '측정을 지웠어요.');
    expect(find.byType(CompFormPage), findsNothing);
  });

  testWidgets(
    '앱의 칸(차례, 이름, 단위, 예, 자판, 묶음)은 웹의 체성분 화면(body-composition.jsp)이 칸마다 넘기는 값과 같다',
    (tester) async {
      // 웹의 직접 입력 화면 (결과지 확인이 아닌 c:otherwise 쪽): 첫 comp-grid, 연구항목, 더 보기
      final jsp = File(
        '../backend/src/main/webapp/WEB-INF/views/member/body-composition.jsp',
      ).readAsStringSync();
      final start = jsp.indexOf('<div class="comp-grid">');
      final end = jsp.indexOf('<div class="comp-field', start);
      final part = jsp.substring(start, end);
      // c:set으로 바꾼 값을 따라가다 comp-field.jspf를 넣는 자리마다 그때의 값을 적는다 (c:set은 다음 c:set까지 남는다)
      final values = <String, String>{};
      final groups = <List<String>>[[]];
      final token = RegExp(
        r'<c:set var="(\w+)" value="([^"]*)" />|comp-field\.jspf|<details',
      );
      for (final match in token.allMatches(part)) {
        if (match.group(1) != null) {
          values[match.group(1)!] = match.group(2)!;
        } else if (match.group(0) == '<details') {
          groups.add([]);
        } else {
          groups.last.add(
            [
              values['f'],
              values['fl'],
              values['fu'],
              values['fp'],
              values['fm'],
            ].join('|'),
          );
        }
      }
      String app(CompFieldSpec spec) {
        return [
          spec.name,
          spec.label,
          spec.unit,
          spec.example,
          spec.integer ? 'numeric' : 'decimal',
        ].join('|');
      }

      expect(groups, [
        compBasicFields.map(app).toList(),
        compResearchFields.map(app).toList(),
        compMoreFields.map(app).toList(),
      ]);
      // 기종은 더 보기의 맨 아래 (웹도 comp-field.jspf 없이 따로 쓴 칸)
      final device = jsp.substring(end, jsp.indexOf('</details>', end));
      expect(device, contains('maxlength="30" placeholder="예: InBody270S"'));
      // 서버의 연구항목과 더 보기 칸 (접힌 묶음을 펼치는 규칙)과 같은 칸
      final controller = File(
        '../backend/src/main/java/backend/body/controller/BodyCompController.java',
      ).readAsStringSync();
      String listOf(String name) {
        return RegExp('$name = List\\.of\\(([^)]*)\\)')
            .firstMatch(controller)!
            .group(1)!;
      }

      expect(
        listOf('RESEARCH'),
        compResearchFields.map((spec) => '"${spec.name}"').join(' , '),
      );
      expect(
        listOf('MORE'),
        [
          ...compMoreFields.map((spec) => '"${spec.name}"'),
          '"deviceModel"',
        ].join(' , '),
      );
    },
  );

  test(
    '측정 칸의 이름은 서버의 AppComp.FIELDS와 같다: 앱이 보내고 채우는 칸, 가짜 서버가 돌려주는 칸 (PR 전 검토)',
    () {
      // 서버의 칸 목록 (앱의 GET이 돌려주는 form의 열쇠와 차례. 서버 시험은 그 열쇠만 있는지 본다)
      final java = File(
        '../backend/src/main/java/backend/body/model/dto/AppComp.java',
      ).readAsStringSync();
      final list = RegExp(r'FIELDS = List\.of\(([^)]*)\)')
          .firstMatch(java)!
          .group(1)!;
      final server = [
        for (final match in RegExp(r'"(\w+)"').allMatches(list))
          match.group(1)!,
      ];
      expect(server, hasLength(18));
      // 앱이 보내는 칸 (검사일, 검사 시각, 숫자 칸을 화면의 차례대로, 기종)이고 받은 측정으로 채우는 칸
      expect([
        'measuredDate',
        'measuredTime',
        for (final spec in [
          ...compBasicFields,
          ...compResearchFields,
          ...compMoreFields,
        ])
          spec.name,
        'deviceModel',
      ], server);
      // 가짜 서버가 만드는 측정의 칸 (models_test와 이 화면의 시험이 쓰는 목록)
      expect(compFormFields, server);
    },
  );

  testWidgets(
    '앱이 스스로 가진 글자(제목, 칸 이름, 안내, 상자, 동의, 단추, 칸의 예)는 웹의 체성분 화면(body-composition.jsp, comp-field.jspf)과 같은 글자다',
    (tester) async {
      // JSP의 글자: 주석을 빼고, EL과 태그를 빈칸으로 바꾸고, 빈칸을 하나로. 칸의 예와 기다리는 글자(data-wait)는 태그 안에 있어 따로 더한다
      final jsp = ['body-composition.jsp', 'comp-field.jspf']
          .map(
            (name) =>
                File('../backend/src/main/webapp/WEB-INF/views/member/$name')
                    .readAsStringSync(),
          )
          .join(' ');
      final attributes = RegExp(r'(?:placeholder|data-wait)="([^"]*)"')
          .allMatches(jsp)
          .map((match) => match.group(1)!)
          .join(' ');
      final jspText =
          '${jsp.replaceAll(RegExp(r'<%--[\s\S]*?--%>'), ' ').replaceAll(RegExp(r'\$\{[^}]*\}'), ' ').replaceAll(RegExp(r'<[^>]+>'), ' ')} $attributes'
              .replaceAll(RegExp(r'\s+'), ' ');
      // 웹이 EL로 넣는 글자를 JSP의 글자에 더한다: c:set의 값(칸 이름, 단위, 예), 그 값으로 만든 칸 이름 ("체중 (kg)",
      // comp-field.jspf의 label과 같은 모양), EL 안의 글자 (제목, 단추 이름)
      final setValues = <String, String>{};
      final webWords = <String>[];
      for (final match in RegExp(
        r'<c:set var="(\w+)" value="([^"]*)" />|comp-field\.jspf',
      ).allMatches(jsp)) {
        if (match.group(1) != null) {
          setValues[match.group(1)!] = match.group(2)!;
          webWords.add(match.group(2)!);
        } else {
          final unit = setValues['fu'] ?? '';
          webWords.add(
            unit.isEmpty ? setValues['fl']! : '${setValues['fl']} ($unit)',
          );
        }
      }
      for (final el in RegExp(r'\$\{[^}]*\}').allMatches(jsp)) {
        for (final word in RegExp(r"'([^']+)'").allMatches(el.group(0)!)) {
          webWords.add(word.group(1)!);
        }
      }
      final webText = '$jspText ${webWords.join(' ')}';
      // 앱에만 있는 글 (까닭)
      final appOnly = [
        // 웹은 목록의 점을 CSS로 그린다
        '•',
        // 웹의 날짜 칸과 시각 칸은 브라우저가 그린다
        mealDayBoxText(koreaToday()),
        '2026. 11. 23.',
        '--:--',
      ];
      final checked = <String>{};

      // 서버가 보낸 값과 웹이 값으로 넣는 글자, 앱에만 있는 글을 빼고 남은 조각이 JSP의 글자에 있어야 한다
      void compare(List<String> sent) {
        final removed = <String>[...sent, ...appOnly, '\uFFFC']
          ..sort((a, b) => b.length.compareTo(a.length));
        final icons = find
            .descendant(of: find.byType(Icon), matching: find.byType(RichText))
            .evaluate()
            .map((element) => element.widget)
            .toSet();
        final shown = tester
            .widgetList<RichText>(
              find.descendant(
                of: find.byType(CompFormPage),
                matching: find.byType(RichText),
              ),
            )
            .where((widget) => !icons.contains(widget));
        for (final widget in shown) {
          final whole = plain(widget.text.toPlainText());
          var text = whole;
          for (final part in removed) {
            text = text.replaceAll(part, '\u0000');
          }
          for (final piece in text.split('\u0000')) {
            final fragment = piece.trim();
            if (fragment.isNotEmpty) {
              expect(webText, contains(fragment), reason: whole);
              checked.add(fragment);
            }
          }
        }
      }

      // 처음 넣기: 동의 칸, 두 묶음을 펼친 칸들
      final (:server, :api) = loggedIn();
      await showPage(tester, api);
      await tapShown(
        tester,
        shownText('연구항목 (제지방량, 기초대사량, 내장지방레벨, 허리둘레, 복부지방률)'),
      );
      await tapShown(
        tester,
        shownText('더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)'),
      );
      compare([]);
      // 맞춰 보기에 걸린 고치기: 폼의 문구, 상자, "확인", 계산한 값, [이대로 저장], 이 측정 지우기
      await tester.pumpWidget(const SizedBox());
      server.answerJson(
        readKey,
        compDetailJson(
          form: const {
            'measuredDate': '2026-11-23',
            'weightKg': '69.8',
            'deviceModel': 'InBody270S',
          },
          check: mismatchCheck,
        ),
      );
      await showPage(tester, api, hasComps: true, compId: 140);
      await tapShown(
        tester,
        shownText('연구항목 (제지방량, 기초대사량, 내장지방레벨, 허리둘레, 복부지방률)'),
      );
      compare([mismatch, '20.9', '22.8']);

      expect(
        checked,
        containsAll([
          '인바디 같은 체성분 결과지의 값을 옮겨 적어요. 검사일 말고는 비워 둘 수 있어요. 제지방량, 체지방률, BMI는 비워 두면 다른 칸으로 계산해 채워요 (BMI는 몸 정보의 키로).',
          '검사일',
          '검사 시각 (비워도 돼요)',
          '체중 (kg)',
          '예: 68.0',
          '체지방률 (%)',
          '내장지방레벨',
          'BMI (kg/m²)',
          '위상각 (°)',
          '기종',
          '예: InBody270S',
          '연구항목 (제지방량, 기초대사량, 내장지방레벨, 허리둘레, 복부지방률)',
          '더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)',
          '체성분 측정값을 내 기록과 체성분 기준 하루 칼로리를 계산하는 데 쓰는 것에 동의해요. (필수)',
          '찍먹 서버에만 저장하고 AI에는 보내지 않아요. 몸 화면의 "체성분 모두 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
          '결과지와 한 번 더 확인해 주세요',
          '결과지가 맞을 수도 있어요. 결과지와 같으면 "이대로 저장"을 눌러 주세요.',
          '확인',
          '비워 두어 계산한 값:',
          '체성분 직접 입력',
          '체성분 측정',
          '저장',
          '이대로 저장',
          '이 측정 지우기',
          '이 측정 한 줄을 바로 지워요. 되돌릴 수 없어요.',
          '측정 지우기',
        ]),
      );
    },
  );

  // ---- 결과지 확인 (JM-149): 결과지 사진 화면이 AI로 읽은 값을 확인하는 화면 ----

  const sheetSaveKey = 'POST /api/me/body/sheet/save';
  const consentMessage = '체성분을 저장하려면 동의가 필요해요.';
  const consentText = '체성분 측정값을 내 기록과 체성분 기준 하루 칼로리를 계산하는 데 쓰는 것에 동의해요. (필수)';
  const expiredHint = '읽은 지 오래되어 사진과 신체변화는 지웠어요. 칸은 그대로 저장할 수 있어요.';

  // 가린 결과지 사진의 모양을 한 작은 PNG (크게 보기 창이 그린다)
  Uint8List sheetPng() {
    final image = img.Image(width: 30, height: 40);
    img.fill(image, color: img.ColorRgb8(255, 255, 255));
    return Uint8List.fromList(img.encodePng(image));
  }

  // 결과지 확인 화면을 띄운다 (결과지 사진 화면이 여는 것과 같다). 돌아갈 때 들고 간 몸을 popped에 적는다
  Future<List<MyBody?>> showSheet(
    WidgetTester tester,
    ApiClient api, {
    Map<String, dynamic>? sheet,
    Uint8List? photo,
  }) async {
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final popped = <MyBody?>[];
    final read = AppSheet.fromJson(sheet ?? appSheetJson());
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: GlobalMaterialLocalizations.delegates,
        supportedLocales: const [Locale('ko')],
        locale: const Locale('ko'),
        home: Builder(
          builder: (context) => Scaffold(
            body: TextButton(
              onPressed: () async {
                popped.add(
                  await Navigator.of(context).push<MyBody>(
                    MaterialPageRoute(
                      builder: (context) => CompFormPage(
                        api: api,
                        hasComps: read.info.hasComps,
                        sheet: read,
                        sheetPhoto: photo,
                      ),
                    ),
                  ),
                );
              },
              child: const Text('열기'),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('열기'));
    await tester.pumpAndSettle();
    return popped;
  }

  test(
    '결과지 확인의 묶음은 체성분의 모든 칸을 한 번씩 담는다 (웹의 body-composition.jsp와 같은 묶음과 차례)',
    () {
      expect(compSheetGroups.map((group) => group.$1), [
        '몸무게',
        '근육',
        '지방',
        '몸속 물과 무기질',
        '에너지와 점수',
      ]);
      final names = [for (final group in compSheetGroups) ...group.$2];
      final specs = [
        for (final spec in [
          ...compBasicFields,
          ...compResearchFields,
          ...compMoreFields,
        ])
          spec.name,
      ];
      expect(names.toSet(), hasLength(names.length));
      expect(names.toSet(), specs.toSet());
    },
  );

  testWidgets(
    '결과지 확인 (JM-149): 웹과 같은 차례의 안내, 묶음과 줄, 읽은 값, 신체변화, 동의의 안내, [확인하고 저장]',
    (tester) async {
      final (:server, :api) = loggedIn();
      await showSheet(tester, api, photo: sheetPng());

      expect(find.text('결과지 확인'), findsOneWidget);
      const readHint =
          'AI가 결과지에서 숫자 칸 15개를 읽어 뜻별로 묶었어요. 사진과 다른 칸만 고친 뒤 "확인하고 저장"을 눌러 주세요. 빈칸은 AI가 읽지 못한 칸이에요.';
      expect(shownText(readHint), findsOneWidget);
      expect(shownText('BMI는 결과지의 신장 173.4 cm로 맞춰 봐요.'), findsOneWidget);
      expect(shownText(expiredHint), findsNothing);
      expect(find.text('결과지 사진 보기'), findsOneWidget);
      // 직접 입력 화면의 안내와 접는 묶음은 없다
      expect(shownText('연구항목'), findsNothing);
      expect(find.byType(CompFlagTag), findsNothing);

      // 묶음의 제목과 줄의 이름이 위에서부터 웹과 같은 차례
      final order = [
        shownText(readHint),
        shownText('측정'),
        shownRich('기종'),
        shownRich('검사일'),
        shownRich('시각'),
        shownText('몸무게'),
        shownRich('체중'),
        shownRich('BMI'),
        shownText('근육'),
        shownRich('골격근량'),
        shownRich('제지방량'),
        shownRich('단백질'),
        shownText('지방'),
        shownRich('체지방량'),
        shownRich('체지방률'),
        shownRich('내장지방레벨'),
        shownRich('허리둘레'),
        shownRich('복부지방률'),
        shownText('몸속 물과 무기질'),
        shownRich('체수분'),
        shownRich('무기질'),
        shownText('에너지와 점수'),
        shownRich('기초대사량'),
        shownRich('인바디점수'),
        shownRich('위상각'),
        shownText('결과지의 지난 측정 2개도 가져오기'),
        shownText('어떤 측정인지 보기'),
        shownText(consentText),
        shownText(
          '확인한 값은 찍먹 서버에만 저장해요. 결과지 사진은 칸을 읽는 데만 쓰고 저장하지 않아요. 몸 화면의 "체성분 모두 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
        ),
        find.widgetWithText(FilledButton, '확인하고 저장'),
      ];
      for (var i = 0; i < order.length; i++) {
        expect(order[i], findsOneWidget, reason: '$i');
        if (i > 0) {
          expect(
            topOf(tester, order[i]),
            greaterThan(topOf(tester, order[i - 1])),
            reason: '$i',
          );
        }
      }
      // 한 줄: 이름, 칸, 단위가 같은 높이에 왼쪽부터
      final label = tester.getRect(shownRich('체중'));
      final value = tester.getRect(fieldOf('체중 (kg)'));
      final unit = tester.getRect(
        find.descendant(of: find.byType(Row), matching: find.text('kg')).first,
      );
      expect(value.left, greaterThan(label.left));
      expect(unit.left, greaterThan(value.right));
      expect(value.width, 104);
      expect((label.center.dy - value.center.dy).abs(), lessThan(4));

      // 읽은 값 (읽지 못한 칸은 비어 있다), 검사일과 시각
      expect(textOf(tester, '체중 (kg)'), '68.0');
      expect(textOf(tester, '인바디점수 (점)'), '71');
      expect(textOf(tester, '무기질 (kg)'), '3.66');
      expect(textOf(tester, '허리둘레 (cm)'), '');
      expect(textOf(tester, '기종'), 'InBody270S');
      expect(find.text('2026. 11. 19.'), findsOneWidget);
      expect(find.text('20:50'), findsOneWidget);
      // 숫자 칸은 오른쪽에 붙이고 굵게 (웹의 .comp-row input)
      expect(
        tester.widget<CommentInputField>(fieldOf('체중 (kg)')).rowValue,
        isTrue,
      );
      expect(tester.widget<CommentInputField>(fieldOf('기종')).rowValue, isFalse);

      // 신체변화: 고르지 않은 채로, 어떤 측정인지는 접혀 있다
      expect(
        tester
            .widget<CheckboxListTile>(
              find.ancestor(
                of: shownText('결과지의 지난 측정 2개도 가져오기'),
                matching: find.byType(CheckboxListTile),
              ),
            )
            .value,
        isFalse,
      );
      const nowRow =
          '2026년 11월 19일 20:50 체중 68.0 kg, 골격근량 30.8 kg, 체지방률 20.0% (지금 측정)';
      const pastRow =
          '2026년 10월 27일 00:04 체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%';
      expect(shownRich(nowRow), findsNothing);
      await tapShown(tester, shownText('어떤 측정인지 보기'));
      expect(shownRich(nowRow), findsOneWidget);
      expect(shownRich(pastRow), findsOneWidget);
      expect(
        shownRich('2026년 9월 1일 08:10 체중 69.0 kg, 골격근량 30.2 kg, 체지방률 22.0%'),
        findsOneWidget,
      );
      // 가져오지 않는 줄(지금 측정)은 옅게
      expect(
        tester.widget<RichText>(shownRich(nowRow)).text.style!.color,
        AppColors.hint,
      );
      expect(
        tester.widget<RichText>(shownRich(pastRow)).text.style!.color,
        AppColors.text,
      );
      await tapShown(tester, shownText('어떤 측정인지 보기'));
      expect(shownRich(nowRow), findsNothing);
      expect(find.widgetWithText(OutlinedButton, '이대로 저장'), findsNothing);
      expect(server.received, isEmpty);
    },
  );

  testWidgets('결과지 사진 보기: 가린 사진을 화면 가득 보이고, [닫기]나 아무 곳을 누르면 닫는다', (
    tester,
  ) async {
    final (:server, :api) = loggedIn();
    await showSheet(tester, api, photo: sheetPng());
    final photo = find.bySemanticsLabel('회원번호를 가린 결과지 사진');
    expect(photo, findsNothing);

    await tapShown(tester, find.text('결과지 사진 보기'));
    expect(photo, findsOneWidget);
    await tapShown(tester, find.widgetWithText(OutlinedButton, '닫기'));
    expect(photo, findsNothing);

    await tapShown(tester, find.text('결과지 사진 보기'));
    expect(photo, findsOneWidget);
    await tester.tapAt(const Offset(400, 2900));
    await tester.pumpAndSettle();
    expect(photo, findsNothing);
    expect(find.text('결과지 확인'), findsOneWidget);
    expect(server.received, isEmpty);
  });

  testWidgets('사진을 받지 못한 확인 화면(사진 없음)에는 결과지 사진 보기가 없다', (tester) async {
    final (:server, :api) = loggedIn();
    await showSheet(tester, api);
    expect(find.text('결과지 사진 보기'), findsNothing);
    expect(find.text('결과지 확인'), findsOneWidget);
    expect(server.received, isEmpty);
  });

  testWidgets(
    '[확인하고 저장]: 읽은 값의 열쇠, 고른 지난 측정, 동의를 보낸다. 걸리면 서버가 다시 본 신체변화와 칸의 문구, 읽은 값이 사라졌으면 그 안내와 열쇠 없이',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showSheet(tester, api, photo: sheetPng());
      final token = sheetInfoJson()['token'] as String;

      // 지난 측정도 가져오기를 고르고 검사일을 바꿔 보낸다. 동의는 하지 않았다
      await tapShown(tester, shownText('결과지의 지난 측정 2개도 가져오기'));
      await tester.enterText(input('체중 (kg)'), '68.4');
      server.answers[sheetSaveKey] = jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'test',
        'fieldErrors': [
          {'field': 'consent', 'message': consentMessage},
        ],
        'check': {'computed': <String, String>{}, 'mismatches': <Object>[]},
        'sheet': sheetInfoJson(
          importable: 1,
          history: [
            sheetHistoryJson(
              '2026년 11월 19일 20:50',
              '체중 68.0 kg, 골격근량 30.8 kg, 체지방률 20.0%',
              importable: false,
              note: '지금 측정',
            ),
            sheetHistoryJson(
              '2026년 10월 27일 00:04',
              '체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%',
              importable: false,
              note: '이미 있는 날',
            ),
            sheetHistoryJson(
              '2026년 9월 1일 08:10',
              '체중 69.0 kg, 골격근량 30.2 kg, 체지방률 22.0%',
            ),
          ],
        ),
      }, status: 400);
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));

      final first = jsonDecode(lastRequest(server, sheetSaveKey).body);
      expect(first['read'], token);
      expect(first['history'], isTrue);
      expect(first['consent'], isFalse);
      expect(first['accept'], isFalse);
      expect(first['weightKg'], '68.4');
      expect(first['inbodyScore'], '71');
      expect(first['waistCm'], '');
      expect(first['measuredDate'], '2026-11-19');
      expect(first['measuredTime'], '20:50');
      expect(first['deviceModel'], 'InBody270S');
      expect(popped, isEmpty);
      // 동의 칸 아래의 문구, 서버가 다시 본 신체변화 (고른 것은 그대로)
      expect(shownText(consentMessage), findsOneWidget);
      expect(
        tester
            .widget<CheckboxListTile>(
              find.ancestor(
                of: shownText('결과지의 지난 측정 1개도 가져오기'),
                matching: find.byType(CheckboxListTile),
              ),
            )
            .value,
        isTrue,
      );
      await tapShown(tester, shownText('어떤 측정인지 보기'));
      expect(
        shownRich(
          '2026년 10월 27일 00:04 체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0% (이미 있는 날)',
        ),
        findsOneWidget,
      );

      // 같은 검사일시의 측정이 있고 읽은 값도 사라졌다: 검사일 아래에 문구, 사라졌다는 안내, 사진 보기와 신체변화는 없다
      const duplicate = '이 검사일시의 측정이 이미 있어요. 목록에서 그 측정을 고치거나, 검사 시각을 넣어 주세요.';
      server.answers[sheetSaveKey] = jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'test',
        'fieldErrors': [
          {'field': 'measuredDate', 'message': duplicate},
        ],
        'check': null,
        'sheet': sheetInfoJson(
          token: null,
          history: [],
          importable: 0,
          hasComps: true,
        ),
      }, status: 400);
      await tapShown(tester, shownText(consentText));
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      final second = jsonDecode(lastRequest(server, sheetSaveKey).body);
      expect(second['read'], token);
      expect(second['history'], isTrue);
      expect(second['consent'], isTrue);
      expect(shownText(duplicate), findsOneWidget);
      expect(
        topOf(tester, shownText(duplicate)),
        greaterThan(topOf(tester, shownRich('시각'))),
      );
      expect(shownText(expiredHint), findsOneWidget);
      expect(shownText('BMI는 결과지의 신장 173.4 cm로 맞춰 봐요.'), findsNothing);
      expect(find.text('결과지 사진 보기'), findsNothing);
      expect(shownText('어떤 측정인지 보기'), findsNothing);
      expect(shownText(consentMessage), findsNothing);
      // 서버가 측정이 있다고 다시 알려 주어 동의 칸도 사라졌다 (웹이 다시 그릴 때와 같다, PR 전 검토)
      expect(shownText(consentText), findsNothing);
      // 칸에 쓴 것은 그대로
      expect(textOf(tester, '체중 (kg)'), '68.4');

      // 시각을 지우고 다시: 열쇠 없이, 지난 측정 없이 보내고 받은 몸을 들고 돌아간다
      server.answerJson(
        sheetSaveKey,
        myBodyJson(
          hasComps: true,
          compHint: null,
          comps: [compRowJson(source: '결과지 사진')],
          compNotice: '체성분 측정을 저장했어요. 읽은 지 오래되어 지난 측정은 가져오지 못했어요.',
        ),
      );
      await tapShown(tester, find.byTooltip('검사 시각 지우기'));
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      final third = jsonDecode(lastRequest(server, sheetSaveKey).body);
      expect(third['read'], isNull);
      expect(third['history'], isFalse);
      // 동의 칸이 없어 동의는 보내지 않는다 (측정이 있으면 서버도 묻지 않는다)
      expect(third['consent'], isFalse);
      expect(third['measuredTime'], isNull);
      expect(popped, hasLength(1));
      expect(
        popped.single!.compNotice,
        '체성분 측정을 저장했어요. 읽은 지 오래되어 지난 측정은 가져오지 못했어요.',
      );
    },
  );

  testWidgets(
    '읽은 값이 맞춰 보기에 걸렸으면 처음부터 노란 칸과 "확인", 상자, [이대로 저장]. 비워 둔 칸의 계산한 값과 읽은 칸의 문구는 그 줄 아래에',
    (tester) async {
      final (:server, :api) = loggedIn();
      const bmrMessage = '기초대사량은 500 ~ 5,000 kcal 사이로, 정수로 적어 주세요.';
      final popped = await showSheet(
        tester,
        api,
        sheet: appSheetJson(
          form: {...sheetFormA, 'bmi': null, 'bmrKcal': '15450'},
          fieldErrors: [
            {'field': 'bmrKcal', 'message': bmrMessage},
          ],
          check: {
            'computed': {'bmi': '22.6'},
            'mismatches': [
              {
                'no': 1,
                'message': mismatch,
                'fields': [
                  'weightKg',
                  'bodyFatKg',
                  'totalBodyWaterL',
                  'proteinKg',
                  'mineralKg',
                ],
              },
            ],
          },
          sheet: sheetInfoJson(history: [], importable: 0, hasComps: true),
        ),
      );

      expect(shownText('결과지와 한 번 더 확인해 주세요'), findsOneWidget);
      expect(shownText(mismatch), findsOneWidget);
      expect(find.byType(CompFlagTag), findsNWidgets(5));
      for (final label in ['체중', '체지방량', '체수분', '단백질', '무기질']) {
        expect(shownRich('$label ￼'), findsOneWidget, reason: label);
      }
      expect(
        tester.widget<CommentInputField>(fieldOf('체중 (kg)')).flagged,
        isTrue,
      );
      expect(
        tester.widget<CommentInputField>(fieldOf('골격근량 (kg)')).flagged,
        isFalse,
      );
      // 상자는 측정 묶음보다 위에
      expect(
        topOf(tester, shownText('측정')),
        greaterThan(topOf(tester, shownText(mismatch))),
      );
      // BMI 줄 아래의 계산한 값, 기초대사량 줄 아래의 문구
      expect(shownText('비워 두어 계산한 값: 22.6 kg/m²'), findsOneWidget);
      expect(
        topOf(tester, shownText('비워 두어 계산한 값: 22.6 kg/m²')),
        greaterThan(topOf(tester, shownRich('BMI'))),
      );
      expect(
        topOf(tester, shownText('비워 두어 계산한 값: 22.6 kg/m²')),
        lessThan(topOf(tester, shownText('근육'))),
      );
      expect(shownText(bmrMessage), findsOneWidget);
      expect(
        topOf(tester, shownText(bmrMessage)),
        greaterThan(topOf(tester, shownRich('기초대사량'))),
      );
      expect(
        topOf(tester, shownText(bmrMessage)),
        lessThan(topOf(tester, shownRich('인바디점수'))),
      );
      // 측정이 있는 회원이라 동의 칸이 없고, 신체변화가 없으면 그 상자도 없다
      expect(shownText(consentText), findsNothing);
      expect(shownText('어떤 측정인지 보기'), findsNothing);

      // [이대로 저장]은 accept를 실어 보낸다
      server.answerJson(
        sheetSaveKey,
        myBodyJson(hasComps: true, compHint: null),
      );
      await tester.enterText(input('기초대사량 (kcal)'), '1545');
      await tapShown(tester, find.widgetWithText(OutlinedButton, '이대로 저장'));
      final json = jsonDecode(lastRequest(server, sheetSaveKey).body);
      expect(json['accept'], isTrue);
      expect(json['bmrKcal'], '1545');
      expect(json['bmi'], '');
      expect(json['history'], isFalse);
      expect(json['consent'], isFalse);
      expect(popped, hasLength(1));
    },
  );

  testWidgets(
    '저장하는 동안은 [결과지 사진 보기]를 누를 수 없고, 저장하면 이 화면을 닫고 받은 몸을 들고 돌아간다 (PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showSheet(tester, api, photo: sheetPng());
      final answer = Completer<http.Response>();
      server.held[sheetSaveKey] = answer.future;
      await tapShown(tester, shownText(consentText));
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(find.widgetWithText(FilledButton, '저장하는 중…'), findsOneWidget);
      // 사진 막대는 막혔다: 눌러도 사진 창이 뜨지 않는다 (떴으면 저장한 뒤 이 화면 대신 사진 창이 닫혔다)
      final bar = find.widgetWithText(OutlinedButton, '결과지 사진 보기');
      expect(tester.widget<OutlinedButton>(bar).onPressed, isNull);
      await tester.tap(bar, warnIfMissed: false);
      await tester.pumpAndSettle();
      expect(find.bySemanticsLabel('회원번호를 가린 결과지 사진'), findsNothing);

      answer.complete(jsonResponse(myBodyJson(hasComps: true, compHint: null)));
      await tester.pumpAndSettle();
      expect(find.byType(CompFormPage), findsNothing);
      expect(popped, hasLength(1));
      expect(popped.single, isNotNull);
    },
  );

  testWidgets(
    'AI가 검사일을 읽지 못했으면 검사일 칸을 비워 두고 빈 채로 보낸다. 고르면 그 날로 (웹과 서버처럼 회원이 고른다, PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      const dateMessage = '검사일을 넣어 주세요.';
      final popped = await showSheet(
        tester,
        api,
        sheet: appSheetJson(
          form: {...sheetFormA, 'measuredDate': null, 'measuredTime': null},
          fieldErrors: [
            {'field': 'measuredDate', 'message': dateMessage},
          ],
          check: null,
          sheet: sheetInfoJson(history: [], importable: 0, hasComps: true),
        ),
      );
      final today = koreaToday();
      expect(shownText('----. --. --.'), findsOneWidget);
      expect(shownText(mealDayBoxText(today)), findsNothing);
      expect(shownText(dateMessage), findsOneWidget);

      server.answers[sheetSaveKey] = jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'test',
        'fieldErrors': [
          {'field': 'measuredDate', 'message': dateMessage},
        ],
        'check': null,
        'sheet': sheetInfoJson(history: [], importable: 0, hasComps: true),
      }, status: 400);
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(
        jsonDecode(lastRequest(server, sheetSaveKey).body)['measuredDate'],
        '',
      );
      expect(shownText('----. --. --.'), findsOneWidget);
      expect(popped, isEmpty);

      // 고르는 창은 오늘로 열린다. 1일을 고르면 그 날을 보낸다
      await tapShown(tester, shownText('----. --. --.'));
      expect(
        tester
            .widget<DatePickerDialog>(find.byType(DatePickerDialog))
            .initialDate,
        today,
      );
      await tester.tap(find.text('1'));
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      final picked = DateTime(today.year, today.month, 1);
      expect(shownText(mealDayBoxText(picked)), findsOneWidget);
      server.answerJson(
        sheetSaveKey,
        myBodyJson(hasComps: true, compHint: null),
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(
        jsonDecode(lastRequest(server, sheetSaveKey).body)['measuredDate'],
        compDateText(picked),
      );
      expect(popped, hasLength(1));
    },
  );

  testWidgets(
    '동의 칸은 서버가 답마다 다시 구한 hasComps로, 지난 측정 고르기는 보낸 그대로 다시 그린다 (웹이 확인 화면을 다시 그리는 것과 같다, PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      await showSheet(
        tester,
        api,
        sheet: appSheetJson(sheet: sheetInfoJson(hasComps: true)),
      );
      // 측정이 있는 회원이라 동의 칸이 없다. 지난 측정 2개도 가져오기를 고른다
      expect(shownText(consentText), findsNothing);
      await tapShown(tester, shownText('결과지의 지난 측정 2개도 가져오기'));

      const weightMessage = '체중은 25 ~ 250 kg 사이로, 소수 첫째 자리까지 적어 주세요.';
      http.Response refused({
        required bool hasComps,
        required int importable,
        List<Map<String, dynamic>>? history,
      }) {
        return jsonResponse({
          'code': 'INVALID_REQUEST',
          'message': '요청 내용이 올바르지 않습니다.',
          'traceId': 'test',
          'fieldErrors': [
            {'field': 'weightKg', 'message': weightMessage},
          ],
          'check': null,
          'sheet': sheetInfoJson(
            hasComps: hasComps,
            importable: importable,
            history: history,
          ),
        }, status: 400);
      }

      // 그사이 다른 곳에서 체성분을 모두 지웠고, 보낸 검사일로는 가져올 줄이 없다: 동의 칸이 나오고 고르는 칸은 숨는다
      server.answers[sheetSaveKey] = refused(
        hasComps: false,
        importable: 0,
        history: [
          sheetHistoryJson(
            '2026년 11월 19일 20:50',
            '체중 68.0 kg, 골격근량 30.8 kg, 체지방률 20.0%',
            importable: false,
            note: '지금 측정',
          ),
        ],
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(
        jsonDecode(lastRequest(server, sheetSaveKey).body)['history'],
        isTrue,
      );
      expect(shownText(weightMessage), findsOneWidget);
      expect(shownText(consentText), findsOneWidget);
      expect(shownText('결과지의 신체변화에서 가져올 지난 측정이 없어요.'), findsOneWidget);

      // 다시 보내면 숨은 칸은 고르지 않은 것으로 간다. 그사이 측정이 생겼고 가져올 줄도 다시 생겼다:
      // 동의 칸은 숨고, 고르는 칸은 풀린 채로 돌아온다
      server.answers[sheetSaveKey] = refused(hasComps: true, importable: 2);
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      final second = jsonDecode(lastRequest(server, sheetSaveKey).body);
      expect(second['history'], isFalse);
      expect(second['consent'], isFalse);
      expect(shownText(consentText), findsNothing);
      expect(
        tester
            .widget<CheckboxListTile>(
              find.ancestor(
                of: shownText('결과지의 지난 측정 2개도 가져오기'),
                matching: find.byType(CheckboxListTile),
              ),
            )
            .value,
        isFalse,
      );
    },
  );

  testWidgets(
    '저장의 답을 받지 못한 뒤 다시 저장해 읽은 값이 사라졌으면, 오래되었다거나 그대로 저장하라고 하지 않는다 (목록을 보라는 문구와 함께, PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final popped = await showSheet(
        tester,
        api,
        sheet: appSheetJson(sheet: sheetInfoJson(hasComps: true)),
      );
      // 서버 앞단의 504: 뒤의 서버가 저장하고 읽은 값을 지웠을 수 있다
      server.answers[sheetSaveKey] = http.Response(
        '<html>504 Gateway Time-out</html>',
        504,
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(shownText(compMaybeSavedText), findsOneWidget);

      const duplicate = '이 검사일시의 측정이 이미 있어요. 목록에서 그 측정을 고치거나, 검사 시각을 넣어 주세요.';
      server.answers[sheetSaveKey] = jsonResponse({
        'code': 'INVALID_REQUEST',
        'message': '요청 내용이 올바르지 않습니다.',
        'traceId': 'test',
        'fieldErrors': [
          {'field': 'measuredDate', 'message': duplicate},
        ],
        'check': null,
        'sheet': sheetInfoJson(
          token: null,
          history: [],
          importable: 0,
          hasComps: true,
        ),
      }, status: 400);
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(shownText(duplicate), findsOneWidget);
      expect(shownText('읽은 값이 지워져 사진과 신체변화는 보이지 않아요.'), findsOneWidget);
      expect(shownText(expiredHint), findsNothing);
      expect(shownText(compMaybeSavedText), findsOneWidget);
      expect(popped, isEmpty);
    },
  );

  testWidgets('글자를 키워도 결과지 확인의 칸 이름과 단위는 폭이 따라 넓어져 한 줄이다 (PR 전 검토)', (
    tester,
  ) async {
    tester.platformDispatcher.textScaleFactorTestValue = 1.3;
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final (:server, :api) = loggedIn();
    await showSheet(tester, api);
    // 시험의 글꼴은 글자마다 폭이 글자 크기만큼이다: "검사일"은 16 x 1.3 x 3 = 62.4라 폭 56에서는 두 줄이 된다
    for (final label in ['검사일', '시각']) {
      final paragraph = tester.renderObject<RenderParagraph>(shownRich(label));
      expect(
        paragraph.size.height,
        lessThan(paragraph.preferredLineHeight * 1.5),
        reason: label,
      );
    }
    expect(
      tester
          .getSize(
            find
                .ancestor(
                  of: find.text('kg/m²'),
                  matching: find.byType(SizedBox),
                )
                .first,
          )
          .width,
      closeTo(44 * 1.3, 0.01),
    );
    expect(server.received, isEmpty);
  });
}
