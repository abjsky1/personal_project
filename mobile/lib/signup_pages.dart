import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'models.dart';
import 'my_page.dart';
import 'styles.dart';

// 앱 안의 회원가입과 아이디, 비밀번호 찾기 (JM-155). 전에는 앱 안의 브라우저로 웹 화면을 열었다
// 화면마다 웹의 화면(member/signup.jsp, signup-code.jsp, find-id.jsp, find-password.jsp, find-password-code.jsp, find-password-new.jsp)과
// 같은 칸, 같은 안내, 같은 차례다. 칸의 규칙과 문구는 서버가 웹과 같은 것으로 본다 (앱은 쓴 그대로 보내고 서버의 칸 문구를 칸 아래에 보인다)
// 가입: 가입 칸 → 코드 → 회원이 되고 바로 로그인 (웹은 피드로, 앱은 마이페이지로 돌아간다)
// 비밀번호 찾기: 아이디와 이메일 → 코드 → 새 비밀번호 → 이 휴대폰에 로그인 (웹은 계정 화면으로, 앱은 마이페이지로 돌아간다)
// 표(가입표, 찾기표)는 서버가 준 값을 화면이 들고 있다가 다음 요청에 싣는다 (웹은 쿠키에 둔다)
// 서버가 가입이나 찾기가 없다고 답하면(410) 첫 칸으로 돌아가 그 문구를 보인다 (웹도 첫 화면으로 보낸다)
// 글은 모두 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords, 계정 탭과 같다)

// 가입과 찾기의 일 (실패의 문구를 고른다)
enum MemberWork { signup, findId, findPassword }

// 칸 문구가 아닌 실패의 문구 (계정 탭의 accountFailureText와 같은 갈래)
// 서버가 문구를 줬으면 그대로, 회원 기능이 없는 서버(404)면 안내, 답을 받지 못했으면 연결을 보라고 한다
String memberFailureText(Object error, MemberWork work) {
  final (cannot, failed) = switch (work) {
    MemberWork.signup => ('가입할', '가입하지'),
    MemberWork.findId => ('아이디를 찾을', '아이디를 찾지'),
    MemberWork.findPassword => ('비밀번호를 찾을', '비밀번호를 찾지'),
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

// 가입이나 새 비밀번호로 로그인한 뒤 마이페이지로 돌아간다 (이 화면들을 모두 닫는다). 알림은 아래에 잠깐 보인다
void backToMyPage(BuildContext context, String? notice) {
  final messenger = ScaffoldMessenger.of(context);
  Navigator.of(context).popUntil((route) => route.isFirst);
  if (notice != null) {
    messenger.showSnackBar(SnackBar(content: Text(notice)));
  }
}

// 다른 화면을 열기 전에 칸의 초점을 뗀다: 돌아올 때 그 칸에 초점이 되돌아가 자판이 뜨지 않게 (JM-154에서 찾은 것과 같다)
void forgetFocus() {
  FocusManager.instance.primaryFocus?.unfocus();
}

// 회원가입 (웹의 /signup): 안내, 아이디, 이메일, 비밀번호, 닉네임, 만 14세, [코드 받기], 로그인 링크, 약관 링크
// [코드 받기]가 받아들여지면 코드 화면으로 간다. 코드 화면에서 가입이 없다는 답을 받고 돌아오면 그 문구를 [코드 받기] 아래에 보인다
class SignupPage extends StatefulWidget {
  const SignupPage({super.key, required this.api});

  final ApiClient api;

  @override
  State<SignupPage> createState() => _SignupPageState();
}

class _SignupPageState extends State<SignupPage> {
  final TextEditingController _loginId = TextEditingController();
  final TextEditingController _email = TextEditingController();
  final TextEditingController _password = TextEditingController();
  final TextEditingController _nickname = TextEditingController();
  bool _over14 = false;
  // 칸마다의 문구 (서버의 칸 이름 → 문구들)
  Map<String, List<String>> _fieldErrors = {};
  // 칸 문구가 아닌 실패 ([코드 받기] 아래)
  String? _failure;
  bool _sending = false;

  // 칸 아래에 문구를 보이는 칸 이름 (웹과 같은 자리)
  static const List<String> _shownFields = [
    'loginId',
    'email',
    'password',
    'passwordFits',
    'nickname',
    'over14',
  ];

  @override
  void dispose() {
    _loginId.dispose();
    _email.dispose();
    _password.dispose();
    _nickname.dispose();
    super.dispose();
  }

  // [코드 받기]: 칸을 쓴 그대로 보낸다 (빈 칸, 모양, 길이는 서버가 웹과 같은 규칙과 문구로 본다)
  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    forgetFocus();
    setState(() {
      _sending = true;
      _fieldErrors = {};
      _failure = null;
    });
    try {
      final sent = await widget.api.startSignup(
        loginId: _loginId.text,
        email: _email.text,
        password: _password.text,
        nickname: _nickname.text,
        over14: _over14,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
      });
      // 코드 화면. 가입이 없다는 답을 받고 돌아오면 그 문구를 보인다 (웹은 가입 화면으로 보낸다)
      final gone = await Navigator.of(context).push<String>(
        MaterialPageRoute(
          builder: (context) => SignupCodePage(api: widget.api, sent: sent),
        ),
      );
      if (gone != null && mounted) {
        setState(() {
          _failure = gone;
        });
      }
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        if (error is ApiException && error.fieldErrors.isNotEmpty) {
          _fieldErrors = error.fieldErrors;
          final others = [
            for (final entry in error.fieldErrors.entries)
              if (!_shownFields.contains(entry.key)) ...entry.value,
          ];
          _failure = others.isEmpty ? null : others.join('\n');
        } else {
          _failure = memberFailureText(error, MemberWork.signup);
        }
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    Widget errorsOf(String field) {
      return FieldErrors(_fieldErrors[field]?.map(keepWords).toList());
    }

    return MemberFormPage(
      title: '회원가입',
      busy: _sending,
      children: [
        memberHint('사진 올리기와 댓글은 가입하지 않아도 할 수 있어요.', first: true),
        const FormLabel('아이디'),
        CommentInputField(
          controller: _loginId,
          maxLength: 20,
          label: '아이디',
          latinOnly: true,
        ),
        memberHint('로그인할 때만 써요. 영문 소문자와 숫자 4~20자이고, 다른 사람에게 보이지 않아요.'),
        errorsOf('loginId'),
        const FormLabel('이메일'),
        CommentInputField(
          controller: _email,
          maxLength: 254,
          label: '이메일',
          email: true,
        ),
        memberHint('6자리 코드를 보내요. 아이디나 비밀번호를 찾을 때도 써요.'),
        errorsOf('email'),
        const FormLabel('비밀번호'),
        CommentInputField(
          controller: _password,
          maxLength: 64,
          label: '비밀번호',
          password: true,
        ),
        memberHint('8자 이상'),
        errorsOf('password'),
        errorsOf('passwordFits'),
        const FormLabel('닉네임'),
        CommentInputField(controller: _nickname, maxLength: 20, label: '닉네임'),
        memberHint('다른 사람에게 보이는 이름이에요.'),
        errorsOf('nickname'),
        // 만 14세 (웹의 label.checkbox: 위 16)
        Padding(
          padding: const EdgeInsets.only(top: 16),
          child: CheckboxListTile(
            value: _over14,
            onChanged: (checked) => setState(() => _over14 = checked ?? false),
            controlAffinity: ListTileControlAffinity.leading,
            contentPadding: EdgeInsets.zero,
            dense: true,
            activeColor: AppColors.green,
            title: const Text(
              '만 14세 이상이에요',
              style: TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ),
        ),
        errorsOf('over14'),
        // [코드 받기] (웹의 form button: 가득 채우고 위로 24. 보내는 동안 웹처럼 "보내는 중…")
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: GreenButton(
            text: _sending ? '보내는 중…' : '코드 받기',
            onPressed: _sending ? null : _submit,
          ),
        ),
        FieldErrors(_failure == null ? null : [keepWords(_failure!)]),
        FormLinks(
          prefix: '이미 가입했나요?',
          links: [
            FormLink(text: '로그인', onTap: () => Navigator.of(context).pop()),
          ],
        ),
        TermsLinks(api: widget.api),
      ],
    );
  }
}

// 가입의 코드 화면 (웹의 /signup/code): 코드를 보낸 이메일, 안내, 코드, [확인], 코드 다시 받기
// 맞으면 회원이 되고 로그인한 채 마이페이지로 돌아간다
class SignupCodePage extends StatefulWidget {
  const SignupCodePage({super.key, required this.api, required this.sent});

  final ApiClient api;
  final CodeSent sent;

  @override
  State<SignupCodePage> createState() => _SignupCodePageState();
}

class _SignupCodePageState extends _CodeStepState<SignupCodePage> {
  // 앞서 보낸 확인의 답을 받지 못했다 (가입이 끝났는지 모른다)
  // 그 뒤 다시 보낸 확인이 가입이 없다는 답(410)을 받으면, 앞의 확인으로 가입이 끝난 것으로 본다 (계정 탭의 비밀번호 바꾸기와 같은 생각)
  bool _maybeDone = false;

  @override
  String get _title => '코드 확인';

  @override
  Widget _sentLine() =>
      SentTo(bold: widget.sent.email, tail: '로 6자리 코드를 보냈어요.');

  @override
  String get _hint =>
      '10분 안에 넣어 주세요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 피드백으로 알려 주세요.';

  @override
  MemberWork get _work => MemberWork.signup;

  @override
  Future<void> _send(String code) async {
    try {
      await widget.api.confirmSignup(widget.sent.ticket, code);
    } catch (error) {
      if (error is! ApiException) {
        _maybeDone = true;
      }
      rethrow;
    }
    if (mounted) {
      backToMyPage(context, '가입을 마쳤어요.');
    }
  }

  @override
  Future<String> _askResend() {
    return widget.api.resendSignupCode(widget.sent.ticket);
  }

  @override
  void _gone(ApiException error) {
    // 답을 받지 못한 확인으로 가입이 끝났을 수 있다: 로그인 칸으로 돌아가 그 칸 위에 안내한다
    if (_maybeDone && error.code == 'SIGNUP_GONE') {
      widget.api.session.explainEnded(
        '앞서 보낸 코드로 가입이 이미 끝났을 수 있어요. 아이디와 비밀번호로 로그인해 보세요.',
      );
      backToMyPage(context, null);
      return;
    }
    Navigator.of(context).pop(error.message);
  }
}

// 아이디 찾기 (웹의 /find/id): 가입한 이메일, [아이디 받기], 비밀번호 찾기 링크
// 보내면 같은 화면이 "...로 메일을 보냈어요."로 바뀐다 (가입한 이메일이든 아니든 같다)
class FindIdPage extends StatefulWidget {
  const FindIdPage({super.key, required this.api});

  final ApiClient api;

  @override
  State<FindIdPage> createState() => _FindIdPageState();
}

class _FindIdPageState extends State<FindIdPage> {
  final TextEditingController _email = TextEditingController();
  List<String>? _emailErrors;
  String? _failure;
  bool _sending = false;
  // 메일을 보낸 이메일. 있으면 칸 대신 보냈다는 안내 (웹의 sentTo)
  String? _sentTo;

  @override
  void dispose() {
    _email.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    forgetFocus();
    setState(() {
      _sending = true;
      _emailErrors = null;
      _failure = null;
    });
    try {
      final sentTo = await widget.api.findId(_email.text);
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        _sentTo = sentTo;
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        if (error is ApiException && error.fieldErrors.isNotEmpty) {
          _emailErrors = error.fieldErrors['email'];
          final others = [
            for (final entry in error.fieldErrors.entries)
              if (entry.key != 'email') ...entry.value,
          ];
          _failure = others.isEmpty ? null : others.join('\n');
        } else {
          _failure = memberFailureText(error, MemberWork.findId);
        }
      });
    }
  }

  // 비밀번호 찾기로 (이 화면 대신)
  void _openFindPassword() {
    forgetFocus();
    Navigator.of(context).pushReplacement(
      MaterialPageRoute(
        builder: (context) => FindPasswordPage(api: widget.api),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final sentTo = _sentTo;
    if (sentTo != null) {
      return MemberFormPage(
        title: '아이디 찾기',
        busy: false,
        children: [
          SentTo(bold: sentTo, tail: '로 메일을 보냈어요.'),
          memberHint(
            '가입한 이메일이면 아이디를, 아니면 가입한 계정이 없다는 안내를 보냈어요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 피드백으로 알려 주세요.',
          ),
          FormLinks(
            links: [
              if (!widget.api.session.loggedIn)
                FormLink(text: '로그인', onTap: () => Navigator.of(context).pop()),
              FormLink(
                text: '다른 이메일로 찾기',
                onTap: () => setState(() {
                  _sentTo = null;
                  _email.clear();
                }),
              ),
            ],
          ),
        ],
      );
    }
    return MemberFormPage(
      title: '아이디 찾기',
      busy: _sending,
      children: [
        const FormLabel('가입한 이메일', first: true),
        CommentInputField(
          controller: _email,
          maxLength: 254,
          label: '가입한 이메일',
          email: true,
          onSubmitted: _submit,
        ),
        memberHint('이 이메일로 아이디를 보내요.'),
        FieldErrors(_emailErrors?.map(keepWords).toList()),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: GreenButton(
            text: _sending ? '보내는 중…' : '아이디 받기',
            onPressed: _sending ? null : _submit,
          ),
        ),
        FieldErrors(_failure == null ? null : [keepWords(_failure!)]),
        FormLinks(
          prefix: '비밀번호가 기억나지 않나요?',
          links: [FormLink(text: '비밀번호 찾기', onTap: _openFindPassword)],
        ),
      ],
    );
  }
}

// 비밀번호 찾기 (웹의 /find/password): 안내, 아이디, 가입한 이메일, [코드 받기], 아이디 찾기 링크
// 로그인 칸의 "비밀번호 찾기"와 계정 탭의 "지금 비밀번호를 모르겠어요", "비밀번호를 모르겠어요"가 연다
// 코드 화면이나 새 비밀번호 화면에서 찾기가 없다는 답을 받고 돌아오면 그 문구를 [코드 받기] 아래에 보인다 (웹의 findError)
class FindPasswordPage extends StatefulWidget {
  const FindPasswordPage({super.key, required this.api});

  final ApiClient api;

  @override
  State<FindPasswordPage> createState() => _FindPasswordPageState();
}

class _FindPasswordPageState extends State<FindPasswordPage> {
  final TextEditingController _loginId = TextEditingController();
  final TextEditingController _email = TextEditingController();
  Map<String, List<String>> _fieldErrors = {};
  String? _failure;
  bool _sending = false;

  @override
  void dispose() {
    _loginId.dispose();
    _email.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    forgetFocus();
    setState(() {
      _sending = true;
      _fieldErrors = {};
      _failure = null;
    });
    try {
      final sent = await widget.api.startPasswordFind(
        _loginId.text,
        _email.text,
      );
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
      });
      final gone = await Navigator.of(context).push<String>(
        MaterialPageRoute(
          builder: (context) =>
              FindPasswordCodePage(api: widget.api, sent: sent),
        ),
      );
      if (gone != null && mounted) {
        setState(() {
          _failure = gone;
        });
      }
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        if (error is ApiException && error.fieldErrors.isNotEmpty) {
          _fieldErrors = error.fieldErrors;
          final others = [
            for (final entry in error.fieldErrors.entries)
              if (entry.key != 'loginId' && entry.key != 'email')
                ...entry.value,
          ];
          _failure = others.isEmpty ? null : others.join('\n');
        } else {
          _failure = memberFailureText(error, MemberWork.findPassword);
        }
      });
    }
  }

  // 아이디 찾기로 (이 화면 대신)
  void _openFindId() {
    forgetFocus();
    Navigator.of(context).pushReplacement(
      MaterialPageRoute(builder: (context) => FindIdPage(api: widget.api)),
    );
  }

  @override
  Widget build(BuildContext context) {
    Widget errorsOf(String field) {
      return FieldErrors(_fieldErrors[field]?.map(keepWords).toList());
    }

    return MemberFormPage(
      title: '비밀번호 찾기',
      busy: _sending,
      children: [
        memberHint(
          '아이디와 가입한 이메일을 넣으면 그 이메일로 6자리 코드를 보내요. 코드를 넣고 새 비밀번호를 정해요.',
          first: true,
        ),
        const FormLabel('아이디'),
        CommentInputField(
          controller: _loginId,
          maxLength: 20,
          label: '아이디',
          latinOnly: true,
        ),
        errorsOf('loginId'),
        const FormLabel('가입한 이메일'),
        CommentInputField(
          controller: _email,
          maxLength: 254,
          label: '가입한 이메일',
          email: true,
          onSubmitted: _submit,
        ),
        errorsOf('email'),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: GreenButton(
            text: _sending ? '보내는 중…' : '코드 받기',
            onPressed: _sending ? null : _submit,
          ),
        ),
        FieldErrors(_failure == null ? null : [keepWords(_failure!)]),
        FormLinks(
          prefix: '아이디가 기억나지 않나요?',
          links: [FormLink(text: '아이디 찾기', onTap: _openFindId)],
        ),
      ],
    );
  }
}

// 비밀번호 찾기의 코드 화면 (웹의 /find/password/code): 메일을 보낸 이메일, 안내, 코드, [확인], 코드 다시 받기
// 맞으면 새 비밀번호 화면을 연다. 새 비밀번호 화면이 찾기가 없다는 답을 받고 돌아오면 이 화면도 닫고 첫 칸으로 그 문구를 넘긴다
class FindPasswordCodePage extends StatefulWidget {
  const FindPasswordCodePage({
    super.key,
    required this.api,
    required this.sent,
  });

  final ApiClient api;
  final CodeSent sent;

  @override
  State<FindPasswordCodePage> createState() => _FindPasswordCodePageState();
}

class _FindPasswordCodePageState extends _CodeStepState<FindPasswordCodePage> {
  // 지금의 찾기표. 코드를 맞히면 서버가 준 새 표로 바뀐다 (새 비밀번호 화면에서 돌아와 다시 맞혀도 같은 표와 아이디를 받는다)
  late String _ticket = widget.sent.ticket;

  @override
  String get _title => '코드 확인';

  @override
  Widget _sentLine() => SentTo(bold: widget.sent.email, tail: '로 메일을 보냈어요.');

  @override
  String get _hint =>
      '아이디와 이메일이 맞으면 6자리 코드가, 아니면 맞는 계정이 없다는 안내가 가요. 코드는 10분 안에 넣어 주세요. 안 보이면 스팸함도 확인해 주세요. 그래도 안 오면 피드백으로 알려 주세요.';

  @override
  MemberWork get _work => MemberWork.findPassword;

  @override
  Future<void> _send(String code) async {
    final checked = await widget.api.confirmPasswordFind(_ticket, code);
    _ticket = checked.ticket;
    if (!mounted) {
      return;
    }
    final gone = await Navigator.of(context).push<String>(
      MaterialPageRoute(
        builder: (context) =>
            NewPasswordPage(api: widget.api, checked: checked),
      ),
    );
    if (gone != null && mounted) {
      Navigator.of(context).pop(gone);
    }
  }

  @override
  Future<String> _askResend() {
    return widget.api.resendPasswordCode(_ticket);
  }

  // 코드를 맞힌 뒤(새 비밀번호 화면에서 돌아옴)에는 다시 받기를 보이지 않는다. 서버는 맞힌 찾기의 다시 받기를
  // 받지 않아(410) 첫 칸으로 튕겼다 (JM-155 리뷰). 웹은 맞힌 뒤 코드 화면을 열면 새 비밀번호 화면으로 보낸다.
  // 여기서는 [확인]을 다시 누르면 새 비밀번호 화면이 다시 열린다
  @override
  bool get _canResend => _ticket == widget.sent.ticket;

  @override
  void _gone(ApiException error) {
    Navigator.of(context).pop(error.message);
  }
}

// 새 비밀번호 (웹의 /find/password/new): 어느 아이디인지, 10분 안내, 새 비밀번호(8자 이상), 새 비밀번호 확인, 안내, [비밀번호 바꾸기]
// 웹의 "로그인 유지" 칸은 없다 (앱의 로그인은 늘 30일)
// 정하면 그 계정의 다른 로그인은 모두 끊기고 이 휴대폰만 로그인한 채 마이페이지로 돌아간다 (웹은 계정 화면으로)
class NewPasswordPage extends StatefulWidget {
  const NewPasswordPage({super.key, required this.api, required this.checked});

  final ApiClient api;
  final CodeChecked checked;

  @override
  State<NewPasswordPage> createState() => _NewPasswordPageState();
}

class _NewPasswordPageState extends State<NewPasswordPage> {
  final TextEditingController _password = TextEditingController();
  final TextEditingController _again = TextEditingController();
  Map<String, List<String>> _fieldErrors = {};
  String? _failure;
  bool _sending = false;

  static const List<String> _shownFields = [
    'password',
    'passwordFits',
    'passwordAgain',
    'passwordSame',
  ];

  @override
  void dispose() {
    _password.dispose();
    _again.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    forgetFocus();
    setState(() {
      _sending = true;
      _fieldErrors = {};
      _failure = null;
    });
    try {
      final notice = await widget.api.resetPassword(
        ticket: widget.checked.ticket,
        password: _password.text,
        passwordAgain: _again.text,
      );
      if (!mounted) {
        return;
      }
      backToMyPage(context, notice);
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 찾기가 없다(410): 첫 칸으로 돌아가 그 문구를 보인다 (코드 화면이 넘긴다)
      if (error is ApiException && error.code == 'FIND_GONE') {
        Navigator.of(context).pop(error.message);
        return;
      }
      // 이미 바뀌었다(409, 두 번 누름이나 답을 받지 못하고 다시 보냄): 마이페이지로 돌아가 새 비밀번호로 로그인해 보라고 한다
      // 로그인하지 않았으면 로그인 칸 위에, 로그인했으면(계정 탭에서 연 찾기) 아래에 잠깐 보인다
      if (error is ApiException && error.code == 'PASSWORD_ALREADY_RESET') {
        final session = widget.api.session;
        // 로그인한 채라도 이 계정의 비밀번호가 바뀌었다면 서버는 이미 그 로그인을 모두 끊었다 (앞의 답을 받지 못했다).
        // 먼저 서버에 묻고 끝났으면 로그인 칸으로 보낸다. 묻는 동안은 "바꾸는 중…"으로 둔다 (JM-155 리뷰, JM-154와 같다)
        if (session.loggedIn) {
          await widget.api.checkLogin();
          if (!mounted) {
            return;
          }
        }
        if (session.loggedIn) {
          backToMyPage(context, error.message);
        } else {
          session.explainEnded(error.message);
          backToMyPage(context, null);
        }
        return;
      }
      setState(() {
        _sending = false;
        // 비밀번호 칸은 웹처럼 비운다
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
          _failure = memberFailureText(error, MemberWork.findPassword);
        }
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    Widget errorsOf(String field) {
      return FieldErrors(_fieldErrors[field]?.map(keepWords).toList());
    }

    return MemberFormPage(
      title: '새 비밀번호',
      busy: _sending,
      children: [
        SentTo(
          head: '아이디 ',
          bold: widget.checked.loginId,
          tail: '의 새 비밀번호를 정해요.',
        ),
        const MemberNotice('코드를 확인했어요. 10분 안에 새 비밀번호를 정해 주세요.'),
        const FormLabel('새 비밀번호'),
        CommentInputField(
          controller: _password,
          maxLength: 64,
          label: '새 비밀번호',
          password: true,
        ),
        memberHint('8자 이상'),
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
        memberHint('바꾸면 이 계정으로 로그인해 둔 다른 기기는 모두 로그아웃돼요.'),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: GreenButton(
            text: _sending ? '바꾸는 중…' : '비밀번호 바꾸기',
            onPressed: _sending ? null : _submit,
          ),
        ),
        FieldErrors(_failure == null ? null : [keepWords(_failure!)]),
      ],
    );
  }
}

// 코드 화면 둘(가입, 비밀번호 찾기)이 함께 쓰는 것: 코드 칸, [확인], 코드 다시 받기, 알림과 문구
// 웹의 두 코드 화면도 같은 모양이다 (signup-code.jsp, find-password-code.jsp)
abstract class _CodeStepState<T extends StatefulWidget> extends State<T> {
  final TextEditingController _code = TextEditingController();
  // 코드 칸 아래의 문구 (틀림, 다 씀, 하루 한도, 1분 안 됨, 다섯 통)
  List<String>? _codeErrors;
  // 다시 보냈다는 알림 (웹의 codeNotice)
  String? _notice;
  // 칸 문구가 아닌 실패 (답을 받지 못함 등)
  String? _failure;
  bool _sending = false;
  bool _resending = false;

  String get _title;
  Widget _sentLine();
  String get _hint;
  MemberWork get _work;

  // 코드를 보내고, 맞으면 다음으로 간다. 틀리면 ApiException을 던진다
  Future<void> _send(String code);

  // 코드를 다시 보내 달라고 하고 알림을 받는다
  Future<String> _askResend();

  // 가입이나 찾기가 없다는 답(410)을 받았다: 첫 칸으로 돌아간다
  void _gone(ApiException error);

  // 코드 다시 받기를 보일지 (비밀번호 찾기는 코드를 맞힌 뒤에는 보이지 않는다)
  bool get _canResend => true;

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  bool get _busy => _sending || _resending;

  Future<void> _submit() async {
    if (_busy) {
      return;
    }
    forgetFocus();
    setState(() {
      _sending = true;
      _codeErrors = null;
      _notice = null;
      _failure = null;
    });
    try {
      await _send(_code.text);
      // 다음 화면에서 돌아왔다 (비밀번호 찾기의 새 비밀번호 화면에서 뒤로)
      if (mounted) {
        setState(() {
          _sending = false;
        });
      }
    } catch (error) {
      _failed(error, () => _sending = false);
    }
  }

  // 코드 다시 받기: 받은 코드 칸은 비운다 (앞의 코드는 쓸 수 없다)
  Future<void> _resend() async {
    if (_busy) {
      return;
    }
    forgetFocus();
    setState(() {
      _resending = true;
      _codeErrors = null;
      _notice = null;
      _failure = null;
    });
    try {
      final notice = await _askResend();
      if (!mounted) {
        return;
      }
      setState(() {
        _resending = false;
        _notice = notice;
        _code.clear();
      });
    } catch (error) {
      _failed(error, () => _resending = false);
    }
  }

  // 실패: 가입이나 찾기가 없으면(410) 첫 칸으로, 칸의 문구면 코드 칸 아래에, 아니면 단추 아래에
  void _failed(Object error, void Function() done) {
    if (!mounted) {
      return;
    }
    setState(done);
    if (error is ApiException && error.statusCode == 410) {
      _gone(error);
      return;
    }
    setState(() {
      if (error is ApiException && error.fieldErrors.isNotEmpty) {
        _codeErrors = error.fieldErrors['code'];
        final others = [
          for (final entry in error.fieldErrors.entries)
            if (entry.key != 'code') ...entry.value,
        ];
        _failure = others.isEmpty ? null : others.join('\n');
      } else {
        _failure = memberFailureText(error, _work);
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final notice = _notice;
    return MemberFormPage(
      title: _title,
      busy: _busy,
      children: [
        _sentLine(),
        if (notice != null) MemberNotice(notice),
        memberHint(_hint),
        const FormLabel('코드'),
        CommentInputField(
          controller: _code,
          maxLength: 6,
          label: '코드',
          number: true,
          autofill: const [AutofillHints.oneTimeCode],
          onSubmitted: _submit,
        ),
        FieldErrors(_codeErrors?.map(keepWords).toList()),
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: GreenButton(
            text: _sending ? '확인하는 중…' : '확인',
            onPressed: _busy ? null : _submit,
          ),
        ),
        FieldErrors(_failure == null ? null : [keepWords(_failure!)]),
        // 코드 다시 받기 (웹의 .link-button: 가운데 초록 밑줄 글자)
        if (_canResend)
          FormLinks(
            links: [
              FormLink(
                text: _resending ? '보내는 중…' : '코드 다시 받기',
                onTap: _busy ? null : _resend,
              ),
            ],
          ),
      ],
    );
  }
}

// 가입과 찾기 화면의 틀: 위 막대의 제목, 가운데 400 폭의 칸들 (계정 탭의 비밀번호 바꾸기 화면과 같은 틀)
// busy: 보내는 동안. 뒤로 가지 않고(PopScope) 칸을 누르지 못한다 (계정 탭과 같다)
class MemberFormPage extends StatelessWidget {
  const MemberFormPage({
    super.key,
    required this.title,
    required this.busy,
    required this.children,
  });

  final String title;
  final bool busy;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: !busy,
      child: Scaffold(
        appBar: AppBar(title: Text(title)),
        body: ListView(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
          children: [
            Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 400),
                child: IgnorePointer(
                  ignoring: busy,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: children,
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

// 안내 글 (웹의 .hint). 첫 줄이면 위 여백이 없다. 낱말 가운데에서 줄을 바꾸지 않는다
Widget memberHint(String text, {bool first = false}) {
  final hint = Hint(keepWords(text));
  if (!first) {
    return hint;
  }
  return Padding(
    padding: const EdgeInsets.only(bottom: 4),
    child: Text(
      keepWords(text),
      style: const TextStyle(fontSize: 13.6, color: AppColors.hint),
    ),
  );
}

// 굵은 값이 든 한 줄 (웹의 .code-sent: "<strong>이메일</strong>로 6자리 코드를 보냈어요.")
class SentTo extends StatelessWidget {
  const SentTo({
    super.key,
    this.head = '',
    required this.bold,
    required this.tail,
  });

  final String head;
  final String bold;
  final String tail;

  @override
  Widget build(BuildContext context) {
    return Text.rich(
      TextSpan(
        style: const TextStyle(fontSize: 16, color: AppColors.text),
        children: [
          if (head.isNotEmpty) TextSpan(text: head),
          TextSpan(
            text: bold,
            style: const TextStyle(fontWeight: FontWeight.w700),
          ),
          TextSpan(text: keepWords(tail)),
        ],
      ),
    );
  }
}

// 다시 보냈다는 알림 (웹의 .notice: 위 8, 초록 글자). 생기면 화면 읽기 프로그램이 바로 읽는다
class MemberNotice extends StatelessWidget {
  const MemberNotice(this.text, {super.key});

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

// 링크 줄 (웹의 .form-links: 위 16, 가운데, 회색 글자에 초록 링크)
class FormLinks extends StatelessWidget {
  const FormLinks({super.key, this.prefix, required this.links});

  final String? prefix;
  final List<FormLink> links;

  @override
  Widget build(BuildContext context) {
    final prefix = this.prefix;
    return Padding(
      padding: const EdgeInsets.only(top: 16),
      child: Wrap(
        alignment: WrapAlignment.center,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: prefix == null ? 12 : 0,
        children: [
          if (prefix != null)
            Text(
              prefix,
              style: const TextStyle(fontSize: 16, color: AppColors.gray),
            ),
          ...links,
        ],
      ),
    );
  }
}

// 링크 글자 (웹의 링크: 초록 밑줄). 누르는 자리는 48 높이다. onTap이 null이면 누를 수 없다
class FormLink extends StatelessWidget {
  const FormLink({super.key, required this.text, required this.onTap});

  final String text;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return TextButton(
      onPressed: onTap,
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
    );
  }
}

// 이용약관과 개인정보처리방침 (웹의 바닥글 footer.jspf: 위에 줄, 가운데 작은 회색 밑줄 글자)
// 웹 화면을 앱 안의 브라우저로 연다 (열지 못하면 알린다)
class TermsLinks extends StatelessWidget {
  const TermsLinks({super.key, required this.api});

  final ApiClient api;

  @override
  Widget build(BuildContext context) {
    Future<void> open(String path) async {
      final opened = await openWebPage(api.webPage(path));
      if (!opened && context.mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(const SnackBar(content: Text('웹 화면을 열지 못했어요.')));
      }
    }

    Widget link(String text, String path) {
      return TextButton(
        onPressed: () => open(path),
        style: TextButton.styleFrom(
          foregroundColor: AppColors.gray,
          minimumSize: const Size(0, 48),
          padding: const EdgeInsets.symmetric(horizontal: 6),
          textStyle: const TextStyle(
            fontSize: 13.6,
            decoration: TextDecoration.underline,
          ),
        ),
        child: Text(text),
      );
    }

    return Padding(
      padding: const EdgeInsets.only(top: 24),
      child: DecoratedBox(
        decoration: const BoxDecoration(
          border: Border(top: BorderSide(color: AppColors.line)),
        ),
        child: Padding(
          padding: const EdgeInsets.only(top: 8),
          child: Wrap(
            alignment: WrapAlignment.center,
            spacing: 12,
            children: [link('이용약관', '/terms'), link('개인정보처리방침', '/privacy')],
          ),
        ),
      ),
    );
  }
}
