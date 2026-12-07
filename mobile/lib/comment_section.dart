import 'package:material_ui/material_ui.dart';

import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'styles.dart';

// 글 상세 아래의 댓글 칸 (JM-128, 웹 글 상세의 댓글 칸과 같은 모양, 값은 app.css의 .comments)
// "댓글 N개", 오래된 순의 댓글과 그 아래에 들여 쓴 답글, 더 있으면 "댓글 더 보기"
// 이번 조각은 보기만 한다. 댓글 달기, 답글, 지우기는 다음 조각이다
// 그래서 댓글이 없으면 웹의 "첫 댓글을 남겨 보세요." 대신 "아직 댓글이 없어요."라고 쓴다
// 댓글을 받는 일은 글 상세(PostDetailPage)가 맡고, 이 칸은 받은 것을 그리기만 한다
class CommentSection extends StatelessWidget {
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

  @override
  Widget build(BuildContext context) {
    final shown = comments;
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
            shown == null ? '댓글' : '댓글 $totalCount개',
            style: const TextStyle(
              fontSize: 17.6,
              fontWeight: FontWeight.w700,
              color: AppColors.text,
            ),
          ),
          // 2. 받는 중, 받지 못함, 댓글이 없음, 댓글들 가운데 하나
          ..._body(shown),
        ],
      ),
    );
  }

  List<Widget> _body(List<PostComment>? shown) {
    if (shown == null && failed) {
      return [_Failure(text: '댓글을 불러오지 못했어요.', onRetry: onRetry)];
    } else if (shown == null) {
      return [const _Spinner()];
    } else if (shown.isEmpty) {
      return [const Hint('아직 댓글이 없어요.')];
    } else {
      return [
        for (final comment in shown) _CommentBlock(comment: comment),
        _footer(),
      ];
    }
  }

  // 댓글 아래: 다음 쪽을 받는 중이면 도는 표시, 받지 못했으면 [다시 시도], 더 있으면 "댓글 더 보기"
  // 웹은 "댓글 더 보기"를 누르면 새 화면에서 다음 20개를 보여 주지만, 앱은 보던 자리 아래에 이어 붙인다
  Widget _footer() {
    if (loadingMore) {
      return const _Spinner();
    } else if (moreFailed) {
      return _Failure(text: '더 불러오지 못했어요.', onRetry: onMore);
    } else if (hasMore) {
      return Padding(
        padding: const EdgeInsets.only(top: 8),
        child: TextButton(onPressed: onMore, child: const Text('댓글 더 보기')),
      );
    } else {
      return const SizedBox.shrink();
    }
  }
}

// 댓글 하나와 그 답글들 (웹의 article.comment). 위아래를 12씩 띄우고 아래에 선을 긋는다
class _CommentBlock extends StatelessWidget {
  const _CommentBlock({required this.comment});

  final PostComment comment;

  @override
  Widget build(BuildContext context) {
    final replies = comment.replies;
    return Container(
      padding: const EdgeInsets.symmetric(vertical: 12),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          CommentBody(comment: comment),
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
  Widget _reply(PostComment reply, {required bool first, required bool last}) {
    return Container(
      padding: EdgeInsets.only(top: first ? 0 : 8, bottom: last ? 0 : 8),
      decoration: last
          ? null
          : const BoxDecoration(
              border: Border(bottom: BorderSide(color: AppColors.line)),
            ),
      child: CommentBody(comment: reply),
    );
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
