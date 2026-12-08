import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:jjikmuk/api_client.dart';
import 'package:jjikmuk/comment_forms.dart';
import 'package:jjikmuk/liked_posts.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:jjikmuk/styles.dart';
import 'package:material_ui/material_ui.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'fake_server.dart';

// 가짜 서버로 글 상세의 댓글 쓰기를 본다 (JM-129): 댓글 달기, 답글, 비밀번호로 지우기, 서버의 문구, 목록 다시 받기
void main() {
  setUp(() {
    SharedPreferences.setMockInitialValues({});
    LikedPosts.forgetSending();
  });

  const commentsKey = 'GET /api/posts/203/comments';
  const writeKey = 'POST /api/posts/203/comments';

  // 글 203과 그 댓글의 답을 정해 두고 상세 화면을 그린다. 상세가 알린 댓글 수는 counts에 모인다
  // 테스트 화면을 세로로 길게 해서 쓰기 칸까지 한 번에 그린다 (작은 화면을 보는 테스트는 size를 준다)
  Future<FakeServer> showPost(
    WidgetTester tester,
    Map<String, dynamic> comments, {
    List<int>? counts,
    Size size = const Size(800, 4000),
  }) async {
    final server = FakeServer();
    server.answerJson('GET /api/posts/203', confirmedPostJson());
    server.answers['POST /api/posts/203/app-view'] = http.Response('', 204);
    server.answerJson(commentsKey, comments);
    final api = ApiClient(baseUrl: 'https://test', client: server.client());
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        home: PostDetailPage(
          api: api,
          postId: 203,
          onCommentCount: counts?.add,
        ),
      ),
    );
    await tester.pumpAndSettle();
    return server;
  }

  // 아래 댓글 쓰기 칸의 입력 칸 (0 닉네임, 1 비밀번호, 2 댓글)
  Finder writeField(int index) {
    return find
        .descendant(
          of: find.byType(CommentWriteForm),
          matching: find.byType(TextField),
        )
        .at(index);
  }

  // 펼친 답글 칸의 입력 칸 (0 닉네임, 1 비밀번호, 2 답글)
  Finder replyField(int index) {
    return find
        .descendant(
          of: find.byType(ReplyWriteForm),
          matching: find.byType(TextField),
        )
        .at(index);
  }

  // 펼친 삭제 칸의 비밀번호 칸과 [삭제] 단추 (댓글 아래의 "삭제" 펼침 글자와 가른다)
  Finder deleteField() {
    return find.descendant(
      of: find.byType(CommentDeleteForm),
      matching: find.byType(TextField),
    );
  }

  Finder deleteButton() {
    return find.descendant(
      of: find.byType(CommentDeleteForm),
      matching: find.text('삭제'),
    );
  }

  // 칸에 지금 쓰여 있는 글
  String textOf(WidgetTester tester, Finder field) {
    return tester.widget<TextField>(field).controller!.text;
  }

  // 아래 쓰기 칸의 세 칸을 채운다
  Future<void> fillWriteForm(
    WidgetTester tester, {
    String nickname = '찍먹러',
    String password = '1234',
    String content = '맛있겠다',
  }) async {
    await tester.enterText(writeField(0), nickname);
    await tester.enterText(writeField(1), password);
    await tester.enterText(writeField(2), content);
  }

  // 서버의 칸 검사 오류 (CommentApiController의 FieldErrorResponse와 같은 모양)
  Map<String, dynamic> fieldErrorJson(Map<String, String> messages) {
    return {
      'code': 'INVALID_REQUEST',
      'message': '요청 내용이 올바르지 않습니다.',
      'traceId': 'abc',
      'fieldErrors': [
        for (final entry in messages.entries)
          {'field': entry.key, 'message': entry.value},
      ],
    };
  }

  testWidgets('댓글 달기: 세 칸을 쓴 그대로 보내고, 달면 목록을 다시 받아 새 댓글을 보이고 칸을 비운다', (
    tester,
  ) async {
    final counts = <int>[];
    final server = await showPost(
      tester,
      commentPageJson([commentJson(9)]),
      counts: counts,
    );
    expect(find.text('댓글 1개'), findsOneWidget);

    // 1. 서버가 저장한 댓글과, 다시 받으면 올 목록을 정해 둔다
    final saved = commentJson(12, nickname: '새댓글', content: '잘 먹었어요');
    server.answerJson(writeKey, saved, status: 201);
    server.answerJson(commentsKey, commentPageJson([commentJson(9), saved]));

    // 2. 앞뒤 빈칸은 서버가 떼므로(웹과 같은 규칙) 앱은 쓴 그대로 보낸다
    await fillWriteForm(tester, nickname: ' 새댓글 ', content: '잘 먹었어요');
    await tester.tap(find.text('댓글 남기기'));
    await tester.pumpAndSettle();

    expect(lastJsonBody(server, writeKey), {
      'nickname': ' 새댓글 ',
      'password': '1234',
      'content': '잘 먹었어요',
    });
    // 단 뒤 댓글을 다시 받는다 (다음 쪽이 없어 첫 쪽까지)
    expect(server.received.sublist(server.received.indexOf(writeKey)), [
      writeKey,
      commentsKey,
    ]);
    expect(find.text('댓글 2개'), findsOneWidget);
    expect(find.text('새댓글'), findsOneWidget);
    expect(find.text('잘 먹었어요'), findsOneWidget);
    // 칸은 비고, 피드 카드에는 처음 받은 수와 단 뒤의 수를 알렸다
    for (var i = 0; i < 3; i++) {
      expect(textOf(tester, writeField(i)), isEmpty);
    }
    expect(counts, [1, 2]);
  });

  testWidgets('칸 검사에 걸리면 서버의 문구를 그 칸 아래에 빨갛게 보이고, 쓴 것은 두고 목록은 다시 받지 않는다', (
    tester,
  ) async {
    final server = await showPost(tester, commentPageJson([]));
    server.answerJson(
      writeKey,
      fieldErrorJson({
        'nickname': '회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.',
        'password': '비밀번호는 4~20자로 입력해 주세요.',
        'content': '댓글 내용을 입력해 주세요.',
      }),
      status: 400,
    );

    await fillWriteForm(tester, nickname: '찍먹회원', password: '12', content: '');
    await tester.tap(find.text('댓글 남기기'));
    await tester.pumpAndSettle();

    // 문구마다 그 칸의 아래, 다음 칸 이름(또는 단추)의 위
    final nicknameError = find.text('회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.');
    final passwordError = find.text('비밀번호는 4~20자로 입력해 주세요.');
    final contentError = find.text('댓글 내용을 입력해 주세요.');
    void expectBetween(Finder message, Finder above, Finder below) {
      expect(
        tester.getTopLeft(message).dy,
        greaterThan(tester.getBottomLeft(above).dy),
      );
      expect(
        tester.getBottomLeft(message).dy,
        lessThan(tester.getTopLeft(below).dy),
      );
    }

    expectBetween(nicknameError, writeField(0), find.text('비밀번호'));
    expectBetween(passwordError, writeField(1), find.text('댓글'));
    expectBetween(contentError, writeField(2), find.text('댓글 남기기'));
    expect(tester.widget<Text>(contentError).style?.color, AppColors.danger);
    expect(textOf(tester, writeField(0)), '찍먹회원');
    expect(textOf(tester, writeField(1)), '12');
    expect(server.received.where((key) => key == commentsKey), hasLength(1));
  });

  testWidgets(
    '보내는 동안은 단추가 웹처럼 "남기는 중…"이 되어 막히고, 막히기 전(같은 틀)에 두 번 눌러도 하나만 보낸다',
    (tester) async {
      final server = await showPost(tester, commentPageJson([]));
      final answer = Completer<http.Response>();
      server.held[writeKey] = answer.future;
      await fillWriteForm(tester, content: '첫 댓글');
      FilledButton writeButton(String text) {
        return tester.widget<FilledButton>(
          find.ancestor(
            of: find.text(text),
            matching: find.byType(FilledButton),
          ),
        );
      }

      // 다시 그리기 전에 두 번: 단추는 아직 눌리는 모양이라, 막는 것은 댓글 칸의 보내는 중 검사다
      await tester.tap(find.text('댓글 남기기'));
      await tester.tap(find.text('댓글 남기기'));
      await tester.pump();
      expect(find.text('댓글 남기기'), findsNothing);
      expect(writeButton('남기는 중…').onPressed, isNull);
      await tester.tap(find.text('남기는 중…'), warnIfMissed: false);
      await tester.pump();
      expect(server.received.where((key) => key == writeKey), hasLength(1));

      final saved = commentJson(1, nickname: '찍먹러', content: '첫 댓글');
      server.answerJson(commentsKey, commentPageJson([saved]));
      answer.complete(jsonResponse(saved, status: 201));
      await tester.pumpAndSettle();
      expect(writeButton('댓글 남기기').onPressed, isNotNull);
      expect(find.text('댓글 1개'), findsOneWidget);
    },
  );

  testWidgets(
    '달지 못하면 쓴 것은 두고 까닭을 알린다: 지운 글이면 웹과 같은 안내, 옛 서버(배포 전)의 405 화면은 다시 시도 안내',
    (tester) async {
      final server = await showPost(tester, commentPageJson([]));
      await fillWriteForm(tester);

      server.answerJson(writeKey, {
        'code': 'POST_NOT_FOUND',
        'message': '게시글을 찾을 수 없습니다.',
        'traceId': 'abc',
      }, status: 404);
      await tester.tap(find.text('댓글 남기기'));
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
      // 문구가 생기면 화면 읽기 프로그램이 바로 읽는다
      expect(
        find.ancestor(
          of: find.text('없는 글이거나 지운 글이에요.'),
          matching: find.byWidgetPredicate(
            (widget) =>
                widget is Semantics && widget.properties.liveRegion == true,
          ),
        ),
        findsOneWidget,
      );

      // JM-129를 배포하기 전 서버는 이 주소에 POST가 없어 405와 HTML 오류 화면을 준다
      server.answers[writeKey] = http.Response(
        '<!DOCTYPE html><title>문제가 생겼어요 - 찍먹</title>',
        405,
        headers: {'content-type': 'text/html;charset=UTF-8'},
      );
      await tester.tap(find.text('댓글 남기기'));
      await tester.pumpAndSettle();
      expect(find.text('없는 글이거나 지운 글이에요.'), findsNothing);
      expect(find.text('댓글을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
      expect(textOf(tester, writeField(2)), '맛있겠다');

      // 칸 문구가 이 칸들에 없는 이름으로만 오면(지금의 서버는 보내지 않는다) 보일 자리가 없으니 하나의 문구로
      server.answerJson(
        writeKey,
        fieldErrorJson({'parentId': '모르는 칸의 문구'}),
        status: 400,
      );
      await tester.tap(find.text('댓글 남기기'));
      await tester.pumpAndSettle();
      expect(find.text('모르는 칸의 문구'), findsNothing);
      expect(find.text('댓글을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsOneWidget);
      expect(server.received.where((key) => key == commentsKey), hasLength(1));
    },
  );

  testWidgets('달았는데 목록을 다시 받지 못하면 칸은 비우고, 보던 목록을 두고 당겨서 새로 고치라고 알린다', (
    tester,
  ) async {
    final counts = <int>[];
    final server = await showPost(
      tester,
      commentPageJson([commentJson(9)]),
      counts: counts,
    );
    server.answerJson(writeKey, commentJson(12), status: 201);
    server.answers[commentsKey] = http.Response('', 500);

    await fillWriteForm(tester);
    await tester.tap(find.text('댓글 남기기'));
    await tester.pumpAndSettle();

    expect(
      find.text('댓글을 남겼지만 목록을 새로 받지 못했어요. 당겨서 새로 고쳐 주세요.'),
      findsOneWidget,
    );
    expect(find.text('댓글 1개'), findsOneWidget);
    expect(textOf(tester, writeField(2)), isEmpty);
    expect(find.text('댓글을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
    expect(counts, [1]);
  });

  testWidgets('답글: "답글"을 누르면 웹과 같은 칸이 열리고, 달면 그 댓글 아래에 보이고 칸을 접는다', (
    tester,
  ) async {
    final counts = <int>[];
    final server = await showPost(
      tester,
      commentPageJson([commentJson(9, nickname: '캐네디언')]),
      counts: counts,
    );
    expect(find.byType(ReplyWriteForm), findsNothing);

    await tester.tap(find.text('답글'));
    await tester.pumpAndSettle();
    // 닉네임과 비밀번호는 한 줄에, 그 아래 답글과 안내, 작은 [답글 남기기] (웹의 .reply-form)
    expect(find.byType(ReplyWriteForm), findsOneWidget);
    expect(
      tester.getTopLeft(replyField(0)).dy,
      tester.getTopLeft(replyField(1)).dy,
    );
    expect(find.text('답글을 지울 때 비밀번호가 필요해요. 잊으면 직접 지울 수 없어요.'), findsOneWidget);

    const replyKey = 'POST /api/posts/203/comments/9/replies';
    final saved = commentJson(13, nickname: '답글러', content: '저도요');
    server.answerJson(replyKey, saved, status: 201);
    server.answerJson(
      commentsKey,
      commentPageJson([
        commentJson(9, nickname: '캐네디언', replies: [saved]),
      ]),
    );
    await tester.enterText(replyField(0), '답글러');
    await tester.enterText(replyField(1), '5678');
    await tester.enterText(replyField(2), '저도요');
    await tester.tap(find.text('답글 남기기'));
    await tester.pumpAndSettle();

    expect(lastJsonBody(server, replyKey), {
      'nickname': '답글러',
      'password': '5678',
      'content': '저도요',
    });
    expect(find.byType(ReplyWriteForm), findsNothing);
    expect(find.text('댓글 2개'), findsOneWidget);
    expect(
      tester.getTopLeft(find.text('저도요')).dy,
      greaterThan(tester.getTopLeft(find.text('캐네디언')).dy),
    );
    expect(counts, [1, 2]);
  });

  testWidgets('답글을 달지 못하면 웹처럼 문구를 답글 칸 아래에 모으고, 그사이 지운 댓글이면 달 수 없다고 알린다', (
    tester,
  ) async {
    final server = await showPost(tester, commentPageJson([commentJson(9)]));
    await tester.tap(find.text('답글'));
    await tester.pumpAndSettle();
    const replyKey = 'POST /api/posts/203/comments/9/replies';
    server.answerJson(
      replyKey,
      fieldErrorJson({
        'nickname': '닉네임을 입력해 주세요.',
        'password': '비밀번호는 4~20자로 입력해 주세요.',
        'content': '댓글 내용을 입력해 주세요.',
      }),
      status: 400,
    );
    await tester.enterText(replyField(1), '12');
    await tester.tap(find.text('답글 남기기'));
    await tester.pumpAndSettle();

    // 칸마다가 아니라 안내 아래에 닉네임, 비밀번호, 내용 차례로 모아서 (웹의 replyErrors)
    final hint = find.text('답글을 지울 때 비밀번호가 필요해요. 잊으면 직접 지울 수 없어요.');
    final nicknameError = find.text('닉네임을 입력해 주세요.');
    final passwordError = find.text('비밀번호는 4~20자로 입력해 주세요.');
    final contentError = find.text('댓글 내용을 입력해 주세요.');
    expect(
      tester.getTopLeft(nicknameError).dy,
      greaterThan(tester.getBottomLeft(hint).dy),
    );
    expect(
      tester.getTopLeft(passwordError).dy,
      greaterThan(tester.getBottomLeft(nicknameError).dy),
    );
    expect(
      tester.getTopLeft(contentError).dy,
      greaterThan(tester.getBottomLeft(passwordError).dy),
    );
    expect(
      tester.getBottomLeft(contentError).dy,
      lessThan(tester.getTopLeft(find.text('답글 남기기')).dy),
    );

    // 그사이 그 댓글이 지워졌다: 칸은 열어 두고 쓴 것도 둔다
    server.answerJson(replyKey, {
      'code': 'COMMENT_NOT_FOUND',
      'message': '댓글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);
    await tester.enterText(replyField(0), '답글러');
    await tester.enterText(replyField(2), '저도요');
    await tester.tap(find.text('답글 남기기'));
    await tester.pumpAndSettle();
    expect(nicknameError, findsNothing);
    expect(find.text('지운 댓글이라 답글을 달 수 없어요.'), findsOneWidget);
    expect(textOf(tester, replyField(2)), '저도요');

    // 그사이 글이 지워졌다
    server.answerJson(replyKey, {
      'code': 'POST_NOT_FOUND',
      'message': '게시글을 찾을 수 없습니다.',
      'traceId': 'abc',
    }, status: 404);
    await tester.tap(find.text('답글 남기기'));
    await tester.pumpAndSettle();
    expect(find.text('지운 댓글이라 답글을 달 수 없어요.'), findsNothing);
    expect(find.text('없는 글이거나 지운 글이에요.'), findsOneWidget);
    expect(server.received.where((key) => key == commentsKey), hasLength(1));
  });

  testWidgets(
    '지우기: 비밀번호가 비면 보내지 않고, 틀리면 서버의 문구, 맞으면(키보드의 완료로도) 지우고 목록을 다시 받는다',
    (tester) async {
      final counts = <int>[];
      final server = await showPost(
        tester,
        commentPageJson([
          commentJson(9, content: '첫째'),
          commentJson(10, content: '둘째'),
        ]),
        counts: counts,
      );
      const deleteKey = 'POST /api/posts/203/comments/9/delete';

      await tester.tap(find.text('삭제').first);
      await tester.pumpAndSettle();
      // 비밀번호 칸은 폭 160 (웹의 .comment-delete input)
      expect(tester.getSize(deleteField()).width, 160);

      // 1. 비었으면 보내지 않는다
      await tester.tap(deleteButton());
      await tester.pumpAndSettle();
      expect(find.text('비밀번호를 입력해 주세요.'), findsOneWidget);
      expect(server.received, isNot(contains(deleteKey)));

      // 2. 틀리면 서버의 문구 (웹이 그 댓글 아래에 보이는 글과 같다)
      //    앱이 가진 대신 문구("비밀번호가 맞지 않습니다.")와 다른 글로 답해, 서버의 것을 보이는지 본다
      server.answerJson(deleteKey, {
        'code': 'INVALID_PASSWORD',
        'message': '비밀번호가 일치하지 않습니다.',
        'traceId': 'abc',
      }, status: 403);
      await tester.enterText(deleteField(), '0000');
      await tester.tap(deleteButton());
      await tester.pumpAndSettle();
      expect(find.text('비밀번호를 입력해 주세요.'), findsNothing);
      expect(find.text('비밀번호가 일치하지 않습니다.'), findsOneWidget);
      expect(find.text('첫째'), findsOneWidget);

      // 3. 그사이 지워졌으면 (다른 휴대폰에서 지웠을 때) 알리기만 한다
      server.answerJson(deleteKey, {
        'code': 'COMMENT_NOT_FOUND',
        'message': '댓글을 찾을 수 없습니다.',
        'traceId': 'abc',
      }, status: 404);
      await tester.tap(deleteButton());
      await tester.pumpAndSettle();
      expect(find.text('비밀번호가 일치하지 않습니다.'), findsNothing);
      expect(find.text('이미 지운 댓글이에요.'), findsOneWidget);
      expect(server.received.where((key) => key == commentsKey), hasLength(1));

      // 4. 맞으면 지우고, 다시 받은 목록에서 빠진다. 키보드의 완료를 눌러도 [삭제]와 같다
      server.answers[deleteKey] = http.Response('', 204);
      server.answerJson(
        commentsKey,
        commentPageJson([commentJson(10, content: '둘째')]),
      );
      await tester.enterText(deleteField(), '1234');
      expect(
        tester.widget<TextField>(deleteField()).textInputAction,
        TextInputAction.done,
      );
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pumpAndSettle();
      expect(lastJsonBody(server, deleteKey), {'password': '1234'});
      expect(find.text('첫째'), findsNothing);
      expect(find.byType(CommentDeleteForm), findsNothing);
      expect(find.text('댓글 1개'), findsOneWidget);
      expect(counts, [2, 1]);
    },
  );

  testWidgets('지운 뒤에는 "댓글 더 보기"로 받은 쪽까지만 다시 받고, 새 댓글을 달면 끝까지 받는다', (
    tester,
  ) async {
    // 댓글 45개를 20개씩 세 쪽으로
    List<Map<String, dynamic>> range(int from, int to) {
      return [
        for (var id = from; id <= to; id++) commentJson(id, content: '댓글 $id번'),
      ];
    }

    final server = await showPost(
      tester,
      commentPageJson(range(1, 20), nextCursor: 20, totalCount: 45),
      size: const Size(800, 9000),
    );
    server.answerJson(
      '$commentsKey?cursor=20',
      commentPageJson(range(21, 40), nextCursor: 40, totalCount: 45),
    );
    server.answerJson(
      '$commentsKey?cursor=40',
      commentPageJson(range(41, 45), totalCount: 45),
    );
    await tester.tap(find.text('댓글 더 보기'));
    await tester.pumpAndSettle();
    expect(find.text('댓글 40번'), findsOneWidget);
    expect(find.text('댓글 41번'), findsNothing);

    // 1. 5번 댓글을 지우면 보던 두 쪽만 다시 받는다
    server.answers['POST /api/posts/203/comments/5/delete'] = http.Response(
      '',
      204,
    );
    await tester.tap(find.text('삭제').at(4));
    await tester.pumpAndSettle();
    await tester.enterText(deleteField(), '1234');
    var before = server.received.length;
    await tester.tap(deleteButton());
    await tester.pumpAndSettle();
    expect(server.received.sublist(before), [
      'POST /api/posts/203/comments/5/delete',
      commentsKey,
      '$commentsKey?cursor=20',
    ]);
    expect(find.text('댓글 더 보기'), findsOneWidget);

    // 2. 새 댓글은 맨 끝에 붙으니 끝까지 받아 보인다
    final saved = commentJson(46, content: '새 댓글');
    server.answerJson(writeKey, saved, status: 201);
    server.answerJson(
      '$commentsKey?cursor=40',
      commentPageJson([...range(41, 45), saved], totalCount: 46),
    );
    await fillWriteForm(tester);
    before = server.received.length;
    await tester.tap(find.text('댓글 남기기'));
    await tester.pumpAndSettle();
    expect(server.received.sublist(before), [
      writeKey,
      commentsKey,
      '$commentsKey?cursor=20',
      '$commentsKey?cursor=40',
    ]);
    expect(find.text('새 댓글'), findsOneWidget);
    expect(find.text('댓글 46개'), findsOneWidget);
    expect(find.text('댓글 더 보기'), findsNothing);
  });

  testWidgets('작은 화면에서 댓글을 달면 맨 아래로 내려 새 댓글과 비운 쓰기 칸이 보인다', (tester) async {
    final server = await showPost(
      tester,
      commentPageJson([commentJson(9)]),
      size: const Size(400, 800),
    );
    final list = find.byType(Scrollable).first;
    await tester.scrollUntilVisible(find.text('댓글 남기기'), 300, scrollable: list);
    // 그사이 다른 사람이 단 댓글 둘까지 함께 받아 목록이 길어진다
    final saved = commentJson(12, content: '새 댓글');
    server.answerJson(writeKey, saved, status: 201);
    server.answerJson(
      commentsKey,
      commentPageJson([
        commentJson(9),
        commentJson(10),
        commentJson(11),
        saved,
      ]),
    );

    await fillWriteForm(tester);
    await tester.tap(find.text('댓글 남기기'));
    await tester.pumpAndSettle();

    final position = tester.state<ScrollableState>(list).position;
    expect(position.pixels, position.maxScrollExtent);
    final newComment = tester.getRect(find.text('새 댓글'));
    expect(newComment.top, greaterThanOrEqualTo(kToolbarHeight));
    expect(newComment.bottom, lessThanOrEqualTo(800));
  });

  testWidgets('쓰던 댓글은 글을 맨 위로 올려 쓰기 칸이 화면 밖으로 나갔다 와도 남는다', (tester) async {
    // 낮은 화면: 맨 위에서는 댓글 칸이 미리 그려 두는 자리(250)보다 더 아래에 있다
    await showPost(
      tester,
      commentPageJson([commentJson(9)]),
      size: const Size(400, 300),
    );
    final list = find.byType(Scrollable).first;
    await tester.scrollUntilVisible(find.text('댓글 남기기'), 300, scrollable: list);
    await tester.enterText(writeField(2), '쓰다 만 댓글');
    // 키보드를 닫은 것처럼 초점을 내린다. 초점이 있는 입력 칸은 스스로 자리를 지켜서, 그대로 두면 이 테스트가 댓글 칸의 keepAlive를 보지 못한다
    FocusManager.instance.primaryFocus?.unfocus();
    await tester.pump();

    tester.state<ScrollableState>(list).position.jumpTo(0);
    await tester.pumpAndSettle();
    expect(find.byType(CommentWriteForm), findsNothing);

    await tester.scrollUntilVisible(find.text('댓글 남기기'), 300, scrollable: list);
    expect(textOf(tester, writeField(2)), '쓰다 만 댓글');
  });

  testWidgets('누르는 자리: 입력 칸, "답글"과 "삭제", 작은 단추까지 모두 48 이상 (펼친 칸 포함)', (
    tester,
  ) async {
    await showPost(
      tester,
      commentPageJson([
        commentJson(9, replies: [commentJson(10)]),
      ]),
    );
    await tester.tap(find.text('답글'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('삭제').first);
    await tester.pumpAndSettle();
    expect(find.byType(ReplyWriteForm), findsOneWidget);
    expect(find.byType(CommentDeleteForm), findsOneWidget);

    await expectLater(tester, meetsGuideline(androidTapTargetGuideline));
  });

  testWidgets('답글과 삭제도 막히기 전(같은 틀)에 두 번 눌러도 하나만 보낸다', (tester) async {
    final server = await showPost(
      tester,
      commentPageJson([commentJson(9), commentJson(10)]),
    );
    const replyKey = 'POST /api/posts/203/comments/9/replies';
    const deleteKey = 'POST /api/posts/203/comments/10/delete';
    final replyAnswer = Completer<http.Response>();
    final deleteAnswer = Completer<http.Response>();
    server.held[replyKey] = replyAnswer.future;
    server.held[deleteKey] = deleteAnswer.future;

    await tester.tap(find.text('답글').first);
    await tester.pumpAndSettle();
    await tester.enterText(replyField(0), '답글러');
    await tester.enterText(replyField(1), '5678');
    await tester.enterText(replyField(2), '저도요');
    await tester.tap(find.text('답글 남기기'));
    await tester.tap(find.text('답글 남기기'));
    await tester.pump();
    expect(find.text('남기는 중…'), findsOneWidget);

    // 10번 댓글의 "삭제" (9번 댓글의 칸이 열려 있어도 "삭제" 글자는 댓글마다 하나)
    await tester.tap(find.text('삭제').at(1));
    await tester.pumpAndSettle();
    await tester.enterText(deleteField(), '1234');
    await tester.tap(deleteButton());
    await tester.tap(deleteButton());
    await tester.pump();

    expect(server.received.where((key) => key == replyKey), hasLength(1));
    expect(server.received.where((key) => key == deleteKey), hasLength(1));
    replyAnswer.complete(jsonResponse(commentJson(13), status: 201));
    deleteAnswer.complete(http.Response('', 204));
    await tester.pumpAndSettle();
  });

  testWidgets(
    '비밀번호 칸은 쓴 글자를 가리고, 칸마다 웹의 maxlength와 같은 한도 (닉네임과 비밀번호 20, 내용 500)',
    (tester) async {
      await showPost(tester, commentPageJson([commentJson(9)]));
      await tester.tap(find.text('답글'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('삭제').first);
      await tester.pumpAndSettle();
      TextField field(Finder finder) => tester.widget<TextField>(finder);

      for (final fieldAt in [writeField, replyField]) {
        expect(
          [for (var i = 0; i < 3; i++) field(fieldAt(i)).obscureText],
          [false, true, false],
        );
        expect(
          [for (var i = 0; i < 3; i++) field(fieldAt(i)).maxLength],
          [20, 20, 500],
        );
      }
      expect(field(deleteField()).obscureText, isTrue);
      expect(field(deleteField()).maxLength, 20);
    },
  );

  testWidgets('답을 받지 못하면(끊긴 연결) 남았는지 모른다고 알리고, 쓴 것은 두고 목록을 다시 받아 남았는지 보이게 한다', (
    tester,
  ) async {
    final server = await showPost(tester, commentPageJson([commentJson(9)]));
    final answer = Completer<http.Response>();
    server.held[writeKey] = answer.future;
    // 서버에는 남았다: 다시 받은 목록에 보인다
    server.answerJson(
      commentsKey,
      commentPageJson([commentJson(9), commentJson(12, content: '서버에 남은 댓글')]),
    );
    await fillWriteForm(tester);
    await tester.tap(find.text('댓글 남기기'));
    await tester.pump();
    answer.completeError(http.ClientException('끊김'));
    await tester.pumpAndSettle();

    expect(
      find.text('답을 받지 못해 댓글이 남았는지 알 수 없어요. 위 목록에 없으면 다시 남겨 주세요.'),
      findsOneWidget,
    );
    expect(find.text('댓글을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.'), findsNothing);
    expect(textOf(tester, writeField(2)), '맛있겠다');
    expect(find.text('서버에 남은 댓글'), findsOneWidget);
    expect(find.text('댓글 2개'), findsOneWidget);
    expect(server.received.where((key) => key == commentsKey), hasLength(2));

    // 답글도 같다
    const replyKey = 'POST /api/posts/203/comments/9/replies';
    final replyAnswer = Completer<http.Response>();
    server.held[replyKey] = replyAnswer.future;
    await tester.tap(find.text('답글').first);
    await tester.pumpAndSettle();
    await tester.enterText(replyField(0), '답글러');
    await tester.enterText(replyField(1), '5678');
    await tester.enterText(replyField(2), '저도요');
    await tester.tap(find.text('답글 남기기'));
    await tester.pump();
    replyAnswer.completeError(http.ClientException('끊김'));
    await tester.pumpAndSettle();
    expect(
      find.text('답을 받지 못해 답글이 남았는지 알 수 없어요. 위 목록에 없으면 다시 남겨 주세요.'),
      findsOneWidget,
    );
    expect(textOf(tester, replyField(2)), '저도요');
    expect(server.received.where((key) => key == commentsKey), hasLength(3));
  });

  testWidgets('보이는 높이가 쓰기 칸보다 낮을 때 달지 못해도, 키보드를 내리고 첫 문구가 보이는 데까지 움직인다', (
    tester,
  ) async {
    // 아이폰 SE 크기에 글자를 2배로 키우고 키보드(아래 300)가 올라온 화면
    // 글 목록이 보이는 높이(667 - 56 - 300 = 311)보다 쓰기 칸이 길어, 단추를 보면 맨 위의 닉네임 칸은 화면 밖이다
    tester.platformDispatcher.textScaleFactorTestValue = 2;
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    final server = await showPost(
      tester,
      commentPageJson([commentJson(9)]),
      size: const Size(375, 667),
    );
    final list = find.byType(Scrollable).first;
    await tester.scrollUntilVisible(find.text('댓글 남기기'), 200, scrollable: list);
    await fillWriteForm(tester);
    tester.view.viewInsets = const FakeViewPadding(bottom: 300);
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(find.text('댓글 남기기'), 200, scrollable: list);
    // 내린 자리로 다시 그린다 (그려야 단추를 누를 자리가 맞다)
    await tester.pump();
    // 서버가 닉네임을 막는다 (회원이 쓰는 닉네임): 문구는 쓰기 칸의 맨 위, 지금 화면 위로 밀려난 자리에 생긴다
    server.answerJson(
      writeKey,
      fieldErrorJson({'nickname': '회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.'}),
      status: 400,
    );
    expect(tester.getBottomLeft(writeField(0)).dy, lessThan(kToolbarHeight));

    await tester.tap(find.text('댓글 남기기'));
    await tester.pumpAndSettle();

    final message = tester.getRect(find.text('회원이 쓰는 닉네임이에요. 다른 닉네임을 써 주세요.'));
    expect(message.top, greaterThanOrEqualTo(kToolbarHeight));
    expect(message.bottom, lessThanOrEqualTo(667 - 300));
    // 키보드를 내렸다 (입력 칸의 초점을 뺐다)
    expect(tester.testTextInput.isVisible, isFalse);
  });

  testWidgets('당겨서 새로 고쳐 위의 메모가 없어져도 쓰던 댓글이 남는다 (댓글 칸을 자리가 아니라 키로 찾는다)', (
    tester,
  ) async {
    final server = await showPost(tester, commentPageJson([commentJson(9)]));
    expect(find.text('저녁에 굴찜'), findsOneWidget);
    await tester.enterText(writeField(2), '쓰다 만 댓글');
    FocusManager.instance.primaryFocus?.unfocus();
    await tester.pump();

    server.answerJson(
      'GET /api/posts/203',
      confirmedPostJson()..['memo'] = null,
    );
    await tester.fling(find.byType(ListView), const Offset(0, 1500), 1000);
    await tester.pumpAndSettle();

    expect(find.text('저녁에 굴찜'), findsNothing);
    expect(
      server.received.where((key) => key == 'GET /api/posts/203'),
      hasLength(2),
    );
    expect(textOf(tester, writeField(2)), '쓰다 만 댓글');
  });

  testWidgets('아이폰에서 위 상태 막대를 누르면 글 상세가 맨 위로 간다 (글 목록이 화면의 기본 스크롤을 쓴다)', (
    tester,
  ) async {
    // 상태 막대 자리(위 47)가 있어야 Scaffold가 맨 앞의 화면인지 보고 알림을 받는다
    tester.view.padding = const FakeViewPadding(top: 47);
    await showPost(
      tester,
      commentPageJson([commentJson(9)]),
      size: const Size(400, 800),
    );
    final list = find.byType(Scrollable).first;
    await tester.scrollUntilVisible(find.text('댓글 남기기'), 300, scrollable: list);
    final position = tester.state<ScrollableState>(list).position;
    expect(position.pixels, greaterThan(0));

    // 아이폰은 상태 막대를 누르면 화면 누름이 아니라 시스템 알림(handleScrollToTop)을 보낸다. 그 알림을 흉내 낸다
    await tester.binding.defaultBinaryMessenger.handlePlatformMessage(
      SystemChannels.statusBar.name,
      SystemChannels.statusBar.codec.encodeMethodCall(
        const MethodCall('handleScrollToTop'),
      ),
      (_) {},
    );
    await tester.pumpAndSettle();
    expect(position.pixels, 0);
  }, variant: TargetPlatformVariant.only(TargetPlatform.iOS));
}
