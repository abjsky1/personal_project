import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:material_ui/material_ui.dart';

// 받기를 끝낼 때를 테스트가 정하는 사진 (넘겨 보기의 칸 높이와 받지 못한 장을 본다, JM-152 검토)
// 테스트에서는 NetworkImage가 늘 실패해 크기를 잴 수 없어서, 넘겨 보기의 imageOf에 이것을 넣는다
class _TestPhoto extends ImageProvider<_TestPhoto> {
  _TestPhoto(this.url, this.headers);

  final String url;
  final Map<String, String>? headers;
  final Completer<ImageInfo> _info = Completer<ImageInfo>();

  // 받았다: 이 크기의 사진이 온다
  void arrive(ui.Image image) {
    _info.complete(ImageInfo(image: image.clone()));
  }

  // 받지 못했다
  void fail() {
    _info.completeError(Exception('사진을 받지 못함'));
  }

  @override
  Future<_TestPhoto> obtainKey(ImageConfiguration configuration) {
    return SynchronousFuture(this);
  }

  @override
  ImageStreamCompleter loadImage(_TestPhoto key, ImageDecoderCallback decode) {
    return OneFrameImageStreamCompleter(_info.future);
  }
}

// 함께 쓰는 위젯 테스트 (JM-90)
void main() {
  test('keepWords: 단어 안의 글자 사이에만 줄바꿈 막는 글자를 넣는다', () {
    expect(keepWords('검토 중'), '검\u2060토 중');
    expect(keepWords('관리자가 사진을').split(' ').length, 2);
    expect(keepWords('관리자가 사진을').replaceAll('\u2060', ''), '관리자가 사진을');
  });

  // 그림 글자(엄지 + 피부색)는 코드 넷(UTF-16)으로 된 글자 하나다. 그 가운데에 넣으면 글자가 깨진다 (JM-144 PR 전 검토)
  test('keepWords: 그림 글자는 한 글자로 두고 가운데에 넣지 않는다', () {
    expect(
      keepWords('좋아\u{1F44D}\u{1F3FD} 최고'),
      '좋\u2060아\u2060\u{1F44D}\u{1F3FD} 최\u2060고',
    );
  });
  // ---- 사진 여러 장의 넘겨 보기 (JM-152 PR 전 검토) ----
  // 글 화면처럼 목록(ListView)의 맨 위에 두고, 아래에 긴 칸을 두어 내려 볼 수 있게 한다. 화면은 폭 400, 높이 800
  const three = ['/images/a.jpg', '/images/b.jpg', '/images/c.jpg'];
  const two = ['/images/a.jpg', '/images/b.jpg'];

  Widget sliderApp(
    List<String> urls,
    List<_TestPhoto> made, {
    Map<String, String>? headers,
  }) {
    return MaterialApp(
      home: Scaffold(
        body: ListView(
          children: [
            DetailPhotoSlider(
              urls: urls,
              headers: headers,
              // 받을 곳을 만들 때마다 made에 모은다 (몇 번, 어떤 머리글로 받았는지 본다)
              imageOf: (url, headers) {
                final photo = _TestPhoto(url, headers);
                made.add(photo);
                return photo;
              },
            ),
            const SizedBox(height: 3000),
          ],
        ),
      ),
    );
  }

  void useSmallPhone(WidgetTester tester) {
    tester.view.physicalSize = const Size(400, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
  }

  double sliderHeight(WidgetTester tester) {
    return tester.getSize(find.byType(DetailPhotoSlider)).height;
  }

  // 화살표가 보이는지 (끝 장의 화살표는 자리에 남고 보이지 않는다)
  double arrowOpacity(WidgetTester tester, String text) {
    return tester
        .widget<Opacity>(
          find
              .ancestor(of: find.text(text), matching: find.byType(Opacity))
              .first,
        )
        .opacity;
  }

  testWidgets('칸의 높이: 아직 오지 않은 사진은 4:3으로 쳐서, 가로 사진이 먼저 와도 칸이 줄었다가 다시 늘지 않는다', (
    tester,
  ) async {
    useSmallPhone(tester);
    final made = <_TestPhoto>[];
    final wide = await tester.runAsync(
      () => createTestImage(width: 160, height: 90),
    );
    await tester.pumpWidget(sliderApp(two, made));
    // 아무것도 오지 않음: 폭 400의 4:3
    expect(sliderHeight(tester), 300);

    // 가로(16:9) 사진 한 장만 옴: 다른 장을 4:3으로 쳐서 그대로다 (전에는 225로 줄었다가 세로 사진이 오면 늘었다)
    made[0].arrive(wide!);
    await tester.pumpAndSettle();
    expect(sliderHeight(tester), 300);

    // 둘 다 가로 사진: 이제 16:9로 낮아진다
    made[1].arrive(wide);
    await tester.pumpAndSettle();
    expect(sliderHeight(tester), 225);
  });

  testWidgets('넘겨 본 장은 아래로 멀리 내렸다가 올라와도 그대로다 (목록이 화면 밖의 칸을 버리지 않게 남겨 둔다)', (
    tester,
  ) async {
    useSmallPhone(tester);
    await tester.pumpWidget(sliderApp(three, []));
    await tester.tap(find.text('›'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('›'));
    await tester.pumpAndSettle();
    expect(find.text('3 / 3'), findsOneWidget);

    await tester.drag(find.byType(ListView), const Offset(0, -2000));
    await tester.pumpAndSettle();
    expect(find.text('3 / 3'), findsNothing);
    await tester.drag(find.byType(ListView), const Offset(0, 3000));
    await tester.pumpAndSettle();
    expect(find.text('3 / 3'), findsOneWidget);
  });

  testWidgets('끝 장의 화살표는 자리에 남겨 보이지 않게 하고, 화면 읽기 프로그램에는 쓸 수 없는 단추로 알린다', (
    tester,
  ) async {
    final semantics = tester.ensureSemantics();
    useSmallPhone(tester);
    await tester.pumpWidget(sliderApp(three, []));

    // 첫 장: 이전 화살표는 보이지 않고, 눌러도 그대로다
    expect(arrowOpacity(tester, '‹'), 0);
    expect(arrowOpacity(tester, '›'), 1);
    expect(
      tester.getSemantics(find.bySemanticsLabel('이전 사진')),
      isSemantics(
        label: '이전 사진',
        isButton: true,
        hasEnabledState: true,
        isEnabled: false,
        hasTapAction: false,
      ),
    );
    expect(
      tester.getSemantics(find.bySemanticsLabel('다음 사진')),
      isSemantics(
        label: '다음 사진',
        isButton: true,
        hasEnabledState: true,
        isEnabled: true,
        hasTapAction: true,
      ),
    );
    await tester.tap(find.text('‹'), warnIfMissed: false);
    await tester.pumpAndSettle();
    expect(find.text('1 / 3'), findsOneWidget);

    // 마지막 장: 다음 화살표가 보이지 않고 쓸 수 없다. 이전 화살표는 다시 보인다
    await tester.tap(find.text('›'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('›'));
    await tester.pumpAndSettle();
    expect(find.text('3 / 3'), findsOneWidget);
    expect(arrowOpacity(tester, '‹'), 1);
    expect(arrowOpacity(tester, '›'), 0);
    expect(
      tester.getSemantics(find.bySemanticsLabel('다음 사진')),
      isSemantics(
        label: '다음 사진',
        isButton: true,
        hasEnabledState: true,
        isEnabled: false,
        hasTapAction: false,
      ),
    );
    await tester.tap(find.text('›'), warnIfMissed: false);
    await tester.pumpAndSettle();
    expect(find.text('3 / 3'), findsOneWidget);
    semantics.dispose();
  });

  testWidgets(
    '화면 읽기 프로그램이 켜져 있으면 장이 바뀔 때 몇 번째인지 알린다. 장수가 줄어 첫 장으로 돌아갈 때는 알리지 않는다',
    (tester) async {
      useSmallPhone(tester);
      final announced = <String>[];
      final messenger = tester.binding.defaultBinaryMessenger;
      messenger.setMockDecodedMessageHandler<dynamic>(
        SystemChannels.accessibility,
        (message) async {
          final event = message as Map<Object?, Object?>;
          if (event['type'] == 'announce') {
            final data = event['data']! as Map<Object?, Object?>;
            announced.add(data['message']! as String);
          }
          return null;
        },
      );
      addTearDown(
        () => messenger.setMockDecodedMessageHandler<dynamic>(
          SystemChannels.accessibility,
          null,
        ),
      );
      await tester.pumpWidget(sliderApp(three, []));

      // 꺼져 있으면 알리지 않는다
      await tester.tap(find.text('›'));
      await tester.pumpAndSettle();
      expect(find.text('2 / 3'), findsOneWidget);
      expect(announced, isEmpty);

      // 켜져 있으면 화살표로 넘길 때 알린다 (초점이 화살표에 남아 이름표를 다시 읽지 않으므로)
      tester.platformDispatcher.accessibilityFeaturesTestValue =
          const FakeAccessibilityFeatures(accessibleNavigation: true);
      addTearDown(
        tester.platformDispatcher.clearAccessibilityFeaturesTestValue,
      );
      await tester.pump();
      await tester.tap(find.text('›'));
      await tester.pumpAndSettle();
      expect(find.text('3 / 3'), findsOneWidget);
      expect(announced, ['사진 3장 중 3번째']);

      // 글을 다시 받았더니 2장: 첫 장으로 돌아가지만 사람이 넘긴 것이 아니라 알리지 않는다
      await tester.pumpWidget(sliderApp(two, []));
      await tester.pumpAndSettle();
      expect(find.text('1 / 2'), findsOneWidget);
      expect(announced, ['사진 3장 중 3번째']);

      // 손가락으로 넘겨도 알린다
      await tester.fling(
        find.byType(DetailPhotoSlider),
        const Offset(-300, 0),
        1000,
      );
      await tester.pumpAndSettle();
      expect(find.text('2 / 2'), findsOneWidget);
      expect(announced, ['사진 3장 중 3번째', '사진 2장 중 2번째']);
    },
  );

  testWidgets('받지 못한 장(회색 칸)도 화면 읽기 프로그램이 사진 이름으로 읽는다', (tester) async {
    final semantics = tester.ensureSemantics();
    useSmallPhone(tester);
    final made = <_TestPhoto>[];
    await tester.pumpWidget(sliderApp(three, made));
    made[0].fail();
    await tester.pumpAndSettle();

    expect(
      tester.getSemantics(find.bySemanticsLabel('음식 사진 3장 중 1번째')),
      isSemantics(label: '음식 사진 3장 중 1번째', isImage: true),
    );
    semantics.dispose();
  });

  testWidgets(
    '머리글이 바뀌면(나만 보기로 바꿈) 새 머리글로 다시 받고, 잰 칸의 높이는 그대로 둔다. 같은 값이면 다시 받지 않는다',
    (tester) async {
      useSmallPhone(tester);
      final made = <_TestPhoto>[];
      final tall = await tester.runAsync(
        () => createTestImage(width: 90, height: 120),
      );
      await tester.pumpWidget(sliderApp(two, made));
      made[0].arrive(tall!);
      await tester.pumpAndSettle();
      final measured = sliderHeight(tester);
      expect(measured, moreOrLessEquals(400 * 120 / 90));
      expect(made.map((photo) => photo.headers), [null, null]);

      // 같은 글을 다시 받음 (주소와 머리글이 같다, 머리글은 새로 만든 Map이어도 값이 같으면 같다)
      await tester.pumpWidget(sliderApp([...two], made));
      expect(made, hasLength(2));
      await tester.pumpWidget(
        sliderApp(two, made, headers: {'Authorization': 'Bearer old'}),
      );
      await tester.pumpWidget(
        sliderApp(two, made, headers: {'Authorization': 'Bearer old'}),
      );
      expect(made, hasLength(4));

      // 로그인 값이 바뀜: 새 머리글로 다시 받는다. 새로 받는 것이 오기 전에도 칸의 높이는 그대로다
      await tester.pumpWidget(
        sliderApp(two, made, headers: {'Authorization': 'Bearer new'}),
      );
      await tester.pump();
      expect(made, hasLength(6));
      expect(made.skip(4).map((photo) => photo.headers), [
        {'Authorization': 'Bearer new'},
        {'Authorization': 'Bearer new'},
      ]);
      final shown = tester.widget<Image>(
        find.descendant(
          of: find.byType(DetailPhotoSlider),
          matching: find.byType(Image),
        ),
      );
      expect(shown.image, same(made[4]));
      expect(sliderHeight(tester), measured);
    },
  );
}
