import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'common_widgets.dart';
import 'models.dart';
import 'styles.dart';

// 댓글 쓰기 칸들 (JM-129). 웹 글 상세의 댓글 폼과 같은 칸, 같은 문구, 같은 모양이다 (값은 app.css)
// - 아래의 댓글 칸(.comment-form): 닉네임, 비밀번호와 그 아래 안내, 댓글(세 줄), 가득 찬 [댓글 남기기]
// - 답글 칸(.reply-form): 닉네임과 비밀번호를 한 줄에, 그 아래 답글(두 줄)과 안내, 작은 [답글 남기기]
// - 삭제 칸(.comment-delete): 비밀번호(폭 160)와 작은 빨간 [삭제]를 한 줄에
// 칸에 쓴 것과 보내는 중인지는 아래의 WriteDraft, DeleteDraft가 들고 있고, 댓글 칸(CommentSection)이 지킨다
// 칸 검사(빈칸, 길이, 회원이 쓰는 닉네임)는 서버가 웹과 같은 규칙으로 하고, 앱은 서버가 준 문구를 그 칸 아래에 보여 준다
// 보내는 동안 단추는 웹처럼 "남기는 중…"이 되고 눌리지 않는다. 실패 문구는 화면 읽기 프로그램이 바로 읽는다 (liveRegion)
// 로그인한 회원(JM-142, 웹의 JM-137과 같다)은 닉네임과 비밀번호 칸 없이 내용만 쓰고, 회원의 닉네임으로 단다 (member)
// 숨긴 칸에 쓴 것은 지우지 않는다. 로그인이 끝나 칸이 다시 보이면 쓰던 그대로 있다

// 회원으로 쓰다가 로그인이 끝났을 때의 문구 (JM-142). 이번 것은 남지 않았고, 쓰기 칸에는 닉네임과 비밀번호 칸이 다시 보인다
// 마이페이지로 가면 이 화면을 나와 쓴 것이 없어지므로, 비회원으로 남기는 길을 먼저 알린다 (사진 올리기와 같다)
// 댓글, 답글, 피드백이 함께 쓴다
const String guestAgainText =
    '로그인이 끝났어요. 닉네임과 비밀번호를 넣어 남기거나, 마이페이지에서 다시 로그인한 뒤 남겨 주세요.';

// 쓰기 칸 하나의 입력과 상태 (아래의 댓글 칸, 댓글마다의 답글 칸)
class WriteDraft {
  final TextEditingController nickname = TextEditingController();
  final TextEditingController password = TextEditingController();
  final TextEditingController content = TextEditingController();
  // 서버가 준 칸마다의 문구 (칸 이름 nickname, password, content → 문구들)
  Map<String, List<String>> fieldErrors = {};
  // 칸과 상관없는 실패 문구 (예: 보내지 못함). 없으면 null
  String? failure;
  // 보내고 답을 기다리는 중인지 (그동안 또 보내지 못하게 단추를 막는다)
  bool sending = false;
  // 칸 아래의 첫 문구를 그린 자리. 실패하면 댓글 칸이 이 문구가 보이게 화면을 움직인다
  final GlobalKey messageKey = GlobalKey();

  // 지금 칸에 쓴 그대로 (앞뒤 빈칸은 서버가 뗀다)
  // 로그인한 회원으로 달면(member) 닉네임과 비밀번호는 넣지 않는다 (JM-142)
  CommentInput input({required bool member}) {
    if (member) {
      return CommentInput(content: content.text);
    }
    return CommentInput(
      nickname: nickname.text,
      password: password.text,
      content: content.text,
    );
  }

  // 보내기 전에 지난 문구를 지운다
  void clearMessages() {
    fieldErrors = {};
    failure = null;
  }

  // 달았으면 칸을 비운다 (웹은 상세 화면을 다시 열어 빈 칸이 된다)
  void clear() {
    nickname.clear();
    password.clear();
    content.clear();
    clearMessages();
  }

  // 실패를 칸 아래에 보일 문구로 바꾼다. 칸 검사에 걸렸으면 칸마다, 아니면 하나의 문구 (otherText: 그 밖의 실패)
  // 서버가 이 칸들에 없는 이름으로만 문구를 주면(지금은 없다) 보일 자리가 없으니 하나의 문구로 알린다
  // member: 회원으로 보냈는지 (JM-142). 그러면 닉네임과 비밀번호 칸이 없어서, 그 칸의 문구만 오면(로그인을 모르는 서버) 하나의 문구로 알린다
  void showError(
    Object error,
    String Function(Object error) otherText, {
    bool member = false,
  }) {
    if (error is ApiException &&
        _firstField(error.fieldErrors, member) != null) {
      fieldErrors = error.fieldErrors;
      failure = null;
    } else {
      fieldErrors = {};
      failure = otherText(error);
    }
  }

  // 문구가 있는 첫 칸의 이름 (위에서부터. 칸 문구가 없으면 null). member면 닉네임과 비밀번호 칸은 없다
  String? firstField(bool member) => _firstField(fieldErrors, member);

  void dispose() {
    nickname.dispose();
    password.dispose();
    content.dispose();
  }

  // 문구를 보일 칸의 이름, 위에서부터 (서버의 CommentCreateForm과 같다)
  static const List<String> _shownFields = ['nickname', 'password', 'content'];

  static String? _firstField(Map<String, List<String>> errors, bool member) {
    for (final field in _shownFields) {
      if (member && field != 'content') {
        continue;
      }
      if (errors[field]?.isNotEmpty ?? false) {
        return field;
      }
    }
    return null;
  }
}

// 삭제 칸 하나의 입력과 상태 (댓글과 답글마다)
class DeleteDraft {
  final TextEditingController password = TextEditingController();
  // 비밀번호가 틀렸거나 지우지 못했을 때의 문구. 없으면 null
  String? error;
  // 보내고 답을 기다리는 중인지
  bool sending = false;
  // 문구를 그린 자리 (WriteDraft.messageKey와 같다)
  final GlobalKey messageKey = GlobalKey();

  void dispose() {
    password.dispose();
  }
}

// 댓글을 달지 못했을 때의 문구 (칸 검사가 아닌 실패)
// 서버의 답을 받지 못했으면(시간 초과, 끊긴 연결) 남았는지 모른다. 글 상세가 목록을 다시 받아 두니, 보고 다시 남기라고 한다
// (그대로 다시 누르면 같은 댓글이 둘 달릴 수 있다. 웹은 답을 기다리는 시간의 끝이 없어 이 일이 드물다)
// 회원으로 달다가 로그인이 끝났으면(401 LOGIN_EXPIRED, JM-142) 비회원으로 남기는 길을 알린다
String writeFailureText(Object error) {
  if (error is ApiException && error.code == 'POST_NOT_FOUND') {
    return '없는 글이거나 지운 글이에요.';
  } else if (error is ApiException && error.code == 'LOGIN_EXPIRED') {
    return guestAgainText;
  } else if (error is! ApiException) {
    return '답을 받지 못해 댓글이 남았는지 알 수 없어요. 위 목록에 없으면 다시 남겨 주세요.';
  } else {
    return '댓글을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 답글을 달지 못했을 때의 문구. 그사이 그 댓글이 지워졌으면 달 수 없다
// 목록은 그대로 둔다 (지운 댓글은 당겨서 새로 고치면 빠지거나 안내 글이 된다). 답을 받지 못했을 때는 댓글과 같다
String replyFailureText(Object error) {
  if (error is ApiException && error.code == 'COMMENT_NOT_FOUND') {
    return '지운 댓글이라 답글을 달 수 없어요.';
  } else if (error is ApiException && error.code == 'POST_NOT_FOUND') {
    return '없는 글이거나 지운 글이에요.';
  } else if (error is ApiException && error.code == 'LOGIN_EXPIRED') {
    return guestAgainText;
  } else if (error is! ApiException) {
    return '답을 받지 못해 답글이 남았는지 알 수 없어요. 위 목록에 없으면 다시 남겨 주세요.';
  } else {
    return '답글을 남기지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 내 댓글을 로그인으로 지우려는데 그럴 수 없게 됐다는 답인지 (JM-142, 글의 lostOwnership과 같다)
// 로그인이 끝남(401 LOGIN_EXPIRED), 내 댓글이 아님(403 NOT_COMMENT_OWNER). 댓글 칸은 삭제 칸을 접고 화면 아래에 알린다
bool lostCommentOwnership(Object error) {
  return error is ApiException &&
      (error.code == 'LOGIN_EXPIRED' || error.code == 'NOT_COMMENT_OWNER');
}

// 지우지 못했을 때의 문구. 비밀번호가 틀리면 서버의 문구를 그대로 (웹이 그 댓글 아래에 보여 주는 "비밀번호가 맞지 않습니다.")
// 그사이 지워졌으면 알리기만 하고 목록은 그대로 둔다. 답을 받지 못했으면 다시 눌러도 된다 (이미 지웠으면 "이미 지운 댓글이에요.")
String deleteFailureText(Object error) {
  if (error is ApiException && error.code == 'INVALID_PASSWORD') {
    return error.message ?? '비밀번호가 맞지 않습니다.';
  } else if (error is ApiException && error.code == 'COMMENT_NOT_FOUND') {
    return '이미 지운 댓글이에요.';
  } else {
    return '지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 아래의 댓글 칸 (웹의 .comment-form): 이름표를 단 세 칸과 가득 찬 [댓글 남기기]
// 로그인한 회원(member)은 "댓글" 칸 하나와 단추다 (JM-142, 웹과 같다. 누구로 다는지는 따로 적지 않는다)
// onSubmit이 null이면(보내는 중) 단추를 누를 수 없다
class CommentWriteForm extends StatelessWidget {
  const CommentWriteForm({
    super.key,
    required this.draft,
    this.onSubmit,
    this.member = false,
  });

  final WriteDraft draft;
  final VoidCallback? onSubmit;
  final bool member;

  @override
  Widget build(BuildContext context) {
    // 첫 문구에만 키를 단다 (칸 문구가 있으면 위의 첫 칸, 없으면 단추 아래의 문구)
    final first = draft.firstField(member);
    Key? keyOf(String? field) => field == first ? draft.messageKey : null;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        // 세 칸에 이름표(key)를 단다 (PR 전 검토): 로그인이 끝나거나 생겨 위의 두 칸이 나타나고 사라질 때,
        // Flutter가 칸을 위에서부터 짝지어 쓰던 댓글 칸의 자리(초점과 자판)를 닉네임 칸에 넘기지 않게
        if (!member) ...[
          const FormLabel('닉네임', first: true),
          CommentInputField(
            key: const ValueKey('nickname'),
            controller: draft.nickname,
            maxLength: 20,
            label: '닉네임',
          ),
          FieldErrors(draft.fieldErrors['nickname'], key: keyOf('nickname')),
          const FormLabel('비밀번호'),
          CommentInputField(
            key: const ValueKey('password'),
            controller: draft.password,
            maxLength: 20,
            label: '비밀번호',
            password: true,
          ),
          const Hint('댓글을 지울 때 필요해요. 잊으면 직접 지울 수 없어요.'),
          FieldErrors(draft.fieldErrors['password'], key: keyOf('password')),
        ],
        FormLabel('댓글', first: member),
        CommentInputField(
          key: const ValueKey('content'),
          controller: draft.content,
          maxLength: 500,
          label: '댓글',
          lines: 3,
        ),
        FieldErrors(draft.fieldErrors['content'], key: keyOf('content')),
        // 웹의 form button: 가득 채우고 위로 24
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: GreenButton(
            text: draft.sending ? '남기는 중…' : '댓글 남기기',
            onPressed: onSubmit,
          ),
        ),
        FieldErrors(
          draft.failure == null ? null : [draft.failure!],
          key: keyOf(null),
        ),
      ],
    );
  }
}

// 답글 칸 (웹의 .reply-form): 닉네임과 비밀번호를 한 줄에 (사이 8), 그 아래 답글, 안내, 문구, 작은 [답글 남기기]
// 로그인한 회원(member)은 답글 칸과 문구, 단추만 있다 (JM-142, 웹과 같다. 안내도 없다)
class ReplyWriteForm extends StatelessWidget {
  const ReplyWriteForm({
    super.key,
    required this.draft,
    this.onSubmit,
    this.member = false,
  });

  final WriteDraft draft;
  final VoidCallback? onSubmit;
  final bool member;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (!member) ...[
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: CommentInputField(
                    controller: draft.nickname,
                    maxLength: 20,
                    label: '닉네임',
                    placeholder: true,
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: CommentInputField(
                    controller: draft.password,
                    maxLength: 20,
                    label: '비밀번호',
                    placeholder: true,
                    password: true,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
          ],
          // 이름표(key): 위의 줄이 나타나고 사라져도 쓰던 답글 칸의 초점이 그대로 남게 (댓글 쓰기 칸과 같다)
          CommentInputField(
            key: const ValueKey('content'),
            controller: draft.content,
            maxLength: 500,
            label: '답글',
            placeholder: true,
            lines: 2,
          ),
          if (!member) const Hint('답글을 지울 때 비밀번호가 필요해요. 잊으면 직접 지울 수 없어요.'),
          // 웹은 답글 칸의 문구를 칸마다 나누지 않고 모아서 보여 준다 (replyErrors). 회원이면 숨긴 칸의 문구는 없다
          FieldErrors(key: draft.messageKey, [
            if (!member) ...?draft.fieldErrors['nickname'],
            if (!member) ...?draft.fieldErrors['password'],
            ...?draft.fieldErrors['content'],
            if (draft.failure != null) draft.failure!,
          ]),
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Align(
              alignment: Alignment.centerLeft,
              child: SmallButton(
                text: draft.sending ? '남기는 중…' : '답글 남기기',
                color: AppColors.green,
                onPressed: onSubmit,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

// 삭제 칸 (웹의 .comment-delete form): 비밀번호(폭 160)와 작은 빨간 [삭제], 그 아래 문구
// 둘이 한 줄에 들어가지 않으면(글자를 아주 크게 키운 좁은 화면) 웹의 flex-wrap처럼 [삭제]가 다음 줄로 간다
// 비밀번호 칸에서 키보드의 완료를 누르면 [삭제]를 누른 것과 같다 (웹은 Enter로 보낸다)
// 글 삭제 칸(JM-135, 웹의 .post-delete-form)도 같은 모양이다. 글 삭제는 보내는 동안 단추가 웹처럼 "삭제하는 중…"이 된다 (buttonText)
class CommentDeleteForm extends StatelessWidget {
  const CommentDeleteForm({
    super.key,
    required this.draft,
    this.onSubmit,
    this.buttonText = '삭제',
    this.withPassword = true,
  });

  final DeleteDraft draft;
  final VoidCallback? onSubmit;
  final String buttonText;
  // 비밀번호 칸을 그리는지. 로그인한 회원 자신의 글을 지울 때는 [삭제]만 둔다 (JM-136, 웹과 같다)
  final bool withPassword;

  @override
  Widget build(BuildContext context) {
    final error = draft.error;
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Wrap(
            spacing: 8,
            runSpacing: 8,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              if (withPassword)
                SizedBox(
                  width: 160,
                  child: CommentInputField(
                    controller: draft.password,
                    maxLength: 20,
                    label: '비밀번호',
                    placeholder: true,
                    password: true,
                    // 보내는 중(onSubmit이 null)에도 키보드는 그대로 완료를 보인다. 두 번 보내기는 댓글 칸이 막는다
                    onSubmitted: () => onSubmit?.call(),
                  ),
                ),
              SmallButton(
                text: buttonText,
                color: AppColors.danger,
                onPressed: onSubmit,
              ),
            ],
          ),
          FieldErrors(error == null ? null : [error], key: draft.messageKey),
        ],
      ),
    );
  }
}

// 댓글 아래의 "답글", "삭제" (웹의 .comment-actions summary: 작고 흐린 글자와 펼침 표시)
// 둘 다 접혀 있으면 한 줄에 (사이 12), 하나라도 펼치면 웹처럼 각자 한 줄을 쓰고 펼친 칸이 그 아래에 온다
// 웹의 위 띄움 4는 두지 않는다. 누르는 자리(48)의 위쪽 빈자리가 그만큼 띄운다
// onReply가 null이면(답글에는 답글을 달 수 없다) "답글"이 없다
// onDelete가 null이면(남의 회원 댓글, JM-142) "삭제"가 없다. 둘 다 없으면(남의 회원 답글) 아무것도 그리지 않는다
class CommentActions extends StatelessWidget {
  const CommentActions({
    super.key,
    required this.replyOpen,
    required this.deleteOpen,
    required this.onReply,
    required this.onDelete,
    this.replyForm,
    this.deleteForm,
  });

  final bool replyOpen;
  final bool deleteOpen;
  final VoidCallback? onReply;
  final VoidCallback? onDelete;
  // 펼쳤을 때 아래에 둘 칸 (접혀 있으면 null)
  final Widget? replyForm;
  final Widget? deleteForm;

  @override
  Widget build(BuildContext context) {
    final reply = onReply;
    final replyToggle = reply == null
        ? null
        : ActionToggle(text: '답글', open: replyOpen, onTap: reply);
    final delete = onDelete;
    final deleteToggle = delete == null
        ? null
        : ActionToggle(text: '삭제', open: deleteOpen, onTap: delete);
    if (replyToggle == null && deleteToggle == null) {
      return const SizedBox.shrink();
    }
    if (!replyOpen && !deleteOpen) {
      // ?를 앞에 붙인 값은 null이면 목록에 넣지 않는다 (답글에는 "답글"이 없고, 남의 회원 댓글에는 "삭제"가 없다)
      return Wrap(spacing: 12, children: [?replyToggle, ?deleteToggle]);
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (replyToggle != null)
          Align(alignment: Alignment.centerLeft, child: replyToggle),
        ?replyForm,
        if (deleteToggle != null)
          Align(alignment: Alignment.centerLeft, child: deleteToggle),
        ?deleteForm,
      ],
    );
  }
}

// "답글"이나 "삭제" 하나: 펼침 표시(접힘 ▸, 펼침 ▾)와 글자 (13.6, #999)
// 보이는 글자는 웹처럼 작고, 누르는 자리는 가로세로 48 이상이다 (좋아요 단추와 같은 기준, 글자는 그 가운데 높이)
// 글의 "메모 수정", "글 삭제"와 "후보에서 고르거나 직접 적어서 확정하기"도 같은 모양이다 (JM-135, 웹의 summary)
// 긴 글자("후보에서 고르거나...")가 줄에 다 들어가지 않으면 넘치지 않고 줄을 바꾼다 (Flexible)
class ActionToggle extends StatelessWidget {
  const ActionToggle({
    super.key,
    required this.text,
    required this.open,
    required this.onTap,
  });

  final String text;
  final bool open;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      expanded: open,
      child: InkWell(
        onTap: onTap,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minWidth: 48, minHeight: 48),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                open ? Icons.arrow_drop_down : Icons.arrow_right,
                size: 18,
                color: AppColors.faded,
              ),
              Flexible(
                child: Text(
                  text,
                  style: const TextStyle(
                    fontSize: 13.6,
                    color: AppColors.faded,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

// 입력 칸 하나 (웹의 input, textarea: 테두리, 안쪽 8, 글자 16)
// label: 이 칸의 이름 (화면 읽기 프로그램이 읽는다). placeholder면 칸 안에 흐린 글자로도 쓴다 (웹의 placeholder)
// maxLength: 웹의 maxlength처럼 더 쓰지 못하게 막고, 남은 글자 수는 보이지 않는다 (웹도 보이지 않는다)
//   세는 법은 조금 다르다: 플러터는 보이는 글자 하나(이모지 하나도 1)로, 웹과 서버는 UTF-16(이모지 하나가 2)으로 센다
//   그래서 이모지를 많이 쓰면 칸에는 들어가도 서버가 "20자까지" 같은 칸 문구로 막는다. 한글은 둘 다 한 글자가 1이다
// password: 쓴 글자를 가린다. lines: 여러 줄 칸의 줄 수 (웹의 rows. 칸 크기는 그대로이고 넘치면 칸 안에서 내린다)
// onSubmitted: 한 줄 칸에서 키보드의 완료를 누르면 부른다 (삭제 칸). 없으면 키보드의 다음으로 다음 칸에 간다
// number: 숫자만 쓰는 칸 (확정 칸의 양, JM-135). 숫자 자판을 띄우고 숫자 밖의 글자는 들어가지 않는다 (웹의 type="number")
// decimal: 소수를 쓰는 칸 (몸의 키와 몸무게, JM-144). 소수점이 있는 숫자 자판을 띄우고 숫자와 점 밖의 글자는 들어가지 않는다 (웹의 inputmode="decimal")
//   소수점을 쉼표로 보이는 자판(언어 설정에 따라)에서 쓴 쉼표는 점으로 바꾼다. 맞는 값인지는 서버가 웹과 같은 규칙으로 본다
// hint: 칸 안의 흐린 글자를 이름과 다르게 쓸 때 (확정 칸의 "음식 이름 (예: 마라샹궈)", JM-135. 이름은 "음식 1의 이름")
// 한 줄 칸은 웹(약 40)보다 조금 높은 48로 둔다. 손가락으로 누르는 자리의 기준이다 (글자는 가운데 높이)
class CommentInputField extends StatelessWidget {
  const CommentInputField({
    super.key,
    required this.controller,
    required this.maxLength,
    required this.label,
    this.placeholder = false,
    this.password = false,
    this.lines = 1,
    this.onSubmitted,
    this.number = false,
    this.decimal = false,
    this.wholeNumber = false,
    this.hint,
    this.autofill,
    this.latinOnly = false,
    this.email = false,
    this.flagged = false,
    this.rowValue = false,
  });

  final TextEditingController controller;
  final int maxLength;
  final String label;
  final bool placeholder;
  final bool password;
  final int lines;
  final VoidCallback? onSubmitted;
  final bool number;
  final bool decimal;
  // 체성분의 정수 칸 (JM-147 PR 전 검토): 숫자 자판에 숫자와 점만 받는다. 점은 남겨 서버가 웹과 같은 문구("… 정수로 적어 주세요.")로 막게 한다
  // (number처럼 점을 빼면 "6.5"가 말없이 65가 됐다). 천 단위 쉼표(1,545)와 다른 글자는 서버처럼 빼고 넣는다
  final bool wholeNumber;
  final String? hint;
  // 휴대폰의 비밀번호 저장과 자동 채우기에 알릴 칸의 뜻 (JM-136, 마이페이지의 로그인 칸만: 아이디, 비밀번호)
  // 넣지 않으면 쓰지 않는다 (댓글과 글의 비밀번호는 사이트 계정이 아니라 그때마다 정하는 값)
  final Iterable<String>? autofill;
  // 영문 소문자와 숫자만 받는 칸 (JM-136, 로그인 아이디). 아이폰은 영문 자판으로 열고, 추천 단어를 띄우지 않는다
  // 안드로이드도 같은 칸 종류(보이는 비밀번호)로 알려 추천 단어를 끈다. 자동 채우기는 autofill의 뜻을 따른다
  final bool latinOnly;
  // 이메일 칸 (JM-155, 가입과 찾기): 이메일 자판(@와 .이 있다)으로 열고, 추천 단어와 자동 고침을 쓰지 않는다
  final bool email;
  // 맞춰 보기에 걸린 체성분 칸 (JM-147, 웹의 .comp-field.comp-flag input: 노란 테두리와 노란 바탕)
  final bool flagged;
  // 결과지 확인 화면의 숫자 칸 (JM-149, 웹의 .comp-row input: 글자를 오른쪽에 붙이고 굵게 600)
  final bool rowValue;

  @override
  Widget build(BuildContext context) {
    final border = OutlineInputBorder(
      borderRadius: const BorderRadius.all(Radius.circular(2)),
      borderSide: BorderSide(
        color: flagged ? AppColors.flagLine : AppColors.inputBorder,
      ),
    );
    return Semantics(
      label: label,
      child: TextField(
        controller: controller,
        maxLength: maxLength,
        // 남은 글자 수 줄을 그리지 않는다
        buildCounter: (
          context, {
          required currentLength,
          required isFocused,
          required maxLength,
        }) => null,
        obscureText: password,
        // 비밀번호 칸이어도 휴대폰의 비밀번호 저장과 자동 채우기를 쓰지 않는다 (사이트 계정이 아니라 댓글마다 정하는 값)
        // 로그인 칸만 쓴다 (autofill)
        autofillHints: autofill,
        enableSuggestions: !password && !latinOnly && !email,
        // 자동 고침은 내용 칸에만 (닉네임과 비밀번호는 쓴 그대로)
        autocorrect: lines > 1,
        minLines: lines,
        maxLines: lines,
        keyboardType: lines > 1
            ? TextInputType.multiline
            : number || wholeNumber
            ? TextInputType.number
            : decimal
            ? const TextInputType.numberWithOptions(decimal: true)
            : latinOnly
            ? TextInputType.visiblePassword
            : email
            ? TextInputType.emailAddress
            : TextInputType.text,
        inputFormatters: number
            ? [FilteringTextInputFormatter.digitsOnly]
            : wholeNumber
            ? _wholeNumberOnly
            : decimal
            ? _decimalOnly
            : null,
        textInputAction: lines > 1
            ? TextInputAction.newline
            : onSubmitted != null
            ? TextInputAction.done
            : TextInputAction.next,
        onSubmitted: onSubmitted == null ? null : (_) => onSubmitted!(),
        // 아이폰의 숫자 자판에는 닫는 단추가 없어서, 칸 밖을 누르면 자판을 내린다 (JM-135, 확정 칸의 양. 소수 칸도 같다)
        // 다른 글자 칸을 누를 때는 부르지 않는다 (글자 칸들은 한 무리라 그 칸으로 초점만 옮긴다)
        onTapOutside: number || decimal || wholeNumber
            ? (_) => FocusManager.instance.primaryFocus?.unfocus()
            : null,
        style: TextStyle(
          fontSize: 16,
          color: AppColors.text,
          fontWeight: rowValue ? FontWeight.w600 : null,
        ),
        textAlign: rowValue ? TextAlign.end : TextAlign.start,
        textAlignVertical: TextAlignVertical.center,
        decoration: InputDecoration(
          hintText: hint ?? (placeholder ? label : null),
          hintStyle: const TextStyle(fontSize: 16, color: AppColors.sub),
          isDense: true,
          contentPadding: const EdgeInsets.all(8),
          constraints: const BoxConstraints(minHeight: 48),
          filled: flagged,
          fillColor: flagged ? AppColors.flagBack : null,
          border: border,
          enabledBorder: border,
          focusedBorder: const OutlineInputBorder(
            borderRadius: BorderRadius.all(Radius.circular(2)),
            borderSide: BorderSide(color: AppColors.green, width: 2),
          ),
        ),
      ),
    );
  }
}

// 소수 칸(decimal)에 들어갈 수 있는 글자: 숫자와 점. 쉼표는 점으로 바꾸고(같은 길이라 커서 자리는 그대로), 다른 글자는 빼고 넣는다
// 붙여 넣은 "170 cm"는 170이 된다 (JM-144 PR 전 검토: 전에는 다른 글자가 하나라도 섞이면 붙여 넣은 것을 통째로 버렸다)
// FilteringTextInputFormatter는 글자를 빼도 커서 자리를 맞춘다
final List<TextInputFormatter> _decimalOnly = [
  FilteringTextInputFormatter.deny(',', replacementString: '.'),
  FilteringTextInputFormatter.allow(RegExp(r'[0-9.]')),
];

// 체성분 정수 칸(wholeNumber)에 들어갈 수 있는 글자: 숫자와 점. 쉼표(천 단위)와 다른 글자는 빼고 넣는다
// "1,545 kcal"은 1545, "6.5"는 그대로 두어 서버가 웹과 같은 문구로 막는다 (JM-147 PR 전 검토)
final List<TextInputFormatter> _wholeNumberOnly = [
  FilteringTextInputFormatter.allow(RegExp(r'[0-9.]')),
];

// 칸 아래의 빨간 문구들 (웹의 .error: 위 4, 16, #c62828). 문구가 없으면 아무것도 그리지 않는다
// liveRegion: 문구가 생기면 화면 읽기 프로그램(VoiceOver, TalkBack)이 바로 읽는다 (웹은 화면을 다시 열어 처음부터 읽는다)
class FieldErrors extends StatelessWidget {
  const FieldErrors(this.messages, {super.key});

  final List<String>? messages;

  @override
  Widget build(BuildContext context) {
    final shown = messages;
    if (shown == null || shown.isEmpty) {
      return const SizedBox.shrink();
    }
    return Semantics(
      liveRegion: true,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final message in shown)
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: Text(
                message,
                style: const TextStyle(fontSize: 16, color: AppColors.danger),
              ),
            ),
        ],
      ),
    );
  }
}

// 칸 이름 (웹의 label: 굵게, 위 16. 첫 칸은 폼의 위 여백이 따로 있어 띄우지 않는다)
// 아래의 댓글 칸과 사진 올리기 화면(JM-130)이 함께 쓴다
class FormLabel extends StatelessWidget {
  const FormLabel(this.text, {super.key, this.first = false});

  final String text;
  final bool first;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: EdgeInsets.only(top: first ? 0 : 16, bottom: 4),
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.w600,
          color: AppColors.text,
        ),
      ),
    );
  }
}

// 가득 찬 초록 단추 (웹의 form button: 안쪽 위아래 10, 모서리 8, 글자 16). 사진 올리기의 [올리기]도 이 단추다 (JM-130)
class GreenButton extends StatelessWidget {
  const GreenButton({super.key, required this.text, required this.onPressed});

  final String text;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    return FilledButton(
      onPressed: onPressed,
      style: FilledButton.styleFrom(
        backgroundColor: AppColors.green,
        foregroundColor: Colors.white,
        padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 18),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: const TextStyle(fontSize: 16),
      ),
      child: Text(text),
    );
  }
}

// 흰 단추 (웹의 .plain-button: 흰 바탕, 옅은 테두리, 진한 글자. 크기는 초록 단추와 같다)
// 몸 탭의 [직접 입력], [체성분 모두 지우기], [몸 정보 지우기]와 체성분 화면의 [이대로 저장], [측정 지우기] (JM-144, JM-147)
class PlainButton extends StatelessWidget {
  const PlainButton({super.key, required this.text, required this.onPressed});

  final String text;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    return OutlinedButton(
      onPressed: onPressed,
      style: OutlinedButton.styleFrom(
        foregroundColor: AppColors.text,
        side: const BorderSide(color: AppColors.backBorder),
        padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 18),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: const TextStyle(fontSize: 16),
      ),
      child: Text(text),
    );
  }
}

// 작은 단추 (웹의 .reply-form button, .comment-delete button: 안쪽 6과 12, 글자 13.6, 모서리 8)
// 메모의 [저장]과 확정 칸의 [확정]은 조금 크다 (웹의 .memo-edit-form button: 안쪽 8과 16, 글자 14.4, JM-135): large
class SmallButton extends StatelessWidget {
  const SmallButton({
    super.key,
    required this.text,
    required this.color,
    required this.onPressed,
    this.large = false,
  });

  final String text;
  final Color color;
  final VoidCallback? onPressed;
  final bool large;

  @override
  Widget build(BuildContext context) {
    return FilledButton(
      onPressed: onPressed,
      style: FilledButton.styleFrom(
        backgroundColor: color,
        foregroundColor: Colors.white,
        minimumSize: Size.zero,
        tapTargetSize: MaterialTapTargetSize.padded,
        padding: large
            ? const EdgeInsets.symmetric(vertical: 8, horizontal: 16)
            : const EdgeInsets.symmetric(vertical: 6, horizontal: 12),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: TextStyle(fontSize: large ? 14.4 : 13.6),
      ),
      child: Text(text),
    );
  }
}
