import 'package:flutter/gestures.dart';
import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'my_posts_tab.dart';
import 'post_detail_page.dart';
import 'styles.dart';

// 마이페이지의 내 기록 (JM-140): 하루에 먹은 내 글을 끼니별로 묶고 칼로리와 탄단지를 더한다. 몸 정보가 있으면 권장량과 견준다
// 웹의 내 기록(member/my-days.jsp)과 같은 값(서버가 같은 계산으로 보낸다), 같은 차례, 같은 색이다
// 날짜는 하루씩 앞뒤로 옮긴다. 글을 누르면 글 상세를 열고, 돌아오면 그날을 다시 받는다 (상세에서 확정하거나 지웠을 수 있다)
class MyDaysTab extends StatefulWidget {
  const MyDaysTab({
    super.key,
    required this.api,
    required this.active,
    required this.onOpenBody,
  });

  final ApiClient api;
  // 이 탭이 보이는지: 아래 탭 막대의 마이페이지 탭이 보이고, 마이페이지 안에서 내 기록 탭을 골랐을 때 (JM-140 PR 전 검토)
  // 다시 보일 때마다 보던 날을 조용히 다시 받는다 (그사이 올린 글이 들어오고, 내 글에서 지우거나 확정한 글이 맞게)
  final bool active;
  // 몸 정보 안내 뒤의 링크(몸 정보 넣기, 몸 정보 고치기)를 눌렀을 때: 마이페이지의 몸 탭으로 옮긴다 (JM-144)
  final VoidCallback onOpenBody;

  @override
  State<MyDaysTab> createState() => _MyDaysTabState();
}

// 하루를 받는 까닭: 날짜를 옮김(받는 동안 위에 가는 막대, 받지 못하면 알림), 당겨서 새로 고침(받지 못하면 알림),
// 조용히 다시 받기(이 탭이나 글 상세에서 돌아옴. 막대도 알림도 없다)
enum _LoadKind { move, pull, quiet }

// AutomaticKeepAliveClientMixin: 마이페이지의 다른 탭을 보는 동안에도 보던 날을 남긴다
class _MyDaysTabState extends State<MyDaysTab>
    with AutomaticKeepAliveClientMixin {
  // 보이는 하루. 처음 받기 전에는 null
  MyDay? _day;
  // 처음 받다가 난 오류 (보던 날이 없을 때 화면 가운데에 안내와 [다시 시도])
  Object? _error;
  // 날짜를 옮기며 받는 중인지 (위에 가는 막대를 보인다)
  bool _moving = false;
  // 받을 때마다 1씩 오르는 번호. 앞서 보낸 요청의 답이 늦게 오면 버린다 (전날을 빠르게 두 번 눌렀을 때)
  int _generation = 0;
  // 다시 받을 날 (null이면 오늘): 날짜를 옮기기 시작하면 옮겨 갈 날, 받으면 받은 날(오늘이면 null), 받지 못하면 보던 날
  // 날짜를 옮기는 사이에 당기거나 탭으로 돌아와도 옮겨 가던 날을 받는다 (JM-140 PR 전 검토. 전에는 보던 날을 다시 받아 옮기기를 잃었다)
  // 오늘을 보고 있으면 null이라 오늘을 다시 묻는다 (그사이 새벽 5시가 지나 날이 바뀌었을 수 있다)
  String? _reloadDate;
  // 몸 정보 안내 뒤의 링크를 눌렀을 때 (글 안의 링크라 TextSpan에 단다. 화면을 닫을 때 버린다)
  late final TapGestureRecognizer _bodyTap = TapGestureRecognizer()
    ..onTap = _openBody;

  @override
  bool get wantKeepAlive => true;

  @override
  void initState() {
    super.initState();
    _load(null, _LoadKind.move);
  }

  @override
  void didUpdateWidget(MyDaysTab oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.active && !oldWidget.active) {
      _reload(_LoadKind.quiet);
    }
  }

  @override
  void dispose() {
    _bodyTap.dispose();
    super.dispose();
  }

  // 보던 날(옮기는 중이면 옮겨 가던 날)을 다시 받는다 (_reloadDate)
  Future<void> _reload(_LoadKind kind) {
    return _load(_reloadDate, kind);
  }

  // date의 하루를 받는다 (null이면 오늘). 받는 동안 보던 날은 그대로 둔다
  // 받지 못하면: 보던 날이 없으면 화면 가운데에 안내, 있으면 그대로 두고 알린다 (조용히 다시 받을 때는 알리지 않는다)
  Future<void> _load(String? date, _LoadKind kind) async {
    _generation++;
    final generation = _generation;
    _reloadDate = date;
    setState(() {
      _moving = kind == _LoadKind.move;
    });
    try {
      final day = await widget.api.fetchMyDay(date);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _day = day;
        _reloadDate = day.today ? null : day.day;
        _error = null;
        _moving = false;
      });
    } catch (error) {
      if (!mounted || generation != _generation) {
        return;
      }
      final shown = _day;
      _reloadDate = shown == null || shown.today ? null : shown.day;
      setState(() {
        _moving = false;
        if (shown == null) {
          _error = error;
        }
      });
      // 로그인이 끝났으면 마이페이지가 로그인 칸으로 바뀌며 알린다. 이 탭이 보이지 않으면 알리지 않는다 (다른 탭 위에 뜨지 않게)
      if (shown != null &&
          kind != _LoadKind.quiet &&
          !loginEnded(error) &&
          widget.active) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('내 기록을 불러오지 못했어요. 잠시 뒤에 다시 시도해 주세요.')),
        );
      }
    }
  }

  // 안내 화면의 [다시 시도]
  void _retry() {
    setState(() {
      _error = null;
    });
    _load(null, _LoadKind.move);
  }

  // 글 상세를 연다. 돌아오면 그날을 다시 받는다 (상세에서 확정하거나 지웠으면 합계가 바뀐다)
  Future<void> _open(int postId) async {
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (context) => PostDetailPage(api: widget.api, postId: postId),
      ),
    );
    if (mounted) {
      _reload(_LoadKind.quiet);
    }
  }

  // 몸 정보 안내 뒤의 링크: 마이페이지의 몸 탭으로 옮긴다 (JM-144. 전에는 앱 안의 브라우저로 웹의 몸 탭을 열었다)
  // 몸 탭에서 저장하거나 지운 뒤 이 탭으로 돌아오면, 다시 보일 때 받기(didUpdateWidget)가 바뀐 권장량을 받는다
  void _openBody() {
    widget.onOpenBody();
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final day = _day;
    if (day == null) {
      if (_error != null) {
        return MessageView(text: '내 기록을 불러오지 못했어요.', onRetry: _retry);
      } else {
        return const Center(child: CircularProgressIndicator());
      }
    }
    return Stack(
      children: [
        RefreshIndicator(
          onRefresh: () => _reload(_LoadKind.pull),
          child: ListView(
            // 내용이 짧아도 당겨서 새로 고칠 수 있게 한다
            physics: const AlwaysScrollableScrollPhysics(),
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 32),
            children: [
              // 1. 날짜 옮기기와 [오늘로]
              _dayNav(day),
              if (!day.today)
                Center(
                  child: _NavLink(
                    text: '오늘로',
                    fontSize: 13.6,
                    // 웹의 [오늘로]는 날짜 줄 밖의 보통 링크라 밑줄이 있다 (.day-today a)
                    underline: true,
                    onTap: () => _load(null, _LoadKind.move),
                  ),
                ),
              // 2. 그날 먹은 기록이 없으면 안내, 있으면 합계 상자와 끼니별 묶음
              if (day.meals.isEmpty)
                ..._emptyDay(day)
              else ...[
                _totalBox(day),
                for (final meal in day.meals) _mealSection(meal),
                // 웹의 끝 안내와 같은 글. 앱의 글 상세에도 "끼니와 날짜" 칸이 생겨서(JM-143) 웹의 글 화면으로 보내던 말을 뺐다
                // (JM-140에서는 앱에 그 칸이 없어 "웹의 글 화면에 있는"이라고 적었다)
                const Hint(
                  '끼니와 먹은 날은 글 화면의 "끼니와 날짜"에서 고쳐요. 여럿이 함께 먹은 상은 올릴 때 "AI가 낸 후보를 보고 내가 확정할게요"를 골라 내 몫의 양으로 확정해 주세요.',
                ),
              ],
            ],
          ),
        ),
        // 날짜를 옮기며 받는 동안 맨 위에 가는 막대
        if (_moving)
          const Positioned(
            top: 0,
            left: 0,
            right: 0,
            child: LinearProgressIndicator(minHeight: 2),
          ),
      ],
    );
  }

  // 날짜 옮기기: 왼쪽에 전날, 가운데에 보는 날, 오른쪽에 다음 날 (웹의 .day-nav)
  // 오늘이면 다음 날 자리를 흐리게 남긴다 (가운데 날짜가 옆으로 밀리지 않게)
  Widget _dayNav(MyDay day) {
    final next = day.nextDay;
    return Row(
      children: [
        _NavLink(
          text: '← 전날',
          onTap: () => _load(day.previousDay, _LoadKind.move),
        ),
        Expanded(
          child: Text(
            day.today ? '${day.dayLabel} 오늘' : day.dayLabel,
            textAlign: TextAlign.center,
            style: const TextStyle(
              fontSize: 16,
              fontWeight: FontWeight.w700,
              color: AppColors.text,
            ),
          ),
        ),
        _NavLink(
          text: '다음 날 →',
          onTap: next == null ? null : () => _load(next, _LoadKind.move),
        ),
      ],
    );
  }

  // 그날 먹은 기록이 없을 때: 안내, 권장량이 있으면 하루 권장량 한 줄, 몸 정보 안내
  List<Widget> _emptyDay(MyDay day) {
    final compare = day.compare;
    final comp = day.comp;
    return [
      const Padding(
        padding: EdgeInsets.symmetric(vertical: 48),
        child: Text(
          '이날 먹은 기록이 없어요.\n로그인한 채 사진을 올리면 먹은 날과 끼니로 여기에 모여요.',
          textAlign: TextAlign.center,
          style: TextStyle(fontSize: 15, color: AppColors.gray),
        ),
      ),
      if (compare != null)
        Text(
          comp == null
              ? '하루 ${day.targetName} ${formatCount(compare.targetKcal)} kcal'
              : '하루 ${day.targetName} ${formatCount(compare.targetKcal)} kcal, 체성분 기준 ${formatCount(comp.kcal)} kcal',
          style: const TextStyle(
            fontSize: 13.6,
            fontWeight: FontWeight.w600,
            color: AppColors.hint,
          ),
        ),
      _bodyLink(day),
    ];
  }

  // 하루 합계 상자 (웹의 .day-total): 권장량이 있으면 견준 줄들, 없으면 큰 합계와 탄단지 세 칸. 그 아래 안내들
  Widget _totalBox(MyDay day) {
    final compare = day.compare;
    return Container(
      margin: const EdgeInsets.only(top: 16),
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppColors.dayBox,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (compare != null)
            ..._compareLines(day, compare)
          else
            ..._plainTotals(day),
          if (day.aiCount > 0)
            Hint('AI 값 ${day.aiCount}개 포함. 확정하지 않은 글은 AI의 첫 답으로 더했어요.'),
          if (day.uncountedCount > 0)
            Hint('계산에 넣지 못한 글 ${day.uncountedCount}개 (분석 중이거나 음식으로 보지 않은 글)'),
          const Hint(
            '비율은 탄단지를 에너지(1 g에 4, 4, 9 kcal)로 바꿔 낸 것이라 칼로리 합계와 조금 다를 수 있어요.',
          ),
          if (compare != null)
            const Hint(
              '권장량은 2025 한국인 영양소 섭취기준으로 구한 건강한 성인의 기준이며, 의료나 영양 상담을 대신하지 않아요.',
            ),
          _bodyLink(day),
        ],
      ),
    );
  }

  // 권장량과 견준 줄들: 먹은 값 / 권장 kcal과 비율과 한 마디, 칼로리 막대, 체성분 기준 줄과 막대, 안내 한 줄,
  // 탄단지 줄 셋 (더한 글이 있을 때만), 모자란 것 한 줄
  List<Widget> _compareLines(MyDay day, DayCompare compare) {
    final status = compare.kcalStatus;
    final comp = day.comp;
    final kcalLine = compare.kcalLine;
    final lackLine = compare.lackLine;
    return [
      Text.rich(
        TextSpan(
          children: [
            TextSpan(
              text: formatCount(compare.eatenKcal),
              style: const TextStyle(fontSize: 32, fontWeight: FontWeight.w700),
            ),
            TextSpan(text: ' / ${formatCount(compare.targetKcal)} kcal '),
            TextSpan(
              text: '${compare.kcalPercent}%',
              style: const TextStyle(color: AppColors.gray),
            ),
            // WidgetSpan은 안의 화면을 글자 크기 배율만큼 키운다. 딱지 글자가 한 번 더 커지지 않게 배율을 뺀다 (JM-144 PR 전 검토)
            if (status != null)
              WidgetSpan(
                alignment: PlaceholderAlignment.middle,
                child: MediaQuery.withNoTextScaling(
                  child: Padding(
                    padding: const EdgeInsets.only(left: 4),
                    child: _StatusTag(status),
                  ),
                ),
              ),
          ],
        ),
        style: const TextStyle(fontSize: 16, color: AppColors.text),
      ),
      _Bar(
        percent: compare.kcalBar,
        height: 10,
        top: 10,
        color: AppColors.green,
        label: '권장량의 ${compare.kcalPercent}%',
      ),
      if (comp != null) ...[
        Padding(
          padding: const EdgeInsets.only(top: 8),
          child: Text.rich(
            TextSpan(
              children: [
                TextSpan(text: '체성분 기준 ${formatCount(comp.kcal)} kcal의 '),
                TextSpan(
                  text: '${comp.percent}%',
                  style: const TextStyle(fontWeight: FontWeight.w700),
                ),
                // 웹의 <small>: 글자만 작고 색은 줄과 같다 (.day-comp small에는 색이 없다)
                TextSpan(
                  text: ' (${comp.measuredLabel} 측정)',
                  style: const TextStyle(fontSize: 12),
                ),
              ],
            ),
            style: const TextStyle(fontSize: 14.4, color: AppColors.text),
          ),
        ),
        _Bar(
          percent: comp.bar,
          height: 6,
          top: 4,
          color: AppColors.compBar,
          label: '체성분 기준의 ${comp.percent}%',
        ),
      ],
      if (kcalLine != null) Hint(kcalLine),
      if (compare.counted)
        Padding(
          padding: const EdgeInsets.only(top: 12, bottom: 8),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (var i = 0; i < compare.macros.length; i++) ...[
                if (i > 0) const SizedBox(height: 8),
                _MacroRowView(compare.macros[i]),
              ],
            ],
          ),
        ),
      if (lackLine != null)
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: Text(
            lackLine,
            style: const TextStyle(fontSize: 13.6, color: AppColors.realText),
          ),
        ),
    ];
  }

  // 권장량이 없을 때: 큰 합계와 탄단지 세 칸 (g과 에너지 비율)
  List<Widget> _plainTotals(MyDay day) {
    return [
      Text.rich(
        TextSpan(
          children: [
            TextSpan(
              text: formatCount(day.totalKcal),
              style: const TextStyle(fontSize: 32, fontWeight: FontWeight.w700),
            ),
            const TextSpan(text: ' kcal'),
          ],
        ),
        style: const TextStyle(fontSize: 16, color: AppColors.text),
      ),
      Padding(
        padding: const EdgeInsets.only(top: 12, bottom: 8),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Expanded(child: _MacroBox('탄수화물', day.carbsG, day.carbsPercent)),
            const SizedBox(width: 8),
            Expanded(child: _MacroBox('단백질', day.proteinG, day.proteinPercent)),
            const SizedBox(width: 8),
            Expanded(child: _MacroBox('지방', day.fatG, day.fatPercent)),
          ],
        ),
      ),
    ];
  }

  // 몸 정보 안내 한 줄과 마이페이지의 몸 탭으로 가는 링크 (웹의 body-link.jspf, JM-144). 몸 정보를 다 넣었으면 없다
  Widget _bodyLink(MyDay day) {
    final hint = day.bodyHint;
    if (hint == null) {
      return const SizedBox.shrink();
    }
    return Padding(
      padding: const EdgeInsets.only(top: 4),
      child: Text.rich(
        TextSpan(
          children: [
            TextSpan(text: '$hint '),
            TextSpan(
              text: day.hasBody ? '몸 정보 고치기' : '몸 정보 넣기',
              style: const TextStyle(
                fontWeight: FontWeight.w600,
                color: AppColors.green,
                decoration: TextDecoration.underline,
              ),
              recognizer: _bodyTap,
            ),
          ],
        ),
        style: const TextStyle(fontSize: 13.6, color: AppColors.hint),
      ),
    );
  }

  // 끼니 하나: 끼니 이름과 그 끼니의 칼로리, 그 아래 글 줄 (웹의 .day-meal)
  Widget _mealSection(MyMeal meal) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.only(top: 24, bottom: 8),
          child: Text.rich(
            TextSpan(
              children: [
                TextSpan(
                  text: meal.label,
                  style: const TextStyle(
                    fontSize: 16.8,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                TextSpan(
                  text: '  ${formatCount(meal.kcal)} kcal',
                  style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
                ),
              ],
            ),
            style: const TextStyle(color: AppColors.text),
          ),
        ),
        for (final item in meal.items) _itemRow(item),
      ],
    );
  }

  // 글 한 줄: 썸네일, 칼로리와 꼬리표(AI 또는 REAL) 또는 더하지 못한 까닭, 나만 보기. 누르면 글 상세
  Widget _itemRow(MyDayItem item) {
    final kcal = item.kcal;
    final note = item.note;
    return InkWell(
      onTap: () => _open(item.postId),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 6),
        child: Row(
          children: [
            _thumb(item),
            const SizedBox(width: 12),
            Expanded(
              child: Wrap(
                spacing: 6,
                runSpacing: 4,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  if (kcal != null) ...[
                    Text(
                      '${formatCount(kcal)} kcal',
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                        color: AppColors.text,
                      ),
                    ),
                    item.shownBy == 'REAL' ? const Tag.real() : const Tag.ai(),
                  ] else if (note != null)
                    Text(
                      note,
                      style: const TextStyle(
                        fontSize: 14.4,
                        color: AppColors.hint,
                      ),
                    ),
                  if (item.privatePost) const GrayTag('나만 보기'),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  // 64 정사각형 썸네일. 가린 사진(JM-80)은 사진 대신 "검토 중"
  Widget _thumb(MyDayItem item) {
    final path = item.thumbnailPath;
    if (item.photoHeld || path == null) {
      return Container(
        width: 64,
        height: 64,
        alignment: Alignment.center,
        decoration: BoxDecoration(
          color: AppColors.photoBack,
          borderRadius: BorderRadius.circular(8),
        ),
        child: const Text(
          '검토 중',
          style: TextStyle(fontSize: 11.2, color: AppColors.hint),
        ),
      );
    }
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: SizedBox(
        width: 64,
        height: 64,
        child: CardPhoto(
          url: widget.api.imageUrl(path),
          headers: widget.api.photoHeaders(item.privatePost),
        ),
      ),
    );
  }
}

// 날짜 옮기기의 링크 글자 (웹의 .day-nav a: 초록, 밑줄 없음). 누를 수 없으면(오늘의 다음 날) 흐린 회색. 누르는 자리는 48 높이다
// underline: [오늘로]처럼 날짜 줄 밖의 링크 (웹의 보통 링크처럼 밑줄)
class _NavLink extends StatelessWidget {
  const _NavLink({
    required this.text,
    required this.onTap,
    this.fontSize = 14.4,
    this.underline = false,
  });

  final String text;
  final VoidCallback? onTap;
  final double fontSize;
  final bool underline;

  @override
  Widget build(BuildContext context) {
    // 누를 수 없는 다음 날은 화면 읽기 프로그램이 읽지 않는다 (웹의 aria-hidden="true" 자리, JM-140 PR 전 검토)
    return ExcludeSemantics(
      excluding: onTap == null,
      child: TextButton(
        onPressed: onTap,
        style: TextButton.styleFrom(
          foregroundColor: AppColors.green,
          disabledForegroundColor: AppColors.navEnd,
          minimumSize: const Size(0, 48),
          padding: const EdgeInsets.symmetric(horizontal: 4),
          textStyle: TextStyle(
            fontSize: fontSize,
            decoration: underline ? TextDecoration.underline : null,
            decorationColor: AppColors.green,
          ),
        ),
        child: Text(text),
      ),
    );
  }
}

// 한 마디 꼬리표 (웹의 .day-status): "알맞아요"는 초록, 그 밖(적어요, 많아요, 부족해요)은 빨강
class _StatusTag extends StatelessWidget {
  const _StatusTag(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    final good = text == '알맞아요';
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 1),
      decoration: BoxDecoration(
        color: good ? AppColors.realBack : AppColors.warnBack,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 12.8,
          fontWeight: FontWeight.w600,
          color: good ? AppColors.realText : AppColors.warnText,
        ),
      ),
    );
  }
}

// 막대 (웹의 .kcal-bar): 옅은 바탕 위에 percent(0 ~ 100)만큼 채운다
// 화면 읽기 프로그램은 막대를 따로 한 칸으로 보고 label을 읽는다 (웹의 role="img"와 aria-label, container: 둘레의 글과 합치지 않는다)
class _Bar extends StatelessWidget {
  const _Bar({
    required this.percent,
    required this.height,
    required this.top,
    required this.color,
    required this.label,
  });

  final int percent;
  final double height;
  // 위의 줄과의 사이
  final double top;
  final Color color;
  final String label;

  @override
  Widget build(BuildContext context) {
    final radius = BorderRadius.circular(height / 2);
    return Semantics(
      container: true,
      label: label,
      excludeSemantics: true,
      child: Padding(
        padding: EdgeInsets.only(top: top, bottom: 4),
        child: ClipRRect(
          borderRadius: radius,
          child: Container(
            height: height,
            color: AppColors.barBack,
            alignment: Alignment.centerLeft,
            // widthFactor: 부모 폭의 몇 배로 그릴지 (0.25면 4분의 1)
            child: FractionallySizedBox(
              widthFactor: percent.clamp(0, 100) / 100,
              heightFactor: 1,
              child: DecoratedBox(
                decoration: BoxDecoration(color: color, borderRadius: radius),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

// 탄단지 줄 하나 (웹의 .macro-rows li): 첫 줄은 이름, 먹은 g, 부족해요, 한 마디, 오른쪽에 에너지 비율과 권장 범위.
// 둘째 줄은 권장 g (탄수화물과 단백질만). 맨 아래 띠: 옅은 초록이 권장 범위, 점이 먹은 비율
class _MacroRowView extends StatelessWidget {
  const _MacroRowView(this.row);

  final MacroRow row;

  @override
  Widget build(BuildContext context) {
    final status = row.status;
    final gramTarget = row.gramTarget;
    return Container(
      padding: const EdgeInsets.fromLTRB(10, 8, 10, 10),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(8),
      ),
      child: DefaultTextStyle.merge(
        style: const TextStyle(fontSize: 13.6, color: AppColors.text),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                // 왼쪽이 길면(좁은 휴대폰, 큰 글자) 왼쪽 안에서 줄을 바꾼다. 오른쪽의 비율은 늘 오른쪽 끝에 있다
                Expanded(
                  child: Wrap(
                    spacing: 6,
                    runSpacing: 2,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      Text(row.name),
                      Text(
                        '${row.grams} g',
                        style: const TextStyle(
                          fontSize: 16.8,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      if (row.lacking) const _StatusTag('부족해요'),
                      if (status != null) _StatusTag(status),
                    ],
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(left: 6, top: 3),
                  child: Text.rich(
                    TextSpan(
                      children: [
                        TextSpan(text: '${row.percent}% '),
                        TextSpan(
                          text: '(${row.from} ~ ${row.to}%)',
                          style: const TextStyle(
                            fontSize: 12,
                            color: AppColors.gray,
                          ),
                        ),
                      ],
                    ),
                    style: const TextStyle(color: AppColors.backText),
                  ),
                ),
              ],
            ),
            if (gramTarget != null)
              Padding(
                padding: const EdgeInsets.only(top: 2),
                child: Text(
                  '권장 $gramTarget',
                  style: const TextStyle(fontSize: 12.8, color: AppColors.gray),
                ),
              ),
            const SizedBox(height: 8),
            _MacroBand(from: row.from, to: row.to, dot: row.dot),
          ],
        ),
      ),
    );
  }
}

// 탄단지의 띠 (웹의 .macro-band): 8 높이의 옅은 회색 위에 권장 범위(from ~ to %)를 옅은 초록으로, 먹은 비율(dot %)에 초록 점
// 점은 띠보다 커서(12) 위아래로 2씩 나온다. 그만큼 높이를 12로 잡고 띠를 가운데에 둔다
class _MacroBand extends StatelessWidget {
  const _MacroBand({required this.from, required this.to, required this.dot});

  final int from;
  final int to;
  final int dot;

  @override
  Widget build(BuildContext context) {
    // LayoutBuilder: 띠가 쓸 수 있는 폭을 알아내 %를 자리로 바꾼다
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        return SizedBox(
          height: 12,
          child: Stack(
            // 점이 띠의 왼쪽 끝(0%)이나 오른쪽 끝(100%)에 있으면 반쯤 밖으로 나온다 (웹과 같다)
            clipBehavior: Clip.none,
            children: [
              Positioned(
                left: 0,
                right: 0,
                top: 2,
                height: 8,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: AppColors.bandBack,
                    borderRadius: BorderRadius.circular(4),
                  ),
                ),
              ),
              Positioned(
                left: width * from / 100,
                width: width * (to - from) / 100,
                top: 2,
                height: 8,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: AppColors.bandRange,
                    borderRadius: BorderRadius.circular(4),
                  ),
                ),
              ),
              Positioned(
                left: width * dot / 100 - 6,
                top: 0,
                width: 12,
                height: 12,
                // 흰 테두리 2에 바깥의 초록 테 1 (웹의 border와 box-shadow)
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: AppColors.green,
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.white, width: 2),
                    boxShadow: const [
                      BoxShadow(color: AppColors.green, spreadRadius: 1),
                    ],
                  ),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}

// 권장량이 없을 때의 탄단지 한 칸 (웹의 .day-macros li): 이름, g, 에너지 비율
class _MacroBox extends StatelessWidget {
  const _MacroBox(this.name, this.grams, this.percent);

  final String name;
  final int grams;
  final int percent;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(8),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            name,
            style: const TextStyle(fontSize: 13.6, color: AppColors.text),
          ),
          const SizedBox(height: 2),
          Text(
            '${formatCount(grams)} g',
            style: const TextStyle(
              fontSize: 17.6,
              fontWeight: FontWeight.w700,
              color: AppColors.text,
            ),
          ),
          const SizedBox(height: 2),
          Text(
            '$percent%',
            style: const TextStyle(fontSize: 13.6, color: AppColors.gray),
          ),
        ],
      ),
    );
  }
}
