import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'board_list.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'styles.dart';

// 공지 목록 (JM-134). 아래 탭 막대의 "공지" 탭이다. 웹의 공지 목록(notice/list.jsp)과 같은 줄, 같은 순서다
// 웹은 쪽 번호 줄로 넘기고, 앱은 아래로 내리면 다음 쪽을 이어 붙인다 (BoardList)
class NoticeListPage extends StatelessWidget {
  const NoticeListPage({super.key, required this.api});

  final ApiClient api;

  // 한 쪽을 받아 목록 틀에 넘긴다
  Future<BoardChunk<NoticeSummary>> _fetch(int page) async {
    final result = await api.fetchNotices(page);
    return BoardChunk(result.notices, result.totalPages);
  }

  // 줄을 누르면 공지 상세로 간다
  void _open(BuildContext context, int id) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (context) => NoticeDetailPage(api: api, noticeId: id),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('공지')),
      body: BoardList<NoticeSummary>(
        fetch: _fetch,
        idOf: (notice) => notice.id,
        rowBuilder: (context, notice) =>
            NoticeRow(notice: notice, onTap: () => _open(context, notice.id)),
        emptyText: '아직 공지가 없어요.',
        failText: '공지를 불러오지 못했어요.',
      ),
    );
  }
}

// 공지 하나 (JM-134). 웹의 공지 상세(notice/detail.jsp)와 같은 차례다
// [분류] 제목, 날짜와 조회수 (아래에 옅은 선), 본문 (문단과 점 목록), [목록으로]
// 앱이 열어도 웹의 조회수는 오르지 않는다. 앱에서 연 것은 앱 조회 기록으로 따로 센다 (기획서 19.3절, 글과 같다)
class NoticeDetailPage extends StatefulWidget {
  const NoticeDetailPage({
    super.key,
    required this.api,
    required this.noticeId,
  });

  final ApiClient api;
  final int noticeId;

  @override
  State<NoticeDetailPage> createState() => _NoticeDetailPageState();
}

class _NoticeDetailPageState extends State<NoticeDetailPage> {
  // 받아 온 공지 (받기 전에는 null)
  NoticeDetail? _notice;
  // 받다가 난 오류
  Object? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  // 공지를 받아 그린다. 받지 못하면 안내 화면
  Future<void> _load() async {
    try {
      final notice = await widget.api.fetchNotice(widget.noticeId);
      if (!mounted) {
        return;
      }
      setState(() {
        _notice = notice;
        _error = null;
      });
      // 받았으면 앱 조회 기록을 보낸다. 기다리지 않는다 (실패해도 화면과 상관없다)
      // 공지 상세에는 새로 고침이 없어서, 받는 데 성공하는 것은 화면마다 한 번뿐이다 ([다시 시도]는 받지 못했을 때만 보인다)
      widget.api.sendNoticeAppView(widget.noticeId);
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _error = error;
      });
    }
  }

  // 오류를 지우고 다시 받는다 (받는 동안 도는 표시가 보인다)
  void _retry() {
    setState(() {
      _error = null;
    });
    _load();
  }

  @override
  Widget build(BuildContext context) {
    // 위 막대에는 뒤로 가기 화살표만 둔다 (웹의 "← 공지 목록")
    return Scaffold(appBar: AppBar(), body: _buildBody());
  }

  // 받는 중, 받지 못함, 공지 가운데 하나
  Widget _buildBody() {
    final notice = _notice;
    final error = _error;
    if (notice == null) {
      if (error is ApiException && error.notFound) {
        return const MessageView(text: '없는 공지이거나 지운 공지예요.');
      } else if (error != null) {
        return MessageView(text: '공지를 불러오지 못했어요.', onRetry: _retry);
      } else {
        return const Center(child: CircularProgressIndicator());
      }
    }
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
      children: [
        // 1. [분류] 제목 (웹의 h1: 20.8, 굵게, 줄 높이 1.4, 낱말 가운데에서 줄을 바꾸지 않는다)
        Text(
          keepWords('[${notice.category}] ${notice.title}'),
          style: const TextStyle(
            fontSize: 20.8,
            fontWeight: FontWeight.w700,
            height: 1.4,
            color: AppColors.text,
          ),
        ),
        // 2. 날짜와 조회수 (웹의 .notice-detail-meta: 위 10, #999, 13.6, 사이 14, 아래 16 띄우고 옅은 선)
        Container(
          margin: const EdgeInsets.only(top: 10),
          padding: const EdgeInsets.only(bottom: 16),
          decoration: const BoxDecoration(
            border: Border(bottom: BorderSide(color: AppColors.line)),
          ),
          child: Wrap(
            spacing: 14,
            children: [
              Text(
                formatNoticeDate(notice.date),
                style: const TextStyle(fontSize: 13.6, color: AppColors.faded),
              ),
              Text(
                '조회 ${formatNumber(notice.views.toDouble())}',
                style: const TextStyle(fontSize: 13.6, color: AppColors.faded),
              ),
            ],
          ),
        ),
        // 3. 본문 (웹의 .notice-body: 위 20, 줄 높이 1.7, 덩어리마다 아래 12)
        const SizedBox(height: 20),
        for (final block in notice.blocks)
          Padding(
            padding: const EdgeInsets.only(bottom: 12),
            child: block.isList
                ? _NoticeList(items: block.items)
                : Text(keepWords(block.text), style: _bodyStyle),
          ),
        // 4. [목록으로] (웹의 .notice-back: 흰 바탕에 회색 테두리, 위 24). 누르면 뒤로 간다
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: Align(
            alignment: Alignment.centerLeft,
            child: OutlinedButton(
              onPressed: () => Navigator.of(context).maybePop(),
              style: OutlinedButton.styleFrom(
                foregroundColor: AppColors.backText,
                side: const BorderSide(color: AppColors.backBorder),
                padding: const EdgeInsets.symmetric(
                  vertical: 8,
                  horizontal: 18,
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(8),
                ),
                textStyle: const TextStyle(fontSize: 16),
              ),
              child: const Text('목록으로'),
            ),
          ),
        ),
      ],
    );
  }
}

// 공지 본문의 글자 (웹의 .notice-body: 16, 줄 높이 1.7)
const TextStyle _bodyStyle = TextStyle(
  fontSize: 16,
  height: 1.7,
  color: AppColors.text,
);

// 공지 본문의 점 목록 (웹의 ul: 왼쪽 22 안에 점, 그 오른쪽에 글)
class _NoticeList extends StatelessWidget {
  const _NoticeList({required this.items});

  final List<String> items;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final item in items)
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const SizedBox(
                width: 22,
                child: Text(
                  '•',
                  textAlign: TextAlign.center,
                  style: _bodyStyle,
                ),
              ),
              Expanded(child: Text(keepWords(item), style: _bodyStyle)),
            ],
          ),
      ],
    );
  }
}
