import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/board_list.dart';
import 'package:material_ui/material_ui.dart';

// 공지와 피드백이 함께 쓰는 목록 틀(BoardList)의 받기 순서를 본다 (JM-134 검토)
// 줄은 번호 하나뿐인 가짜 줄이고, 쪽마다의 답은 테스트가 정한 때에 돌려준다
void main() {
  // 큰 번호부터 count개의 번호 (예: rows(40, 20) = 40, 39, ..., 21)
  List<int> rows(int from, int count) {
    return [for (var i = 0; i < count; i++) from - i];
  }

  testWidgets('다음 쪽을 받는 중에 1쪽부터 다시 받으면, 늦게 온 그 쪽의 답은 버리고 그 쪽을 다시 받는다', (
    tester,
  ) async {
    final fetcher = _Fetcher();
    // 1쪽은 바로 답하고, 2쪽은 두 번 다 붙잡아 둔다 (다시 받기 전의 것과 뒤의 것)
    fetcher.answers[1] = BoardChunk(rows(40, 20), 2);
    final oldPage2 = fetcher.hold(2);
    final list = await _showList(tester, fetcher);
    expect(fetcher.calls, [1, 2]);
    expect(find.text('줄 40'), findsOneWidget);

    // 1. 새 글(41)이 올라온 뒤 1쪽부터 다시 받는다. 받은 1쪽 다음에 2쪽을 다시 받는다
    fetcher.answers[1] = BoardChunk(rows(41, 20), 2);
    final newPage2 = fetcher.hold(2);
    list.currentState!.reload();
    await tester.pump();
    await tester.pump();
    expect(fetcher.calls, [1, 2, 1, 2]);
    expect(find.text('줄 41'), findsOneWidget);

    // 2. 다시 받기 전에 보낸 2쪽의 답이 늦게 온다: 버린다 (붙이면 그 쪽의 1번이 생기고 새 2쪽을 건너뛴다)
    //    새 2쪽을 받는 중이라 도는 표시가 돌고 있어, 다 끝나기를 기다리지 않고 화면을 몇 번만 넘긴다
    oldPage2.complete(BoardChunk(rows(20, 20), 2));
    await tester.pump();
    await tester.pump();
    expect(find.text('줄 1'), findsNothing);
    expect(find.text('줄 22'), findsOneWidget);

    // 3. 새로 보낸 2쪽의 답은 붙인다 (이미 받은 22는 거른다)
    newPage2.complete(BoardChunk(rows(22, 21), 2));
    await tester.pumpAndSettle();
    expect(find.text('줄 2'), findsOneWidget);
    expect(find.text('줄 22'), findsOneWidget);
    expect(find.text('줄 1'), findsNothing);
    expect(fetcher.calls, [1, 2, 1, 2]);
  });

  testWidgets('다음 쪽을 받지 못하면 "더 불러오지 못했어요."와 [다시 시도]. 그 뒤에는 내려도 저절로 받지 않는다', (
    tester,
  ) async {
    final fetcher = _Fetcher();
    fetcher.answers[1] = BoardChunk(rows(40, 20), 2);
    fetcher.failures.add(2);
    await _showList(tester, fetcher);
    expect(fetcher.calls, [1, 2]);
    expect(find.text('더 불러오지 못했어요.'), findsOneWidget);
    expect(find.text('다시 시도'), findsOneWidget);
    // 받아 둔 줄은 그대로
    expect(find.text('줄 40'), findsOneWidget);

    // 내려도 다시 받지 않는다 (같은 실패를 끝없이 되풀이하지 않게)
    await tester.drag(find.byType(ListView), const Offset(0, -300));
    await tester.pumpAndSettle();
    expect(fetcher.calls, [1, 2]);

    // [다시 시도]를 누르면 그 쪽을 다시 받아 붙인다
    fetcher.failures.clear();
    fetcher.answers[2] = BoardChunk(rows(20, 20), 2);
    await tester.ensureVisible(find.text('다시 시도'));
    await tester.tap(find.text('다시 시도'));
    await tester.pumpAndSettle();
    expect(fetcher.calls, [1, 2, 2]);
    expect(find.text('더 불러오지 못했어요.'), findsNothing);
    expect(find.text('줄 1'), findsOneWidget);
  });

  testWidgets('다시 받기(reload)가 실패하면 보던 줄을 그대로 두고 알리지 않는다. 당겨서 새로 고치다 실패하면 알린다', (
    tester,
  ) async {
    const failed = '새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.';
    final fetcher = _Fetcher();
    fetcher.answers[1] = BoardChunk(rows(3, 3), 1);
    final list = await _showList(tester, fetcher);
    expect(find.text('줄 3'), findsOneWidget);

    // 1. 다른 화면(쓰기, 상세)이 부른 다시 받기: 받는 동안에도, 받지 못해도 보던 줄 그대로 (도는 표시나 안내 화면으로 바꾸지 않는다)
    final reloaded = fetcher.hold(1);
    list.currentState!.reload();
    await tester.pump();
    expect(find.text('줄 3'), findsOneWidget);
    expect(find.byType(CircularProgressIndicator), findsNothing);
    reloaded.completeError(Exception('끊김'));
    await tester.pumpAndSettle();
    expect(find.text('줄 3'), findsOneWidget);
    expect(find.text('목록을 받지 못했어요.'), findsNothing);
    expect(find.text(failed), findsNothing);

    // 2. 위에서 당겨 새로 고치다 실패: 보던 줄 그대로 두고 알린다
    fetcher.failures.add(1);
    final refreshed = tester
        .state<RefreshIndicatorState>(find.byType(RefreshIndicator))
        .show();
    await tester.pumpAndSettle();
    await refreshed;
    expect(find.text('줄 3'), findsOneWidget);
    expect(find.text(failed), findsOneWidget);
  });

  testWidgets('첫 쪽을 받지 못한 화면에서 다시 받기가 되면 줄을 보이고, 또 못 받으면 [다시 시도] 화면 그대로', (
    tester,
  ) async {
    final fetcher = _Fetcher();
    fetcher.failures.add(1);
    final list = await _showList(tester, fetcher);
    expect(find.text('목록을 받지 못했어요.'), findsOneWidget);

    list.currentState!.reload();
    await tester.pumpAndSettle();
    expect(find.text('목록을 받지 못했어요.'), findsOneWidget);

    fetcher.failures.clear();
    fetcher.answers[1] = BoardChunk(rows(2, 2), 1);
    list.currentState!.reload();
    await tester.pumpAndSettle();
    expect(find.text('줄 2'), findsOneWidget);
    expect(find.text('목록을 받지 못했어요.'), findsNothing);
  });
}

// 쪽마다의 답을 정해 두는 가짜 받기. 부른 쪽 번호를 순서대로 적는다
class _Fetcher {
  // 부른 쪽 번호 (부른 순서)
  final List<int> calls = [];
  // 쪽마다의 답
  final Map<int, BoardChunk<int>> answers = {};
  // 실패할 쪽 번호
  final Set<int> failures = {};
  // 붙잡아 둔 답 (쪽마다 차례로 쓴다)
  final Map<int, List<Completer<BoardChunk<int>>>> _held = {};

  // 그 쪽의 다음 요청을 붙잡아 둔다. 돌려준 Completer로 원하는 때에 답한다
  Completer<BoardChunk<int>> hold(int page) {
    final completer = Completer<BoardChunk<int>>();
    _held.putIfAbsent(page, () => []).add(completer);
    return completer;
  }

  Future<BoardChunk<int>> call(int page) {
    calls.add(page);
    final waiting = _held[page];
    if (waiting != null && waiting.isNotEmpty) {
      return waiting.removeAt(0).future;
    }
    if (failures.contains(page)) {
      return Future.error(Exception('$page쪽을 받지 못함'));
    }
    return Future.value(answers[page] ?? BoardChunk(<int>[], 0));
  }
}

// 가짜 받기로 목록 틀을 그리고 첫 답을 기다린다. 줄은 높이 20이라 한 쪽(20줄)이 화면을 다 채우지 못해 다음 쪽을 저절로 받는다
// 붙잡아 둔 쪽이 있으면 도는 표시가 계속 돌아서, 다 끝나기를 기다리지 않고 화면을 몇 번만 넘긴다
Future<GlobalKey<BoardListState<int>>> _showList(
  WidgetTester tester,
  _Fetcher fetcher,
) async {
  final key = GlobalKey<BoardListState<int>>();
  tester.view.physicalSize = const Size(800, 1200);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(
    MaterialApp(
      home: Scaffold(
        body: BoardList<int>(
          key: key,
          fetch: fetcher.call,
          idOf: (number) => number,
          rowBuilder: (context, number) =>
              SizedBox(height: 20, child: Text('줄 $number')),
          emptyText: '줄이 없어요.',
          failText: '목록을 받지 못했어요.',
        ),
      ),
    ),
  );
  for (var i = 0; i < 5; i++) {
    await tester.pump();
  }
  return key;
}
