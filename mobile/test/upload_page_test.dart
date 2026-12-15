import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart' show GreenButton;
import 'package:jjikmuk/common_widgets.dart' show PhotoPickButton;
import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/photo_picker.dart';
import 'package:jjikmuk/styles.dart';
import 'package:jjikmuk/upload_page.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 가짜 서버와 가짜 사진으로 사진 올리기 화면을 본다 (JM-130): 칸과 문구, 보내는 값, 서버의 문구, 올린 뒤 상세로 바뀌기
void main() {
  const uploadKey = 'POST /api/posts';
  // JPEG 머리(FF D8)로 시작하는 작은 바이트 (사진으로 펼치지는 못하지만 화면은 회색 칸을 그린다)
  final jpeg = PickedPhoto.of(
    Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10]),
  );

  // 피드(글자만 있는 화면) 위에 사진 올리기 화면을 연다. 올린 글의 상세는 "글 N" 글자만 있는 화면으로 둔다
  // 피드를 새로 받으라는 알림은 feedChanges에 모인다
  Future<({FakeServer server, FakePicker picker, List<String> feedChanges})>
  showUpload(
    WidgetTester tester, {
    Size size = const Size(800, 3000),
    double devicePixelRatio = 1,
    List<PickedPhoto> initialPhotos = const [],
    bool initialTooMany = false,
  }) async {
    final server = FakeServer();
    final picker = FakePicker();
    final feedChanges = <String>[];
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = devicePixelRatio;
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
          // 상세 대신: 글 번호와, 넘겨받은 비밀번호 (JM-135, 방금 올린 글의 확정 칸이 쓴다)
          detailPage: (id, password) => Scaffold(
            appBar: AppBar(),
            body: Column(children: [Text('글 $id'), Text('비밀번호 $password')]),
          ),
          onFeedChanged: () => feedChanges.add('새로 받기'),
          initialPhotos: initialPhotos,
          initialTooMany: initialTooMany,
        ),
      ),
    );
    await tester.pumpAndSettle();
    return (server: server, picker: picker, feedChanges: feedChanges);
  }

  // 고른 사진 하나 (화면 읽기 이름으로 찾는다: 한 장이면 "고른 사진", 여러 장이면 웹과 같이 "2번째 사진", JM-152)
  Finder pickedImage(String label) {
    return find.byWidgetPredicate(
      (widget) => widget is Image && widget.semanticLabel == label,
    );
  }

  // 입력 칸 (0 닉네임, 1 비밀번호, 2 메모)
  Finder field(int index) {
    return find.byType(TextField).at(index);
  }

  // [올리기] 단추 (보내는 중에는 "올리는 중…")
  FilledButton submitButton(WidgetTester tester) {
    return tester.widget<FilledButton>(find.byType(FilledButton));
  }

  // 사진 단추의 테두리 색. OutlinedButton.icon은 OutlinedButton을 물려받은 다른 클래스라 byType으로는 찾지 못한다
  Color pickBorder(WidgetTester tester, String text) {
    final button = tester.widget<OutlinedButton>(
      find.ancestor(
        of: find.text(text),
        matching: find.byWidgetPredicate((widget) => widget is OutlinedButton),
      ),
    );
    return button.style!.side!.resolve({})!.color;
  }

  testWidgets(
    '칸과 문구가 웹 글쓰기와 같다 (확정 방식은 AI가 바로 확정이 골라져 있다). 사진을 고르면 그 사진이 보인다',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);

      expect(find.text('사진 올리기'), findsOneWidget);
      for (final text in [
        // 사진은 4장까지 (JM-152, 웹 글쓰기와 같은 이름과 안내)
        '사진 (4장까지)',
        'JPEG 또는 PNG, 한 장에 10MB까지. 첫 장이 피드에 보이고, 글에서는 모두 넘겨 볼 수 있어요. '
            '올린 사진의 위치 정보(EXIF)는 지우고 저장해요.',
        '칼로리 분석을 위해 위치 정보를 지운 사진을 Google(Gemini)로 보내요.',
        '닉네임',
        '비밀번호',
        '메모를 고치거나 글을 지울 때 필요해요. 잊으면 직접 고치거나 지울 수 없어요.',
        '메모 (선택)',
        '칼로리 확정 방식',
        'AI가 바로 확정해요',
        'AI가 낸 후보를 보고 내가 확정할게요',
        '내가 확정하기를 고르면 AI가 음식마다 후보 세 개와 양을 내요. '
            '글을 올리면 바로 맞는 것을 고르거나, 후보에 없으면 이름을 직접 적고, 양을 고쳐서 확정할 수 있어요. '
            '확정은 한 번만 할 수 있고, 확정하지 않으면 AI의 첫 답이 그대로 보여요.',
        '위치와 촬영 시각 제공에 동의해요 (선택)',
        '사진에 담긴 위치(GPS)와 찍은 시각을 지역별, 시간대별 음식 통계에 써요. '
            '위치는 다른 사람에게 공개되지 않아요. '
            '동의하지 않아도 글을 올릴 수 있어요.',
        '사진 찍기',
        '앨범에서 고르기',
        '올리기',
      ]) {
        expect(find.text(text), findsOneWidget, reason: text);
      }
      // 확정 방식은 처음에 "AI가 바로 확정"이다 (웹과 같다, JM-135)
      expect(
        tester
            .widget<RadioGroup<String>>(find.byType(RadioGroup<String>))
            .groupValue,
        'AUTO',
      );
      // 동의는 처음에 꺼져 있다 (웹과 같다)
      expect(
        tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value,
        isFalse,
      );
      // 고른 사진이 없으면 사진 자리도 없다
      expect(find.byType(Image), findsNothing);

      picker.next = jpeg;
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      expect(find.byType(Image), findsOneWidget);
      await tester.tap(find.text('사진 찍기'));
      await tester.pumpAndSettle();
      expect(picker.asked, [PhotoSource.gallery, PhotoSource.camera]);
      // 둘 다 4장까지 고르라고 연다 (카메라는 한 장만 찍는다, JM-152)
      expect(picker.askedLimits, [4, 4]);
      expect(server.received, isEmpty);
      expect(feedChanges, isEmpty);
    },
  );

  testWidgets('올리면 쓴 값을 보내고, 피드를 새로 받게 하고, 이 화면을 그 글의 상세로 바꾼다 (뒤로 가면 피드)', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    await tester.enterText(field(0), '앱러');
    await tester.enterText(field(1), '1234');
    await tester.enterText(field(2), '점심');
    await tester.tap(find.text('AI가 낸 후보를 보고 내가 확정할게요'));
    await tester.tap(find.text('위치와 촬영 시각 제공에 동의해요 (선택)'));
    await tester.pump();

    // 답을 붙잡아 두고 누른다: 보내는 동안 "올리는 중…"이고 눌리지 않는다. 사진 고르기 단추도 막히고 테두리가 흐려진다
    expect(pickBorder(tester, '사진 찍기'), AppColors.green);
    expect(pickBorder(tester, '앨범에서 고르기'), AppColors.green);
    final answer = Completer<http.Response>();
    server.held[uploadKey] = answer.future;
    await tester.tap(find.text('올리기'));
    await tester.pump();
    expect(find.text('올리는 중…'), findsOneWidget);
    expect(submitButton(tester).onPressed, isNull);
    expect(pickBorder(tester, '사진 찍기'), AppColors.disabledLine);
    expect(pickBorder(tester, '앨범에서 고르기'), AppColors.disabledLine);
    await tester.tap(find.text('올리는 중…'));
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pump();
    expect(server.received, [uploadKey]);
    expect(picker.asked, [PhotoSource.gallery]);

    answer.complete(jsonResponse({'id': 312}, status: 201));
    await tester.pumpAndSettle();
    expect(find.text('글 312'), findsOneWidget);
    // 올릴 때 넣은 비밀번호를 상세에 넘긴다 (JM-135, 방금 올린 글은 비밀번호를 다시 묻지 않고 확정한다)
    expect(find.text('비밀번호 1234'), findsOneWidget);
    expect(find.text('올리기'), findsNothing);
    expect(feedChanges, ['새로 받기']);

    // 보낸 칸
    final parts = multipartParts(server.requests.single);
    expect(parts['nickname']!.text, '앱러');
    expect(parts['password']!.text, '1234');
    expect(parts['memo']!.text, '점심');
    expect(parts['locationConsent']!.text, 'true');
    expect(parts['confirmMode']!.text, 'USER');
    expect(parts['image']!.bytes, jpeg.bytes);
    // 올리기 열쇠 (JM-131): 서버가 받는 모양 (32글자, 0 ~ 9와 a ~ f)
    expect(parts['uploadKey']!.text, matches(RegExp(r'^[0-9a-f]{32}$')));
    // 비회원의 글에는 끼니와 먹은 날, 공개가 없다 (JM-143, 회원만 고른다)
    expect(parts.containsKey('meal'), isFalse);
    expect(parts.containsKey('eatenOn'), isFalse);
    expect(parts.containsKey('visibility'), isFalse);

    // 상세에서 뒤로 가면 사진 올리기 화면이 아니라 피드다
    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(find.text('피드'), findsOneWidget);
  });

  testWidgets('칸 검사에 걸리면 서버의 문구를 칸마다 보이고, 쓴 것과 고른 사진은 그대로 둔다', (tester) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    server.answerJson(uploadKey, {
      'code': 'INVALID_REQUEST',
      'message': '요청 내용이 올바르지 않습니다.',
      'traceId': 'a1',
      'fieldErrors': [
        {'field': 'image', 'message': '사진을 골라 주세요.'},
        {'field': 'nickname', 'message': '닉네임을 입력해 주세요.'},
        {'field': 'password', 'message': '비밀번호는 4~20자로 입력해 주세요.'},
        {'field': 'memo', 'message': '메모는 300자까지 쓸 수 있어요.'},
      ],
    }, status: 400);
    await tester.enterText(field(2), '점심');

    // 사진을 고르지 않고 누른다: 사진 칸 없이 보낸다
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(
      multipartParts(server.requests.single).containsKey('image'),
      isFalse,
    );
    for (final text in [
      '사진을 골라 주세요.',
      '닉네임을 입력해 주세요.',
      '비밀번호는 4~20자로 입력해 주세요.',
      '메모는 300자까지 쓸 수 있어요.',
    ]) {
      expect(find.text(text), findsOneWidget, reason: text);
    }
    expect(find.text('점심'), findsOneWidget);
    expect(submitButton(tester).onPressed, isNotNull);
    // 서버가 받지 않은 것이 분명하므로 피드는 그대로 둔다
    expect(feedChanges, isEmpty);

    // 사진을 새로 고르면 사진 칸의 문구만 지운다
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진을 골라 주세요.'), findsNothing);
    expect(find.text('닉네임을 입력해 주세요.'), findsOneWidget);
  });

  testWidgets('10MB가 넘는 사진은 보내지 않고 사진 칸에 알린다. 서버나 그 앞단의 413도 같은 문구다', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.next = PickedPhoto.of(Uint8List(10 * 1024 * 1024 + 1));
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 한 장에 10MB까지 올릴 수 있어요.'), findsOneWidget);
    expect(server.received, isEmpty);

    // 딱 10MB(10,485,760바이트)는 보낸다 (서버의 한도도 10MB까지 받는다)
    picker.next = PickedPhoto.of(Uint8List(10 * 1024 * 1024));
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    server.answers[uploadKey] = http.Response('', 400);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(server.received, [uploadKey]);
    expect(
      multipartParts(server.requests.single)['image']!.bytes,
      hasLength(10 * 1024 * 1024),
    );
    server.received.clear();
    server.requests.clear();

    // 한도 안의 사진이라도 서버 앞단(nginx)이 HTML로 413을 주면 같은 문구
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 한 장에 10MB까지 올릴 수 있어요.'), findsNothing);
    server.answers[uploadKey] = http.Response('<html>413</html>', 413);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 한 장에 10MB까지 올릴 수 있어요.'), findsOneWidget);
    expect(server.received, [uploadKey]);
    expect(feedChanges, isEmpty);
  });

  // 사진 여러 장 (JM-152): 앨범에서 고른 차례대로 작은 사진을 보이고, 같은 칸 이름(image)으로 차례대로 보낸다
  testWidgets('앨범에서 여러 장을 고르면 차례대로 작은 사진을 보이고, 올리면 고른 차례대로 모두 보낸다', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    final photos = [
      for (var i = 1; i <= 3; i++)
        PickedPhoto.of(Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, i])),
    ];
    picker.nextMany = photos;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();

    // 크게 한 장이 아니라 72 크기의 작은 사진 셋 (웹의 .photo-picks), 고른 차례대로
    expect(find.byType(Image), findsNWidgets(3));
    for (var i = 1; i <= 3; i++) {
      final thumb = tester.widget<Image>(pickedImage('$i번째 사진'));
      // Image.memory는 줄여 그리려고 ResizeImage로 싼다. 그 안의 바이트가 i번째로 고른 사진이다
      final memory = (thumb.image as ResizeImage).imageProvider as MemoryImage;
      expect(memory.bytes, photos[i - 1].bytes);
    }
    expect(tester.getSize(find.byType(Image).first), const Size(72, 72));

    await tester.enterText(field(0), '앱러');
    await tester.enterText(field(1), '1234');
    server.answerJson(uploadKey, {'id': 41}, status: 201);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();

    final images = multipartPartList(server.requests.single)
        .where((part) => part.$1 == 'image')
        .map((part) => part.$2.bytes)
        .toList();
    expect(images, [for (final photo in photos) photo.bytes]);
    expect(find.text('글 41'), findsOneWidget);
    expect(feedChanges, ['새로 받기']);
  });

  testWidgets('다시 고르면 고른 사진이 모두 바뀌고(웹과 같다), 고르지 않고 닫으면 그대로다. 카메라는 한 장으로 바꾼다', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.nextMany = [jpeg, jpeg, jpeg];
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.byType(Image), findsNWidgets(3));

    picker.nextMany = const [];
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.byType(Image), findsNWidgets(3));

    picker.nextMany = [jpeg, jpeg];
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(pickedImage('2번째 사진'), findsOneWidget);
    expect(pickedImage('3번째 사진'), findsNothing);

    // 카메라로 찍은 한 장은 예전처럼 크게 보인다
    picker.nextMany = null;
    picker.next = jpeg;
    await tester.tap(find.text('사진 찍기'));
    await tester.pumpAndSettle();
    expect(find.byType(Image), findsOneWidget);
    expect(pickedImage('고른 사진'), findsOneWidget);
    expect(server.received, isEmpty);
    expect(feedChanges, isEmpty);
  });

  testWidgets('여러 장 가운데 한 장이라도 10MB가 넘으면 보내지 않고, 4장보다 많이 오면 받지 않고 알린다', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.nextMany = [jpeg, PickedPhoto.of(Uint8List(10 * 1024 * 1024 + 1))];
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 한 장에 10MB까지 올릴 수 있어요.'), findsOneWidget);
    expect(server.received, isEmpty);

    // 옛 고르기 창(사진 선택 도구가 없는 안드로이드)은 막지 못해 4장보다 많이 올 수 있다 (가짜 고르기가 TooManyPhotos를 던진다)
    // 고른 사진을 그대로 두고 웹과 같은 문구를 보인다
    picker.nextMany = List.filled(5, jpeg);
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.'), findsOneWidget);
    expect(pickedImage('2번째 사진'), findsOneWidget);
    expect(pickedImage('3번째 사진'), findsNothing);

    // 4장은 받는다 (문구는 지운다)
    picker.nextMany = List.filled(4, jpeg);
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.'), findsNothing);
    expect(pickedImage('4번째 사진'), findsOneWidget);
    expect(picker.askedLimits, [4, 4, 4]);
    expect(feedChanges, isEmpty);
  });

  testWidgets('너무 자주 올리면 서버의 문구를, 답을 받지 못하면 다시 누르라고 알리고 피드를 새로 받게 한다', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();

    server.answerJson(uploadKey, {
      'code': 'TOO_MANY_UPLOADS',
      'message': '업로드가 너무 잦습니다. 잠시 후 다시 올려 주세요.',
      'traceId': 'a1',
    }, status: 429);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('업로드가 너무 잦습니다. 잠시 후 다시 올려 주세요.'), findsOneWidget);
    expect(feedChanges, isEmpty);
    // 그 밖의 서버 오류: 서버가 거절했으니 올라가지 않았다
    server.answers[uploadKey] = http.Response('', 500);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('업로드가 너무 잦습니다. 잠시 후 다시 올려 주세요.'), findsNothing);
    expect(find.text('글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
    expect(feedChanges, isEmpty);

    // 끊긴 연결: 서버가 받았는지 모른다 (답을 붙잡아 두었다가 오류로 끝낸다)
    final lost = Completer<http.Response>();
    server.held[uploadKey] = lost.future;
    await tester.tap(find.text('올리기'));
    await tester.pump();
    lost.completeError(http.ClientException('연결이 끊김'));
    await tester.pumpAndSettle();
    expect(find.text('글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
    expect(
      find.text('답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.'),
      findsOneWidget,
    );
    expect(feedChanges, ['새로 받기']);
    // 서버 앞단(nginx)의 502, 504: 뒤의 서버가 저장한 뒤에 끊겼을 수 있어 다시 누르라고 알린다 (JM-130 검토)
    // (피드를 새로 받게 한 횟수가 늘어나는 것으로 502, 504도 올라갔을 수 있다고 본 것을 확인한다)
    for (final status in [502, 504]) {
      server.answers[uploadKey] = http.Response('<html>$status</html>', status);
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(
        find.text('답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.'),
        findsOneWidget,
      );
    }
    expect(feedChanges, ['새로 받기', '새로 받기', '새로 받기']);
  });

  testWidgets(
    '연결부터 안 되거나 사진을 다 보내기 전에 끊기면 올라가지 않았다고 알리고 피드는 새로 받지 않는다 (JM-130 검토)',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);
      picker.next = PickedPhoto.of(Uint8List(200 * 1024));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      const notSent = '사진을 다 보내지 못해 글이 올라가지 않았어요. 인터넷 연결을 확인하고 다시 올려 주세요.';

      // 인터넷이 꺼짐: 본문을 하나도 보내지 못했다
      server.cutAfterBytes = 0;
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text(notSent), findsOneWidget);
      // 사진을 반쯤(100KB) 보내다 끊김
      server.cutAfterBytes = 100 * 1024;
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text(notSent), findsOneWidget);

      // 서버에 닿은 요청이 없고, 피드는 그대로다 (검색어와 필터도 지우지 않는다). 다시 올릴 수 있다
      expect(server.received, isEmpty);
      expect(feedChanges, isEmpty);
      expect(submitButton(tester).onPressed, isNotNull);
    },
  );

  testWidgets(
    '2분이 지나도 사진을 다 보내지 못하면 보내던 것을 끊고 올라가지 않았다고 알린다. 다 보낸 뒤에 답만 오지 않으면 다시 누르라고 알린다 (JM-130 검토)',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);
      picker.next = PickedPhoto.of(Uint8List(200 * 1024));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();

      // 1. 아주 느린 연결: 100KB를 보낸 뒤 멈춘다. 2분이 되기 전에는 기다린다
      server.cutAfterBytes = 100 * 1024;
      server.stallInsteadOfCut = true;
      await tester.tap(find.text('올리기'));
      await tester.pump(ApiClient.uploadTimeout - const Duration(seconds: 1));
      expect(find.text('올리는 중…'), findsOneWidget);
      expect(server.aborted, isEmpty);
      // 2분이 되면 보내던 것을 끊는다 (끊지 않으면 사진이 뒤에서 계속 올라가, 다시 올린 글과 함께 둘이 될 수 있다)
      await tester.pump(const Duration(seconds: 1));
      await tester.pumpAndSettle();
      expect(server.aborted, [uploadKey]);
      expect(
        find.text('사진을 다 보내지 못해 글이 올라가지 않았어요. 인터넷 연결을 확인하고 다시 올려 주세요.'),
        findsOneWidget,
      );
      expect(feedChanges, isEmpty);

      // 2. 사진을 다 보냈는데 2분이 지나도 답이 없다: 서버가 글을 만들었을 수 있다
      server.held[uploadKey] = Completer<http.Response>().future;
      await tester.tap(find.text('올리기'));
      await tester.pump(ApiClient.uploadTimeout);
      await tester.pumpAndSettle();
      expect(
        find.text('답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.'),
        findsOneWidget,
      );
      expect(feedChanges, ['새로 받기']);
    },
  );

  testWidgets('여러 장은 한 장마다 2분을 기다린다: 3장이면 2분이 지나도 보내고 6분에 끊는다 (JM-152 검토)', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.nextMany = [
      for (var i = 0; i < 3; i++) PickedPhoto.of(Uint8List(200 * 1024)),
    ];
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(ApiClient.uploadTimeoutFor(3), const Duration(minutes: 6));

    // 아주 느린 연결: 100KB를 보낸 뒤 멈춘다. 한 장의 2분이 지나도 끊지 않는다
    server.cutAfterBytes = 100 * 1024;
    server.stallInsteadOfCut = true;
    await tester.tap(find.text('올리기'));
    await tester.pump(ApiClient.uploadTimeout + const Duration(seconds: 1));
    expect(find.text('올리는 중…'), findsOneWidget);
    expect(server.aborted, isEmpty);
    await tester.pump(
      ApiClient.uploadTimeoutFor(3) -
          ApiClient.uploadTimeout -
          const Duration(seconds: 2),
    );
    expect(find.text('올리는 중…'), findsOneWidget);
    expect(server.aborted, isEmpty);
    // 6분이 되면 끊는다
    await tester.pump(const Duration(seconds: 1));
    await tester.pumpAndSettle();
    expect(server.aborted, [uploadKey]);
    expect(
      find.text('사진을 다 보내지 못해 글이 올라가지 않았어요. 인터넷 연결을 확인하고 다시 올려 주세요.'),
      findsOneWidget,
    );
    expect(feedChanges, isEmpty);
  });

  testWidgets('답을 받지 못해 다시 누르면 같은 올리기 열쇠를 보내고, 다른 사진을 고르면 새 열쇠를 만든다 (JM-131)', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    await tester.enterText(field(0), '앱러');
    await tester.enterText(field(1), '1234');

    // 다 보냈는데 답을 받지 못함 (서버가 글을 만들었을 수 있다)
    Future<void> answerLost() async {
      final lost = Completer<http.Response>();
      server.held[uploadKey] = lost.future;
      await tester.tap(find.text('올리기'));
      await tester.pump();
      lost.completeError(http.ClientException('연결이 끊김'));
      await tester.pumpAndSettle();
      expect(
        find.text('답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.'),
        findsOneWidget,
      );
    }

    // 1. 답을 두 번 받지 못하고, 그사이 메모를 고쳐도 같은 올리기다
    await answerLost();
    await tester.enterText(field(2), '점심');
    await answerLost();
    // 2. 다른 사진을 고르면 다른 올리기다. 이번에는 올라가서 그 글로 바뀐다
    picker.next = PickedPhoto.of(
      Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x20]),
    );
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    server.answerJson(uploadKey, {'id': 313}, status: 201);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('글 313'), findsOneWidget);

    final keys = [
      for (final request in server.requests)
        multipartParts(request)['uploadKey']!.text,
    ];
    expect(keys, hasLength(3));
    expect(keys, everyElement(matches(RegExp(r'^[0-9a-f]{32}$'))));
    expect(keys[1], keys[0]);
    expect(keys[2], isNot(keys[0]));
  });

  testWidgets('4장보다 많이 와서 받지 않았으면 올리기 열쇠도 그대로다: 다시 누르면 같은 올리기다 (JM-152 검토)', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    final two = [
      jpeg,
      PickedPhoto.of(Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x22])),
    ];
    picker.nextMany = two;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    await tester.enterText(field(0), '앱러');
    await tester.enterText(field(1), '1234');

    // 다 보냈는데 답을 받지 못함
    final lost = Completer<http.Response>();
    server.held[uploadKey] = lost.future;
    await tester.tap(find.text('올리기'));
    await tester.pump();
    lost.completeError(http.ClientException('연결이 끊김'));
    await tester.pumpAndSettle();

    // 5장을 골랐다가 받지 않음: 고른 두 장도 열쇠도 그대로다
    picker.nextMany = List.filled(5, jpeg);
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.'), findsOneWidget);

    server.answerJson(uploadKey, {'id': 314}, status: 201);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('글 314'), findsOneWidget);

    final keys = [
      for (final request in server.requests)
        multipartParts(request)['uploadKey']!.text,
    ];
    expect(keys, hasLength(2));
    expect(keys[1], keys[0]);
    final sent = multipartPartList(server.requests.last)
        .where((part) => part.$1 == 'image')
        .map((part) => part.$2.bytes)
        .toList();
    expect(sent, [for (final photo in two) photo.bytes]);
  });

  // 답을 받지 못한 올리기 뒤에 비밀번호를 password로 바꿔 다시 올린다 (글 313이 된다)
  Future<void> retryWithPassword(WidgetTester tester, String password) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    await tester.enterText(field(0), '앱러');
    await tester.enterText(field(1), '1234');
    // 1234로 다 보냈는데 답을 받지 못함 (1234의 글이 만들어졌을 수 있다)
    final lost = Completer<http.Response>();
    server.held[uploadKey] = lost.future;
    await tester.tap(find.text('올리기'));
    await tester.pump();
    lost.completeError(http.ClientException('연결이 끊김'));
    await tester.pumpAndSettle();
    // 같은 열쇠로 다시 보낸다. 앞선 것이 저장됐으면 서버는 다시 보낸 값을 버리고 그 글을 준다 (JM-131)
    await tester.enterText(field(1), password);
    server.answerJson(uploadKey, {'id': 313}, status: 201);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    expect(find.text('글 313'), findsOneWidget);
  }

  testWidgets(
    '답을 받지 못한 뒤 비밀번호를 바꿔 다시 올리면, 어느 비밀번호의 글인지 몰라 상세에 넘기지 않는다 (JM-135 검토)',
    (tester) async {
      await retryWithPassword(tester, '5678');
      expect(find.text('비밀번호 null'), findsOneWidget);
    },
  );

  testWidgets('답을 받지 못한 뒤 같은 비밀번호로 다시 올리면 그 비밀번호를 상세에 넘긴다 (JM-135 검토)', (
    tester,
  ) async {
    await retryWithPassword(tester, '1234');
    expect(find.text('비밀번호 1234'), findsOneWidget);
  });

  testWidgets(
    '고르다 그만두거나 사진을 가져오지 못해도, 올라가지 않은 것이 확실한 실패 뒤에도 같은 올리기 열쇠를 보낸다 (JM-131 검토)',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);
      picker.next = jpeg;
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();

      // 1. 서버가 거절했다 (올라가지 않은 것이 확실하다)
      server.answers[uploadKey] = http.Response('', 500);
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text('글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
      // 2. 고르기 창을 열었다가 고르지 않고 닫고, 다음에는 사진을 가져오지 못했다 (고른 사진은 그대로다)
      picker.next = null;
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      picker.error = PlatformException(code: 'invalid_image');
      await tester.tap(find.text('사진 찍기'));
      await tester.pumpAndSettle();
      expect(find.text('사진을 가져오지 못했어요. 다시 골라 주세요.'), findsOneWidget);
      // 3. 다시 올린다: 같은 사진의 같은 올리기다
      server.answerJson(uploadKey, {'id': 314}, status: 201);
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text('글 314'), findsOneWidget);

      final keys = [
        for (final request in server.requests)
          multipartParts(request)['uploadKey']!.text,
      ];
      expect(keys, hasLength(2));
      expect(keys[1], keys[0]);
    },
  );

  testWidgets(
    '올라갔을 수도 있는 실패 뒤에는 다음 실패가 확실해도 다시 누르라고 알린다. 사진을 새로 고르면 처음처럼 알린다 (JM-131 검토)',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);
      picker.next = PickedPhoto.of(Uint8List(200 * 1024));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      const again = '답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.';
      const notSent = '사진을 다 보내지 못해 글이 올라가지 않았어요. 인터넷 연결을 확인하고 다시 올려 주세요.';

      // 1. 다 보냈는데 답을 받지 못했다 (서버가 글을 만들었을 수 있다)
      final lost = Completer<http.Response>();
      server.held[uploadKey] = lost.future;
      await tester.tap(find.text('올리기'));
      await tester.pump();
      lost.completeError(http.ClientException('연결이 끊김'));
      await tester.pumpAndSettle();
      expect(find.text(again), findsOneWidget);
      // 2. 다시 눌렀는데 인터넷이 꺼져 있다: 이번 것은 올라가지 않았지만 1이 올라갔을 수 있으니 다시 누르라고 한다
      //    ("올라가지 않았어요"를 믿고 다른 사진처럼 새로 올리면 글이 둘이 될 수 있다)
      server.cutAfterBytes = 0;
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text(again), findsOneWidget);
      expect(find.text(notSent), findsNothing);
      // 3. 사진을 새로 고르면 새 올리기다: 올라가지 않은 것이 확실하면 그렇게 알린다
      picker.next = PickedPhoto.of(Uint8List(100 * 1024));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      server.cutAfterBytes = 0;
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text(notSent), findsOneWidget);
      expect(find.text(again), findsNothing);
      expect(feedChanges, ['새로 받기']);
    },
  );

  testWidgets(
    '답을 기다리는 사이에 이 화면을 나가면, 늦게 온 201은 피드를 새로 받게만 하고 피드를 상세로 바꾸지 않는다 (JM-130 검토)',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);
      picker.next = jpeg;
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      final answer = Completer<http.Response>();
      server.held[uploadKey] = answer.future;
      await tester.tap(find.text('올리기'));
      await tester.pump();

      // 뒤로 가기를 누르고, 화면이 넘어가는 동안(아직 mounted) 201이 온다
      await tester.pageBack();
      await tester.pump();
      answer.complete(jsonResponse({'id': 312}, status: 201));
      await tester.pumpAndSettle();

      expect(find.text('피드'), findsOneWidget);
      expect(find.text('글 312'), findsNothing);
      expect(feedChanges, ['새로 받기']);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    '고르기 창이 열려 있거나 사진을 가져오는 동안은 "사진을 가져오는 중…"을 보이고 단추를 막는다. 또 눌러도 창을 하나만 연다 (JM-130 검토, JM-152 검토)',
    (tester) async {
      final (:server, :picker, :feedChanges) = await showUpload(tester);
      bool buttonOn(String text) {
        return tester
                .widget<PhotoPickButton>(
                  find.widgetWithText(PhotoPickButton, text),
                )
                .onPressed !=
            null;
      }

      bool uploadOn() {
        return tester.widget<GreenButton>(find.byType(GreenButton)).onPressed !=
            null;
      }

      expect(find.text('사진을 가져오는 중…'), findsNothing);
      expect(buttonOn('사진 찍기'), isTrue);
      expect(uploadOn(), isTrue);

      final choosing = Completer<PickedPhoto?>();
      picker.hold = choosing;
      await tester.tap(find.text('사진 찍기'));
      await tester.pump();
      // 여러 장이면 창이 닫힌 뒤에도 패키지가 사진을 줄이는 몇 초 동안 답이 오지 않는다
      expect(find.text('사진을 가져오는 중…'), findsOneWidget);
      expect(buttonOn('사진 찍기'), isFalse);
      expect(buttonOn('앨범에서 고르기'), isFalse);
      expect(uploadOn(), isFalse);
      // 진짜 패키지는 두 번째 부름을 거절해서(already_active) "사진을 가져오지 못했어요"가 된다
      await tester.tap(find.text('사진 찍기'));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pump();
      expect(picker.asked, [PhotoSource.camera]);

      choosing.complete(jpeg);
      await tester.pumpAndSettle();
      expect(find.byType(Image), findsOneWidget);
      expect(find.text('사진을 가져오지 못했어요. 다시 골라 주세요.'), findsNothing);
      expect(find.text('사진을 가져오는 중…'), findsNothing);
      expect(buttonOn('앨범에서 고르기'), isTrue);
      expect(uploadOn(), isTrue);
    },
  );

  testWidgets('앱이 닫히기 전에 여러 장을 골랐으면 모두 골라져 있어 그대로 올린다 (JM-152 검토)', (
    tester,
  ) async {
    final three = [
      for (var i = 1; i <= 3; i++)
        PickedPhoto.of(
          Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x30 + i]),
        ),
    ];
    final (:server, :picker, :feedChanges) = await showUpload(
      tester,
      initialPhotos: three,
    );
    for (var i = 1; i <= 3; i++) {
      expect(pickedImage('$i번째 사진'), findsOneWidget);
    }
    await tester.enterText(field(0), '앱러');
    await tester.enterText(field(1), '1234');
    server.answerJson(uploadKey, {'id': 315}, status: 201);
    await tester.tap(find.text('올리기'));
    await tester.pumpAndSettle();
    final sent = multipartPartList(server.requests.single)
        .where((part) => part.$1 == 'image')
        .map((part) => part.$2.bytes)
        .toList();
    expect(sent, [for (final photo in three) photo.bytes]);
    expect(find.text('글 315'), findsOneWidget);
  });

  testWidgets('4장보다 많이 고르던 중에 앱이 닫혔으면 사진 없이 열고 사진 칸에 문구를 보인다 (JM-152 검토)', (
    tester,
  ) async {
    final (:server, :picker, :feedChanges) = await showUpload(
      tester,
      initialTooMany: true,
    );
    expect(find.text('사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.'), findsOneWidget);
    expect(find.byType(Image), findsNothing);

    // 다시 고르면 문구가 사라진다
    picker.nextMany = [jpeg, jpeg];
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.'), findsNothing);
    expect(pickedImage('2번째 사진'), findsOneWidget);
  });

  testWidgets('앱이 닫히기 전에 고른 사진을 넣어 열면 그 사진이 골라져 있다 (JM-130 검토)', (
    tester,
  ) async {
    final server = FakeServer();
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(
      MaterialApp(
        home: UploadPage(
          api: api,
          picker: FakePicker(),
          detailPage: (id, password) => Text('글 $id'),
          onFeedChanged: () {},
          initialPhotos: [jpeg],
        ),
      ),
    );
    await tester.pumpAndSettle();
    expect(find.byType(Image), findsOneWidget);
  });

  testWidgets('사진을 가져오지 못하면 사진 칸에 까닭을 알리고, 고르지 않고 닫으면 그대로 둔다', (tester) async {
    final (:server, :picker, :feedChanges) = await showUpload(tester);
    picker.error = PlatformException(code: 'camera_access_denied');
    await tester.tap(find.text('사진 찍기'));
    await tester.pumpAndSettle();
    expect(
      find.text('카메라를 쓸 수 없어요. 휴대폰 설정에서 찍먹의 카메라 권한을 켜 주세요.'),
      findsOneWidget,
    );

    picker.error = PlatformException(code: 'invalid_image');
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진을 가져오지 못했어요. 다시 골라 주세요.'), findsOneWidget);

    // 고르지 않고 닫음: 문구도 사진도 그대로
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(find.text('사진을 가져오지 못했어요. 다시 골라 주세요.'), findsOneWidget);
    expect(find.byType(Image), findsNothing);
    expect(server.received, isEmpty);
  });

  testWidgets('글자를 크게 키운 좁은 화면에서도 넘치지 않는다', (tester) async {
    // 360 폭 안드로이드에 글자 크기 3배
    tester.platformDispatcher.textScaleFactorTestValue = 3;
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final (:server, :picker, :feedChanges) = await showUpload(
      tester,
      size: const Size(1080, 2400),
      devicePixelRatio: 3,
    );
    picker.next = jpeg;
    await tester.tap(find.text('앨범에서 고르기'));
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });
}
