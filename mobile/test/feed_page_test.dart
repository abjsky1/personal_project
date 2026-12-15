import 'dart:async';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/common_widgets.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:jjikmuk/formats.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/models.dart' show PickedPhoto;
import 'package:jjikmuk/post_edit_forms.dart';
import 'package:jjikmuk/upload_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_picker.dart';
import 'fake_server.dart';
import 'like_finders.dart';

// 가짜 서버로 카드, 다음 쪽 받기, 거르기, 새로 고침, 글 열기를 본다 (JM-90, 기획서 19.1절, 19.2절)
void main() {
  // 글 상세가 읽는 휴대폰의 좋아요 기록과, 보내는 중인 좋아요를 테스트마다 비운다 (JM-127)
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 가짜 서버를 부르는 피드 화면을 그리고 첫 답을 기다린다
  Future<void> showFeed(WidgetTester tester, FakeServer server) async {
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    await tester.pumpWidget(
      MaterialApp(
        home: FeedPage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pumpAndSettle();
  }

  testWidgets('카드: 끝난 글은 칼로리, 분석 중인 글은 "분석 중", 가린 사진은 안내', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([
        feedPostJson(3, kcal: 1500.4),
        feedPostJson(2, status: 'PENDING', kcal: null),
        feedPostJson(1, status: 'NOT_FOOD', kcal: null, photoHeld: true),
      ]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);

    expect(find.text('찍먹러3'), findsOneWidget);
    expect(find.text('1,500 kcal'), findsOneWidget);
    expect(find.text('분석 중'), findsOneWidget);
    expect(find.text(keepWords('관리자가 사진을 검토 중입니다')), findsOneWidget);
    // 글이 적어 화면이 차지 않으므로 2쪽까지 받고, 빈 목록이라 끝 표시
    expect(server.received, ['GET /api/posts?page=1', 'GET /api/posts?page=2']);
    expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);
  });

  // 카드의 숫자와 올린 때 (JM-124). 가짜 서버의 글은 따로 정하지 않으면 2026-11-28T08:24:58Z에 올린 글이다
  final cardDateText = formatCardWhen(
    DateTime.utc(2026, 11, 28, 8, 24, 58),
    DateTime.now(),
  );
  final cardDate = find.text(cardDateText);
  // 화면 읽기 프로그램은 날짜를 "11월 28일"처럼 읽는다
  final cardDateSpoken = speakCardWhen(
    DateTime.utc(2026, 11, 28, 8, 24, 58),
    DateTime.now(),
  );

  // 올린 때의 띠(글자를 감싼 Container)가 사진의 오른쪽 위 모서리에서 4만큼 안쪽에 있고, 사진 밖으로 나가지 않는지 본다
  void expectOnPhotoTopRight(WidgetTester tester, Finder date) {
    final card = find.byType(FeedCard);
    final photo = tester.getRect(
      find.descendant(of: card, matching: find.byType(AspectRatio)).first,
    );
    final band = tester.getRect(
      find.ancestor(of: date, matching: find.byType(Container)).first,
    );
    expect(band.right, moreOrLessEquals(photo.right - 4));
    expect(band.top, moreOrLessEquals(photo.top + 4));
    expect(band.left, greaterThanOrEqualTo(photo.left));
    expect(band.bottom, lessThanOrEqualTo(photo.bottom));
  }

  // 숫자 칸을 화면 읽기 프로그램이 읽을 글(Semantics의 label)로 찾는다
  Finder statsLabeled(String label) {
    return find.byWidgetPredicate(
      (widget) => widget is Semantics && widget.properties.label == label,
    );
  }

  // 숫자 줄에 보이는 숫자 글들 (왼쪽부터). 묶음마다 자리를 잡으려고 숨겨 둔 "99+"(Visibility)는 뺀다
  List<Text> visibleNumberTexts(WidgetTester tester, Finder stats) {
    final hidden = find
        .descendant(
          of: find.descendant(of: stats, matching: find.byType(Visibility)),
          matching: find.byType(Text),
        )
        .evaluate()
        .toSet();
    return find
        .descendant(of: stats, matching: find.byType(Text))
        .evaluate()
        .where((element) => !hidden.contains(element))
        .map((element) => element.widget as Text)
        .toList();
  }

  List<String> visibleNumbers(WidgetTester tester, Finder stats) {
    return visibleNumberTexts(tester, stats).map((text) => text.data!).toList();
  }

  // 글 하나만 있는 피드를 보여 준다 (2쪽은 빈 목록)
  Future<void> showOnePost(
    WidgetTester tester,
    Map<String, dynamic> post,
  ) async {
    final server = FakeServer();
    server.answerJson('GET /api/posts?page=1', feedPageJson([post]));
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);
  }

  testWidgets('카드: 둘째 줄에 좋아요, 댓글, 조회수, 사진 오른쪽 위에 올린 때 (JM-124)', (
    tester,
  ) async {
    // 화면 읽기 프로그램이 카드를 어떻게 읽는지도 본다
    final semantics = tester.ensureSemantics();
    await showOnePost(
      tester,
      feedPostJson(5, likes: 3, comments: 1, views: 27),
    );

    final card = find.byType(FeedCard);
    final stats = statsLabeled('좋아요 3, 댓글 1, 조회 27');
    expect(stats, findsOneWidget);
    // 보이는 것: 하트, 말풍선, 눈 아이콘이 이 순서로 놓이고, 숫자도 같은 순서(좋아요, 댓글, 조회수)로 아이콘 뒤에 붙는다
    final heart = tester.getTopLeft(find.byIcon(Icons.favorite_border)).dx;
    final bubble = tester.getTopLeft(find.byIcon(Icons.chat_bubble_outline)).dx;
    final eye = tester.getTopLeft(find.byIcon(Icons.visibility_outlined)).dx;
    expect(heart < bubble && bubble < eye, isTrue);
    expect(visibleNumbers(tester, stats), ['3', '1', '27']);
    // 숫자는 카드의 왼쪽 끝에서 시작한다. 올린 때는 둘째 줄이 아니라 사진의 오른쪽 위에 있다
    expect(tester.getTopLeft(stats).dx, tester.getTopLeft(card).dx);
    expectOnPhotoTopRight(tester, cardDate);
    // 띠는 글자 폭만큼만 차지한다 (사진 폭 전체를 덮는 줄이 아니다)
    expect(
      tester
          .getSize(
            find.ancestor(of: cardDate, matching: find.byType(Container)).first,
          )
          .width,
      lessThan(
        tester
                .getSize(
                  find
                      .descendant(of: card, matching: find.byType(AspectRatio))
                      .first,
                )
                .width /
            2,
      ),
    );
    // 화면 읽기 프로그램은 카드를 닉네임, 칼로리, 숫자, 올린 때 순서로 읽는다 (아이콘 옆의 숫자를 따로 읽지 않는다)
    expect(
      tester.getSemantics(card).label,
      '찍먹러5\n650 kcal\n좋아요 3, 댓글 1, 조회 27\n$cardDateSpoken',
    );
    semantics.dispose();
  });

  // 사진 여러 장 그림 (JM-152): 사진이 2장 이상인 글만, 올린 때 띠의 바로 왼쪽에. 가린 사진의 글에는 없다 (웹 카드와 같다)
  testWidgets(
    '카드: 사진이 여러 장인 글은 올린 때 띠의 왼쪽에 여러 장 그림, 한 장이거나 가린 글에는 없다 (JM-152)',
    (tester) async {
      final semantics = tester.ensureSemantics();
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([
          feedPostJson(3, photoCount: 3),
          feedPostJson(2),
          feedPostJson(
            1,
            status: 'NOT_FOOD',
            kcal: null,
            photoHeld: true,
            photoCount: 2,
          ),
        ]),
      );
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      await showFeed(tester, server);

      final cards = find.byType(FeedCard);
      final mark = find.byType(MultiPhotoMark);
      expect(mark, findsOneWidget);
      expect(find.descendant(of: cards.at(0), matching: mark), findsOneWidget);
      // 띠의 바로 왼쪽(3 띄움), 띠와 같은 높이의 가운데. 띠는 예전 자리 그대로(사진의 오른쪽 위에서 4 안쪽)
      final photo = tester.getRect(
        find
            .descendant(of: cards.at(0), matching: find.byType(AspectRatio))
            .first,
      );
      final band = tester.getRect(
        find
            .ancestor(
              of: find.descendant(of: cards.at(0), matching: cardDate),
              matching: find.byType(Container),
            )
            .first,
      );
      final icon = tester.getRect(mark);
      expect(band.right, moreOrLessEquals(photo.right - 4));
      expect(band.top, moreOrLessEquals(photo.top + 4));
      expect(icon.size, const Size(16, 16));
      expect(icon.right, moreOrLessEquals(band.left - 3));
      expect(icon.center.dy, moreOrLessEquals(band.center.dy));
      expect(icon.top, greaterThanOrEqualTo(photo.top));
      // 화면 읽기 프로그램은 올린 때 바로 앞에 "사진 여러 장"을 읽는다 (웹의 숨은 글자와 같은 말)
      expect(
        tester.getSemantics(cards.at(0)).label,
        endsWith('\n사진 여러 장\n$cardDateSpoken'),
      );
      expect(
        tester.getSemantics(cards.at(1)).label,
        isNot(contains('사진 여러 장')),
      );
      expect(
        tester.getSemantics(cards.at(2)).label,
        isNot(contains('사진 여러 장')),
      );
      semantics.dispose();
    },
  );

  testWidgets('글자를 크게 키운 좁은 화면에서도 여러 장 그림과 띠는 사진 안에 있고 넘치지 않는다 (JM-152)', (
    tester,
  ) async {
    // 360 폭 안드로이드에 글자 크기 3배, 지난해의 긴 날짜 (JM-124의 띠 시험과 같은 조건)
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    tester.platformDispatcher.textScaleFactorTestValue = 3;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final now = DateTime.now();
    final lastYear = DateTime.utc(now.year - 1, 6, 15, 3);
    await showOnePost(
      tester,
      feedPostJson(
        5,
        status: 'NOT_FOOD',
        kcal: null,
        photoCount: 4,
        createdAt: lastYear.toIso8601String(),
      ),
    );

    expect(tester.takeException(), isNull);
    final photo = tester.getRect(
      find
          .descendant(
            of: find.byType(FeedCard),
            matching: find.byType(AspectRatio),
          )
          .first,
    );
    final icon = tester.getRect(find.byType(MultiPhotoMark));
    expectOnPhotoTopRight(tester, find.text(formatCardWhen(lastYear, now)));
    expect(icon.left, greaterThanOrEqualTo(photo.left));
    expect(icon.top, greaterThanOrEqualTo(photo.top));
  });

  testWidgets('글자를 작게 줄여 띠가 그림보다 낮아져도 띠는 사진 한 장인 카드와 같은 자리다 (JM-152 검토)', (
    tester,
  ) async {
    tester.platformDispatcher.textScaleFactorTestValue = 0.85;
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(2, photoCount: 3), feedPostJson(1)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);

    final cards = find.byType(FeedCard);
    // 카드마다 사진 칸과 올린 때 띠의 자리
    (Rect, Rect) photoAndBand(int index) {
      final photo = tester.getRect(
        find
            .descendant(of: cards.at(index), matching: find.byType(AspectRatio))
            .first,
      );
      final band = tester.getRect(
        find
            .ancestor(
              of: find.descendant(of: cards.at(index), matching: cardDate),
              matching: find.byType(Container),
            )
            .first,
      );
      return (photo, band);
    }

    final (manyPhoto, manyBand) = photoAndBand(0);
    final (onePhoto, oneBand) = photoAndBand(1);
    // 띠가 그림(16)보다 낮다: 이때도 띠는 사진의 위에서 4
    expect(manyBand.height, lessThan(16));
    expect(manyBand.top - manyPhoto.top, moreOrLessEquals(4));
    expect(
      manyBand.top - manyPhoto.top,
      moreOrLessEquals(oneBand.top - onePhoto.top),
    );
    expect(manyBand.height, moreOrLessEquals(oneBand.height));
    expect(manyBand.right - manyPhoto.right, moreOrLessEquals(-4));
    // 그림은 띠의 가운데 높이에 그대로 16
    final icon = tester.getRect(find.byType(MultiPhotoMark));
    expect(icon.size, const Size(16, 16));
    expect(icon.center.dy, moreOrLessEquals(manyBand.center.dy));
  });

  testWidgets('여러 장 그림은 웹과 같은 모양을 그린다: 그림자 다음에 흰 선과 흰 사각형 (JM-152 검토)', (
    tester,
  ) async {
    await showOnePost(tester, feedPostJson(3, photoCount: 2));
    final scale = 16 / 24;
    const shadow = Color(0x8C000000);
    expect(
      find.descendant(
        of: find.byType(MultiPhotoMark),
        matching: find.byType(CustomPaint),
      ),
      paints
        ..save()
        ..translate(x: 0, y: 1)
        ..path(color: shadow)
        ..rrect(color: shadow)
        ..restore()
        ..path(color: Colors.white, style: PaintingStyle.stroke)
        ..rrect(
          rrect: RRect.fromLTRBR(
            3.5 * scale,
            7.5 * scale,
            16.5 * scale,
            20.5 * scale,
            Radius.circular(2.5 * scale),
          ),
          color: Colors.white,
        ),
    );
  });

  testWidgets(
    '사진 자리에 안내 글이 있으면(썸네일 주소가 아직 없음) 여러 장이어도 그림을 얹지 않는다 (JM-152 검토)',
    (tester) async {
      // 가렸다 풀린 글: 사진은 풀렸지만 서버가 아직 썸네일 주소를 주지 않았다
      await showOnePost(tester, {
        ...feedPostJson(4, photoCount: 3),
        'thumbnailPath': null,
      });
      expect(find.byType(HeldPhoto), findsOneWidget);
      expect(find.byType(MultiPhotoMark), findsNothing);
    },
  );

  testWidgets('아이콘은 숫자와 상관없이 같은 자리: 모두 99+일 때 양쪽 끝과 가운데 (JM-124, 운영자 12-05)', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([
        feedPostJson(2, likes: 0, comments: 7, views: 4),
        feedPostJson(1, likes: 120, comments: 100, views: 154),
      ]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);

    final cards = find.byType(FeedCard);
    // 카드 왼쪽에서 잰 세 아이콘의 자리
    List<double> iconPlaces(int index) {
      final card = cards.at(index);
      final left = tester.getTopLeft(card).dx;
      return [
        Icons.favorite_border,
        Icons.chat_bubble_outline,
        Icons.visibility_outlined,
      ].map((icon) {
        final found = find.descendant(of: card, matching: find.byIcon(icon));
        return tester.getTopLeft(found).dx - left;
      }).toList();
    }

    // 숫자가 달라도(0, 7, 4와 99+, 99+, 99+) 아이콘 셋의 자리가 같다
    expect(iconPlaces(0), iconPlaces(1));
    // 모두 99+인 카드: 하트는 카드 왼쪽 끝, 눈의 "99+"는 카드 오른쪽 끝, 말풍선 묶음은 카드 가운데
    final full = cards.at(1);
    final card = tester.getRect(full);
    final stats = statsLabeled('좋아요 120, 댓글 100, 조회 154');
    final numbers = visibleNumberTexts(tester, stats);
    expect(numbers.map((text) => text.data), ['99+', '99+', '99+']);
    expect(iconPlaces(1).first, moreOrLessEquals(0, epsilon: 0.01));
    expect(
      tester.getRect(find.byWidget(numbers.last)).right,
      moreOrLessEquals(card.right, epsilon: 0.01),
    );
    final bubble = tester.getRect(
      find.descendant(
        of: full,
        matching: find.byIcon(Icons.chat_bubble_outline),
      ),
    );
    final middle = tester.getRect(find.byWidget(numbers[1]));
    expect(
      (bubble.left + middle.right) / 2,
      moreOrLessEquals(card.center.dx, epsilon: 0.01),
    );
  });

  testWidgets('숫자는 100부터 99+, 그래도 칸이 모자라면 숫자 쪽을 작게 그린다 (JM-124)', (
    tester,
  ) async {
    // 360 폭 안드로이드(화면 배율 3)라 카드 폭은 104다
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    addTearDown(tester.view.reset);
    // 지난해 글이라 올린 때가 25.06.15처럼 길다 (2027년이 되면 2026년의 글이 모두 이렇다). 숫자는 아주 크게
    // 6월의 글이라 해가 바뀐 첫날에 돌려도 하루가 넘는다 (지난 시간이 아니라 날짜가 나온다)
    final now = DateTime.now();
    final lastYear = DateTime.utc(now.year - 1, 6, 15, 3);
    await showOnePost(
      tester,
      feedPostJson(
        5,
        likes: 12345,
        comments: 6789,
        views: 1234567,
        createdAt: lastYear.toIso8601String(),
      ),
    );

    // 줄이 넘쳤으면 플러터가 오류를 낸다
    expect(tester.takeException(), isNull);
    // 보이는 숫자는 셋 다 99+이고, 화면 읽기 프로그램은 정확한 숫자를 읽는다
    final stats = statsLabeled('좋아요 12345, 댓글 6789, 조회 1234567');
    expect(visibleNumbers(tester, stats), ['99+', '99+', '99+']);
    // 세 묶음의 원래 폭이 칸보다 넓어 줄 전체를 칸에 맞게 줄여 그렸고(…로 줄이지 않는다), 마지막 숫자가 카드 안에서 끝난다
    final row = find.descendant(of: stats, matching: find.byType(Row)).first;
    expect(
      tester.renderObject<RenderBox>(row).size.width,
      greaterThan(tester.getSize(stats).width),
    );
    final lastNumber = find.byWidget(visibleNumberTexts(tester, stats).last);
    expect(
      tester.getRect(lastNumber).right,
      lessThanOrEqualTo(tester.getTopRight(find.byType(FeedCard)).dx + 0.01),
    );
    // 올린 때는 줄이지 않고 사진의 오른쪽 위에 다 보인다
    expectOnPhotoTopRight(tester, find.text(formatCardWhen(lastYear, now)));
  });

  testWidgets('글자를 크게 키워도 띠는 사진 안에 있고, 가린 사진의 안내 글을 가리지 않는다 (JM-124)', (
    tester,
  ) async {
    // 360 폭 안드로이드에 글자 크기 3배 (띠의 글자는 1.3배까지만 커진다)
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 3;
    tester.platformDispatcher.textScaleFactorTestValue = 3;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    // 음식이 아니라고 본 글: 칼로리 칸이 비어 첫 줄이 넘치지 않는다
    // 지난해 6월의 글이라 올린 때가 25.06.15처럼 길다 (띠가 사진 폭을 넘으려 하면 …로 줄어야 한다)
    final now = DateTime.now();
    final lastYear = DateTime.utc(now.year - 1, 6, 15, 3);
    await showOnePost(
      tester,
      feedPostJson(
        5,
        status: 'NOT_FOOD',
        kcal: null,
        photoHeld: true,
        createdAt: lastYear.toIso8601String(),
      ),
    );

    expect(tester.takeException(), isNull);
    final date = find.text(formatCardWhen(lastYear, now));
    expectOnPhotoTopRight(tester, date);
    final band = tester.getRect(
      find.ancestor(of: date, matching: find.byType(Container)).first,
    );
    final notice = tester.getRect(find.text(keepWords('관리자가 사진을 검토 중입니다')));
    expect(notice.top, greaterThanOrEqualTo(band.bottom));
  });

  testWidgets('서버가 숫자를 보내지 않으면(JM-124 배포 전) 숫자 없이 사진 위의 올린 때만 보인다', (
    tester,
  ) async {
    final old = feedPostJson(5);
    old.remove('likeCount');
    old.remove('commentCount');
    old.remove('viewCount');
    await showOnePost(tester, old);

    expect(find.byIcon(Icons.favorite_border), findsNothing);
    expectOnPhotoTopRight(tester, cardDate);
  });

  testWidgets('다음 쪽에 또 온 글은 한 번만 보이고, 빈 쪽을 받으면 그만 받는다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(10), feedPostJson(9), feedPostJson(8)]),
    );
    // 1쪽을 받은 뒤 새 글이 두 개 올라와서 8번이 2쪽으로 밀려 또 온 경우
    server.answerJson(
      'GET /api/posts?page=2',
      feedPageJson([feedPostJson(8), feedPostJson(7)], page: 2),
    );
    server.answerJson('GET /api/posts?page=3', feedPageJson([], page: 3));
    await showFeed(tester, server);

    expect(find.text('찍먹러8'), findsOneWidget);
    expect(find.text('찍먹러7'), findsOneWidget);
    expect(server.received, [
      'GET /api/posts?page=1',
      'GET /api/posts?page=2',
      'GET /api/posts?page=3',
    ]);
  });

  testWidgets('글이 많으면 아래 끝에 가까워질 때 다음 쪽을 받는다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      // 1쪽은 24개: 100번부터 77번까지
      feedPageJson(
        List.generate(24, (index) => feedPostJson(100 - index)),
        totalPages: 2,
      ),
    );
    server.answerJson(
      'GET /api/posts?page=2',
      feedPageJson([feedPostJson(76)], page: 2, totalPages: 2),
    );
    server.answerJson('GET /api/posts?page=3', feedPageJson([], page: 3));
    await showFeed(tester, server);
    expect(server.received, ['GET /api/posts?page=1']);

    // 아래로 끝까지 내린다
    await tester.drag(find.byType(ListView), const Offset(0, -3000));
    await tester.pumpAndSettle();
    expect(server.received, contains('GET /api/posts?page=2'));
  });

  testWidgets('첫 쪽을 받지 못하면 안내와 다시 시도, 누르면 다시 받는다', (tester) async {
    final server = FakeServer();
    server.answers['GET /api/posts?page=1'] = http.Response('', 500);
    await showFeed(tester, server);
    expect(find.text('피드를 불러오지 못했어요.'), findsOneWidget);

    server.answerJson('GET /api/posts?page=1', feedPageJson([feedPostJson(5)]));
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(find.text('찍먹러5'), findsOneWidget);
  });

  testWidgets('위에서 당기면 1쪽부터 다시 받아 목록을 바꾼다 (새 글이 맨 앞, 지운 글은 빠짐)', (
    tester,
  ) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(5), feedPostJson(4)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    await showFeed(tester, server);
    expect(find.text('찍먹러4'), findsOneWidget);

    // 그사이 6번이 올라오고 4번이 지워졌다
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(6), feedPostJson(5)]),
    );
    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(find.text('찍먹러4'), findsNothing);
    // 6번이 5번보다 왼쪽(같은 줄의 앞 칸)에 있다
    expect(
      tester.getTopLeft(find.text('찍먹러6')).dx,
      lessThan(tester.getTopLeft(find.text('찍먹러5')).dx),
    );
    expect(
      server.received.where((key) => key == 'GET /api/posts?page=1').length,
      2,
    );
  });

  testWidgets('다음 쪽을 받는 중에 새로 고침이 실패해도, 버린 쪽을 다시 받는다 (목록이 짧아 내릴 수 없을 때)', (
    tester,
  ) async {
    // 첫 2쪽 요청의 답은 붙잡아 두고, 새로 고침(두 번째 1쪽 요청)은 실패시킨다
    final heldPage2 = Completer<http.Response>();
    var page1Calls = 0;
    var page2Calls = 0;
    final client = MockClient((request) async {
      if (request.url.queryParameters['page'] == '1') {
        page1Calls++;
        if (page1Calls == 1) {
          return jsonResponse(feedPageJson([feedPostJson(5)]));
        } else {
          return http.Response('', 500);
        }
      } else {
        page2Calls++;
        if (page2Calls == 1) {
          return heldPage2.future;
        } else {
          return jsonResponse(feedPageJson([], page: 2));
        }
      }
    });
    final api = ApiClient(baseUrl: 'https://test', client: client);
    await tester.pumpWidget(
      MaterialApp(
        home: FeedPage(api: api, picker: FakePicker()),
      ),
    );
    // 1쪽을 그리고 나면 목록이 짧아 2쪽을 묻는다 (답은 붙잡혀 있다)
    await tester.pump();
    await tester.pump();
    expect(page2Calls, 1);

    // 당겨서 새로 고치지만 실패한다 → 버린 2쪽을 다시 받아 끝까지 간다
    await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
    await tester.pumpAndSettle();
    expect(page1Calls, 2);
    expect(page2Calls, 2);
    expect(find.text('마지막 글까지 다 봤어요.'), findsOneWidget);

    // 붙잡혀 있던 첫 2쪽 답은 늦게 와도 버린다 (새로 고치기 전에 보낸 요청)
    heldPage2.complete(jsonResponse(feedPageJson([feedPostJson(4)], page: 2)));
    await tester.pumpAndSettle();
    expect(find.text('찍먹러4'), findsNothing);
  });

  testWidgets('카드를 누르면 글 상세로 가고, 앱 조회 기록을 보낸다', (tester) async {
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(203)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    await showFeed(tester, server);

    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();
    expect(find.text('굴 좋아'), findsOneWidget);
    expect(server.received, contains('POST /api/posts/203/app-view'));
  });

  testWidgets(
    '위 막대의 [사진 올리기]로 올리면 방금 올린 글의 상세가 열리고(앱 조회 기록 없이), 뒤로 오면 새 글이 맨 위에 있다 (JM-130)',
    (tester) async {
      tester.view.physicalSize = const Size(800, 3000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([feedPostJson(1)]),
      );
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      final picker = FakePicker()
        ..next = PickedPhoto.of(Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0]));
      final api = ApiClient(baseUrl: 'https://test', client: server.client());
      await tester.pumpWidget(
        MaterialApp(
          home: FeedPage(api: api, picker: picker),
        ),
      );
      await tester.pumpAndSettle();

      // 위 막대의 초록 단추로 사진 올리기 화면을 연다
      await tester.tap(find.widgetWithText(FilledButton, '사진 올리기'));
      await tester.pumpAndSettle();
      expect(find.text('앨범에서 고르기'), findsOneWidget);
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).at(0), '앱러');
      await tester.enterText(find.byType(TextField).at(1), '1234');

      // 올라가면 새 글 312는 분석 중이고, 피드 1쪽의 맨 위에 있다
      final newPost = confirmedPostJson();
      newPost['id'] = 312;
      newPost['nickname'] = '앱러';
      (newPost['analysis'] as Map<String, dynamic>).addAll({
        'status': 'PENDING',
        'aiTotals': null,
      });
      server.answerJson('POST /api/posts', {'id': 312}, status: 201);
      server.answerJson('GET /api/posts/312', newPost);
      server.answerJson('GET /api/posts/312/comments', commentPageJson([]));
      server.answerJson('GET /api/posts/312/analysis', {'status': 'PENDING'});
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([
          feedPostJson(312, status: 'PENDING', kcal: null),
          feedPostJson(1),
        ]),
      );
      server.received.clear();
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();

      // 방금 올린 글의 상세: 분석 중이라는 안내. 앱 조회 기록은 보내지 않고, 뒤의 피드는 1쪽부터 다시 받았다
      expect(find.text('앱러'), findsOneWidget);
      expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);
      expect(server.received, contains('GET /api/posts?page=1'));
      expect(server.received, isNot(contains('POST /api/posts/312/app-view')));

      // 상세에 있는 동안 분석이 끝난다: 2초 뒤에 물어 끝난 것을 보고 글을 다시 받는다
      final donePost = confirmedPostJson();
      donePost['id'] = 312;
      donePost['nickname'] = '앱러';
      server.answerJson('GET /api/posts/312/analysis', {'status': 'DONE'});
      server.answerJson('GET /api/posts/312', donePost);
      await tester.pump(const Duration(seconds: 2));
      await tester.pumpAndSettle();
      expect(find.text('칼로리를 분석하고 있어요…'), findsNothing);

      // 뒤로 가면 사진 올리기 화면이 아니라 피드이고, 새 글이 맨 앞 카드다
      // 피드는 올린 직후(분석 중)에 받았지만, 카드는 상세가 받은 끝난 분석(확정한 225 kcal)을 보여 준다
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.text('앨범에서 고르기'), findsNothing);
      final firstCard = find.byType(FeedCard).first;
      expect(
        find.descendant(of: firstCard, matching: find.text('찍먹러312')),
        findsOneWidget,
      );
      expect(
        find.descendant(of: firstCard, matching: find.text('225 kcal')),
        findsOneWidget,
      );
      expect(find.text('분석 중'), findsNothing);
    },
  );

  testWidgets(
    '안드로이드가 사진을 고르는 동안 앱을 닫았다가 다시 열면, 그 사진으로 사진 올리기 화면을 다시 연다 (JM-130 검토)',
    (tester) async {
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([feedPostJson(1)]),
      );
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      final picker = FakePicker()
        ..lost = [
          PickedPhoto.of(Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0])),
        ];
      final api = ApiClient(baseUrl: 'https://test', client: server.client());
      await tester.pumpWidget(
        MaterialApp(
          home: FeedPage(api: api, picker: picker),
        ),
      );
      await tester.pumpAndSettle();

      // 사진 올리기 화면이 고른 사진과 함께 열려 있다. 뒤로 가면 피드다
      expect(picker.recoverAsked, 1);
      expect(find.text('앨범에서 고르기'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(UploadPage),
          matching: find.byType(Image),
        ),
        findsOneWidget,
      );
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(find.text('찍먹러1'), findsOneWidget);
      expect(find.text('앨범에서 고르기'), findsNothing);
    },
  );

  testWidgets(
    '4장보다 많이 고르던 중에 앱이 닫혔으면 사진 없이 사진 올리기 화면을 열고 다시 고르라고 알린다 (JM-152 검토)',
    (tester) async {
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([feedPostJson(1)]),
      );
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      final picker = FakePicker()
        ..lost = List.filled(
          5,
          PickedPhoto.of(Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0])),
        );
      final api = ApiClient(baseUrl: 'https://test', client: server.client());
      await tester.pumpWidget(
        MaterialApp(
          home: FeedPage(api: api, picker: picker),
        ),
      );
      await tester.pumpAndSettle();

      expect(picker.recoverAsked, 1);
      expect(find.text('앨범에서 고르기'), findsOneWidget);
      expect(find.text('사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.'), findsOneWidget);
      expect(
        find.descendant(
          of: find.byType(UploadPage),
          matching: find.byType(Image),
        ),
        findsNothing,
      );
    },
  );

  testWidgets('닫히기 전에 고른 사진이 없거나 찾지 못하면 피드만 보인다 (JM-130 검토)', (tester) async {
    final server = FakeServer();
    server.answerJson('GET /api/posts?page=1', feedPageJson([feedPostJson(1)]));
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    // 진짜 고르기(DevicePhotoPicker): 테스트에는 휴대폰 쪽 기능이 없어 찾다가 실패한다
    await tester.pumpWidget(MaterialApp(home: FeedPage(api: api)));
    await tester.pumpAndSettle();

    expect(find.text('찍먹러1'), findsOneWidget);
    expect(find.text('앨범에서 고르기'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('상세에서 분석이 끝나면 피드 카드도 칼로리로 바뀌고, 사진을 가린 글이면 카드도 사진을 가린다 (JM-130)', (
    tester,
  ) async {
    // 상세의 분석 칸이 첫 화면에 그려지게 테스트 화면을 세로로 길게 한다
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(7, status: 'PENDING', kcal: null)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson('GET /api/posts/7', analysingPostJson(7));
    server.answerJson('GET /api/posts/7/analysis', {'status': 'PENDING'});
    server.answers['POST /api/posts/7/app-view'] = http.Response('', 204);
    await showFeed(tester, server);
    expect(find.text('분석 중'), findsOneWidget);

    await tester.tap(find.text('찍먹러7'));
    await tester.pumpAndSettle();
    expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);

    // 분석이 끝났고, 사진 검토에서 사진을 가렸다
    final done = confirmedPostJson();
    done['id'] = 7;
    done['photoHeld'] = true;
    done['imagePath'] = null;
    server.answerJson('GET /api/posts/7', done);
    server.answerJson('GET /api/posts/7/analysis', {'status': 'DONE'});
    await tester.pump(const Duration(seconds: 2));
    await tester.pumpAndSettle();

    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(find.text('분석 중'), findsNothing);
    expect(find.text('225 kcal'), findsOneWidget);
    expect(
      find.descendant(
        of: find.byType(FeedCard),
        matching: find.byType(HeldPhoto),
      ),
      findsOneWidget,
    );
  });

  testWidgets('상세가 늦게 받은 "분석 중"으로 끝난 카드를 되돌리지 않는다 (JM-130)', (tester) async {
    // 상세의 분석 칸이 첫 화면에 그려지게 테스트 화면을 세로로 길게 한다
    tester.view.physicalSize = const Size(800, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson('GET /api/posts?page=1', feedPageJson([feedPostJson(8)]));
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson('GET /api/posts/8', analysingPostJson(8));
    server.answerJson('GET /api/posts/8/analysis', {'status': 'PENDING'});
    server.answers['POST /api/posts/8/app-view'] = http.Response('', 204);
    await showFeed(tester, server);

    await tester.tap(find.text('찍먹러8'));
    await tester.pumpAndSettle();
    expect(find.text('칼로리를 분석하고 있어요…'), findsOneWidget);
    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(find.text('650 kcal'), findsOneWidget);
    expect(find.text('분석 중'), findsNothing);
  });

  // 글 203의 상세를 열어 지우고 피드로 돌아온다 (비밀번호 1234)
  // 화면이 낮으면 상세의 아래쪽 칸은 아직 그리지 않아서, 보일 때까지 목록을 올려 가며 찾는다
  // settle: 돌아온 뒤 화면이 멈출 때까지 그릴지. 피드가 새로 고치는 중이면 돌던 표시가 멈추지 않아 false로 부른다
  //   (false면 지운 답을 받아 카드를 뺀 데까지만 그린다)
  Future<void> deletePost203(WidgetTester tester, {bool settle = true}) async {
    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();
    // 피드는 상세 아래에 가려져 있어(offstage) 찾는 대상에 들지 않는다
    final detailList = find.byType(ListView);
    await tester.dragUntilVisible(
      find.text('글 삭제'),
      detailList,
      const Offset(0, -200),
    );
    await tester.tap(find.text('글 삭제'));
    await tester.pumpAndSettle();
    final deleteForm = find.byType(CommentDeleteForm);
    final deleteButton = find.descendant(
      of: deleteForm,
      matching: find.text('삭제'),
    );
    await tester.enterText(
      find.descendant(of: deleteForm, matching: find.byType(TextField)),
      '1234',
    );
    await tester.pumpAndSettle();
    // 찾은 단추는 목록의 맨 위 끝에 붙는다. 누를 수 있게 화면 가운데 쪽으로 내린다
    await tester.dragUntilVisible(
      deleteButton,
      detailList,
      const Offset(0, -200),
    );
    await tester.drag(detailList, const Offset(0, 150));
    await tester.pumpAndSettle();
    await tester.tap(deleteButton);
    await tester.pumpAndSettle();
    await tester.tap(find.text('확인'));
    if (settle) {
      await tester.pumpAndSettle();
    } else {
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 50));
    }
  }

  // 글 203을 열고 지울 수 있게 답을 정해 둔다
  void answerPost203(FakeServer server) {
    server.answerJson('GET /api/posts/203', unconfirmedPostJson());
    server.answerJson('GET /api/posts/203/comments', commentPageJson([]));
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    server.answers['POST /api/posts/203/delete'] = http.Response('', 204);
  }

  testWidgets('상세에서 글을 지우면 피드로 돌아와 그 카드만 빠진다. 열어 보니 지운 글이어도 카드를 뺀다 (JM-135)', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(203), feedPostJson(204), feedPostJson(205)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    answerPost203(server);
    final gone = {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'a',
    };
    server.answerJson('GET /api/posts/205', gone, status: 404);
    server.answerJson('GET /api/posts/205/comments', gone, status: 404);
    await showFeed(tester, server);

    // 1. 글 203을 열어 지운다: 피드로 돌아오고 그 카드만 빠진다 (피드를 다시 받지 않는다)
    await deletePost203(tester);
    expect(find.text('찍먹러203'), findsNothing);
    expect(find.text('찍먹러204'), findsOneWidget);
    expect(find.text('찍먹러205'), findsOneWidget);
    expect(
      server.received.where((key) => key == 'GET /api/posts?page=1'),
      hasLength(1),
    );

    // 2. 글 205는 열어 보니 이미 지운 글이다: 안내를 보이고, 돌아오면 그 카드도 빠져 있다
    await tester.tap(find.text('찍먹러205'));
    await tester.pumpAndSettle();
    expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(find.text('찍먹러205'), findsNothing);
    expect(find.text('찍먹러204'), findsOneWidget);
  });

  testWidgets(
    '글을 지워 카드가 빠지면 다음에는 마지막으로 받은 쪽부터 다시 받아, 앞으로 당겨진 글을 건너뛰지 않는다 (JM-135 검토)',
    (tester) async {
      final server = FakeServer();
      // 1쪽은 24개: 203번과 180번부터 158번까지. 2쪽도 24개: 157번부터 134번까지
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([
          feedPostJson(203),
          ...List.generate(23, (index) => feedPostJson(180 - index)),
        ], totalPages: 2),
      );
      answerPost203(server);
      await showFeed(tester, server);
      expect(server.received, ['GET /api/posts?page=1']);

      // 1. 글 203을 지운다. 서버에서는 뒤의 글이 한 칸씩 당겨져, 157번이 1쪽의 끝으로 넘어간다
      await deletePost203(tester);
      expect(find.text('찍먹러203'), findsNothing);
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson(
          List.generate(24, (index) => feedPostJson(180 - index)),
          totalPages: 2,
        ),
      );
      server.answerJson(
        'GET /api/posts?page=2',
        feedPageJson(
          List.generate(23, (index) => feedPostJson(156 - index)),
          page: 2,
          totalPages: 2,
        ),
      );
      server.answerJson('GET /api/posts?page=3', feedPageJson([], page: 3));
      server.received.clear();

      // 2. 아래로 내리면 1쪽을 다시 받고(이미 받은 글은 거른다), 그다음에 2쪽을 받는다
      await tester.drag(find.byType(ListView), const Offset(0, -3000));
      await tester.pumpAndSettle();
      expect(server.received.first, 'GET /api/posts?page=1');
      await tester.drag(find.byType(ListView), const Offset(0, -6000));
      await tester.pumpAndSettle();
      expect(
        server.received.where((key) => key.startsWith('GET /api/posts?page=')),
        [
          'GET /api/posts?page=1',
          'GET /api/posts?page=2',
          'GET /api/posts?page=3',
        ],
      );
      // 3. 당겨진 157번이 빠지지 않았고, 한 번만 있다
      await tester.dragUntilVisible(
        find.text('찍먹러157'),
        find.byType(ListView),
        const Offset(0, 300),
      );
      expect(find.text('찍먹러157'), findsOneWidget);
    },
  );

  testWidgets(
    '지우기 전에 당겨서 보낸 새로 고침의 답이 지운 뒤에 와도, 지운 글의 카드를 다시 넣지 않는다 (JM-135 검토)',
    (tester) async {
      final server = FakeServer();
      final page = feedPageJson([feedPostJson(203), feedPostJson(204)]);
      server.answerJson('GET /api/posts?page=1', page);
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      answerPost203(server);
      await showFeed(tester, server);

      // 1. 당겨서 새로 고친다. 서버는 지우기 전의 목록(203번이 있음)을 만들었지만 답이 늦게 온다
      final late = Completer<http.Response>();
      server.held['GET /api/posts?page=1'] = late.future;
      await tester.fling(find.byType(ListView), const Offset(0, 400), 1000);
      // 당긴 것이 새로 고침이 되기까지 몇 장을 그린다 (돌던 표시가 멈추지 않아 pumpAndSettle은 쓸 수 없다)
      for (var frame = 0; frame < 5; frame++) {
        await tester.pump(const Duration(milliseconds: 200));
      }
      expect(
        server.received.where((key) => key == 'GET /api/posts?page=1'),
        hasLength(2),
      );
      // 2. 그사이 글 203을 열어 지운다 (새로 고침의 답을 기다린 지 15초가 지나기 전)
      await deletePost203(tester, settle: false);
      expect(server.received, contains('POST /api/posts/203/delete'));
      // 3. 늦은 답이 와도 203번은 다시 들어오지 않는다
      late.complete(jsonResponse(page));
      await tester.pumpAndSettle();
      expect(find.text('찍먹러203'), findsNothing);
      expect(find.text('찍먹러204'), findsOneWidget);
    },
  );

  testWidgets(
    '"내가 보고 확정"으로 올린 글은 상세에서 비밀번호를 다시 묻지 않고 올릴 때의 비밀번호로 확정하고, 카드도 확정한 칼로리가 된다 (JM-135)',
    (tester) async {
      tester.view.physicalSize = const Size(800, 4000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([feedPostJson(1)]),
      );
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      final picker = FakePicker()
        ..next = PickedPhoto.of(Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0]));
      final api = ApiClient(baseUrl: 'https://test', client: server.client());
      await tester.pumpWidget(
        MaterialApp(
          home: FeedPage(api: api, picker: picker),
        ),
      );
      await tester.pumpAndSettle();

      // 1. "내가 보고 확정"을 골라 올린다
      await tester.tap(find.widgetWithText(FilledButton, '사진 올리기'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField).at(0), '앱러');
      await tester.enterText(find.byType(TextField).at(1), '5678');
      await tester.tap(find.text('AI가 낸 후보를 보고 내가 확정할게요'));
      await tester.pumpAndSettle();
      final newPost = unconfirmedPostJson();
      newPost['id'] = 312;
      final confirmed = confirmedAfterEditJson();
      confirmed['id'] = 312;
      server.answerJson('POST /api/posts', {'id': 312}, status: 201);
      server.answerJson('GET /api/posts/312', newPost);
      server.answerJson('GET /api/posts/312/comments', commentPageJson([]));
      server.answerJson('POST /api/posts/312/confirm', confirmed);
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([feedPostJson(312, kcal: 530.8), feedPostJson(1)]),
      );
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(
        multipartParts(
          server.requests[server.received.indexOf('POST /api/posts')],
        )['confirmMode']!.text,
        'USER',
      );

      // 2. 상세의 확정 칸은 펼쳐져 있고 비밀번호 칸이 없다. 확정하면 올릴 때의 비밀번호를 보낸다
      expect(find.text('이 앱에서 방금 올린 글이라 비밀번호 없이 확정할 수 있어요.'), findsOneWidget);
      await tester.tap(
        find.descendant(
          of: find.byType(ConfirmForm),
          matching: find.text('확정'),
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      expect(
        (lastJsonBody(server, 'POST /api/posts/312/confirm')!
            as Map)['password'],
        '5678',
      );

      // 3. 피드로 돌아오면 새 글의 카드가 확정한 칼로리다 (피드를 다시 받지 않아도)
      await tester.pageBack();
      await tester.pumpAndSettle();
      final firstCard = find.byType(FeedCard).first;
      expect(
        find.descendant(of: firstCard, matching: find.text('410 kcal')),
        findsOneWidget,
      );
    },
  );

  // 좋아요 4인 글 203과 204가 있는 피드를 그린다 (좋아요 테스트)
  // 상세의 좋아요 단추가 첫 화면에 보이게 테스트 화면을 세로로 길게 한다
  Future<FakeServer> showFeedForLike(WidgetTester tester) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([
        feedPostJson(203, likes: 4, comments: 1, views: 11),
        feedPostJson(204, likes: 4, comments: 1, views: 11),
      ]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    await showFeed(tester, server);
    return server;
  }

  // 글 203을 열어 좋아요를 누르고, 답이 오기 전에 피드로 돌아온다. 붙잡아 둔 좋아요의 답을 돌려준다
  Future<Completer<http.Response>> likeAndGoBack(
    WidgetTester tester,
    FakeServer server,
  ) async {
    final answer = Completer<http.Response>();
    server.held['POST /api/posts/203/like'] = answer.future;
    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();
    await tester.tap(likeTap());
    await tester.pump();
    await tester.pageBack();
    await tester.pumpAndSettle();
    return answer;
  }

  testWidgets('상세에서 좋아요를 누르고 돌아오면 그 글 카드의 숫자만 바뀐다 (피드를 다시 받지 않는다, JM-127)', (
    tester,
  ) async {
    final server = await showFeedForLike(tester);
    server.answerJson('POST /api/posts/203/like', {'likeCount': 6});

    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    await tester.pageBack();
    await tester.pumpAndSettle();

    expect(statsLabeled('좋아요 6, 댓글 1, 조회 11'), findsOneWidget);
    expect(statsLabeled('좋아요 4, 댓글 1, 조회 11'), findsOneWidget);
    expect(
      server.received.where((key) => key == 'GET /api/posts?page=1'),
      hasLength(1),
    );
  });

  testWidgets(
    '좋아요의 답을 기다리는 사이에 돌아와도, 답이 오면 그 글 카드의 숫자가 바뀌고 휴대폰에 남는다 (JM-127)',
    (tester) async {
      final server = await showFeedForLike(tester);
      final answer = await likeAndGoBack(tester, server);
      expect(statsLabeled('좋아요 4, 댓글 1, 조회 11'), findsNWidgets(2));

      answer.complete(jsonResponse({'likeCount': 6}));
      await tester.pumpAndSettle();
      expect(statsLabeled('좋아요 6, 댓글 1, 조회 11'), findsOneWidget);
      final store = await SharedPreferences.getInstance();
      expect(store.getBool('liked:203'), isTrue);
    },
  );

  testWidgets(
    '좋아요의 답을 기다리는 사이에 같은 글을 다시 열면, 그 답을 기다려 채운 하트와 오른 수가 되고 두 번 보내지 않는다 (JM-127)',
    (tester) async {
      final server = await showFeedForLike(tester);
      final answer = await likeAndGoBack(tester, server);
      await tester.tap(find.text('찍먹러203'));
      await tester.pumpAndSettle();

      // 기다리는 동안은 빈 하트이고 누를 수 없다
      expect(heart(Icons.favorite_border), findsOneWidget);
      await tester.tap(likeTap());
      await tester.pump();
      expect(likesSent(server), 1);

      answer.complete(jsonResponse({'likeCount': 6}));
      await tester.pumpAndSettle();
      expect(find.text('좋아요 6'), findsOneWidget);
      expect(heart(Icons.favorite), findsOneWidget);
      expect(likesSent(server), 1);
    },
  );

  testWidgets('기다리던 좋아요가 실패하면, 다시 연 화면에서 다시 누를 수 있다 (JM-127)', (tester) async {
    final server = await showFeedForLike(tester);
    final answer = await likeAndGoBack(tester, server);
    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();

    answer.completeError(http.ClientException('끊김'));
    await tester.pumpAndSettle();
    expect(heart(Icons.favorite_border), findsOneWidget);
    server.answerJson('POST /api/posts/203/like', {'likeCount': 5});
    await tester.tap(likeTap());
    await tester.pumpAndSettle();
    expect(likesSent(server), 2);
    expect(find.text('좋아요 5'), findsOneWidget);
    expect(heart(Icons.favorite), findsOneWidget);
  });

  testWidgets(
    '좋아요의 답보다 먼저 새로 고친 피드에 더 큰 수가 왔으면, 늦게 온 답으로 카드의 수를 줄이지 않는다 (JM-127)',
    (tester) async {
      final server = await showFeedForLike(tester);
      final answer = await likeAndGoBack(tester, server);

      // 그사이 다른 사람들의 좋아요까지 7
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([
          feedPostJson(203, likes: 7, comments: 1, views: 11),
          feedPostJson(204, likes: 4, comments: 1, views: 11),
        ]),
      );
      await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
      await tester.pumpAndSettle();
      expect(statsLabeled('좋아요 7, 댓글 1, 조회 11'), findsOneWidget);

      answer.complete(jsonResponse({'likeCount': 6}));
      await tester.pumpAndSettle();
      expect(statsLabeled('좋아요 7, 댓글 1, 조회 11'), findsOneWidget);
    },
  );

  testWidgets(
    '상세에서 댓글을 달거나 지우고 돌아오면 그 글 카드의 댓글 수만 바뀐다 (피드를 다시 받지 않는다, JM-129)',
    (tester) async {
      final server = await showFeedForLike(tester);
      server.answerJson(
        'GET /api/posts/203/comments',
        commentPageJson([commentJson(9)]),
      );
      await tester.tap(find.text('찍먹러203'));
      await tester.pumpAndSettle();

      // 1. 댓글을 달면 다시 받은 수(2)로
      server.answerJson(
        'POST /api/posts/203/comments',
        commentJson(12),
        status: 201,
      );
      server.answerJson(
        'GET /api/posts/203/comments',
        commentPageJson([commentJson(9), commentJson(12)]),
      );
      final fields = find.descendant(
        of: find.byType(CommentWriteForm),
        matching: find.byType(TextField),
      );
      await tester.enterText(fields.at(0), '찍먹러');
      await tester.enterText(fields.at(1), '1234');
      await tester.enterText(fields.at(2), '맛있겠다');
      await tester.tap(find.text('댓글 남기기'));
      await tester.pumpAndSettle();
      await tester.pageBack();
      await tester.pumpAndSettle();
      expect(statsLabeled('좋아요 4, 댓글 2, 조회 11'), findsOneWidget);
      expect(statsLabeled('좋아요 4, 댓글 1, 조회 11'), findsOneWidget);

      // 2. 다시 열어 9번을 지우면 줄어든 수(1)로. 좋아요와 달리 줄기도 한다
      await tester.tap(find.text('찍먹러203'));
      await tester.pumpAndSettle();
      server.answers['POST /api/posts/203/comments/9/delete'] = http.Response(
        '',
        204,
      );
      server.answerJson(
        'GET /api/posts/203/comments',
        commentPageJson([commentJson(12)]),
      );
      await tester.tap(find.text('삭제').first);
      await tester.pumpAndSettle();
      await tester.enterText(
        find.descendant(
          of: find.byType(CommentDeleteForm),
          matching: find.byType(TextField),
        ),
        '1234',
      );
      await tester.tap(
        find.descendant(
          of: find.byType(CommentDeleteForm),
          matching: find.text('삭제'),
        ),
      );
      await tester.pumpAndSettle();
      await tester.pageBack();
      await tester.pumpAndSettle();
      // 두 카드가 모두 댓글 1 (204는 처음부터 1)
      expect(statsLabeled('좋아요 4, 댓글 1, 조회 11'), findsNWidgets(2));
      expect(statsLabeled('좋아요 4, 댓글 2, 조회 11'), findsNothing);
      expect(
        server.received.where((key) => key == 'GET /api/posts?page=1'),
        hasLength(1),
      );
    },
  );

  testWidgets('댓글을 달고 목록을 다시 받기 전에 피드로 돌아와도, 나중에 온 수로 카드를 맞춘다 (JM-129)', (
    tester,
  ) async {
    final server = await showFeedForLike(tester);
    const commentsKey = 'GET /api/posts/203/comments';
    server.answerJson(commentsKey, commentPageJson([commentJson(9)]));
    await tester.tap(find.text('찍먹러203'));
    await tester.pumpAndSettle();

    // 달기는 끝났는데, 다시 받는 목록의 답을 붙잡아 둔다
    server.answerJson(
      'POST /api/posts/203/comments',
      commentJson(12),
      status: 201,
    );
    final reload = Completer<http.Response>();
    server.held[commentsKey] = reload.future;
    final fields = find.descendant(
      of: find.byType(CommentWriteForm),
      matching: find.byType(TextField),
    );
    await tester.enterText(fields.at(0), '찍먹러');
    await tester.enterText(fields.at(1), '1234');
    await tester.enterText(fields.at(2), '맛있겠다');
    await tester.tap(find.text('댓글 남기기'));
    await tester.pump();
    expect(server.received.last, commentsKey);

    // 답이 오기 전에 피드로 돌아온다: 아직 옛 수
    await tester.pageBack();
    await tester.pumpAndSettle();
    expect(statsLabeled('좋아요 4, 댓글 1, 조회 11'), findsNWidgets(2));

    // 나중에 온 목록의 수(2)로 그 글 카드만 바뀐다
    reload.complete(
      jsonResponse(commentPageJson([commentJson(9), commentJson(12)])),
    );
    await tester.pumpAndSettle();
    expect(statsLabeled('좋아요 4, 댓글 2, 조회 11'), findsOneWidget);
    expect(statsLabeled('좋아요 4, 댓글 1, 조회 11'), findsOneWidget);
  });
}

// 분석 중인 글의 상세 (JM-130): 분석 칸은 상태만 있고 합계와 음식 줄이 없다
Map<String, dynamic> analysingPostJson(int id) {
  final post = confirmedPostJson();
  post['id'] = id;
  (post['analysis'] as Map<String, dynamic>).addAll({
    'status': 'PENDING',
    'confirmMode': 'AUTO',
    'aiTotals': null,
    'confirmedTotals': null,
    'foods': <Object>[],
    'confidenceLabel': null,
    'comment': null,
  });
  return post;
}
