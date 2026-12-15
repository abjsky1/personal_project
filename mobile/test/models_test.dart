import 'dart:math' show Random;

import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/models.dart';

import 'fake_server.dart';

// 정해 둔 수를 차례로 주는 난수 (올리기 열쇠의 글자를 미리 알고 보려고)
class _FixedRandom implements Random {
  _FixedRandom(this.values);

  final List<int> values;
  int _next = 0;

  @override
  int nextInt(int max) {
    // 열쇠는 한 바이트(0 ~ 255)씩 달라고 해야 한다 (nextInt(256))
    expect(max, 256);
    return values[_next++ % values.length];
  }

  @override
  double nextDouble() {
    return 0;
  }

  @override
  bool nextBool() {
    return false;
  }
}

// 서버의 JSON을 클래스로 읽는다. null이 오는 칸도 본다 (JM-90, 기획서 13절 JSON API 표)
void main() {
  test('올리기 열쇠는 32글자의 16진수이고 만들 때마다 다르다 (JM-131)', () {
    final keys = List.generate(100, (_) => newUploadKey());
    expect(keys, everyElement(matches(RegExp(r'^[0-9a-f]{32}$'))));
    expect(keys.toSet(), hasLength(100));
    // 난수 한 바이트를 두 글자로 적는다: 0은 00, 10은 0a (앞의 0을 빠뜨리지 않는다)
    expect(
      newUploadKey(_FixedRandom([0, 255, 10, 1])),
      '00ff0a0100ff0a0100ff0a0100ff0a01',
    );
  });

  test('피드 한 쪽: 카드의 값과 null 칸', () {
    final page = FeedPage.fromJson(
      feedPageJson(
        [
          feedPostJson(220, kcal: 1094.0),
          feedPostJson(219, status: 'PENDING', kcal: null),
          feedPostJson(218, status: 'NOT_FOOD', kcal: null, photoHeld: true),
        ],
        page: 1,
        totalPages: 9,
      ),
    );
    expect(page.page, 1);
    expect(page.totalPages, 9);
    expect(page.posts.length, 3);

    final done = page.posts[0];
    expect(done.id, 220);
    expect(done.nickname, '찍먹러220');
    expect(done.thumbnailPath, '/images/thumb-220.jpg');
    expect(done.analysisStatus, 'DONE');
    expect(done.totalKcal, 1094.0);
    expect(done.createdAt, DateTime.utc(2026, 11, 28, 8, 24, 58));

    expect(page.posts[1].totalKcal, isNull);
    final held = page.posts[2];
    expect(held.photoHeld, isTrue);
    expect(held.thumbnailPath, isNull);
  });

  test('조건에 맞는 글의 수(total)를 읽고, 서버가 보내지 않으면 null (JM-123 배포 전)', () {
    expect(FeedPage.fromJson(feedPageJson([], total: 12)).total, 12);
    final old = feedPageJson([]);
    old.remove('total');
    expect(FeedPage.fromJson(old).total, isNull);
  });

  test('카드의 좋아요, 댓글, 조회수를 읽고, 서버가 보내지 않으면 null (JM-124 배포 전)', () {
    final post = FeedPost.fromJson(
      feedPostJson(1, likes: 3, comments: 1, views: 27),
    );
    expect(post.likeCount, 3);
    expect(post.commentCount, 1);
    expect(post.viewCount, 27);

    final old = feedPostJson(2);
    old.remove('likeCount');
    old.remove('commentCount');
    old.remove('viewCount');
    final oldPost = FeedPost.fromJson(old);
    expect(oldPost.likeCount, isNull);
    expect(oldPost.commentCount, isNull);
    expect(oldPost.viewCount, isNull);
  });

  test('카드의 사진 수와 글의 사진 주소들을 읽고, 서버가 보내지 않으면 한 장으로 본다 (JM-152 배포 전)', () {
    expect(FeedPost.fromJson(feedPostJson(1, photoCount: 3)).photoCount, 3);
    final old = feedPostJson(2)..remove('photoCount');
    expect(FeedPost.fromJson(old).photoCount, 1);
    // 좋아요, 댓글, 분석을 바꾼 카드도 사진 수는 그대로다
    final card = FeedPost.fromJson(feedPostJson(3, photoCount: 4));
    expect(card.withLikeCount(5).photoCount, 4);
    expect(card.withCommentCount(2).photoCount, 4);
    expect(
      card.withAnalysisOf(PostDetail.fromJson(confirmedPostJson())).photoCount,
      4,
    );

    // 글: 사진 주소들을 올린 차례대로. 예전 서버(목록 없음)는 첫 장 하나, 가린 사진은 빈 목록
    final json = confirmedPostJson();
    expect(PostDetail.fromJson(json).imagePaths, ['/images/big-203.jpg']);
    json['imagePaths'] = ['/images/big-203.jpg', '/images/big-203-2.jpg'];
    expect(PostDetail.fromJson(json).imagePaths, [
      '/images/big-203.jpg',
      '/images/big-203-2.jpg',
    ]);
    json['imagePath'] = null;
    json.remove('imagePaths');
    expect(PostDetail.fromJson(json).imagePaths, isEmpty);
    // 글자가 아닌 칸이 섞이면 읽을 때 실패한다 (화면은 글을 받지 못한 것으로 알린다. 그릴 때 터지지 않는다, JM-152 검토)
    json['imagePaths'] = ['/images/big-203.jpg', 7];
    expect(() => PostDetail.fromJson(json), throwsA(isA<TypeError>()));
  });

  test('태그 목록: 묶음과 태그, 보이는 이름 찾기, 서버의 순서로 줄 세우기 (JM-123)', () {
    final catalog = TagCatalog.fromJson(tagsJson());
    expect(catalog.groups.map((group) => group.label), ['종류', '나라', '맵기']);
    expect(catalog.groups[1].tags.map((tag) => tag.value), [
      'KOREAN',
      'CHINESE',
    ]);
    expect(catalog.kcalStep, 200);
    expect(catalog.kcalTop, 3000);
    expect(catalog.labelOf('KOREAN'), '한식');
    expect(catalog.labelOf('UNKNOWN'), 'UNKNOWN');
    expect(catalog.ordered(['SPICY', 'MEAL', 'KOREAN']), [
      'MEAL',
      'KOREAN',
      'SPICY',
    ]);
  });

  test('정수로 온 칼로리도 소수로 읽는다 (JSON의 225와 225.0)', () {
    final json = feedPostJson(1);
    json['totalKcal'] = 225;
    expect(FeedPost.fromJson(json).totalKcal, 225.0);
  });

  test('분석 기록이 없는 옛날 글: analysisStatus와 totalKcal이 null', () {
    final json = feedPostJson(3);
    json['analysisStatus'] = null;
    json['totalKcal'] = null;
    final post = FeedPost.fromJson(json);
    expect(post.analysisStatus, isNull);
    expect(post.totalKcal, isNull);
  });

  test('글 상세: 확정한 글의 합계 두 줄과 음식 표', () {
    final post = PostDetail.fromJson(confirmedPostJson());
    expect(post.id, 203);
    expect(post.memo, '저녁에 굴찜');
    expect(post.imagePath, '/images/big-203.jpg');
    expect(post.viewCount, 11);

    final analysis = post.analysis!;
    expect(analysis.status, 'DONE');
    expect(analysis.userMode, isTrue);
    expect(analysis.confirmed, isTrue);
    expect(analysis.aiTotals!.kcal, 212.4);
    expect(analysis.confirmedTotals!.proteinG, 19.5);
    expect(analysis.foods.length, 3);
    expect(analysis.foods[0].change, 'CHANGED');
    expect(analysis.foods[0].confirmed!.name, '데친굴');
    expect(analysis.foods[2].change, 'REMOVED');
    expect(analysis.foods[2].confirmed, isNull);
    expect(analysis.confidenceLabel, '높음');
  });

  test('글 상세의 좋아요 수를 읽고, 서버가 보내지 않으면 null (JM-127 배포 전)', () {
    final json = confirmedPostJson();
    expect(PostDetail.fromJson(json).likeCount, 4);
    expect(PostDetail.fromJson(json).viewCount, 11);

    json.remove('likeCount');
    expect(PostDetail.fromJson(json).likeCount, isNull);
  });

  test('카드의 좋아요 수만 바꾼 같은 글 (상세에서 누른 뒤, JM-127)', () {
    final card = FeedPost.fromJson(
      feedPostJson(7, likes: 2, comments: 3, views: 9),
    );
    final liked = card.withLikeCount(5);
    expect(liked.likeCount, 5);
    expect(card.likeCount, 2);
    expect(liked.id, 7);
    expect(liked.nickname, '찍먹러7');
    expect(liked.thumbnailPath, card.thumbnailPath);
    expect(liked.photoHeld, card.photoHeld);
    expect(liked.analysisStatus, card.analysisStatus);
    expect(liked.totalKcal, card.totalKcal);
    expect(liked.commentCount, 3);
    expect(liked.viewCount, 9);
    expect(liked.createdAt, card.createdAt);
  });

  test('확정하지 않은 글과 AI가 바로 확정한 글', () {
    final json = confirmedPostJson();
    final analysisJson = json['analysis'] as Map<String, dynamic>;
    analysisJson['confirmedTotals'] = null;
    expect(PostDetail.fromJson(json).analysis!.confirmed, isFalse);

    analysisJson['confirmMode'] = 'AUTO';
    expect(PostDetail.fromJson(json).analysis!.userMode, isFalse);
  });

  test('확정 칸의 재료: 비회원의 글인지, 음식마다의 후보와 양, 직접 적기를 쓸 수 있는지 (JM-135)', () {
    final post = PostDetail.fromJson(unconfirmedPostJson());
    expect(post.passwordPost, isTrue);
    final analysis = post.analysis!;
    expect(analysis.typedAllowed, isTrue);
    expect(analysis.confirmRows, hasLength(2));
    final rice = analysis.confirmRows[1];
    expect(rice.index, 1);
    expect(rice.amountG, 210.0);
    expect(rice.options.map((option) => option.value), ['0', '1', '2']);
    expect(rice.options.map((option) => option.name), ['공기밥', '잡곡밥', '볶음밥']);
    expect(rice.options[2].kcalPer100g, 185.0);
  });

  test('JM-135 배포 전의 서버는 세 칸을 보내지 않는다: 고치는 칸이 없는 글로 읽는다', () {
    final json = unconfirmedPostJson();
    json.remove('passwordPost');
    final analysis = json['analysis'] as Map<String, dynamic>;
    analysis.remove('confirmRows');
    analysis.remove('typedAllowed');
    final post = PostDetail.fromJson(json);
    expect(post.passwordPost, isFalse);
    expect(post.analysis!.confirmRows, isEmpty);
    expect(post.analysis!.typedAllowed, isFalse);
  });

  test('확정할 때 보내는 값과 글 올리기의 확정 방식 (JM-135)', () {
    expect(ConfirmFood(pick: 'typed', amount: '300', name: '마라샹궈').toJson(), {
      'pick': 'typed',
      'amount': '300',
      'name': '마라샹궈',
    });
    final upload = PostUpload(
      photos: const [],
      nickname: '앱러',
      password: '1234',
      memo: '',
      locationConsent: false,
      uploadKey: '0123456789abcdef0123456789abcdef',
    );
    expect(upload.fields()['confirmMode'], 'AUTO');
  });

  test('분석 기록이 없는 옛날 글은 analysis가 null, 음식 표가 없으면 빈 목록', () {
    final json = confirmedPostJson();
    json['analysis'] = null;
    expect(PostDetail.fromJson(json).analysis, isNull);

    final pending = confirmedPostJson();
    pending['analysis'] = {
      'status': 'PENDING',
      'confirmMode': 'AUTO',
      'aiTotals': null,
      'confirmedTotals': null,
      'foods': null,
      'confidenceLabel': null,
      'comment': null,
    };
    final analysis = PostDetail.fromJson(pending).analysis!;
    expect(analysis.aiTotals, isNull);
    expect(analysis.foods, isEmpty);
  });

  test('합계의 빠진 칸은 null', () {
    final totals = Totals.fromJson({'kcal': 100, 'carbsG': null});
    expect(totals.kcal, 100.0);
    expect(totals.carbsG, isNull);
    expect(totals.fatG, isNull);
  });

  test('댓글 한 쪽: 댓글과 답글, 지운 댓글의 null 칸, 다음 위치 (JM-128)', () {
    final page = CommentPage.fromJson(
      commentPageJson(
        [
          commentJson(
            9,
            nickname: '캐네디언',
            content: '다섯남자들이다 !',
            createdAt: '2026-11-09T05:42:00Z',
            replies: [commentJson(10, nickname: '한남자', content: 'hi~')],
          ),
          commentJson(
            12,
            deletedMessage: '작성자에 의해 삭제된 댓글입니다.',
            replies: [commentJson(13)],
          ),
        ],
        nextCursor: 12,
        totalCount: 3,
      ),
    );
    expect(page.totalCount, 3);
    expect(page.nextCursor, 12);

    final first = page.comments[0];
    expect(first.id, 9);
    expect(first.nickname, '캐네디언');
    expect(first.content, '다섯남자들이다 !');
    expect(first.createdAt, DateTime.utc(2026, 11, 9, 5, 42));
    expect(first.deletedMessage, isNull);
    expect(first.replies.single.nickname, '한남자');
    expect(first.replies.single.replies, isEmpty);

    // 지운 댓글: 닉네임, 내용, 시각은 null이고 안내 글과 남은 답글만
    final deleted = page.comments[1];
    expect(deleted.deletedMessage, '작성자에 의해 삭제된 댓글입니다.');
    expect(deleted.nickname, isNull);
    expect(deleted.content, isNull);
    expect(deleted.createdAt, isNull);
    expect(deleted.replies.single.id, 13);

    // 마지막 쪽은 다음 위치가 null
    expect(CommentPage.fromJson(commentPageJson([])).nextCursor, isNull);
  });

  test('공지: 날짜는 받은 날짜 그대로, 지운 자리는 번호만, 본문은 문단과 점 목록 (JM-134)', () {
    final page = NoticePage.fromJson(
      noticePageJson(
        [noticeRowJson(17, views: 1234), noticeRowJson(16, deleted: true)],
        page: 1,
        totalPages: 2,
      ),
    );
    expect(page.page, 1);
    expect(page.totalPages, 2);
    final first = page.notices.first;
    expect(first.id, 17);
    expect(first.category, '안내');
    expect(first.title, '공지 17');
    expect(first.views, 1234);
    expect(first.deleted, isFalse);
    // 시각이 없는 날짜라 휴대폰의 그날로 읽는다 (UTC가 아니다)
    expect(first.date, DateTime(2026, 12, 9));
    expect(first.date!.isUtc, isFalse);
    final deleted = page.notices.last;
    expect(deleted.id, 16);
    expect(deleted.deleted, isTrue);
    expect(deleted.category, isNull);
    expect(deleted.title, isNull);
    expect(deleted.date, isNull);
    expect(deleted.views, 0);

    final notice = NoticeDetail.fromJson(noticeJson(17));
    expect(notice.title, '앱 시험 안내');
    expect(notice.views, 1234);
    expect(notice.date, DateTime(2026, 12, 9));
    expect(notice.blocks.map((block) => block.isList), [false, true, false]);
    expect(notice.blocks[0].text, '찍먹 앱을 시험하고 있어요.');
    expect(notice.blocks[1].items, ['피드를 볼 수 있어요.', '공지와 피드백도 볼 수 있어요.']);
    expect(notice.blocks[2].text, '감사합니다.');
  });

  test('피드백: 지운 자리는 번호만, 시각은 UTC, 답변은 달린 순서 그대로, 보낼 네 칸 (JM-134)', () {
    final page = FeedbackPage.fromJson(
      feedbackPageJson([
        feedbackRowJson(
          6,
          progress: 'DONE',
          progressLabel: '반영 완료',
          hasReply: true,
        ),
        feedbackRowJson(5, deleted: true),
      ]),
    );
    final first = page.feedbacks.first;
    expect(first.id, 6);
    expect(first.title, '피드백 6');
    expect(first.progress, 'DONE');
    expect(first.progressLabel, '반영 완료');
    expect(first.nickname, '남긴이6');
    expect(first.createdAt, DateTime.utc(2026, 12, 9, 5, 30));
    expect(first.hasReply, isTrue);
    expect(first.deleted, isFalse);
    final deleted = page.feedbacks.last;
    expect(deleted.id, 5);
    expect(deleted.deleted, isTrue);
    expect(deleted.title, isNull);
    expect(deleted.progress, isNull);
    expect(deleted.nickname, isNull);
    expect(deleted.createdAt, isNull);
    expect(deleted.hasReply, isFalse);

    final feedback = FeedbackDetail.fromJson(
      feedbackJson(
        6,
        replies: [
          feedbackReplyJson(20, '먼저 단 답변'),
          feedbackReplyJson(21, '나중에 단 답변', createdAt: '2026-12-10T01:02:03Z'),
        ],
      ),
    );
    expect(feedback.content, '첫 줄\n둘째 줄');
    expect(feedback.progressLabel, '진행 중');
    expect(feedback.replies.map((reply) => reply.id), [20, 21]);
    expect(
      feedback.replies.last.createdAt,
      DateTime.utc(2026, 12, 10, 1, 2, 3),
    );
    expect(FeedbackDetail.fromJson(feedbackJson(7)).replies, isEmpty);

    final input = FeedbackInput(
      title: '제목',
      content: '내용',
      nickname: '닉네임',
      password: '1234',
    );
    expect(input.toJson(), {
      'title': '제목',
      'content': '내용',
      'nickname': '닉네임',
      'password': '1234',
    });
  });

  test('회원의 댓글과 피드백 (JM-142): 비밀번호로 지우는 것인지, 내 것인지, 회원으로 보낼 칸', () {
    final page = CommentPage.fromJson(
      commentPageJson([
        commentJson(9, replies: [commentJson(10, member: true, mine: true)]),
        commentJson(11, member: true),
      ]),
    );
    final guest = page.comments[0];
    expect(guest.passwordComment, isTrue);
    expect(guest.mine, isFalse);
    expect(guest.replies.single.passwordComment, isFalse);
    expect(guest.replies.single.mine, isTrue);
    expect(page.comments[1].passwordComment, isFalse);
    expect(page.comments[1].mine, isFalse);

    // 두 칸을 보내지 않는 옛 서버: 전처럼 누구나 비밀번호로 지우는 댓글로 읽는다
    final old = commentJson(12)
      ..remove('passwordComment')
      ..remove('mine');
    final oldComment = CommentPage.fromJson(commentPageJson([old])).comments[0];
    expect(oldComment.passwordComment, isTrue);
    expect(oldComment.mine, isFalse);

    final mine = FeedbackDetail.fromJson(
      feedbackJson(6, member: true, mine: true),
    );
    expect(mine.passwordFeedback, isFalse);
    expect(mine.mine, isTrue);
    final oldFeedback = feedbackJson(7)
      ..remove('passwordFeedback')
      ..remove('mine');
    expect(FeedbackDetail.fromJson(oldFeedback).passwordFeedback, isTrue);
    expect(FeedbackDetail.fromJson(oldFeedback).mine, isFalse);

    // 회원으로 보내면 닉네임과 비밀번호 칸을 보내지 않는다
    final comment = CommentInput(content: '회원 댓글');
    expect(comment.asMember, isTrue);
    expect(comment.toJson(), {'content': '회원 댓글'});
    final guestComment = CommentInput(
      nickname: '손님',
      password: '1234',
      content: '비회원 댓글',
    );
    expect(guestComment.asMember, isFalse);
    expect(guestComment.toJson(), {
      'nickname': '손님',
      'password': '1234',
      'content': '비회원 댓글',
    });
    final feedback = FeedbackInput(title: '제목', content: '내용');
    expect(feedback.asMember, isTrue);
    expect(feedback.toJson(), {'title': '제목', 'content': '내용'});
  });

  test('체성분 (JM-147): 몸의 측정 줄과 그래프, 측정 하나의 칸과 맞춰 본 결과', () {
    final body = MyBody.fromJson(
      myBodyJson(
        hasComps: true,
        compHint: null,
        compNotice: '체성분 측정을 저장했어요.',
        comps: [
          compRowJson(flagged: true),
          compRowJson(id: 139, time: null, weight: null, device: null),
        ],
        compChart: compChartJson(),
      ),
    );
    expect(body.compNotice, '체성분 측정을 저장했어요.');
    expect(body.comps.map((row) => row.id), [140, 139]);
    final row = body.comps.first;
    expect(
      [row.day, row.time, row.weight, row.muscle, row.fatPct, row.device],
      ['11월 9일', '07:30', '70.6', '30.4', '21.8', 'InBody270S'],
    );
    expect(row.source, '직접 입력');
    expect(row.flagged, isTrue);
    // 비운 값은 null (화면은 "-")
    final blank = body.comps.last;
    expect([blank.time, blank.weight, blank.device], [null, null, null]);
    expect(blank.flagged, isFalse);
    final chart = body.compChart!;
    expect([chart.firstDay, chart.lastDay], ['10월 12일', '11월 9일']);
    final series = chart.series.single;
    expect(
      [series.name, series.latest, series.change],
      ['체중', '70.6 kg', '10월 12일보다 -0.8 kg'],
    );
    expect(series.dots.map((dot) => [dot.x, dot.y, dot.label]), [
      [4.0, 14.0, '10월 12일 71.4 kg'],
      [96.0, 86.0, '11월 9일 70.6 kg'],
    ]);
    // 서버는 정수로 보이는 점의 자리를 정수로 보낼 수도 있다 (JSON의 4와 4.0은 같은 수)
    final whole = compChartJson();
    (whole['series'] as List).first['dots'] = [
      {'x': 4, 'y': 50, 'label': '10월 12일 71.4 kg'},
    ];
    expect(CompChart.fromJson(whole).series.single.dots.single.x, 4.0);
    // 측정이 없는 몸: 빈 목록, 그래프와 알림은 null
    final empty = MyBody.fromJson(myBodyJson());
    expect(empty.comps, isEmpty);
    expect(empty.compChart, isNull);
    expect(empty.compNotice, isNull);

    final detail = CompDetail.fromJson(
      compDetailJson(
        form: const {'measuredDate': '2026-11-23', 'weightKg': '69.8'},
        check: {
          'computed': {'bodyFatPct': '20.9', 'bmi': '22.8'},
          'mismatches': [
            {
              'no': 1,
              'message': '어긋난 문구',
              'fields': ['weightKg', 'bodyFatKg'],
            },
          ],
        },
      ),
    );
    expect(detail.id, 140);
    expect(detail.form.keys, compFormFields);
    expect(detail.form['weightKg'], '69.8');
    expect(detail.form['measuredTime'], isNull);
    expect(detail.check.computed, {'bodyFatPct': '20.9', 'bmi': '22.8'});
    expect(detail.check.mismatches.single.message, '어긋난 문구');
    // 어긋난 검사가 가리키는 칸만 노랗게
    expect(detail.check.flagged('weightKg'), isTrue);
    expect(detail.check.flagged('bodyFatKg'), isTrue);
    expect(detail.check.flagged('skeletalMuscleKg'), isFalse);
  });
}
