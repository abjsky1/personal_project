import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'login_session.dart';
import 'models.dart';
import 'signup_pages.dart';
import 'styles.dart';

// 마이페이지의 계정 탭 (JM-154, 웹의 계정 화면 /me/account와 같은 차례와 글자)
// 알림, 닉네임 님, 닉네임 바꾸기, 보안(비밀번호 바꾸기), 웹에만 있는 것의 안내, [로그아웃], 탈퇴
// 휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹에만 있다 (웹 화면은 웹의 로그인이 따로라 앱에서 바로 열지 않고 안내만 한다)
// 글은 모두 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords, 웹의 회원 화면 .member-page와 같다. 전에는 안드로이드에서 "비밀번 / 호"로 끊겼다)
class MyAccountTab extends StatefulWidget {
  const MyAccountTab({
    super.key,
    required this.api,
    required this.user,
    required this.active,
  });

  final ApiClient api;
  final LoginUser user;
  // 마이페이지 탭이 보이고 이 탭을 골랐는지. 고를 때마다 조용히 다시 받는다 (웹에서 닉네임을 바꿨을 수 있다)
  final bool active;

  @override
  State<MyAccountTab> createState() => _MyAccountTabState();
}

// AutomaticKeepAliveClientMixin: 마이페이지의 다른 탭을 보는 동안에도 칸에 쓰던 것, 알림, 받은 안내를 남긴다 (다른 회원 탭과 같다, PR 전 검토)
// 남기지 않으면 탭을 넘길 때 버려져, 그사이 온 닉네임 바꾸기의 답("다른 회원이 쓰고 있는 닉네임이에요." 등)도 버려졌다
class _MyAccountTabState extends State<MyAccountTab>
    with AutomaticKeepAliveClientMixin {
  final TextEditingController _nickname = TextEditingController();
  // 서버에서 받은 계정 탭. 받기 전이나 받지 못했으면 null (닉네임 칸은 로그인 상태의 닉네임, 안내는 "하루에 한 번")
  MyAccount? _account;
  // 닉네임 칸에 마지막으로 넣어 준 값. 칸이 이 값 그대로면 사람이 고치지 않은 것이라 새로 받은 닉네임으로 바꿔 넣는다
  String _filled = '';
  // 바꾼 뒤의 알림 (웹의 .notice: 초록 글자). 닉네임을 바꿨거나 비밀번호를 바꾸고 돌아온 때
  String? _notice;
  // 닉네임을 바꾸지 못한 까닭 (칸 아래의 빨간 글)
  List<String>? _nicknameErrors;
  // 닉네임을 보내고 답을 기다리는 중인지, 로그아웃을 알리는 중인지 (그동안 단추를 막는다)
  bool _changing = false;
  bool _leaving = false;
  // 받기를 시작한 차례. 늦게 온 앞의 답이 나중 답을 덮지 않게 한다
  int _generation = 0;

  @override
  bool get wantKeepAlive => true;

  @override
  void initState() {
    super.initState();
    _fill(widget.user.nickname);
    if (widget.active) {
      _load();
    }
  }

  @override
  void didUpdateWidget(MyAccountTab oldWidget) {
    super.didUpdateWidget(oldWidget);
    // 다른 곳에서 닉네임이 바뀌었다 (앱으로 돌아와 서버에 물은 checkLogin, 이 탭의 바꾸기): 고치지 않은 칸이면 따라 바꾼다
    if (widget.user.nickname != oldWidget.user.nickname &&
        _nickname.text == _filled) {
      _fill(widget.user.nickname);
    }
    if (widget.active && !oldWidget.active) {
      _load();
    }
    // 다른 탭으로 넘기면 닉네임 칸의 초점을 뗀다: 자판이 남아 보이지 않는 칸에 글자가 들어가지 않게 (PR 전 검토)
    if (!widget.active && oldWidget.active) {
      _forgetFocus();
    }
  }

  @override
  void dispose() {
    _nickname.dispose();
    super.dispose();
  }

  // 닉네임 칸에 값을 넣는다 (사람이 고친 칸인지 가르려고 넣은 값을 적어 둔다)
  void _fill(String nickname) {
    _nickname.text = nickname;
    _filled = nickname;
  }

  // GET /api/me/account: 다음에 닉네임을 바꿀 수 있는 때와 지금 닉네임. 받지 못하면 그대로 둔다 (칸과 단추는 그대로 쓸 수 있다)
  // 로그인이 끝났으면(401) ApiClient가 휴대폰의 로그인을 지워 마이페이지가 로그인 칸으로 바뀐다
  // 닉네임을 보내고 답을 기다리는 동안에는 받지 않는다: 바꾸기 전에 읽은 답이 늦게 와 바꾼 닉네임을 덮을 수 있다 (당겨서 새로 고침, PR 전 검토)
  Future<void> _load() async {
    if (_changing) {
      return;
    }
    final generation = ++_generation;
    try {
      final account = await widget.api.fetchAccount();
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _account = account;
        if (_nickname.text == _filled) {
          _fill(account.nickname);
        }
      });
    } catch (error) {
      debugPrint('계정 탭을 받지 못했다: $error');
    }
  }

  // [닉네임 바꾸기]: 칸에 쓴 그대로 보낸다 (앞뒤 빈칸, 글자 수, 쓸 수 있는 글자는 서버가 웹과 같은 규칙으로 본다)
  // 바꾸면 맨 위에 알림, 칸 아래 안내는 다음에 바꿀 수 있는 때. 바꾸지 못하면 칸 아래에 서버의 문구
  // 보내기 전에 칸의 초점을 떼고 화면이 그 칸을 기억하지 않게 한다: 기억이 남으면 그 뒤 비밀번호나 탈퇴 화면에 갔다 올 때
  // 닉네임 칸에 초점이 돌아와 자판이 뜬다 (배포 뒤 사진에서 찾음. 화면을 열 때의 _forgetFocus는 이미 칸에 초점이 없어 기억을 지우지 못한다)
  Future<void> _changeNickname() async {
    if (_changing) {
      return;
    }
    _forgetFocus();
    _generation++;
    final sent = _nickname.text;
    final before = _account?.nickname ?? widget.user.nickname;
    setState(() {
      _changing = true;
      _notice = null;
      _nicknameErrors = null;
    });
    try {
      final account = await widget.api.changeNickname(sent);
      if (!mounted) {
        return;
      }
      setState(() {
        _changing = false;
        _account = account;
        _notice = account.notice;
        _fill(account.nickname);
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      final messages = error is ApiException
          ? error.fieldErrors['nickname']
          : null;
      setState(() {
        _changing = false;
        _nicknameErrors = messages != null && messages.isNotEmpty
            ? messages
            : [accountFailureText(error, AccountWork.nickname)];
      });
      // 답을 받지 못했으면 바뀌었는지 모른다: 조용히 다시 받아 "닉네임 님"과 안내를 서버의 값으로 맞춘다
      // 보낸 닉네임으로 바뀌어 있으면 바꾼 것이다: 빨간 문구 대신 바꾼 알림을 보이고 칸을 고치지 않은 칸으로 둔다 (PR 전 검토)
      if (error is! ApiException) {
        await _load();
        final now = _account?.nickname;
        if (mounted && now != null && now != before && now == sent.trim()) {
          setState(() {
            _nicknameErrors = null;
            _notice = nicknameChangedText;
            _fill(now);
          });
        }
      }
    }
  }

  // 비밀번호 바꾸기 화면을 연다. 바꾸고 돌아오면 맨 위에 알림 (웹은 계정 화면으로 돌아와 알림을 보인다)
  // 열기 전에 칸의 초점을 뗀다: 돌아올 때 닉네임 칸에 초점이 되돌아가 자판이 뜨지 않게 (초안에서 찾음)
  // 닉네임 칸 아래의 지난 문구도 지운다 (웹은 다른 화면에 갔다 오면 계정 화면을 새로 연다)
  // 닉네임을 보내는 동안에는 열지 않는다: 두 요청이 겹치면 옛 로그인 값으로 보낸 닉네임이 401을 받는다 (PR 전 검토)
  Future<void> _openPassword() async {
    if (_changing) {
      return;
    }
    _forgetFocus();
    setState(() {
      _notice = null;
      _nicknameErrors = null;
    });
    final notice = await Navigator.of(context).push<String>(
      MaterialPageRoute(
        builder: (context) => AccountPasswordPage(api: widget.api),
      ),
    );
    if (notice != null && mounted) {
      setState(() {
        _notice = notice;
        // 웹은 바꾼 뒤 계정 화면을 새로 열어 닉네임 칸이 지금 닉네임이다
        _fill(widget.api.session.user?.nickname ?? widget.user.nickname);
      });
    }
  }

  // 탈퇴 화면을 연다. 탈퇴하면 로그인이 지워져 이 탭 대신 로그인 칸이 보인다 (탈퇴 화면은 "탈퇴했어요"로 남는다)
  void _openWithdraw() {
    if (_changing) {
      return;
    }
    _forgetFocus();
    setState(() {
      _nicknameErrors = null;
    });
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (context) => AccountWithdrawPage(api: widget.api),
      ),
    );
  }

  // 지금 초점이 있는 칸에서 초점을 떼고, 이 화면이 그 칸을 기억하지 않게 한다
  // 화면 하나(route)는 마지막에 초점이 있던 칸을 기억했다가 위에 연 화면이 닫히면 그 칸에 초점을 되돌린다.
  // FocusScope.of(context).unfocus()는 화면의 묶음(scope)에서 초점을 뗄 뿐 그 기억은 남는다.
  // 칸 자신의 unfocus()는 그 기억을 지운다 (Flutter의 FocusNode.unfocus: UnfocusDisposition.scope)
  void _forgetFocus() {
    FocusManager.instance.primaryFocus?.unfocus();
  }

  // [로그아웃]: 서버에 알리고 휴대폰의 로그인을 지운다. 로그인 상태가 바뀌어 로그인 칸이 보인다 (MyPage가 다시 그린다)
  Future<void> _logout() async {
    if (_leaving) {
      return;
    }
    setState(() {
      _leaving = true;
    });
    await widget.api.logout();
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final account = _account;
    return RefreshIndicator(
      onRefresh: _load,
      child: ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 웹의 회원 화면 폭(.narrow, 400)을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
          Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 400),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  // 1. 바꾼 뒤의 알림 (웹의 .notice)
                  if (_notice != null) AccountNotice(_notice!),
                  // 2. 닉네임 님 (웹의 .account-name: 1.1rem)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Text.rich(
                      TextSpan(
                        children: [
                          TextSpan(
                            text: widget.user.nickname,
                            style: const TextStyle(fontWeight: FontWeight.w700),
                          ),
                          const TextSpan(text: ' 님'),
                        ],
                      ),
                      style: const TextStyle(
                        fontSize: 17.6,
                        color: AppColors.text,
                      ),
                    ),
                  ),
                  // 3. 이 앱에서 회원으로 할 수 있는 것
                  accountHint(
                    '이 앱에서는 닉네임과 비밀번호 없이 글을 올리고, 내 글은 비밀번호 없이 고치거나 지울 수 있어요.',
                  ),
                  // 4. 닉네임 (웹의 닉네임 칸: 칸, 안내, 문구, [닉네임 바꾸기])
                  LineSection(
                    top: 24,
                    children: [
                      const SectionTitle('닉네임'),
                      const SizedBox(height: 8),
                      CommentInputField(
                        controller: _nickname,
                        maxLength: 20,
                        // 자판의 [완료]로 보내지 않는다: 아이폰은 자판을 내리는 길이 [완료]뿐이라, 내리려다 하루에 한 번인 닉네임이 바뀐다 (PR 전 검토)
                        label: '닉네임',
                      ),
                      accountHint(account?.nicknameHint ?? '하루에 한 번 바꿀 수 있어요.'),
                      FieldErrors(_nicknameErrors?.map(keepWords).toList()),
                      Padding(
                        padding: const EdgeInsets.only(top: 16),
                        child: GreenButton(
                          text: _changing ? '바꾸는 중…' : '닉네임 바꾸기',
                          onPressed: _changing ? null : _changeNickname,
                        ),
                      ),
                    ],
                  ),
                  // 5. 보안 (웹의 .account-links: 줄마다 위아래 12, 진한 글자)
                  LineSection(
                    top: 24,
                    children: [
                      const SectionTitle('보안'),
                      _AccountLink(text: '비밀번호 바꾸기', onTap: _openPassword),
                    ],
                  ),
                  // 6. 아직 웹에만 있는 것
                  accountHint('휴대폰 번호, 끼니 알림, 로그인 기록은 아직 웹의 마이페이지에서 할 수 있어요.'),
                  // 7. [로그아웃] (웹의 .plain-button: 흰 바탕, 옅은 테두리, 가득 채움)
                  LineSection(
                    top: 24,
                    children: [
                      PlainButton(
                        text: _leaving ? '로그아웃하는 중…' : '로그아웃',
                        onPressed: _leaving ? null : _logout,
                      ),
                    ],
                  ),
                  // 8. 탈퇴 (웹의 .quiet-link: 눈에 덜 띄는 회색 작은 링크, 가운데)
                  Padding(
                    padding: const EdgeInsets.only(top: 16),
                    child: Center(
                      child: TextButton(
                        onPressed: _openWithdraw,
                        style: TextButton.styleFrom(
                          foregroundColor: AppColors.hint,
                          minimumSize: const Size(48, 48),
                          textStyle: const TextStyle(
                            fontSize: 14.4,
                            decoration: TextDecoration.underline,
                          ),
                        ),
                        child: const Text('탈퇴'),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}

// 비밀번호 바꾸기 (JM-154, 웹의 /me/account/password와 같은 칸, 글자, 문구)
// 지금 비밀번호, 새 비밀번호(8자 이상), 새 비밀번호 확인, 안내, [비밀번호 바꾸기], "지금 비밀번호를 모르겠어요"(웹의 비밀번호 찾기)
// 바꾸면 서버가 준 새 로그인 값을 휴대폰에 두고(ApiClient.changePassword) 계정 탭으로 돌아가 알림을 보인다
// 칸은 휴대폰의 비밀번호 저장과 자동 채우기를 쓰지 않는다 (로그인 칸만 쓴다. 새 비밀번호를 저장할지 묻는 것은 다음 조각)
class AccountPasswordPage extends StatefulWidget {
  const AccountPasswordPage({super.key, required this.api});

  final ApiClient api;

  @override
  State<AccountPasswordPage> createState() => _AccountPasswordPageState();
}

class _AccountPasswordPageState extends State<AccountPasswordPage> {
  final TextEditingController _current = TextEditingController();
  final TextEditingController _password = TextEditingController();
  final TextEditingController _again = TextEditingController();
  // 칸마다의 문구 (서버의 칸 이름 → 문구들)
  Map<String, List<String>> _fieldErrors = {};
  // 칸 문구가 아닌 실패 ([비밀번호 바꾸기] 아래)
  String? _failure;
  bool _sending = false;

  // 화면에 칸 아래 문구를 보이는 칸 이름 (웹과 같은 자리: 새 비밀번호 아래에 길이와 72바이트, 확인 아래에 두 칸이 다름)
  static const List<String> _shownFields = [
    'currentPassword',
    'password',
    'passwordFits',
    'passwordAgain',
    'passwordSame',
  ];

  @override
  void initState() {
    super.initState();
    widget.api.session.addListener(_onSession);
  }

  @override
  void dispose() {
    widget.api.session.removeListener(_onSession);
    _current.dispose();
    _password.dispose();
    _again.dispose();
    super.dispose();
  }

  // 앞서 보낸 바꾸기의 답을 받지 못했고, 서버에 물어도 바뀌었는지 알지 못했다 (PR 전 검토)
  // 그 뒤 다시 보낸 바꾸기가 로그인이 끝났다는 답(401)을 받으면, 앞의 바꾸기가 서버에 닿아 로그인이 끝난 것으로 본다
  bool _maybeChanged = false;

  // 이 화면을 연 사이 로그인이 끝났다 (앱으로 돌아와 물었더니 끝남): 마이페이지의 로그인 칸으로 돌아간다
  // 보내는 동안에는 보내기가 끝난 뒤에 본다 (_submit)
  void _onSession() {
    if (!_sending) {
      leaveIfLoggedOut(context, widget.api.session);
    }
  }

  // [비밀번호 바꾸기]: 세 칸을 쓴 그대로 보낸다 (빈 칸, 길이, 두 칸이 같은지는 서버가 웹과 같은 규칙과 문구로 본다)
  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    // 칸 자신의 초점을 뗀다 (화면 묶음의 초점만 떼면 바꾸지 못한 뒤 찾기 화면에 갔다 오면 자판이 다시 뜬다, JM-155 리뷰)
    forgetFocus();
    setState(() {
      _sending = true;
      _fieldErrors = {};
      _failure = null;
    });
    try {
      final notice = await widget.api.changePassword(
        currentPassword: _current.text,
        password: _password.text,
        passwordAgain: _again.text,
      );
      if (!mounted) {
        return;
      }
      Navigator.of(context).pop(notice);
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 답을 받지 못했으면 바뀌었는지 모른다. 바뀌었으면 이 휴대폰의 로그인도 끝났으니, 문구를 보이기 전에 서버에 묻는다
      // 묻는 동안은 "바꾸는 중…"으로 둔다 (다시 보내거나 뒤로 가지 않게)
      final unknown = error is! ApiException;
      if (unknown) {
        await widget.api.checkLogin();
        if (!mounted) {
          return;
        }
      }
      final ended = !widget.api.session.loggedIn;
      // 답을 받지 못한 뒤 로그인이 끝났으면 비밀번호가 바뀌었을 수 있다 (30일이 지나는 등 다른 까닭일 수도 있어 단정하지 않는다)
      // 로그인 칸 위의 안내를 이 말로 바꾸고 로그인 칸으로 돌아간다
      if (ended && (unknown || _maybeChanged)) {
        widget.api.session.explainEnded(
          '비밀번호 바꾸기의 답을 받지 못했는데 로그인이 끝났어요. 비밀번호가 바뀌었을 수 있으니 새 비밀번호로 먼저 로그인해 보세요.',
        );
      }
      _maybeChanged = unknown && !ended;
      setState(() {
        _sending = false;
        // 비밀번호 칸은 웹처럼 비운다 (웹은 화면을 다시 열어 비밀번호 칸이 빈다)
        _current.clear();
        _password.clear();
        _again.clear();
        if (error is ApiException && error.fieldErrors.isNotEmpty) {
          _fieldErrors = error.fieldErrors;
          final others = [
            for (final entry in error.fieldErrors.entries)
              if (!_shownFields.contains(entry.key)) ...entry.value,
          ];
          _failure = others.isEmpty ? null : others.join('\n');
        } else {
          _failure = accountFailureText(error, AccountWork.password);
        }
      });
      // 로그인이 끝났으면(401, 또는 물었더니 끝남) 로그인 칸으로 돌아간다
      leaveIfLoggedOut(context, widget.api.session);
    }
  }

  @override
  Widget build(BuildContext context) {
    Widget errorsOf(String field) {
      return FieldErrors(_fieldErrors[field]?.map(keepWords).toList());
    }

    // 보내는 동안은 뒤로 가지 않는다 (체성분 화면과 같다): 나가면 받은 새 로그인 값을 두기 전에 화면이 닫히고, 알림도 버려진다
    return PopScope(
      canPop: !_sending,
      child: Scaffold(
        appBar: AppBar(title: const Text('비밀번호 바꾸기')),
        body: ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
          children: [
            Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 400),
                child: IgnorePointer(
                  ignoring: _sending,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      const FormLabel('지금 비밀번호', first: true),
                      CommentInputField(
                        controller: _current,
                        maxLength: 64,
                        label: '지금 비밀번호',
                        password: true,
                      ),
                      errorsOf('currentPassword'),
                      const FormLabel('새 비밀번호'),
                      CommentInputField(
                        controller: _password,
                        maxLength: 64,
                        label: '새 비밀번호',
                        password: true,
                      ),
                      accountHint('8자 이상'),
                      errorsOf('password'),
                      errorsOf('passwordFits'),
                      const FormLabel('새 비밀번호 확인'),
                      CommentInputField(
                        controller: _again,
                        maxLength: 64,
                        label: '새 비밀번호 확인',
                        password: true,
                        onSubmitted: _submit,
                      ),
                      errorsOf('passwordAgain'),
                      errorsOf('passwordSame'),
                      accountHint(
                        '바꾸면 이 휴대폰만 남기고, 이 계정으로 로그인해 둔 다른 기기는 모두 로그아웃돼요.',
                      ),
                      Padding(
                        padding: const EdgeInsets.only(top: 24),
                        child: GreenButton(
                          text: _sending ? '바꾸는 중…' : '비밀번호 바꾸기',
                          onPressed: _sending ? null : _submit,
                        ),
                      ),
                      FieldErrors(
                        _failure == null ? null : [keepWords(_failure!)],
                      ),
                      _FindPasswordLink(
                        api: widget.api,
                        text: '지금 비밀번호를 모르겠어요',
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

// 탈퇴 (JM-154, 웹의 /me/account/withdraw와 같은 목록, 글자, 문구)
// 바로 지워지는 것과 남는 것을 보여 주고 비밀번호를 묻는다. 탈퇴하면 "탈퇴했어요" 화면이 되고 휴대폰의 로그인을 지운다
// 목록은 웹의 탈퇴 화면(account-withdraw.jsp)과 글자가 같다 (앱 테스트가 그 파일과 견준다)
class AccountWithdrawPage extends StatefulWidget {
  const AccountWithdrawPage({super.key, required this.api});

  final ApiClient api;

  // 바로 지워지는 것 (서버의 AccountService.withdraw가 지우는 것)
  static const List<String> deleted = [
    '아이디, 이메일, 닉네임, 휴대폰 번호, 비밀번호',
    '모든 기기의 로그인',
    '몸 정보 (성별, 출생 연도, 키, 몸무게, 활동)와 체성분 측정',
    '끼니 알림 (설정, 알림을 받는 기기, 보낸 기록)',
    '로그인하고 올린 나만 보기 글',
    '로그인하고 올린 글의 위치 정보',
  ];

  // 남는 것
  static const List<String> kept = [
    '로그인하고 올린 공개 글, 단 댓글, 남긴 피드백 (탈퇴한 뒤에는 고치거나 지울 수 없어요. 지우려면 탈퇴 전에 지워 주세요)',
    '비밀번호로 올린 글, 댓글, 피드백 (지금처럼 비밀번호로 고치고 지울 수 있어요)',
    '가입과 로그인 기록 (때, IP, 기기)',
  ];

  @override
  State<AccountWithdrawPage> createState() => _AccountWithdrawPageState();
}

class _AccountWithdrawPageState extends State<AccountWithdrawPage> {
  final TextEditingController _password = TextEditingController();
  // 비밀번호 칸 아래의 문구 (서버의 password 칸 문구, 아니면 실패의 문구)
  List<String>? _errors;
  bool _sending = false;
  // 탈퇴를 마친 뒤의 알림. 있으면 칸 대신 "탈퇴했어요" 화면 (웹의 /me/account/withdrawn)
  String? _doneText;

  @override
  void initState() {
    super.initState();
    widget.api.session.addListener(_onSession);
  }

  @override
  void dispose() {
    widget.api.session.removeListener(_onSession);
    _password.dispose();
    super.dispose();
  }

  // 앞서 보낸 탈퇴의 답을 받지 못했고, 서버에 물어도 탈퇴했는지 알지 못했다 (PR 전 검토)
  // 그 뒤 다시 보낸 탈퇴가 로그인이 끝났다는 답(401)을 받으면, 앞의 탈퇴가 서버에 닿은 것으로 본다
  bool _maybeDone = false;

  // 이 화면을 연 사이 로그인이 끝났다: 마이페이지의 로그인 칸으로 돌아간다
  // 보내는 동안(보내기가 끝난 뒤에 본다)과 탈퇴한 뒤("탈퇴했어요"를 보인다)에는 돌아가지 않는다
  void _onSession() {
    if (!_sending && _doneText == null) {
      leaveIfLoggedOut(context, widget.api.session);
    }
  }

  // [탈퇴하기]: 웹처럼 한 번 더 묻지 않는다 (목록을 보고 비밀번호를 넣는 것이 확인이다)
  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    // 칸 자신의 초점을 뗀다 (화면 묶음의 초점만 떼면 바꾸지 못한 뒤 찾기 화면에 갔다 오면 자판이 다시 뜬다, JM-155 리뷰)
    forgetFocus();
    setState(() {
      _sending = true;
      _errors = null;
    });
    try {
      await widget.api.withdraw(_password.text);
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        _doneText = '탈퇴를 마쳤어요. 그동안 찍먹을 써 주셔서 고마워요.';
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 답을 받지 못했으면 탈퇴했는지 모른다. 탈퇴했으면 이 로그인 값도 지워졌으니, 문구를 보이기 전에 서버에 묻는다
      // (지워졌으면 401이라 로그인이 끝난다). 묻는 동안은 "탈퇴하는 중…"으로 둔다
      final unknown = error is! ApiException;
      if (unknown) {
        await widget.api.checkLogin();
        if (!mounted) {
          return;
        }
      }
      final ended = !widget.api.session.loggedIn;
      // 답을 받지 못한 뒤 로그인이 끝났으면 탈퇴한 것으로 본다 (이번 답을 받지 못했거나, 앞서 받지 못하고 다시 보낸 이번 답이 401)
      // 로그인 칸 위의 "로그인이 끝났어요"는 지운다 (탈퇴의 204가 로그인을 지울 때와 같다)
      if (ended && (unknown || _maybeDone)) {
        widget.api.session.explainEnded(null);
        setState(() {
          _sending = false;
          _errors = null;
          _password.clear();
          _doneText =
              '답을 받지 못했는데 로그인이 끝났어요. 탈퇴가 된 것으로 보여요. 그동안 찍먹을 써 주셔서 고마워요.';
        });
        return;
      }
      _maybeDone = unknown && !ended;
      final messages = error is ApiException
          ? error.fieldErrors['password']
          : null;
      setState(() {
        _sending = false;
        _password.clear();
        _errors = messages != null && messages.isNotEmpty
            ? messages
            : [accountFailureText(error, AccountWork.withdraw)];
      });
      // 로그인이 끝났다는 답(401)이었으면 로그인 칸으로 돌아간다 (보내는 동안이라 _onSession이 돌아가지 않았다)
      leaveIfLoggedOut(context, widget.api.session);
    }
  }

  @override
  Widget build(BuildContext context) {
    final done = _doneText;
    return PopScope(
      canPop: !_sending,
      child: Scaffold(
        appBar: AppBar(title: Text(done == null ? '탈퇴' : '탈퇴했어요')),
        body: ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
          children: [
            Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 400),
                child: done == null ? _form() : _done(done),
              ),
            ),
          ],
        ),
      ),
    );
  }

  // 탈퇴 칸 (웹의 탈퇴 화면: 바로 지워져요, 남아요, 안내, 비밀번호, [탈퇴하기], 비밀번호를 모르겠어요)
  Widget _form() {
    return IgnorePointer(
      ignoring: _sending,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          const SectionTitle('바로 지워져요'),
          _Bullets(AccountWithdrawPage.deleted),
          LineSection(
            top: 24,
            children: [
              const SectionTitle('남아요'),
              _Bullets(AccountWithdrawPage.kept),
            ],
          ),
          accountHint('탈퇴하면 이 아이디, 이메일, 닉네임은 다른 사람도 가입에 쓸 수 있어요.'),
          const FormLabel('비밀번호'),
          CommentInputField(
            controller: _password,
            maxLength: 64,
            label: '비밀번호',
            password: true,
            // 자판의 [완료]로 보내지 않는다: 아이폰은 자판을 내리는 길이 [완료]뿐이라, 목록을 다시 보려고 내리다 바로 탈퇴된다 (PR 전 검토)
          ),
          FieldErrors(_errors?.map(keepWords).toList()),
          // [탈퇴하기] (웹의 button.danger: 빨간 바탕)
          Padding(
            padding: const EdgeInsets.only(top: 24),
            child: FilledButton(
              onPressed: _sending ? null : _submit,
              style: FilledButton.styleFrom(
                backgroundColor: AppColors.danger,
                foregroundColor: Colors.white,
                padding: const EdgeInsets.symmetric(
                  vertical: 10,
                  horizontal: 18,
                ),
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(8),
                ),
                textStyle: const TextStyle(fontSize: 16),
              ),
              child: Text(_sending ? '탈퇴하는 중…' : '탈퇴하기'),
            ),
          ),
          _FindPasswordLink(api: widget.api, text: '비밀번호를 모르겠어요'),
        ],
      ),
    );
  }

  // 탈퇴했어요 (웹의 /me/account/withdrawn: 알림과 안내 하나)
  Widget _done(String text) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        AccountNotice(text),
        accountHint('가입하지 않아도 지금처럼 글을 보고 올릴 수 있어요.'),
      ],
    );
  }
}

// 계정 화면들이 하는 일 (실패의 문구를 고른다)
// 닉네임을 바꾼 알림 (서버의 AccountController.NICKNAME_CHANGED와 같은 글자)
// 답을 받지 못했는데 다시 받아 보니 바뀌어 있을 때 앱이 스스로 보인다
const nicknameChangedText = '닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요.';

// 로그인이 끝났으면 이 화면(비밀번호 바꾸기, 탈퇴)을 닫고 마이페이지의 로그인 칸으로 돌아간다
// maybePop이 아니라 pop이다: 보내는 동안 뒤로 가기를 막은 PopScope는 화면을 다시 그린 뒤에야 풀려,
// 답이 막 온 때의 maybePop은 화면을 닫지 못했다 (PR 전 검토. 휴대폰에서는 "보내는 중"을 그린 뒤에 답이 온다)
// 이미 닫히는 중이면(맨 위의 화면이 아님) 다시 닫지 않는다: 아래의 마이페이지까지 닫지 않게
void leaveIfLoggedOut(BuildContext context, LoginSession session) {
  if (!context.mounted || session.loggedIn) {
    return;
  }
  final route = ModalRoute.of(context);
  if (route == null || !route.isCurrent) {
    return;
  }
  Navigator.of(context).pop();
}

enum AccountWork { nickname, password, withdraw }

// 칸 문구가 아닌 실패의 문구
// 서버가 문구를 줬으면 그대로 (로그인이 끝남 등), 회원 기능이 없는 서버(404)면 안내, 답을 받지 못했으면 연결을 보라고 한다
String accountFailureText(Object error, AccountWork work) {
  final (cannot, failed) = switch (work) {
    AccountWork.nickname => ('닉네임을 바꿀', '닉네임을 바꾸지'),
    AccountWork.password => ('비밀번호를 바꿀', '비밀번호를 바꾸지'),
    AccountWork.withdraw => ('탈퇴할', '탈퇴하지'),
  };
  if (error is ApiException && error.notFound) {
    return '지금은 $cannot 수 없어요. 잠시 뒤에 다시 시도해 주세요.';
  } else if (error is ApiException && error.message != null) {
    return error.message!;
  } else if (error is ApiException) {
    return '$failed 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  } else {
    return '답을 받지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.';
  }
}

// 계정 화면의 안내 글 (웹의 .hint). 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
Widget accountHint(String text) {
  return Hint(keepWords(text));
}

// 바꾼 뒤의 알림 (웹의 .notice: 위 8, 초록 글자). 생기면 화면 읽기 프로그램이 바로 읽는다
class AccountNotice extends StatelessWidget {
  const AccountNotice(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      liveRegion: true,
      child: Padding(
        padding: const EdgeInsets.only(top: 8),
        child: Text(
          keepWords(text),
          style: const TextStyle(fontSize: 16, color: AppColors.green),
        ),
      ),
    );
  }
}

// 계정 탭의 링크 한 줄 (웹의 .account-links a: 위아래 12, 진한 글자, 줄 전체를 누른다). 누르는 자리는 48 높이다
class _AccountLink extends StatelessWidget {
  const _AccountLink({required this.text, required this.onTap});

  final String text;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      child: InkWell(
        onTap: onTap,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 12),
            child: Text(
              text,
              style: const TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ),
        ),
      ),
    );
  }
}

// 점 목록 (웹의 .withdraw-list: 위 4, 왼쪽 20 들여 점)
class _Bullets extends StatelessWidget {
  const _Bullets(this.items);

  final List<String> items;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 4),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final item in items)
            Padding(
              padding: const EdgeInsets.only(top: 2),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const SizedBox(
                    width: 20,
                    child: Text(
                      '•',
                      textAlign: TextAlign.center,
                      style: TextStyle(fontSize: 16, color: AppColors.text),
                    ),
                  ),
                  Expanded(
                    child: Text(
                      keepWords(item),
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

// "비밀번호를 모르겠어요": 앱 안의 비밀번호 찾기를 연다 (JM-155. 전에는 웹 화면을 앱 안의 브라우저로 열었다. 웹의 .form-links: 위 16, 가운데)
// 새 비밀번호를 정하면 이 휴대폰은 새 로그인으로 바뀌고 마이페이지로 돌아간다
class _FindPasswordLink extends StatelessWidget {
  const _FindPasswordLink({required this.api, required this.text});

  final ApiClient api;
  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 16),
      child: Center(
        child: TextButton(
          onPressed: () async {
            forgetFocus();
            await Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (context) => FindPasswordPage(api: api),
              ),
            );
            // 찾기 화면에 있는 사이 로그인이 끝났으면 돌아와서 이 화면(비밀번호 바꾸기, 탈퇴)도 닫는다.
            // 위에 다른 화면이 있으면 로그인이 끝난 것을 보고도 닫지 못한다 (leaveIfLoggedOut은 맨 위일 때만, JM-155 리뷰)
            if (!context.mounted) {
              return;
            }
            leaveIfLoggedOut(context, api.session);
          },
          style: TextButton.styleFrom(
            foregroundColor: AppColors.green,
            minimumSize: const Size(0, 48),
            padding: const EdgeInsets.symmetric(horizontal: 6),
            textStyle: const TextStyle(
              fontSize: 16,
              decoration: TextDecoration.underline,
            ),
          ),
          child: Text(text),
        ),
      ),
    );
  }
}
