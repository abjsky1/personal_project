import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'meal_fields.dart';
import 'models.dart';
import 'styles.dart';

// 체성분 직접 입력과 측정 고치기 (JM-147). 웹의 체성분 화면(member/body-composition.jsp와 comp-field.jspf)과 같은 칸, 같은 문구, 같은 차례다
// 안내, 검사일과 검사 시각, 기본 칸 넷(체중, 골격근량, 체지방량, 체지방률), 접어 둔 연구항목과 더 보기, 처음 넣을 때의 동의, [저장]
// 칸 검사와 맞춰 보기(체수분, 단백질, 무기질, 체지방량의 합이 체중과 맞는지 같은 것)는 서버가 웹과 같은 규칙으로 하고, 앱은 서버가 준 것을 그린다:
// 칸마다의 문구, 어긋난 검사의 상자, 노란 칸과 "확인", 비워 두어 서버가 계산한 값. 어긋난 채로 두려면 [이대로 저장]
// 고치기는 몸 탭의 측정 줄을 누르면 열린다. 받은 측정의 칸과 맞춰 본 결과를 웹의 측정 화면처럼 보이고, 맨 아래에 [측정 지우기]
// 저장하거나 지우면 서버가 돌려준 몸을 들고 몸 탭으로 돌아간다 (몸 탭이 목록과 알림을 다시 그린다. 웹은 몸 화면을 다시 연다)
// 긴 글은 웹의 회원 화면(.member-page의 word-break: keep-all)처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
class CompFormPage extends StatefulWidget {
  const CompFormPage({
    super.key,
    required this.api,
    required this.hasComps,
    this.compId,
  });

  final ApiClient api;
  // 측정이 이미 있는지. 없으면 처음 넣는 것이라 동의 칸을 보인다 (웹과 같다)
  final bool hasComps;
  // 고치는 측정의 번호 (몸 탭의 줄). 넣기면 null
  final int? compId;

  @override
  State<CompFormPage> createState() => _CompFormPageState();
}

// 숫자 칸 하나 (웹이 comp-field.jspf에 넘기는 f, fl, fu, fp, fm과 같다)
// name: 칸 이름 (서버의 BodyCompForm 필드) / label: 이름 / unit: 단위 (없으면 빈 글자) / example: 칸의 예
// integer: 정수만 받는 칸 (웹의 inputmode="numeric". 서버도 정수만 받는다). 아니면 소수 칸 (웹의 inputmode="decimal")
class CompFieldSpec {
  const CompFieldSpec(
    this.name,
    this.label,
    this.unit,
    this.example, {
    this.integer = false,
  });

  final String name;
  final String label;
  final String unit;
  final String example;
  final bool integer;

  // 칸 위의 이름: "체중 (kg)". 단위가 없으면 이름만 (내장지방레벨, 복부지방률)
  String get title => unit.isEmpty ? label : '$label ($unit)';
}

// 펼쳐 둔 기본 칸 (웹의 첫 .comp-grid)
const List<CompFieldSpec> compBasicFields = [
  CompFieldSpec('weightKg', '체중', 'kg', '예: 68.0'),
  CompFieldSpec('skeletalMuscleKg', '골격근량', 'kg', '예: 30.1'),
  CompFieldSpec('bodyFatKg', '체지방량', 'kg', '예: 13.6'),
  CompFieldSpec('bodyFatPct', '체지방률', '%', '예: 20.0'),
];

// 연구항목 (웹의 첫 details. 서버의 BodyCompController.RESEARCH와 같은 칸)
const List<CompFieldSpec> compResearchFields = [
  CompFieldSpec('fatFreeMassKg', '제지방량', 'kg', '예: 54.4'),
  CompFieldSpec('bmrKcal', '기초대사량', 'kcal', '예: 1545', integer: true),
  CompFieldSpec('visceralFatLevel', '내장지방레벨', '', '예: 6', integer: true),
  CompFieldSpec('waistCm', '허리둘레', 'cm', '예: 82.5'),
  CompFieldSpec('waistHipRatio', '복부지방률', '', '예: 0.88'),
];

// 더 보기 (웹의 둘째 details. 서버의 BodyCompController.MORE에서 기종을 뺀 칸. 기종은 그 아래 한 줄)
const List<CompFieldSpec> compMoreFields = [
  CompFieldSpec('totalBodyWaterL', '체수분', 'L', '예: 39.9'),
  CompFieldSpec('proteinKg', '단백질', 'kg', '예: 10.7'),
  CompFieldSpec('mineralKg', '무기질', 'kg', '예: 3.77'),
  CompFieldSpec('bmi', 'BMI', 'kg/m²', '예: 22.6'),
  CompFieldSpec('inbodyScore', '인바디점수', '점', '예: 78', integer: true),
  CompFieldSpec('phaseAngleDeg', '위상각', '°', '예: 5.8'),
];

// 보내는 중인 일: [저장], [이대로 저장], [측정 지우기]. 누른 단추에만 기다리는 글자를 쓴다 (웹의 wait-script.jspf와 같다)
enum _Sending { save, accept, delete }

class _CompFormPageState extends State<CompFormPage> {
  // 숫자 칸과 기종 칸에 쓴 것 (칸 이름 → 칸. 화면의 차례대로)
  final Map<String, TextEditingController> _fields = {
    for (final spec in [
      ...compBasicFields,
      ...compResearchFields,
      ...compMoreFields,
    ])
      spec.name: TextEditingController(),
    'deviceModel': TextEditingController(),
  };
  // 검사일 (넣기는 오늘. 웹과 같다)과 검사 시각 (비워 둘 수 있다)
  DateTime _day = koreaToday();
  TimeOfDay? _time;
  // 고치는 측정을 받았는지 (넣기는 받을 것이 없어 처음부터 true)와 받다가 난 오류
  late bool _loaded = widget.compId == null;
  Object? _loadError;
  // 칸을 채우고 맞춰 본 결과 (고치기를 열 때 받거나, 저장하다 어긋난 칸이 있어 서버가 준 것). 없으면 null
  // 다시 저장할 때까지 그대로 둔다 (웹도 다시 저장할 때까지 화면이 그대로다)
  CompCheck? _check;
  // 서버가 준 칸마다의 문구 (칸 이름 → 문구들. 폼 전체의 문구는 "form")
  Map<String, List<String>> _fieldErrors = {};
  // [저장] 아래의 문구, [측정 지우기] 아래의 문구 (칸과 상관없는 실패)
  String? _failure;
  String? _deleteFailure;
  // 처음 넣을 때의 동의 칸. 측정이 있다고 알았어도 서버가 동의를 물었으면 보인다 (그사이 다른 곳에서 체성분을 모두 지웠을 때)
  bool _consent = false;
  bool _consentAsked = false;
  // 보내는 중인 일 (그동안 단추와 칸을 모두 막고, 화면을 나가지 않는다). 보내지 않을 때는 null
  _Sending? _sending;
  // 이 화면에서 보낸 넣기 가운데 답을 받지 못해 저장됐을 수도 있는 것이 있었는지 (JM-147 PR 전 검토, 피드백 남기기의 _maybeSaved와 같다)
  // 있었으면 그 뒤의 실패에도 목록을 보라는 문구를 붙인다: 다시 넣다 "이 검사일시의 측정이 이미 있어요"를 보고
  // 검사 시각을 넣어 또 넣으면 같은 측정이 둘 남는다
  bool _maybeSaved = false;
  // 연구항목과 더 보기를 펼쳤는지
  bool _researchOpen = false;
  bool _moreOpen = false;
  // 첫 문구를 그린 자리 (실패하면 이 문구가 보이게 화면을 움직인다)
  final GlobalKey _messageKey = GlobalKey();

  // 문구를 보일 칸의 이름, 화면의 위에서부터 (폼 전체의 문구는 폼 맨 위, 동의는 [저장] 바로 위)
  static final List<String> _shownFields = [
    'form',
    'measuredDate',
    'measuredTime',
    for (final spec in [
      ...compBasicFields,
      ...compResearchFields,
      ...compMoreFields,
    ])
      spec.name,
    'deviceModel',
    'consent',
  ];

  @override
  void initState() {
    super.initState();
    if (widget.compId != null) {
      _load();
    }
  }

  @override
  void dispose() {
    for (final controller in _fields.values) {
      controller.dispose();
    }
    super.dispose();
  }

  bool get _busy => _sending != null;

  // 고치는 측정을 받아 칸을 채운다 (비워 두어 서버가 계산한 칸은 비운 채로 두고, 그 아래에 계산한 값. 웹의 측정 화면과 같다)
  Future<void> _load() async {
    try {
      final comp = await widget.api.fetchComp(widget.compId!);
      if (!mounted) {
        return;
      }
      setState(() {
        _fill(comp);
        _loaded = true;
        _loadError = null;
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _loadError = error;
      });
    }
  }

  // 안내 화면의 [다시 시도]
  void _retry() {
    setState(() {
      _loadError = null;
    });
    _load();
  }

  // 받은 측정으로 칸을 채운다
  void _fill(CompDetail comp) {
    final form = comp.form;
    for (final entry in _fields.entries) {
      entry.value.text = form[entry.key] ?? '';
    }
    final day = DateTime.tryParse(form['measuredDate'] ?? '');
    if (day != null) {
      _day = DateTime(day.year, day.month, day.day);
    }
    _time = _timeOf(form['measuredTime']);
    _check = comp.check;
    _openGroups();
  }

  // 접어 둔 묶음은 넣은 값이나 칸의 문구, 노란 칸이 있으면 펼친다 (서버의 BodyCompController.addOpen과 같은 규칙. 펼친 것은 접지 않는다)
  void _openGroups() {
    bool needs(List<String> names) {
      return names.any(
        (name) =>
            (_fields[name]?.text.trim().isNotEmpty ?? false) ||
            (_fieldErrors[name]?.isNotEmpty ?? false) ||
            (_check?.flagged(name) ?? false),
      );
    }

    _researchOpen =
        _researchOpen ||
        needs([for (final spec in compResearchFields) spec.name]);
    _moreOpen =
        _moreOpen ||
        needs([for (final spec in compMoreFields) spec.name, 'deviceModel']);
  }

  // 동의 칸을 보이는지: 측정이 하나도 없을 때 (처음 넣기). 서버가 동의를 물었으면 측정이 있다고 알았어도 보인다
  bool get _askConsent => !widget.hasComps || _consentAsked;

  // 보낼 값: 칸 이름 → 칸에 쓴 그대로 (검사일 "2026-12-14", 검사 시각 "07:30"이나 null). 맞는 값인지는 서버가 본다
  Map<String, String?> _values() {
    final time = _time;
    return {
      'measuredDate': compDateText(_day),
      'measuredTime': time == null ? null : compTimeText(time),
      for (final entry in _fields.entries) entry.key: entry.value.text,
    };
  }

  // [저장]과 [이대로 저장] (accept). 저장하면 서버가 돌려준 몸을 들고 몸 탭으로 돌아간다
  // 저장하지 못했으면 쓴 것을 그대로 두고 문구를 보인다. 칸 검사에 걸렸으면 칸마다, 맞춰 보기에 걸렸으면 폼 맨 위의 문구와 어긋난 검사의 상자
  // 로그인이 끝났으면(401) ApiClient가 휴대폰의 로그인을 지우고, [저장] 아래에 다시 로그인하라는 문구가 보인다
  Future<void> _save({required bool accept}) async {
    if (_busy) {
      return;
    }
    FocusScope.of(context).unfocus();
    final consent = _askConsent && _consent;
    setState(() {
      _sending = accept ? _Sending.accept : _Sending.save;
      _fieldErrors = {};
      _failure = null;
      _deleteFailure = null;
    });
    try {
      final body = await widget.api.saveComp(
        widget.compId,
        _values(),
        consent: consent,
        accept: accept,
      );
      if (!mounted) {
        return;
      }
      Navigator.of(context).pop(body);
    } catch (error) {
      if (widget.compId == null && compMaybeSaved(error)) {
        _maybeSaved = true;
      }
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = null;
        // 화면에 없는 칸 이름의 문구(서버가 칸을 더했는데 이 앱이 아직 모를 때)는 [저장] 아래에 모은다
        // 앞서 보낸 넣기가 저장됐을 수도 있으면 목록을 보라는 문구도 [저장] 아래에 (같은 검사일시의 문구가 나올 때)
        final others = [
          if (error is ApiException) ..._otherMessages(error.fieldErrors),
          if (_maybeSaved) compMaybeSavedText,
        ];
        if (error is ApiException &&
            (_firstField(error.fieldErrors) != null ||
                _otherMessages(error.fieldErrors).isNotEmpty)) {
          _fieldErrors = error.fieldErrors;
          _failure = others.isEmpty ? null : others.join('\n');
          // 맞춰 본 결과. 칸 검사에 걸려 맞춰 보기 전에 멈췄으면 없다 (웹도 그때는 노란 칸과 상자가 사라진다)
          final check = error.body?['check'];
          _check = check is Map<String, dynamic>
              ? CompCheck.fromJson(check)
              : null;
          if (error.fieldErrors.containsKey('consent')) {
            _consentAsked = true;
          }
          _openGroups();
        } else {
          _failure = compFailureText(
            error,
            deleting: false,
            maybeSaved: _maybeSaved,
          );
        }
      });
      _reveal();
    }
  }

  // [측정 지우기]: 웹의 단추처럼 묻지 않고 바로 지운다. 지우면 서버가 돌려준 몸을 들고 몸 탭으로 돌아간다
  Future<void> _delete() async {
    final id = widget.compId;
    if (id == null || _busy) {
      return;
    }
    FocusScope.of(context).unfocus();
    setState(() {
      _sending = _Sending.delete;
      _fieldErrors = {};
      _failure = null;
      _deleteFailure = null;
    });
    try {
      final body = await widget.api.deleteComp(id);
      if (!mounted) {
        return;
      }
      Navigator.of(context).pop(body);
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = null;
        _deleteFailure = compFailureText(error, deleting: true);
      });
      _reveal();
    }
  }

  // 첫 문구가 보이게 화면을 움직인다 (이미 보이면 그대로 둔다). 다시 그린 뒤라야 자리를 안다
  void _reveal() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        return;
      }
      _messageKey.currentContext?.findRenderObject()?.showOnScreen(
        duration: const Duration(milliseconds: 200),
        curve: Curves.easeOut,
      );
    });
  }

  // 검사일 칸: 휴대폰의 날짜 고르기 창. 고를 수 있는 날은 2000년 1월 1일부터 오늘까지 (웹의 min, 서버의 검사와 같다)
  Future<void> _pickDay() async {
    final today = koreaToday();
    final first = DateTime(2000, 1, 1);
    var initial = _day;
    if (initial.isAfter(today)) {
      initial = today;
    }
    if (initial.isBefore(first)) {
      initial = first;
    }
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: first,
      lastDate: today,
      currentDate: today,
      helpText: '검사일',
    );
    if (picked != null && mounted) {
      setState(() {
        _day = DateTime(picked.year, picked.month, picked.day);
      });
    }
  }

  // 검사 시각 칸: 휴대폰의 시각 고르기 창. 칸과 목록처럼 24시간으로 보인다 (07:30)
  Future<void> _pickTime() async {
    final now = koreaNow();
    final picked = await showTimePicker(
      context: context,
      initialTime: _time ?? TimeOfDay(hour: now.hour, minute: now.minute),
      helpText: '검사 시각',
      builder: (context, child) {
        return MediaQuery(
          data: MediaQuery.of(context).copyWith(alwaysUse24HourFormat: true),
          child: child!,
        );
      },
    );
    if (picked != null && mounted) {
      setState(() {
        _time = picked;
      });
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
    // 저장하거나 지우는 동안은 뒤로 가지 않는다 (JM-147 PR 전 검토. 뒤로 단추, 안드로이드의 뒤로, 아이폰의 밀어서 뒤로 모두):
    // 나가면 받은 몸과 알림이 버려지고, 몸 탭이 바로 다시 받는 목록이 아직 끝나지 않은 저장보다 먼저 읽혀 새 줄이 빠질 수 있다.
    // 나가는 화면이 닫히는 동안 답이 오면 아래의 화면을 닫을 수도 있다. 답은 길어야 15초(ApiClient의 시간 제한) 뒤에 온다
    return PopScope(
      canPop: !_busy,
      child: Scaffold(
        appBar: AppBar(
          title: Text(widget.compId == null ? '체성분 직접 입력' : '체성분 측정'),
        ),
        body: _page(),
      ),
    );
  }

  Widget _page() {
    if (!_loaded) {
      final error = _loadError;
      if (error == null) {
        return const Center(child: CircularProgressIndicator());
      }
      return MessageView(
        text: compLoadFailureText(error),
        onRetry: compLoadRetryable(error) ? _retry : null,
      );
    }
    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 32),
      children: [
        // 몸 탭과 같은 폭을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
        Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 400),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                // 보내는 중에는 칸을 누를 수 없다 (보낸 뒤에 쓴 것이 저장한 값과 섞이지 않게)
                IgnorePointer(
                  ignoring: _busy,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: _form(),
                  ),
                ),
                if (widget.compId != null) _deleteSection(),
              ],
            ),
          ),
        ),
      ],
    );
  }

  // 칸들과 [저장] (웹의 form.comp-form). 칸마다 웹처럼 이름, 칸, 계산한 값, 문구의 차례다
  List<Widget> _form() {
    final mismatches = _check?.mismatches ?? const <CompMismatch>[];
    final time = _time;
    // 첫 문구에만 키를 단다 (칸 문구가 있으면 위의 첫 칸, 없으면 [저장] 아래의 문구)
    final first = _firstField(_fieldErrors);
    return [
      _hint(
        '인바디 같은 체성분 결과지의 값을 옮겨 적어요. 검사일 말고는 비워 둘 수 있어요. 제지방량, 체지방률, BMI는 비워 두면 다른 칸으로 계산해 채워요 (BMI는 몸 정보의 키로).',
      ),
      _errorsOf('form', first),
      // 맞춰 보기에 걸린 것: 무엇이 어긋났는지. 칸은 아래에서 노랗게
      if (mismatches.isNotEmpty) _MismatchBox(mismatches),
      // 검사일과 검사 시각은 한 줄에 둘 (웹의 .body-pair: 같은 폭, 사이 12)
      Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const FormLabel('검사일'),
                _WhenBox(
                  label: '검사일',
                  text: mealDayBoxText(_day),
                  value: '${_day.year}년 ${_day.month}월 ${_day.day}일',
                  icon: Icons.calendar_today_outlined,
                  onTap: _pickDay,
                ),
              ],
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const FormLabel('검사 시각 (비워도 돼요)'),
                _WhenBox(
                  label: '검사 시각',
                  text: time == null ? '--:--' : compTimeText(time),
                  value: time == null ? '비어 있음' : compTimeText(time),
                  icon: Icons.schedule,
                  onTap: _pickTime,
                  onClear: time == null
                      ? null
                      : () => setState(() => _time = null),
                ),
              ],
            ),
          ),
        ],
      ),
      _errorsOf('measuredDate', first),
      _errorsOf('measuredTime', first),
      _grid(compBasicFields, first),
      _Group(
        title: '연구항목 (제지방량, 기초대사량, 내장지방레벨, 허리둘레, 복부지방률)',
        open: _researchOpen,
        onToggle: () => setState(() => _researchOpen = !_researchOpen),
        children: [_grid(compResearchFields, first)],
      ),
      _Group(
        title: '더 보기 (체수분, 단백질, 무기질, BMI, 인바디점수, 위상각, 기종)',
        open: _moreOpen,
        onToggle: () => setState(() => _moreOpen = !_moreOpen),
        children: [_grid(compMoreFields, first), _deviceField(first)],
      ),
      // 체성분은 건강에 관한 정보라서 처음 넣을 때 따로 동의를 받는다. 모두 지우면 동의를 거두는 것과 같다
      if (_askConsent) ...[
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
                '체성분 측정값을 내 기록과 체성분 기준 하루 칼로리를 계산하는 데 쓰는 것에 동의해요. (필수)',
              ),
              style: const TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ),
        ),
        _hint(
          '찍먹 서버에만 저장하고 AI에는 보내지 않아요. 몸 화면의 "체성분 모두 지우기"를 누르면 바로 지워져요 (동의를 거두는 것과 같아요).',
        ),
        _errorsOf('consent', first),
      ],
      // [저장]과, 어긋난 검사가 있으면 [이대로 저장] (웹의 .comp-buttons: 위 20에 단추의 위 24, 사이 8, 같은 폭)
      Padding(
        padding: const EdgeInsets.only(top: 44),
        child: Row(
          children: [
            Expanded(
              child: GreenButton(
                text: _sending == _Sending.save ? '저장하는 중…' : '저장',
                onPressed: _busy ? null : () => _save(accept: false),
              ),
            ),
            if (mismatches.isNotEmpty) ...[
              const SizedBox(width: 8),
              Expanded(
                child: PlainButton(
                  text: _sending == _Sending.accept ? '저장하는 중…' : '이대로 저장',
                  onPressed: _busy ? null : () => _save(accept: true),
                ),
              ),
            ],
          ],
        ),
      ),
      FieldErrors(
        _failure == null ? null : [keepWords(_failure!)],
        key: first == null && _failure != null ? _messageKey : null,
      ),
    ];
  }

  // 그 칸의 빨간 문구들. 첫 문구에만 키를 단다
  Widget _errorsOf(String field, String? first) {
    return FieldErrors(
      _fieldErrors[field]?.map(keepWords).toList(),
      key: field == first ? _messageKey : null,
    );
  }

  // 칸을 둘씩 한 줄에 (웹의 .comp-grid: 같은 폭, 사이 12). 홀수면 마지막 칸은 왼쪽 반에
  Widget _grid(List<CompFieldSpec> specs, String? first) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (var i = 0; i < specs.length; i += 2)
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Expanded(child: _field(specs[i], first)),
              const SizedBox(width: 12),
              Expanded(
                child: i + 1 < specs.length
                    ? _field(specs[i + 1], first)
                    : const SizedBox.shrink(),
              ),
            ],
          ),
      ],
    );
  }

  // 숫자 칸 하나 (웹의 comp-field.jspf): 이름(걸린 칸은 "확인"), 칸(걸린 칸은 노랗게), 비워 두어 계산한 값, 문구
  Widget _field(CompFieldSpec spec, String? first) {
    final controller = _fields[spec.name]!;
    final flagged = _check?.flagged(spec.name) ?? false;
    final computed = _check?.computed[spec.name];
    // 단위는 %만 붙여 쓰고 나머지는 띄운다 (20.9%, 55.0 kg)
    final unit = spec.unit.isEmpty
        ? ''
        : spec.unit == '%'
        ? '%'
        : ' ${spec.unit}';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _CompLabel(spec.title, flagged: flagged),
        CommentInputField(
          controller: controller,
          maxLength: 8,
          label: spec.title,
          wholeNumber: spec.integer,
          decimal: !spec.integer,
          hint: spec.example,
          flagged: flagged,
        ),
        // 서버가 계산한 값은 칸을 비워 둔 동안만 보인다 (칸에 쓰면 그 값으로 저장하니 숨긴다)
        if (computed != null)
          ValueListenableBuilder<TextEditingValue>(
            valueListenable: controller,
            builder: (context, value, child) {
              if (value.text.trim().isNotEmpty) {
                return const SizedBox.shrink();
              }
              return _hint('비워 두어 계산한 값: $computed$unit');
            },
          ),
        _errorsOf(spec.name, first),
      ],
    );
  }

  // 기종 칸 (더 보기의 맨 아래, 한 줄 가득)
  Widget _deviceField(String? first) {
    final flagged = _check?.flagged('deviceModel') ?? false;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _CompLabel('기종', flagged: flagged),
        CommentInputField(
          controller: _fields['deviceModel']!,
          maxLength: 30,
          label: '기종',
          hint: '예: InBody270S',
          flagged: flagged,
        ),
        _errorsOf('deviceModel', first),
      ],
    );
  }

  // 이 측정 지우기 (고치기만. 웹과 같이 위에 옅은 선, 안내, 흰 단추)
  Widget _deleteSection() {
    return LineSection(
      top: 32,
      children: [
        const SectionTitle('이 측정 지우기'),
        _hint('이 측정 한 줄을 바로 지워요. 되돌릴 수 없어요.'),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: PlainButton(
            text: _sending == _Sending.delete ? '지우는 중…' : '측정 지우기',
            onPressed: _busy ? null : _delete,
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

// 검사일 글자 (서버로 보내는 모양: 2026-12-14)
String compDateText(DateTime day) {
  final month = day.month.toString().padLeft(2, '0');
  final date = day.day.toString().padLeft(2, '0');
  return '${day.year}-$month-$date';
}

// 검사 시각 글자 (서버로 보내는 모양이자 칸과 목록의 모양: 07:30)
String compTimeText(TimeOfDay time) {
  final hour = time.hour.toString().padLeft(2, '0');
  final minute = time.minute.toString().padLeft(2, '0');
  return '$hour:$minute';
}

// 서버가 준 검사 시각 ("07:30")을 시각으로. 없거나 모양이 다르면 null
TimeOfDay? _timeOf(String? text) {
  final parts = (text ?? '').split(':');
  if (parts.length != 2) {
    return null;
  }
  final hour = int.tryParse(parts[0]);
  final minute = int.tryParse(parts[1]);
  if (hour == null || minute == null) {
    return null;
  }
  return TimeOfDay(hour: hour, minute: minute);
}

// 실패했지만 넣은 측정이 저장됐을 수도 있는지 (JM-147 PR 전 검토, 피드백 남기기의 feedbackMaybeSaved와 같은 기준)
// - 답을 받지 못함 (시간 초과, 끊긴 연결, 답을 읽지 못함): 서버가 저장하고 답만 오지 못했을 수 있다
// - 서버 앞단(nginx)의 502, 504: 뒤의 서버가 저장한 뒤에 연결이 끊겼을 수 있다
// 저장되지 않은 것이 확실한 실패: 서버가 거절한 답 (400 칸 검사, 404, 401 등)
// 고치기와 지우기는 다시 해도 한 번 한 것과 같아서 보지 않는다 (넣기만 부른다)
bool compMaybeSaved(Object error) {
  if (error is ApiException) {
    return error.statusCode == 502 || error.statusCode == 504;
  } else {
    return true;
  }
}

// 넣기가 저장됐는지 모를 때 [저장] 아래의 문구. 그 뒤에 다시 넣다 같은 검사일시의 문구를 보면 앞서 보낸 것이 저장된 것일 수 있다
const String compMaybeSavedText =
    '답을 받지 못해 측정이 저장됐는지 알 수 없어요. 몸 탭의 체성분 목록에 없으면 다시 저장해 주세요.';

// 저장하거나 지우지 못했을 때 단추 아래의 문구 (칸 검사가 아닌 실패. 몸 정보의 bodyFailureText와 같은 규칙)
// 회원 기능이 없는 서버(404 NOT_FOUND)면 안내, 서버가 문구를 줬으면 그대로 (그사이 지운 측정의 BODY_COMP_NOT_FOUND, 로그인이 끝남),
// 넣기가 저장됐을 수도 있으면(maybeSaved: 이번 실패나 이 화면에서 앞서 보낸 넣기) 목록을 보라고 한다,
// 답을 받지 못했으면 연결을 보라고 한다 (고치기와 지우기는 다시 해도 한 번 한 것과 같다). 몸 탭의 [체성분 모두 지우기]도 이 문구를 쓴다
String compFailureText(
  Object error, {
  required bool deleting,
  bool maybeSaved = false,
}) {
  if (error is ApiException &&
      error.notFound &&
      error.code != 'BODY_COMP_NOT_FOUND') {
    return deleting
        ? '지금은 체성분 측정을 지울 수 없어요. 잠시 뒤에 다시 시도해 주세요.'
        : '지금은 체성분 측정을 저장할 수 없어요. 잠시 뒤에 다시 시도해 주세요.';
  } else if (error is ApiException && error.message != null) {
    return error.message!;
  } else if (maybeSaved && !deleting) {
    return compMaybeSavedText;
  } else if (error is ApiException) {
    return deleting
        ? '측정을 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.'
        : '체성분 측정을 저장하지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  } else {
    return deleting
        ? '측정을 지우지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.'
        : '체성분 측정을 저장하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.';
  }
}

// 고치는 측정을 받지 못했을 때 화면 가운데의 안내
// 그사이 지웠거나 다른 회원의 측정이면 서버의 문구, 로그인이 끝났으면 다시 로그인하라는 문구, 그 밖은 [다시 시도]와 함께
String compLoadFailureText(Object error) {
  if (error is ApiException &&
      error.code == 'BODY_COMP_NOT_FOUND' &&
      error.message != null) {
    return error.message!;
  } else if (error is ApiException && error.statusCode == 401) {
    return error.message ?? loginEndedText;
  } else {
    return '측정을 불러오지 못했어요.';
  }
}

// 다시 받아 볼 만한지 (없는 측정과 끝난 로그인은 다시 받아도 같다)
bool compLoadRetryable(Object error) {
  return !(error is ApiException &&
      (error.code == 'BODY_COMP_NOT_FOUND' || error.statusCode == 401));
}

// 맞춰 보기에 걸린 칸과 측정의 "확인" 꼬리표 (웹의 .comp-flag-tag: 옅은 노랑 바탕, 진한 노랑 굵은 글자 12, 왼쪽 4 띄움)
// 색만으로 알리지 않게 글자를 함께 둔다. 체성분 칸의 이름 옆과 몸 탭의 측정 줄에 쓴다
class CompFlagTag extends StatelessWidget {
  const CompFlagTag({super.key});

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: const EdgeInsets.only(left: 4),
      padding: const EdgeInsets.symmetric(horizontal: 6),
      decoration: BoxDecoration(
        color: AppColors.flagTagBack,
        borderRadius: BorderRadius.circular(6),
      ),
      child: const Text(
        '확인',
        style: TextStyle(
          fontSize: 12,
          fontWeight: FontWeight.w600,
          color: AppColors.flagTagText,
        ),
      ),
    );
  }
}

// 칸 이름 (웹의 label: 굵게, 위 16, 아래 4). 맞춰 보기에 걸린 칸은 이름 옆에 "확인"
class _CompLabel extends StatelessWidget {
  const _CompLabel(this.text, {required this.flagged});

  final String text;
  final bool flagged;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 16, bottom: 4),
      child: Text.rich(
        TextSpan(
          children: [
            TextSpan(text: text),
            if (flagged) ...[
              const TextSpan(text: ' '),
              // WidgetSpan은 안의 화면을 글자 크기 배율만큼 키운다. 안의 글자가 한 번 더 커지지 않게 배율을 뺀다
              WidgetSpan(
                alignment: PlaceholderAlignment.middle,
                child: MediaQuery.withNoTextScaling(child: const CompFlagTag()),
              ),
            ],
          ],
        ),
        style: const TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.w600,
          color: AppColors.text,
        ),
      ),
    );
  }
}

// 어긋난 검사의 상자 (웹의 .comp-mismatch: 위 12, 안쪽 12와 14, 왼쪽에 노란 띠 4, 모서리 8, 옅은 노랑 바탕)
// 굵은 제목, 검사마다 점 찍은 줄 (14.4), 결과지가 맞으면 [이대로 저장]을 누르라는 안내
class _MismatchBox extends StatelessWidget {
  const _MismatchBox(this.mismatches);

  final List<CompMismatch> mismatches;

  @override
  Widget build(BuildContext context) {
    const lineStyle = TextStyle(fontSize: 14.4, color: AppColors.text);
    return Semantics(
      liveRegion: true,
      container: true,
      child: Container(
        margin: const EdgeInsets.only(top: 12),
        padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 14),
        decoration: BoxDecoration(
          color: AppColors.flagBack,
          borderRadius: BorderRadius.circular(8),
          border: const Border(
            left: BorderSide(color: AppColors.flagLine, width: 4),
          ),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              keepWords('결과지와 한 번 더 확인해 주세요'),
              style: const TextStyle(
                fontSize: 16,
                fontWeight: FontWeight.w700,
                color: AppColors.text,
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 6),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (final mismatch in mismatches)
                    Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        // 점은 화면 읽기 프로그램이 읽지 않는다
                        const ExcludeSemantics(
                          child: SizedBox(
                            width: 18,
                            child: Text('•', style: lineStyle),
                          ),
                        ),
                        Expanded(
                          child: Text(
                            keepWords(mismatch.message),
                            style: lineStyle,
                          ),
                        ),
                      ],
                    ),
                ],
              ),
            ),
            Text(
              keepWords('결과지가 맞을 수도 있어요. 결과지와 같으면 "이대로 저장"을 눌러 주세요.'),
              style: const TextStyle(fontSize: 13.6, color: AppColors.hint),
            ),
          ],
        ),
      ),
    );
  }
}

// 검사일과 검사 시각 칸 (웹의 날짜 칸, 시각 칸: 칸 폭을 채우고, 글자와 오른쪽의 그림). 누르면 휴대폰의 고르기 창을 연다
// 화면 읽기에는 칸 이름과 고른 값을 읽는 단추 하나로 알린다 (먹은 날 칸과 같다)
// onClear가 있으면 오른쪽에 지우기 단추 (고른 검사 시각을 다시 비운다. 웹의 시각 칸도 지울 수 있다)
class _WhenBox extends StatelessWidget {
  const _WhenBox({
    required this.label,
    required this.text,
    required this.value,
    required this.icon,
    required this.onTap,
    this.onClear,
  });

  final String label;
  final String text;
  final String value;
  final IconData icon;
  final VoidCallback onTap;
  final VoidCallback? onClear;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 48,
      decoration: BoxDecoration(
        border: Border.all(color: AppColors.inputBorder),
        borderRadius: BorderRadius.circular(2),
      ),
      child: Row(
        children: [
          Expanded(
            child: Semantics(
              button: true,
              onTap: onTap,
              label: label,
              value: value,
              excludeSemantics: true,
              child: InkWell(
                onTap: onTap,
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 8),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          text,
                          maxLines: 1,
                          style: const TextStyle(
                            fontSize: 16,
                            color: AppColors.text,
                          ),
                        ),
                      ),
                      Icon(icon, size: 18, color: AppColors.text),
                    ],
                  ),
                ),
              ),
            ),
          ),
          if (onClear != null)
            IconButton(
              onPressed: onClear,
              tooltip: '$label 지우기',
              visualDensity: VisualDensity.compact,
              icon: const Icon(Icons.close, size: 18, color: AppColors.gray),
            ),
        ],
      ),
    );
  }
}

// 접어 두는 묶음 (웹의 details.comp-more: 위 20, 초록 굵은 제목 앞에 펼침 표시). 제목을 누르면 펼치거나 접는다
// 접으면 안의 칸을 그리지 않는다 (다음 칸으로 넘어가는 자판의 단추가 숨은 칸으로 가지 않게)
class _Group extends StatelessWidget {
  const _Group({
    required this.title,
    required this.open,
    required this.onToggle,
    required this.children,
  });

  final String title;
  final bool open;
  final VoidCallback onToggle;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            button: true,
            expanded: open,
            child: InkWell(
              onTap: onToggle,
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Icon(
                    open ? Icons.arrow_drop_down : Icons.arrow_right,
                    size: 24,
                    color: AppColors.green,
                  ),
                  Expanded(
                    child: Text(
                      keepWords(title),
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w600,
                        color: AppColors.green,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
          if (open) ...children,
        ],
      ),
    );
  }
}

// 안내 글 (웹의 .hint). 웹의 회원 화면처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
Widget _hint(String text) {
  return Hint(keepWords(text));
}
