import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'models.dart';

// 피드백 남기기 화면 (JM-134). 웹의 피드백 남기기(feedback/new.jsp)와 같은 칸, 같은 문구, 같은 차례다
// 안내 둘, 제목, 내용(여덟 줄), 닉네임, 비밀번호와 안내, 가득 찬 [남기기]
// 칸 검사(빈칸, 길이, 회원이 쓰는 닉네임, 비밀번호 모양)는 서버가 웹과 같은 규칙으로 하고, 앱은 서버가 준 문구를 그 칸 아래에 보여 준다
// 남기면 이 화면을 그 피드백의 상세로 바꾼다 (웹이 남긴 뒤 그 글의 상세로 가는 것과 같다)
// 로그인했으면(JM-142, 웹의 JM-137과 같다) 닉네임과 비밀번호 칸 없이 회원의 닉네임으로 남긴다. 누구로 남기는지는 따로 적지 않는다
// 남기다가 로그인이 끝났으면 두 칸이 다시 보인다. 숨긴 칸에 쓴 것과 제목, 내용은 그대로 둔다
class FeedbackWritePage extends StatefulWidget {
  const FeedbackWritePage({
    super.key,
    required this.api,
    required this.detailPage,
    required this.onCreated,
    this.onUnsure,
  });

  final ApiClient api;
  // 남긴 피드백의 상세 화면을 만든다 (목록이 만든다: 지우면 목록을 다시 받는 알림을 달아 준다)
  final Widget Function(int feedbackId) detailPage;
  // 남겼거나, 답을 받지 못해 남았는지 모를 때 부른다. 목록이 1쪽부터 다시 받아 새 글을 맨 위에 보인다
  final VoidCallback onCreated;
  // 남았는지 모를 때 부른다. 목록이 이 화면을 나온 뒤에 한 번 더 받는다 (늦게 남은 피드백도 보이게, JM-134 검토)
  final VoidCallback? onUnsure;

  @override
  State<FeedbackWritePage> createState() => _FeedbackWritePageState();
}

class _FeedbackWritePageState extends State<FeedbackWritePage> {
  final TextEditingController _title = TextEditingController();
  final TextEditingController _content = TextEditingController();
  final TextEditingController _nickname = TextEditingController();
  final TextEditingController _password = TextEditingController();
  // 서버가 준 칸마다의 문구 (칸 이름 title, content, nickname, password → 문구들)
  Map<String, List<String>> _fieldErrors = {};
  // 칸과 상관없는 실패 문구 (예: 답을 받지 못함). 없으면 null
  String? _failure;
  // 보내고 답을 기다리는 중인지 (그동안 또 보내지 못하게 단추를 막는다)
  bool _sending = false;
  // 이 화면에서 보낸 것 가운데 남았을 수도 있는 것이 있었는지 (JM-134 검토, 사진 올리기의 _maybeSaved와 같다)
  // 있었으면 그 뒤의 실패가 "남지 않았어요"로 확실해도 남았는지 모른다는 문구를 그대로 보인다: 앞서 보낸 것이 남았을 수 있다
  bool _maybeSaved = false;
  // 첫 문구를 그린 자리. 실패하면 이 문구가 보이게 화면을 움직인다 (댓글 칸과 같다)
  final GlobalKey _messageKey = GlobalKey();

  // 문구를 보일 칸의 이름, 위에서부터 (서버의 FeedbackCreateForm과 같다)
  static const List<String> _shownFields = [
    'title',
    'content',
    'nickname',
    'password',
  ];

  @override
  void dispose() {
    _title.dispose();
    _content.dispose();
    _nickname.dispose();
    _password.dispose();
    super.dispose();
  }

  // [남기기]: 보내는 동안 단추를 막는다. 남기면 이 화면을 그 피드백의 상세로 바꾼다
  // 남기지 못했으면 쓴 것을 그대로 두고 문구를 보인다
  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    FocusScope.of(context).unfocus();
    // 로그인했으면 회원으로 남긴다: 닉네임과 비밀번호는 보내지 않는다 (JM-142)
    final member = widget.api.session.loggedIn;
    setState(() {
      _sending = true;
      _fieldErrors = {};
      _failure = null;
    });
    final input = FeedbackInput(
      title: _title.text,
      content: _content.text,
      nickname: member ? null : _nickname.text,
      password: member ? null : _password.text,
    );
    try {
      final id = await widget.api.writeFeedback(input);
      // 1. 남겼다: 목록이 새 글을 받게 하고, 이 화면을 그 피드백의 상세로 바꾼다
      //    답을 기다리는 사이에 이 화면을 나갔으면(맨 위의 화면이 아니면) 바꾸지 않는다.
      //    나가는 중인 화면은 아직 mounted라서, 바꾸면 이 화면 대신 아래의 목록 화면이 상세로 바뀐다 (사진 올리기와 같다)
      widget.onCreated();
      if (!mounted || !(ModalRoute.of(context)?.isCurrent ?? false)) {
        return;
      }
      Navigator.of(context).pushReplacement(
        MaterialPageRoute(builder: (context) => widget.detailPage(id)),
      );
    } catch (error) {
      // 2. 남았을 수도 있으면 목록을 새로 받게 해 둔다 (목록에서 보고 다시 남길지 고르게)
      //    이 화면을 나온 뒤에도 한 번 더 받게 알린다 (onUnsure)
      if (feedbackMaybeSaved(error)) {
        _maybeSaved = true;
        widget.onCreated();
        widget.onUnsure?.call();
      }
      if (!mounted) {
        return;
      }
      // 로그인이 끝났으면(401) ApiClient가 휴대폰의 로그인을 지워, 이 화면이 닉네임과 비밀번호 칸을 다시 그린다
      setState(() {
        _sending = false;
        _showError(error, member: member);
      });
      _showMessage();
    }
  }

  // 실패를 보일 문구로 바꾼다. 칸 검사에 걸렸으면 칸마다, 아니면 단추 아래에 하나
  // member: 회원으로 보냈는지 (JM-142). 숨긴 칸의 문구만 오면(로그인을 모르는 서버) 단추 아래에 알린다 (사진 올리기와 같다)
  void _showError(Object error, {required bool member}) {
    if (error is ApiException &&
        _firstField(error.fieldErrors, member) != null) {
      _fieldErrors = error.fieldErrors;
      _failure = null;
    } else {
      _fieldErrors = {};
      _failure = feedbackWriteFailureText(
        error,
        earlierMaybeSaved: _maybeSaved,
      );
    }
  }

  // 첫 문구가 보이게 화면을 움직인다 (댓글 칸의 _showFailure와 같다: 이미 보이면 그대로 둔다)
  void _showMessage() {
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

  // 문구가 있는 첫 칸의 이름 (위에서부터. 칸 문구가 없으면 null). member면 닉네임과 비밀번호 칸은 없다
  static String? _firstField(Map<String, List<String>> errors, bool member) {
    for (final field in _shownFields) {
      if (member && (field == 'nickname' || field == 'password')) {
        continue;
      }
      if (errors[field]?.isNotEmpty ?? false) {
        return field;
      }
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    // 로그인 상태가 바뀌면 다시 그린다 (JM-142): 남기다가 로그인이 끝난 것을 알면 닉네임과 비밀번호 칸이 다시 보인다
    return ListenableBuilder(
      listenable: widget.api.session,
      builder: (context, child) => _page(),
    );
  }

  Widget _page() {
    final member = widget.api.session.loggedIn;
    // 첫 문구에만 키를 단다 (칸 문구가 있으면 위의 첫 칸, 없으면 단추 아래의 문구)
    final first = _firstField(_fieldErrors, member);
    Key? keyOf(String? field) => field == first ? _messageKey : null;
    return Scaffold(
      appBar: AppBar(title: const Text('피드백 남기기')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 웹의 글쓰기 칸 폭(560)을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
          Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 560),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  // 1. 공개 게시판이라 개인정보를 적지 말라고 먼저 알린다 (웹과 같은 안내 둘)
                  const Hint('누구나 볼 수 있는 게시판이에요. 연락처 같은 개인정보는 적지 말아 주세요.'),
                  const Hint(
                    '글이나 댓글의 비밀번호를 잊었다면 여기에 삭제를 요청해 주세요. 운영자가 확인하고 처리해요.',
                  ),
                  // 2. 제목
                  const FormLabel('제목'),
                  CommentInputField(
                    controller: _title,
                    maxLength: 100,
                    label: '제목',
                  ),
                  FieldErrors(_fieldErrors['title'], key: keyOf('title')),
                  // 3. 내용 (웹의 textarea rows="8")
                  const FormLabel('내용'),
                  CommentInputField(
                    controller: _content,
                    maxLength: 2000,
                    label: '내용',
                    lines: 8,
                  ),
                  FieldErrors(_fieldErrors['content'], key: keyOf('content')),
                  // 4와 5. 로그인했으면 없다 (JM-142, 웹과 같다)
                  if (!member) ...[
                    // 4. 닉네임
                    const FormLabel('닉네임'),
                    CommentInputField(
                      controller: _nickname,
                      maxLength: 20,
                      label: '닉네임',
                    ),
                    FieldErrors(
                      _fieldErrors['nickname'],
                      key: keyOf('nickname'),
                    ),
                    // 5. 비밀번호
                    const FormLabel('비밀번호'),
                    CommentInputField(
                      controller: _password,
                      maxLength: 20,
                      label: '비밀번호',
                      password: true,
                      // 마지막 칸이라 키보드의 완료가 [남기기]와 같다 (댓글 칸과 웹의 Enter처럼). 두 번 보내기는 _submit이 막는다
                      onSubmitted: _submit,
                    ),
                    const Hint('글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'),
                    FieldErrors(
                      _fieldErrors['password'],
                      key: keyOf('password'),
                    ),
                  ],
                  // 6. [남기기] (웹의 form button: 가득 채우고 위로 24)
                  Padding(
                    padding: const EdgeInsets.only(top: 24),
                    child: GreenButton(
                      text: _sending ? '남기는 중…' : '남기기',
                      onPressed: _sending ? null : _submit,
                    ),
                  ),
                  FieldErrors(
                    _failure == null ? null : [_failure!],
                    key: keyOf(null),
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

// 실패했지만 피드백이 남았을 수도 있는지. 그렇다면 목록을 새로 받게 해 두고 목록을 보라고 알린다
// - 답을 받지 못함 (시간 초과, 끊긴 연결, 답을 읽지 못함): 서버가 남기고 답만 오지 못했을 수 있다
// - 서버 앞단(nginx)의 502, 504: 뒤의 서버가 남긴 뒤에 연결이 끊겼을 수 있다 (사진 올리기와 같은 기준)
// 남지 않은 것이 확실한 실패: 서버가 거절한 답 (400 칸 검사 등)
bool feedbackMaybeSaved(Object error) {
  if (error is ApiException) {
    return error.statusCode == 502 || error.statusCode == 504;
  } else {
    return true;
  }
}

// 남기지 못했을 때 단추 아래에 보일 문구 (칸 검사가 아닌 실패)
// 남았는지 모르면 목록을 보고 다시 남기라고 한다 (그대로 다시 누르면 같은 피드백이 둘 남을 수 있다. 댓글과 같다)
// earlierMaybeSaved: 이 화면에서 앞서 보낸 것이 남았을 수도 있다. 이번 실패가 확실해도 목록을 보라고 한다 (JM-134 검토)
// 회원으로 남기다가 로그인이 끝났으면(401 LOGIN_EXPIRED, JM-142) 비회원으로 남기는 길을 알린다 (댓글과 같은 문구)
//   앞서 보낸 것이 남았을 수도 있으면 목록을 먼저 보라는 말을 붙인다 (PR 전 검토: 닉네임과 비밀번호 칸이 왜 생겼는지도 알리게.
//   사진 올리기의 문구와 같은 짜임)
String feedbackWriteFailureText(
  Object error, {
  bool earlierMaybeSaved = false,
}) {
  if (error is ApiException && error.code == 'LOGIN_EXPIRED') {
    return earlierMaybeSaved
        ? '로그인이 끝났어요. 앞서 보낸 피드백이 목록에 없으면 닉네임과 비밀번호를 넣어 남기거나, 마이페이지에서 다시 로그인한 뒤 남겨 주세요.'
        : guestAgainText;
  } else if (earlierMaybeSaved || feedbackMaybeSaved(error)) {
    return '답을 받지 못해 피드백이 남았는지 알 수 없어요. 목록에 없으면 다시 남겨 주세요.';
  } else {
    return '피드백을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}
