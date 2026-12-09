import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'board_list.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'feedback_write_page.dart';
import 'models.dart';
import 'styles.dart';

// 피드백 목록 (JM-134). 아래 탭 막대의 "피드백" 탭이다. 웹의 피드백 목록(feedback/list.jsp)과 같은 글, 같은 순서다
// 위 막대 오른쪽 끝에 초록 [피드백 남기기] (웹의 머리 오른쪽 끝 단추와 같은 글), 목록 위에 웹과 같은 안내 글
// 피드백을 남기거나 지우면 목록을 1쪽부터 다시 받는다 (웹도 남기면 그 글로, 지우면 목록의 1쪽으로 간다)
class FeedbackListPage extends StatefulWidget {
  const FeedbackListPage({super.key, required this.api});

  final ApiClient api;

  @override
  State<FeedbackListPage> createState() => _FeedbackListPageState();
}

class _FeedbackListPageState extends State<FeedbackListPage> {
  // 목록 틀을 가리키는 열쇠. 남기거나 지운 뒤 이 열쇠로 목록을 다시 받게 한다 (reload)
  final GlobalKey<BoardListState<FeedbackSummary>> _list = GlobalKey();

  // 한 쪽을 받아 목록 틀에 넘긴다
  Future<BoardChunk<FeedbackSummary>> _fetch(int page) async {
    final result = await widget.api.fetchFeedbacks(page);
    return BoardChunk(result.feedbacks, result.totalPages);
  }

  // 목록을 1쪽부터 다시 받는다
  void _reload() {
    _list.currentState?.reload();
  }

  // 피드백 상세 화면. 지우면 목록을 다시 받는다
  Widget _detailPage(int id) {
    return FeedbackDetailPage(
      api: widget.api,
      feedbackId: id,
      onDeleted: _reload,
    );
  }

  // 줄을 누르면 피드백 상세로 간다
  void _open(int id) {
    Navigator.of(context)
        .push(MaterialPageRoute(builder: (context) => _detailPage(id)));
  }

  // [피드백 남기기]: 쓰기 화면을 연다. 남기면 그 화면이 남긴 피드백의 상세로 바뀌고, 뒤로 가면 목록으로 온다
  // 남겼거나 남았는지 모를 때마다 목록을 바로 다시 받는다 (onCreated)
  // 남았는지 모른 채 쓰기 화면을 나오면 한 번 더 받는다 (JM-134 검토): 앱이 기다림을 끊은 뒤에도 서버는 요청을 마저 처리해
  // 늦게 남길 수 있다. 바로 받은 목록에는 없던 피드백이 돌아올 때 받은 목록에는 보이게 한다
  Future<void> _openWrite() async {
    var unsure = false;
    await Navigator.of(context).push(
      MaterialPageRoute(
        builder: (context) => FeedbackWritePage(
          api: widget.api,
          detailPage: _detailPage,
          onCreated: _reload,
          onUnsure: () => unsure = true,
        ),
      ),
    );
    if (unsure) {
      _reload();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('피드백'),
        actions: [
          BarButton(text: '피드백 남기기', onPressed: _openWrite),
          const SizedBox(width: 12),
        ],
      ),
      body: BoardList<FeedbackSummary>(
        key: _list,
        fetch: _fetch,
        idOf: (feedback) => feedback.id,
        rowBuilder: (context, feedback) =>
            FeedbackRow(feedback: feedback, onTap: () => _open(feedback.id)),
        emptyText: '아직 피드백이 없어요.',
        failText: '피드백을 불러오지 못했어요.',
        // 웹과 같은 안내 글 (목록 위)
        header: const Padding(
          padding: EdgeInsets.only(top: 8, bottom: 4),
          child: Hint(
            '불편한 점, 바라는 점, 글이나 댓글 삭제 요청을 남겨 주세요. 운영자가 보고 처리 상태와 답변을 남깁니다.',
          ),
        ),
      ),
    );
  }
}

// 피드백 하나 (JM-134). 웹의 피드백 상세(feedback/detail.jsp)와 같은 차례다
// 처리 상태 배지, 제목, 닉네임과 시각, 내용, 운영자 답변들(달린 순서대로), 비밀번호로 지우는 칸
// 위에서 당기면 다시 받는다 (운영자 답변이 새로 달렸는지 볼 때)
class FeedbackDetailPage extends StatefulWidget {
  const FeedbackDetailPage({
    super.key,
    required this.api,
    required this.feedbackId,
    this.onDeleted,
  });

  final ApiClient api;
  final int feedbackId;
  // 지웠거나 이미 지워져 있었으면 부른다. 목록이 1쪽부터 다시 받는다
  final VoidCallback? onDeleted;

  @override
  State<FeedbackDetailPage> createState() => _FeedbackDetailPageState();
}

class _FeedbackDetailPageState extends State<FeedbackDetailPage> {
  // 받아 온 피드백 (받기 전에는 null)
  FeedbackDetail? _feedback;
  // 처음 받다가 난 오류
  Object? _error;
  // 지우는 칸의 비밀번호
  final TextEditingController _password = TextEditingController();
  // 지우지 못했을 때의 문구. 없으면 null
  String? _deleteError;
  // 지우기를 보내고 답을 기다리는 중인지 (그동안 또 보내지 못하게 단추를 막는다)
  bool _deleting = false;
  // 문구를 그린 자리. 문구가 생기면 보이게 화면을 움직인다 (댓글 칸과 같다)
  final GlobalKey _messageKey = GlobalKey();

  @override
  void initState() {
    super.initState();
    _load();
  }

  @override
  void dispose() {
    _password.dispose();
    super.dispose();
  }

  // 피드백을 받아 그린다. 받았으면 true
  Future<bool> _load() async {
    try {
      final feedback = await widget.api.fetchFeedback(widget.feedbackId);
      if (!mounted) {
        return true;
      }
      setState(() {
        _feedback = feedback;
        _error = null;
      });
      return true;
    } catch (error) {
      if (!mounted) {
        return false;
      }
      if (error is ApiException && error.notFound) {
        // 없거나 지운 피드백: 보던 것이 있어도 안내 화면으로 바꾸고, 목록이 다시 받게 한다 (JM-134 검토)
        // 다른 곳(웹, 운영자, 다른 휴대폰)에서 지운 피드백을 당겨서 새로 고치면, 지운 내용과 지우는 칸을 남겨 두지 않는다
        setState(() {
          _feedback = null;
          _error = error;
        });
        widget.onDeleted?.call();
      } else if (_feedback == null) {
        // 처음 받지 못했으면 안내 화면. 보던 피드백이 있으면(당겨서 새로 고치다 실패) 그대로 둔다 (알리는 것은 _refresh)
        setState(() {
          _error = error;
        });
      }
      return false;
    }
  }

  // 위에서 당기면 다시 받는다. 받지 못하면 보던 것을 그대로 두고 알린다 (지운 피드백이라 안내 화면으로 바뀌었으면 알리지 않는다)
  Future<void> _refresh() async {
    final loaded = await _load();
    if (!mounted || loaded || _feedback == null) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
    );
  }

  // 오류를 지우고 다시 받는다 (받는 동안 도는 표시가 보인다)
  void _retry() {
    setState(() {
      _error = null;
    });
    _load();
  }

  // [삭제]: 비밀번호가 비었으면 보내지 않는다 (웹은 브라우저가 빈칸을 막는다)
  // "정말 삭제할까요?"를 물은 뒤 보낸다 (웹과 같은 물음). 지웠으면(이미 지워져 있었어도) 목록으로 돌아간다 (웹도 지우면 목록으로 간다)
  // 지우지 못했으면 칸 아래에 문구를 보인다
  Future<void> _delete() async {
    if (_deleting) {
      return;
    }
    // 자판을 내린다. 칸의 초점을 칸에서 직접 푼다: 화면(FocusScope)에서 풀면 화면이 칸을 기억해 두어, 묻는 창이 닫힐 때
    // 비밀번호 칸에 초점이 돌아가 자판이 다시 올라온다 (JM-135에서 찾음. 글 상세의 확정, 글 삭제와 같은 까닭)
    FocusManager.instance.primaryFocus?.unfocus();
    final password = _password.text;
    if (password.isEmpty) {
      setState(() {
        _deleteError = '비밀번호를 입력해 주세요.';
      });
      _showMessage();
      return;
    }
    // 1. 물어본다. 취소하면 아무것도 보내지 않는다
    final sure = await showDialog<bool>(
      context: context,
      builder: (context) => const _DeleteConfirm(),
    );
    if (sure != true || !mounted || _deleting) {
      return;
    }
    // 2. 보낸다
    setState(() {
      _deleting = true;
      _deleteError = null;
    });
    try {
      await widget.api.deleteFeedback(widget.feedbackId, password);
      // 3. 지웠다
      _leaveDeleted('피드백을 지웠어요.');
    } catch (error) {
      // 4. 이미 지워져 있었으면(앞서 보낸 것이 지웠는데 답만 받지 못한 때, 다른 곳에서 지운 때) 지운 것과 같다 (JM-134 검토)
      //    지운 내용과 지우는 칸을 남겨 두지 않고 목록으로 돌아가 알린다
      if (error is ApiException && error.code == 'FEEDBACK_NOT_FOUND') {
        _leaveDeleted(feedbackDeleteFailureText(error));
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() {
        _deleting = false;
        _deleteError = feedbackDeleteFailureText(error);
      });
      _showMessage();
    }
  }

  // 지웠거나 이미 지워져 있던 피드백: 목록이 다시 받게 하고, 목록으로 돌아가 알린다
  // 답을 기다리는 사이에 이 화면을 나갔으면(맨 위의 화면이 아니면) 닫지 않는다. 닫으면 아래의 목록 화면이 닫힌다
  void _leaveDeleted(String message) {
    widget.onDeleted?.call();
    if (!mounted || !(ModalRoute.of(context)?.isCurrent ?? false)) {
      return;
    }
    Navigator.of(context).pop();
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  // 문구가 보이게 화면을 움직인다 (댓글 칸의 _showFailure와 같다: 이미 보이면 그대로 둔다)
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

  @override
  Widget build(BuildContext context) {
    // 위 막대에는 뒤로 가기 화살표만 둔다 (웹의 "← 피드백 목록")
    return Scaffold(appBar: AppBar(), body: _buildBody());
  }

  // 받는 중, 받지 못함, 피드백 가운데 하나
  Widget _buildBody() {
    final feedback = _feedback;
    final error = _error;
    if (feedback == null) {
      if (error is ApiException && error.notFound) {
        return const MessageView(text: '없는 피드백이거나 지운 피드백이에요.');
      } else if (error != null) {
        return MessageView(text: '피드백을 불러오지 못했어요.', onRetry: _retry);
      } else {
        return const Center(child: CircularProgressIndicator());
      }
    }
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView(
        // 내용이 짧아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 1. 처리 상태 배지
          Align(
            alignment: Alignment.centerLeft,
            child: ProgressBadge(
              progress: feedback.progress,
              label: feedback.progressLabel,
            ),
          ),
          // 2. 제목 (웹의 .feedback-title: 위 8, 20.8, 굵게)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              feedback.title,
              style: const TextStyle(
                fontSize: 20.8,
                fontWeight: FontWeight.w700,
                color: AppColors.text,
              ),
            ),
          ),
          // 3. 닉네임과 시각 (웹의 .meta: 위 8)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: BoardMeta(
              name: feedback.nickname,
              createdAt: feedback.createdAt,
            ),
          ),
          // 4. 내용 (웹의 .feedback-content: 위 16, 쓴 줄바꿈 그대로)
          Padding(
            padding: const EdgeInsets.only(top: 16),
            child: Text(
              feedback.content,
              style: const TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ),
          // 5. 운영자 답변들 (웹의 .admin-reply: 첫 상자는 위 24, 다음 상자부터는 위 10)
          //    답변 번호를 열쇠로 둔다: 당겨서 새로 고쳐 답변이 늘거나 빠져도 상자를 번호로 맞춘다
          for (var i = 0; i < feedback.replies.length; i++)
            Padding(
              key: ValueKey(feedback.replies[i].id),
              padding: EdgeInsets.only(top: i == 0 ? 24 : 10),
              child: _ReplyBox(reply: feedback.replies[i]),
            ),
          // 6. 지우는 칸
          _deleteForm(),
        ],
      ),
    );
  }

  // 지우는 칸 (웹의 .delete-form: 위 24, 옅은 선 위에 16 띄우고, 비밀번호와 그 아래 문구, 가득 찬 빨간 [삭제])
  // 비밀번호 칸에서 키보드의 완료를 누르면 [삭제]를 누른 것과 같다 (웹은 Enter로 보낸다)
  Widget _deleteForm() {
    final error = _deleteError;
    return Container(
      margin: const EdgeInsets.only(top: 24),
      padding: const EdgeInsets.only(top: 16),
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          const FormLabel('비밀번호', first: true),
          CommentInputField(
            controller: _password,
            maxLength: 20,
            label: '비밀번호',
            password: true,
            onSubmitted: _delete,
          ),
          FieldErrors(error == null ? null : [error], key: _messageKey),
          Padding(
            padding: const EdgeInsets.only(top: 24),
            child: _DangerButton(
              text: _deleting ? '삭제하는 중…' : '삭제',
              onPressed: _deleting ? null : _delete,
            ),
          ),
        ],
      ),
    );
  }
}

// 지우지 못했을 때의 문구. 비밀번호가 틀리면 서버의 문구를 그대로 (웹이 지우는 칸 아래에 보여 주는 "비밀번호가 맞지 않습니다.")
// 그사이 지워졌으면 목록으로 돌아가 알리는 문구. 답을 받지 못했으면 다시 눌러도 된다 (이미 지웠으면 "이미 지운 피드백이에요.")
String feedbackDeleteFailureText(Object error) {
  if (error is ApiException && error.code == 'INVALID_PASSWORD') {
    return error.message ?? '비밀번호가 맞지 않습니다.';
  } else if (error is ApiException && error.code == 'FEEDBACK_NOT_FOUND') {
    return '이미 지운 피드백이에요.';
  } else {
    return '지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 운영자 답변 상자 (웹의 .admin-reply: 연한 회색 바탕, 모서리 8, 안쪽 16)
// "운영자 답변"(굵게)과 단 시각, 그 아래 8 띄우고 내용
class _ReplyBox extends StatelessWidget {
  const _ReplyBox({required this.reply});

  final FeedbackReply reply;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppColors.replyBack,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          BoardMeta(name: '운영자 답변', createdAt: reply.createdAt),
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              reply.content,
              style: const TextStyle(fontSize: 16, color: AppColors.text),
            ),
          ),
        ],
      ),
    );
  }
}

// "정말 삭제할까요?" (웹의 confirm 창과 같은 물음). [취소]는 false, [삭제]는 true를 돌려준다
// 바탕은 앱의 다른 화면과 거르기 창처럼 흰색 (기본은 초록이 섞인 회색)
class _DeleteConfirm extends StatelessWidget {
  const _DeleteConfirm();

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      backgroundColor: Colors.white,
      content: const Text(
        '정말 삭제할까요?',
        style: TextStyle(fontSize: 16, color: AppColors.text),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(false),
          child: const Text('취소'),
        ),
        TextButton(
          onPressed: () => Navigator.of(context).pop(true),
          style: TextButton.styleFrom(foregroundColor: AppColors.danger),
          child: const Text('삭제'),
        ),
      ],
    );
  }
}

// 가득 찬 빨간 단추 (웹의 form button.danger: 초록 단추와 같은 모양에 빨간 바탕)
class _DangerButton extends StatelessWidget {
  const _DangerButton({required this.text, required this.onPressed});

  final String text;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    return FilledButton(
      onPressed: onPressed,
      style: FilledButton.styleFrom(
        backgroundColor: AppColors.danger,
        foregroundColor: Colors.white,
        padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 18),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: const TextStyle(fontSize: 16),
      ),
      child: Text(text),
    );
  }
}
