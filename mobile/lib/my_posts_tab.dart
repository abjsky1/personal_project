import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'common_widgets.dart';
import 'feed_page.dart';
import 'models.dart';
import 'post_detail_page.dart';
import 'styles.dart';

// 마이페이지의 내 글 (JM-140): 내가 올린 글(나만 보기 글도)을 피드와 같은 카드로 세 장씩, 최신순으로 보여 준다
// 웹 마이페이지의 내 글(member/my-posts.jsp)과 같은 글이다. 웹은 쪽 번호로 넘기고, 앱은 피드처럼 내리면 다음 쪽을 받는다
// 카드를 누르면 글 상세. 상세에서 좋아요, 댓글, 분석이 바뀌거나 글을 지우면 카드도 맞춘다 (피드와 같은 규칙)
class MyPostsTab extends StatefulWidget {
  const MyPostsTab({super.key, required this.api, required this.active});

  final ApiClient api;
  // 이 탭이 보이는지: 아래 탭 막대의 마이페이지 탭이 보이고, 마이페이지 안에서 내 글 탭을 골랐을 때 (JM-140 PR 전 검토)
  // 다시 보일 때마다 1쪽을 조용히 받아 합친다 (그사이 올린 글이 맨 위에 오고, 내 기록에서 지운 글이 빠지게)
  final bool active;

  @override
  State<MyPostsTab> createState() => _MyPostsTabState();
}

// AutomaticKeepAliveClientMixin: 마이페이지의 다른 탭(내 기록, 계정)을 보는 동안에도 받은 글과 내린 자리를 남긴다
class _MyPostsTabState extends State<MyPostsTab>
    with AutomaticKeepAliveClientMixin {
  // 화면에 보이는 글 (받은 순서 = 최신순)
  final List<FeedPost> _posts = [];
  // 이미 받은 글 번호. 다음 쪽을 받기 전에 새 글을 올리면 같은 글이 다음 쪽에 또 와서 걸러 낸다 (피드와 같다)
  final Set<int> _knownIds = {};
  // 상세에서 지웠거나 없어진 것을 안 글 번호. 지우기 전에 보낸 요청의 답이 늦게 와도 그 카드를 다시 넣지 않는다
  final Set<int> _goneIds = {};
  // 다음에 받을 쪽 번호
  int _nextPage = 1;
  // 받아 둔 글이 빠졌는지. 뒤의 글이 한 칸씩 당겨지므로 다음에는 마지막으로 받은 쪽부터 다시 받는다 (피드의 _stepBack과 같다)
  bool _stepBack = false;
  // 다음 쪽을 받는 중인지 (같은 쪽을 두 번 받지 않게)
  bool _loading = false;
  // 1쪽부터 다시 받는 중인지 (그동안 다음 쪽은 받지 않는다)
  bool _refreshing = false;
  // 빈 목록을 받아서 더 받을 글이 없는지
  bool _ended = false;
  // 마지막으로 다음 쪽을 받다가 난 오류
  Object? _error;
  // 다시 받을 때마다 1씩 오르는 번호. 그 전에 보낸 요청의 답이 늦게 오면 번호가 달라서 버린다
  int _generation = 0;
  // 목록이 얼마나 내려갔는지 알려 준다. 끝에 가까워지면 다음 쪽을 받는다
  final ScrollController _scroll = ScrollController();

  @override
  bool get wantKeepAlive => true;

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_loadMoreIfNeeded);
    widget.api.changedPost.addListener(_onPostChanged);
    _loadMore();
  }

  // 다른 탭에 갔다가 이 탭으로 돌아왔으면 1쪽을 조용히 받아 합친다 (받지 못해도 알리지 않고 보던 목록을 둔다)
  @override
  void didUpdateWidget(MyPostsTab oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.active && !oldWidget.active) {
      _refresh(quiet: true);
    }
  }

  @override
  void dispose() {
    widget.api.changedPost.removeListener(_onPostChanged);
    _scroll.dispose();
    super.dispose();
  }

  // 아래에 남은 길이가 800보다 짧으면 다음 쪽을 받는다 (오류가 난 뒤에는 [다시 시도]를 누를 때까지 받지 않는다)
  void _loadMoreIfNeeded() {
    if (_error != null || !_scroll.hasClients) {
      return;
    }
    if (_scroll.position.extentAfter < 800) {
      _loadMore();
    }
  }

  // 다음 쪽을 받아 이미 받은 글을 빼고 뒤에 붙인다
  Future<void> _loadMore() async {
    if (_loading || _refreshing || _ended) {
      return;
    }
    final generation = _generation;
    // 받아 둔 글이 빠졌으면 마지막으로 받은 쪽부터 다시 받는다 (_removePost)
    final stepBack = _stepBack && _nextPage > 1;
    final pageNumber = stepBack ? _nextPage - 1 : _nextPage;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      // 1. 다음 쪽을 받는다
      final page = await widget.api.fetchMyPosts(pageNumber);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        // 2. 빈 목록이면 마지막 쪽을 지났다
        if (page.posts.isEmpty) {
          _ended = true;
        }
        // 3. 처음 보는 글만 뒤에 붙인다
        _addNew(page.posts);
        _nextPage = pageNumber + 1;
        if (stepBack) {
          _stepBack = false;
        }
        _loading = false;
      });
      // 4. 받은 글이 화면을 다 채우지 못했으면 다음 쪽을 더 받는다 (다 그린 뒤에 남은 길이를 본다)
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
    } catch (error) {
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _error = error;
        _loading = false;
      });
    }
  }

  // 1쪽을 다시 받는다. 위에서 당겼으면 1쪽으로 목록을 바꾸고, 이 탭으로 돌아왔으면(quiet) 1쪽을 지금 목록에 합친다
  // 받지 못하면 보던 목록을 그대로 둔다. 당겼을 때만 알린다 (quiet가 아니고 이 탭이 보일 때)
  Future<void> _refresh({bool quiet = false}) async {
    _generation++;
    final generation = _generation;
    // 받는 중이던 다음 쪽의 답은 번호가 달라져 버려지므로, 받는 중 표시를 여기서 내린다
    setState(() {
      _refreshing = true;
      _loading = false;
    });
    try {
      final page = await widget.api.fetchMyPosts(1);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        if (quiet && page.totalPages > 1 && _posts.isNotEmpty) {
          _mergeFirstPage(page.posts);
        } else {
          _posts.clear();
          _knownIds.clear();
          _addNew(page.posts);
          _nextPage = 2;
          _stepBack = false;
          _ended = page.posts.isEmpty;
          _error = null;
        }
        _refreshing = false;
      });
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
    } catch (error) {
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _refreshing = false;
      });
      // 새로 고치는 동안 버린 다음 쪽이 있으면 다시 받는다 (목록이 짧아 내릴 수 없을 때 멈춰 있지 않게)
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
      // 로그인이 끝났으면 마이페이지가 로그인 칸으로 바뀌며 알린다
      if (!quiet && !loginEnded(error) && widget.active) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
        );
      }
    }
  }

  // 조용히 다시 받은 1쪽을 지금 목록에 합친다 (setState 안에서 부른다. 받아 둔 글이 있고 글이 한 쪽을 넘을 때, JM-140 PR 전 검토)
  // 목록은 번호가 큰 글부터라 1쪽은 가장 새 글 24개다: 1쪽의 글은 새 값으로 바꾸고, 그사이 올린 글은 맨 위에 온다.
  // 1쪽의 가장 오래된 글보다 새 글인데 1쪽에 없는 것은 지운 글이라 뺀다. 그보다 오래된 글(더 받아 둔 쪽)은 그대로 둔다.
  // 전에는 1쪽으로 바꿔서, 멀리 내려 보던 사람이 다른 탭에 다녀오면 받아 둔 쪽을 잃고 1쪽 끝으로 돌아갔다
  void _mergeFirstPage(List<FeedPost> firstPage) {
    // 1. 1쪽의 글 (상세가 없어진 것을 안 글은 빼고)
    final fresh = <FeedPost>[];
    final freshIds = <int>{};
    for (final post in firstPage) {
      if (!_goneIds.contains(post.id)) {
        fresh.add(post);
        freshIds.add(post.id);
      }
    }
    if (fresh.isEmpty) {
      return;
    }
    // 2. 지금 목록에서 1쪽보다 오래된 글만 남긴다
    final oldest = fresh.last.id;
    final older = <FeedPost>[];
    for (final post in _posts) {
      if (post.id < oldest && !freshIds.contains(post.id)) {
        older.add(post);
      }
    }
    // 3. 1쪽 뒤에 오래된 글을 붙인다
    _posts.clear();
    _posts.addAll(fresh);
    _posts.addAll(older);
    _knownIds.clear();
    for (final post in _posts) {
      _knownIds.add(post.id);
    }
    // 4. 다음에는 마지막으로 받은 쪽부터 다시 받는다 (다 받았으면 받을 쪽이 없다)
    //    그사이 지운 글이 있으면 서버의 쪽이 앞으로 당겨져서, 다음 쪽만 받으면 쪽 경계의 글을 건너뛴다 (_removePost와 같다).
    //    1쪽보다 오래된 글을 지운 것은 여기서 알 수 없어서 늘 한 쪽 물러선다 (겹친 글은 _addNew가 건너뛴다)
    if (!_ended) {
      _stepBack = true;
    }
  }

  // 이미 받은 번호의 글과 지운 글은 건너뛴다
  void _addNew(List<FeedPost> posts) {
    for (final post in posts) {
      if (!_goneIds.contains(post.id) && _knownIds.add(post.id)) {
        _posts.add(post);
      }
    }
  }

  // 오류를 지우고 다음 쪽을 다시 받는다
  void _retry() {
    setState(() {
      _error = null;
    });
    _loadMore();
  }

  // 글 상세를 연다. 상세에서 바뀐 좋아요, 댓글 수, 분석을 카드에 맞추고, 글이 없어지면 카드를 뺀다 (피드와 같다)
  void _open(FeedPost post) {
    final id = post.id;
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (context) => PostDetailPage(
          api: widget.api,
          postId: id,
          onLiked: (count) => _setLikeCount(id, count),
          onCommentCount: (count) =>
              _replace(id, (card) => card.withCommentCount(count)),
          onLoaded: (detail) => _setAnalysis(id, detail),
          onGone: () => _removePost(id),
        ),
      ),
    );
  }

  // 받아 둔 글 가운데 그 번호의 카드를 바꾼다 (그 글이 목록에 없으면 그대로 둔다)
  void _replace(int id, FeedPost Function(FeedPost card) change) {
    if (!mounted) {
      return;
    }
    final index = _posts.indexWhere((card) => card.id == id);
    if (index < 0) {
      return;
    }
    setState(() {
      _posts[index] = change(_posts[index]);
    });
  }

  // 좋아요는 취소가 없어서 수가 줄지 않는다. 그사이 새로 고친 목록에 더 큰 수가 왔으면 그 수를 둔다 (피드와 같다)
  void _setLikeCount(int id, int count) {
    final index = _posts.indexWhere((card) => card.id == id);
    final shown = index < 0 ? null : _posts[index].likeCount;
    if (shown != null && shown >= count) {
      return;
    }
    _replace(id, (card) => card.withLikeCount(count));
  }

  // 상세가 받은 글로 카드의 분석 상태, 칼로리, 사진 가림을 맞춘다. 끼니와 나만 보기도 (JM-143, 글 화면에서 바꿨을 때)
  // 끝난 카드를 늦게 온 "분석 중"으로 되돌리지 않는다 (그사이 새로 고친 목록이 더 새 값이다, 피드와 같다)
  void _setAnalysis(int id, PostDetail detail) {
    final index = _posts.indexWhere((card) => card.id == id);
    if (index < 0) {
      return;
    }
    final shown = _posts[index];
    if (detail.analysis?.status == 'PENDING' &&
        shown.analysisStatus != null &&
        shown.analysisStatus != 'PENDING') {
      return;
    }
    _replace(id, (card) => card.withAnalysisOf(detail));
  }

  // 다른 탭(피드)에서 연 글 화면이 끼니나 공개를 바꿨으면 내 글의 카드도 맞춘다 (JM-143, ApiClient.changedPost)
  // 이 탭이 연 글 화면이 바꿨을 때도 불리지만, 그때는 onLoaded로 이미 맞춰서 같은 값으로 한 번 더 바꿀 뿐이다
  void _onPostChanged() {
    final post = widget.api.changedPost.value;
    if (post != null) {
      _setAnalysis(post.id, post);
    }
  }

  // 그 번호의 카드를 뺀다: 상세에서 지웠거나, 상세가 받아 보니 없는 글이었다
  void _removePost(int id) {
    if (!mounted) {
      return;
    }
    _goneIds.add(id);
    final index = _posts.indexWhere((post) => post.id == id);
    if (index < 0) {
      return;
    }
    setState(() {
      _posts.removeAt(index);
      // 뒤의 글이 한 칸씩 당겨졌으니 다음에는 마지막으로 받은 쪽부터 다시 받는다 (다 받았으면 받을 쪽이 없다)
      if (!_ended) {
        _stepBack = true;
      }
    });
    // 목록이 짧아져 화면을 다 채우지 못하면 다음 쪽을 받는다
    WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    // 세 장씩 놓을 때의 줄 수 (올림)
    final rowCount = (_posts.length + 2) ~/ 3;
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView.builder(
        controller: _scroll,
        // 글이 적어 화면이 차지 않아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        // 카드 줄들과 맨 아래 칸
        itemCount: rowCount + 1,
        itemBuilder: (context, index) {
          if (index == rowCount) {
            return _buildFooter();
          } else {
            return _buildRow(index);
          }
        },
      ),
    );
  }

  // row번째 줄의 카드 세 장. 마지막 줄이 세 장이 안 되면 빈칸을 남겨 칸 폭을 맞춘다 (피드와 같다)
  Widget _buildRow(int row) {
    final cells = <Widget>[];
    for (var column = 0; column < 3; column++) {
      final index = row * 3 + column;
      if (column > 0) {
        cells.add(const SizedBox(width: 8));
      }
      if (index < _posts.length) {
        final post = _posts[index];
        cells.add(
          Expanded(
            child: FeedCard(
              post: post,
              api: widget.api,
              onTap: () => _open(post),
            ),
          ),
        );
      } else {
        cells.add(const Expanded(child: SizedBox()));
      }
    }
    return Padding(
      padding: const EdgeInsets.only(bottom: 14),
      child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: cells),
    );
  }

  // 받는 중이면 도는 표시, 받지 못했으면 [다시 시도], 글이 없으면 안내 (웹과 같은 글), 끝까지 받았으면 끝 표시
  Widget _buildFooter() {
    if (_posts.isEmpty && _error == null && !_ended) {
      return const Padding(
        padding: EdgeInsets.only(top: 120),
        child: Center(child: CircularProgressIndicator()),
      );
    } else if (_posts.isEmpty && _error != null) {
      return Padding(
        padding: const EdgeInsets.only(top: 80),
        child: MessageView(text: '내 글을 불러오지 못했어요.', onRetry: _retry),
      );
    } else if (_loading) {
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
    } else if (_error != null) {
      return Column(
        children: [
          const Text(
            '더 불러오지 못했어요.',
            style: TextStyle(fontSize: 13.6, color: AppColors.gray),
          ),
          TextButton(onPressed: _retry, child: const Text('다시 시도')),
        ],
      );
    } else if (_ended && _posts.isEmpty) {
      return const Padding(
        padding: EdgeInsets.only(top: 80),
        child: Center(
          child: Text(
            '아직 올린 사진이 없어요.\n로그인한 채 올린 사진이 여기에 모여요.',
            textAlign: TextAlign.center,
            style: TextStyle(fontSize: 15, color: AppColors.gray),
          ),
        ),
      );
    } else if (_ended) {
      return const Padding(
        padding: EdgeInsets.all(16),
        child: Center(
          child: Text(
            '마지막 글까지 다 봤어요.',
            style: TextStyle(fontSize: 13.6, color: AppColors.hint),
          ),
        ),
      );
    } else {
      return const SizedBox(height: 56);
    }
  }
}

// 로그인이 끝났다는 오류인지 (서버의 401 LOGIN_EXPIRED, 또는 보내기 전에 로그아웃을 안 것)
// 그때는 휴대폰의 로그인을 지워 마이페이지가 로그인 칸과 안내로 바뀌므로, 내 글과 내 기록은 따로 알리지 않는다
bool loginEnded(Object error) {
  return error is ApiException &&
      error.statusCode == 401 &&
      error.code == 'LOGIN_EXPIRED';
}
