import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'post_edit_forms.dart' show askBeforeSending;
import 'styles.dart';

// 글 상세 아래의 댓글 칸 (JM-128 보기, JM-129 쓰기. 웹 글 상세의 댓글 칸과 같은 모양, 값은 app.css의 .comments)
// "댓글 N개", 오래된 순의 댓글과 그 아래에 들여 쓴 답글, 더 있으면 "댓글 더 보기", 맨 아래에 댓글 쓰기 칸
// 살아 있는 댓글마다 "답글"과 "삭제", 답글마다 "삭제" (웹과 같다. 답글은 한 단계만)
// 회원이 단 댓글(JM-142, 웹의 JM-137과 같다)은 단 회원에게만 비밀번호 칸 없는 "삭제"가 있고, 남에게는 "삭제"가 없다
// 로그인했으면(member) 쓰기 칸과 답글 칸에 닉네임과 비밀번호 칸이 없다
// 댓글을 받고 보내는 일은 글 상세(PostDetailPage)가 맡고, 이 칸은 그리기와 쓰기 칸의 입력을 맡는다
// 쓰기 칸에 쓴 것은 이 칸의 상태가 들고 있어서, 글을 위로 올려 이 칸이 화면 밖으로 나가도 지워지지 않게 한다 (keepAlive)
// 댓글과 답글마다 번호로 키를 달아, 목록을 새로 받아 자리가 바뀌어도 펼친 칸과 쓴 것이 그 댓글을 따라간다
class CommentSection extends StatefulWidget {
  const CommentSection({
    super.key,
    required this.comments,
    required this.totalCount,
    required this.failed,
    required this.hasMore,
    required this.loadingMore,
    required this.moreFailed,
    required this.onRetry,
    required this.onMore,
    required this.onWrite,
    required this.onReply,
    required this.onDelete,
    this.member = false,
  });

  // 받은 댓글 (오래된 순, 받은 쪽까지). 첫 쪽을 받기 전에는 null
  final List<PostComment>? comments;
  // 이 글의 댓글 수 (답글 포함, 웹의 "댓글 N개")
  final int totalCount;
  // 첫 쪽을 받지 못했는지
  final bool failed;
  // 더 받을 댓글이 있는지 (서버가 다음 위치를 줬는지)
  final bool hasMore;
  // 다음 쪽을 받는 중인지
  final bool loadingMore;
  // 다음 쪽을 받지 못했는지
  final bool moreFailed;
  // 첫 쪽을 다시 받는다
  final VoidCallback onRetry;
  // 다음 쪽을 받아 아래에 붙인다 ("댓글 더 보기", 받지 못했을 때의 [다시 시도])
  final VoidCallback onMore;
  // 댓글을 단다 (JM-129). 달고 목록을 새로 받으면 끝나고, 달지 못하면 오류를 던진다
  final Future<void> Function(CommentInput input) onWrite;
  // 답글을 단다 (parentId: 답글이 달릴 댓글). 오류는 onWrite와 같다
  final Future<void> Function(int parentId, CommentInput input) onReply;
  // 댓글이나 답글을 지운다 (단 때의 비밀번호. 내 댓글이면 null로 로그인해 지운다, JM-142). 지우지 못하면 오류를 던진다
  final Future<void> Function(int commentId, String? password) onDelete;
  // 로그인한 회원인지 (JM-142). 그러면 쓰기 칸과 답글 칸이 회원의 칸이 된다
  final bool member;

  @override
  State<CommentSection> createState() => _CommentSectionState();
}

class _CommentSectionState extends State<CommentSection>
    with AutomaticKeepAliveClientMixin {
  // 아래의 댓글 쓰기 칸
  final WriteDraft _draft = WriteDraft();
  // 답글 칸 (댓글 번호 → 칸). 접어도 쓴 것은 남긴다 (웹의 details처럼)
  final Map<int, WriteDraft> _replyDrafts = {};
  // 펼친 답글 칸의 댓글 번호
  final Set<int> _openReplies = {};
  // 삭제 칸 (댓글이나 답글 번호 → 칸)
  final Map<int, DeleteDraft> _deleteDrafts = {};
  // 펼친 삭제 칸의 번호
  final Set<int> _openDeletes = {};

  // 화면 밖으로 나가도 이 상태(쓴 것)를 지킨다
  @override
  bool get wantKeepAlive => true;

  @override
  void dispose() {
    _draft.dispose();
    for (final draft in _replyDrafts.values) {
      draft.dispose();
    }
    for (final draft in _deleteDrafts.values) {
      draft.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    // keepAlive를 쓰려면 부모의 build를 불러야 한다
    super.build(context);
    final shown = widget.comments;
    // 위에 선을 긋고 사이를 띄운다 (웹의 .comments: 위 40, 선 아래 16)
    // 바로 위의 좋아요 단추는 누르는 자리를 아래로 5 넓혀 두어서, 그만큼 빼야 보이는 단추와의 사이가 웹처럼 40이다
    return Container(
      margin: const EdgeInsets.only(top: 35),
      padding: const EdgeInsets.only(top: 16),
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 1. 제목 (웹의 h2). 받기 전에는 수를 모르니 "댓글"만 쓴다
          Text(
            shown == null ? '댓글' : '댓글 ${widget.totalCount}개',
            style: const TextStyle(
              fontSize: 17.6,
              fontWeight: FontWeight.w700,
              color: AppColors.text,
            ),
          ),
          // 2. 받는 중, 받지 못함, 댓글들과 쓰기 칸 가운데 하나
          ..._body(shown),
        ],
      ),
    );
  }

  List<Widget> _body(List<PostComment>? shown) {
    if (shown == null && widget.failed) {
      return [_Failure(text: '댓글을 불러오지 못했어요.', onRetry: widget.onRetry)];
    } else if (shown == null) {
      return [const _Spinner()];
    } else {
      return [
        // 댓글이 없으면 웹처럼 쓰기 칸 위에 안내
        if (shown.isEmpty) const Hint('첫 댓글을 남겨 보세요.'),
        for (final comment in shown) _commentBlock(comment),
        if (shown.isNotEmpty) _footer(),
        // 3. 댓글 쓰기 칸 (웹의 .comment-form: 목록 아래 24)
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: CommentWriteForm(
            draft: _draft,
            onSubmit: _draft.sending ? null : _sendComment,
            member: widget.member,
          ),
        ),
      ];
    }
  }

  // 댓글 아래: 다음 쪽을 받는 중이면 도는 표시, 받지 못했으면 [다시 시도], 더 있으면 "댓글 더 보기"
  // 웹은 "댓글 더 보기"를 누르면 새 화면에서 다음 20개를 보여 주지만, 앱은 보던 자리 아래에 이어 붙인다
  Widget _footer() {
    if (widget.loadingMore) {
      return const _Spinner();
    } else if (widget.moreFailed) {
      return _Failure(text: '더 불러오지 못했어요.', onRetry: widget.onMore);
    } else if (widget.hasMore) {
      return Padding(
        padding: const EdgeInsets.only(top: 8),
        child: TextButton(
          onPressed: widget.onMore,
          child: const Text('댓글 더 보기'),
        ),
      );
    } else {
      return const SizedBox.shrink();
    }
  }

  // 댓글 하나와 그 답글들 (웹의 article.comment). 위아래를 12씩 띄우고 아래에 선을 긋는다
  Widget _commentBlock(PostComment comment) {
    final replies = comment.replies;
    return Container(
      key: ValueKey(comment.id),
      padding: const EdgeInsets.symmetric(vertical: 12),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          CommentBody(comment: comment),
          // 살아 있는 댓글에만 "답글"과 "삭제" (지운 댓글은 안내 글만, 웹과 같다)
          if (comment.deletedMessage == null) _actions(comment, canReply: true),
          // 답글: 들여 쓰고 왼쪽에 선 (웹의 .comment-replies: 위 12, 선 2, 선 안쪽 12)
          if (replies.isNotEmpty)
            Container(
              margin: const EdgeInsets.only(top: 12),
              padding: const EdgeInsets.only(left: 12),
              decoration: const BoxDecoration(
                border: Border(
                  left: BorderSide(color: AppColors.line, width: 2),
                ),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  for (var i = 0; i < replies.length; i++)
                    _reply(
                      replies[i],
                      first: i == 0,
                      last: i == replies.length - 1,
                    ),
                ],
              ),
            ),
        ],
      ),
    );
  }

  // 답글 하나: 위아래 8씩 띄우고 답글 사이에 선 (첫 답글은 위를, 끝 답글은 아래를 띄우지 않고 끝 답글 아래에는 선이 없다)
  // 답글에는 "삭제"만 있다 (답글은 한 단계만)
  Widget _reply(PostComment reply, {required bool first, required bool last}) {
    return Container(
      key: ValueKey(reply.id),
      padding: EdgeInsets.only(top: first ? 0 : 8, bottom: last ? 0 : 8),
      decoration: last
          ? null
          : const BoxDecoration(
              border: Border(bottom: BorderSide(color: AppColors.line)),
            ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          CommentBody(comment: reply),
          _actions(reply, canReply: false),
        ],
      ),
    );
  }

  // "답글", "삭제"와 펼친 칸
  // 지울 수 있는 댓글(JM-142): 비회원이 비밀번호로 단 댓글, 또는 로그인한 회원 자신의 댓글 (웹과 같다)
  // 내 댓글(mine)은 지금도 로그인해 있을 때만이다 (PR 전 검토): 로그인이 끝난 뒤 목록을 다시 받지 못해 받아 둔 mine이 남아도
  // 비밀번호 칸 없는 "삭제"를 보이지 않는다 (눌러 봐야 로그인이 끝났다는 알림만 되풀이된다)
  // 펼친 채 지울 수 없게 되면(로그아웃해 다시 받은 목록) 삭제 칸도 그리지 않는다
  Widget _actions(PostComment comment, {required bool canReply}) {
    final id = comment.id;
    final canDelete =
        comment.passwordComment || (comment.mine && widget.member);
    final replyOpen = canReply && _openReplies.contains(id);
    final deleteOpen = canDelete && _openDeletes.contains(id);
    return CommentActions(
      replyOpen: replyOpen,
      deleteOpen: deleteOpen,
      onReply: canReply ? () => _toggle(_openReplies, id) : null,
      onDelete: canDelete ? () => _toggle(_openDeletes, id) : null,
      replyForm: replyOpen ? _replyForm(id) : null,
      deleteForm: deleteOpen ? _deleteForm(comment) : null,
    );
  }

  // 답글 칸. 칸(Draft)은 처음 펼칠 때 만들고, 이 댓글 칸이 없어질 때 함께 버린다
  Widget _replyForm(int parentId) {
    final draft = _replyDrafts.putIfAbsent(parentId, () => WriteDraft());
    return ReplyWriteForm(
      draft: draft,
      onSubmit: draft.sending ? null : () => _sendReply(parentId, draft),
      member: widget.member,
    );
  }

  // 삭제 칸. 만들고 버리는 때는 답글 칸과 같다
  // 비회원의 댓글은 비밀번호 칸과 [삭제], 내 회원 댓글은 [삭제]만 (JM-142, 웹과 같다)
  // 보내는 동안 단추는 웹처럼 "삭제하는 중…"이다
  Widget _deleteForm(PostComment comment) {
    final draft = _deleteDrafts.putIfAbsent(comment.id, () => DeleteDraft());
    final withPassword = comment.passwordComment;
    return CommentDeleteForm(
      draft: draft,
      onSubmit: draft.sending
          ? null
          : () => _delete(comment.id, draft, withPassword: withPassword),
      buttonText: draft.sending ? '삭제하는 중…' : '삭제',
      withPassword: withPassword,
    );
  }

  // 펼치거나 접는다. 접기 전에 초점을 뗀다: 접는 칸이 없어지면 화면이 기억한 앞의 칸(쓰던 댓글)으로 초점이 옮겨 가 자판이 뜬다 (JM-159)
  void _toggle(Set<int> open, int id) {
    if (open.contains(id)) {
      forgetFocus(context);
    }
    setState(() {
      if (!open.remove(id)) {
        open.add(id);
      }
    });
  }

  // 실패 문구를 보이게 한다: 키보드를 내리고, 그 칸의 첫 문구가 화면 밖이면 보이는 데까지만 움직인다
  // (작은 화면에서는 키보드나 화면 끝이 문구를 가릴 수 있다. 화면 읽기 프로그램은 liveRegion으로 읽는다)
  // showOnScreen: 포커스를 옮길 때 플러터가 쓰는 것과 같다. 이미 보이면 움직이지 않고, 위에 있으면 위 끝, 아래에 있으면 아래 끝에 맞춘다
  void _showFailure(GlobalKey messageKey) {
    forgetFocus(context);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        return;
      }
      messageKey.currentContext?.findRenderObject()?.showOnScreen(
        duration: const Duration(milliseconds: 200),
        curve: Curves.easeOut,
      );
    });
  }

  // [댓글 남기기]: 보내는 동안 단추를 막고, 달았으면 칸을 비운다. 달지 못했으면 쓴 것을 두고 문구를 보인다
  // 같은 틀에 두 번 눌려도(단추가 막히기 전) 하나만 보낸다
  Future<void> _sendComment() async {
    final draft = _draft;
    if (draft.sending) {
      return;
    }
    setState(() {
      draft.sending = true;
      draft.clearMessages();
    });
    final member = widget.member;
    try {
      await widget.onWrite(draft.input(member: member));
      if (!mounted) {
        return;
      }
      // 웹은 단 뒤 상세 화면을 다시 열어 키보드가 내려간다
      forgetFocus(context);
      setState(() {
        draft.clear();
        draft.sending = false;
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 로그인이 끝났으면(JM-142) 글 상세가 다시 그려 닉네임과 비밀번호 칸이 보이고, 쓴 내용은 그대로 있다
      setState(() {
        draft.sending = false;
        draft.showError(error, writeFailureText, member: member);
      });
      _showFailure(draft.messageKey);
    }
  }

  // [답글 남기기]: 달았으면 칸을 비우고 접는다 (새 답글은 글 상세가 목록을 새로 받아 보인다)
  Future<void> _sendReply(int parentId, WriteDraft draft) async {
    if (draft.sending) {
      return;
    }
    setState(() {
      draft.sending = true;
      draft.clearMessages();
    });
    final member = widget.member;
    try {
      await widget.onReply(parentId, draft.input(member: member));
      if (!mounted) {
        return;
      }
      forgetFocus(context);
      setState(() {
        draft.clear();
        draft.sending = false;
        _openReplies.remove(parentId);
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        draft.sending = false;
        draft.showError(error, replyFailureText, member: member);
      });
      _showFailure(draft.messageKey);
    }
  }

  // 삭제 칸의 [삭제]: 비밀번호가 비었으면 보내지 않는다 (웹은 브라우저가 빈칸을 막는다)
  // 비밀번호 칸이 없는 내 회원 댓글(JM-142)은 한 번 누르면 바로 지워지므로, 웹처럼 "이 댓글을 지울까요?"를 한 번 더 묻는다
  // 지웠으면 칸을 비우고 접는다 (목록에서 빠지는 것은 글 상세가 새로 받아 보인다)
  Future<void> _delete(
    int commentId,
    DeleteDraft draft, {
    required bool withPassword,
  }) async {
    if (draft.sending) {
      return;
    }
    final password = draft.password.text;
    if (withPassword && password.isEmpty) {
      setState(() {
        draft.error = '비밀번호를 입력해 주세요.';
      });
      return;
    }
    if (!withPassword) {
      // 묻는 창이 닫힐 때 자판이 다시 올라오지 않게 칸의 초점을 먼저 푼다 (글 삭제와 같다)
      forgetFocus(context);
      final yes = await askBeforeSending(context, '이 댓글을 지울까요?');
      // 묻는 사이에 화면을 나갔거나 이미 보냈으면(두 번 누름) 그만둔다
      if (!yes || !mounted || draft.sending) {
        return;
      }
    }
    setState(() {
      draft.sending = true;
      draft.error = null;
    });
    try {
      await widget.onDelete(commentId, withPassword ? password : null);
      if (!mounted) {
        return;
      }
      forgetFocus(context);
      setState(() {
        draft.password.clear();
        draft.sending = false;
        _openDeletes.remove(commentId);
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 내 댓글을 지우려는데 로그인이 끝났거나 내 댓글이 아니라는 답이면(JM-142) 삭제 칸을 접고 화면 아래에 알린다
      // 글 상세가 목록을 다시 받아 그 댓글의 "삭제"가 없어진다 (로그인이 끝났으면 로그인하지 않은 앱으로 받는다)
      if (lostCommentOwnership(error)) {
        setState(() {
          draft.sending = false;
          _openDeletes.remove(commentId);
        });
        final message = (error as ApiException).message ?? loginEndedText;
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text(message)));
        return;
      }
      setState(() {
        draft.sending = false;
        draft.error = deleteFailureText(error);
      });
      _showFailure(draft.messageKey);
    }
  }
}

// 닉네임(굵게)과 단 시각, 그 아래에 내용 (웹의 .meta와 .comment-content)
// 지운 댓글은 흐린 안내 글만 (웹의 .comment-deleted). 답글이 남은 지운 댓글만 서버가 보낸다
class CommentBody extends StatelessWidget {
  const CommentBody({super.key, required this.comment});

  final PostComment comment;

  @override
  Widget build(BuildContext context) {
    final deletedMessage = comment.deletedMessage;
    if (deletedMessage != null) {
      return Text(
        deletedMessage,
        style: const TextStyle(fontSize: 16, color: AppColors.faded),
      );
    }
    final createdAt = comment.createdAt;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        // 닉네임과 시각 사이는 6 (웹의 .meta span). 닉네임이 길어 한 줄에 다 들어가지 않으면 시각이 다음 줄로 간다
        Wrap(
          spacing: 6,
          children: [
            Text(
              comment.nickname ?? '',
              style: const TextStyle(
                fontSize: 14.4,
                fontWeight: FontWeight.w700,
                color: AppColors.gray,
              ),
            ),
            if (createdAt != null)
              Text(
                formatDetailTime(createdAt),
                style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
              ),
          ],
        ),
        // 내용: 쓴 사람이 넣은 줄바꿈을 그대로 보여 주고, 긴 낱말은 칸 끝에서 끊는다 (웹의 pre-wrap, break-word)
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: Text(
            comment.content ?? '',
            style: const TextStyle(fontSize: 16, color: AppColors.text),
          ),
        ),
      ],
    );
  }
}

// 받는 동안 도는 작은 표시 (피드 아래의 표시와 같다)
class _Spinner extends StatelessWidget {
  const _Spinner();

  @override
  Widget build(BuildContext context) {
    return const Padding(
      padding: EdgeInsets.all(16),
      child: Center(
        child: SizedBox(
          width: 24,
          height: 24,
          child: CircularProgressIndicator(strokeWidth: 2),
        ),
      ),
    );
  }
}

// 받지 못했다는 안내와 [다시 시도] (피드 아래의 "더 불러오지 못했어요."와 같은 모양)
class _Failure extends StatelessWidget {
  const _Failure({required this.text, required this.onRetry});

  final String text;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Column(
        children: [
          Text(
            text,
            style: const TextStyle(fontSize: 13.6, color: AppColors.gray),
          ),
          TextButton(onPressed: onRetry, child: const Text('다시 시도')),
        ],
      ),
    );
  }
}
