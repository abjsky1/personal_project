import 'dart:async';
import 'dart:convert';
import 'dart:ui' as ui;

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:image/image.dart' as img;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/comp_form_page.dart';
import 'package:jjikmuk/comp_sheet_page.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/photo_picker.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 가짜 서버와 가짜 사진 고르기로 결과지 사진 화면을 본다 (JM-149)
// 사진을 고르면 처음 자리의 검은 상자가 놓이고, 끌어 옮기고 크기를 바꾼 자리를 칠한 JPEG를 보내는지,
// 읽은 값을 받으면 결과지 확인 화면을 열고, 거기서 저장하면 받은 몸을 들고 몸 탭으로 돌아가는지 본다
// AI가 읽는 것과 칸 검사는 서버가 한다 (서버의 AppBodySheetApiTest, BodySheetPagesTest)
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final token = 'a' * 64;
  const readKey = 'POST /api/me/body/sheet/read';
  const saveKey = 'POST /api/me/body/sheet/save';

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

  // 흰 바탕의 결과지 사진 (폭 400, 높이 600, PNG). 그림을 읽고 칠하는 것은 휴대폰의 그림 엔진이 한다
  PickedPhoto whitePhoto({int width = 400, int height = 600}) {
    final image = img.Image(width: width, height: height);
    img.fill(image, color: img.ColorRgb8(255, 255, 255));
    return PickedPhoto.of(Uint8List.fromList(img.encodePng(image)));
  }

  // 그림을 읽고 JPEG를 만드는 일은 진짜 시간이 걸린다 (가짜 시간으로는 끝나지 않는다)
  // 진짜 시간을 조금씩 흘려 보내며 다시 그리기를 done이 맞을 때까지 되풀이한다
  Future<void> settleReal(WidgetTester tester, bool Function() done) async {
    for (var i = 0; i < 200 && !done(); i++) {
      await tester.runAsync(
        () => Future<void>.delayed(const Duration(milliseconds: 20)),
      );
      await tester.pump();
    }
    expect(done(), isTrue);
    await tester.pumpAndSettle();
  }

  // 결과지 사진 화면을 띄운다. 돌아갈 때 들고 간 몸을 popped에 적는다 (앞 화면의 [열기]를 눌러 연다)
  // 화면의 높이는 사진이 다 보이지 않을 만큼으로 둔다 (상자를 끌어도 화면이 내려가지 않는지 본다)
  Future<List<MyBody?>> showPage(
    WidgetTester tester,
    ApiClient api,
    FakePicker picker, {
    double height = 700,
  }) async {
    tester.view.physicalSize = Size(800, height);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final popped = <MyBody?>[];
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
                      builder: (context) => CompSheetPage(
                        api: api,
                        hasComps: false,
                        picker: picker,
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

  Future<void> tapShown(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  // 앨범에서 고르고 그림을 다 읽을 때까지 (상자가 보일 때까지)
  Future<void> pickFromAlbum(WidgetTester tester) async {
    await tester.tap(find.widgetWithText(PhotoPickButton, '앨범에서 고르기'));
    await settleReal(
      tester,
      () => find.bySemanticsLabel('회원번호를 가리는 검은 상자').evaluate().isNotEmpty,
    );
  }

  // [가리고 읽기]를 누르고 확인 화면이 열리거나 단추가 돌아올 때까지
  Future<void> readSheet(WidgetTester tester) async {
    await tapShown(tester, find.widgetWithText(FilledButton, '가리고 읽기'));
    await settleReal(
      tester,
      () =>
          find.byType(CompFormPage).evaluate().isNotEmpty ||
          find.widgetWithText(FilledButton, '가리고 읽기').evaluate().isNotEmpty,
    );
  }

  // 보낸 가린 사진 (JPEG를 풀어 픽셀을 본다)
  img.Image sentPhoto(FakeServer server) {
    final request = server.requests[server.received.lastIndexOf(readKey)];
    final photo = multipartParts(request)['photo']!;
    expect(photo.headers, contains('filename="sheet.jpg"'));
    // JPEG의 첫 바이트 (서버가 사진인지 보는 바이트)
    expect(photo.bytes.sublist(0, 3), [0xFF, 0xD8, 0xFF]);
    return img.decodeJpg(Uint8List.fromList(photo.bytes))!;
  }

  // 그 점이 검은지 (JPEG라 조금 번진다)
  bool black(img.Image image, int x, int y) {
    final pixel = image.getPixel(x, y);
    return pixel.r < 40 && pixel.g < 40 && pixel.b < 40;
  }

  bool white(img.Image image, int x, int y) {
    final pixel = image.getPixel(x, y);
    return pixel.r > 215 && pixel.g > 215 && pixel.b > 215;
  }

  test('검은 상자: 옮기면 사진 안에, 크기는 폭 3% 높이 1.5% 이상으로 사진을 넘지 않게. 칠하는 자리는 바깥쪽으로 반올림 (웹과 같다)', () {
    const start = SheetBox.start;
    expect(
      [start.left, start.top, start.width, start.height],
      [1.5, 5.5, 20, 4.5],
    );
    final moved = start.moved(25, 10);
    expect(
      [moved.left, moved.top, moved.width, moved.height],
      [26.5, 15.5, 20, 4.5],
    );
    // 왼쪽 위 밖으로, 오른쪽 아래 밖으로 끌어도 사진 안에 남는다
    final topLeft = start.moved(-50, -50);
    expect([topLeft.left, topLeft.top], [0, 0]);
    final bottomRight = start.moved(500, 500);
    expect([bottomRight.left, bottomRight.top], [80, 95.5]);
    // 크기: 작게 끌면 폭 3%, 높이 1.5%에서 멈추고, 크게 끌면 사진의 오른쪽과 아래에서 멈춘다
    final small = start.resized(-100, -100);
    expect(
      [small.left, small.top, small.width, small.height],
      [1.5, 5.5, 3, 1.5],
    );
    final big = start.resized(500, 500);
    expect([big.width, big.height], [98.5, 94.5]);
    // 400 x 600 사진: 26.5% → 106, 15.5% → 93, (26.5 + 20)% → 186, (15.5 + 4.5)% → 120
    expect(moved.paintRect(400, 600), const Rect.fromLTRB(106, 93, 186, 120));
    // 걸치는 픽셀은 칠한다: 1.5% of 401 = 6.015 → 6, 21.5% of 401 = 86.215 → 87
    final rect = start.paintRect(401, 601);
    expect([rect.left, rect.right], [6, 87]);
  });

  test('가린 사진의 JPEG: 받은 픽셀 그대로 품질 90으로 (image 패키지)', () {
    // 왼쪽 반은 흰색, 오른쪽 반은 검은색인 4 x 2 그림 (한 점에 R, G, B, A)
    final rgba = Uint8List.fromList([
      for (var y = 0; y < 2; y++)
        for (var x = 0; x < 4; x++)
          ...(x < 2 ? [255, 255, 255, 255] : [0, 0, 0, 255]),
    ]);
    final jpeg = encodeSheetJpeg(SheetPixels(rgba, 4, 2));
    expect(jpeg.sublist(0, 3), [0xFF, 0xD8, 0xFF]);
    final decoded = img.decodeJpg(jpeg)!;
    expect([decoded.width, decoded.height], [4, 2]);
    expect(white(decoded, 0, 0), isTrue);
    expect(black(decoded, 3, 1), isTrue);
  });

  testWidgets(
    '고르면 처음 자리의 상자, 끌어 옮기고 크기를 바꾼 자리를 칠해 보내고, 읽은 값으로 확인 화면을 연다. 저장하면 받은 몸을 들고 몸 탭으로',
    (tester) async {
      final (:server, :api) = loggedIn();
      final picker = FakePicker()..next = whitePhoto();
      final popped = await showPage(tester, api, picker);

      // 고르기 전: 웹과 같은 안내, 칸 이름, 두 단추, 사진 없이 직접 입력
      expect(find.text('결과지 사진으로 넣기'), findsOneWidget);
      expect(
        shownText(
          '인바디 같은 체성분 결과지를 찍거나 캡처한 사진을 골라 주세요. 회원번호 칸을 검은 상자로 가린 뒤, 가린 사진만 Google(Gemini)로 보내 칸을 읽어요. 사진은 찍먹에 저장하지 않아요.',
        ),
        findsOneWidget,
      );
      expect(find.text('결과지 사진'), findsOneWidget);
      expect(find.widgetWithText(PhotoPickButton, '사진 찍기'), findsOneWidget);
      expect(find.text('사진 없이 직접 입력'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, '가리고 읽기'), findsNothing);

      await pickFromAlbum(tester);
      // 결과지 사진으로 골랐다 (앱이 닫혔다 다시 열려도 되살리지 않는다)
      expect(picker.asked, [PhotoSource.gallery]);
      expect(picker.askedForSheet, [true]);
      expect(
        shownText(
          '검은 상자를 끌어 회원번호(전화번호) 칸 위에 놓아 주세요. 오른쪽 아래 동그라미를 끌면 크기가 바뀌어요.',
        ),
        findsOneWidget,
      );
      expect(find.widgetWithText(PhotoPickButton, '앨범에서 고르기'), findsNothing);
      expect(find.widgetWithText(OutlinedButton, '다른 사진'), findsOneWidget);

      // 사진은 칸의 폭(400)에서 테두리 1씩을 뺀 398에 그린다. 상자는 처음 자리 (1.5%, 5.5%, 20%, 4.5%)
      final stage = tester.getRect(find.byType(RawImage));
      expect(stage.width, 398);
      expect(stage.height, closeTo(597, 0.01));
      final box = find.bySemanticsLabel('회원번호를 가리는 검은 상자');
      final boxRect = tester.getRect(box);
      expect(boxRect.left - stage.left, closeTo(398 * 0.015, 0.01));
      expect(boxRect.top - stage.top, closeTo(597 * 0.055, 0.01));
      expect(boxRect.width, closeTo(398 * 0.2, 0.01));

      // 상자를 오른쪽으로 25%, 아래로 10% 끈다. 화면은 내려가지 않는다 (누르자마자 상자가 끌기를 맡는다)
      final scroll = tester.state<ScrollableState>(
        find.byType(Scrollable).first,
      );
      expect(scroll.position.maxScrollExtent, greaterThan(0));
      await tester.drag(box, Offset(398 * 0.25, 597 * 0.10));
      await tester.pumpAndSettle();
      expect(scroll.position.pixels, 0);
      expect(tester.getRect(box).left - stage.left, closeTo(398 * 0.265, 0.01));
      expect(tester.getRect(box).top - stage.top, closeTo(597 * 0.155, 0.01));
      // 동그라미를 끌어 폭을 10%, 높이를 2% 늘린다
      await tester.drag(
        find.bySemanticsLabel('상자 크기 바꾸기'),
        Offset(398 * 0.10, 597 * 0.02),
      );
      await tester.pumpAndSettle();
      expect(scroll.position.pixels, 0);
      expect(tester.getRect(box).width, closeTo(398 * 0.30, 0.01));
      expect(tester.getRect(box).height, closeTo(597 * 0.065, 0.01));

      server.answerJson(readKey, appSheetJson());
      await readSheet(tester);

      // 칠한 자리: 400 x 600 사진의 26.5% ~ 56.5%, 15.5% ~ 22% → 106 ~ 226, 93 ~ 132 (바깥쪽으로 반올림)
      final sent = sentPhoto(server);
      expect([sent.width, sent.height], [400, 600]);
      expect(black(sent, 108, 95), isTrue);
      expect(black(sent, 224, 130), isTrue);
      expect(black(sent, 166, 112), isTrue);
      // 처음 자리와 상자 밖은 희다
      expect(white(sent, 40, 45), isTrue);
      expect(white(sent, 166, 140), isTrue);
      expect(white(sent, 240, 112), isTrue);
      expect(
        server
            .requests[server.received.lastIndexOf(readKey)]
            .headers['authorization'],
        'Bearer $token',
      );

      // 결과지 확인 화면: 읽은 값이 칸에 있다
      expect(find.byType(CompFormPage), findsOneWidget);
      expect(find.text('결과지 확인'), findsOneWidget);
      expect(
        tester
            .widget<TextField>(
              find.descendant(
                of: find.byWidgetPredicate(
                  (widget) =>
                      widget is CommentInputField &&
                      widget.label == '인바디점수 (점)',
                ),
                matching: find.byType(TextField),
              ),
            )
            .controller!
            .text,
        '71',
      );

      // 지난 측정도 가져오고 동의해 저장하면, 결과지 사진 화면도 닫고 받은 몸을 들고 돌아간다
      server.answerJson(
        saveKey,
        myBodyJson(
          hasComps: true,
          compHint: null,
          comps: [compRowJson(source: '결과지 사진')],
          compNotice: '체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요.',
        ),
      );
      await tapShown(tester, shownText('결과지의 지난 측정 2개도 가져오기'));
      await tapShown(
        tester,
        shownText('체성분 측정값을 내 기록과 체성분 기준 하루 칼로리를 계산하는 데 쓰는 것에 동의해요. (필수)'),
      );
      await tapShown(tester, find.widgetWithText(FilledButton, '확인하고 저장'));
      expect(find.byType(CompFormPage), findsNothing);
      expect(find.byType(CompSheetPage), findsNothing);
      expect(popped.single!.compNotice, '체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요.');
      final json =
          jsonDecode(server.requests.last.body) as Map<String, dynamic>;
      expect(json['read'], sheetInfoJson()['token']);
      expect(json['history'], isTrue);
      expect(json['consent'], isTrue);
      expect(json['accept'], isFalse);
      expect(json['inbodyScore'], '71');
      expect(json['measuredDate'], '2026-11-19');
      expect(json['measuredTime'], '20:50');
      expect(json['deviceModel'], 'InBody270S');
    },
  );

  testWidgets(
    '읽지 못하면 서버의 문구를 단추 아래에 (단추는 원래대로, 다시 읽을 수 있다). 확인 화면에서 그냥 돌아오면 같은 사진과 상자로 다시 읽는다',
    (tester) async {
      final (:server, :api) = loggedIn();
      final picker = FakePicker()..next = whitePhoto();
      final popped = await showPage(tester, api, picker, height: 2000);
      await pickFromAlbum(tester);

      server.answerJson(readKey, {
        'code': 'BODY_SHEET_NOT_SHEET',
        'message': '체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요.',
        'traceId': 't1',
      }, status: 400);
      await readSheet(tester);
      expect(
        shownText('체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요.'),
        findsOneWidget,
      );
      expect(find.byType(CompFormPage), findsNothing);

      // 오늘의 상한, AI가 답하지 못함도 서버의 문구 그대로
      server.answerJson(readKey, {
        'code': 'BODY_SHEET_LIMIT',
        'message': '오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요.',
        'traceId': 't2',
      }, status: 429);
      await readSheet(tester);
      expect(
        shownText('오늘은 AI가 더 읽을 수 없어요. 내일 다시 하거나 직접 입력해 주세요.'),
        findsOneWidget,
      );
      expect(
        shownText('체성분 결과지를 찾지 못했어요. 결과지 전체가 잘 보이게 다시 찍어 주세요.'),
        findsNothing,
      );

      // 결과지 사진 기능이 없는 서버 (404), 문구 없는 앞단의 오류 (502 HTML)
      server.answers.remove(readKey);
      await readSheet(tester);
      expect(shownText('지금은 결과지를 읽을 수 없어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);

      // 읽으면 확인 화면. 그냥 돌아오면 같은 사진과 상자가 있고, 다시 읽을 수 있다
      server.answerJson(readKey, appSheetJson());
      await readSheet(tester);
      expect(find.byType(CompFormPage), findsOneWidget);
      // 앱이 한국어라 뒤로 단추의 이름이 "뒤로"다 (pageBack은 "Back"을 찾는다)
      await tester.tap(find.byType(BackButton));
      await tester.pumpAndSettle();
      expect(find.byType(CompFormPage), findsNothing);
      expect(find.widgetWithText(FilledButton, '가리고 읽기'), findsOneWidget);
      expect(find.bySemanticsLabel('회원번호를 가리는 검은 상자'), findsOneWidget);
      expect(shownText('지금은 결과지를 읽을 수 없어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
      await readSheet(tester);
      expect(server.received.where((key) => key == readKey), hasLength(5));
      expect(popped, isEmpty);
    },
  );

  testWidgets('사진을 가져오지 못하면 그 문구, 열 수 없는 사진이면 그 문구. [다른 사진]은 고르는 단추로 돌아간다', (
    tester,
  ) async {
    final (:server, :api) = loggedIn();
    final picker = FakePicker();
    await showPage(tester, api, picker, height: 2000);

    // 카메라를 쓰도록 허락하지 않았다 (사진 올리기와 같은 문구)
    picker.error = PlatformException(code: 'camera_access_denied');
    await tapShown(tester, find.widgetWithText(PhotoPickButton, '사진 찍기'));
    expect(
      shownText('카메라를 쓸 수 없어요. 휴대폰 설정에서 찍먹의 카메라 권한을 켜 주세요.'),
      findsOneWidget,
    );
    expect(picker.askedForSheet, [true]);

    // 고르지 않고 닫았다: 그대로
    await tapShown(tester, find.widgetWithText(PhotoPickButton, '앨범에서 고르기'));
    expect(find.widgetWithText(PhotoPickButton, '앨범에서 고르기'), findsOneWidget);

    // 그림이 아닌 바이트
    picker.next = PickedPhoto.of(
      Uint8List.fromList(utf8.encode('not a photo')),
    );
    await tester.tap(find.widgetWithText(PhotoPickButton, '앨범에서 고르기'));
    await settleReal(
      tester,
      () => shownText('이 사진은 열 수 없어요. 다른 사진을 골라 주세요.').evaluate().isNotEmpty,
    );
    expect(find.widgetWithText(PhotoPickButton, '앨범에서 고르기'), findsOneWidget);

    // 고른 뒤 [다른 사진]: 고르는 단추로 돌아가고 문구는 지운다
    picker.next = whitePhoto();
    await pickFromAlbum(tester);
    expect(shownText('이 사진은 열 수 없어요. 다른 사진을 골라 주세요.'), findsNothing);
    await tapShown(tester, find.widgetWithText(OutlinedButton, '다른 사진'));
    expect(find.bySemanticsLabel('회원번호를 가리는 검은 상자'), findsNothing);
    expect(find.widgetWithText(PhotoPickButton, '앨범에서 고르기'), findsOneWidget);
    expect(server.received, isEmpty);
  });

  testWidgets('긴 변이 2048을 넘는 사진은 2048로 줄여 보낸다 (웹의 SEND_SIDE)', (tester) async {
    final (:server, :api) = loggedIn();
    final picker = FakePicker()..next = whitePhoto(width: 1200, height: 2560);
    await showPage(tester, api, picker, height: 2000);
    await pickFromAlbum(tester);
    server.answerJson(readKey, appSheetJson());
    await readSheet(tester);
    final sent = sentPhoto(server);
    expect([sent.width, sent.height], [960, 2048]);
    // 처음 자리의 상자: 1.5% ~ 21.5%, 5.5% ~ 10% → 14 ~ 207, 112 ~ 205
    expect(black(sent, 16, 114), isTrue);
    expect(black(sent, 205, 203), isTrue);
    expect(white(sent, 220, 160), isTrue);
  });

  test('읽지 못했을 때의 문구: 서버의 문구, 기능이 없는 서버, 문구 없는 오류, 답을 받지 못함', () {
    expect(
      sheetReadFailureText(
        ApiException(
          502,
          'BODY_SHEET_FAILED',
          message: '결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.',
        ),
      ),
      '결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.',
    );
    expect(
      sheetReadFailureText(
        ApiException(404, 'NOT_FOUND', message: '요청한 자원을 찾을 수 없습니다.'),
      ),
      '지금은 결과지를 읽을 수 없어요. 잠시 뒤에 다시 시도해 주세요.',
    );
    expect(
      sheetReadFailureText(ApiException(504, null)),
      '결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.',
    );
    expect(
      sheetReadFailureText(Exception('connection closed')),
      '결과지를 읽지 못했어요. 인터넷 연결을 확인하고 다시 해 주세요.',
    );
  });

  test('보내는 사진의 긴 변과 품질은 웹과 같다', () {
    expect(sheetSendSide, 2048);
    expect(sheetQuality, 90);
    // 그림 엔진이 쓰는 줄이는 크기 (ui.TargetImageSize)가 이 파일의 dart:ui와 같은 것을 쓰는지 (가져오기 확인)
    expect(const ui.TargetImageSize(width: 1).width, 1);
  });

  // JPEG에 그 구획(APP1 = 0xE1 등)이 있는지. 사진 데이터(SOS, 0xDA) 앞의 머리 구획들만 본다
  bool hasSegment(Uint8List jpeg, int marker) {
    var at = 2;
    while (at + 3 < jpeg.length && jpeg[at] == 0xFF) {
      final kind = jpeg[at + 1];
      if (kind == 0xDA) {
        return false;
      }
      if (kind == marker) {
        return true;
      }
      at += 2 + (jpeg[at + 2] << 8 | jpeg[at + 3]);
    }
    return false;
  }

  testWidgets(
    '[가리고 읽기]를 누르고 가리는 동안 뒤로 가면 사진을 보내지 않는다 (웹도 사진을 만드는 동안 떠나면 보내지 않는다, PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final picker = FakePicker()..next = whitePhoto();
      final popped = await showPage(tester, api, picker, height: 2000);
      await pickFromAlbum(tester);
      server.answerJson(readKey, appSheetJson());

      await tester.tap(find.widgetWithText(FilledButton, '가리고 읽기'));
      await tester.pump();
      // 뒤로 간다. 닫히는 움직임이 끝나기 전이라 화면은 아직 있다 (mounted)
      await tester.tap(find.byType(BackButton));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 50));
      expect(find.byType(CompSheetPage), findsOneWidget);
      // 진짜 시간을 흘려 가리기를 끝낸다 (가짜 시간은 흐르지 않아 그동안 화면은 닫히는 중이다)
      for (var i = 0; i < 100; i++) {
        await tester.runAsync(
          () => Future<void>.delayed(const Duration(milliseconds: 20)),
        );
        await tester.pump();
      }
      await tester.pumpAndSettle();
      expect(server.received, isEmpty);
      expect(find.byType(CompSheetPage), findsNothing);
      expect(find.byType(CompFormPage), findsNothing);
      expect(popped, [null]);
    },
  );

  testWidgets(
    '읽는 동안은 상자가 움직이지 않고, 답이 오기 전에 뒤로 가면 닫히는 중에 답이 와도 확인 화면을 열지 않는다 (PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final picker = FakePicker()..next = whitePhoto();
      final popped = await showPage(tester, api, picker, height: 2000);
      await pickFromAlbum(tester);
      final answer = Completer<http.Response>();
      server.held[readKey] = answer.future;
      await tester.tap(find.widgetWithText(FilledButton, '가리고 읽기'));
      await settleReal(tester, () => server.received.contains(readKey));

      // 읽는 동안: 상자를 끌어도 그대로 (보낸 사진과 확인 화면의 사진이 같게)
      final box = find.bySemanticsLabel('회원번호를 가리는 검은 상자');
      final before = tester.getRect(box);
      await tester.drag(box, const Offset(60, 20));
      await tester.pumpAndSettle();
      expect(tester.getRect(box), before);
      expect(
        find.widgetWithText(FilledButton, '읽는 중… (5초쯤 걸려요)'),
        findsOneWidget,
      );

      // 뒤로 간다. 닫히는 움직임이 끝나기 전에 답이 온다
      await tester.tap(find.byType(BackButton));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 50));
      answer.complete(jsonResponse(appSheetJson()));
      await tester.pump();
      await tester.pump();
      await tester.pumpAndSettle();
      expect(find.byType(CompFormPage), findsNothing);
      expect(find.byType(CompSheetPage), findsNothing);
      expect(popped, [null]);
      expect(server.received.where((key) => key == readKey), hasLength(1));
    },
  );

  testWidgets(
    '상자를 끄는 중에 다른 손가락이 닿아도 상자가 튀지 않고, 상자를 끄는 동안 동그라미를 잡아도 먼저 잡은 것만 따른다 (웹과 같다, PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final picker = FakePicker()..next = whitePhoto();
      await showPage(tester, api, picker, height: 2000);
      await pickFromAlbum(tester);
      final box = find.bySemanticsLabel('회원번호를 가리는 검은 상자');
      final handle = find.bySemanticsLabel('상자 크기 바꾸기');
      final start = tester.getRect(box);

      // 첫 손가락으로 상자를 오른쪽으로 40 끈다
      final first = await tester.startGesture(start.center);
      await first.moveBy(const Offset(20, 0));
      await first.moveBy(const Offset(20, 0));
      await tester.pump();
      final moved = tester.getRect(box);
      expect(moved.left, closeTo(start.left + 40, 0.01));
      expect(moved.top, closeTo(start.top, 0.01));

      // 둘째 손가락이 상자의 왼쪽 끝에 닿아 아래로 10 움직인다: 상자도 아래로 10만 (두 손가락 사이만큼 튀지 않는다)
      final second = await tester.startGesture(
        moved.centerLeft + const Offset(4, 0),
      );
      await tester.pump();
      expect(tester.getRect(box), moved);
      await second.moveBy(const Offset(0, 10));
      await tester.pump();
      expect(tester.getRect(box).left, closeTo(moved.left, 0.01));
      expect(tester.getRect(box).top, closeTo(moved.top + 10, 0.01));

      // 상자를 끄는 동안 셋째 손가락으로 동그라미를 끌어도 크기는 그대로
      final size = tester.getRect(box).size;
      final third = await tester.startGesture(tester.getCenter(handle));
      await third.moveBy(const Offset(30, 30));
      await tester.pump();
      expect(tester.getRect(box).size, size);
      await third.up();
      await second.up();
      await first.up();
      await tester.pumpAndSettle();
      expect(tester.getRect(box).size, size);

      // 다 떼면 동그라미로 크기를 바꿀 수 있다
      await tester.drag(handle, const Offset(20, 0));
      await tester.pumpAndSettle();
      expect(tester.getRect(box).width, closeTo(size.width + 20, 0.01));
      expect(server.received, isEmpty);
    },
  );

  testWidgets(
    '상자를 끄는 중에 [가리고 읽기]를 눌러 읽지 못하고 돌아와도 다시 상자를 끌 수 있다 (끄던 것을 놓는다, PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final picker = FakePicker()..next = whitePhoto();
      await showPage(tester, api, picker, height: 2000);
      await pickFromAlbum(tester);
      final box = find.bySemanticsLabel('회원번호를 가리는 검은 상자');
      final handle = find.bySemanticsLabel('상자 크기 바꾸기');
      final start = tester.getRect(box);
      // 한 손가락으로 상자를 끄는 중에 다른 손가락으로 [가리고 읽기]를 누른다. 읽지 못했다는 답이 온다
      final finger = await tester.startGesture(start.center);
      await finger.moveBy(const Offset(20, 0));
      await tester.pump();
      server.answerJson(readKey, {
        'code': 'BODY_SHEET_FAILED',
        'message': '결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.',
        'traceId': 't1',
      }, status: 502);
      await readSheet(tester);
      expect(shownText('결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.'), findsOneWidget);
      await finger.up();
      await tester.pumpAndSettle();
      // 다시 끌 수 있다. 먼저 동그라미로 크기를 바꾼다: 끌던 상자가 남아 있으면 동그라미는 움직이지 않는다
      // (상자를 다시 끄는 것만 보면 남은 끌기에 이어 계산해도 같은 자리라 잡지 못한다, 되돌려 보기에서 찾음)
      final before = tester.getRect(box);
      await tester.drag(handle, const Offset(20, 0));
      await tester.pumpAndSettle();
      expect(tester.getRect(box).width, closeTo(before.width + 20, 0.01));
      final resized = tester.getRect(box);
      await tester.drag(box, const Offset(30, 0));
      await tester.pumpAndSettle();
      expect(tester.getRect(box).left, closeTo(resized.left + 30, 0.01));
      expect(tester.getRect(box).width, closeTo(resized.width, 0.01));
    },
  );

  testWidgets(
    '위치와 회전 정보(EXIF)가 든 JPEG를 골라도 보내는 JPEG에는 그 정보가 없고, 회전대로 돌린 모양을 보낸다 (PR 전 검토)',
    (tester) async {
      final (:server, :api) = loggedIn();
      final source = img.Image(width: 300, height: 200);
      img.fill(source, color: img.ColorRgb8(255, 255, 255));
      source.exif.imageIfd.orientation = 6;
      source.exif.imageIfd.imageDescription = 'JJIKMUK-EXIF-MARK';
      final jpeg = Uint8List.fromList(img.encodeJpg(source));
      // 고른 사진에는 EXIF(APP1)와 표시 글자가 있다
      expect(hasSegment(jpeg, 0xE1), isTrue);
      expect(latin1.decode(jpeg).contains('JJIKMUK-EXIF-MARK'), isTrue);

      final picker = FakePicker()..next = PickedPhoto.of(jpeg);
      await showPage(tester, api, picker, height: 2000);
      await pickFromAlbum(tester);
      server.answerJson(readKey, appSheetJson());
      await readSheet(tester);
      final request = server.requests[server.received.lastIndexOf(readKey)];
      final sent = Uint8List.fromList(multipartParts(request)['photo']!.bytes);
      expect(hasSegment(sent, 0xE1), isFalse);
      expect(latin1.decode(sent).contains('JJIKMUK-EXIF-MARK'), isFalse);
      // 그림 엔진이 회전 정보(6: 오른쪽으로 90도)대로 돌려 읽은 모양, 곧 사용자가 화면에서 본 모양을 보낸다
      final decoded = img.decodeJpg(sent)!;
      expect([decoded.width, decoded.height], [200, 300]);
    },
  );

  testWidgets('가로가 2048을 넘는 사진은 가로를 2048로 줄여 보낸다 (웹의 SEND_SIDE)', (
    tester,
  ) async {
    final (:server, :api) = loggedIn();
    final picker = FakePicker()..next = whitePhoto(width: 2560, height: 1200);
    await showPage(tester, api, picker, height: 2000);
    await pickFromAlbum(tester);
    server.answerJson(readKey, appSheetJson());
    await readSheet(tester);
    final sent = sentPhoto(server);
    expect([sent.width, sent.height], [2048, 960]);
  });
}
