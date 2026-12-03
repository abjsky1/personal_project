import 'package:material_ui/material_ui.dart';

import 'feed_query.dart';
import 'models.dart';
import 'styles.dart';

// 피드의 [필터] 단추를 누르면 아래에서 올라오는 판 (JM-123, 웹의 휴대폰 필터 창과 같다)
// 묶음마다 칩(종류, 나라, 주식, 주재료, 맵기, 온도)과 칼로리 "[최소] ~ [최대] kcal", 아래에 [초기화] [적용]
// 열 때마다 지금 걸린 필터에서 시작한다 (적용하지 않고 닫으면 고른 것은 버린다). [적용]을 누르면 고른 조건을 돌려준다
class FilterSheet extends StatefulWidget {
  const FilterSheet({super.key, required this.catalog, required this.current});

  // 서버가 알려 준 태그 목록 (GET /api/tags)
  final TagCatalog catalog;
  // 지금 피드에 걸린 조건 (검색어는 그대로 두고 필터만 바꾼다)
  final FeedQuery current;

  @override
  State<FilterSheet> createState() => _FilterSheetState();
}

class _FilterSheetState extends State<FilterSheet> {
  // 지금 고른 태그 (판 안에서만 바꾸다가 [적용]하면 돌려준다)
  late Set<String> _tags;
  // 지금 고른 칼로리 범위 (null은 끝 없음: 최소 0, 최대 제한 없음)
  int? _min;
  int? _max;

  @override
  void initState() {
    super.initState();
    _tags = {...widget.current.tags};
    _min = widget.current.kcalMin;
    _max = widget.current.kcalMax;
  }

  // 고르지 않은 칩이면 고르고, 고른 칩이면 뺀다
  void _toggle(String value, bool selected) {
    setState(() {
      if (selected) {
        _tags.add(value);
      } else {
        _tags.remove(value);
      }
    });
  }

  // 판 안에서 고른 것을 모두 지운다 (적용하기 전까지 피드는 그대로다, 웹과 같다)
  void _reset() {
    setState(() {
      _tags.clear();
      _min = null;
      _max = null;
    });
  }

  // 고른 태그는 서버의 순서로, 칼로리 범위는 서버와 같은 규칙으로 다듬어 돌려준다
  void _apply() {
    final kcal = normalizeKcal(
      _min,
      _max,
      widget.catalog.kcalStep,
      widget.catalog.kcalTop,
    );
    Navigator.pop(
      context,
      widget.current.withFilter(
        tags: widget.catalog.ordered(_tags),
        kcalMin: kcal[0],
        kcalMax: kcal[1],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final catalog = widget.catalog;
    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Text(
              '필터',
              style: TextStyle(
                fontSize: 17,
                fontWeight: FontWeight.w700,
                color: AppColors.text,
              ),
            ),
            // 묶음이 많아 화면이 작으면 판 안에서 내려 본다
            Flexible(
              child: SingleChildScrollView(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    // 1. 묶음마다 이름과 칩
                    for (final group in catalog.groups) ...[
                      _GroupLabel(group.label),
                      Wrap(
                        spacing: 6,
                        runSpacing: 6,
                        children: [
                          for (final tag in group.tags)
                            FilterChip(
                              label: Text(tag.label),
                              // 칩을 조금 촘촘하게 해서, 휴대폰에서 칼로리 칸까지 판을 내리지 않고 보이게 한다
                              visualDensity: VisualDensity.compact,
                              materialTapTargetSize:
                                  MaterialTapTargetSize.shrinkWrap,
                              selected: _tags.contains(tag.value),
                              onSelected: (selected) =>
                                  _toggle(tag.value, selected),
                            ),
                        ],
                      ),
                    ],
                    // 2. 칼로리 범위: 두 손잡이 막대 (운영자가 고른 draft2)
                    _KcalSlider(
                      min: _min,
                      max: _max,
                      step: catalog.kcalStep,
                      top: catalog.kcalTop,
                      onChanged: (min, max) => setState(() {
                        _min = min;
                        _max = max;
                      }),
                    ),
                  ],
                ),
              ),
            ),
            // 3. 아래 단추: [초기화] [적용]
            Padding(
              padding: const EdgeInsets.only(top: 16),
              child: Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: _reset,
                      child: const Text('초기화'),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: FilledButton(
                      onPressed: _apply,
                      child: const Text('적용'),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

// 칩 묶음 위의 작은 제목 (종류, 나라 ...)
class _GroupLabel extends StatelessWidget {
  const _GroupLabel(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 12, bottom: 6),
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 14,
          fontWeight: FontWeight.w600,
          color: AppColors.gray,
        ),
      ),
    );
  }
}

// 손잡이 둘로 범위를 고른다 (JM-123 draft2). 200 단위로 0부터 3000까지, 그 오른쪽 한 칸은 "제한 없음"
// 왼쪽 손잡이가 0이면 아래 끝이 없고, 오른쪽 손잡이가 맨 끝이면 위 끝이 없다. 오른쪽 손잡이는 200에서 멈춘다 (웹의 최대 칸에 0이 없다)
// 위에 지금 고른 범위를 글로 보여 준다
// 보이는 글은 [적용]할 때 서버로 보낼 범위다 (같은 칸에 두 손잡이를 두면 그 숫자부터 한 칸, 서버의 FeedFilter.of와 같다)
class _KcalSlider extends StatelessWidget {
  const _KcalSlider({
    required this.min,
    required this.max,
    required this.step,
    required this.top,
    required this.onChanged,
  });

  // 지금 고른 최소와 최대 (null은 끝 없음)
  final int? min;
  final int? max;
  // 한 칸의 크기(200)와 고를 수 있는 가장 큰 숫자(3000). 서버의 태그 목록이 알려 준다
  final int step;
  final int top;
  // 손잡이를 옮기면 부를 함수 (최소, 최대. null은 끝 없음)
  final void Function(int? min, int? max) onChanged;

  @override
  Widget build(BuildContext context) {
    // 1. 막대의 오른쪽 끝: 3000 다음 한 칸(3200)이 "제한 없음"
    final end = top + step;
    final low = (min ?? 0).toDouble();
    final high = (max ?? end).toDouble();
    // 2. 위에 보일 글: 서버로 보낼 범위 (고르지 않았으면 "전체")
    final kcal = normalizeKcal(min, max, step, top);
    final label = kcalLabel(kcal[0], kcal[1]) ?? '전체';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Row(
          children: [
            const Expanded(child: _GroupLabel('칼로리')),
            Padding(
              padding: const EdgeInsets.only(top: 6),
              child: Text(
                label,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w700,
                  color: AppColors.text,
                ),
              ),
            ),
          ],
        ),
        RangeSlider(
          values: RangeValues(low, high),
          min: 0,
          max: end.toDouble(),
          divisions: end ~/ step,
          onChanged: (values) {
            final start = values.start.round();
            final finish = values.end.round();
            // 왼쪽 0은 아래 끝 없음, 오른쪽 맨 끝은 위 끝 없음
            // 웹의 고르는 칸과 같게, 최소는 3000까지, 최대는 200부터다. 그래서 왼쪽 손잡이를 맨 끝까지 밀면 3000("3000 kcal 이상"),
            // 오른쪽 손잡이를 0까지 당기면 200("200 kcal 미만")에서 멈춘다
            onChanged(
              start == 0 ? null : (start > top ? top : start),
              finish >= end ? null : (finish < step ? step : finish),
            );
          },
        ),
        // 3. 막대 양 끝의 뜻
        const Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Text('0', style: TextStyle(fontSize: 12, color: AppColors.hint)),
            Text(
              '제한 없음',
              style: TextStyle(fontSize: 12, color: AppColors.hint),
            ),
          ],
        ),
      ],
    );
  }
}
