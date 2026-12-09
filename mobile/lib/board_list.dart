import 'package:material_ui/material_ui.dart';

import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'styles.dart';

// 공지와 피드백 게시판이 함께 쓰는 목록 틀과 줄 조각 (JM-134)

// 목록 한 쪽: 받은 줄과 전체 쪽 수 (서버의 notices 또는 feedbacks, totalPages)
class BoardChunk<T> {
  BoardChunk(this.items, this.totalPages);

  final List<T> items;
  final int totalPages;
}

// 쪽마다 받아 아래로 이어 붙이는 게시판 목록 (JM-134). 웹은 쪽 번호 줄(1 2 3 다음)로 넘기고, 앱은 피드처럼 이어 붙인다
// 아래로 내리면 다음 쪽을 받아 붙이고, 위에서 당기면 1쪽부터 다시 받는다. 마지막 쪽(totalPages)까지 받으면 그만 받는다
// 다음 쪽을 받기 전에 새 글이 올라오면 앞 쪽의 글이 밀려 다음 쪽에 또 오므로, 이미 받은 번호는 걸러 낸다 (피드와 같다)
class BoardList<T> extends StatefulWidget {
  const BoardList({
    super.key,
    required this.fetch,
    required this.idOf,
    required this.rowBuilder,
    required this.emptyText,
    required this.failText,
    this.header,
  });

  // page번째 쪽을 받는다 (1부터)
  final Future<BoardChunk<T>> Function(int page) fetch;
  // 줄의 번호 (이미 받은 줄을 거르는 데 쓴다)
  final int Function(T item) idOf;
  // 줄 하나를 그린다
  final Widget Function(BuildContext context, T item) rowBuilder;
  // 줄이 하나도 없을 때의 안내 (웹과 같은 글)
  final String emptyText;
  // 첫 쪽을 받지 못했을 때의 안내
  final String failText;
  // 목록 맨 위에 놓을 것 (피드백 목록의 안내 글). 없으면 null
  final Widget? header;

  @override
  State<BoardList<T>> createState() => BoardListState<T>();
}

// 밖에서 reload()를 부를 수 있게 이름을 드러낸다 (피드백을 남기거나 지운 뒤 목록을 1쪽부터 다시 받는다)
class BoardListState<T> extends State<BoardList<T>> {
  // 화면에 보이는 줄 (받은 순서 = 새 글부터)
  final List<T> _items = [];
  // 이미 받은 줄 번호
  final Set<int> _knownIds = {};
  // 다음에 받을 쪽 번호
  int _nextPage = 1;
  // 다음 쪽을 받는 중인지 (같은 쪽을 두 번 받지 않게)
  bool _loading = false;
  // 위에서 당겨 1쪽부터 다시 받는 중인지 (그동안 다음 쪽은 받지 않는다)
  bool _refreshing = false;
  // 마지막 쪽까지 받아서 더 받을 줄이 없는지
  bool _ended = false;
  // 마지막으로 다음 쪽을 받다가 난 오류
  Object? _error;
  // 새로 받을 때마다 1씩 오르는 번호. 그 전에 보낸 요청의 답이 늦게 오면 번호가 달라서 버린다 (피드와 같다)
  int _generation = 0;
  // 목록이 얼마나 내려갔는지 알려 준다. 끝에 가까워지면 다음 쪽을 받는다
  final ScrollController _scroll = ScrollController();

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_loadMoreIfNeeded);
    _loadMore();
  }

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  // 1쪽부터 다시 받아 목록을 바꾸고 맨 위로 간다 (웹도 남기면 그 글로, 지우면 목록의 1쪽으로 간다)
  // 피드백을 남기거나 지운 뒤에 목록이 부른다. 그때는 다른 화면이 목록을 덮고 있다.
  // 받는 동안과 받지 못했을 때는 보던 줄을 그대로 둔다 (JM-134 검토): 남기다 연결이 끊겼을 때 목록까지 비면
  // 돌아와서 받아 둔 줄과 내려 본 자리를 잃는다. 받지 못한 것은 알리지 않는다 (덮은 화면 위에 뜨므로. 돌아와서 당기면 된다)
  void reload() {
    if (!mounted) {
      return;
    }
    _replaceFromFirstPage(byUser: false);
  }

  // 아래에 남은 길이가 800보다 짧으면 다음 쪽을 받는다 (오류가 난 뒤에는 [다시 시도]를 누를 때까지 받지 않는다)
  void _loadMoreIfNeeded() {
    if (_error != null || !_scroll.hasClients) {
      return;
    }
    if (_scroll.position.extentAfter < 800) {
      _loadMore();
    }
  }

  // 다음 쪽을 받아 이미 받은 줄을 빼고 뒤에 붙인다
  Future<void> _loadMore() async {
    if (_loading || _refreshing || _ended) {
      return;
    }
    final generation = _generation;
    final page = _nextPage;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      // 1. 다음 쪽을 받는다
      final chunk = await widget.fetch(page);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        // 2. 처음 보는 줄만 뒤에 붙인다
        _addNew(chunk.items);
        _nextPage = page + 1;
        _loading = false;
        // 3. 마지막 쪽이면 그만 받는다 (빈 쪽은 마지막 쪽 뒤의 번호다)
        _ended = chunk.items.isEmpty || page >= chunk.totalPages;
      });
      // 4. 받은 줄이 화면을 다 채우지 못했으면 다음 쪽을 더 받는다 (다 그린 뒤에 남은 길이를 본다)
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
    } catch (error) {
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _error = error;
        _loading = false;
      });
    }
  }

  // 위에서 당기면 1쪽부터 다시 받아 목록을 바꾼다. 받지 못하면 보던 목록을 그대로 두고 알린다 (피드와 같다)
  Future<void> _refresh() {
    return _replaceFromFirstPage(byUser: true);
  }

  // 1쪽을 받아 받은 줄을 모두 바꾼다. 받기 전까지와 받지 못했을 때는 보던 줄을 그대로 둔다
  // byUser: 위에서 당겨 부른 것인지. 그렇다면 받지 못한 것을 알리고, 아니면(reload) 다 바꾼 뒤 맨 위로 간다
  Future<void> _replaceFromFirstPage({required bool byUser}) async {
    _generation++;
    final generation = _generation;
    // 받는 중이던 다음 쪽의 답은 번호가 달라져 버려지므로, 받는 중 표시를 여기서 내린다
    // 받은 줄이 없으면(첫 쪽을 받지 못한 화면) 오류를 지워 도는 표시를 보인다
    setState(() {
      _refreshing = true;
      _loading = false;
      if (_items.isEmpty) {
        _error = null;
      }
    });
    try {
      final chunk = await widget.fetch(1);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _items.clear();
        _knownIds.clear();
        _addNew(chunk.items);
        _nextPage = 2;
        _ended = chunk.items.isEmpty || chunk.totalPages <= 1;
        _error = null;
        _refreshing = false;
      });
      if (!byUser && _scroll.hasClients) {
        _scroll.jumpTo(0);
      }
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
    } catch (error) {
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _refreshing = false;
        // 보던 줄이 없으면 받지 못한 화면 ([다시 시도])
        if (_items.isEmpty) {
          _error = error;
        }
      });
      // 새로 고치는 동안 버린 다음 쪽이 있으면 다시 받는다 (목록이 짧아 내릴 수 없을 때 멈춰 있지 않게)
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
      // 당기고 나서 다른 탭으로 갔으면 알리지 않는다: 알림은 탭 막대의 화면 아래에 떠서 다른 탭 위에 보인다 (JM-134 검토)
      if (byUser && Visibility.of(context)) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
        );
      }
    }
  }

  // 이미 받은 번호의 줄은 건너뛴다
  void _addNew(List<T> items) {
    for (final item in items) {
      if (_knownIds.add(widget.idOf(item))) {
        _items.add(item);
      }
    }
  }

  // 오류를 지우고 다음 쪽을 다시 받는다
  void _retry() {
    setState(() {
      _error = null;
    });
    _loadMore();
  }

  @override
  Widget build(BuildContext context) {
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView.builder(
        controller: _scroll,
        // 줄이 적어 화면이 차지 않아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 0, 16, 32),
        // 맨 위 칸(안내 글 자리), 줄들, 맨 아래 칸
        itemCount: _items.length + 2,
        itemBuilder: (context, index) {
          if (index == 0) {
            return widget.header ?? const SizedBox.shrink();
          } else if (index == _items.length + 1) {
            return _buildFooter();
          } else {
            return widget.rowBuilder(context, _items[index - 1]);
          }
        },
      ),
    );
  }

  // 받는 중이면 도는 표시, 받지 못했으면 [다시 시도], 줄이 없으면 안내 (피드와 같은 차례)
  Widget _buildFooter() {
    if (_items.isEmpty && _error == null && !_ended) {
      // 1. 첫 쪽을 받는 중
      return const Padding(
        padding: EdgeInsets.only(top: 120),
        child: Center(child: CircularProgressIndicator()),
      );
    } else if (_items.isEmpty && _error != null) {
      // 2. 첫 쪽을 받지 못함
      return Padding(
        padding: const EdgeInsets.only(top: 80),
        child: MessageView(text: widget.failText, onRetry: _retry),
      );
    } else if (_loading) {
      return const Padding(
        padding: EdgeInsets.all(16),
        child: Center(
          child: SizedBox(
            width: 24,
            height: 24,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
        ),
      );
    } else if (_error != null) {
      return Column(
        children: [
          const SizedBox(height: 12),
          const Text(
            '더 불러오지 못했어요.',
            style: TextStyle(fontSize: 13.6, color: AppColors.gray),
          ),
          TextButton(onPressed: _retry, child: const Text('다시 시도')),
        ],
      );
    } else if (_ended && _items.isEmpty) {
      // 3. 줄이 없음 (웹과 같은 글)
      return Padding(
        padding: const EdgeInsets.only(top: 80),
        child: Center(
          child: Text(
            widget.emptyText,
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 15, color: AppColors.gray),
          ),
        ),
      );
    } else if (_ended) {
      return const SizedBox.shrink();
    } else {
      return const SizedBox(height: 56);
    }
  }
}

// 목록 맨 왼쪽의 글 번호 (웹의 .list-no: 흐린 회색, 오른쪽 맞춤, 숫자 폭이 같은 글꼴)
// 칸 폭은 웹의 휴대폰 화면과 같은 1.8em(약 26). 번호가 길면 칸이 넓어진다
class ListNumber extends StatelessWidget {
  const ListNumber(this.number, {super.key});

  final int number;

  @override
  Widget build(BuildContext context) {
    return ConstrainedBox(
      constraints: BoxConstraints(
        minWidth: MediaQuery.textScalerOf(context).scale(26),
      ),
      child: Text(
        '$number',
        textAlign: TextAlign.right,
        style: const TextStyle(
          fontSize: 14.4,
          color: AppColors.faded,
          fontFeatures: tabularFigures,
        ),
      ),
    );
  }
}

// 줄 아래의 옅은 선 (웹의 border-bottom: 1px solid #eee). onTap이 있으면 줄 전체를 누를 수 있다
class BoardRowFrame extends StatelessWidget {
  const BoardRowFrame({super.key, required this.child, this.onTap});

  final Widget child;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final tap = onTap;
    return DecoratedBox(
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.line)),
      ),
      child: tap == null ? child : InkWell(onTap: tap, child: child),
    );
  }
}

// 지운 글의 자리에 놓는 흐린 안내 글 (웹의 .list-deleted)
class DeletedText extends StatelessWidget {
  const DeletedText(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Text(
      text,
      style: const TextStyle(fontSize: 16, color: AppColors.faded),
    );
  }
}

// 피드백 처리 상태 배지 (웹의 .badge: 둥근 알약, 안쪽 위아래 2와 양옆 8, 글자 12 굵게)
// 색은 상태 이름(progress)으로 고르고, 글자는 서버가 보낸 것 그대로 쓴다 (웹의 배지와 같은 글자)
// 모르는 이름이 오면(서버에 새 상태가 생기면) 접수와 같은 회색이다
class ProgressBadge extends StatelessWidget {
  const ProgressBadge({super.key, required this.progress, required this.label});

  final String progress;
  final String label;

  @override
  Widget build(BuildContext context) {
    final (background, color) = switch (progress) {
      'IN_PROGRESS' => (AppColors.inProgressBack, AppColors.inProgressText),
      'DONE' => (AppColors.doneBack, AppColors.doneText),
      'ON_HOLD' => (AppColors.onHoldBack, AppColors.onHoldText),
      _ => (AppColors.receivedBack, AppColors.receivedText),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(999),
      ),
      child: Text(
        label,
        style: TextStyle(
          fontSize: 12,
          fontWeight: FontWeight.w600,
          color: color,
        ),
      ),
    );
  }
}

// 닉네임(굵게)과 시각을 한 줄에 (웹의 .meta: #666, 14.4, 사이 6). 길어 한 줄에 다 들어가지 않으면 시각이 다음 줄로 간다
// 피드백 목록과 상세, 운영자 답변 상자가 함께 쓴다 (답변 상자는 닉네임 자리에 "운영자 답변")
class BoardMeta extends StatelessWidget {
  const BoardMeta({super.key, required this.name, required this.createdAt});

  final String name;
  final DateTime createdAt;

  @override
  Widget build(BuildContext context) {
    return Wrap(
      spacing: 6,
      children: [
        Text(
          name,
          style: const TextStyle(
            fontSize: 14.4,
            fontWeight: FontWeight.w700,
            color: AppColors.gray,
          ),
        ),
        Text(
          formatDetailTime(createdAt),
          style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
        ),
      ],
    );
  }
}

// 공지 목록의 한 줄 (웹의 휴대폰 모양: 번호, [분류] 제목, 오른쪽에 조회수와 날짜를 위아래로, 안쪽 위아래 14와 양옆 4)
// 줄 전체를 누르면 상세로 간다 (웹은 줄 전체가 링크). 지운 공지의 자리는 번호와 흐린 안내 글만 있고 누를 수 없다
// 제목은 웹처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keep-all)
class NoticeRow extends StatelessWidget {
  const NoticeRow({super.key, required this.notice, required this.onTap});

  final NoticeSummary notice;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final date = notice.date;
    return BoardRowFrame(
      onTap: notice.deleted ? null : onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 14, horizontal: 4),
        child: Row(
          children: [
            ListNumber(notice.id),
            const SizedBox(width: 12),
            if (notice.deleted)
              const Expanded(child: DeletedText('삭제된 공지입니다.'))
            else ...[
              Expanded(
                child: Text(
                  keepWords('[${notice.category}] ${notice.title}'),
                  style: const TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w600,
                    color: AppColors.text,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              // 조회수와 날짜 (웹의 .notice-meta: 오른쪽 맞춤, 사이 2, #999, 12.8)
              Column(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Text(
                    '조회 ${formatNumber(notice.views.toDouble())}',
                    style: const TextStyle(
                      fontSize: 12.8,
                      color: AppColors.faded,
                    ),
                  ),
                  const SizedBox(height: 2),
                  if (date != null)
                    Text(
                      formatNoticeDate(date),
                      style: const TextStyle(
                        fontSize: 12.8,
                        color: AppColors.faded,
                      ),
                    ),
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }
}

// 피드백 목록의 한 줄 (웹의 휴대폰 모양: 번호, 처리 상태 배지와 제목(굵게)과 "답변 있음", 그 아래에 닉네임과 시각)
// 번호와 제목 첫 줄의 글자 밑선을 맞춘다 (웹의 align-items: baseline). 안쪽 위아래 12, 번호와 내용 사이 10
// 줄 전체를 누르면 상세로 간다. 지운 피드백의 자리는 번호와 흐린 안내 글만 있고 누를 수 없다
class FeedbackRow extends StatelessWidget {
  const FeedbackRow({super.key, required this.feedback, required this.onTap});

  final FeedbackSummary feedback;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return BoardRowFrame(
      onTap: feedback.deleted ? null : onTap,
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 12),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.baseline,
          textBaseline: TextBaseline.alphabetic,
          children: [
            ListNumber(feedback.id),
            const SizedBox(width: 10),
            Expanded(child: _main()),
          ],
        ),
      ),
    );
  }

  Widget _main() {
    final createdAt = feedback.createdAt;
    if (feedback.deleted || createdAt == null) {
      return const DeletedText('삭제된 피드백입니다.');
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        // 배지, 제목, "답변 있음"을 한 문단으로 (제목이 길면 배지 뒤에서 이어져 다음 줄로 간다)
        Text.rich(
          TextSpan(
            children: [
              WidgetSpan(
                alignment: PlaceholderAlignment.middle,
                child: Padding(
                  padding: const EdgeInsets.only(right: 6),
                  child: ProgressBadge(
                    progress: feedback.progress ?? '',
                    label: feedback.progressLabel ?? '',
                  ),
                ),
              ),
              TextSpan(
                text: feedback.title,
                style: const TextStyle(fontWeight: FontWeight.w600),
              ),
              // 운영자 답변이 달린 글 (웹의 .reply-mark: 앞 6, 초록, 12.8)
              if (feedback.hasReply)
                const WidgetSpan(
                  alignment: PlaceholderAlignment.baseline,
                  baseline: TextBaseline.alphabetic,
                  child: Padding(
                    padding: EdgeInsets.only(left: 6),
                    child: Text(
                      '답변 있음',
                      style: TextStyle(fontSize: 12.8, color: AppColors.green),
                    ),
                  ),
                ),
            ],
          ),
          style: const TextStyle(fontSize: 16, color: AppColors.text),
        ),
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: BoardMeta(name: feedback.nickname ?? '', createdAt: createdAt),
        ),
      ],
    );
  }
}
