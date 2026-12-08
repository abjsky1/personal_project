import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_section.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'liked_posts.dart';
import 'models.dart';
import 'styles.dart';

// 글 하나의 사진, 닉네임, 올린 시각, 조회수, 메모, AI 분석 결과, 좋아요 단추, 댓글과 댓글 쓰기
// (JM-90, JM-127, JM-128, JM-129, 기획서 19.1절)
// 웹 글 상세(posts/detail.jsp)의 휴대폰 모양을 따른다. 처음 열 때 한 번 앱 조회 기록을 보낸다 (기획서 19.3절)
// 분석 중인 글이면 웹처럼 2초마다 분석이 끝났는지 묻고, 끝나면 글을 다시 받아 결과를 보인다 (JM-130)
class PostDetailPage extends StatefulWidget {
  const PostDetailPage({
    super.key,
    required this.api,
    required this.postId,
    this.recordView = true,
    this.onLiked,
    this.onCommentCount,
    this.onLoaded,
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
  final ValueChanged<PostDetail>? onLoaded;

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

  @override
  void initState() {
    super.initState();
    // 글과 댓글을 함께 받기 시작한다 (댓글은 글 아래에 있어서, 글을 기다리지 않고 바로 부른다)
    _load();
    _loadLiked();
    _loadComments();
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    super.dispose();
  }

  // 글을 받아 그린다. 처음 받았을 때만 앱 조회 기록을 보낸다. 받았으면 true
  Future<bool> _load() async {
    try {
      // 1. 글을 받는다
      final post = await widget.api.fetchPost(widget.postId);
      // 그사이 화면을 나갔으면 그릴 곳이 없다 (받기는 했으니 true)
      if (!mounted) {
        return true;
      }
      setState(() {
        _post = post;
        _error = null;
        _likeCount = LikedPosts.largerCount(_likeCount, post.likeCount);
      });
      widget.onLoaded?.call(post);
      // 2. 처음 받았으면 앱 조회 기록을 보낸다. 기다리지 않는다 (실패해도 화면과 상관없다)
      //    방금 올린 글이면 보내지 않는다 (recordView)
      if (!_viewSent) {
        _viewSent = true;
        if (widget.recordView) {
          widget.api.sendAppView(widget.postId);
        }
      }
      // 3. 분석 중이면 끝났는지 묻기 시작한다. 끝난 글이면 묻던 것을 멈춘다 (JM-130)
      _watchAnalysis(post);
      return true;
    } catch (error) {
      // 3. 처음 받지 못했으면 안내 화면. 보던 글이 있으면(당겨서 새로 고치다 실패) 그대로 둔다 (알리는 것은 _refresh)
      if (mounted && _post == null) {
        setState(() {
          _error = error;
        });
      }
      return false;
    }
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
      if (error is ApiException && error.notFound) {
        _polling = false;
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

  // 위에서 당기면 글과 댓글 첫 쪽을 함께 다시 받는다 (JM-128)
  // 하나라도 받지 못하면 보던 것을 그대로 두고 한 번만 알린다
  Future<void> _refresh() async {
    final results = await Future.wait([_load(), _loadComments()]);
    if (!mounted || !results.contains(false)) {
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
  Future<void> _deleteComment(int commentId, String password) async {
    await widget.api.deleteComment(widget.postId, commentId, password);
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
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView(
        // 내용이 짧아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 1. 사진 (가린 사진은 안내 글)
          _photo(post),
          // 2. 닉네임 줄: 닉네임(굵게), 올린 시각, 조회수
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Wrap(
              spacing: 8,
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
                Text(
                  '조회 ${post.viewCount}',
                  style: const TextStyle(fontSize: 14.4, color: AppColors.gray),
                ),
              ],
            ),
          ),
          // 3. 메모 (있을 때만)
          if (memo != null && memo.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(top: 4),
              child: Text(
                memo,
                style: const TextStyle(fontSize: 16, color: AppColors.text),
              ),
            ),
          // 4. AI 분석 결과 (분석 기록이 없는 옛날 글은 없다)
          if (analysis != null)
            AnalysisSection(
              analysis: analysis,
              photoHeld: post.photoHeld,
              waitedTooLong: _waitedTooLong,
            ),
          // 5. 좋아요 단추 (웹처럼 분석 칸 아래). 이미 눌렀거나 보내는 중이면 누를 수 없다
          LikeButton(
            count: _likeCount,
            liked: _liked == true,
            onPressed: _liked == false && !_liking ? _like : null,
          ),
          // 6. 댓글과 쓰기 칸 (JM-128, JM-129, 웹처럼 좋아요 단추 아래)
          // key: 위의 메모가 새로 생기거나 없어져 자리가 바뀌어도 쓰던 칸을 잃지 않고 같은 칸으로 찾게 한다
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
          ),
        ],
      ),
    );
  }

  // 가린 사진이면 4:3 칸에 안내, 아니면 큰 사진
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
    } else {
      return DetailPhoto(url: widget.api.imageUrl(path));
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
  });

  final Analysis analysis;
  // 사진을 가린 글인지 (음식이 아니라고 본 글에 운영자 확인 안내를 더한다)
  final bool photoHeld;
  // 분석 중인 글을 60초 동안 물어도 끝나지 않았는지 (JM-130). 안내를 웹처럼 "오래 걸리고 있어요"로 바꾼다
  final bool waitedTooLong;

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
