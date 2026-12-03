import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'styles.dart';

// 글 하나의 사진, 닉네임, 올린 시각, 조회수, 메모, AI 분석 결과 (JM-90, 기획서 19.1절)
// 웹 글 상세(posts/detail.jsp)의 휴대폰 모양을 따른다. 처음 열 때 한 번 앱 조회 기록을 보낸다 (기획서 19.3절)
class PostDetailPage extends StatefulWidget {
  const PostDetailPage({super.key, required this.api, required this.postId});

  final ApiClient api;
  final int postId;

  @override
  State<PostDetailPage> createState() => _PostDetailPageState();
}

class _PostDetailPageState extends State<PostDetailPage> {
  // 받아 온 글 (받기 전에는 null)
  PostDetail? _post;
  // 글을 처음 받다가 난 오류
  Object? _error;
  // 앱 조회 기록을 보냈는지. 이 화면을 처음 열었을 때 한 번만 보낸다 (당겨서 새로 고친 것은 세지 않는다)
  bool _viewSent = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  // 글을 받아 그린다. 처음 받았을 때만 앱 조회 기록을 보낸다
  Future<void> _load() async {
    try {
      // 1. 글을 받는다
      final post = await widget.api.fetchPost(widget.postId);
      if (!mounted) {
        return;
      }
      setState(() {
        _post = post;
        _error = null;
      });
      // 2. 처음 받았으면 앱 조회 기록을 보낸다. 기다리지 않는다 (실패해도 화면과 상관없다)
      if (!_viewSent) {
        _viewSent = true;
        widget.api.sendAppView(widget.postId);
      }
    } catch (error) {
      if (!mounted) {
        return;
      }
      if (_post == null) {
        // 3. 처음 받지 못했으면 안내 화면
        setState(() {
          _error = error;
        });
      } else {
        // 4. 보던 글이 있으면 그대로 두고 알리기만 한다 (당겨서 새로 고치다 실패)
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
        );
      }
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
    // 위 막대에는 뒤로 가기 화살표만 둔다 (웹의 "← 목록")
    return Scaffold(appBar: AppBar(), body: _buildBody());
  }

  // 받는 중, 받지 못함, 글 가운데 하나
  Widget _buildBody() {
    // 칸(_post)을 지역 변수에 옮겨 두면, 아래 if에서 null을 걸러 낸 뒤로는 null이 아닌 값으로 쓸 수 있다
    final post = _post;
    final error = _error;
    if (post == null) {
      if (error is ApiException && error.notFound) {
        return const MessageView(text: '없는 글이거나 지운 글이에요.');
      } else if (error != null) {
        return MessageView(text: '글을 불러오지 못했어요.', onRetry: _retry);
      } else {
        return const Center(child: CircularProgressIndicator());
      }
    }
    final memo = post.memo;
    final analysis = post.analysis;
    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        // 내용이 짧아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 1. 사진 (가린 사진은 안내 글)
          _photo(post),
          // 2. 닉네임 줄: 닉네임(굵게), 올린 시각, 조회수
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Wrap(
              spacing: 8,
              children: [
                Text(
                  post.nickname,
                  style: const TextStyle(
                    fontSize: 14.4,
                    fontWeight: FontWeight.w700,
                    color: AppColors.text,
                  ),
                ),
                Text(
                  formatDetailTime(post.createdAt),
                  style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
                ),
                Text(
                  '조회 ${post.viewCount}',
                  style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
                ),
              ],
            ),
          ),
          // 3. 메모 (있을 때만)
          if (memo != null && memo.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: Text(
                memo,
                style: const TextStyle(fontSize: 16, color: AppColors.text),
              ),
            ),
          // 4. AI 분석 결과 (분석 기록이 없는 옛날 글은 없다)
          if (analysis != null)
            AnalysisSection(analysis: analysis, photoHeld: post.photoHeld),
        ],
      ),
    );
  }

  // 가린 사진이면 4:3 칸에 안내, 아니면 큰 사진
  Widget _photo(PostDetail post) {
    final path = post.imagePath;
    if (post.photoHeld || path == null) {
      return ClipRRect(
        borderRadius: BorderRadius.circular(8),
        child: const AspectRatio(
          aspectRatio: 4 / 3,
          child: HeldPhoto(
            fontSize: 16.8,
            padding: 12,
            background: AppColors.detailPhotoBack,
          ),
        ),
      );
    } else {
      return DetailPhoto(url: widget.api.imageUrl(path));
    }
  }
}

// 분석 상태에 따라: 끝난 글은 합계 줄, 음식 표, 설명. 나머지는 안내 한 줄 (웹의 분석 칸과 같은 글)
class AnalysisSection extends StatelessWidget {
  const AnalysisSection({
    super.key,
    required this.analysis,
    required this.photoHeld,
  });

  final Analysis analysis;
  // 사진을 가린 글인지 (음식이 아니라고 본 글에 운영자 확인 안내를 더한다)
  final bool photoHeld;

  @override
  Widget build(BuildContext context) {
    // 위에 선을 긋고 사이를 띄운다 (웹의 .analysis)
    return Container(
      margin: const EdgeInsets.only(top: 24),
      padding: const EdgeInsets.only(top: 16),
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: _children(context),
      ),
    );
  }

  // 분석 상태마다 보일 것: DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED, 그리고 나머지(PENDING)
  List<Widget> _children(BuildContext context) {
    if (analysis.status == 'DONE') {
      return _done(context);
    } else if (analysis.status == 'NOT_FOOD') {
      return [
        const _Plain('사진에서 음식을 찾지 못했어요.'),
        if (photoHeld) Hint(keepWords('관리자가 확인한 뒤에 사진을 보여 드리거나 글을 지워요.')),
      ];
    } else if (analysis.status == 'FAILED') {
      return [const _Plain('칼로리 분석에 실패했어요.')];
    } else if (analysis.status == 'LIMIT_EXCEEDED') {
      return [const _Plain('오늘 분석 횟수가 다 차서 이 사진은 칼로리를 분석하지 못했어요.')];
    } else {
      // 웹은 2초마다 분석이 끝났는지 묻는데, 앱의 첫 조각은 당겨서 새로 고칠 때 다시 본다
      return [
        const _Plain('칼로리를 분석하고 있어요…'),
        const Hint('화면을 아래로 당기면 결과가 나왔는지 다시 봐요.'),
      ];
    }
  }

  // 합계 줄, 음식 표, AI의 설명과 확신 정도, 안내
  List<Widget> _done(BuildContext context) {
    final comment = analysis.comment;
    final confidence = analysis.confidenceLabel;
    // 아주 좁은 화면(350 이하)은 합계 줄의 글자를 줄인다 (웹과 같은 기준)
    final narrow = MediaQuery.sizeOf(context).width <= 350;
    return [
      // 1. 합계 줄: AI 줄과, "내가 보고 확정"으로 올린 글이면 REAL 줄
      NutritionTable(analysis: analysis, narrow: narrow),
      // 2. 음식 표
      FoodTable(foods: analysis.foods),
      // 3. AI의 설명과 확신 정도, REAL 안내, 면책 안내 (웹과 같은 글)
      if (comment != null && comment.isNotEmpty) Hint(comment),
      if (confidence != null) Hint('AI의 확신 정도: $confidence'),
      if (analysis.userMode)
        Hint(
          analysis.confirmed
              ? 'REAL은 사진을 올린 사람이 확정한 값이에요.'
              : 'REAL은 사진을 올린 사람이 확정하면 나와요.',
        ),
      const Hint('AI 추정치이며 실제와 다를 수 있습니다. 의료나 영양 상담을 대신하지 않습니다.'),
    ];
  }
}

// 분석 칸의 안내 한 줄
class _Plain extends StatelessWidget {
  const _Plain(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Text(
      text,
      style: const TextStyle(fontSize: 16, color: AppColors.text),
    );
  }
}

// 칼로리 | 탄 n | 단 n | 지 n | 꼬리표 (웹의 .nut 격자와 같다)
// AI 줄과 REAL 줄을 한 표에 넣어 위아래 열을 맞춘다 (칼로리는 칼로리끼리, 탄수화물은 탄수화물끼리)
// 확정한 글의 AI 줄은 흐리게 두고, 아직 확정하지 않은 글의 REAL 줄에는 값 대신 "확정 전"을 둔다
class NutritionTable extends StatelessWidget {
  const NutritionTable({
    super.key,
    required this.analysis,
    required this.narrow,
  });

  final Analysis analysis;
  // 아주 좁은 화면이면 글자를 줄인다
  final bool narrow;

  @override
  Widget build(BuildContext context) {
    final rows = <TableRow>[];
    final aiTotals = analysis.aiTotals;
    final confirmedTotals = analysis.confirmedTotals;
    // 1. AI 줄 (확정한 글이면 흐리게)
    if (aiTotals != null) {
      rows.add(_row(aiTotals, faded: analysis.confirmed, tag: const Tag.ai()));
    }
    // 2. REAL 줄: "내가 보고 확정"으로 올린 글에만
    if (analysis.userMode) {
      if (confirmedTotals != null) {
        rows.add(_row(confirmedTotals, faded: false, tag: const Tag.real()));
      } else {
        rows.add(_waitRow());
      }
    }
    // 칼로리부터 지방 숫자까지 일곱 칸은 내용만큼, 꼬리표 칸이 남는 폭을 다 가져가 줄 끝에 붙는다
    return Table(
      columnWidths: const {
        0: IntrinsicColumnWidth(),
        1: IntrinsicColumnWidth(),
        2: IntrinsicColumnWidth(),
        3: IntrinsicColumnWidth(),
        4: IntrinsicColumnWidth(),
        5: IntrinsicColumnWidth(),
        6: IntrinsicColumnWidth(),
        7: FlexColumnWidth(),
      },
      defaultVerticalAlignment: TableCellVerticalAlignment.baseline,
      textBaseline: TextBaseline.alphabetic,
      children: rows,
    );
  }

  // 칼로리(굵게, 오른쪽 맞춤), 탄 n g, 단 n g, 지 n g, 꼬리표
  TableRow _row(Totals totals, {required bool faded, required Tag tag}) {
    final color = faded ? AppColors.faded : AppColors.text;
    final subColor = faded ? AppColors.faded : AppColors.gray;
    final numberSize = narrow ? 20.0 : 24.0;
    final unitSize = narrow ? 12.0 : 13.6;
    final labelSize = narrow ? 12.8 : 14.4;
    return TableRow(
      children: [
        _cell(
          Align(
            alignment: Alignment.centerRight,
            child: Text.rich(
              TextSpan(
                children: [
                  TextSpan(
                    text: _number(totals.kcal),
                    style: TextStyle(
                      fontSize: numberSize,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  TextSpan(
                    text: ' kcal',
                    style: TextStyle(
                      fontSize: unitSize,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ],
              ),
              style: TextStyle(color: color, fontFeatures: tabularFigures),
            ),
          ),
        ),
        _label('탄', '탄수화물', labelSize, subColor),
        _amount(totals.carbsG, ',', labelSize, subColor),
        _label('단', '단백질', labelSize, subColor),
        _amount(totals.proteinG, ',', labelSize, subColor),
        _label('지', '지방', labelSize, subColor),
        _amount(totals.fatG, '', labelSize, subColor),
        _cell(Align(alignment: Alignment.centerRight, child: tag)),
      ],
    );
  }

  // 아직 확정하지 않은 글: 값 자리에는 "확정 전"만 두고, 줄 끝에 REAL 꼬리표
  TableRow _waitRow() {
    return TableRow(
      children: [
        _cell(const Align(alignment: Alignment.centerLeft, child: Tag.wait())),
        for (var i = 0; i < 6; i++) const SizedBox(),
        _cell(const Align(alignment: Alignment.centerRight, child: Tag.real())),
      ],
    );
  }

  // "탄", "단", "지"는 한 줄에 넣으려고 줄인 말이라, 화면 읽기 프로그램에는 풀어 쓴 말을 읽어 준다 (웹과 같다)
  Widget _label(String short, String full, double size, Color color) {
    return _cell(
      Padding(
        padding: const EdgeInsets.only(left: 12),
        child: Semantics(
          label: full,
          child: ExcludeSemantics(
            child: Text(
              short,
              style: TextStyle(fontSize: size, color: color),
            ),
          ),
        ),
      ),
    );
  }

  // 반올림한 숫자와 g, 뒤에 쉼표 (지방 뒤에는 없다). 오른쪽 맞춤
  Widget _amount(double? grams, String after, double size, Color color) {
    return _cell(
      Padding(
        padding: const EdgeInsets.only(left: 4),
        child: Align(
          alignment: Alignment.centerRight,
          child: Text(
            '${_number(grams)}g$after',
            style: TextStyle(
              fontSize: size,
              color: color,
              fontFeatures: tabularFigures,
            ),
          ),
        ),
      ),
    );
  }

  // 줄 사이를 6만큼 띄운다
  Widget _cell(Widget child) {
    return Padding(padding: const EdgeInsets.only(bottom: 6), child: child);
  }

  // 값이 빠졌으면 "-"
  String _number(double? value) {
    if (value == null) {
      return '-';
    } else {
      return formatNumber(value);
    }
  }
}

// 음식 | 양 | 칼로리 (웹의 음식 표와 같다)
// 음식마다 AI의 줄을 두고, 확정한 글에서 바꾸거나 뺀 음식은 AI의 줄을 흐리게 하고 바로 아래에 REAL 줄을 둔다
// 그대로 둔 음식은 한 줄에 "✓ AI와 같음"을 붙인다
class FoodTable extends StatelessWidget {
  const FoodTable({super.key, required this.foods});

  final List<FoodRow> foods;

  static const TextStyle _textStyle = TextStyle(
    fontSize: 14.4,
    color: AppColors.text,
    fontFeatures: tabularFigures,
  );
  static const TextStyle _fadedStyle = TextStyle(
    fontSize: 14.4,
    color: AppColors.faded,
    fontFeatures: tabularFigures,
  );
  static const BoxDecoration _lineBelow = BoxDecoration(
    border: Border(bottom: BorderSide(color: AppColors.line)),
  );

  @override
  Widget build(BuildContext context) {
    final rows = <TableRow>[
      // 1. 머리 줄
      TableRow(
        decoration: _lineBelow,
        children: [
          _cell(const Text('음식', style: _headStyle)),
          _cell(const Text('양', style: _headStyle), right: true),
          _cell(const Text('칼로리', style: _headStyle), right: true),
        ],
      ),
    ];
    // 2. 음식마다 AI의 줄과, 바꾸거나 뺐으면 REAL 줄
    for (final food in foods) {
      final replaced = food.change == 'CHANGED' || food.change == 'REMOVED';
      rows.add(_aiRow(food, replaced));
      final confirmed = food.confirmed;
      if (food.change == 'CHANGED' && confirmed != null) {
        rows.add(_changedRow(confirmed));
      } else if (food.change == 'REMOVED') {
        rows.add(_removedRow());
      }
    }
    return Padding(
      padding: const EdgeInsets.only(top: 12, bottom: 8),
      child: Table(
        columnWidths: const {
          0: FlexColumnWidth(),
          1: IntrinsicColumnWidth(),
          2: IntrinsicColumnWidth(),
        },
        defaultVerticalAlignment: TableCellVerticalAlignment.middle,
        children: rows,
      ),
    );
  }

  static const TextStyle _headStyle = TextStyle(
    fontSize: 14.4,
    fontWeight: FontWeight.w700,
    color: AppColors.text,
  );

  // 바꾸거나 뺀 음식이면 흐리게, 아래 줄과 붙도록 선과 아래 띄움을 없앤다
  TableRow _aiRow(FoodRow food, bool replaced) {
    final style = replaced ? _fadedStyle : _textStyle;
    return TableRow(
      decoration: replaced ? null : _lineBelow,
      children: [
        _cell(
          Text.rich(
            TextSpan(
              children: [
                TextSpan(text: food.ai.name),
                if (food.change == 'SAME')
                  const TextSpan(
                    text: ' ✓ AI와 같음',
                    style: TextStyle(fontSize: 12, color: AppColors.green),
                  ),
              ],
            ),
            style: style,
          ),
          padBottom: !replaced,
        ),
        _cell(
          Text('${formatNumber(food.ai.amountG)}g', style: style),
          right: true,
          padBottom: !replaced,
        ),
        _cell(
          Text('${formatNumber(food.ai.kcal)} kcal', style: style),
          right: true,
          padBottom: !replaced,
        ),
      ],
    );
  }

  // REAL 꼬리표와 확정한 음식, 양, 칼로리
  TableRow _changedRow(FoodItem confirmed) {
    return TableRow(
      decoration: _lineBelow,
      children: [
        _cell(_realName(confirmed.name)),
        _cell(
          Text('${formatNumber(confirmed.amountG)}g', style: _textStyle),
          right: true,
        ),
        _cell(
          Text('${formatNumber(confirmed.kcal)} kcal', style: _textStyle),
          right: true,
        ),
      ],
    );
  }

  // "이 음식 아님 (뺌)"과 0 kcal
  TableRow _removedRow() {
    return TableRow(
      decoration: _lineBelow,
      children: [
        _cell(_realName('이 음식 아님 (뺌)')),
        _cell(const SizedBox(), right: true),
        _cell(const Text('0 kcal', style: _textStyle), right: true),
      ],
    );
  }

  // 꼬리표를 글자 줄 안에 넣는다
  Widget _realName(String name) {
    return Text.rich(
      TextSpan(
        children: [
          const WidgetSpan(
            alignment: PlaceholderAlignment.middle,
            child: Tag.real(),
          ),
          TextSpan(text: ' $name'),
        ],
      ),
      style: _textStyle,
    );
  }

  // 위아래 6, 양옆 4만큼 띄운다 (웹의 표 칸과 같다). right: 오른쪽 맞춤 (양과 칼로리), padBottom: false면 아래 띄움을 없앤다
  Widget _cell(Widget child, {bool right = false, bool padBottom = true}) {
    return Padding(
      padding: EdgeInsets.fromLTRB(4, 6, 4, padBottom ? 6 : 0),
      child: Align(
        alignment: right ? Alignment.centerRight : Alignment.centerLeft,
        child: child,
      ),
    );
  }
}
