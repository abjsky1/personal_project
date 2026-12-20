import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'comment_section.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'liked_posts.dart';
import 'meal_fields.dart';
import 'models.dart';
import 'post_edit_forms.dart';
import 'styles.dart';

// 글 하나의 사진, 닉네임, 올린 시각, 조회수, 메모, AI 분석 결과, 좋아요 단추, 댓글과 댓글 쓰기
// (JM-90, JM-127, JM-128, JM-129, 기획서 19.1절)
// 웹 글 상세(posts/detail.jsp)의 휴대폰 모양을 따른다. 처음 열 때 한 번 앱 조회 기록을 보낸다 (기획서 19.3절)
// 분석 중인 글이면 웹처럼 2초마다 분석이 끝났는지 묻고, 끝나면 글을 다시 받아 결과를 보인다 (JM-130)
// 비회원의 글에는 웹처럼 메모 수정, 글 삭제, 확정하기 칸이 있다 (JM-135, post_edit_forms.dart)
// 마이페이지에서 로그인한 회원 자신의 글(서버가 준 mine)에도 있고, 그때는 비밀번호를 묻지 않는다 (JM-136, 웹의 글쓴 회원과 같다)
// 내 글에는 "끼니와 날짜", "공개 바꾸기"도 있다 (JM-143, 웹의 글쓴 회원과 같다)
class PostDetailPage extends StatefulWidget {
  const PostDetailPage({
    super.key,
    required this.api,
    required this.postId,
    this.recordView = true,
    this.onLiked,
    this.onCommentCount,
    this.onLoaded,
    this.password,
    this.onGone,
  });

  final ApiClient api;
  final int postId;
  // 앱 조회 기록을 보낼지. 방금 올린 글의 상세(사진 올리기 화면이 바꿔 연 것)는 보내지 않는다 (JM-130)
  // 웹도 글쓰기 화면에서 넘어온 상세는 조회수로 세지 않는다 (올린 사람이 결과를 보러 간 것)
  final bool recordView;
  // 좋아요를 누르면 서버가 센 수를 알린다. 피드가 그 글 카드의 숫자를 맞춘다 (JM-127)
  final ValueChanged<int>? onLiked;
  // 댓글을 받을 때마다(달거나 지운 뒤 포함) 서버가 센 댓글 수를 알린다. 피드가 그 글 카드의 숫자를 맞춘다 (JM-129)
  final ValueChanged<int>? onCommentCount;
  // 글을 받을 때마다(처음, 분석이 끝난 뒤, 당겨서 새로 고침) 받은 글을 알린다.
  // 피드가 그 글 카드의 분석 상태와 칼로리, 사진 가림을 맞춘다 (JM-130)
  // 메모를 고치거나 확정한 뒤에 서버가 준 글도 알린다 (JM-135. 확정하면 카드의 칼로리가 확정한 값이 된다)
  final ValueChanged<PostDetail>? onLoaded;
  // 이 앱에서 방금 올린 글이면 그때 넣은 비밀번호 (JM-135, 사진 올리기 화면이 넘긴다). 아니면 null
  // 있으면 확정 칸이 비밀번호를 묻지 않고 처음부터 펼쳐진다 (웹이 방금 올린 브라우저에 하는 것과 같다, confirmTrusted)
  // 휴대폰에 남기지 않고 이 화면이 떠 있는 동안만 들고 있다. 메모 수정과 글 삭제는 웹처럼 늘 비밀번호를 묻는다
  final String? password;
  // 글이 없어지면 부른다: 이 화면에서 지웠거나, 받아 보니 없는 글이거나 지운 글일 때 (JM-135). 피드가 그 카드를 뺀다
  final VoidCallback? onGone;

  @override
  State<PostDetailPage> createState() => _PostDetailPageState();
}

class _PostDetailPageState extends State<PostDetailPage> {
  // 받아 온 글 (받기 전에는 null)
  PostDetail? _post;
  // 글을 처음 받다가 난 오류
  Object? _error;
  // 앱 조회 기록을 보냈는지. 이 화면을 처음 열었을 때 한 번만 보낸다 (당겨서 새로 고친 것은 세지 않는다)
  bool _viewSent = false;
  // 좋아요 수 (받은 글의 값, 누른 뒤에는 서버가 답한 값). 서버가 보내지 않았으면 null (JM-127)
  // 좋아요는 줄지 않으므로, 늦게 도착한 답이 더 작은 수를 가져오면 큰 쪽을 둔다
  int? _likeCount;
  // 이 휴대폰에서 이 글에 좋아요를 눌렀는지 (휴대폰에 남긴 기록). 기록을 읽기 전에는 null이고 그동안은 누를 수 없다
  bool? _liked;
  // 좋아요를 보내고 답을 기다리는 중인지 (그동안 또 누르지 못하게)
  bool _liking = false;
  // 받아 온 댓글 (오래된 순, 받은 쪽까지). 첫 쪽을 받기 전에는 null (JM-128)
  List<PostComment>? _comments;
  // 이 글의 댓글 수 (답글 포함, 웹의 "댓글 N개")
  int _commentTotal = 0;
  // 다음 쪽을 받을 위치 (서버가 준 nextCursor). 더 없으면 null
  int? _commentCursor;
  // 댓글 첫 쪽을 받지 못했는지
  bool _commentsFailed = false;
  // 댓글 다음 쪽을 받는 중인지, 받지 못했는지
  bool _loadingMoreComments = false;
  bool _moreCommentsFailed = false;
  // 댓글을 처음부터 다시 받을 때마다 1씩 올린다. 그 전에 보낸 요청의 답이 늦게 오면 버린다 (피드의 _generation과 같다)
  int _commentsGeneration = 0;
  // 지금 받아 둔 댓글 쪽 수 (첫 쪽이 1, "댓글 더 보기"마다 1씩). 달거나 지운 뒤 이만큼 다시 받는다 (JM-129)
  int _commentPages = 0;

  // 끝까지 다시 받을 때도 한 번에 이 쪽 수(댓글 1,000개)까지만 받는다. 더 있으면 "댓글 더 보기"로 이어 받는다
  static const int _maxCommentPages = 50;

  // 분석이 끝났는지 묻는 간격과 횟수 (JM-130). 웹 글 상세와 같이 2초마다, 60초(30번)까지
  // 답을 받은 뒤에 다음 물음을 예약한다: 답이 느려도 물음이 겹쳐 쌓이지 않는다 (웹과 같다)
  static const Duration _pollInterval = Duration(seconds: 2);
  static const int _maxPolls = 30;
  // 분석이 끝났는지 묻는 중인지 (다음 물음을 기다리는 중이거나 답을 기다리는 중)
  bool _polling = false;
  // 이번에 물은 횟수
  int _polls = 0;
  // 다음 물음의 타이머 (화면을 나가면 멈춘다)
  Timer? _pollTimer;
  // 60초를 물어도 끝나지 않았는지. 분석 칸의 안내가 "오래 걸리고 있어요"로 바뀐다
  bool _waitedTooLong = false;

  // 메모 아래에서 펼친 칸 (JM-135, 메모 수정이나 글 삭제. 내 글이면 끼니와 날짜, 공개 바꾸기도, JM-143). 접혀 있으면 null
  PostAction? _openAction;
  // 메모 수정, 글 삭제, 확정 칸에 쓴 것과 상태 (JM-135), 끼니와 날짜, 공개 바꾸기 칸의 상태 (JM-143)
  // 글을 다시 받거나(당겨서 새로 고침, 분석이 끝남) 칸이 화면 밖으로 나가도 쓰던 것을 잃지 않게 이 화면이 들고 있다
  final MemoDraft _memoDraft = MemoDraft();
  final DeleteDraft _deleteDraft = DeleteDraft();
  final MealDraft _mealDraft = MealDraft();
  final VisibilityDraft _visibilityDraft = VisibilityDraft();
  // 확정 칸이 없는 글(확정할 수 없거나 이미 확정한 글, 비밀번호로 고치지 않는 글)은 null
  ConfirmDraft? _confirmDraft;
  // 이 화면이 마지막으로 본 로그인 값 (JM-136 검토). 바뀌면 글과 댓글을 다시 받는다 (_onLoginChanged)
  // 있으면 로그인한 회원이라 댓글 쓰기 칸이 회원의 칸이다 (JM-142)
  String? _seenToken;
  // 글을 받으라고 보낸 횟수 (JM-136 검토). 마지막에 보낸 요청의 답만 쓴다:
  // 로그인이 바뀌기 전에 보낸 요청의 답이 늦게 와서 바뀐 뒤의 답(내 글인지)을 덮지 않게
  int _loads = 0;

  @override
  void initState() {
    super.initState();
    // 글과 댓글을 함께 받기 시작한다 (댓글은 글 아래에 있어서, 글을 기다리지 않고 바로 부른다)
    _load();
    _loadLiked();
    _loadComments();
    _seenToken = widget.api.session.token;
    widget.api.session.addListener(_onLoginChanged);
  }

  @override
  void dispose() {
    widget.api.session.removeListener(_onLoginChanged);
    _pollTimer?.cancel();
    _memoDraft.dispose();
    _deleteDraft.dispose();
    _confirmDraft?.dispose();
    super.dispose();
  }

  // 글을 받아 그린다. 처음 받았을 때만 앱 조회 기록을 보낸다. 받았으면 true
  Future<bool> _load() async {
    final load = ++_loads;
    try {
      // 1. 글을 받는다
      final post = await widget.api.fetchPost(widget.postId);
      // 그사이 화면을 나갔으면 그릴 곳이 없다 (받기는 했으니 true). 그사이 다시 받으라고 보냈으면 그 답을 쓴다
      if (!mounted || load != _loads) {
        return true;
      }
      // 확정은 되돌릴 수 없다 (JM-135 검토): 보던 글이 확정한 글인데 받은 글이 확정 전이면, 확정하기 전에 보낸 요청
      // (당겨서 새로 고침)의 답이 늦게 온 것이다. 그 글로 바꾸면 확정 칸이 다시 생기고 피드 카드의 칼로리도 되돌아가서 버린다
      if ((_post?.analysis?.confirmed ?? false) &&
          !(post.analysis?.confirmed ?? false)) {
        return true;
      }
      setState(() {
        _setPost(post);
      });
      widget.onLoaded?.call(post);
      // 2. 처음 받았으면 앱 조회 기록을 보낸다. 기다리지 않는다 (실패해도 화면과 상관없다)
      //    방금 올린 글이면 보내지 않는다 (recordView). 나만 보기 글도 보내지 않는다 (JM-140 PR 전 검토:
      //    조회수를 보이지 않는 글이라 서버가 404로 답한다)
      if (!_viewSent) {
        _viewSent = true;
        if (widget.recordView && !post.privatePost) {
          widget.api.sendAppView(widget.postId);
        }
      }
      // 3. 분석 중이면 끝났는지 묻기 시작한다. 끝난 글이면 묻던 것을 멈춘다 (JM-130)
      _watchAnalysis(post);
      return true;
    } catch (error) {
      // 그사이 다시 받으라고 보냈으면 그 답을 기다린다
      if (load != _loads) {
        return true;
      }
      // 3. 없는 글이나 지운 글(404)이면 보던 글이 있어도 안내 화면으로 바꾸고 피드에서 그 카드를 뺀다 (JM-135)
      //    다른 기기나 웹에서 지운 글을 당겨서 새로 고쳤을 때. 전에는 지운 글을 그대로 두고 "새로 고치지 못했어요."만 알렸다
      if (error is ApiException && error.notFound) {
        // 로그인한 채 받은 404는 로그인이 끝나 내 나만 보기 글을 손님으로 읽은 것일 수 있다 (읽기는 끝난 로그인 값을 손님으로 본다).
        // 로그인을 서버에 다시 물어, 끝났으면 휴대폰의 로그인을 지운다: 마이페이지가 "로그인이 끝났어요"와 로그인 칸으로 바뀐다
        // (JM-140 PR 전 검토. 묻지 않으면 다음 회원 요청까지 로그인한 모양으로 남는다)
        if (widget.api.session.token != null) {
          unawaited(widget.api.checkLogin());
        }
        _gone();
        return true;
      }
      // 4. 처음 받지 못했으면 안내 화면. 보던 글이 있으면(당겨서 새로 고치다 실패) 그대로 둔다 (알리는 것은 _refresh)
      if (mounted && _post == null) {
        setState(() {
          _error = error;
        });
      }
      return false;
    }
  }

  // 로그인 상태가 바뀌었다 (JM-136 검토). 로그인 값이 바뀌었으면 글을 다시 받아 내 글인지(mine)를 맞춘다
  // - 앱으로 돌아와 로그인이 끝난 것을 알았을 때(홈의 checkLogin): 고치는 칸을 누르기 전에 없앤다
  // - 앱을 켜고 남긴 로그인을 읽기 전에 연 화면: 읽은 뒤에 내 글의 고치는 칸을 보인다
  // 댓글도 같다 (JM-142): 쓰기 칸을 바로 로그인에 맞추고(쓴 것은 그대로 둔다), 보던 만큼 다시 받아 내 댓글인지(mine)를 맞춘다
  // 회원으로 쓰다가 로그인이 끝났을 때(401)도 여기로 온다: 닉네임과 비밀번호 칸이 다시 보인다
  // 닉네임만 바뀐 것(같은 로그인 값)은 글과 상관없어 다시 받지 않는다
  void _onLoginChanged() {
    final token = widget.api.session.token;
    if (token == _seenToken) {
      return;
    }
    setState(() {
      _seenToken = token;
    });
    // 안내 화면(없는 글이거나 받지 못함)이면 그대로 둔다. 처음 받는 중이면 다시 보내 새 답을 쓴다 (_loads, 댓글은 번호)
    if (_error != null) {
      return;
    }
    _load();
    _loadComments(
      pages: _commentPages,
      toEnd: _comments != null && _commentCursor == null,
    );
  }

  // 받은 글로 바꾼다 (setState 안에서 부른다). 좋아요 수는 큰 쪽을 두고, 확정 칸의 입력을 받은 글에 맞춘다
  // 고칠 수 없는 글이 되면(로그인이 끝나 내 글이 아니게 됨) 펼친 칸을 접는다: 메모 수정 칸을 연 동안 숨긴 메모가 다시 보인다 (JM-136 검토)
  void _setPost(PostDetail post) {
    _post = post;
    _error = null;
    _likeCount = LikedPosts.largerCount(_likeCount, post.likeCount);
    if (!post.passwordPost && !post.mine) {
      _openAction = null;
    }
    _syncConfirm(post);
  }

  // 확정 칸의 입력을 받은 글에 맞춘다 (JM-135)
  // 확정할 수 있는 글이 되면(분석이 끝남) 만들고, 확정했거나 확정할 수 없는 글이 되면 없앤다. 같은 칸이면 쓰던 것을 그대로 둔다
  // 직접 적기를 더 쓸 수 없게 됐으면(한 번 써서) 직접 적기를 고른 줄을 첫 후보로 돌린다
  void _syncConfirm(PostDetail post) {
    final analysis = post.analysis;
    final rows = (post.passwordPost || post.mine) && analysis != null
        ? analysis.confirmRows
        : const <ConfirmRow>[];
    final draft = _confirmDraft;
    if (rows.isEmpty) {
      if (draft != null) {
        _confirmDraft = null;
        _disposeLater(draft);
      }
      return;
    }
    if (draft == null || !draft.matches(rows)) {
      if (draft != null) {
        _disposeLater(draft);
      }
      _confirmDraft = ConfirmDraft(
        rows,
        trusted: widget.password != null,
        mine: post.mine,
      );
      return;
    }
    if (analysis != null && !analysis.typedAllowed) {
      draft.dropTyped();
    }
  }

  // 화면에서 빠진 확정 칸의 입력을 다음 그림을 그린 뒤에 버린다 (이번 그림까지는 칸이 그 입력을 쓰고 있을 수 있다)
  void _disposeLater(ConfirmDraft draft) {
    WidgetsBinding.instance.addPostFrameCallback((_) => draft.dispose());
  }

  // 글이 없어졌다: 이 화면에서 지웠는데 닫을 수 없거나, 받아 보니 없는 글이거나 지운 글 (JM-135)
  // "없는 글이거나 지운 글이에요." 화면으로 바꾸고, 피드에서 그 카드를 빼고, 분석이 끝났는지 묻던 것을 멈춘다
  void _gone() {
    widget.onGone?.call();
    _pollTimer?.cancel();
    _pollTimer = null;
    _polling = false;
    if (!mounted) {
      return;
    }
    setState(() {
      _post = null;
      _error = ApiException(404, 'POST_NOT_FOUND');
      _openAction = null;
    });
  }

  // 받은 글이 분석 중이면 2초마다 분석이 끝났는지 묻기 시작한다 (이미 묻는 중이면 그대로 둔다)
  // 60초를 물었으면 멈춘다. 당겨서 새로 고쳤는데 아직 분석 중이면 다시 60초를 묻는다 (웹은 새로 열면 다시 묻는다)
  void _watchAnalysis(PostDetail post) {
    if (post.analysis?.status != 'PENDING') {
      _pollTimer?.cancel();
      _pollTimer = null;
      _polling = false;
      return;
    }
    if (_polling) {
      return;
    }
    _polling = true;
    _polls = 0;
    if (_waitedTooLong) {
      setState(() {
        _waitedTooLong = false;
      });
    }
    _pollTimer = Timer(_pollInterval, _checkAnalysis);
  }

  // 분석 상태만 묻는다. 끝났으면 글을 다시 받아 결과를 그린다 (웹은 화면을 새로 연다)
  // 묻지 못했으면(잠깐 끊긴 연결 등) 다음 차례에 다시 묻는다 (웹과 같다)
  Future<void> _checkAnalysis() async {
    _pollTimer = null;
    _polls++;
    try {
      final status = await widget.api.fetchAnalysisStatus(widget.postId);
      if (!mounted || !_polling) {
        return;
      }
      // 끝났으면 글을 다시 받는다. 받은 글이 끝난 글이면 _load가 _watchAnalysis로 묻기를 멈춘다(_polling = false)
      // 글을 받지 못했거나, 받은 글이 아직 분석 중이면(상태와 글이 잠깐 어긋남) 아래에서 다음 차례를 예약한다.
      // 전에는 여기서 바로 끝내서, 받은 글이 분석 중이면 묻는 중(_polling)인 채로 멈춰 당겨도 다시 묻지 않았다 (JM-130 검토)
      if (status != 'PENDING') {
        await _load();
      }
    } catch (error) {
      // 분석 기록이 없다(404): 묻는 사이에 글이 지워졌다 (분석 중인 글만 묻고, 서버는 지운 글에 404로 답한다).
      // 더 물어도 같으니 멈춘다. 웹은 60초까지 묻지만 앱은 요청을 아낀다 (JM-130 검토)
      // 지운 글인지 한 번 본다: 지운 글이면 "없는 글이거나 지운 글이에요." 화면이 되고 피드에서 카드를 뺀다 (JM-135 검토.
      // 전에는 "분석 중"인 채로 멈춰 있었다)
      if (error is ApiException && error.notFound) {
        _polling = false;
        if (mounted) {
          await _checkGone();
        }
        return;
      }
      // 그 밖의 실패는 다음 차례에 다시 묻는다
    }
    if (!mounted || !_polling) {
      return;
    }
    if (_polls >= _maxPolls) {
      setState(() {
        _polling = false;
        _waitedTooLong = true;
      });
      return;
    }
    _pollTimer = Timer(_pollInterval, _checkAnalysis);
  }

  // 글이 지워졌는지 본다 (JM-135 검토): 받아 보아 없는 글이거나 지운 글(404)이면 안내 화면으로 바꾸고 피드에서 카드를 뺀다
  // 글이 있으면 아무것도 바꾸지 않는다 (받은 글로 화면을 바꾸면, 아직 분석 중인 글이라 다시 묻기 시작해 되풀이된다)
  Future<void> _checkGone() async {
    try {
      await widget.api.fetchPost(widget.postId);
    } catch (error) {
      if (error is ApiException && error.notFound) {
        _gone();
      }
    }
  }

  // 위에서 당기면 글과 댓글 첫 쪽을 함께 다시 받는다 (JM-128)
  // 하나라도 받지 못하면 보던 것을 그대로 두고 한 번만 알린다
  // 나만 보기 글(JM-140)은 댓글 칸이 없고 서버가 댓글을 404로 답해서, 댓글을 받지 못한 것은 알리지 않는다.
  // 나만 보기인지는 새로 받은 글로 가른다 (PR 전 검토): 그사이 공개로 바뀐 글은 댓글을 새로 받아 보이고,
  // 나만 보기로 바뀐 글은 "새로 고치지 못했어요"를 띄우지 않는다
  // 로그인했으면 로그인도 서버에 다시 묻는다 (JM-142 PR 전 검토): 앱을 켜 둔 사이 웹에서 로그아웃했거나 비밀번호를 바꿨으면,
  // 끝난 로그인 값의 읽기는 비회원의 답이라 내 댓글의 "삭제"만 사라지고 쓰기 칸은 회원의 칸으로 남는다 (웹은 화면을 열 때마다 둘이 함께 바뀐다).
  // 끝났으면 휴대폰의 로그인을 지워, 로그인이 바뀐 것을 들은 _onLoginChanged가 쓰기 칸을 비회원의 칸으로 바꾸고 다시 받는다
  Future<void> _refresh() async {
    if (widget.api.session.token != null) {
      unawaited(widget.api.checkLogin());
    }
    final results = await Future.wait([_load(), _loadComments()]);
    final postLoaded = results[0];
    final commentsLoaded = results[1] || (_post?.privatePost ?? false);
    // 글이 없어졌으면(_post가 null) 안내 화면이 알린다 (JM-135)
    if (!mounted || _post == null || (postLoaded && commentsLoaded)) {
      return;
    }
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
    );
  }

  // 오류를 지우고 다시 받는다 (받는 동안 도는 표시가 보인다). 댓글도 받지 못했으면 함께 다시 받는다
  void _retry() {
    setState(() {
      _error = null;
    });
    _load();
    if (_commentsFailed) {
      _retryComments();
    }
  }

  // 댓글을 처음부터 다시 받아 받은 쪽들로 바꾼다 (JM-128, JM-129)
  // 처음 열 때, 당겨서 새로 고칠 때, 받지 못해 다시 받을 때는 첫 쪽만 받는다
  // 댓글을 달거나 지운 뒤에는 보던 쪽 수(pages)만큼, 끝까지(toEnd) 받을 때는 다음 쪽이 없을 때까지 받는다
  // 받지 못했으면 false (더 새로 받는 중이라 이 답을 버릴 때는 알릴 것이 없어 true)
  // 화면을 나간 뒤에도 불릴 수 있다 (달거나 지운 답을 기다리는 사이에 나갔을 때). 그때는 첫 쪽만 받아 피드 카드의 수만 맞춘다
  Future<bool> _loadComments({int pages = 1, bool toEnd = false}) async {
    _commentsGeneration++;
    final generation = _commentsGeneration;
    // 받던 다음 쪽의 답은 번호가 달라져 버려지므로, 받는 중 표시와 실패 안내를 여기서 내린다
    if (mounted && (_loadingMoreComments || _moreCommentsFailed)) {
      setState(() {
        _loadingMoreComments = false;
        _moreCommentsFailed = false;
      });
    }
    try {
      // 1. 첫 쪽을 받고, 받을 쪽이 남았고 다음 쪽이 있으면 이어 받는다
      var page = await widget.api.fetchComments(widget.postId);
      final comments = [...page.comments];
      var loaded = 1;
      while (page.nextCursor != null &&
          (toEnd || loaded < pages) &&
          loaded < _maxCommentPages) {
        // 그사이 처음부터 다시 받기 시작했거나 화면을 나갔으면 더 받지 않는다
        if (!mounted || generation != _commentsGeneration) {
          break;
        }
        page = await widget.api.fetchComments(
          widget.postId,
          cursor: page.nextCursor,
        );
        comments.addAll(page.comments);
        loaded++;
      }
      if (generation != _commentsGeneration) {
        return true;
      }
      // 2. 피드 카드의 댓글 수를 맞춘다 (수는 마지막에 받은 쪽의 값)
      //    화면을 나간 뒤에 온 답이어도 알린다 (좋아요처럼. 달거나 지운 답을 기다리다 나가도 카드의 수가 맞는다)
      widget.onCommentCount?.call(page.totalCount);
      if (!mounted) {
        return true;
      }
      // 3. 받은 쪽들로 바꾼다
      setState(() {
        _comments = comments;
        _commentTotal = page.totalCount;
        _commentCursor = page.nextCursor;
        _commentPages = loaded;
        _commentsFailed = false;
      });
      return true;
    } catch (error) {
      if (!mounted || generation != _commentsGeneration) {
        return true;
      }
      // 처음 받지 못했으면 댓글 칸에 안내와 [다시 시도]. 보던 댓글이 있으면 그대로 둔다
      if (_comments == null) {
        setState(() {
          _commentsFailed = true;
        });
      }
      return false;
    }
  }

  // 댓글 칸의 [다시 시도]: 안내를 지우고 첫 쪽을 다시 받는다 (받는 동안 도는 표시가 보인다)
  void _retryComments() {
    setState(() {
      _commentsFailed = false;
    });
    _loadComments();
  }

  // "댓글 더 보기": 다음 20개를 받아 아래에 붙인다. 받지 못하면 그 자리에 안내와 [다시 시도]
  Future<void> _loadMoreComments() async {
    final cursor = _commentCursor;
    if (_loadingMoreComments || cursor == null) {
      return;
    }
    final generation = _commentsGeneration;
    setState(() {
      _loadingMoreComments = true;
      _moreCommentsFailed = false;
    });
    try {
      final page = await widget.api.fetchComments(
        widget.postId,
        cursor: cursor,
      );
      // 그사이 처음부터 다시 받기 시작했으면 이 답은 버린다 (받는 중 표시는 그쪽에서 내렸다)
      if (!mounted || generation != _commentsGeneration) {
        return;
      }
      // 처음부터 다시 받는 동안(당겨서 새로 고침, 달거나 지운 뒤) 눌러서, 그사이 받은 쪽들이 끝나는 자리가 달라졌으면
      // 이어 붙일 자리가 아니다. 버리고 단추를 다시 보인다
      if (_commentCursor != cursor) {
        setState(() {
          _loadingMoreComments = false;
        });
        return;
      }
      setState(() {
        _comments = [...?_comments, ...page.comments];
        _commentTotal = page.totalCount;
        _commentCursor = page.nextCursor;
        _commentPages++;
        _loadingMoreComments = false;
      });
      widget.onCommentCount?.call(page.totalCount);
    } catch (error) {
      if (!mounted || generation != _commentsGeneration) {
        return;
      }
      setState(() {
        _loadingMoreComments = false;
        _moreCommentsFailed = true;
      });
    }
  }

  // 댓글을 단다 (JM-129). 달지 못하면 오류를 그대로 던져 쓰기 칸이 까닭을 보인다
  // 달았으면 목록을 끝까지 다시 받아 새 댓글(맨 끝)을 쓰기 칸 바로 위에 보이고, 화면을 맨 아래로 내린다
  // (웹은 단 뒤 상세 화면을 댓글 칸 첫머리로 다시 연다. 댓글이 20개를 넘으면 새 댓글은 "댓글 더 보기" 뒤에 있다)
  Future<void> _writeComment(CommentInput input) async {
    try {
      await widget.api.writeComment(widget.postId, input);
    } catch (error) {
      await _reloadIfUnknown(error, toEnd: true);
      rethrow;
    }
    final loaded = await _reloadAfterChange(
      '댓글을 남겼지만 목록을 새로 받지 못했어요. 당겨서 새로 고쳐 주세요.',
      toEnd: true,
    );
    if (!mounted || !loaded) {
      return;
    }
    // 다시 그린 뒤라야 늘어난 길이를 안다
    // 글 목록은 화면의 기본 스크롤(PrimaryScrollController)을 쓴다. 따로 만들면 아이폰에서 위 상태 막대를 눌러 맨 위로 가는 것이 멈춘다
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        return;
      }
      final scroll = PrimaryScrollController.maybeOf(context);
      if (scroll != null && scroll.hasClients) {
        scroll.animateTo(
          scroll.position.maxScrollExtent,
          duration: const Duration(milliseconds: 300),
          curve: Curves.easeOut,
        );
      }
    });
  }

  // 답글을 단다. 달지 못하면 오류를 던져 답글 칸이 까닭을 보인다 (그사이 그 댓글이 지워졌으면 COMMENT_NOT_FOUND)
  // 달았으면 보던 만큼 다시 받아 새 답글을 그 댓글의 답글 끝에 보인다
  Future<void> _writeReply(int parentId, CommentInput input) async {
    try {
      await widget.api.writeReply(widget.postId, parentId, input);
    } catch (error) {
      await _reloadIfUnknown(error);
      rethrow;
    }
    await _reloadAfterChange('답글을 남겼지만 목록을 새로 받지 못했어요. 당겨서 새로 고쳐 주세요.');
  }

  // 답을 받지 못한 쓰기(시간 초과, 끊긴 연결)는 서버에 남았을 수도 있다. 다시 남기기 전에 볼 수 있게 목록을 다시 받는다
  // 서버가 답한 실패(ApiException)는 남지 않았으니 받지 않는다. 받지 못해도 따로 알리지 않는다 (칸이 까닭을 보인다)
  Future<void> _reloadIfUnknown(Object error, {bool toEnd = false}) async {
    if (error is ApiException) {
      return;
    }
    await _loadComments(
      pages: _commentPages,
      toEnd: toEnd || _commentCursor == null,
    );
  }

  // 댓글이나 답글을 지운다. 비밀번호가 틀렸거나 지우지 못하면 오류를 던져 삭제 칸이 까닭을 보인다
  // 지웠으면 보던 만큼 다시 받는다 (답글이 남은 댓글은 서버가 "작성자에 의해 삭제된 댓글입니다."로 자리를 남긴다)
  // password가 null이면 로그인한 회원 자신의 댓글을 지운다 (JM-142). 내 댓글이 아니라는 답(403 NOT_COMMENT_OWNER)이면
  // 목록을 다시 받아 그 댓글의 "삭제"를 없앤다. 로그인이 끝났다는 답이면 로그인이 바뀐 것을 들은 _onLoginChanged가 다시 받는다
  Future<void> _deleteComment(int commentId, String? password) async {
    try {
      await widget.api.deleteComment(widget.postId, commentId, password);
    } catch (error) {
      if (error is ApiException && error.code == 'NOT_COMMENT_OWNER') {
        unawaited(
          _loadComments(pages: _commentPages, toEnd: _commentCursor == null),
        );
      }
      rethrow;
    }
    await _reloadAfterChange('지웠지만 목록을 새로 받지 못했어요. 당겨서 새로 고쳐 주세요.');
  }

  // 달거나 지운 뒤 댓글을 처음부터 보던 쪽 수만큼 다시 받는다. 끝까지 보고 있었으면 끝까지 받는다
  // 목록을 고쳐 쓰지 않고 서버에서 다시 받는 까닭: 지운 댓글을 남길지, 수가 얼마인지는 서버가 정한다 (그사이 다른 사람이 단 것도 보인다)
  // 받지 못하면 보던 목록을 두고 알린다. 달거나 지운 것은 서버에 이미 됐으니 칸에는 실패로 알리지 않는다
  Future<bool> _reloadAfterChange(String failText, {bool toEnd = false}) async {
    final loaded = await _loadComments(
      pages: _commentPages,
      toEnd: toEnd || _commentCursor == null,
    );
    if (mounted && !loaded) {
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(failText)));
    }
    return loaded;
  }

  // "메모 수정", "글 삭제"를 누르면 그 칸을 펼치거나 접는다. 하나를 펼치면 다른 하나는 접힌다 (JM-135, 웹과 같다)
  // 메모 수정 칸을 처음 펼칠 때(저장한 뒤로는 다시 처음) 지금의 메모를 채운다. 끼니와 날짜 칸도 같다 (JM-143)
  // 펼친 칸을 접기 전에 초점을 뗀다: 접는 칸이 없어지면 화면이 기억한 앞의 칸(쓰던 댓글)으로 초점이 옮겨 가 자판이 뜬다 (JM-159)
  void _toggleAction(PostAction action) {
    if (_openAction != null) {
      forgetFocus(context);
    }
    setState(() {
      if (_openAction == action) {
        _openAction = null;
        return;
      }
      _openAction = action;
      if (action == PostAction.memo && !_memoDraft.filled) {
        _memoDraft.memo.text = _post?.memo ?? '';
        _memoDraft.filled = true;
      }
      final post = _post;
      if (action == PostAction.meal && !_mealDraft.filled && post != null) {
        _mealDraft.fill(post);
      }
    });
  }

  // 끼니와 날짜 칸의 끼니를 골랐다 (JM-143)
  void _pickMeal(String meal) {
    setState(() {
      _mealDraft.meal = meal;
    });
  }

  // 끼니와 날짜 칸의 먹은 날을 눌렀다: 날짜 고르기 창을 열고, 골랐으면 바꾼다 (JM-143)
  // 1년이 지난 글은 창이 저장된 날짜부터 열린다 (saved, 웹의 min과 같다)
  Future<void> _pickMealDay() async {
    forgetFocus(context);
    final picked = await pickMealDay(
      context,
      _mealDraft.day,
      saved: parseMealDay(_post?.eatenOn),
    );
    if (!mounted || picked == null || _mealDraft.sending) {
      return;
    }
    setState(() {
      _mealDraft.day = picked;
    });
  }

  // 끼니와 날짜를 고친다 (JM-143, 웹 글 화면의 "끼니와 날짜"와 같다). 고치면 서버가 준 글로 바꾸고 칸을 접는다
  // 고치지 못하면 칸 아래에 까닭을 보인다: 칸 검사(고르지 않음, 고를 수 없는 날, 서버가 웹과 같은 문구로), 보내지 못함
  // 그사이 지운 글이면 안내 화면으로, 로그인이 끝났거나 내 글이 아니게 됐으면 _notMineAnymore (메모 수정과 같다)
  Future<void> _saveMeal() async {
    final draft = _mealDraft;
    if (draft.sending) {
      return;
    }
    final day = draft.day;
    setState(() {
      draft.sending = true;
      draft.clearMessages();
    });
    final sentToken = widget.api.session.token;
    final PostDetail post;
    try {
      post = await widget.api.changeMeal(
        widget.postId,
        draft.meal,
        day == null ? null : mealDayText(day),
      );
    } catch (error) {
      draft.sending = false;
      if (error is ApiException && error.code == 'POST_NOT_FOUND') {
        _gone();
        return;
      }
      if (error is ApiException && lostOwnership(error)) {
        await _notMineAnymore(error);
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() {
        if (error is ApiException && error.fieldErrors.isNotEmpty) {
          draft.fieldErrors = error.fieldErrors;
        } else {
          draft.failure = mealFailureText(error);
        }
      });
      _showMessage(draft.messageKey);
      return;
    }
    // 고쳤다: 서버가 준 글로 바꾸고 칸을 접는다. 다음에 펼치면 고친 끼니와 날짜를 채운다
    // 이 화면을 연 목록의 카드도 끼니를 맞춘다 (onLoaded). 다른 탭의 목록은 changedPost를 듣고 맞춘다
    // 받는 중이던 글의 답은 버린다 (_skipOlderLoads)
    draft.sending = false;
    _skipOlderLoads(sentToken);
    widget.onLoaded?.call(post);
    widget.api.changedPost.value = post;
    if (!mounted) {
      return;
    }
    setState(() {
      draft.filled = false;
      _openAction = null;
      _setPost(post);
    });
  }

  // 공개를 바꾼다 (JM-143, 웹 글 화면의 "공개 바꾸기"와 같다): 공개 글은 나만 보기로, 나만 보기 글은 공개로
  // 바꾸면 서버가 준 글로 바꾸고 칸을 접는다. 피드는 나만 보기가 된 카드를 숨기고, 내 글의 카드는 "나만 보기"를 달거나 뗀다 (onLoaded)
  // 공개가 됐으면 좋아요 단추와 댓글이 나온다: 나만 보기였던 동안 받지 못한 댓글을 새로 받는다
  Future<void> _changeVisibility() async {
    final draft = _visibilityDraft;
    final shown = _post;
    if (draft.sending || shown == null) {
      return;
    }
    setState(() {
      draft.sending = true;
      draft.failure = null;
    });
    final sentToken = widget.api.session.token;
    final PostDetail post;
    try {
      post = await widget.api.changeVisibility(
        widget.postId,
        private: !shown.privatePost,
      );
    } catch (error) {
      draft.sending = false;
      if (error is ApiException && error.code == 'POST_NOT_FOUND') {
        _gone();
        return;
      }
      if (error is ApiException && lostOwnership(error)) {
        await _notMineAnymore(error);
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() {
        draft.failure = visibilityFailureText(error);
      });
      _showMessage(draft.messageKey);
      return;
    }
    // 이 화면을 연 목록(onLoaded)과 다른 탭의 목록(changedPost)이 카드를 맞춘다
    // 받는 중이던 글의 답은 버린다 (_skipOlderLoads): 늦게 온 바꾸기 전의 글이 나만 보기를 공개로 되돌려 그리고,
    // 피드에 숨긴 카드를 다시 보인다
    draft.sending = false;
    _skipOlderLoads(sentToken);
    widget.onLoaded?.call(post);
    widget.api.changedPost.value = post;
    if (!mounted) {
      return;
    }
    setState(() {
      _openAction = null;
      _setPost(post);
      // 공개가 됐으면 댓글을 새로 받는다. 나만 보기였던 동안의 받기 실패(서버가 404로 답한다)는 지운다:
      // 두지 않으면 받는 동안 "댓글을 불러오지 못했어요."가 보인다 (JM-143 PR 전 검토. 받는 동안은 도는 표시)
      if (!post.privatePost) {
        _commentsFailed = false;
      }
    });
    if (!post.privatePost) {
      _loadComments();
    }
  }

  // 메모를 고친다 (JM-135). 고치면 서버가 준 글로 바꾸고 칸을 접는다 (웹은 상세 화면을 다시 연다)
  // 고치지 못하면 칸 아래에 까닭을 보인다: 칸 검사(300자, 빈 비밀번호), 틀린 비밀번호, 보내지 못함
  // 내 글이면(JM-136) 비밀번호 없이 로그인으로 고친다. 로그인이 끝났으면 _notMineAnymore
  Future<void> _saveMemo() async {
    final draft = _memoDraft;
    if (draft.sending) {
      return;
    }
    forgetFocus(context);
    final mine = _post?.mine ?? false;
    // 1. 빈 비밀번호는 보내지 않는다 (웹은 브라우저가 막는다. 서버도 같은 문구로 막는다)
    if (!mine && draft.password.text.isEmpty) {
      setState(() {
        draft.clearMessages();
        draft.fieldErrors = {
          'password': [passwordRequiredText],
        };
      });
      _showMessage(draft.messageKey);
      return;
    }
    // 2. 보낸다. 보내는 동안 단추는 "저장하는 중…"이고 눌리지 않는다
    setState(() {
      draft.sending = true;
      draft.clearMessages();
    });
    final sentToken = widget.api.session.token;
    final PostDetail post;
    try {
      post = await widget.api.updateMemo(
        widget.postId,
        draft.memo.text,
        mine ? null : draft.password.text,
      );
    } catch (error) {
      draft.sending = false;
      // 그사이 지운 글이면 안내 화면으로
      if (error is ApiException && error.code == 'POST_NOT_FOUND') {
        _gone();
        return;
      }
      // 로그인이 끝났거나 내 글이 아니게 됐으면 알리고 글을 다시 받는다 (JM-136)
      if (error is ApiException && lostOwnership(error)) {
        await _notMineAnymore(error);
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() {
        if (error is ApiException && error.fieldErrors.isNotEmpty) {
          draft.fieldErrors = error.fieldErrors;
        } else {
          draft.failure = memoFailureText(error);
        }
      });
      _showMessage(draft.messageKey);
      return;
    }
    // 3. 고쳤다: 서버가 준 글로 바꾸고 칸을 접는다. 비밀번호는 지우고, 다음에 펼치면 고친 메모를 채운다
    //    받는 중이던 글의 답은 버린다 (_skipOlderLoads. JM-143 PR 전 검토에서 끼니, 공개와 함께 고침)
    draft.sending = false;
    _skipOlderLoads(sentToken);
    widget.onLoaded?.call(post);
    if (!mounted) {
      return;
    }
    setState(() {
      draft.password.clear();
      draft.filled = false;
      _openAction = null;
      _setPost(post);
    });
  }

  // 글을 지운다 (JM-135). 보내기 전에 웹처럼 "정말 삭제할까요?"를 묻는다
  // 지웠으면 피드에서 그 카드를 빼고 피드로 돌아간다 (웹은 지운 뒤 목록 화면으로 간다)
  // 지우지 못하면 칸 아래에 까닭을 보인다 (틀린 비밀번호, 보내지 못함)
  // 내 글이면(JM-136) 비밀번호 없이 로그인으로 지운다. 로그인이 끝났으면 _notMineAnymore
  Future<void> _deletePost() async {
    final draft = _deleteDraft;
    if (draft.sending) {
      return;
    }
    forgetFocus(context);
    final mine = _post?.mine ?? false;
    // 1. 빈 비밀번호는 보내지 않는다 (웹은 브라우저가 막는다)
    if (!mine && draft.password.text.isEmpty) {
      setState(() {
        draft.error = passwordRequiredText;
      });
      _showMessage(draft.messageKey);
      return;
    }
    // 2. 한 번 더 묻는다. 묻는 사이에 이미 보냈으면(두 번 누름) 그만둔다
    final yes = await askBeforeSending(context, '정말 삭제할까요?');
    if (!yes || !mounted || draft.sending) {
      return;
    }
    setState(() {
      draft.sending = true;
      draft.error = null;
    });
    try {
      await widget.api.deletePost(
        widget.postId,
        mine ? null : draft.password.text,
      );
    } catch (error) {
      draft.sending = false;
      // 이미 지운 글이면(다른 기기에서 지움) 안내 화면으로
      if (error is ApiException && error.code == 'POST_NOT_FOUND') {
        _gone();
        return;
      }
      // 로그인이 끝났거나 내 글이 아니게 됐으면 알리고 글을 다시 받는다 (JM-136)
      if (error is ApiException && lostOwnership(error)) {
        await _notMineAnymore(error);
        return;
      }
      if (!mounted) {
        return;
      }
      setState(() {
        draft.error = postDeleteFailureText(error);
      });
      _showMessage(draft.messageKey);
      // 답을 받지 못했으면 지워졌을 수도 있다: 글을 다시 받아 본다 (지워졌으면 안내 화면이 된다)
      if (error is! ApiException) {
        await _load();
      }
      return;
    }
    // 3. 지웠다: 피드에서 카드를 빼고 피드로 돌아간다
    //    이 화면이 맨 위가 아니면(다른 화면을 열었거나 나가는 중) 닫지 않고 안내 화면으로 둔다
    draft.sending = false;
    if (mounted && (ModalRoute.of(context)?.isCurrent ?? false)) {
      widget.onGone?.call();
      _pollTimer?.cancel();
      _polling = false;
      Navigator.of(context).pop();
    } else {
      _gone();
    }
  }

  // "후보에서 고르거나 직접 적어서 확정하기"를 누르면 확정 칸을 펼치거나 접는다 (JM-135)
  void _toggleConfirm() {
    final draft = _confirmDraft;
    if (draft == null) {
      return;
    }
    // 접기 전에 초점을 뗀다 (_toggleAction과 같다)
    if (draft.open) {
      forgetFocus(context);
    }
    setState(() {
      draft.open = !draft.open;
    });
  }

  // 확정 칸의 한 줄에서 고른 것을 바꾼다 (직접 적기를 고르면 이름 칸이 보이고, 빼기를 고르면 양과 칼로리가 흐려진다)
  void _pick(ConfirmRowDraft row, String pick) {
    setState(() {
      row.pick = pick;
    });
  }

  // 확정한다 (JM-135). 보내기 전에 값을 보고, 확정은 한 번뿐이라 웹처럼 한 번 더 묻는다
  // 확정하면 서버가 준 글로 바꾼다: REAL 줄이 생기고 확정 칸은 없어진다. 피드 카드의 칼로리도 확정한 값이 된다 (onLoaded)
  // 확정하지 못하면 칸 아래에 까닭을 보이고, 확정 칸이 바뀌었을 수 있으면 글을 다시 받는다
  Future<void> _confirm() async {
    final draft = _confirmDraft;
    if (draft == null || draft.sending) {
      return;
    }
    forgetFocus(context);
    // 내 글이면 비밀번호 없이 로그인으로 (null, JM-136), 방금 올린 글이면 그때의 비밀번호, 아니면 칸에 넣은 비밀번호
    final String? password;
    if (draft.mine) {
      password = null;
    } else if (draft.trusted) {
      password = widget.password ?? '';
    } else {
      password = draft.password.text;
    }
    // 1. 빈 비밀번호와 맞지 않는 값은 보내지 않는다 (웹은 브라우저가 막는다. 서버도 같은 규칙으로 막는다)
    final String? problem;
    if (password != null && password.isEmpty) {
      problem = passwordRequiredText;
    } else if (!draft.valid) {
      problem = invalidConfirmText;
    } else {
      problem = null;
    }
    if (problem != null) {
      setState(() {
        draft.error = problem;
      });
      _showMessage(draft.messageKey);
      return;
    }
    // 2. 누른 때의 값을 잡아 두고 그 값을 보낸다. 묻는 사이에 글을 다시 받아 같은 칸이 바뀔 수 있다
    //    (직접 적기를 더 쓸 수 없게 되면 그 줄이 AI의 첫 답으로 돌아간다). 바뀐 값을 보내면 고르지 않은 후보로 확정되고,
    //    확정은 한 번뿐이라 되돌릴 수 없다 (JM-135 검토). 누를 때의 값이면 서버가 직접 적기를 이미 썼다고 답한다
    final foods = draft.foods();
    final typed = draft.hasTyped;
    // 3. 한 번 더 묻는다 (직접 적은 음식이 있으면 직접 적기도 한 번뿐이라고 함께 알린다)
    final yes = await askBeforeSending(
      context,
      typed
          ? '확정하면 다시 바꿀 수 없어요. 직접 적기도 글마다 한 번만 쓸 수 있어요. 확정할까요?'
          : '확정하면 다시 바꿀 수 없어요. 확정할까요?',
    );
    // 묻는 사이에 보냈거나(두 번 누름), 글을 다시 받아 확정 칸이 바뀌었으면 그만둔다
    if (!yes || !mounted || draft.sending || _confirmDraft != draft) {
      return;
    }
    // 4. 보낸다. 직접 적은 음식이 있으면 AI의 답을 기다리느라 오래 걸린다 (단추는 웹처럼 "AI가 계산하는 중…")
    setState(() {
      draft.sending = true;
      draft.error = null;
      draft.busyText = typed ? 'AI가 계산하는 중…' : '확정하는 중…';
    });
    final PostDetail post;
    try {
      post = await widget.api.confirmAnalysis(widget.postId, password, foods);
    } catch (error) {
      draft.sending = false;
      await _confirmFailed(draft, error, typed: typed);
      return;
    }
    // 5. 확정했다 (답을 기다리는 사이에 이 화면을 나갔어도 피드 카드의 칼로리는 맞춘다)
    draft.sending = false;
    widget.onLoaded?.call(post);
    if (!mounted) {
      return;
    }
    setState(() {
      _setPost(post);
    });
  }

  // 확정하지 못했을 때: 까닭을 칸 아래에 보이고, 확정 칸이 바뀌었을 수 있으면 글을 다시 받는다
  // typed: 보낸 값에 직접 적은 음식이 있었는지
  Future<void> _confirmFailed(
    ConfirmDraft draft,
    Object error, {
    required bool typed,
  }) async {
    final code = error is ApiException ? error.code : null;
    // 1. 그사이 지운 글이면 안내 화면으로
    if (code == 'POST_NOT_FOUND') {
      _gone();
      return;
    }
    // 로그인이 끝났거나 내 글이 아니게 됐으면 알리고 글을 다시 받는다 (JM-136). 확정은 되지 않았다
    if (error is ApiException && lostOwnership(error)) {
      await _notMineAnymore(error);
      return;
    }
    if (!mounted) {
      return;
    }
    // 2. 이미 확정한 글이면(다른 기기에서 먼저 확정) 글을 다시 받으면 확정 칸이 없어지므로, 까닭은 화면 아래의 알림으로 보인다
    //    단추를 먼저 되살린다: 글을 다시 받지 못하면 확정 칸이 남는다. 단추가 되살아나는 것이 알림이 화면을 다시 그리는 데
    //    기대지 않게 한다 (JM-135 검토. 테스트에서는 알림 때문에 지금도 되살아나지만, 알림을 바꾸면 막힐 수 있다)
    if (code == 'ALREADY_CONFIRMED') {
      setState(() {
        draft.sending = false;
      });
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(confirmFailureText(error))));
      await _load();
      return;
    }
    setState(() {
      draft.error = confirmFailureText(error, typed: typed);
      // 방금 올린 글인데 비밀번호가 맞지 않으면 비밀번호 칸을 보인다 (그사이 비밀번호가 바뀔 일은 없지만, 막히지 않게)
      if (code == 'INVALID_PASSWORD') {
        draft.trusted = false;
      }
    });
    _showMessage(draft.messageKey);
    // 3. 확정 칸이 바뀌었을 수 있으면 글을 다시 받는다
    //    - 확정됐는지 모름: 답을 받지 못했거나, 까닭 없는 5xx (확정됐을 수 있다)
    //    - 확정할 수 없는 글이 됨
    //    - 직접 적은 음식을 보냈으면 비밀번호와 값의 검사(AI를 부르기 전) 말고는 모두: 직접 적기를 썼거나 쓸 수 없게 됐고
    //      (직접 적기 선택이 없어진다), AI의 답을 받은 뒤의 실패(합계가 너무 큼)에도 직접 적기는 쓴 것이 된다 (JM-135 검토)
    if (confirmOutcomeUnknown(error) ||
        code == 'NOT_CONFIRMABLE' ||
        (typed &&
            code != 'INVALID_PASSWORD' &&
            code != 'INVALID_CONFIRMATION')) {
      await _load();
    }
  }

  // 내 글을 고치려는데 로그인이 끝났거나(401 LOGIN_EXPIRED) 내 글이 아니라는 답(403 NOT_POST_OWNER)을 받았다 (JM-136)
  // 웹에서 "다른 기기 모두 로그아웃"을 했거나 비밀번호를 바꿨을 때다 (로그인이 끝났으면 ApiClient가 휴대폰의 로그인을 이미 지웠다)
  // 까닭을 화면 아래에 알리고, 펼친 칸을 접고, 글을 다시 받는다: 로그인하지 않은 모양이라 고치는 칸이 없어진다
  Future<void> _notMineAnymore(ApiException error) async {
    if (!mounted) {
      return;
    }
    setState(() {
      _openAction = null;
    });
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(error.message ?? loginEndedText)));
    await _load();
  }

  // 메모, 끼니, 공개를 고친 답을 받았다 (JM-143 PR 전 검토): 받는 중이던 글의 답은 버린다 (_loads를 올리면 _load가 버린다)
  // 고치기 전에 보낸 읽기(당겨서 새로 고침, 분석이 끝나 다시 받기)의 답이 늦게 오면 고친 것을 되돌려 그린다. 고친 답이 그보다 새 글이다
  // 다만 보내는 사이에 로그인이 바뀌었으면(앱으로 돌아와 끝난 것을 앎) 버린 것 가운데 로그인에 맞춰 다시 받던 글(_onLoginChanged)이
  // 있다. 고친 답은 보낼 때의 로그인으로 읽은 글이라 내 글의 고치는 칸이 남으므로, 지금 로그인으로 다시 받는다
  void _skipOlderLoads(String? sentToken) {
    _loads++;
    if (mounted && widget.api.session.token != sentToken) {
      _load();
    }
  }

  // 칸 아래의 문구가 보이게 화면을 움직인다 (사진 올리기 화면과 같다: 이미 보이면 그대로 둔다)
  void _showMessage(GlobalKey key) {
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

  // 이 휴대폰에서 이 글에 좋아요를 눌렀는지 정한다 (JM-127). 정하기 전에는 단추를 누를 수 없다
  Future<void> _loadLiked() async {
    final sending = LikedPosts.sending(widget.postId);
    if (sending != null) {
      // 1. 답을 기다리는 사이에 화면을 나갔다가 다시 열었다: 그 답을 기다린다 (두 번 보내지 않게)
      //    오르면 채운 하트와 서버가 센 수, 오르지 않았으면 다시 누를 수 있다
      final count = await sending;
      if (!mounted) {
        return;
      }
      setState(() {
        _liked = count != null;
        _likeCount = LikedPosts.largerCount(_likeCount, count);
      });
      return;
    }
    // 2. 아니면 휴대폰에 남긴 기록을 읽는다
    final liked = await LikedPosts.contains(widget.postId);
    if (!mounted) {
      return;
    }
    setState(() {
      _liked = liked;
    });
  }

  // 좋아요를 보낸다 (웹과 같은 API, 취소는 없다). 서버가 센 수와 채운 하트로 바꾼다 (JM-127)
  Future<void> _like() async {
    // 화면을 다시 그리기 전에 두 번 눌려도 한 번만 보낸다
    if (_liking) {
      return;
    }
    setState(() {
      _liking = true;
    });
    final int count;
    try {
      // 1. 서버에 알리고 올린 뒤의 수를 받는다 (그사이 다른 사람이 누른 것도 들어 있다). 오르면 휴대폰에 남는다
      count = await LikedPosts.send(widget.api, widget.postId);
    } catch (error) {
      if (!mounted) {
        return;
      }
      // 2. 오르지 않았으면 단추를 풀어 다시 누를 수 있게 하고 까닭을 알린다
      setState(() {
        _liking = false;
      });
      ScaffoldMessenger.of(context)
          .showSnackBar(SnackBar(content: Text(_likeFailText(error))));
      return;
    }
    // 3. 피드 카드의 숫자도 맞춘다 (답을 기다리는 사이에 이 화면을 나갔어도)
    //    좋아요가 오른 뒤의 일이라 위의 실패 안내와 섞이지 않게 try 밖에 둔다
    widget.onLiked?.call(count);
    if (!mounted) {
      return;
    }
    // 4. 채운 하트와 서버가 센 수. 그사이 새로 고쳐 받은 수가 더 크면 그 수를 둔다
    setState(() {
      _likeCount = LikedPosts.largerCount(_likeCount, count);
      _liked = true;
      _liking = false;
    });
  }

  // 좋아요가 오르지 않았을 때의 안내. 한 글에 몰렸을 때(429)는 웹과 같은 글이다
  String _likeFailText(Object error) {
    if (error is ApiException && error.tooMany) {
      return '지금은 이 글에 좋아요가 몰려 있어요. 잠시 후 다시 눌러 주세요.';
    } else if (error is ApiException && error.notFound) {
      return '없는 글이거나 지운 글이에요.';
    } else {
      return '좋아요를 보내지 못했어요. 잠시 뒤에 다시 눌러 주세요.';
    }
  }

  @override
  Widget build(BuildContext context) {
    // 위 막대에는 뒤로 가기 화살표만 둔다 (웹의 "← 목록")
    return Scaffold(appBar: AppBar(), body: _buildBody());
  }

  // 받는 중, 받지 못함, 글 가운데 하나
  Widget _buildBody() {
    // 칸(_post)을 지역 변수에 옮겨 두면, 아래 if에서 null을 걸러 낸 뒤로는 null이 아닌 값으로 쓸 수 있다
    final post = _post;
    final error = _error;
    if (post == null) {
      if (error is ApiException && error.notFound) {
        return const MessageView(text: '없는 글이거나 지운 글이에요.');
      } else if (error != null) {
        return MessageView(text: '글을 불러오지 못했어요.', onRetry: _retry);
      } else {
        return const Center(child: CircularProgressIndicator());
      }
    }
    final memo = post.memo;
    final analysis = post.analysis;
    final confirm = _confirmDraft;
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView(
        // 내용이 짧아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 1. 사진 (가린 사진은 안내 글)
          _photo(post),
          // 2. 닉네임 줄: 닉네임(굵게), 올린 시각, 끼니, 조회수 (나만 보기 글은 조회수 대신 "나만 보기", JM-140, 웹 상세와 같다)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Wrap(
              spacing: 8,
              runSpacing: 2,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text(
                  post.nickname,
                  style: const TextStyle(
                    fontSize: 14.4,
                    fontWeight: FontWeight.w700,
                    color: AppColors.text,
                  ),
                ),
                Text(
                  formatDetailTime(post.createdAt),
                  style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
                ),
                if (post.mealLabel != null) GrayTag(post.mealLabel!),
                if (post.privatePost)
                  const GrayTag('나만 보기')
                else
                  Text(
                    '조회 ${post.viewCount}',
                    style: const TextStyle(
                      fontSize: 14.4,
                      color: AppColors.gray,
                    ),
                  ),
              ],
            ),
          ),
          // 3. 메모 (있을 때만). 메모 수정 칸을 펼친 동안에는 숨긴다 (같은 글이 두 번 보이지 않게, 웹과 같다)
          // key: 메모가 생기거나 없어져 아래 칸들의 자리가 바뀌어도, 칸마다 같은 칸으로 찾게 한다 (댓글 칸과 같다)
          if (memo != null && memo.isNotEmpty && _openAction != PostAction.memo)
            Padding(
              key: const ValueKey('memo'),
              padding: const EdgeInsets.only(top: 4),
              child: Text(
                memo,
                style: const TextStyle(fontSize: 16, color: AppColors.text),
              ),
            ),
          // 3-1. "메모 수정", "글 삭제" (JM-135). 비밀번호로 고치는 글(비회원의 글)과 내 글(JM-136)에만
          //      내 글이면 비밀번호 칸이 없다 (mine, withPassword). 내 글이면 "끼니와 날짜", "공개 바꾸기"도 (JM-143)
          if (post.passwordPost || post.mine)
            PostActions(
              key: const ValueKey('post-actions'),
              open: _openAction,
              onToggle: _toggleAction,
              memoForm: MemoEditForm(
                draft: _memoDraft,
                onSubmit: _memoDraft.sending ? null : _saveMemo,
                mine: post.mine,
              ),
              deleteForm: CommentDeleteForm(
                draft: _deleteDraft,
                onSubmit: _deleteDraft.sending ? null : _deletePost,
                buttonText: _deleteDraft.sending ? '삭제하는 중…' : '삭제',
                withPassword: !post.mine,
              ),
              mealText: post.mine ? mealToggleText(post) : null,
              mealForm: post.mine
                  ? MealEditForm(
                      draft: _mealDraft,
                      onMeal: _pickMeal,
                      onDay: _pickMealDay,
                      onSubmit: _mealDraft.sending ? null : _saveMeal,
                    )
                  : null,
              visibilityForm: post.mine
                  ? VisibilityForm(
                      draft: _visibilityDraft,
                      privatePost: post.privatePost,
                      onSubmit: _visibilityDraft.sending
                          ? null
                          : _changeVisibility,
                    )
                  : null,
            ),
          // 4. AI 분석 결과 (분석 기록이 없는 옛날 글은 없다). 확정할 수 있는 글이면 그 아래에 확정 칸 (JM-135)
          if (analysis != null)
            AnalysisSection(
              key: const ValueKey('analysis'),
              analysis: analysis,
              photoHeld: post.photoHeld,
              waitedTooLong: _waitedTooLong,
              confirmForm: confirm == null
                  ? null
                  : ConfirmForm(
                      draft: confirm,
                      typedAllowed: analysis.typedAllowed,
                      onToggle: _toggleConfirm,
                      onPick: _pick,
                      onSubmit: confirm.sending ? null : _confirm,
                    ),
            ),
          // 5. 좋아요 단추 (웹처럼 분석 칸 아래). 이미 눌렀거나 보내는 중이면 누를 수 없다
          //    나만 보기 글에는 좋아요와 댓글이 없다 (JM-140, 웹 상세와 같다. 서버도 404로 답한다)
          if (!post.privatePost)
            LikeButton(
              count: _likeCount,
              liked: _liked == true,
              onPressed: _liked == false && !_liking ? _like : null,
            ),
          // 6. 댓글과 쓰기 칸 (JM-128, JM-129, 웹처럼 좋아요 단추 아래)
          // key: 위의 메모가 새로 생기거나 없어져 자리가 바뀌어도 쓰던 칸을 잃지 않고 같은 칸으로 찾게 한다
          if (!post.privatePost)
            CommentSection(
              key: const ValueKey('comments'),
              comments: _comments,
              totalCount: _commentTotal,
              failed: _commentsFailed,
              hasMore: _commentCursor != null,
              loadingMore: _loadingMoreComments,
              moreFailed: _moreCommentsFailed,
              onRetry: _retryComments,
              onMore: _loadMoreComments,
              onWrite: _writeComment,
              onReply: _writeReply,
              onDelete: _deleteComment,
              member: _seenToken != null,
            ),
        ],
      ),
    );
  }

  // 가린 사진이면 4:3 칸에 안내, 아니면 큰 사진. 여러 장이면 넘겨 보기 (JM-152, 웹 글 화면과 같다. 한 장인 글은 예전과 같다)
  Widget _photo(PostDetail post) {
    final path = post.imagePath;
    if (post.photoHeld || path == null) {
      return ClipRRect(
        borderRadius: BorderRadius.circular(8),
        child: const AspectRatio(
          aspectRatio: 4 / 3,
          child: HeldPhoto(
            fontSize: 16.8,
            padding: 12,
            background: AppColors.detailPhotoBack,
          ),
        ),
      );
    } else if (post.imagePaths.length > 1) {
      return DetailPhotoSlider(
        urls: [for (final each in post.imagePaths) widget.api.imageUrl(each)],
        headers: widget.api.photoHeaders(post.privatePost),
      );
    } else {
      return DetailPhoto(
        url: widget.api.imageUrl(path),
        headers: widget.api.photoHeaders(post.privatePost),
      );
    }
  }
}

// 좋아요 단추 (웹의 .like-button): 빈 하트와 "좋아요 N"을 테두리 안에 (JM-127)
// 누른 뒤에는 테두리와 글자가 빨갛고 하트가 채워진다 (웹의 .liked). 서버가 숫자를 보내지 않았으면 "좋아요"만 쓴다
class LikeButton extends StatelessWidget {
  const LikeButton({
    super.key,
    required this.count,
    required this.liked,
    required this.onPressed,
  });

  final int? count;
  final bool liked;
  // 누를 수 없으면 null (이미 눌렀거나, 보내는 중이거나, 누른 기록을 읽는 중)
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final color = liked ? AppColors.liked : AppColors.likeText;
    final value = count;
    final label = value == null ? '좋아요' : '좋아요 $value';
    // 단추는 글자만큼의 폭으로 왼쪽에 둔다 (웹과 같다)
    // 보이는 단추는 높이 약 38이라, 누르는 자리만 위아래로 5씩 넓혀 48로 한다 (플러터의 기본 단추와 같은 크기)
    // 위 띄움 15에 넓힌 5를 더하면 보이는 단추는 전처럼 분석 칸 아래 20에 있다
    return Padding(
      padding: const EdgeInsets.only(top: 15),
      child: Align(
        alignment: Alignment.centerLeft,
        // MergeSemantics: 하트, 글자, 누르기를 화면 읽기 프로그램에 한 덩어리로 알린다 ("좋아요 3, 단추")
        // selected: 누른 뒤에는 "선택됨"을 더 읽는다 (웹의 aria-pressed). enabled: 누를 수 없으면 흐린 단추로 읽는다 (웹의 disabled)
        child: MergeSemantics(
          child: Semantics(
            button: true,
            selected: liked,
            enabled: onPressed != null,
            // GestureDetector: 보이는 단추 밖의 넓힌 자리를 누른 것도 받는다 (opaque: 아무것도 그리지 않은 자리도 받는다)
            // 보이는 단추 안을 누르면 안쪽의 InkWell이 먼저 받아 물결을 그린다
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: onPressed,
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                // 48 높이의 가운데에 보이는 단추를 둔다. widthFactor 1: 폭은 단추만큼 (줄 끝까지 넓히지 않는다)
                child: Align(
                  alignment: Alignment.centerLeft,
                  widthFactor: 1,
                  child: Material(
                    color: Colors.white,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(8),
                      side: BorderSide(
                        color: liked ? AppColors.liked : AppColors.likeBorder,
                      ),
                    ),
                    clipBehavior: Clip.antiAlias,
                    // InkWell: 누르면 물결이 퍼지는 단추 바탕. onTap이 null이면 누를 수 없다
                    child: InkWell(
                      onTap: onPressed,
                      child: Padding(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 16,
                          vertical: 8,
                        ),
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Icon(
                              liked ? Icons.favorite : Icons.favorite_border,
                              size: 18,
                              color: liked ? AppColors.liked : AppColors.hint,
                            ),
                            const SizedBox(width: 6),
                            // Flexible: 글자를 아주 크게 키워 줄에 다 들어가지 않으면 넘치지 않고 줄을 바꾼다
                            Flexible(
                              child: Text(
                                label,
                                style: TextStyle(fontSize: 15.2, color: color),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

// 분석 상태에 따라: 끝난 글은 합계 줄, 음식 표, 설명. 나머지는 안내 한 줄 (웹의 분석 칸과 같은 글)
class AnalysisSection extends StatelessWidget {
  const AnalysisSection({
    super.key,
    required this.analysis,
    required this.photoHeld,
    this.waitedTooLong = false,
    this.confirmForm,
  });

  final Analysis analysis;
  // 사진을 가린 글인지 (음식이 아니라고 본 글에 운영자 확인 안내를 더한다)
  final bool photoHeld;
  // 분석 중인 글을 60초 동안 물어도 끝나지 않았는지 (JM-130). 안내를 웹처럼 "오래 걸리고 있어요"로 바꾼다
  final bool waitedTooLong;
  // 분석이 끝난 글의 맨 아래에 둘 확정 칸 (JM-135, 웹처럼 안내 글 아래). 확정할 수 없는 글은 null
  final Widget? confirmForm;

  @override
  Widget build(BuildContext context) {
    // 위에 선을 긋고 사이를 띄운다 (웹의 .analysis)
    return Container(
      margin: const EdgeInsets.only(top: 24),
      padding: const EdgeInsets.only(top: 16),
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: _children(context),
      ),
    );
  }

  // 분석 상태마다 보일 것: DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED, 그리고 나머지(PENDING)
  List<Widget> _children(BuildContext context) {
    if (analysis.status == 'DONE') {
      return _done(context);
    } else if (analysis.status == 'NOT_FOOD') {
      return [
        const _Plain('사진에서 음식을 찾지 못했어요.'),
        if (photoHeld) Hint(keepWords('관리자가 확인한 뒤에 사진을 보여 드리거나 글을 지워요.')),
      ];
    } else if (analysis.status == 'FAILED') {
      return [const _Plain('칼로리 분석에 실패했어요.')];
    } else if (analysis.status == 'LIMIT_EXCEEDED') {
      return [const _Plain('오늘 분석 횟수가 다 차서 이 사진은 칼로리를 분석하지 못했어요.')];
    } else if (waitedTooLong) {
      // 60초를 물어도 끝나지 않았다 (웹: "잠시 후 새로고침해 주세요." 앱은 당겨서 새로 고친다)
      return [const _Plain('분석이 오래 걸리고 있어요. 잠시 후 화면을 아래로 당겨 새로 고쳐 주세요.')];
    } else {
      // 2초마다 끝났는지 묻는 중이다. 끝나면 결과가 바로 나온다 (JM-130)
      return [const _Plain('칼로리를 분석하고 있어요…')];
    }
  }

  // 합계 줄, 음식 표, AI의 설명과 확신 정도, 안내
  List<Widget> _done(BuildContext context) {
    final comment = analysis.comment;
    final confidence = analysis.confidenceLabel;
    // 아주 좁은 화면(350 이하)은 합계 줄의 글자를 줄인다 (웹과 같은 기준)
    final narrow = MediaQuery.sizeOf(context).width <= 350;
    return [
      // 1. 합계 줄: AI 줄과, "내가 보고 확정"으로 올린 글이면 REAL 줄
      NutritionTable(analysis: analysis, narrow: narrow),
      // 2. 음식 표
      FoodTable(foods: analysis.foods),
      // 3. AI의 설명과 확신 정도, REAL 안내, 면책 안내 (웹과 같은 글)
      if (comment != null && comment.isNotEmpty) Hint(comment),
      if (confidence != null) Hint('AI의 확신 정도: $confidence'),
      if (analysis.userMode)
        Hint(
          analysis.confirmed
              ? 'REAL은 사진을 올린 사람이 확정한 값이에요.'
              : 'REAL은 사진을 올린 사람이 확정하면 나와요.',
        ),
      const Hint('AI 추정치이며 실제와 다를 수 있습니다. 의료나 영양 상담을 대신하지 않습니다.'),
      // 4. 확정 칸 (JM-135)
      ?confirmForm,
    ];
  }
}

// 분석 칸의 안내 한 줄
class _Plain extends StatelessWidget {
  const _Plain(this.text);

  final String text;

  @override
  Widget build(BuildContext context) {
    return Text(
      text,
      style: const TextStyle(fontSize: 16, color: AppColors.text),
    );
  }
}

// 칼로리 | 탄 n | 단 n | 지 n | 꼬리표 (웹의 .nut 격자와 같다)
// AI 줄과 REAL 줄을 한 표에 넣어 위아래 열을 맞춘다 (칼로리는 칼로리끼리, 탄수화물은 탄수화물끼리)
// 확정한 글의 AI 줄은 흐리게 두고, 아직 확정하지 않은 글의 REAL 줄에는 값 대신 "확정 전"을 둔다
class NutritionTable extends StatelessWidget {
  const NutritionTable({
    super.key,
    required this.analysis,
    required this.narrow,
  });

  final Analysis analysis;
  // 아주 좁은 화면이면 글자를 줄인다
  final bool narrow;

  @override
  Widget build(BuildContext context) {
    final rows = <TableRow>[];
    final aiTotals = analysis.aiTotals;
    final confirmedTotals = analysis.confirmedTotals;
    // 1. AI 줄 (확정한 글이면 흐리게)
    if (aiTotals != null) {
      rows.add(_row(aiTotals, faded: analysis.confirmed, tag: const Tag.ai()));
    }
    // 2. REAL 줄: "내가 보고 확정"으로 올린 글에만
    if (analysis.userMode) {
      if (confirmedTotals != null) {
        rows.add(_row(confirmedTotals, faded: false, tag: const Tag.real()));
      } else {
        rows.add(_waitRow());
      }
    }
    // 칼로리부터 지방 숫자까지 일곱 칸은 내용만큼, 꼬리표 칸이 남는 폭을 다 가져가 줄 끝에 붙는다
    return Table(
      columnWidths: const {
        0: IntrinsicColumnWidth(),
        1: IntrinsicColumnWidth(),
        2: IntrinsicColumnWidth(),
        3: IntrinsicColumnWidth(),
        4: IntrinsicColumnWidth(),
        5: IntrinsicColumnWidth(),
        6: IntrinsicColumnWidth(),
        7: FlexColumnWidth(),
      },
      defaultVerticalAlignment: TableCellVerticalAlignment.baseline,
      textBaseline: TextBaseline.alphabetic,
      children: rows,
    );
  }

  // 칼로리(굵게, 오른쪽 맞춤), 탄 n g, 단 n g, 지 n g, 꼬리표
  TableRow _row(Totals totals, {required bool faded, required Tag tag}) {
    final color = faded ? AppColors.faded : AppColors.text;
    final subColor = faded ? AppColors.faded : AppColors.gray;
    final numberSize = narrow ? 20.0 : 24.0;
    final unitSize = narrow ? 12.0 : 13.6;
    final labelSize = narrow ? 12.8 : 14.4;
    return TableRow(
      children: [
        _cell(
          Align(
            alignment: Alignment.centerRight,
            child: Text.rich(
              TextSpan(
                children: [
                  TextSpan(
                    text: _number(totals.kcal),
                    style: TextStyle(
                      fontSize: numberSize,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  TextSpan(
                    text: ' kcal',
                    style: TextStyle(
                      fontSize: unitSize,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ],
              ),
              style: TextStyle(color: color, fontFeatures: tabularFigures),
            ),
          ),
        ),
        _label('탄', '탄수화물', labelSize, subColor),
        _amount(totals.carbsG, ',', labelSize, subColor),
        _label('단', '단백질', labelSize, subColor),
        _amount(totals.proteinG, ',', labelSize, subColor),
        _label('지', '지방', labelSize, subColor),
        _amount(totals.fatG, '', labelSize, subColor),
        _cell(Align(alignment: Alignment.centerRight, child: tag)),
      ],
    );
  }

  // 아직 확정하지 않은 글: 값 자리에는 "확정 전"만 두고, 줄 끝에 REAL 꼬리표
  TableRow _waitRow() {
    return TableRow(
      children: [
        _cell(const Align(alignment: Alignment.centerLeft, child: Tag.wait())),
        for (var i = 0; i < 6; i++) const SizedBox(),
        _cell(const Align(alignment: Alignment.centerRight, child: Tag.real())),
      ],
    );
  }

  // "탄", "단", "지"는 한 줄에 넣으려고 줄인 말이라, 화면 읽기 프로그램에는 풀어 쓴 말을 읽어 준다 (웹과 같다)
  Widget _label(String short, String full, double size, Color color) {
    return _cell(
      Padding(
        padding: const EdgeInsets.only(left: 12),
        child: Semantics(
          label: full,
          child: ExcludeSemantics(
            child: Text(
              short,
              style: TextStyle(fontSize: size, color: color),
            ),
          ),
        ),
      ),
    );
  }

  // 반올림한 숫자와 g, 뒤에 쉼표 (지방 뒤에는 없다). 오른쪽 맞춤
  Widget _amount(double? grams, String after, double size, Color color) {
    return _cell(
      Padding(
        padding: const EdgeInsets.only(left: 4),
        child: Align(
          alignment: Alignment.centerRight,
          child: Text(
            '${_number(grams)}g$after',
            style: TextStyle(
              fontSize: size,
              color: color,
              fontFeatures: tabularFigures,
            ),
          ),
        ),
      ),
    );
  }

  // 줄 사이를 6만큼 띄운다
  Widget _cell(Widget child) {
    return Padding(padding: const EdgeInsets.only(bottom: 6), child: child);
  }

  // 값이 빠졌으면 "-"
  String _number(double? value) {
    if (value == null) {
      return '-';
    } else {
      return formatNumber(value);
    }
  }
}

// 음식 | 양 | 칼로리 (웹의 음식 표와 같다)
// 음식마다 AI의 줄을 두고, 확정한 글에서 바꾸거나 뺀 음식은 AI의 줄을 흐리게 하고 바로 아래에 REAL 줄을 둔다
// 그대로 둔 음식은 한 줄에 "✓ AI와 같음"을 붙인다
class FoodTable extends StatelessWidget {
  const FoodTable({super.key, required this.foods});

  final List<FoodRow> foods;

  static const TextStyle _textStyle = TextStyle(
    fontSize: 14.4,
    color: AppColors.text,
    fontFeatures: tabularFigures,
  );
  static const TextStyle _fadedStyle = TextStyle(
    fontSize: 14.4,
    color: AppColors.faded,
    fontFeatures: tabularFigures,
  );
  static const BoxDecoration _lineBelow = BoxDecoration(
    border: Border(bottom: BorderSide(color: AppColors.line)),
  );

  @override
  Widget build(BuildContext context) {
    final rows = <TableRow>[
      // 1. 머리 줄
      TableRow(
        decoration: _lineBelow,
        children: [
          _cell(const Text('음식', style: _headStyle)),
          _cell(const Text('양', style: _headStyle), right: true),
          _cell(const Text('칼로리', style: _headStyle), right: true),
        ],
      ),
    ];
    // 2. 음식마다 AI의 줄과, 바꾸거나 뺐으면 REAL 줄
    for (final food in foods) {
      final replaced = food.change == 'CHANGED' || food.change == 'REMOVED';
      rows.add(_aiRow(food, replaced));
      final confirmed = food.confirmed;
      if (food.change == 'CHANGED' && confirmed != null) {
        rows.add(_changedRow(confirmed));
      } else if (food.change == 'REMOVED') {
        rows.add(_removedRow());
      }
    }
    return Padding(
      padding: const EdgeInsets.only(top: 12, bottom: 8),
      child: Table(
        columnWidths: const {
          0: FlexColumnWidth(),
          1: IntrinsicColumnWidth(),
          2: IntrinsicColumnWidth(),
        },
        defaultVerticalAlignment: TableCellVerticalAlignment.middle,
        children: rows,
      ),
    );
  }

  static const TextStyle _headStyle = TextStyle(
    fontSize: 14.4,
    fontWeight: FontWeight.w700,
    color: AppColors.text,
  );

  // 바꾸거나 뺀 음식이면 흐리게, 아래 줄과 붙도록 선과 아래 띄움을 없앤다
  TableRow _aiRow(FoodRow food, bool replaced) {
    final style = replaced ? _fadedStyle : _textStyle;
    return TableRow(
      decoration: replaced ? null : _lineBelow,
      children: [
        _cell(
          Text.rich(
            TextSpan(
              children: [
                TextSpan(text: food.ai.name),
                if (food.change == 'SAME')
                  const TextSpan(
                    text: ' ✓ AI와 같음',
                    style: TextStyle(fontSize: 12, color: AppColors.green),
                  ),
              ],
            ),
            style: style,
          ),
          padBottom: !replaced,
        ),
        _cell(
          Text('${formatNumber(food.ai.amountG)}g', style: style),
          right: true,
          padBottom: !replaced,
        ),
        _cell(
          Text('${formatNumber(food.ai.kcal)} kcal', style: style),
          right: true,
          padBottom: !replaced,
        ),
      ],
    );
  }

  // REAL 꼬리표와 확정한 음식, 양, 칼로리
  TableRow _changedRow(FoodItem confirmed) {
    return TableRow(
      decoration: _lineBelow,
      children: [
        _cell(_realName(confirmed.name)),
        _cell(
          Text('${formatNumber(confirmed.amountG)}g', style: _textStyle),
          right: true,
        ),
        _cell(
          Text('${formatNumber(confirmed.kcal)} kcal', style: _textStyle),
          right: true,
        ),
      ],
    );
  }

  // "이 음식 아님 (뺌)"과 0 kcal
  TableRow _removedRow() {
    return TableRow(
      decoration: _lineBelow,
      children: [
        _cell(_realName('이 음식 아님 (뺌)')),
        _cell(const SizedBox(), right: true),
        _cell(const Text('0 kcal', style: _textStyle), right: true),
      ],
    );
  }

  // 꼬리표를 글자 줄 안에 넣는다
  Widget _realName(String name) {
    return Text.rich(
      TextSpan(
        children: [
          const WidgetSpan(
            alignment: PlaceholderAlignment.middle,
            child: Tag.real(),
          ),
          TextSpan(text: ' $name'),
        ],
      ),
      style: _textStyle,
    );
  }

  // 위아래 6, 양옆 4만큼 띄운다 (웹의 표 칸과 같다). right: 오른쪽 맞춤 (양과 칼로리), padBottom: false면 아래 띄움을 없앤다
  Widget _cell(Widget child, {bool right = false, bool padBottom = true}) {
    return Padding(
      padding: EdgeInsets.fromLTRB(4, 6, 4, padBottom ? 6 : 0),
      child: Align(
        alignment: right ? Alignment.centerRight : Alignment.centerLeft,
        child: child,
      ),
    );
  }
}
