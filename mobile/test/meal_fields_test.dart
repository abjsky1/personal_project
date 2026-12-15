import 'dart:async';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/feed_page.dart';
import 'package:jjikmuk/home_page.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/login_session.dart';
import 'package:jjikmuk/meal_fields.dart';
import 'package:jjikmuk/models.dart' hide FeedPage;
import 'package:jjikmuk/my_posts_tab.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:jjikmuk/post_edit_forms.dart';
import 'package:jjikmuk/upload_page.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_picker.dart';
import 'fake_server.dart';

// 끼니와 먹은 날, 나만 보기 (JM-143): 고르는 규칙, 사진의 찍은 시각 읽기, 회원의 사진 올리기, 내 글의 "끼니와 날짜"와 "공개 바꾸기"
// 규칙과 문구는 웹(posts/new.jsp, posts/detail.jsp)과 서버(Meal.at, MealDay)와 같다
void main() {
  // 서버가 주는 로그인 값의 모양 (64글자의 16진수). 지어낸 값이다
  final token = 'c' * 64;

  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  // 한국어로 둔 앱 (main.dart와 같다: 날짜 고르기 창이 한국어)
  Widget koreanApp(GlobalKey<NavigatorState> navigator, Widget home) {
    return MaterialApp(
      navigatorKey: navigator,
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      supportedLocales: const [Locale('ko')],
      locale: const Locale('ko'),
      home: home,
    );
  }

  // 먹은 날 칸의 누르는 자리 (칸은 글자 폭만큼이고 왼쪽에 붙어 있어, 줄 가운데를 누르면 칸 밖이다)
  Finder dayBox() {
    return find.descendant(
      of: find.byType(MealDayBox),
      matching: find.byType(InkWell),
    );
  }

  ApiClient memberApi(FakeServer server) {
    return ApiClient(
      baseUrl: 'https://test',
      client: server.client(),
      session: LoginSession(
        user: LoginUser(token: token, nickname: '회원시험'),
      ),
    );
  }

  group('고르는 규칙', () {
    test('시각마다의 끼니는 서버의 Meal.at과 같고, 새벽 5시 전의 야식은 전날로 고른다', () {
      String at(int hour) {
        final picked = guessMealDay(2026, 12, 1, hour);
        return '${picked.meal} ${mealDayText(picked.day)}';
      }

      expect(at(0), 'LATE_NIGHT 2026-11-30');
      expect(at(4), 'LATE_NIGHT 2026-11-30');
      expect(at(5), 'BREAKFAST 2026-12-01');
      expect(at(10), 'BREAKFAST 2026-12-01');
      expect(at(11), 'LUNCH 2026-12-01');
      expect(at(14), 'LUNCH 2026-12-01');
      expect(at(15), 'SNACK 2026-12-01');
      expect(at(16), 'SNACK 2026-12-01');
      expect(at(17), 'DINNER 2026-12-01');
      expect(at(20), 'DINNER 2026-12-01');
      expect(at(21), 'LATE_NIGHT 2026-12-01');
      expect(at(23), 'LATE_NIGHT 2026-12-01');
      // 해가 바뀌는 새벽도 전날 (1월 1일 2시 → 12월 31일)
      expect(mealDayText(guessMealDay(2027, 1, 1, 2).day), '2026-12-31');
    });

    test('한국 날짜로 센다: 휴대폰의 시간대와 상관없이 UTC보다 9시간 빠른 시각', () {
      expect(
        koreaToday(DateTime.utc(2026, 12, 12, 14, 59)),
        DateTime(2026, 12, 12),
      );
      expect(
        koreaToday(DateTime.utc(2026, 12, 12, 15, 0)),
        DateTime(2026, 12, 13),
      );
      // 한국 0시 30분: 날은 13일이지만 먹은 날은 전날의 야식
      final midnight = mealDayNow(DateTime.utc(2026, 12, 12, 15, 30));
      expect(midnight.meal, 'LATE_NIGHT');
      expect(mealDayText(midnight.day), '2026-12-12');
      // 한국 12시: 그날의 점심
      final noon = mealDayNow(DateTime.utc(2026, 12, 13, 3, 0));
      expect(noon.meal, 'LUNCH');
      expect(mealDayText(noon.day), '2026-12-13');
      // 휴대폰의 시간대로 된 시각(DateTime.now()와 같은 모양)도 같다: UTC로 바꾼 뒤 9시간을 더한다 (JM-143 PR 전 검토)
      // 바꾸지 않고 더하면 한국 휴대폰에서는 9시간 늦게 고른다 (점심이 야식). CI는 서울과 로스앤젤레스 시간대로 돈다
      expect(
        koreaToday(DateTime.utc(2026, 12, 12, 15, 0).toLocal()),
        DateTime(2026, 12, 13),
      );
      final local = mealDayNow(DateTime.utc(2026, 12, 13, 3, 0).toLocal());
      expect(local.meal, 'LUNCH');
      expect(mealDayText(local.day), '2026-12-13');
    });

    test('고를 수 있는 날은 1년(365일) 전부터 오늘까지 (서버의 MealDay.isAllowed와 같다)', () {
      final today = DateTime(2026, 12, 13);
      expect(mealDayAllowed(DateTime(2026, 12, 13), today), isTrue);
      expect(mealDayAllowed(DateTime(2026, 12, 14), today), isFalse);
      expect(mealDayAllowed(DateTime(2025, 12, 13), today), isTrue);
      expect(mealDayAllowed(DateTime(2025, 12, 12), today), isFalse);
      expect(firstMealDay(today), DateTime(2025, 12, 13));
      // 2월 29일이 낀 1년: 365일 전은 달력의 1년 전 다음 날이다 (서버의 minusDays(365)와 같다, JM-143 PR 전 검토)
      final leapToday = DateTime(2028, 12, 13);
      expect(firstMealDay(leapToday), DateTime(2027, 12, 14));
      expect(mealDayAllowed(DateTime(2027, 12, 14), leapToday), isTrue);
      expect(mealDayAllowed(DateTime(2027, 12, 13), leapToday), isFalse);
    });

    test('찍은 시각으로 고르고, 모양이 틀리거나 고를 수 없는 날이면 고르지 않는다 (웹의 pickMeal과 같다)', () {
      final today = DateTime(2026, 12, 13);
      String? pick(String takenAt) {
        final picked = mealDayFromTakenAt(takenAt, today);
        return picked == null
            ? null
            : '${picked.meal} ${mealDayText(picked.day)}';
      }

      expect(pick('2026:12:09 12:31:05'), 'LUNCH 2026-12-09');
      expect(pick('2026:12:10 03:00:00'), 'LATE_NIGHT 2026-12-09');
      expect(pick('2026:12:13 23:59:59'), 'LATE_NIGHT 2026-12-13');
      // 오늘보다 뒤, 1년보다 전 (새벽이라 전날로 가서 1년을 넘는 날도)
      expect(pick('2026:12:14 12:00:00'), isNull);
      expect(pick('2025:12:12 12:00:00'), isNull);
      expect(pick('2025:12:13 04:59:00'), isNull);
      expect(pick('2025:12:13 05:00:00'), 'BREAKFAST 2025-12-13');
      // 모양이 틀림
      expect(pick('2026-12-09 12:31:05'), isNull);
      expect(pick('    :  :     :  :  '), isNull);
      expect(pick(''), isNull);
    });

    test('찍은 시각으로 골랐을 때의 안내는 웹과 같은 글이다 (월과 일은 앞의 0을 떼고, 시와 분은 그대로)', () {
      expect(
        takenAtHintText('2026:12:09 07:05:00'),
        '사진을 찍은 때(12월 9일 07:05)로 골라 뒀어요. 맞지 않으면 바꿔 주세요.',
      );
    });

    test('"끼니와 날짜"의 글자: 먹은 날이 있으면 괄호 안에 끼니와 날짜, 없으면(예전 글) 괄호가 없다', () {
      expect(
        mealToggleText(postOf(meal: 'LUNCH', eatenOn: '2026-12-09')),
        '끼니와 날짜 (점심, 12월 9일)',
      );
      expect(
        mealToggleText(postOf(meal: 'LATE_NIGHT', eatenOn: '2026-01-31')),
        '끼니와 날짜 (야식, 1월 31일)',
      );
      expect(mealToggleText(postOf()), '끼니와 날짜');
    });

    test('글 상세의 meal, eatenOn을 읽고, 회원으로 올릴 때만 끼니와 먹은 날과 공개를 보낸다', () {
      final post = postOf(meal: 'DINNER', eatenOn: '2026-12-09');
      expect(post.meal, 'DINNER');
      expect(post.eatenOn, '2026-12-09');
      expect(parseMealDay(post.eatenOn), DateTime(2026, 12, 9));
      expect(parseMealDay(null), isNull);
      expect(parseMealDay('12월 9일'), isNull);
      expect(mealDayBoxText(DateTime(2026, 1, 5)), '2026. 01. 05.');

      final member = PostUpload(
        photos: const [],
        memo: '',
        locationConsent: false,
        uploadKey: 'k',
        meal: 'DINNER',
        eatenOn: '2026-12-09',
        visibility: 'PRIVATE',
      ).fields();
      expect(member['meal'], 'DINNER');
      expect(member['eatenOn'], '2026-12-09');
      expect(member['visibility'], 'PRIVATE');
      final guest = PostUpload(
        photos: const [],
        nickname: '앱러',
        password: '1234',
        memo: '',
        locationConsent: false,
        uploadKey: 'k',
      ).fields();
      expect(guest.containsKey('meal'), isFalse);
      expect(guest.containsKey('eatenOn'), isFalse);
      expect(guest.containsKey('visibility'), isFalse);
    });
  });

  group('사진의 찍은 시각 (EXIF)', () {
    test(
      'EXIF 목록의 찍은 시각(0x9003)을 읽는다: 큰 자리부터(MM, 아이폰)와 작은 자리부터(II, 안드로이드) 모두',
      () {
        expect(
          photoTakenAt(exifJpeg('2026:12:09 12:31:05')),
          '2026:12:09 12:31:05',
        );
        expect(
          photoTakenAt(exifJpeg('2026:12:09 12:31:05', bigEndian: false)),
          '2026:12:09 12:31:05',
        );
      },
    );

    test('EXIF 목록이 없으면 파일을 저장한 시각(0x0132)을 쓴다', () {
      expect(
        photoTakenAt(exifJpeg('2026:11:30 19:00:00', original: false)),
        '2026:11:30 19:00:00',
      );
    });

    test('시각이 없거나 읽을 수 없으면 null: EXIF가 없는 JPEG, PNG, 빈 파일, 중간에 잘린 파일', () {
      expect(
        photoTakenAt(
          Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0, 0, 0, 0]),
        ),
        isNull,
      );
      expect(
        photoTakenAt(Uint8List.fromList([0x89, 0x50, 0x4E, 0x47, 0, 0, 0, 0])),
        isNull,
      );
      expect(photoTakenAt(Uint8List(0)), isNull);
      final whole = exifJpeg('2026:12:09 12:31:05');
      expect(photoTakenAt(Uint8List.sublistView(whole, 0, 40)), isNull);
    });

    test(
      '찍은 시각(0x9003)과 파일 저장 시각(0x0132)이 함께 있으면 찍은 시각을 쓴다 (고친 사진은 저장 시각이 고친 때다)',
      () {
        for (final bigEndian in [true, false]) {
          expect(
            photoTakenAt(
              tiffJpeg(
                saved: '2026:12:12 21:00:00',
                original: '2026:12:09 12:31:05',
                bigEndian: bigEndian,
              ),
            ),
            '2026:12:09 12:31:05',
          );
        }
      },
    );

    test(
      'EXIF 목록이 있어도 찍은 시각이 없으면 파일 저장 시각(0x0132)을 쓴다 (목록의 다른 시각 칸은 읽지 않는다)',
      () {
        expect(
          photoTakenAt(
            tiffJpeg(
              saved: '2026:11:30 19:00:00',
              digitized: '2026:11:29 08:00:00',
            ),
          ),
          '2026:11:30 19:00:00',
        );
        expect(
          photoTakenAt(tiffJpeg(digitized: '2026:11:29 08:00:00')),
          isNull,
        );
      },
    );

    test('JFIF 조각을 건너뛰다 그림 자료(FF DA)가 시작되면 그만 읽는다: 그 뒤에 EXIF 조각이 있어도 null', () {
      final whole = exifJpeg('2026:12:09 12:31:05');
      // 앞의 20바이트는 FF D8과 JFIF 조각이고, 그 뒤가 EXIF 조각이다. 그 사이에 그림 자료의 시작을 넣는다
      final afterScan = Uint8List.fromList([
        ...whole.sublist(0, 20),
        0xFF,
        0xDA,
        0x00,
        0x04,
        0x00,
        0x00,
        ...whole.sublist(20),
      ]);
      expect(photoTakenAt(afterScan), isNull);
    });
  });

  group('사진 올리기 (회원)', () {
    const uploadKey = 'POST /api/posts';

    Future<({FakeServer server, FakePicker picker})> showUpload(
      WidgetTester tester,
    ) async {
      final server = FakeServer();
      final picker = FakePicker();
      final api = memberApi(server);
      tester.view.physicalSize = const Size(800, 3000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final navigator = GlobalKey<NavigatorState>();
      await tester.pumpWidget(
        koreanApp(navigator, const Scaffold(body: Text('피드'))),
      );
      navigator.currentState!.push(
        MaterialPageRoute(
          builder: (context) => UploadPage(
            api: api,
            picker: picker,
            detailPage: (id, password) =>
                Scaffold(appBar: AppBar(), body: Text('글 $id')),
            onFeedChanged: () {},
          ),
        ),
      );
      await tester.pumpAndSettle();
      return (server: server, picker: picker);
    }

    String? shownMeal(WidgetTester tester) {
      return tester.widget<MealChoice>(find.byType(MealChoice)).value;
    }

    DateTime? shownDay(WidgetTester tester) {
      return tester.widget<MealDayBox>(find.byType(MealDayBox)).day;
    }

    Finder mealOption(String label) {
      return find.descendant(
        of: find.byType(MealChoice),
        matching: find.text(label),
      );
    }

    testWidgets('끼니와 먹은 날은 화면을 연 때로 골라 두고, 누가 볼까요는 모두에게 공개다 (웹과 같은 칸과 문구)', (
      tester,
    ) async {
      final before = mealDayNow();
      await showUpload(tester);
      final after = mealDayNow();
      for (final text in [
        '끼니',
        '아침',
        '점심',
        '저녁',
        '야식',
        '간식',
        '먹은 날',
        uploadMealHintText,
        '누가 볼까요',
        '모두에게 공개',
        '나만 보기',
        uploadPrivateHintText,
      ]) {
        expect(find.text(text), findsOneWidget, reason: text);
      }
      expect([before.meal, after.meal], contains(shownMeal(tester)));
      expect([before.day, after.day], contains(shownDay(tester)));
      // 날짜 칸은 웹의 날짜 칸처럼 "2026. 12. 13." 모양이다
      expect(find.text(mealDayBoxText(shownDay(tester)!)), findsOneWidget);
      expect(
        tester.widget<VisibilityChoice>(find.byType(VisibilityChoice)).private,
        isFalse,
      );
    });

    testWidgets('사진을 고르면 찍은 시각으로 다시 고르고, 찍은 시각이 없는 사진이면 연 때의 값과 안내로 되돌린다', (
      tester,
    ) async {
      final before = mealDayNow();
      final (:server, :picker) = await showUpload(tester);
      final after = mealDayNow();
      final day = daysAgo(3);
      final takenAt = exifTime(day, '07:05:00');

      picker.next = PickedPhoto.of(exifJpeg(takenAt));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      expect(shownMeal(tester), 'BREAKFAST');
      expect(shownDay(tester), day);
      expect(find.text(takenAtHintText(takenAt)), findsOneWidget);
      expect(find.text(uploadMealHintText), findsNothing);

      // 찍은 시각이 없는 사진: 앞 사진의 시각이 남지 않게 되돌린다
      picker.next = PickedPhoto.of(
        Uint8List.fromList([0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10]),
      );
      await tester.tap(find.text('사진 찍기'));
      await tester.pumpAndSettle();
      expect([before.meal, after.meal], contains(shownMeal(tester)));
      expect([before.day, after.day], contains(shownDay(tester)));
      expect(find.text(uploadMealHintText), findsOneWidget);

      // 1년보다 전에 찍은 사진도 고르지 않는다
      final old = daysAgo(400);
      picker.next = PickedPhoto.of(exifJpeg(exifTime(old, '12:00:00')));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      expect([before.day, after.day], contains(shownDay(tester)));
      expect(find.text(uploadMealHintText), findsOneWidget);
      expect(server.requests, isEmpty);
    });

    testWidgets('끼니를 직접 바꾸면 사진을 골라도 그대로 두고, 고른 끼니와 나만 보기를 보낸다', (tester) async {
      final before = mealDayNow();
      final (:server, :picker) = await showUpload(tester);
      final after = mealDayNow();
      // 화면을 연 때의 끼니와 다른 것을 누른다
      final label = shownMeal(tester) == 'LATE_NIGHT' ? '간식' : '야식';
      final code = label == '야식' ? 'LATE_NIGHT' : 'SNACK';
      await tester.tap(mealOption(label));
      await tester.pumpAndSettle();
      expect(shownMeal(tester), code);

      final day = daysAgo(2);
      picker.next = PickedPhoto.of(exifJpeg(exifTime(day, '12:31:05')));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      expect(shownMeal(tester), code);
      expect([before.day, after.day], contains(shownDay(tester)));
      expect(find.text(uploadMealHintText), findsOneWidget);

      await tester.tap(find.text('나만 보기'));
      await tester.pumpAndSettle();
      server.answerJson(uploadKey, {'id': 501}, status: 201);
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      expect(find.text('글 501'), findsOneWidget);
      final parts = multipartParts(server.requests.single);
      expect(parts['meal']!.text, code);
      expect([
        mealDayText(before.day),
        mealDayText(after.day),
      ], contains(parts['eatenOn']!.text));
      expect(parts['visibility']!.text, 'PRIVATE');
      expect(server.requests.single.headers['Authorization'], 'Bearer $token');
    });

    testWidgets('먹은 날을 누르면 한국어 날짜 창이 1년 전부터 오늘까지로 열리고, 고른 날을 보낸다', (
      tester,
    ) async {
      final (:server, :picker) = await showUpload(tester);
      final today = koreaToday();
      // 지난달 15일 12시에 찍은 사진으로 골라 둔다 (창이 지난달을 펼친다)
      final photoDay = DateTime(today.year, today.month - 1, 15);
      picker.next = PickedPhoto.of(exifJpeg(exifTime(photoDay, '12:00:00')));
      await tester.tap(find.text('앨범에서 고르기'));
      await tester.pumpAndSettle();
      expect(shownDay(tester), photoDay);

      await tester.tap(dayBox());
      await tester.pumpAndSettle();
      final dialog = tester.widget<DatePickerDialog>(
        find.byType(DatePickerDialog),
      );
      expect(dialog.firstDate, firstMealDay(today));
      expect(dialog.lastDate, today);
      expect(dialog.initialDate, photoDay);
      expect(find.text('먹은 날'), findsWidgets);
      expect(find.text('취소'), findsOneWidget);

      await tester.tap(find.text('10'));
      await tester.tap(find.text('확인'));
      await tester.pumpAndSettle();
      final chosen = DateTime(today.year, today.month - 1, 10);
      expect(shownDay(tester), chosen);
      // 날짜를 직접 바꿨으니 다른 사진을 골라도 그대로 둔다
      final other = daysAgo(1);
      picker.next = PickedPhoto.of(exifJpeg(exifTime(other, '19:00:00')));
      await tester.tap(find.text('사진 찍기'));
      await tester.pumpAndSettle();
      expect(shownDay(tester), chosen);
      expect(shownMeal(tester), 'LUNCH');

      server.answerJson(uploadKey, {'id': 502}, status: 201);
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      final parts = multipartParts(server.requests.single);
      expect(parts['eatenOn']!.text, mealDayText(chosen));
      expect(parts['meal']!.text, 'LUNCH');
      expect(parts['visibility']!.text, 'PUBLIC');
    });

    testWidgets('서버가 준 끼니, 먹은 날, 공개의 문구를 그 칸 아래에 보인다', (tester) async {
      final (:server, :picker) = await showUpload(tester);
      server.answers[uploadKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '요청 내용이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'meal', 'message': '끼니를 골라 주세요.'},
          {'field': 'eatenOn', 'message': '먹은 날은 오늘부터 1년 전까지 고를 수 있어요.'},
          {'field': 'visibility', 'message': '공개를 골라 주세요.'},
        ],
      );
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      for (final text in [
        '끼니를 골라 주세요.',
        '먹은 날은 오늘부터 1년 전까지 고를 수 있어요.',
        '공개를 골라 주세요.',
      ]) {
        expect(find.text(text), findsOneWidget, reason: text);
      }
      // 칸마다 그 칸 아래: 끼니 문구는 먹은 날보다 위, 먹은 날 문구는 그 안내 아래, 공개 문구는 공개 안내 아래
      double top(String text) => tester.getTopLeft(find.text(text)).dy;
      expect(top('끼니를 골라 주세요.'), lessThan(top('먹은 날')));
      expect(
        top('먹은 날은 오늘부터 1년 전까지 고를 수 있어요.'),
        greaterThan(top(uploadMealHintText)),
      );
      expect(top('공개를 골라 주세요.'), greaterThan(top(uploadPrivateHintText)));
      // 아래 칸보다는 위 (단추 아래에 그려도 위의 견줌은 맞아서, 아래쪽 경계도 본다. JM-143 PR 전 검토)
      expect(top('먹은 날은 오늘부터 1년 전까지 고를 수 있어요.'), lessThan(top('누가 볼까요')));
      expect(top('공개를 골라 주세요.'), lessThan(top('메모 (선택)')));
      // 단추 아래의 문구는 없다
      expect(find.text('글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
    });

    testWidgets('서버가 먹은 날 칸만 틀렸다고 하면(휴대폰의 시계가 빨라 서버의 오늘보다 뒤) 그 칸 아래에만 보인다', (
      tester,
    ) async {
      final (:server, :picker) = await showUpload(tester);
      server.answers[uploadKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '요청 내용이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'eatenOn', 'message': '먹은 날은 오늘부터 1년 전까지 고를 수 있어요.'},
        ],
      );
      await tester.tap(find.text('올리기'));
      await tester.pumpAndSettle();
      const message = '먹은 날은 오늘부터 1년 전까지 고를 수 있어요.';
      expect(find.text(message), findsOneWidget);
      double top(String text) => tester.getTopLeft(find.text(text)).dy;
      expect(top(message), greaterThan(top(uploadMealHintText)));
      expect(top(message), lessThan(top('누가 볼까요')));
      expect(find.text('글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
    });

    testWidgets(
      '앞서 보낸 것이 올라갔을 수도 있으면 끼니, 먹은 날, 공개를 막고 까닭을 알린다. 사진을 새로 고르면 다시 고른다',
      (tester) async {
        final (:server, :picker) = await showUpload(tester);
        picker.next = PickedPhoto.of(
          exifJpeg(exifTime(daysAgo(1), '12:00:00')),
        );
        await tester.tap(find.text('사진 찍기'));
        await tester.pumpAndSettle();
        expect(find.text(uploadChoicesKeptText), findsNothing);

        // 1. 서버 앞단의 504: 뒤의 서버가 저장한 뒤에 끊겼을 수 있다. 다시 누르면 같은 열쇠라 서버는 새로 보낸 값을 버린다
        server.answers[uploadKey] = http.Response('<html>504</html>', 504);
        await tester.tap(find.text('올리기'));
        await tester.pumpAndSettle();
        expect(
          find.text('답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.'),
          findsOneWidget,
        );
        expect(find.text(uploadChoicesKeptText), findsOneWidget);
        expect(
          tester.widget<MealChoice>(find.byType(MealChoice)).onChanged,
          isNull,
        );
        expect(
          tester.widget<MealDayBox>(find.byType(MealDayBox)).onTap,
          isNull,
        );
        expect(
          tester
              .widget<VisibilityChoice>(find.byType(VisibilityChoice))
              .onChanged,
          isNull,
        );
        // 나만 보기를 눌러도 바뀌지 않는다 (나만 보기로 올린 줄 알지만 앞서 보낸 공개 글이 열리는 일을 막는다)
        await tester.tap(find.text('나만 보기'));
        await tester.pumpAndSettle();
        expect(
          tester
              .widget<VisibilityChoice>(find.byType(VisibilityChoice))
              .private,
          isFalse,
        );

        // 2. 사진을 새로 고르면 열쇠가 새로 생겨(새 글) 다시 고를 수 있다
        picker.next = PickedPhoto.of(
          exifJpeg(exifTime(daysAgo(2), '19:00:00')),
        );
        await tester.tap(find.text('사진 찍기'));
        await tester.pumpAndSettle();
        expect(find.text(uploadChoicesKeptText), findsNothing);
        await tester.tap(find.text('나만 보기'));
        await tester.pumpAndSettle();
        expect(
          tester
              .widget<VisibilityChoice>(find.byType(VisibilityChoice))
              .private,
          isTrue,
        );
      },
    );

    testWidgets('메모를 쓰다 먹은 날 창을 열고 닫아도 메모 칸에 초점이 돌아오지 않는다 (자판이 다시 올라오지 않는다)', (
      tester,
    ) async {
      await showUpload(tester);
      final memo = find.descendant(
        of: find.byWidgetPredicate(
          (widget) => widget is CommentInputField && widget.label == '메모',
        ),
        matching: find.byType(EditableText),
      );
      await tester.tap(memo);
      await tester.pumpAndSettle();
      final focus = tester.widget<EditableText>(memo).focusNode;
      expect(focus.hasFocus, isTrue);
      await tester.tap(dayBox());
      await tester.pumpAndSettle();
      expect(find.byType(DatePickerDialog), findsOneWidget);
      await tester.tap(find.text('취소'));
      await tester.pumpAndSettle();
      expect(focus.hasFocus, isFalse);
    });

    testWidgets('먹은 날 칸은 화면 읽기에 누를 수 있는 단추로 알린다 (TalkBack으로 두 번 눌러도 열린다)', (
      tester,
    ) async {
      final semantics = tester.ensureSemantics();
      await showUpload(tester);
      expect(
        tester.getSemantics(
          find
              .descendant(
                of: find.byType(MealDayBox),
                matching: find.byType(Semantics),
              )
              .first,
        ),
        isSemantics(
          label: '먹은 날',
          isButton: true,
          hasTapAction: true,
          hasEnabledState: true,
          isEnabled: true,
        ),
      );
      semantics.dispose();
    });
  });

  group('내 글의 끼니와 날짜, 공개 바꾸기', () {
    const detailKey = 'GET /api/posts/203';
    const commentsKey = 'GET /api/posts/203/comments';
    const mealKey = 'POST /api/posts/203/meal';
    const visibilityKey = 'POST /api/posts/203/visibility';

    // 피드 위에 로그인한 앱의 글 203 상세를 연다 (member_login_test.dart의 showMine과 같다)
    // comments: 댓글 첫 쪽의 답 (주지 않으면 댓글 없음. 나만 보기 글은 서버가 404로 답한다)
    Future<({FakeServer server, ApiClient api, List<String> events})> showMine(
      WidgetTester tester,
      Map<String, dynamic> post, {
      http.Response? comments,
    }) async {
      final server = FakeServer();
      server.answerJson(detailKey, post);
      server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
      server.answers[commentsKey] =
          comments ?? jsonResponse(commentPageJson([]));
      final api = memberApi(server);
      tester.view.physicalSize = const Size(800, 4000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final events = <String>[];
      final navigator = GlobalKey<NavigatorState>();
      await tester.pumpWidget(
        koreanApp(navigator, const Scaffold(body: Text('피드'))),
      );
      navigator.currentState!.push(
        MaterialPageRoute(
          builder: (context) => PostDetailPage(
            api: api,
            postId: 203,
            onLoaded: (post) => events.add(
              '받음 ${post.mealLabel} ${post.privatePost ? '나만' : '공개'}',
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      return (server: server, api: api, events: events);
    }

    Finder inMeal(Finder finder) {
      return find.descendant(of: find.byType(MealEditForm), matching: finder);
    }

    Finder inVisibility(Finder finder) {
      return find.descendant(of: find.byType(VisibilityForm), matching: finder);
    }

    testWidgets(
      '내 글에만 "끼니와 날짜 (점심, 12월 9일)"와 "공개 바꾸기"가 있다. 남의 글과 비회원의 글에는 없다',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester, mineJson());
        expect(find.text('메모 수정'), findsOneWidget);
        expect(find.text('글 삭제'), findsOneWidget);
        expect(find.text('끼니와 날짜 (점심, 12월 9일)'), findsOneWidget);
        expect(find.text('공개 바꾸기'), findsOneWidget);
        expect(find.byType(MealEditForm), findsNothing);

        // 남의 회원 글: 고치는 칸이 하나도 없다
        server.answerJson(detailKey, mineJson(mine: false));
        await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
        await tester.pumpAndSettle();
        expect(find.text('끼니와 날짜 (점심, 12월 9일)'), findsNothing);
        expect(find.text('공개 바꾸기'), findsNothing);

        // 비회원의 글 (비밀번호로 고치는 글): 메모 수정과 글 삭제만
        server.answerJson(detailKey, unconfirmedPostJson());
        await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
        await tester.pumpAndSettle();
        expect(find.text('메모 수정'), findsOneWidget);
        expect(find.textContaining('끼니와 날짜'), findsNothing);
        expect(find.text('공개 바꾸기'), findsNothing);
      },
    );

    testWidgets('끼니와 날짜를 펼치면 지금 값이 골라져 있고, 바꿔 저장하면 로그인 값을 싣고 보내고 글과 카드를 바꾼다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      await tester.tap(find.text('끼니와 날짜 (점심, 12월 9일)'));
      await tester.pumpAndSettle();
      expect(tester.widget<MealChoice>(find.byType(MealChoice)).value, 'LUNCH');
      expect(
        tester.widget<MealDayBox>(find.byType(MealDayBox)).day,
        DateTime(2026, 12, 9),
      );
      expect(inMeal(find.text('2026. 12. 09.')), findsOneWidget);
      expect(inMeal(find.text(mealHintText)), findsOneWidget);

      await tester.tap(inMeal(find.text('저녁')));
      await tester.pumpAndSettle();
      // 서버가 준 글은 먹은 날이 하루 앞이다 (보낸 값이 아니라 서버가 준 글로 그리는지 본다, JM-143 PR 전 검토)
      server.answerJson(
        mealKey,
        mineJson(meal: 'DINNER', mealLabel: '저녁', eatenOn: '2026-12-08'),
      );
      await tester.tap(inMeal(find.text('저장')));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, mealKey), {
        'meal': 'DINNER',
        'eatenOn': '2026-12-09',
      });
      final sent = server.requests[server.received.lastIndexOf(mealKey)];
      expect(sent.headers['Authorization'], 'Bearer $token');
      // 칸을 접고, 글자와 닉네임 줄의 끼니가 바뀐다. 피드와 내 글의 카드도 맞춘다 (onLoaded)
      expect(find.byType(MealEditForm), findsNothing);
      expect(find.text('끼니와 날짜 (저녁, 12월 8일)'), findsOneWidget);
      expect(find.text('저녁'), findsOneWidget);
      expect(events.last, '받음 저녁 공개');

      // 다시 펼치면 서버가 준 글의 값을 채운다 (펼쳐 두었던 칸의 값이 아니다)
      await tester.tap(find.text('끼니와 날짜 (저녁, 12월 8일)'));
      await tester.pumpAndSettle();
      expect(
        tester.widget<MealChoice>(find.byType(MealChoice)).value,
        'DINNER',
      );
      expect(
        tester.widget<MealDayBox>(find.byType(MealDayBox)).day,
        DateTime(2026, 12, 8),
      );
    });

    testWidgets('끼니를 채우기 전의 예전 글은 아무것도 골라져 있지 않고, 그대로 저장하면 서버의 문구를 칸 아래에 보인다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(
        tester,
        mineJson(meal: null, mealLabel: null, eatenOn: null),
      );
      await tester.tap(find.text('끼니와 날짜'));
      await tester.pumpAndSettle();
      expect(tester.widget<MealChoice>(find.byType(MealChoice)).value, isNull);
      expect(tester.widget<MealDayBox>(find.byType(MealDayBox)).day, isNull);

      server.answers[mealKey] = errorResponse(
        400,
        'INVALID_REQUEST',
        '요청 내용이 올바르지 않습니다.',
        fieldErrors: [
          {'field': 'meal', 'message': '끼니를 골라 주세요.'},
          {'field': 'eatenOn', 'message': '먹은 날을 골라 주세요.'},
        ],
      );
      await tester.tap(inMeal(find.text('저장')));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, mealKey), {'meal': null, 'eatenOn': null});
      expect(inMeal(find.text('끼니를 골라 주세요.')), findsOneWidget);
      expect(inMeal(find.text('먹은 날을 골라 주세요.')), findsOneWidget);
      // 칸은 펼친 채로 둔다
      expect(find.byType(MealEditForm), findsOneWidget);
    });

    testWidgets('1년이 지난 글은 날짜 창이 그 글의 날짜부터 열린다 (날짜는 두고 끼니만 고칠 수 있게, 웹과 같다)', (
      tester,
    ) async {
      final today = koreaToday();
      final old = daysAgo(400);
      await showMine(tester, mineJson(eatenOn: mealDayText(old)));
      await tester.tap(find.textContaining('끼니와 날짜'));
      await tester.pumpAndSettle();
      await tester.tap(dayBox());
      await tester.pumpAndSettle();
      final dialog = tester.widget<DatePickerDialog>(
        find.byType(DatePickerDialog),
      );
      expect(dialog.firstDate, old);
      expect(dialog.lastDate, today);
      // 창의 "오늘" 동그라미도 한국 날짜다 (휴대폰 시간대의 오늘이 아니다, JM-143 PR 전 검토)
      expect(dialog.currentDate, today);
      await tester.tap(find.text('취소'));
      await tester.pumpAndSettle();
      expect(tester.widget<MealDayBox>(find.byType(MealDayBox)).day, old);
    });

    testWidgets('끼니와 날짜를 고치다 로그인이 끝났으면(401) 알리고, 글을 다시 받아 고치는 칸이 없어진다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      server.answers[mealKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      server.answerJson(detailKey, mineJson(mine: false));
      await tester.tap(find.text('끼니와 날짜 (점심, 12월 9일)'));
      await tester.pumpAndSettle();
      await tester.tap(inMeal(find.text('저장')));
      await tester.pumpAndSettle();
      expect(find.text('로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.'), findsOneWidget);
      expect(api.session.loggedIn, isFalse);
      expect(find.byType(MealEditForm), findsNothing);
      expect(find.textContaining('끼니와 날짜'), findsNothing);
    });

    testWidgets('공개 글은 나만 보기로, 나만 보기 글은 공개로 바꾼다. 공개가 되면 댓글을 새로 받는다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      // 공개 글: 좋아요와 댓글이 있다
      expect(find.text('조회 5'), findsOneWidget);
      expect(find.text('댓글 0개'), findsOneWidget);

      await tester.tap(find.text('공개 바꾸기'));
      await tester.pumpAndSettle();
      expect(inVisibility(find.text('나만 보기로 바꾸기')), findsOneWidget);
      expect(inVisibility(find.text(toPrivateHintText)), findsOneWidget);
      server.answerJson(visibilityKey, mineJson(privatePost: true));
      await tester.tap(inVisibility(find.text('나만 보기로 바꾸기')));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, visibilityKey), {'visibility': 'PRIVATE'});
      final sent = server.requests[server.received.lastIndexOf(visibilityKey)];
      expect(sent.headers['Authorization'], 'Bearer $token');
      // 나만 보기: 조회수 대신 "나만 보기", 좋아요와 댓글이 없다. 칸은 접힌다
      expect(find.byType(VisibilityForm), findsNothing);
      expect(find.text('나만 보기'), findsOneWidget);
      expect(find.text('조회 5'), findsNothing);
      expect(find.text('댓글 0개'), findsNothing);
      expect(events.last, '받음 점심 나만');

      final commentLoads = server.received
          .where((key) => key == commentsKey)
          .length;
      await tester.tap(find.text('공개 바꾸기'));
      await tester.pumpAndSettle();
      expect(inVisibility(find.text('모두에게 공개하기')), findsOneWidget);
      expect(inVisibility(find.text(toPublicHintText)), findsOneWidget);
      server.answerJson(visibilityKey, mineJson());
      await tester.tap(inVisibility(find.text('모두에게 공개하기')));
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, visibilityKey), {'visibility': 'PUBLIC'});
      expect(
        server.received.where((key) => key == commentsKey).length,
        commentLoads + 1,
      );
      expect(find.text('조회 5'), findsOneWidget);
      expect(find.text('댓글 0개'), findsOneWidget);
      expect(events.last, '받음 점심 공개');
    });

    testWidgets('공개를 바꾸지 못했으면 칸 아래에 알리고, 지운 글이면 안내 화면으로 바꾼다', (tester) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      await tester.tap(find.text('공개 바꾸기'));
      await tester.pumpAndSettle();
      server.cutAfterBytes = 0;
      await tester.tap(inVisibility(find.text('나만 보기로 바꾸기')));
      await tester.pumpAndSettle();
      expect(
        inVisibility(find.text('답을 받지 못했어요. 잠시 뒤에 다시 눌러 주세요.')),
        findsOneWidget,
      );

      server.answers[visibilityKey] = errorResponse(
        404,
        'POST_NOT_FOUND',
        '없는 글이거나 지운 글이에요.',
      );
      await tester.tap(inVisibility(find.text('나만 보기로 바꾸기')));
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
      expect(find.byType(VisibilityForm), findsNothing);
    });

    testWidgets(
      '1년이 지난 글에서 다른 날을 골랐다가 날짜 창을 다시 열어도 저장된 날짜부터 고를 수 있다 (웹의 min과 같다)',
      (tester) async {
        final today = koreaToday();
        // 1년보다 더 전인 달의 1일 (그 달의 2일을 골라 보려고)
        final old = DateTime(today.year - 1, today.month - 2, 1);
        final second = DateTime(old.year, old.month, 2);
        await showMine(tester, mineJson(eatenOn: mealDayText(old)));
        await tester.tap(find.textContaining('끼니와 날짜'));
        await tester.pumpAndSettle();
        await tester.tap(dayBox());
        await tester.pumpAndSettle();
        await tester.tap(find.text('2'));
        await tester.pumpAndSettle();
        await tester.tap(find.text('확인'));
        await tester.pumpAndSettle();
        expect(tester.widget<MealDayBox>(find.byType(MealDayBox)).day, second);

        await tester.tap(dayBox());
        await tester.pumpAndSettle();
        final dialog = tester.widget<DatePickerDialog>(
          find.byType(DatePickerDialog),
        );
        expect(dialog.firstDate, old);
        expect(dialog.initialDate, second);
        await tester.tap(find.text('취소'));
        await tester.pumpAndSettle();
      },
    );

    testWidgets('끼니와 날짜를 고치다 답을 받지 못했으면 칸 아래에 알리고, 그사이 지운 글이면 안내 화면으로 바꾼다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      await tester.tap(find.text('끼니와 날짜 (점심, 12월 9일)'));
      await tester.pumpAndSettle();
      server.cutAfterBytes = 0;
      await tester.tap(inMeal(find.text('저장')));
      await tester.pumpAndSettle();
      expect(
        inMeal(find.text('답을 받지 못했어요. 잠시 뒤에 다시 저장해 주세요.')),
        findsOneWidget,
      );

      server.answers[mealKey] = errorResponse(
        404,
        'POST_NOT_FOUND',
        '없는 글이거나 지운 글이에요.',
      );
      await tester.tap(inMeal(find.text('저장')));
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
      expect(find.byType(MealEditForm), findsNothing);
    });

    testWidgets('공개를 바꾸다 로그인이 끝났으면(401) 알리고, 글을 다시 받아 고치는 칸이 없어진다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      server.answers[visibilityKey] = errorResponse(
        401,
        'LOGIN_EXPIRED',
        '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.',
      );
      server.answerJson(detailKey, mineJson(mine: false));
      await tester.tap(find.text('공개 바꾸기'));
      await tester.pumpAndSettle();
      await tester.tap(inVisibility(find.text('나만 보기로 바꾸기')));
      await tester.pumpAndSettle();
      expect(find.text('로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.'), findsOneWidget);
      expect(api.session.loggedIn, isFalse);
      expect(find.byType(VisibilityForm), findsNothing);
      expect(find.text('공개 바꾸기'), findsNothing);
    });

    testWidgets('나만 보기 글을 공개로 바꾸면 댓글을 받는 동안 받기 실패가 아니라 도는 표시를 보인다', (
      tester,
    ) async {
      // 나만 보기 글의 댓글은 서버가 404로 답한다 (글쓴이에게도. 처음 열 때 받기 실패가 된다)
      final (:server, :api, :events) = await showMine(
        tester,
        mineJson(privatePost: true),
        comments: errorResponse(404, 'POST_NOT_FOUND', '없는 글이거나 지운 글이에요.'),
      );
      expect(find.text('나만 보기'), findsOneWidget);
      final comments = Completer<http.Response>();
      server.held[commentsKey] = comments.future;
      server.answerJson(visibilityKey, mineJson());
      await tester.tap(find.text('공개 바꾸기'));
      await tester.pumpAndSettle();
      await tester.tap(inVisibility(find.text('모두에게 공개하기')));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 100));
      expect(find.text('조회 5'), findsOneWidget);
      expect(find.text('댓글을 불러오지 못했어요.'), findsNothing);
      expect(find.byType(CircularProgressIndicator), findsOneWidget);

      comments.complete(jsonResponse(commentPageJson([])));
      await tester.pumpAndSettle();
      expect(find.text('댓글 0개'), findsOneWidget);
    });

    testWidgets(
      '고친 답을 받은 뒤에 늦게 온 고치기 전의 글은 버린다 (공개, 끼니, 메모): 고친 것이 되돌아가지 않는다',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester, mineJson());
        const memoKey = 'POST /api/posts/203/memo';

        // 당겨서 새로 고친다. 그 답(고치기 전의 글)을 붙잡아 두었다가 고친 답 뒤에 돌려준다
        Future<Completer<http.Response>> pullAndHold() async {
          final stale = Completer<http.Response>();
          server.held[detailKey] = stale.future;
          await tester.fling(
            find.byType(ListView),
            const Offset(0, 1500),
            1000,
          );
          await tester.pump();
          await tester.pump(const Duration(seconds: 1));
          return stale;
        }

        Future<void> tapAndWait(Finder finder) async {
          await tester.tap(finder);
          await tester.pump();
          await tester.pump(const Duration(milliseconds: 500));
        }

        // 1. 공개: 나만 보기로 바꾼 뒤에 공개였던 글이 오면 버린다 (피드에 숨긴 카드를 다시 보이지 않는다)
        var stale = await pullAndHold();
        server.answerJson(visibilityKey, mineJson(privatePost: true));
        await tapAndWait(find.text('공개 바꾸기'));
        await tapAndWait(inVisibility(find.text('나만 보기로 바꾸기')));
        expect(find.text('나만 보기'), findsOneWidget);
        stale.complete(jsonResponse(mineJson()));
        await tester.pumpAndSettle();
        expect(find.text('나만 보기'), findsOneWidget);
        expect(find.text('조회 5'), findsNothing);
        expect(events.last, '받음 점심 나만');

        // 2. 끼니: 저녁으로 고친 뒤에 점심이던 글이 오면 버린다
        stale = await pullAndHold();
        final dinner = mineJson(
          privatePost: true,
          meal: 'DINNER',
          mealLabel: '저녁',
        );
        server.answerJson(mealKey, dinner);
        await tapAndWait(find.text('끼니와 날짜 (점심, 12월 9일)'));
        await tapAndWait(inMeal(find.text('저녁')));
        await tapAndWait(inMeal(find.text('저장')));
        stale.complete(jsonResponse(mineJson(privatePost: true)));
        await tester.pumpAndSettle();
        expect(find.text('끼니와 날짜 (저녁, 12월 9일)'), findsOneWidget);
        expect(events.last, '받음 저녁 나만');

        // 3. 메모: 고친 뒤에 예전 메모의 글이 오면 버린다
        stale = await pullAndHold();
        server.answerJson(
          memoKey,
          Map<String, dynamic>.of(dinner)..['memo'] = '고친 메모',
        );
        await tapAndWait(find.text('메모 수정'));
        await tester.enterText(
          find.descendant(
            of: find.byType(MemoEditForm),
            matching: find.byType(TextField),
          ),
          '고친 메모',
        );
        await tapAndWait(
          find.descendant(
            of: find.byType(MemoEditForm),
            matching: find.text('저장'),
          ),
        );
        stale.complete(jsonResponse(dinner));
        await tester.pumpAndSettle();
        expect(find.text('고친 메모'), findsOneWidget);
        expect(find.text('점심 찌개'), findsNothing);
      },
    );

    testWidgets('고치는 사이에 로그인이 끝났으면 고친 답을 그린 뒤 글을 다시 받아 고치는 칸을 없앤다', (
      tester,
    ) async {
      final (:server, :api, :events) = await showMine(tester, mineJson());
      await tester.tap(find.text('끼니와 날짜 (점심, 12월 9일)'));
      await tester.pumpAndSettle();
      await tester.tap(inMeal(find.text('저녁')));
      await tester.pumpAndSettle();
      final saved = Completer<http.Response>();
      server.held[mealKey] = saved.future;
      await tester.tap(inMeal(find.text('저장')));
      await tester.pump();

      // 보내는 사이에 로그인이 끝났다 (앱으로 돌아와 알았다): 화면이 로그인에 맞춰 글을 다시 받는다. 그 답도 붙잡아 둔다
      final reload = Completer<http.Response>();
      server.held[detailKey] = reload.future;
      final guest = mineJson(mine: false, meal: 'DINNER', mealLabel: '저녁');
      server.answerJson(detailKey, guest);
      unawaited(api.session.clear());
      await tester.pump();

      // 고친 답이 온다 (보낼 때의 로그인으로 읽은 내 글). 붙잡힌 답은 버리고 지금 로그인으로 다시 받는다
      saved.complete(jsonResponse(mineJson(meal: 'DINNER', mealLabel: '저녁')));
      await tester.pumpAndSettle();
      reload.complete(jsonResponse(guest));
      await tester.pumpAndSettle();
      expect(find.textContaining('끼니와 날짜'), findsNothing);
      expect(find.text('공개 바꾸기'), findsNothing);
      expect(find.text('메모 수정'), findsNothing);
    });

    testWidgets(
      '글자를 키운 좁은 휴대폰에서도 끼니와 날짜 칸이 넘치지 않는다: [저장하는 중…]은 자리가 모자라면 다음 줄로',
      (tester) async {
        final (:server, :api, :events) = await showMine(tester, mineJson());
        // 폭 360의 안드로이드 휴대폰에서 글자를 키웠다. 시험의 글꼴은 글자마다 폭이 글자 크기만큼이라 진짜 글꼴보다 넓어서
        // 1.3배로 본다 (진짜 글꼴로는 1.5배쯤에서 한 줄에 다 들어가지 않는다)
        tester.view.physicalSize = const Size(360, 4000);
        tester.platformDispatcher.textScaleFactorTestValue = 1.3;
        addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
        await tester.pumpAndSettle();
        await tester.tap(find.textContaining('끼니와 날짜'));
        await tester.pumpAndSettle();
        final answer = Completer<http.Response>();
        server.held[mealKey] = answer.future;
        await tester.tap(inMeal(find.text('저장')));
        await tester.pump();
        expect(inMeal(find.text('저장하는 중…')), findsOneWidget);
        expect(tester.takeException(), isNull);
        // 날짜 칸 아래 줄에 있다
        expect(
          tester.getTopLeft(inMeal(find.text('저장하는 중…'))).dy,
          greaterThan(tester.getBottomLeft(dayBox()).dy),
        );
        answer.complete(jsonResponse(mineJson()));
        await tester.pumpAndSettle();
      },
    );
  });

  testWidgets('글 상세에서 나만 보기로 바꾸면 피드 카드가 숨고, 다시 공개하면 그 자리에 보인다', (tester) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([feedPostJson(9), feedPostJson(8), feedPostJson(7)]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    final mine = mineJson();
    mine['id'] = 8;
    server.answerJson('GET /api/posts/8', mine);
    server.answers['POST /api/posts/8/app-view'] = http.Response('', 204);
    server.answerJson('GET /api/posts/8/comments', commentPageJson([]));
    final api = memberApi(server);
    await tester.pumpWidget(
      MaterialApp(
        home: FeedPage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pumpAndSettle();

    await tester.tap(find.text('찍먹러8'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('공개 바꾸기'));
    await tester.pumpAndSettle();
    final hidden = Map<String, dynamic>.of(mine)..['privatePost'] = true;
    server.answerJson('POST /api/posts/8/visibility', hidden);
    await tester.tap(find.text('나만 보기로 바꾸기'));
    await tester.pumpAndSettle();
    // 아래의 피드에서 그 카드가 숨었다 (다른 카드는 그대로)
    expect(find.text('찍먹러8', skipOffstage: false), findsNothing);
    expect(find.text('찍먹러9', skipOffstage: false), findsOneWidget);
    expect(find.text('찍먹러7', skipOffstage: false), findsOneWidget);

    await tester.tap(find.text('공개 바꾸기'));
    await tester.pumpAndSettle();
    server.answerJson('POST /api/posts/8/visibility', mine);
    await tester.tap(find.text('모두에게 공개하기'));
    await tester.pumpAndSettle();
    await tester.pageBack();
    await tester.pumpAndSettle();
    // 다시 공개: 원래 자리(9와 7 사이)에 보이고, 상세의 끼니를 단다
    double left(String text) => tester.getTopLeft(find.text(text)).dx;
    expect(find.text('찍먹러8'), findsOneWidget);
    expect(left('찍먹러9'), lessThan(left('찍먹러8')));
    expect(left('찍먹러8'), lessThan(left('찍먹러7')));
    expect(
      tester
          .widget<FeedCard>(
            find.ancestor(
              of: find.text('찍먹러8'),
              matching: find.byType(FeedCard),
            ),
          )
          .post
          .mealLabel,
      '점심',
    );
  });

  testWidgets('마이페이지 내 글에서 연 글 화면이 공개와 끼니를 바꿔도 피드 카드가 숨고, 다시 공개하면 그 자리에 보인다', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(800, 4000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final server = FakeServer();
    server.answerJson(
      'GET /api/posts?page=1',
      feedPageJson([
        feedPostJson(9),
        feedPostJson(8, meal: '점심'),
        feedPostJson(7),
      ]),
    );
    server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
    server.answerJson(
      'GET /api/me/posts?page=1',
      feedPageJson([feedPostJson(8, meal: '점심')]),
    );
    server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
    final mine = mineJson();
    mine['id'] = 8;
    final hidden = Map<String, dynamic>.of(mine)..['privatePost'] = true;
    final dinner = Map<String, dynamic>.of(mine)
      ..['meal'] = 'DINNER'
      ..['mealLabel'] = '저녁';
    server.answerJson('GET /api/posts/8', mine);
    server.answers['POST /api/posts/8/app-view'] = http.Response('', 204);
    server.answerJson('GET /api/posts/8/comments', commentPageJson([]));
    final api = memberApi(server);
    await tester.pumpWidget(
      MaterialApp(
        home: HomePage(api: api, picker: FakePicker()),
      ),
    );
    await tester.pumpAndSettle();

    // 아래 탭 막대에서 그 이름의 탭을 누른다 (home_page_test.dart와 같다). 숨은 탭의 카드는 찾지 않는다
    Future<void> tapTab(String label) async {
      await tester.tap(
        find.descendant(
          of: find.byType(NavigationBar),
          matching: find.text(label),
        ),
      );
      await tester.pumpAndSettle();
    }

    // 마이페이지 내 글에서 글 8을 연다 (피드가 연 글 화면이 아니라서, 그 화면의 답(onLoaded)은 내 글만 받는다)
    Future<void> openFromMyPosts() async {
      await tapTab('마이페이지');
      await tester.tap(find.text('찍먹러8'));
      await tester.pumpAndSettle();
    }

    double left(String text) => tester.getTopLeft(find.text(text)).dx;

    // 1. 내 글에서 나만 보기로 바꾸고 피드로 오면 그 카드가 숨어 있다
    await openFromMyPosts();
    await tester.tap(find.text('공개 바꾸기'));
    await tester.pumpAndSettle();
    server.answerJson('POST /api/posts/8/visibility', hidden);
    await tester.tap(find.text('나만 보기로 바꾸기'));
    await tester.pumpAndSettle();
    await tester.pageBack();
    await tester.pumpAndSettle();
    await tapTab('피드');
    expect(find.text('찍먹러8'), findsNothing);
    expect(find.text('찍먹러9'), findsOneWidget);
    expect(find.text('찍먹러7'), findsOneWidget);

    // 2. 내 글에서 다시 공개하고 끼니를 저녁으로 바꾸면, 피드의 원래 자리(9와 7 사이)에 저녁으로 보인다
    server.answerJson(
      'GET /api/me/posts?page=1',
      feedPageJson([feedPostJson(8, meal: '점심', privatePost: true)]),
    );
    server.answerJson('GET /api/posts/8', hidden);
    await openFromMyPosts();
    await tester.tap(find.text('공개 바꾸기'));
    await tester.pumpAndSettle();
    server.answerJson('POST /api/posts/8/visibility', mine);
    await tester.tap(find.text('모두에게 공개하기'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('끼니와 날짜 (점심, 12월 9일)'));
    await tester.pumpAndSettle();
    await tester.tap(
      find.descendant(of: find.byType(MealEditForm), matching: find.text('저녁')),
    );
    await tester.pumpAndSettle();
    server.answerJson('POST /api/posts/8/meal', dinner);
    await tester.tap(
      find.descendant(of: find.byType(MealEditForm), matching: find.text('저장')),
    );
    await tester.pumpAndSettle();
    await tester.pageBack();
    await tester.pumpAndSettle();
    await tapTab('피드');
    expect(find.text('찍먹러8'), findsOneWidget);
    expect(left('찍먹러9'), lessThan(left('찍먹러8')));
    expect(left('찍먹러8'), lessThan(left('찍먹러7')));
    expect(
      tester
          .widget<FeedCard>(
            find.ancestor(
              of: find.text('찍먹러8'),
              matching: find.byType(FeedCard),
            ),
          )
          .post
          .mealLabel,
      '저녁',
    );
  });

  testWidgets(
    '피드에서 연 글 화면이 공개와 끼니를 바꾸면 마이페이지 내 글의 카드도 맞춘다 (내 글은 changedPost로 듣는다)',
    (tester) async {
      tester.view.physicalSize = const Size(800, 4000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final server = FakeServer();
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([
          feedPostJson(9),
          feedPostJson(8, meal: '점심'),
          feedPostJson(7),
        ]),
      );
      server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
      server.answerJson(
        'GET /api/me/posts?page=1',
        feedPageJson([feedPostJson(8, meal: '점심')]),
      );
      server.answerJson('GET /api/me/posts?page=2', feedPageJson([], page: 2));
      final mine = mineJson();
      mine['id'] = 8;
      final hidden = Map<String, dynamic>.of(mine)..['privatePost'] = true;
      final dinner = Map<String, dynamic>.of(hidden)
        ..['meal'] = 'DINNER'
        ..['mealLabel'] = '저녁';
      server.answerJson('GET /api/posts/8', mine);
      server.answers['POST /api/posts/8/app-view'] = http.Response('', 204);
      server.answerJson('GET /api/posts/8/comments', commentPageJson([]));
      final api = memberApi(server);
      await tester.pumpWidget(
        MaterialApp(
          home: HomePage(api: api, picker: FakePicker()),
        ),
      );
      await tester.pumpAndSettle();

      Future<void> tapTab(String label) async {
        await tester.tap(
          find.descendant(
            of: find.byType(NavigationBar),
            matching: find.text(label),
          ),
        );
        await tester.pumpAndSettle();
      }

      // 내 글의 글 8 카드 (피드 탭에 있는 동안은 숨은 탭이라 skipOffstage를 끈다)
      FeedPost myCard() {
        return tester
            .widget<FeedCard>(
              find.descendant(
                of: find.byType(MyPostsTab, skipOffstage: false),
                matching: find.byType(FeedCard, skipOffstage: false),
                skipOffstage: false,
              ),
            )
            .post;
      }

      // 1. 마이페이지에 한 번 가서 내 글을 받아 두고 피드로 돌아온다
      await tapTab('마이페이지');
      await tapTab('피드');
      expect(myCard().privatePost, isFalse);

      // 2. 피드에서 글 8을 열어 나만 보기로 바꾸고 끼니를 저녁으로 고친다 (그 화면의 답(onLoaded)은 피드만 받는다)
      await tester.tap(find.text('찍먹러8'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('공개 바꾸기'));
      await tester.pumpAndSettle();
      server.answerJson('POST /api/posts/8/visibility', hidden);
      await tester.tap(find.text('나만 보기로 바꾸기'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('끼니와 날짜 (점심, 12월 9일)'));
      await tester.pumpAndSettle();
      await tester.tap(
        find.descendant(
          of: find.byType(MealEditForm),
          matching: find.text('저녁'),
        ),
      );
      await tester.pumpAndSettle();
      server.answerJson('POST /api/posts/8/meal', dinner);
      await tester.tap(
        find.descendant(
          of: find.byType(MealEditForm),
          matching: find.text('저장'),
        ),
      );
      await tester.pumpAndSettle();
      await tester.pageBack();
      await tester.pumpAndSettle();

      // 3. 숨은 탭인 내 글의 카드도 나만 보기와 저녁이 되었다 (탭을 다시 열기 전에. 열면 1쪽을 새로 받는다)
      expect(myCard().privatePost, isTrue);
      expect(myCard().mealLabel, '저녁');
    },
  );

  group('다른 탭에서 바꾼 글을 피드가 맞춘다 (JM-143 PR 전 검토)', () {
    Future<ApiClient> showFeedOf(WidgetTester tester, FakeServer server) async {
      final api = memberApi(server);
      await tester.pumpWidget(
        MaterialApp(
          home: FeedPage(api: api, picker: FakePicker()),
        ),
      );
      await tester.pumpAndSettle();
      return api;
    }

    // 글 id의 글쓴이 글 상세 (공개)
    PostDetail detailOf(int id, {bool privatePost = false}) {
      final json = mineJson(privatePost: privatePost);
      json['id'] = id;
      return PostDetail.fromJson(json);
    }

    testWidgets('나만 보기로 카드가 숨으면 다음에는 마지막으로 받은 쪽부터 다시 받아, 앞으로 당겨진 글을 건너뛰지 않는다', (
      tester,
    ) async {
      final server = FakeServer();
      // 1쪽은 24개: 203번과 180번부터 158번까지. 2쪽도 24개: 157번부터 134번까지 (feed_page_test.dart의 지우기 시험과 같다)
      server.answerJson(
        'GET /api/posts?page=1',
        feedPageJson([
          feedPostJson(203),
          ...List.generate(23, (index) => feedPostJson(180 - index)),
        ], totalPages: 2),
      );
      final api = await showFeedOf(tester, server);
      expect(server.received, ['GET /api/posts?page=1']);

      // 1. 내 글에서 글 203을 나만 보기로 바꿨다. 서버에서는 뒤의 글이 한 칸씩 당겨져, 157번이 1쪽의 끝으로 넘어간다
      api.changedPost.value = detailOf(203, privatePost: true);
      await tester.pumpAndSettle();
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
    });

    testWidgets(
      '나만 보기로 숨긴 카드는 글 화면이 없는 글(404)을 받아도 지운 글로 적지 않아, 다시 공개되면 그 자리에 보인다',
      (tester) async {
        tester.view.physicalSize = const Size(800, 4000);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.reset);
        final server = FakeServer();
        server.answerJson(
          'GET /api/posts?page=1',
          feedPageJson([feedPostJson(9), feedPostJson(8), feedPostJson(7)]),
        );
        server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
        final mine = mineJson();
        mine['id'] = 8;
        server.answerJson('GET /api/posts/8', mine);
        server.answers['POST /api/posts/8/app-view'] = http.Response('', 204);
        server.answerJson('GET /api/posts/8/comments', commentPageJson([]));
        final api = await showFeedOf(tester, server);

        // 1. 피드에서 글 8을 열어 나만 보기로 바꾼다: 아래의 피드에서 카드가 숨는다
        await tester.tap(find.text('찍먹러8'));
        await tester.pumpAndSettle();
        await tester.tap(find.text('공개 바꾸기'));
        await tester.pumpAndSettle();
        final hidden = Map<String, dynamic>.of(mine)..['privatePost'] = true;
        server.answerJson('POST /api/posts/8/visibility', hidden);
        await tester.tap(find.text('나만 보기로 바꾸기'));
        await tester.pumpAndSettle();
        expect(find.text('찍먹러8', skipOffstage: false), findsNothing);

        // 2. 그 화면에서 다시 받으니 없는 글(404)이다: 로그인이 끝나 손님으로 읽으면 내 나만 보기 글도 404다.
        //    안내 화면이 되고 피드에 알린다 (지운 글과 같은 길)
        server.answers['GET /api/posts/8'] = errorResponse(
          404,
          'POST_NOT_FOUND',
          '없는 글이거나 지운 글이에요.',
        );
        await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
        await tester.pumpAndSettle();
        expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
        await tester.pageBack();
        await tester.pumpAndSettle();

        // 3. 다시 로그인해 내 글에서 공개로 바꿨다: 피드의 원래 자리(9와 7 사이)에 다시 보인다
        api.changedPost.value = PostDetail.fromJson(mine);
        await tester.pumpAndSettle();
        double left(String text) => tester.getTopLeft(find.text(text)).dx;
        expect(find.text('찍먹러8'), findsOneWidget);
        expect(left('찍먹러9'), lessThan(left('찍먹러8')));
        expect(left('찍먹러8'), lessThan(left('찍먹러7')));
      },
    );

    testWidgets(
      '나만 보기로 올린 새 글을 공개로 바꾸면 1쪽부터 다시 받아 맨 위에 보인다. 받아 둔 글 사이의 예전 글이면 다시 받지 않는다',
      (tester) async {
        tester.view.physicalSize = const Size(800, 4000);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.reset);
        final server = FakeServer();
        server.answerJson(
          'GET /api/posts?page=1',
          feedPageJson([feedPostJson(9), feedPostJson(8), feedPostJson(7)]),
        );
        server.answerJson('GET /api/posts?page=2', feedPageJson([], page: 2));
        final api = await showFeedOf(tester, server);
        server.received.clear();

        // 1. 받아 둔 글 사이에 들어갈 예전 글(5번)이 공개가 됐다: 보던 목록을 그대로 둔다 (당기면 보인다)
        api.changedPost.value = detailOf(5);
        await tester.pumpAndSettle();
        expect(server.received, isEmpty);

        // 2. 받아 둔 첫 글보다 새 글(10번)이 공개가 됐다: 1쪽부터 다시 받아 맨 위에 보인다
        server.answerJson(
          'GET /api/posts?page=1',
          feedPageJson([
            feedPostJson(10),
            feedPostJson(9),
            feedPostJson(8),
            feedPostJson(7),
          ]),
        );
        api.changedPost.value = detailOf(10);
        await tester.pumpAndSettle();
        expect(server.received, contains('GET /api/posts?page=1'));
        double left(String text) => tester.getTopLeft(find.text(text)).dx;
        expect(find.text('찍먹러10'), findsOneWidget);
        expect(left('찍먹러10'), lessThan(left('찍먹러9')));
      },
    );
  });
}

// 로그인한 회원 자신의 글 203 (글쓴이에게만 끼니의 이름표와 먹은 날이 온다, 서버의 AppPostDetail)
Map<String, dynamic> mineJson({
  bool mine = true,
  bool privatePost = false,
  String? meal = 'LUNCH',
  String? mealLabel = '점심',
  String? eatenOn = '2026-12-09',
}) {
  final json = unconfirmedPostJson();
  json['nickname'] = '회원시험';
  json['passwordPost'] = false;
  json['mine'] = mine;
  json['privatePost'] = privatePost;
  json['mealLabel'] = mealLabel;
  json['meal'] = mine ? meal : null;
  json['eatenOn'] = mine ? eatenOn : null;
  return json;
}

// 끼니와 먹은 날만 정한 글 상세 (글자를 보는 테스트에 쓴다)
PostDetail postOf({String? meal, String? eatenOn}) {
  final json = mineJson(meal: meal, eatenOn: eatenOn);
  return PostDetail.fromJson(json);
}

// 한국 날짜의 오늘부터 n일 전 (달력으로 센다: 시간을 빼면 서머타임이 있는 시간대에서 날이 어긋날 수 있다)
DateTime daysAgo(int days) {
  final today = koreaToday();
  return DateTime(today.year, today.month, today.day - days);
}

// 그날 그 시각의 EXIF 시각 글자 ("2026:12:09 12:31:05")
String exifTime(DateTime day, String time) {
  final month = day.month.toString().padLeft(2, '0');
  final date = day.day.toString().padLeft(2, '0');
  return '${day.year}:$month:$date $time';
}

// 찍은 시각이 담긴 작은 JPEG (그림 자료 없이 JFIF 조각과 EXIF 조각만, 웹의 script가 읽는 구조와 같다)
// bigEndian: TIFF의 바이트 차례 (MM: 큰 자리부터, II: 작은 자리부터)
// original: 찍은 시각(0x9003)을 EXIF 목록에 넣는다. false면 IFD0의 파일 저장 시각(0x0132)만 넣는다
Uint8List exifJpeg(
  String takenAt, {
  bool bigEndian = true,
  bool original = true,
}) {
  final order = bigEndian ? Endian.big : Endian.little;
  // TIFF: 머리 8, IFD0(칸 하나) 18, EXIF 목록(칸 하나) 18, 시각 20
  final tiff = ByteData(original ? 64 : 46);
  tiff.setUint16(0, bigEndian ? 0x4D4D : 0x4949);
  tiff.setUint16(2, 42, order);
  tiff.setUint32(4, 8, order);
  // IFD0
  tiff.setUint16(8, 1, order);
  final textAt = original ? 44 : 26;
  if (original) {
    tiff.setUint16(10, 0x8769, order);
    tiff.setUint16(12, 4, order);
    tiff.setUint32(14, 1, order);
    tiff.setUint32(18, 26, order);
    tiff.setUint32(22, 0, order);
    // EXIF 목록
    tiff.setUint16(26, 1, order);
    tiff.setUint16(28, 0x9003, order);
    tiff.setUint16(30, 2, order);
    tiff.setUint32(32, 20, order);
    tiff.setUint32(36, textAt, order);
    tiff.setUint32(40, 0, order);
  } else {
    tiff.setUint16(10, 0x0132, order);
    tiff.setUint16(12, 2, order);
    tiff.setUint32(14, 20, order);
    tiff.setUint32(18, textAt, order);
    tiff.setUint32(22, 0, order);
  }
  final text = takenAt.codeUnits;
  for (var i = 0; i < 19; i++) {
    tiff.setUint8(textAt + i, text[i]);
  }
  final exif = tiff.buffer.asUint8List();
  final app1Length = 2 + 6 + exif.length;
  return Uint8List.fromList([
    0xFF, 0xD8,
    // JFIF 조각 (건너뛰는지 본다)
    0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x00,
    0x00, 0x01, 0x00, 0x01, 0x00, 0x00,
    // EXIF 조각
    0xFF, 0xE1, app1Length >> 8, app1Length & 0xFF,
    0x45, 0x78, 0x69, 0x66, 0x00, 0x00,
    ...exif,
    0xFF, 0xD9,
  ]);
}

// 칸을 골라 만드는 EXIF JPEG (JM-143 PR 전 검토. exifJpeg는 시각 칸이 하나뿐이다)
// saved: IFD0의 파일 저장 시각(0x0132), original: EXIF 목록의 찍은 시각(0x9003),
// digitized: EXIF 목록의 디지털로 바꾼 시각(0x9004, 읽지 않아야 하는 칸). EXIF 목록은 IFD0의 0x8769가 가리킨다
Uint8List tiffJpeg({
  String? saved,
  String? original,
  String? digitized,
  bool bigEndian = true,
}) {
  final order = bigEndian ? Endian.big : Endian.little;
  final ifd0Tags = [if (saved != null) 0x0132, 0x8769];
  final exifTags = [
    if (original != null) 0x9003,
    if (digitized != null) 0x9004,
  ];
  final texts = [?saved, ?original, ?digitized];
  // TIFF: 머리 8, IFD0(칸 수 2, 칸마다 12, 다음 목록 4), EXIF 목록(같은 모양), 시각들(20씩)
  const ifd0At = 8;
  final exifAt = ifd0At + 2 + ifd0Tags.length * 12 + 4;
  final textsAt = exifAt + 2 + exifTags.length * 12 + 4;
  final tiff = ByteData(textsAt + texts.length * 20);
  tiff.setUint16(0, bigEndian ? 0x4D4D : 0x4949);
  tiff.setUint16(2, 42, order);
  tiff.setUint32(4, ifd0At, order);
  var nextText = textsAt;
  // 칸 하나 (12바이트): 번호, 모양(2는 글자, 4는 4바이트 수), 개수, 값이나 값이 있는 자리
  void entry(int at, int tag, int type, int count, int value) {
    tiff.setUint16(at, tag, order);
    tiff.setUint16(at + 2, type, order);
    tiff.setUint32(at + 4, count, order);
    tiff.setUint32(at + 8, value, order);
  }

  // 시각 글자 19자와 끝의 0 (20바이트)을 뒤쪽에 적고 그 자리를 돌려준다
  int text(String value) {
    final at = nextText;
    for (var i = 0; i < 19; i++) {
      tiff.setUint8(at + i, value.codeUnitAt(i));
    }
    nextText += 20;
    return at;
  }

  tiff.setUint16(ifd0At, ifd0Tags.length, order);
  var at = ifd0At + 2;
  if (saved != null) {
    entry(at, 0x0132, 2, 20, text(saved));
    at += 12;
  }
  entry(at, 0x8769, 4, 1, exifAt);
  at += 12;
  tiff.setUint32(at, 0, order);
  tiff.setUint16(exifAt, exifTags.length, order);
  at = exifAt + 2;
  if (original != null) {
    entry(at, 0x9003, 2, 20, text(original));
    at += 12;
  }
  if (digitized != null) {
    entry(at, 0x9004, 2, 20, text(digitized));
    at += 12;
  }
  tiff.setUint32(at, 0, order);
  final exif = tiff.buffer.asUint8List();
  final app1Length = 2 + 6 + exif.length;
  return Uint8List.fromList([
    0xFF,
    0xD8,
    0xFF,
    0xE1,
    app1Length >> 8,
    app1Length & 0xFF,
    0x45,
    0x78,
    0x69,
    0x66,
    0x00,
    0x00,
    ...exif,
    0xFF,
    0xD9,
  ]);
}
