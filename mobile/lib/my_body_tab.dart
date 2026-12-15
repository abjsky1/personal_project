import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'comp_form_page.dart';
import 'formats.dart';
import 'models.dart';
import 'my_page.dart';
import 'my_posts_tab.dart';
import 'styles.dart';

// 마이페이지의 몸 (JM-144): 맨 위의 하루 권장량 상자, 몸 정보 칸과 [저장], 체성분 (JM-147), 몸 정보 지우기
// 웹의 몸 탭(member/my-body.jsp)과 같은 칸, 같은 문구, 같은 차례다 (모양은 app.css의 .body-target, .body-form 등)
// 긴 글은 웹의 회원 화면(.member-page의 word-break: keep-all)처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
// 권장량 상자의 문장(칼로리 아래 두 줄, 어떻게 구했는지, 목표의 문구, 체성분 기준 줄)은 서버가 웹과 같은 글자로 보내고, 앱은 받은 그대로 그린다
// 칸 검사(모든 칸이 빈 폼, 칸마다의 값, 처음 저장의 동의)도 서버가 웹과 같은 규칙으로 하고, 앱은 서버가 준 문구를 그 칸 아래에 보여 준다
// 체성분 (JM-147): 웹의 몸 탭 아래쪽과 같은 변화 그래프, 측정 목록, 모두 지우기. [직접 입력]과 측정 줄은 체성분 화면(CompFormPage)을 연다
// 결과지 사진으로 넣기는 아직 웹에만 있어 앱 안의 브라우저로 웹의 화면을 연다 (닫고 돌아오면 조용히 다시 받는다)
// 저장하거나 지우면 서버가 돌려준 몸으로 상자와 칸을 다시 그리고, 알림이 보이게 화면을 움직인다 (웹은 저장한 뒤 화면을 처음부터 다시 연다)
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
  // 체성분 (JM-147): 넣고 고치고 지운 뒤의 알림 (체성분 칸 맨 위). 다시 받거나 다시 보내면 지운다
  // 알림을 띄울 때는 체성분 칸의 제목을 화면 맨 위로 옮긴다 (웹은 #body-comps로 돌아와 제목이 맨 위에 온다, _revealComps)
  String? _compNotice;
  final GlobalKey _compTopKey = GlobalKey();
  // "체성분 측정 N개를 모두 지울게요" 칸, 모두 지우는 중, [체성분 모두 지우기] 아래의 문구
  bool _confirmAll = false;
  bool _deletingAll = false;
  String? _deleteAllFailure;
  // 결과지 사진으로 넣는 웹 화면을 열었는지. 그 화면을 닫고 앱으로 돌아오면 한 번 조용히 다시 받는다 (웹에서 넣은 측정이 보이게)
  bool _reloadOnResume = false;
  late final AppLifecycleListener _lifecycle;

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
    _lifecycle = AppLifecycleListener(onResume: _resumed);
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
    _lifecycle.dispose();
    super.dispose();
  }

  bool get _busy => _saving || _deleting || _deletingAll;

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
          _compNotice = null;
          _confirmAll = false;
          // 체성분 칸은 받은 목록으로 새로 그리므로 모두 지우기의 문구도 지운다 (JM-147 PR 전 검토. 몸 정보 칸의 문구는 칸과 함께 둔다)
          _deleteAllFailure = null;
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
    _compNotice = body.compNotice;
    _confirmAll = false;
    _deleteAllFailure = null;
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
      _compNotice = null;
      _fieldErrors = {};
      _saveFailure = null;
      _deleteFailure = null;
      _deleteAllFailure = null;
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
      _compNotice = null;
      _fieldErrors = {};
      _saveFailure = null;
      _deleteFailure = null;
      _deleteAllFailure = null;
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

  // 체성분을 넣거나 고치거나 지운 뒤: 웹이 #body-comps로 돌아오는 것처럼 체성분 칸의 제목을 화면 맨 위로 옮긴다
  // 그 아래로 알림, 단추, 그래프, 측정 줄이 이어진다 (몸 탭의 끝에 가까워 더 올릴 수 없으면 끝까지만)
  // 움직이는 것은 이 탭의 목록뿐이다 (그 목록의 자리에만 맞춘다). Scrollable.ensureVisible은 바깥의 탭 화면(PageView)까지 맞춰,
  // 모두 지우는 사이 다른 탭으로 가 있으면 답이 올 때 몸 탭으로 끌고 돌아왔다 (JM-147 PR 전 검토)
  void _revealComps() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final top = _compTopKey.currentContext;
      final box = top?.findRenderObject();
      if (!mounted || top == null || box == null) {
        return;
      }
      Scrollable.of(top).position.ensureVisible(
        box,
        duration: const Duration(milliseconds: 200),
        curve: Curves.easeOut,
      );
    });
  }

  // [결과지 사진으로 넣기]: 사진을 가리고 AI가 읽는 화면은 아직 웹에만 있어, 앱 안의 브라우저로 웹의 화면을 연다
  // 닫고 돌아오면 한 번 조용히 다시 받는다 (_resumed)
  // 열지 못했다는 답(false)이어도 다시 받기는 남겨 둔다 (JM-147 PR 전 검토): 아이폰의 사파리 보기는 첫 화면을 다 받기 전에 닫거나
  // 첫 화면을 받지 못해도(인터넷이 꺼짐) false다. 받지 못한 때는 사파리가 열린 채로 남아, 그 안에서 다시 불러 저장할 수 있다.
  // 한 번 더 조용히 받는 것은 값이 싸다
  Future<void> _openPhoto() async {
    _reloadOnResume = true;
    final opened = await openWebPage(
      widget.api.webPage('/me/body/compositions/photo'),
    );
    if (!opened && mounted) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('웹 화면을 열지 못했어요.')));
    }
  }

  // 앱이 다시 앞에 왔을 때 (앱 안의 브라우저를 닫았을 때도). 결과지 사진의 웹 화면을 열었었으면 한 번 조용히 다시 받는다
  // 저장하거나 지우는 중이면 받지 않는다 (그 답이 곧 상자와 목록을 바꾼다)
  void _resumed() {
    if (_reloadOnResume && _body != null && !_busy) {
      _reloadOnResume = false;
      _load(pull: false);
    }
  }

  // [직접 입력]이나 측정 줄: 체성분 화면을 연다 (id가 null이면 넣기, 아니면 그 측정의 고치기)
  // 저장하거나 지우고 돌아오면 서버가 돌려준 몸을 그리고 체성분의 알림이 보이게 화면을 움직인다
  // 그냥 돌아오면(뒤로) 조용히 다시 받는다 (그사이 다른 곳에서 바뀌었거나, 답을 받지 못해 저장됐는지 모를 때도 목록이 맞게)
  Future<void> _openComp({int? id}) async {
    final body = _body;
    if (body == null || _busy) {
      return;
    }
    FocusScope.of(context).unfocus();
    final changed = await Navigator.of(context).push<MyBody>(
      MaterialPageRoute(
        builder: (context) =>
            CompFormPage(api: widget.api, hasComps: body.hasComps, compId: id),
      ),
    );
    if (!mounted) {
      return;
    }
    if (changed == null) {
      if (!_busy) {
        _load(pull: false);
      }
      return;
    }
    _generation++;
    setState(() {
      _applyComp(changed);
    });
    _revealComps();
  }

  // 체성분을 넣거나 고치거나 지운 뒤 서버가 돌려준 몸을 그린다
  // 몸 정보 칸에 쓰거나 고른 것이 있으면 칸은 그대로 두고 상자와 체성분만 바꾼다 (체성분 기준 줄과 몸무게 칸 아래 안내도 바뀐다)
  void _applyComp(MyBody body) {
    if (_edited) {
      _body = body;
      _notice = null;
    } else {
      _show(body);
    }
    _compNotice = body.compNotice;
    _confirmAll = false;
    _deleteAllFailure = null;
  }

  // [체성분 모두 지우기]: 웹처럼 "모두 지울게요" 칸에 표시해야 지운다 (표시하지 않았으면 서버가 지우지 않고 문구를 준다)
  // 지우면 빈 목록과 체성분의 알림 (몸 정보는 남는다. 동의를 거두는 것과 같아 다음에 넣을 때 다시 묻는다)
  Future<void> _deleteAllComps() async {
    if (_body == null || _busy) {
      return;
    }
    FocusScope.of(context).unfocus();
    _generation++;
    setState(() {
      _deletingAll = true;
      _notice = null;
      _compNotice = null;
      _fieldErrors = {};
      _saveFailure = null;
      _deleteFailure = null;
      _deleteAllFailure = null;
    });
    try {
      final deleted = await widget.api.deleteAllComps(confirm: _confirmAll);
      if (!mounted) {
        return;
      }
      setState(() {
        _deletingAll = false;
        _applyComp(deleted);
      });
      _revealComps();
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _deletingAll = false;
        // 칸에 표시하지 않았으면 서버가 준 칸의 문구 ("모두 지우려면 확인 칸에 표시해 주세요."), 아니면 실패의 문구
        final confirm = error is ApiException
            ? error.fieldErrors['confirm']
            : null;
        _deleteAllFailure = confirm != null && confirm.isNotEmpty
            ? confirm.join('\n')
            : compFailureText(error, deleting: true);
      });
      _reveal(_messageKey);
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
                  // 4. 체성분 (그래프, 목록, 모두 지우기)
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

  // 체성분 (웹의 몸 탭 아래쪽 .body-comps): 알림, 안내, [결과지 사진으로 넣기]와 [직접 입력], 변화 그래프, 측정 목록,
  // 목록 아래의 안내 (측정이 없다, 체성분 기준이 왜 없는지. 서버가 웹과 같은 조건으로 고른다), 모두 지우기
  Widget _compSection(MyBody body) {
    final compNotice = _compNotice;
    final chart = body.compChart;
    final compHint = body.compHint;
    return LineSection(
      top: 24,
      children: [
        // 제목과, 넣고 고치고 지운 뒤의 알림 (웹의 .notice: 위 8, 초록 글자)
        Column(
          key: _compTopKey,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const SectionTitle('체성분'),
            if (compNotice != null)
              Semantics(
                liveRegion: true,
                child: Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Text(
                    keepWords(compNotice),
                    style: const TextStyle(
                      fontSize: 16,
                      color: AppColors.green,
                    ),
                  ),
                ),
              ),
          ],
        ),
        _hint(
          '인바디 같은 체성분 결과지의 값을 넣으면 변화를 보고, 체성분 기준 하루 칼로리를 함께 볼 수 있어요. 나만 봐요. 결과지 사진으로 넣을 때만 회원번호를 가린 사진을 AI가 읽어요.',
        ),
        // 넣는 두 단추 (웹의 .comp-add: 위 8, 사이 8, 글자 폭만큼. 좁으면 다음 줄로)
        Padding(
          padding: const EdgeInsets.only(top: 8),
          child: Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              GreenButton(text: '결과지 사진으로 넣기', onPressed: _openPhoto),
              PlainButton(
                text: '직접 입력',
                onPressed: _busy ? null : () => _openComp(),
              ),
            ],
          ),
        ),
        if (chart != null) _CompCharts(chart),
        if (body.comps.isNotEmpty)
          // 측정 목록 (웹의 .comp-rows: 위 12, 줄 사이 옅은 선). 줄을 누르면 그 측정의 화면 (고치기와 지우기)
          Padding(
            padding: const EdgeInsets.only(top: 12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                for (var i = 0; i < body.comps.length; i++)
                  Container(
                    decoration: i == 0
                        ? null
                        : const BoxDecoration(
                            border: Border(
                              top: BorderSide(color: AppColors.line),
                            ),
                          ),
                    child: InkWell(
                      onTap: _busy
                          ? null
                          : () => _openComp(id: body.comps[i].id),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 10),
                        child: _CompRowView(body.comps[i]),
                      ),
                    ),
                  ),
              ],
            ),
          ),
        if (compHint != null) _hint(compHint),
        if (body.comps.isNotEmpty) ...[
          // 모두 지우기 (칸에 표시해야 지운다). 웹은 .comp-delete-all의 위 16과 칸(label.checkbox)의 위 24가 겹쳐 위 24이고,
          // 칸 안의 위아래 8은 그 몫으로 친다 (몸 정보의 동의 칸과 같다). 그래서 위 16, 단추는 칸의 아래 8만큼 (웹의 button 위 8)
          Padding(
            padding: const EdgeInsets.only(top: 16),
            child: CheckboxListTile(
              value: _confirmAll,
              onChanged: _busy
                  ? null
                  : (checked) => setState(() => _confirmAll = checked ?? false),
              controlAffinity: ListTileControlAffinity.leading,
              contentPadding: EdgeInsets.zero,
              dense: true,
              activeColor: AppColors.green,
              title: Text(
                keepWords(
                  '체성분 측정 ${body.comps.length}개를 모두 지울게요 (동의를 거두는 것과 같아요)',
                ),
                style: const TextStyle(fontSize: 16, color: AppColors.text),
              ),
            ),
          ),
          PlainButton(
            text: _deletingAll ? '지우는 중…' : '체성분 모두 지우기',
            onPressed: _busy ? null : _deleteAllComps,
          ),
          FieldErrors(
            _deleteAllFailure == null ? null : [keepWords(_deleteAllFailure!)],
            key: _deleteAllFailure != null ? _messageKey : null,
          ),
        ],
      ],
    );
  }

  // 몸 정보 지우기 (웹의 .body-delete: 위에 옅은 선, 안내, 흰 단추). 체성분 측정이 있으면 위의 "체성분 모두 지우기"로 따로 지운다고 덧붙인다
  Widget _deleteSection(MyBody body) {
    return LineSection(
      top: 32,
      children: [
        const SectionTitle('몸 정보 지우기'),
        _hint(
          '넣은 몸 정보를 모두 바로 지워요. 동의를 거두는 것과 같아요. 올린 글과 내 기록은 그대로 남아요.'
          '${body.hasComps ? ' 체성분 측정은 따로 동의했으니 위의 "체성분 모두 지우기"로 따로 지워요.' : ''}',
        ),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: PlainButton(
            text: _deleting ? '지우는 중…' : '몸 정보 지우기',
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

// 체성분 변화 그래프 (웹의 .comp-charts: 위 16). 체중, 골격근량, 체지방률 가운데 값이 둘 이상인 것마다 하나 (단위가 달라 겹치지 않는다)
// 맨 아래에 가로축 양 끝의 날 (웹의 .comp-axis: 양 끝, 회색 12.8. 좁으면 두 날이 각자 줄을 바꾼다)
class _CompCharts extends StatelessWidget {
  const _CompCharts(this.chart);

  final CompChart chart;

  @override
  Widget build(BuildContext context) {
    const axisStyle = TextStyle(fontSize: 12.8, color: AppColors.gray);
    return Semantics(
      container: true,
      label: '체성분 변화 (최근 측정 8번까지)',
      child: Padding(
        padding: const EdgeInsets.only(top: 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final series in chart.series) _CompChart(series),
            // 두 날은 한 줄에 다 들어가지 않으면 각자 줄어 제 칸 안에서 줄을 바꾼다 (웹의 flex 칸과 같다. JM-147 PR 전 검토:
            // 해를 단 날에 글자가 크면 넘쳤다)
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Flexible(child: Text(chart.firstDay, style: axisStyle)),
                Flexible(child: Text(chart.lastDay, style: axisStyle)),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

// 그래프 하나 (웹의 figure.comp-chart: 아래 12). 이름, 가장 최근 값(굵게), 첫 점과의 차이(작은 회색)와 그 아래 선 그래프
// 웹은 사이를 빈칸과 왼쪽 4로 띄운다. 앱은 빈칸의 글자 사이를 4 넓혀 같은 폭을 띄운다
class _CompChart extends StatelessWidget {
  const _CompChart(this.series);

  final CompSeries series;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text.rich(
            TextSpan(
              children: [
                TextSpan(text: series.name),
                _gap,
                TextSpan(
                  text: series.latest,
                  style: const TextStyle(fontWeight: FontWeight.w700),
                ),
                _gap,
                TextSpan(
                  text: series.change,
                  style: const TextStyle(fontSize: 12, color: AppColors.gray),
                ),
              ],
            ),
            style: const TextStyle(fontSize: 14.4, color: AppColors.text),
          ),
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: _CompPlot(series.dots),
          ),
        ],
      ),
    );
  }
}

// 선 그래프 (웹의 .comp-plot: 높이 56, 아래 옅은 선). 점의 자리는 서버가 준 % 그대로 (왼쪽 위가 0)
// 선은 점을 잇는 초록 2 (끝과 꺾인 곳은 둥글게), 점은 지름 8에 흰 테 2. 점을 누르면 날짜와 값 (웹은 마우스를 올리면)
class _CompPlot extends StatelessWidget {
  const _CompPlot(this.dots);

  final List<CompDot> dots;

  @override
  Widget build(BuildContext context) {
    return Container(
      height: 56,
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.barBack)),
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final width = constraints.maxWidth;
          final height = constraints.maxHeight;
          final points = [
            for (final dot in dots)
              Offset(width * dot.x / 100, height * dot.y / 100),
          ];
          return Stack(
            clipBehavior: Clip.none,
            children: [
              Positioned.fill(
                child: CustomPaint(painter: _CompLinePainter(points)),
              ),
              // 누를 자리는 점보다 넓게 (24, 웹의 .comp-dot::after와 같다)
              for (var i = 0; i < dots.length; i++)
                Positioned(
                  left: points[i].dx - 12,
                  top: points[i].dy - 12,
                  width: 24,
                  height: 24,
                  child: Tooltip(
                    message: dots[i].label,
                    triggerMode: TooltipTriggerMode.tap,
                    child: Center(
                      child: Container(
                        width: 12,
                        height: 12,
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: AppColors.green,
                          border: Border.all(color: Colors.white, width: 2),
                        ),
                      ),
                    ),
                  ),
                ),
            ],
          );
        },
      ),
    );
  }
}

// 점들을 잇는 선 (웹의 polyline: 초록 2, 끝과 꺾인 곳은 둥글게)
class _CompLinePainter extends CustomPainter {
  _CompLinePainter(this.points);

  final List<Offset> points;

  @override
  void paint(Canvas canvas, Size size) {
    if (points.length < 2) {
      return;
    }
    final path = Path()..moveTo(points.first.dx, points.first.dy);
    for (final point in points.skip(1)) {
      path.lineTo(point.dx, point.dy);
    }
    canvas.drawPath(
      path,
      Paint()
        ..color = AppColors.green
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2
        ..strokeJoin = StrokeJoin.round
        ..strokeCap = StrokeCap.round,
    );
  }

  @override
  bool shouldRepaint(_CompLinePainter oldDelegate) {
    return oldDelegate.points.length != points.length ||
        Iterable.generate(points.length)
            .any((i) => oldDelegate.points[i] != points[i]);
  }
}

// 측정 목록의 한 줄 (웹의 .comp-rows li): 날(굵게)과 시각, 기종과 넣은 방법(회색 13.6), 걸린 채 저장했으면 "확인"
// 그 아래 체중, 골격근량, 체지방률 (#444 14.4, 비웠으면 "-")
class _CompRowView extends StatelessWidget {
  const _CompRowView(this.row);

  final CompRow row;

  @override
  Widget build(BuildContext context) {
    const smallStyle = TextStyle(fontSize: 13.6, color: AppColors.gray);
    final weight = row.weight == null ? '-' : '${row.weight} kg';
    final muscle = row.muscle == null ? '-' : '${row.muscle} kg';
    final fatPct = row.fatPct == null ? '-' : '${row.fatPct}%';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Text.rich(
          TextSpan(
            children: [
              TextSpan(
                text: row.day,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              if (row.time != null) TextSpan(text: ' ${row.time}'),
              if (row.device != null) ...[
                _gap,
                TextSpan(text: row.device, style: smallStyle),
              ],
              _gap,
              TextSpan(text: row.source, style: smallStyle),
              if (row.flagged) ...[
                const TextSpan(text: ' '),
                // WidgetSpan은 안의 화면을 글자 크기 배율만큼 키운다. 안의 글자가 한 번 더 커지지 않게 배율을 뺀다
                WidgetSpan(
                  alignment: PlaceholderAlignment.middle,
                  child: MediaQuery.withNoTextScaling(
                    child: const CompFlagTag(),
                  ),
                ),
              ],
            ],
          ),
          style: const TextStyle(fontSize: 16, color: AppColors.text),
        ),
        Padding(
          padding: const EdgeInsets.only(top: 2),
          child: Text(
            '체중 $weight, 골격근량 $muscle, 체지방률 $fatPct',
            style: const TextStyle(fontSize: 14.4, color: AppColors.compValues),
          ),
        ),
      ],
    );
  }
}

// 빈칸 하나에 왼쪽 4를 더 띄운 사이 (웹의 빈칸과 margin-left: 4px)
const TextSpan _gap = TextSpan(text: ' ', style: TextStyle(letterSpacing: 4));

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

// 몸 탭의 안내 글 (웹의 .hint). 웹의 회원 화면(.member-page)처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
Widget _hint(String text) {
  return Hint(keepWords(text));
}
