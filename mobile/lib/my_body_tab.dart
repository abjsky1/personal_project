import 'package:flutter/gestures.dart';
import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'my_page.dart';
import 'my_posts_tab.dart';
import 'styles.dart';

// 마이페이지의 몸 (JM-144): 맨 위의 하루 권장량 상자, 몸 정보 칸과 [저장], 체성분 안내, 몸 정보 지우기
// 웹의 몸 탭(member/my-body.jsp)과 같은 칸, 같은 문구, 같은 차례다 (모양은 app.css의 .body-target, .body-form 등)
// 긴 글은 웹의 회원 화면(.member-page의 word-break: keep-all)처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
// 권장량 상자의 문장(칼로리 아래 두 줄, 어떻게 구했는지, 목표의 문구, 체성분 기준 줄)은 서버가 웹과 같은 글자로 보내고, 앱은 받은 그대로 그린다
// 칸 검사(모든 칸이 빈 폼, 칸마다의 값, 처음 저장의 동의)도 서버가 웹과 같은 규칙으로 하고, 앱은 서버가 준 문구를 그 칸 아래에 보여 준다
// 체성분 측정(목록, 직접 입력, 결과지 사진)은 아직 웹에서 넣는다 (뒤의 조각). 넣은 측정은 권장량 상자의 체성분 기준 줄로 여기에도 보인다
// 저장하거나 지우면 서버가 돌려준 몸으로 상자와 칸을 다시 그리고, 맨 위의 알림이 보이게 화면을 올린다 (웹은 저장한 뒤 화면을 처음부터 다시 연다)
class MyBodyTab extends StatefulWidget {
  const MyBodyTab({super.key, required this.api, required this.active});

  final ApiClient api;
  // 이 탭이 보이는지 (아래 탭 막대의 마이페이지 탭이 보이고, 마이페이지 안에서 몸 탭을 골랐을 때)
  // 보이지 않을 때 온 답은 화면을 움직이거나 알리지 않는다 (다른 탭 위에 뜨지 않게)
  final bool active;

  @override
  State<MyBodyTab> createState() => _MyBodyTabState();
}

// AutomaticKeepAliveClientMixin: 마이페이지의 다른 탭을 보는 동안에도 칸에 쓰던 것을 남긴다
// 내 글, 내 기록처럼 다시 보일 때 조용히 다시 받는다 (웹에서 바꾼 몸 정보, 웹에서 넣은 체성분)
// 다시 받거나 당겨도 칸에 쓰거나 고른 것이 있으면 칸은 그대로 두고 상자와 안내만 바꾼다 (쓰던 칸을 덮지 않게, JM-144 PR 전 검토)
class _MyBodyTabState extends State<MyBodyTab>
    with AutomaticKeepAliveClientMixin {
  // 받은 몸. 처음 받기 전에는 null
  MyBody? _body;
  // 처음 받다가 난 오류 (받은 몸이 없을 때 화면 가운데에 안내와 [다시 시도])
  Object? _error;
  // 받거나 보낼 때마다 1씩 오르는 번호. 당겨서 받는 사이에 저장하거나 지우면, 늦게 온 받기의 답은 버린다
  int _generation = 0;
  // 맨 위의 알림 (저장하거나 지운 뒤 서버가 준 것). 다시 받거나 다시 보내면 지운다 (웹의 알림도 한 번 보이고 사라진다)
  String? _notice;
  // 칸에 쓰거나 고른 것. 받거나 저장하면 서버가 준 값으로 바꾼다
  final TextEditingController _birthYear = TextEditingController();
  final TextEditingController _height = TextEditingController();
  final TextEditingController _weight = TextEditingController();
  String? _sex;
  String? _workStyle;
  String? _exerciseBand;
  String? _strength;
  String? _goal;
  // 처음 저장할 때의 동의 칸
  bool _consent = false;
  // 서버가 동의를 물었는지 (동의 칸의 문구를 받았다). 다른 칸의 문구로 다시 저장에 실패해도 동의 칸이 남는다
  // 서버가 준 몸으로 칸을 다시 채우면(_show) 처음으로 돌린다
  bool _consentAsked = false;
  // 서버가 준 칸마다의 문구 (칸 이름 → 문구들. 폼 전체의 문구는 "form")
  Map<String, List<String>> _fieldErrors = {};
  // [저장] 아래의 문구, [몸 정보 지우기] 아래의 문구 (칸과 상관없는 실패)
  String? _saveFailure;
  String? _deleteFailure;
  // 저장하는 중, 지우는 중 (그동안 두 단추를 막고, 당겨서 새로 고치지 않는다)
  bool _saving = false;
  bool _deleting = false;
  // 첫 문구를 그린 자리 (실패하면 이 문구가 보이게 화면을 움직인다)와 맨 위 알림의 자리 (저장하거나 지운 뒤)
  final GlobalKey _messageKey = GlobalKey();
  final GlobalKey _noticeKey = GlobalKey();
  // 체성분 안내 뒤의 링크 (글 안의 링크라 TextSpan에 단다. 화면을 닫을 때 버린다)
  late final TapGestureRecognizer _webTap = TapGestureRecognizer()
    ..onTap = _openWeb;

  // 문구를 보일 칸의 이름, 위에서부터 (서버의 BodyForm.check와 같은 차례. 폼 전체의 문구는 폼 맨 위, 동의는 [저장] 바로 위)
  static const List<String> _shownFields = [
    'form',
    'sex',
    'birthYear',
    'heightCm',
    'weightKg',
    'workStyle',
    'exerciseBand',
    'strengthTraining',
    'goal',
    'consent',
  ];

  @override
  bool get wantKeepAlive => true;

  @override
  void initState() {
    super.initState();
    _load(pull: false);
  }

  // 다시 보이면 (마이페이지의 다른 탭이나 아래 탭 막대의 다른 탭에서 돌아오면) 조용히 다시 받는다. 받지 못해도 알리지 않는다
  // 저장하거나 지우는 중이면 받지 않는다 (그 답이 곧 상자와 칸을 바꾼다)
  @override
  void didUpdateWidget(MyBodyTab oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.active && !oldWidget.active && _body != null && !_busy) {
      _load(pull: false);
    }
  }

  @override
  void dispose() {
    _birthYear.dispose();
    _height.dispose();
    _weight.dispose();
    _webTap.dispose();
    super.dispose();
  }

  bool get _busy => _saving || _deleting;

  // 몸을 받아 상자와 칸을 받은 값으로 바꾼다
  // 칸에 쓰거나 고른 것이 있거나(_edited) keepFields면 칸과 칸의 문구는 그대로 두고 상자와 안내(받은 몸)만 바꾼다
  // 받지 못하면: 받은 몸이 없으면 화면 가운데에 안내, 있으면 그대로 두고 당긴 때만 알린다
  Future<void> _load({required bool pull, bool keepFields = false}) async {
    _generation++;
    final generation = _generation;
    try {
      final body = await widget.api.fetchBody();
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        if (_body != null && (keepFields || _edited)) {
          _body = body;
          _notice = null;
        } else {
          _show(body);
        }
        _error = null;
      });
    } catch (error) {
      if (!mounted || generation != _generation) {
        return;
      }
      if (_body == null) {
        setState(() {
          _error = error;
        });
      } else if (pull && widget.active && !loginEnded(error)) {
        // 로그인이 끝났으면 마이페이지가 로그인 칸으로 바뀌며 알린다
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
        );
      }
    }
  }

  // 당겨서 새로 고침. 저장하거나 지우는 중이면 받지 않는다 (그 답이 곧 상자와 칸을 바꾼다)
  Future<void> _pull() async {
    if (_busy) {
      return;
    }
    await _load(pull: true);
  }

  // 안내 화면의 [다시 시도]
  void _retry() {
    setState(() {
      _error = null;
    });
    _load(pull: false);
  }

  // 서버가 준 몸으로 상자와 칸을 바꾼다 (받았을 때, 저장하거나 지운 뒤). 문구들과 동의 칸도 처음으로 돌린다
  void _show(MyBody body) {
    final form = body.form;
    _body = body;
    _notice = body.notice;
    _birthYear.text = form.birthYear ?? '';
    _height.text = form.heightCm ?? '';
    _weight.text = form.weightKg ?? '';
    _sex = form.sex;
    _workStyle = form.workStyle;
    _exerciseBand = form.exerciseBand;
    _strength = form.strengthTraining;
    _goal = form.goal;
    _consent = false;
    _consentAsked = false;
    _fieldErrors = {};
    _saveFailure = null;
    _deleteFailure = null;
  }

  // 칸에 쓰거나 고른 것이 받은 몸의 값과 다른지 (동의 칸에 표시한 것도 고친 것이다)
  bool get _edited {
    final form = _body?.form;
    if (form == null) {
      return false;
    }
    return _birthYear.text != (form.birthYear ?? '') ||
        _height.text != (form.heightCm ?? '') ||
        _weight.text != (form.weightKg ?? '') ||
        _sex != form.sex ||
        _workStyle != form.workStyle ||
        _exerciseBand != form.exerciseBand ||
        _strength != form.strengthTraining ||
        _goal != form.goal ||
        _consent;
  }

  // 동의 칸을 보이는지: 저장한 몸 정보가 없을 때 (처음 저장). 몸 정보가 있다고 받았어도 서버가 동의를 물었으면 보인다
  // (그사이 웹이나 다른 기기에서 몸 정보를 지웠을 때. 서버는 몸 정보가 없으면 동의를 받아야 저장한다)
  bool _askConsent(MyBody body) {
    return !body.hasBody || _consentAsked;
  }

  // [저장]: 칸에 넣은 그대로 보낸다 (고르지 않은 칸은 null, 글자 칸은 쓴 그대로. 맞는 값인지는 서버가 웹과 같은 규칙으로 본다)
  // 저장하면 서버가 돌려준 몸으로 다시 그리고 맨 위의 알림을 보인다. 저장하지 못했으면 쓴 것을 그대로 두고 문구를 보인다
  // 로그인이 끝났으면(401) ApiClient가 휴대폰의 로그인을 지워 마이페이지가 로그인 칸으로 바뀐다
  Future<void> _save() async {
    final body = _body;
    if (body == null || _busy) {
      return;
    }
    FocusScope.of(context).unfocus();
    final consent = _askConsent(body) && _consent;
    _generation++;
    setState(() {
      _saving = true;
      _notice = null;
      _fieldErrors = {};
      _saveFailure = null;
      _deleteFailure = null;
    });
    final values = BodyValues(
      sex: _sex,
      birthYear: _birthYear.text,
      heightCm: _height.text,
      weightKg: _weight.text,
      workStyle: _workStyle,
      exerciseBand: _exerciseBand,
      strengthTraining: _strength,
      goal: _goal,
    );
    try {
      final saved = await widget.api.saveBody(values, consent: consent);
      if (!mounted) {
        return;
      }
      setState(() {
        _saving = false;
        _show(saved);
      });
      _reveal(_noticeKey);
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 저장한 몸 정보가 있다고 알았는데 서버가 동의를 물었다: 그사이 웹이나 다른 기기에서 몸 정보를 지웠다
      var deletedElsewhere = false;
      setState(() {
        _saving = false;
        // 칸 검사에 걸렸으면 칸마다, 아니면 [저장] 아래에 하나
        // 화면에 없는 칸 이름의 문구(서버가 칸을 더했는데 이 앱이 아직 모를 때)는 [저장] 아래에 모은다
        final others = error is ApiException
            ? _otherMessages(error.fieldErrors)
            : const <String>[];
        if (error is ApiException &&
            (_firstField(error.fieldErrors) != null || others.isNotEmpty)) {
          _fieldErrors = error.fieldErrors;
          _saveFailure = others.isEmpty ? null : others.join('\n');
          if (error.fieldErrors.containsKey('consent')) {
            // 서버가 동의를 물었으면 동의 칸이 보인다 (_askConsent)
            _consentAsked = true;
            deletedElsewhere = body.hasBody;
          }
        } else {
          _saveFailure = bodyFailureText(error, deleting: false);
        }
      });
      _reveal(_messageKey);
      if (deletedElsewhere) {
        // 상자와 "몸 정보 지우기"가 지운 뒤의 모습이 되게 다시 받는다 (칸에 쓴 것과 문구는 그대로)
        _load(pull: false, keepFields: true);
      }
    }
  }

  // [몸 정보 지우기]: 웹의 단추처럼 묻지 않고 바로 지운다. 지우면 빈 칸과 맨 위의 알림 (체성분 측정은 남는다)
  Future<void> _delete() async {
    if (_body == null || _busy) {
      return;
    }
    FocusScope.of(context).unfocus();
    _generation++;
    setState(() {
      _deleting = true;
      _notice = null;
      _fieldErrors = {};
      _saveFailure = null;
      _deleteFailure = null;
    });
    try {
      final deleted = await widget.api.deleteBody();
      if (!mounted) {
        return;
      }
      setState(() {
        _deleting = false;
        _show(deleted);
      });
      _reveal(_noticeKey);
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _deleting = false;
        _deleteFailure = bodyFailureText(error, deleting: true);
      });
      _reveal(_messageKey);
    }
  }

  // 그 자리가 보이게 화면을 움직인다 (이미 보이면 그대로 둔다). 다시 그린 뒤라야 자리를 안다
  // 움직이는 것은 이 탭의 목록뿐이다. 마이페이지의 탭 화면(TabBarView 안의 PageView)은 allowImplicitScrolling이 꺼져 있어
  // showOnScreen으로 넘어가지 않는다. 그래서 다른 탭에 가 있거나 탭을 옆으로 넘기는 중이어도 움직여 두고,
  // 돌아오면 저장한 뒤의 상자나 문구가 보인다 (JM-144 PR 전 검토에서 확인)
  void _reveal(GlobalKey key) {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        return;
      }
      key.currentContext?.findRenderObject()?.showOnScreen(
        duration: const Duration(milliseconds: 200),
        curve: Curves.easeOut,
      );
    });
  }

  // 체성분은 아직 웹의 마이페이지에서 넣는다: 앱 안의 브라우저로 웹의 몸 탭을 연다
  Future<void> _openWeb() async {
    final opened = await openWebPage(widget.api.webPage('/me/body'));
    if (!opened && mounted) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('웹 화면을 열지 못했어요.')));
    }
  }

  // 화면에 없는 칸 이름의 문구들 (받은 차례대로)
  static List<String> _otherMessages(Map<String, List<String>> errors) {
    return [
      for (final entry in errors.entries)
        if (!_shownFields.contains(entry.key)) ...entry.value,
    ];
  }

  // 문구가 있는 첫 칸의 이름 (위에서부터. 칸 문구가 없으면 null)
  static String? _firstField(Map<String, List<String>> errors) {
    for (final field in _shownFields) {
      if (errors[field]?.isNotEmpty ?? false) {
        return field;
      }
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final body = _body;
    if (body == null) {
      if (_error != null) {
        return MessageView(text: '몸 정보를 불러오지 못했어요.', onRetry: _retry);
      } else {
        return const Center(child: CircularProgressIndicator());
      }
    }
    return RefreshIndicator(
      onRefresh: _pull,
      child: ListView(
        // 내용이 짧아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 32),
        children: [
          // 웹의 회원 화면 폭(.narrow, 400)을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
          Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 400),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  // 1. 저장하거나 지운 뒤의 알림 (웹의 .notice: 초록 글자)
                  if (_notice != null)
                    Semantics(
                      key: _noticeKey,
                      liveRegion: true,
                      child: Padding(
                        padding: const EdgeInsets.only(top: 8),
                        child: Text(
                          keepWords(_notice!),
                          style: const TextStyle(
                            fontSize: 16,
                            color: AppColors.green,
                          ),
                        ),
                      ),
                    ),
                  // 2. 하루 권장량 상자
                  _targetBox(body),
                  // 3. 몸 정보 칸과 [저장]. 저장하거나 지우는 중에는 칸을 누를 수 없다
                  // (그 답이 칸을 서버의 값으로 다시 채우므로, 그사이 쓰거나 고른 것이 말없이 사라지지 않게)
                  IgnorePointer(
                    ignoring: _busy,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: _form(body),
                    ),
                  ),
                  // 4. 체성분 (아직 웹에서)
                  _compSection(body),
                  // 5. 몸 정보 지우기 (저장한 몸 정보가 있을 때만. 웹과 같다)
                  if (body.hasBody) _deleteSection(body),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  // 하루 권장량 상자 (웹의 .body-target: 옅은 초록 바탕, 모서리 12, 안쪽 16)
  // 권장량이 있으면 칼로리와 두 줄, 어떻게 구했는지, 목표의 문구, 체성분 기준 줄. 없으면 "아직 권장량이 없어요"
  // 그 아래 무엇을 넣으면 되는지 한 줄(초록 굵게)과 건강한 성인의 기준이라는 안내
  Widget _targetBox(MyBody body) {
    final target = body.target;
    final nextHint = body.nextHint;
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
          if (target == null)
            const Padding(
              padding: EdgeInsets.only(bottom: 6),
              child: Text(
                '아직 권장량이 없어요',
                style: TextStyle(fontSize: 16, color: AppColors.text),
              ),
            )
          else
            ..._targetLines(target),
          if (nextHint != null)
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: Text(
                keepWords(nextHint),
                style: const TextStyle(
                  fontSize: 13.6,
                  fontWeight: FontWeight.w600,
                  color: AppColors.realText,
                ),
              ),
            ),
          _hint(
            '건강한 성인의 기준이며, 의료나 영양 상담을 대신하지 않아요. 임신 중이거나 수유 중, 질환으로 식사를 조절하고 있다면 이 값을 쓰지 말아 주세요.',
          ),
        ],
      ),
    );
  }

  // 권장량이 있을 때 상자의 위쪽 (웹과 같은 차례)
  List<Widget> _targetLines(BodyTarget target) {
    final goalLabel = target.goalLabel;
    final comp = target.comp;
    return [
      // 하루 2,000 kcal 감량 (웹의 .body-target-kcal: 칼로리 숫자만 2rem 굵게, 목표는 초록 알약)
      Padding(
        padding: const EdgeInsets.only(bottom: 6),
        child: Text.rich(
          TextSpan(
            children: [
              const TextSpan(text: '하루 '),
              TextSpan(
                text: formatCount(target.kcal),
                style: const TextStyle(
                  fontSize: 32,
                  fontWeight: FontWeight.w700,
                ),
              ),
              const TextSpan(text: ' kcal'),
              if (goalLabel != null) ...[
                const TextSpan(text: ' '),
                // WidgetSpan은 안의 화면을 글자 크기 배율만큼 키운다. 안의 글자가 한 번 더 커지지 않게 배율을 뺀다
                WidgetSpan(
                  alignment: PlaceholderAlignment.middle,
                  child: MediaQuery.withNoTextScaling(
                    child: _GoalTag(goalLabel),
                  ),
                ),
              ],
            ],
          ),
          style: const TextStyle(fontSize: 16, color: AppColors.text),
        ),
      ),
      // 단백질과 탄수화물, 에너지 비율 (웹의 .body-target-list)
      _Bullets(target.lines, color: AppColors.text),
      // 어떻게 구했는지 (섭취기준 표의 값인지 식의 값인지, 몸무게를 어디서 가져왔는지)
      for (final hint in target.hints) _hint(hint),
      // 목표를 어떻게 넣었는지 (웹의 .body-goal-notes: 초록 글자의 점 줄)
      if (target.goalNotes.isNotEmpty)
        Padding(
          padding: const EdgeInsets.only(top: 6),
          child: _Bullets(target.goalNotes, color: AppColors.realText, gap: 2),
        ),
      // 체성분 기준 둘째 줄 (웹의 .body-comp-target: 위에 옅은 선)
      if (comp != null)
        Container(
          margin: const EdgeInsets.only(top: 12),
          padding: const EdgeInsets.only(top: 10),
          decoration: const BoxDecoration(
            border: Border(top: BorderSide(color: AppColors.barBack)),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text.rich(
                TextSpan(
                  children: [
                    const TextSpan(text: '체성분 기준 하루 '),
                    TextSpan(
                      text: formatCount(comp.kcal),
                      style: const TextStyle(
                        fontSize: 22.4,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const TextSpan(text: ' kcal'),
                  ],
                ),
                style: const TextStyle(fontSize: 16, color: AppColors.text),
              ),
              _hint(comp.hint),
            ],
          ),
        ),
    ];
  }

  // 몸 정보 칸들 (웹의 .body-form): 폼 전체의 문구, 몸 정보, 활동, 목표, 동의, [저장]과 그 아래의 문구
  // 칸마다 웹처럼 이름, 칸, 안내, 문구의 차례다
  List<Widget> _form(MyBody body) {
    final choices = body.choices;
    final weightCompHint = body.weightCompHint;
    final consentedOn = body.consentedOn;
    final askConsent = _askConsent(body);
    // 첫 문구에만 키를 단다 (칸 문구가 있으면 위의 첫 칸, 없으면 [저장] 아래나 [몸 정보 지우기] 아래의 문구)
    final first = _firstField(_fieldErrors);
    Widget errorsOf(String field) {
      return FieldErrors(
        _fieldErrors[field]?.map(keepWords).toList(),
        key: field == first ? _messageKey : null,
      );
    }

    // 고른 것을 바꾼다
    ValueChanged<String> pick(void Function(String value) set) {
      return (value) => setState(() => set(value));
    }

    return [
      errorsOf('form'),
      const _Heading('몸 정보'),
      _hint(
        '모든 칸을 비워 둘 수 있어요. 넣은 만큼 권장량이 맞춰져요. 나만 보고, 다른 회원에게도 운영자 화면에도 나오지 않아요.',
      ),
      _ChoiceGroup(
        legend: '성별',
        choices: choices.sex,
        value: _sex,
        onChanged: pick((value) => _sex = value),
      ),
      errorsOf('sex'),
      const FormLabel('출생 연도'),
      CommentInputField(
        controller: _birthYear,
        maxLength: 4,
        label: '출생 연도',
        number: true,
        hint: '예: 1990',
      ),
      _hint(
        '${body.yearFrom} ~ ${body.yearTo}. 섭취기준의 연령 구간을 고르는 데만 써요. 권장량은 ${body.adultAge}세 이상부터 나와요.',
      ),
      errorsOf('birthYear'),
      // 키와 몸무게는 한 줄에 둘 (웹의 .body-pair: 같은 폭, 사이 12)
      Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const FormLabel('키 (cm)'),
                CommentInputField(
                  controller: _height,
                  maxLength: 5,
                  label: '키 (cm)',
                  decimal: true,
                  hint: '예: 170.5',
                ),
              ],
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const FormLabel('몸무게 (kg)'),
                CommentInputField(
                  controller: _weight,
                  maxLength: 5,
                  label: '몸무게 (kg)',
                  decimal: true,
                  hint: '예: 65.2',
                ),
              ],
            ),
          ),
        ],
      ),
      errorsOf('heightCm'),
      errorsOf('weightKg'),
      // 권장량에 더 최근인 체성분 측정의 체중을 넣고 있을 때 (몸무게를 새로 넣어 저장하면 그 값을 쓴다)
      if (weightCompHint != null) _hint(weightCompHint),
      const _Heading('활동'),
      _ChoiceGroup(
        legend: '하루를 어떻게 보내나요',
        choices: choices.workStyle,
        value: _workStyle,
        onChanged: pick((value) => _workStyle = value),
      ),
      errorsOf('workStyle'),
      _ChoiceGroup(
        legend: '빠르게 걷기 이상의 운동',
        choices: choices.exerciseBand,
        value: _exerciseBand,
        onChanged: pick((value) => _exerciseBand = value),
      ),
      errorsOf('exerciseBand'),
      _ChoiceGroup(
        legend: '근력운동을 주 2회 이상 하나요',
        choices: choices.strengthTraining,
        value: _strength,
        onChanged: pick((value) => _strength = value),
      ),
      _hint('근력운동은 칼로리에는 쓰지 않고, 목표가 근육 늘리기나 감량일 때 단백질에 써요.'),
      errorsOf('strengthTraining'),
      const _Heading('목표'),
      _ChoiceGroup(
        legend: '무엇을 바라나요',
        choices: choices.goal,
        value: _goal,
        onChanged: pick((value) => _goal = value),
      ),
      _hint(
        '고르지 않으면 건강 유지예요. 감량은 하루 500 kcal를 덜고(1,200 kcal 아래로는 줄이지 않아요), 근육 늘리기는 칼로리는 그대로 두고 단백질을 늘려요. 키와 몸무게를 넣어야 반영돼요.',
      ),
      errorsOf('goal'),
      // 몸 정보는 건강에 관한 정보라서 처음 저장할 때 따로 동의를 받는다. 저장한 뒤에는 동의한 날
      if (askConsent) ...[
        Padding(
          padding: const EdgeInsets.only(top: 16),
          child: CheckboxListTile(
            value: _consent,
            onChanged: (checked) => setState(() => _consent = checked ?? false),
            controlAffinity: ListTileControlAffinity.leading,
            contentPadding: EdgeInsets.zero,
            dense: true,
            activeColor: AppColors.green,
            title: Text(
              keepWords(
                '몸 정보(성별, 출생 연도, 키, 몸무게, 활동, 목표)를 내 하루 권장량을 계산하는 데 쓰는 것에 동의해요. (필수)',
              ),
              style: TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ),
        ),
        _hint(
          '찍먹 서버에만 저장하고 AI에는 보내지 않아요. 아래의 "몸 정보 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
        ),
        errorsOf('consent'),
      ] else if (consentedOn != null)
        _hint('$consentedOn에 몸 정보에 동의했어요.'),
      // [저장] (웹의 form button: 가득 채우고 위로 24. 보내는 동안 웹처럼 "저장하는 중…")
      Padding(
        padding: const EdgeInsets.only(top: 24),
        child: GreenButton(
          text: _saving ? '저장하는 중…' : '저장',
          onPressed: _busy ? null : _save,
        ),
      ),
      FieldErrors(
        _saveFailure == null ? null : [keepWords(_saveFailure!)],
        key: first == null && _saveFailure != null ? _messageKey : null,
      ),
    ];
  }

  // 체성분 (웹의 몸 탭 아래쪽 .body-comps): 앱에서는 아직 넣지 못한다는 안내와 웹의 몸 탭을 여는 링크 (앱 안의 체성분은 뒤의 조각)
  // 그 아래 웹의 측정 목록 아래와 같은 안내 (측정이 없다, 체성분 기준이 왜 없는지. 서버가 웹과 같은 조건으로 고른다)
  Widget _compSection(MyBody body) {
    final compHint = body.compHint;
    return _Section(
      top: 24,
      children: [
        const _SectionTitle('체성분'),
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: Text.rich(
            TextSpan(
              children: [
                TextSpan(
                  text: keepWords('인바디 같은 체성분 결과지의 값은 아직 웹의 마이페이지에서 넣고 고쳐요. '),
                ),
                TextSpan(
                  text: keepWords('웹에서 열기'),
                  style: const TextStyle(
                    fontWeight: FontWeight.w600,
                    color: AppColors.green,
                    decoration: TextDecoration.underline,
                  ),
                  recognizer: _webTap,
                ),
              ],
            ),
            style: const TextStyle(fontSize: 13.6, color: AppColors.hint),
          ),
        ),
        if (compHint != null) _hint(compHint),
      ],
    );
  }

  // 몸 정보 지우기 (웹의 .body-delete: 위에 옅은 선, 안내, 흰 단추). 체성분 측정이 있으면 따로 지운다고 덧붙인다
  // (웹은 위의 "체성분 모두 지우기"를 가리키지만, 앱에는 아직 체성분 칸이 없어 웹의 마이페이지라고 쓴다)
  Widget _deleteSection(MyBody body) {
    return _Section(
      top: 32,
      children: [
        const _SectionTitle('몸 정보 지우기'),
        _hint(
          '넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요.'
          '${body.hasComps ? ' 체성분 측정은 따로 동의했으니 웹의 마이페이지에서 따로 지워요.' : ''}',
        ),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: OutlinedButton(
            onPressed: _busy ? null : _delete,
            style: OutlinedButton.styleFrom(
              foregroundColor: AppColors.text,
              side: const BorderSide(color: AppColors.backBorder),
              padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 18),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(8),
              ),
              textStyle: const TextStyle(fontSize: 16),
            ),
            child: Text(_deleting ? '지우는 중…' : '몸 정보 지우기'),
          ),
        ),
        FieldErrors(
          _deleteFailure == null ? null : [keepWords(_deleteFailure!)],
          key: _deleteFailure != null ? _messageKey : null,
        ),
      ],
    );
  }
}

// 저장하거나 지우지 못했을 때 단추 아래의 문구 (칸 검사가 아닌 실패)
// 서버가 문구를 줬으면 그대로, 회원 기능이 없는 서버(404)면 안내, 답을 받지 못했으면 연결을 보라고 한다
// 답을 받지 못해 됐는지 모를 때도 다시 누르라고 한다: 같은 값으로 다시 저장해도, 다시 지워도 한 번 한 것과 같다
String bodyFailureText(Object error, {required bool deleting}) {
  if (error is ApiException && error.notFound) {
    return deleting
        ? '지금은 몸 정보를 지울 수 없어요. 잠시 뒤에 다시 시도해 주세요.'
        : '지금은 몸 정보를 저장할 수 없어요. 잠시 뒤에 다시 시도해 주세요.';
  } else if (error is ApiException && error.message != null) {
    return error.message!;
  } else if (error is ApiException) {
    return deleting
        ? '몸 정보를 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.'
        : '몸 정보를 저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  } else {
    return deleting
        ? '몸 정보를 지우지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'
        : '몸 정보를 저장하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.';
  }
}

// 칼로리 옆의 목표 이름 (웹의 .body-goal: 옅은 초록 알약, 진한 초록 굵은 글자 13.6)
class _GoalTag extends StatelessWidget {
  const _GoalTag(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
      decoration: BoxDecoration(
        color: AppColors.goalBack,
        borderRadius: BorderRadius.circular(999),
      ),
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 13.6,
          fontWeight: FontWeight.w600,
          color: AppColors.realText,
        ),
      ),
    );
  }
}

// 점을 찍은 줄들 (웹의 ul: 왼쪽 18 안에 점, 글자 14.4). 권장량 아래의 두 줄과 목표의 문구가 쓴다
// gap: 줄 사이 (목표의 문구는 2, 웹의 li + li). 마지막 줄 아래로 2를 띄운다 (웹의 목록 아래 6에서 안내의 위 4를 뺀 것)
class _Bullets extends StatelessWidget {
  const _Bullets(this.lines, {required this.color, this.gap = 0});

  final List<String> lines;
  final Color color;
  final double gap;

  @override
  Widget build(BuildContext context) {
    final style = TextStyle(fontSize: 14.4, color: color);
    return Padding(
      padding: const EdgeInsets.only(bottom: 2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (var i = 0; i < lines.length; i++)
            Padding(
              padding: EdgeInsets.only(top: i == 0 ? 0 : gap),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  // 점은 화면 읽기 프로그램이 읽지 않는다
                  ExcludeSemantics(
                    child: SizedBox(width: 18, child: Text('•', style: style)),
                  ),
                  Expanded(child: Text(keepWords(lines[i]), style: style)),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

// 하나를 고르는 묶음 (웹의 fieldset.choice): 굵은 이름과 동그라미 칸들, 칸마다 한 줄 (웹의 label.checkbox)
// 글을 눌러도 고를 수 있다. 아무것도 고르지 않은 채로 둘 수 있고(value가 null), 한 번 고르면 웹처럼 고르지 않은 채로 되돌리지 못한다
class _ChoiceGroup extends StatelessWidget {
  const _ChoiceGroup({
    required this.legend,
    required this.choices,
    required this.value,
    required this.onChanged,
  });

  final String legend;
  final List<BodyChoice> choices;
  final String? value;
  final ValueChanged<String> onChanged;

  @override
  Widget build(BuildContext context) {
    // RadioGroup: 안의 동그라미 칸들이 한 값을 나눠 쓰고, 하나를 고르면 onChanged를 부른다
    // 화면 읽기 프로그램은 묶음 하나로 보고 이름(legend)을 읽는다 (웹의 fieldset과 legend). 이름 글자는 따로 읽지 않는다
    return Semantics(
      label: legend,
      container: true,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          ExcludeSemantics(child: FormLabel(legend)),
          RadioGroup<String>(
            groupValue: value,
            onChanged: (picked) {
              if (picked != null) {
                onChanged(picked);
              }
            },
            child: Column(
              children: [
                for (final choice in choices)
                  RadioListTile<String>(
                    value: choice.value,
                    controlAffinity: ListTileControlAffinity.leading,
                    contentPadding: EdgeInsets.zero,
                    dense: true,
                    activeColor: AppColors.green,
                    title: Text(
                      keepWords(choice.label),
                      style: const TextStyle(
                        fontSize: 16,
                        color: AppColors.text,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

// 몸 정보 칸 사이의 제목: 몸 정보, 활동, 목표 (웹의 .body-form h2: 위 24, 아래 4, 16.8 굵게)
class _Heading extends StatelessWidget {
  const _Heading(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 24, bottom: 4),
      child: Semantics(
        header: true,
        child: Text(
          text,
          style: const TextStyle(
            fontSize: 16.8,
            fontWeight: FontWeight.w700,
            color: AppColors.text,
          ),
        ),
      ),
    );
  }
}

// 위에 옅은 선을 긋고 나눈 칸 (웹의 .account-section: 선 위로 top, 선 아래 16)
class _Section extends StatelessWidget {
  const _Section({required this.top, required this.children});

  final double top;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: EdgeInsets.only(top: top),
      padding: const EdgeInsets.only(top: 16),
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: children,
      ),
    );
  }
}

// 나눈 칸의 제목: 체성분, 몸 정보 지우기 (웹의 .account-section h2: 여백 없이 16 굵게)
class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      header: true,
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.w700,
          color: AppColors.text,
        ),
      ),
    );
  }
}

// 몸 탭의 안내 글 (웹의 .hint). 웹의 회원 화면(.member-page)처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
Widget _hint(String text) {
  return Hint(keepWords(text));
}
