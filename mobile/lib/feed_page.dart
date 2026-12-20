import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'common_widgets.dart';
import 'feed_query.dart';
import 'filter_sheet.dart';
import 'formats.dart';
import 'models.dart';
import 'photo_picker.dart';
import 'post_detail_page.dart';
import 'styles.dart';
import 'upload_page.dart';

// 최신 글을 한 줄에 세 장씩 보여 주는 첫 화면 (JM-90, 기획서 19.1절)
// 웹의 휴대폰 피드처럼 세 장씩 놓는다 (지인 피드백 3번, JM-50). 아래로 내리면 다음 쪽을 받아 붙이고, 위에서 당기면 1쪽부터 다시 받는다
// 위 막대 오른쪽에 돋보기(검색)와 필터 단추가 있어 아래로 내려도 늘 보인다. 조건이 있으면 목록 맨 위에 결과 줄이 붙는다 (JM-123, 운영자가 고른 draft2)
// 그 오른쪽 끝에 초록 [사진 올리기]가 있다 (JM-130, 웹 피드의 머리 오른쪽 끝 단추와 같은 글)
class FeedPage extends StatefulWidget {
  const FeedPage({
    super.key,
    required this.api,
    this.picker = const DevicePhotoPicker(),
    this.active = true,
  });

  final ApiClient api;
  // 사진 올리기 화면이 쓰는 사진 찍기와 고르기 (테스트는 가짜를 넣는다)
  final PhotoPicker picker;
  // 아래 탭 막대에서 피드 탭이 보이는지 (JM-134). 다른 탭이 보일 때는 안드로이드의 뒤로 단추가 검색 막대를 닫지 않는다
  // (그때는 첫 화면(HomePage)이 피드 탭으로 돌린다. 검색 막대는 돌아왔을 때 그대로 열려 있다)
  final bool active;

  @override
  State<FeedPage> createState() => _FeedPageState();
}

class _FeedPageState extends State<FeedPage> {
  // 화면에 보이는 글 (받은 순서 = 최신순)
  final List<FeedPost> _posts = [];
  // 이미 받은 글 번호. 다음 쪽을 받기 전에 새 글이 올라오면 같은 글이 다음 쪽에 또 와서 걸러 낸다 (기획서 19.2절)
  final Set<int> _knownIds = {};
  // 상세에서 지웠거나 없어진 것을 안 글 번호 (JM-135 검토). 지운 글은 다시 살아나지 않으므로 새로 고치거나 조건을 바꿔도 비우지 않는다:
  // 지우기 전에 보낸 새로 고침의 답이 늦게 와도 그 카드를 다시 넣지 않는다
  final Set<int> _goneIds = {};
  // 다음에 받을 쪽 번호
  int _nextPage = 1;
  // 받아 둔 글이 빠졌는지 (JM-135 검토). 서버는 쪽을 차례(24개씩)로 나누어, 받아 둔 글 하나가 지워지면 뒤의 글이 한 칸씩 당겨진다.
  // 그러면 다음 쪽의 첫 글이 이미 받은 쪽으로 넘어가 건너뛰게 되므로, 다음에는 마지막으로 받은 쪽부터 다시 받는다 (받은 글은 _addNew가 거른다)
  bool _stepBack = false;
  // 다음 쪽을 받는 중인지 (같은 쪽을 두 번 받지 않게)
  bool _loading = false;
  // 위에서 당겨 1쪽부터 다시 받는 중인지 (그동안 다음 쪽은 받지 않는다)
  bool _refreshing = false;
  // 빈 목록을 받아서 더 받을 글이 없는지
  bool _ended = false;
  // 마지막으로 다음 쪽을 받다가 난 오류
  Object? _error;
  // 새로 고칠 때마다 1씩 오르는 번호. 새로 고치기 전에 보낸 요청의 답이 늦게 오면 번호가 달라서 버린다
  int _generation = 0;
  // 목록이 얼마나 내려갔는지 알려 준다. 끝에 가까워지면 다음 쪽을 받는다
  final ScrollController _scroll = ScrollController();
  // 지금 거는 검색어와 필터 (JM-123). 바꾸면 받은 글을 비우고 1쪽부터 다시 받는다
  FeedQuery _query = FeedQuery.none;
  // 조건에 맞는 글의 수 (결과 줄의 "N개"). 첫 쪽을 받기 전에는 null
  int? _total;
  // 서버가 알려 준 태그 목록. 필터 판을 처음 열 때 받아 두고 다시 쓴다
  TagCatalog? _catalog;
  // 검색 칸의 글자
  final TextEditingController _searchText = TextEditingController();
  // 위 막대가 검색 칸으로 바뀌어 있는지 (돋보기를 누르면 true, 뒤로 화살표를 누르면 false)
  bool _searching = false;
  // 필터 판을 여는 중인지 (태그 목록을 받는 동안 또 눌러도 판이 둘 열리지 않게)
  bool _openingFilter = false;

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_loadMoreIfNeeded);
    widget.api.changedPost.addListener(_onPostChanged);
    _loadMore();
    // 첫 화면을 그린 뒤에 찾는다 (화면을 그리는 중에는 다른 화면을 올릴 수 없다)
    WidgetsBinding.instance.addPostFrameCallback((_) => _recoverLostPhoto());
  }

  // 안드로이드가 사진을 찍거나 고르는 동안 찍먹을 닫았다가 다시 열었으면, 그 사진들로 사진 올리기 화면을 다시 연다 (JM-130 검토)
  // 여러 장을 고르던 중이었으면 고른 사진 모두 (JM-152. 고른 차례는 지키지 못한다, PhotoPicker.recoverLost)
  // 4장보다 많이 고르던 중이었으면(옛 고르기 창) 사진 없이 열고, 올리기 화면이 사진 칸에 문구를 보인다 (JM-152 검토)
  // 그때 쓰던 닉네임과 메모는 앱이 닫히며 사라져 다시 써야 한다. 사진만이라도 다시 찍지 않게 한다
  // 찾지 못해도 피드는 그대로 쓴다 (개발 로그에만 남긴다)
  Future<void> _recoverLostPhoto() async {
    final List<PickedPhoto> photos;
    try {
      photos = await widget.picker.recoverLost(limit: UploadPage.maxPhotos);
    } on TooManyPhotos {
      if (mounted) {
        _openUpload(tooMany: true);
      }
      return;
    } catch (error) {
      debugPrint('닫히기 전에 고른 사진을 찾지 못했다: $error');
      return;
    }
    if (photos.isEmpty || !mounted) {
      return;
    }
    _openUpload(photos: photos);
  }

  @override
  void dispose() {
    widget.api.changedPost.removeListener(_onPostChanged);
    _scroll.dispose();
    _searchText.dispose();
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
      final page = await widget.api.fetchFeed(pageNumber, query: _query);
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
        // 4. 조건에 맞는 글의 수 (결과 줄). 서버가 보내지 않으면 보던 값을 둔다
        _total = page.total ?? _total;
      });
      // 5. 받은 글이 화면을 다 채우지 못했으면 다음 쪽을 더 받는다 (다 그린 뒤에 남은 길이를 본다)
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

  // 위에서 당기면 1쪽부터 다시 받아 목록을 바꾼다. 받지 못하면 보던 목록을 그대로 두고 알린다
  Future<void> _refresh() async {
    _generation++;
    final generation = _generation;
    // 받는 중이던 다음 쪽의 답은 번호가 달라져 버려지므로, 받는 중 표시를 여기서 내린다
    setState(() {
      _refreshing = true;
      _loading = false;
    });
    try {
      final page = await widget.api.fetchFeed(1, query: _query);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _posts.clear();
        _knownIds.clear();
        _addNew(page.posts);
        _nextPage = 2;
        _stepBack = false;
        _ended = page.posts.isEmpty;
        _error = null;
        _refreshing = false;
        _total = page.total;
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
      // 당기고 나서 다른 탭으로 갔으면 알리지 않는다: 알림은 탭 막대의 화면 아래에 떠서 다른 탭 위에 보인다 (JM-134 검토)
      if (Visibility.of(context)) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
        );
      }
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

  // 검색어나 필터가 바뀌면 받은 글을 비우고 1쪽부터 다시 받는다 (JM-123)
  // 번호(_generation)를 올려서, 받는 중이던 앞 조건의 답이 늦게 와도 버린다
  void _applyQuery(FeedQuery next) {
    // 1. 자판을 내리고, 검색어가 바뀌면 검색 칸의 글자도 맞춘다 (찾으면 다듬은 검색어, 전체 보기를 누르면 빈칸)
    //    필터만 바꿀 때는 칸을 그대로 둔다 ([찾기]를 누르기 전에 쓴 글자를 지우지 않게)
    forgetFocus(context);
    if (next.text != _query.text) {
      _searchText.text = next.text;
    }
    // 2. 받은 글과 쪽 번호를 처음으로 되돌린다
    setState(() {
      _generation++;
      _query = next;
      _posts.clear();
      _knownIds.clear();
      _nextPage = 1;
      _stepBack = false;
      _ended = false;
      _error = null;
      _loading = false;
      _refreshing = false;
      _total = null;
    });
    // 3. 맨 위로 올리고 1쪽을 받는다
    if (_scroll.hasClients) {
      _scroll.jumpTo(0);
    }
    _loadMore();
  }

  // 검색 칸의 글자로 찾는다. 고른 필터는 그대로 둔다 (웹과 같다). 칸이 비어 있으면 검색어 없이 받는다
  void _search() {
    _applyQuery(_query.withText(_searchText.text));
  }

  // 검색어와 필터를 모두 지우고 피드로 (웹의 "전체 보기"는 첫 화면으로 간다). 위 막대도 제목으로 돌아간다
  void _showAll() {
    setState(() {
      _searching = false;
    });
    _searchText.clear();
    _applyQuery(FeedQuery.none);
  }

  // 위 막대를 검색 칸으로 바꾼다 (자판이 바로 올라온다)
  void _openSearch() {
    setState(() {
      _searching = true;
    });
  }

  // 위 막대를 제목으로 돌린다. 검색어가 걸려 있었으면 검색어만 지우고 다시 받는다 (고른 필터는 그대로)
  void _closeSearch() {
    setState(() {
      _searching = false;
    });
    if (_query.hasText) {
      _applyQuery(_query.withText(''));
    } else {
      forgetFocus(context);
      _searchText.clear();
    }
  }

  // 검색어는 남기고 필터만 지운다
  void _clearFilter() {
    _applyQuery(_query.withoutFilter());
  }

  // 태그 목록은 처음 열 때 한 번 받아 둔다. 판에서 [적용]하면 그 조건으로 1쪽부터 다시 받는다
  Future<void> _openFilter() async {
    // 태그 목록을 받는 중이거나 판이 열려 있으면 또 누른 것은 넘긴다
    if (_openingFilter) {
      return;
    }
    _openingFilter = true;
    try {
      final catalog = _catalog ?? await _loadCatalog();
      // 받는 사이에 글을 열었으면(이 화면이 맨 위가 아니면) 판을 열지 않는다
      if (catalog == null ||
          !mounted ||
          !(ModalRoute.of(context)?.isCurrent ?? false)) {
        return;
      }
      // 목록을 받는 사이 검색 칸을 다시 눌렀을 수 있어, 판을 열기 바로 전에 뗀다
      forgetFocus(context);
      final picked = await showModalBottomSheet<FeedQuery>(
        context: context,
        // 내용이 길면 화면 높이까지 올라오되, 위의 상태 표시줄 아래에서 멈춘다 (끌기 손잡이가 가리지 않게)
        isScrollControlled: true,
        useSafeArea: true,
        showDragHandle: true,
        // 웹의 필터 창처럼 흰 바탕
        backgroundColor: Colors.white,
        builder: (context) => FilterSheet(catalog: catalog, current: _query),
      );
      if (picked != null && mounted) {
        _applyQuery(picked);
      }
    } finally {
      _openingFilter = false;
    }
  }

  // 받으면 기억해 둔다. 받지 못하면 알리고 null (필터 판을 열지 않는다)
  Future<TagCatalog?> _loadCatalog() async {
    try {
      final catalog = await widget.api.fetchTags();
      if (mounted) {
        setState(() {
          _catalog = catalog;
        });
      }
      return catalog;
    } catch (error) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('필터를 불러오지 못했어요. 잠시 뒤에 다시 눌러 주세요.')),
        );
      }
      return null;
    }
  }

  // 카드를 누르면 글 상세 화면으로 간다
  void _open(FeedPost post) {
    forgetFocus(context);
    Navigator.of(context)
        .push(MaterialPageRoute(builder: (context) => _detailPage(post.id)));
  }

  // 글 상세 화면. 상세에서 좋아요를 누르거나 댓글을 받으면 그 글 카드의 숫자도 바꾼다 (JM-127, JM-129)
  // 상세가 글을 받으면 카드의 분석 상태와 칼로리도 맞춘다 (JM-130). 글이 없어지면(지움) 카드를 뺀다 (JM-135)
  // recordView: 앱 조회 기록을 보낼지 (방금 올린 글의 상세는 보내지 않는다, JM-130)
  // password: 방금 올린 글이면 그때 넣은 비밀번호 (JM-135, 확정 칸이 비밀번호를 묻지 않는다)
  Widget _detailPage(int id, {bool recordView = true, String? password}) {
    return PostDetailPage(
      api: widget.api,
      postId: id,
      recordView: recordView,
      onLiked: (count) => _setLikeCount(id, count),
      onCommentCount: (count) => _setCommentCount(id, count),
      onLoaded: (post) => _setAnalysis(id, post),
      password: password,
      onGone: () => _removePost(id),
    );
  }

  // 위 막대의 [사진 올리기]: 사진 올리기 화면을 연다 (JM-130)
  // 올리면 그 화면이 방금 올린 글의 상세로 바뀌고, 뒤로 가면 피드로 온다
  // photos: 처음부터 골라 둘 사진들 (앱이 닫히기 전에 고른 사진, _recoverLostPhoto). 보통은 빈 목록
  // tooMany: 앱이 닫히기 전에 4장보다 많이 고르던 중이었다 (_recoverLostPhoto)
  void _openUpload({
    List<PickedPhoto> photos = const [],
    bool tooMany = false,
  }) {
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (context) => UploadPage(
          api: widget.api,
          picker: widget.picker,
          detailPage: (id, password) =>
              _detailPage(id, recordView: false, password: password),
          onFeedChanged: _showNewPost,
          initialPhotos: photos,
          initialTooMany: tooMany,
        ),
      ),
    );
  }

  // 글이 올라갔으면(또는 올라갔는지 모르면) 검색어와 필터를 지우고 1쪽부터 다시 받는다
  // 상세에서 뒤로 오면 새 글이 맨 위에 있다 (웹도 올린 뒤의 "← 목록"은 조건 없는 첫 화면이다)
  void _showNewPost() {
    if (!mounted) {
      return;
    }
    _showAll();
  }

  // 받아 둔 글 가운데 그 번호의 카드만 분석 상태와 칼로리, 사진 가림을 상세가 받은 글로 바꾼다 (JM-130)
  // 분석은 "분석 중"에서 끝난 상태로만 간다. 끝난 카드를 늦게 온 "분석 중"으로 되돌리지 않는다
  // (그사이 새로 고친 목록이 더 새 값이다). 그 글이 목록에 없으면 그대로 둔다
  // 끼니와 나만 보기도 맞춘다 (JM-143): 상세에서 나만 보기로 바꾼 글은 카드를 숨기고(_shownPosts), 다시 공개하면 그 자리에 보인다
  void _setAnalysis(int id, PostDetail post) {
    if (!mounted) {
      return;
    }
    final index = _posts.indexWhere((card) => card.id == id);
    if (index < 0) {
      return;
    }
    final shown = _posts[index];
    final status = post.analysis?.status;
    if (status == 'PENDING' &&
        shown.analysisStatus != null &&
        shown.analysisStatus != 'PENDING') {
      return;
    }
    final updated = shown.withAnalysisOf(post);
    if (updated.analysisStatus == shown.analysisStatus &&
        updated.totalKcal == shown.totalKcal &&
        updated.photoHeld == shown.photoHeld &&
        updated.mealLabel == shown.mealLabel &&
        updated.privatePost == shown.privatePost) {
      return;
    }
    setState(() {
      _posts[index] = updated;
      // 나만 보기로 바뀌었거나 다시 공개됐다 (JM-143). 검색이나 필터의 "N개"를 하나 줄이거나 늘린다
      // 나만 보기가 되면 서버의 목록에서도 빠져 뒤의 글이 한 칸씩 당겨진다: 다음에는 마지막으로 받은 쪽부터 다시 받는다 (_removePost와 같다)
      if (updated.privatePost != shown.privatePost) {
        if (updated.privatePost && !_ended) {
          _stepBack = true;
        }
        final total = _total;
        if (total != null) {
          _total = updated.privatePost
              ? (total > 0 ? total - 1 : 0)
              : total + 1;
        }
      }
    });
    // 숨겨서 목록이 짧아져 화면을 다 채우지 못하면 다음 쪽을 받는다 (_removePost와 같다)
    if (updated.privatePost) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
    }
  }

  // 다른 탭(내 글)에서 연 글 화면이 끼니나 공개를 바꿨으면 이 피드의 카드도 맞춘다 (JM-143, ApiClient.changedPost)
  // 이 피드가 연 글 화면이 바꿨을 때도 불리지만, 그때는 onLoaded로 이미 맞춰서 바뀌는 것이 없다
  // 받아 두지 않은 글이 공개가 됐고 받아 둔 첫 글보다 새 글이면 1쪽부터 다시 받는다 (JM-143 PR 전 검토):
  // 나만 보기로 올린 글(올린 뒤 피드를 다시 받아도 빠진다)을 공개로 바꾸면, 피드의 맨 위에 들어갈 글인데 보이지 않았다.
  // 받아 둔 글 사이에 들어갈 예전 글은 당겨서 새로 고치면 보인다 (보던 자리를 지키려고 다시 받지 않는다)
  void _onPostChanged() {
    final post = widget.api.changedPost.value;
    if (post == null || !mounted) {
      return;
    }
    if (_posts.any((card) => card.id == post.id)) {
      _setAnalysis(post.id, post);
    } else if (!post.privatePost &&
        (_posts.isEmpty || post.id > _posts.first.id)) {
      _refresh();
    }
  }

  // 받아 둔 글 가운데 그 번호의 카드를 뺀다 (JM-135): 상세에서 지웠거나, 상세가 받아 보니 없는 글이거나 지운 글이었다
  // 검색이나 필터의 "N개"도 하나 줄인다. 그 글이 목록에 없으면 번호만 적어 둔다 (받는 중인 목록에 섞여 와도 넣지 않게)
  // 나만 보기로 숨긴 카드면 그대로 둔다 (JM-143 PR 전 검토): 숨길 때 "N개"에서 이미 뺐고, 서버의 목록에서도 빠져 있어 당겨질 글이 없다.
  // 받아 보니 없는 글(404)인 까닭이 지워서가 아니라 로그인이 끝나 손님으로 읽은 내 나만 보기 글일 수도 있다. 번호를 적어 두면(_goneIds)
  // 다시 로그인해 공개로 바꿔도 앱을 다시 켤 때까지 이 피드에 넣지 않는다. 숨긴 카드로 두면 공개가 될 때 그 자리에 다시 보인다
  void _removePost(int id) {
    if (!mounted) {
      return;
    }
    final index = _posts.indexWhere((post) => post.id == id);
    if (index >= 0 && _posts[index].privatePost) {
      return;
    }
    _goneIds.add(id);
    if (index < 0) {
      return;
    }
    setState(() {
      _posts.removeAt(index);
      // 뒤의 글이 한 칸씩 당겨졌으니 다음에는 마지막으로 받은 쪽부터 다시 받는다 (다 받았으면 받을 쪽이 없다)
      if (!_ended) {
        _stepBack = true;
      }
      final total = _total;
      if (total != null && total > 0) {
        _total = total - 1;
      }
    });
    // 목록이 짧아져 화면을 다 채우지 못하면 다음 쪽을 받는다 (내릴 수 없으면 아래 끝에 닿았는지 알 수 없다)
    WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
  }

  // 받아 둔 글 가운데 그 번호의 카드만 댓글 수를 상세가 받은 수로 바꾼다 (JM-129)
  // 댓글은 지울 수 있어서 수가 줄기도 한다 (좋아요와 달리 큰 쪽을 두지 않는다). 그 글이 목록에 없으면 그대로 둔다
  void _setCommentCount(int id, int count) {
    if (!mounted) {
      return;
    }
    final index = _posts.indexWhere((post) => post.id == id);
    if (index < 0 || _posts[index].commentCount == count) {
      return;
    }
    setState(() {
      _posts[index] = _posts[index].withCommentCount(count);
    });
  }

  // 받아 둔 글 가운데 그 번호의 카드만 좋아요 수를 서버가 답한 수로 바꾼다 (다시 받지 않는다)
  // 그사이 새로 고침이나 검색으로 목록이 바뀌어 그 글이 없으면 그대로 둔다
  void _setLikeCount(int id, int count) {
    if (!mounted) {
      return;
    }
    final index = _posts.indexWhere((post) => post.id == id);
    if (index < 0) {
      return;
    }
    // 좋아요는 취소가 없어서 수가 줄지 않는다. 그사이 새로 고친 목록에 더 큰 수가 왔으면 그 수를 둔다
    final shown = _posts[index].likeCount;
    if (shown != null && shown >= count) {
      return;
    }
    setState(() {
      _posts[index] = _posts[index].withLikeCount(count);
    });
  }

  @override
  Widget build(BuildContext context) {
    // 검색 막대가 열려 있으면 안드로이드의 뒤로 단추가 앱을 닫지 않고 검색을 닫는다 (화면의 뒤로 화살표와 같다)
    // 피드 탭이 보일 때만 그렇다 (JM-134): 숨은 탭의 PopScope도 같은 화면(첫 화면)에 걸려 있어서,
    // 막지 않으면 공지 탭에서 누른 뒤로 단추가 보이지 않는 검색 막대를 닫는다
    return PopScope(
      canPop: !_searching || !widget.active,
      onPopInvokedWithResult: (didPop, result) {
        if (!didPop && widget.active) {
          _closeSearch();
        }
      },
      child: Scaffold(
        appBar: _searching ? _searchBar() : _titleBar(),
        body: _buildBody(),
      ),
    );
  }

  // 왼쪽에 찍먹, 오른쪽에 돋보기(검색)와 필터 단추, 끝에 초록 [사진 올리기] (JM-130)
  PreferredSizeWidget _titleBar() {
    return AppBar(
      title: const Text('찍먹'),
      actions: [
        IconButton(
          onPressed: _openSearch,
          tooltip: '검색',
          icon: const Icon(Icons.search),
        ),
        _FilterButton(count: _query.filterCount, onPressed: _openFilter),
        const SizedBox(width: 4),
        BarButton(text: '사진 올리기', onPressed: _openUpload),
        const SizedBox(width: 12),
      ],
    );
  }

  // 뒤로 화살표, 검색 칸, [찾기], 필터 단추. 뒤로 화살표를 누르면 검색어를 지우고 제목 막대로 돌아간다
  PreferredSizeWidget _searchBar() {
    return AppBar(
      leading: IconButton(
        onPressed: _closeSearch,
        tooltip: '검색 닫기',
        icon: const Icon(Icons.arrow_back),
      ),
      titleSpacing: 0,
      title: TextField(
        controller: _searchText,
        // 검색 막대가 열리면 바로 칸에 들어가 자판을 올린다
        autofocus: true,
        // 서버도 30자까지만 쓴다 (웹의 검색 칸과 같다)
        maxLength: maxQueryLength,
        textInputAction: TextInputAction.search,
        onSubmitted: (_) => _search(),
        style: const TextStyle(fontSize: 16, color: AppColors.text),
        decoration: InputDecoration(
          hintText: '닉네임이나 음식 이름',
          // 글자 수 표시(0/30)는 숨긴다
          counterText: '',
          isDense: true,
          contentPadding: const EdgeInsets.symmetric(
            horizontal: 12,
            vertical: 10,
          ),
          border: OutlineInputBorder(borderRadius: BorderRadius.circular(8)),
        ),
      ),
      actions: [
        Padding(
          padding: const EdgeInsets.only(left: 8),
          child: FilledButton(
            onPressed: _search,
            style: FilledButton.styleFrom(
              minimumSize: const Size(0, 40),
              padding: const EdgeInsets.symmetric(horizontal: 14),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(8),
              ),
            ),
            child: const Text('찾기'),
          ),
        ),
        _FilterButton(count: _query.filterCount, onPressed: _openFilter),
        const SizedBox(width: 8),
      ],
    );
  }

  // 보일 카드: 받아 둔 글 가운데 나만 보기가 아닌 것 (JM-143)
  // 피드는 나만 보기 글을 받지 않는다. 상세에서 나만 보기로 바꾼 글은 카드를 지우지 않고 숨겨 두었다가, 다시 공개하면 그 자리에 보인다
  // (피드는 글 번호의 차례라, 다시 공개한 글은 서버의 피드에서도 같은 자리다)
  List<FeedPost> get _shownPosts {
    return [
      for (final post in _posts)
        if (!post.privatePost) post,
    ];
  }

  // 맨 위의 결과 줄 자리, 카드 줄들, 맨 아래 칸(받는 중, 받지 못함, 글 없음, 끝 표시)
  Widget _buildBody() {
    final posts = _shownPosts;
    // 세 장씩 놓을 때의 줄 수 (올림). 예: 글 7개면 (7 + 2) ~/ 3 = 3줄
    final rowCount = (posts.length + 2) ~/ 3;
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView.builder(
        controller: _scroll,
        // 글이 적어 화면이 차지 않아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
        // 결과 줄 자리 한 칸, 카드 줄들, 맨 아래 칸
        itemCount: rowCount + 2,
        itemBuilder: (context, index) {
          if (index == 0) {
            return _buildResultArea();
          } else if (index == rowCount + 1) {
            return _buildFooter(posts);
          } else {
            return _buildRow(index - 1, posts);
          }
        },
      ),
    );
  }

  // row번째 줄의 카드 세 장. 마지막 줄이 세 장이 안 되면 빈칸을 남겨 칸 폭을 맞춘다 (웹의 격자와 같다)
  Widget _buildRow(int row, List<FeedPost> posts) {
    final cells = <Widget>[];
    for (var column = 0; column < 3; column++) {
      final index = row * 3 + column;
      if (column > 0) {
        cells.add(const SizedBox(width: 8));
      }
      if (index < posts.length) {
        final post = posts[index];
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

  // 받는 중이면 도는 표시, 받지 못했으면 [다시 시도], 글이 없으면 안내, 끝까지 받았으면 끝 표시
  Widget _buildFooter(List<FeedPost> posts) {
    if (posts.isEmpty && _error == null && !_ended) {
      // 1. 첫 쪽을 받는 중
      return const Padding(
        padding: EdgeInsets.only(top: 120),
        child: Center(child: CircularProgressIndicator()),
      );
    } else if (posts.isEmpty && _error != null) {
      // 2. 첫 쪽을 받지 못함
      return Padding(
        padding: const EdgeInsets.only(top: 80),
        child: MessageView(text: '피드를 불러오지 못했어요.', onRetry: _retry),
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
    } else if (_ended && posts.isEmpty) {
      // 3. 글이 없음: 검색했으면 검색 안내, 필터만 골랐으면 필터 안내 (웹과 같은 글)
      return Padding(
        padding: const EdgeInsets.only(top: 80),
        child: Center(
          child: Text(
            _emptyText(),
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 15, color: AppColors.gray),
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

  // 조건마다 웹과 같은 글
  String _emptyText() {
    if (_query.hasText) {
      return '찾은 글이 없어요.\n음식 이름의 일부만 쳐 보세요 (예: 찌개)';
    } else if (_query.hasFilter) {
      return '고른 것에 맞는 글이 없어요.\n고른 것을 하나씩 빼 보세요';
    } else {
      return '아직 올라온 글이 없어요.';
    }
  }

  // 목록의 맨 위 칸. 검색어나 필터가 걸려 있을 때만 결과 줄을 보여 준다 (아니면 빈 칸)
  Widget _buildResultArea() {
    if (_query.isEmpty || _total == null) {
      return const SizedBox.shrink();
    }
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: _buildResultLine(),
    );
  }

  // 무엇으로 찾았는지와 몇 개인지, 되돌아가는 링크 (웹의 결과 줄과 같은 글)
  // 검색: '치킨' 검색 결과 12개 (필터: 매움) 필터 지우기 전체 보기
  // 필터만: 필터: 한식, 매움 글 10개 필터 지우기
  Widget _buildResultLine() {
    final names = _filterNames().join(', ');
    final parts = <Widget>[];
    if (_query.hasText) {
      parts.add(
        Text.rich(
          TextSpan(
            children: [
              TextSpan(
                text: "'${_query.text}'",
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              TextSpan(text: ' 검색 결과 $_total개'),
              if (_query.hasFilter) TextSpan(text: ' (필터: $names)'),
            ],
          ),
          style: const TextStyle(fontSize: 14.4, color: AppColors.text),
        ),
      );
      if (_query.hasFilter) {
        parts.add(_ResultLink(text: '필터 지우기', onTap: _clearFilter));
      }
      parts.add(_ResultLink(text: '전체 보기', onTap: _showAll));
    } else {
      parts.add(
        Text.rich(
          TextSpan(
            children: [
              const TextSpan(text: '필터: '),
              TextSpan(
                text: names,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              TextSpan(text: ' 글 $_total개'),
            ],
          ),
          style: const TextStyle(fontSize: 14.4, color: AppColors.text),
        ),
      );
      parts.add(_ResultLink(text: '필터 지우기', onTap: _clearFilter));
    }
    return Wrap(
      spacing: 10,
      runSpacing: 4,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: parts,
    );
  }

  // 태그의 보이는 이름(서버의 순서)과 칼로리 범위의 이름. 예: 한식, 매움, 400 ~ 800 kcal
  List<String> _filterNames() {
    final catalog = _catalog;
    final names = [
      for (final tag in _query.tags)
        catalog == null ? tag : catalog.labelOf(tag),
    ];
    final kcal = kcalLabel(_query.kcalMin, _query.kcalMax);
    if (kcal != null) {
      names.add(kcal);
    }
    return names;
  }
}

// 위 막대의 슬라이더 모양 아이콘 (웹의 필터 단추와 같은 모양). 고른 조건이 있으면 초록이 되고 오른쪽 위에 고른 수를 붙인다
class _FilterButton extends StatelessWidget {
  const _FilterButton({required this.count, required this.onPressed});

  // 고른 조건의 수 (0이면 수를 붙이지 않는다)
  final int count;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final on = count > 0;
    return IconButton(
      onPressed: onPressed,
      // 글자가 없는 단추라 화면 읽기 프로그램과 길게 누를 때 보일 이름을 단다 (웹의 aria-label과 같다)
      tooltip: on ? '필터 ($count개 고름)' : '필터',
      icon: Badge(
        isLabelVisible: on,
        label: Text('$count'),
        backgroundColor: AppColors.green,
        child: Icon(Icons.tune, color: on ? AppColors.green : null),
      ),
    );
  }
}

// 초록 굵은 글자 (웹의 링크 색). 누르면 onTap
class _ResultLink extends StatelessWidget {
  const _ResultLink({required this.text, required this.onTap});

  final String text;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onTap,
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 14.4,
          fontWeight: FontWeight.w700,
          color: AppColors.green,
        ),
      ),
    );
  }
}

// 사진과 그 아래 두 줄. 첫 줄은 닉네임과 칼로리, 둘째 줄은 좋아요, 댓글, 조회수다
// 올린 때("3시간 전", "12.3")는 사진의 오른쪽 위에 얹는다 (JM-124, 운영자 안)
// 숫자는 JM-124에서 더했다. 그 전에는 앱 API에 숫자가 없어서 둘째 줄에 날짜만 있었다
// 웹의 휴대폰 카드는 날짜를 둘째 줄 오른쪽 끝에 둔다 (운영자가 웹은 그대로 두기로 함, 12-04)
class FeedCard extends StatelessWidget {
  const FeedCard({
    super.key,
    required this.post,
    required this.api,
    required this.onTap,
  });

  final FeedPost post;
  final ApiClient api;
  // 카드를 눌렀을 때 부를 함수
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onTap,
      // 사진과 글 사이의 빈 곳을 눌러도 열리게 한다
      behavior: HitTestBehavior.opaque,
      // Stack: 카드 위에 올린 때의 띠를 겹쳐 놓는다 (아래 _when)
      child: Stack(
        children: [
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              // 1. 사진: 정사각형, 모서리를 둥글게 (가린 사진은 안내 글). 왼쪽 아래에 나만 보기와 끼니 (JM-140, _marks)
              AspectRatio(
                aspectRatio: 1,
                child: Stack(
                  fit: StackFit.expand,
                  children: [
                    ClipRRect(
                      borderRadius: BorderRadius.circular(8),
                      child: _photo(),
                    ),
                    if (_markTexts().isNotEmpty) _marks(context),
                  ],
                ),
              ),
              const SizedBox(height: 6),
              // 2. 닉네임(왼쪽, 길면 …로 줄임)과 칼로리(오른쪽 끝). 두 글자의 바닥선을 맞춘다
              Row(
                crossAxisAlignment: CrossAxisAlignment.baseline,
                textBaseline: TextBaseline.alphabetic,
                children: [
                  Expanded(
                    child: Text(
                      post.nickname,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 12.8,
                        color: AppColors.text,
                      ),
                    ),
                  ),
                  const SizedBox(width: 4),
                  _kcal(),
                ],
              ),
              const SizedBox(height: 2),
              // 3. 좋아요, 댓글, 조회수 (왼쪽부터)
              _stats(),
            ],
          ),
          _when(context),
        ],
      ),
    );
  }

  // 올린 때: 사진의 오른쪽 위에 얹는 반투명 띠 ("방금 전", "3시간 전", "12.3", "26.12.04", formatCardWhen)
  // 카드의 맨 위가 사진이라 카드의 오른쪽 위가 곧 사진의 오른쪽 위다. 왼쪽과 오른쪽을 4씩 띄운 폭 안에서 오른쪽에 붙인다
  //   → 글자를 아주 크게 키워도 사진 밖으로 나가지 않고 끝을 …로 줄인다 (Flexible)
  // 사진이 여러 장인 글은 띠의 왼쪽에 여러 장 그림을 둔다 (JM-152, _multiPhoto). 웹 카드는 오른쪽 위에 그림만 있고
  //   올린 때는 글자 줄에 있다. 앱 카드는 오른쪽 위에 이미 띠가 있어서 둘을 나란히 둔다
  // Stack의 마지막에 두어서 화면 읽기 프로그램은 예전처럼 닉네임, 칼로리, 숫자 다음에 읽는다. 날짜는 "12월 3일"처럼 읽는다 (speakCardWhen)
  //   여러 장인 글은 그 앞에 "사진 여러 장"을 읽는다
  // 지난 시간은 카드를 다시 그릴 때(내렸다 올리기, 다음 쪽, 검색 막대 등) 그때의 시각으로 정해지고, 저절로 바뀌지는 않는다
  // 글자 크기는 휴대폰 설정을 따르되 1.3배까지만 키운다: 더 키우면 "26.12.04"가 …로 줄고 띠가 사진을 많이 가린다
  Widget _when(BuildContext context) {
    final now = DateTime.now();
    return Positioned(
      top: 4,
      left: 4,
      right: 4,
      child: Row(
        mainAxisAlignment: MainAxisAlignment.end,
        children: [
          // 그림은 줄의 높이에 들지 않게 높이 0의 칸에 넘쳐 그린다 (JM-152 검토): 글자를 작게 줄여 띠가 그림(16)보다 낮아져도
          // 띠가 사진 한 장인 카드와 같은 자리에 남는다. 그림의 가운데는 띠의 가운데에 온다
          if (_multiPhoto()) ...[
            const SizedBox(
              width: 16,
              height: 0,
              child: OverflowBox(maxHeight: 16, child: MultiPhotoMark()),
            ),
            const SizedBox(width: 3),
          ],
          Flexible(
            child: _band(
              context,
              formatCardWhen(post.createdAt, now),
              semanticsLabel: speakCardWhen(post.createdAt, now),
            ),
          ),
        ],
      ),
    );
  }

  // 여러 장 그림을 그릴지 (JM-152): 사진이 2장 이상이고 사진 자리에 안내 글이 없을 때 (웹 카드와 같다)
  // 안내 글은 가린 사진이거나 썸네일 주소가 없을 때 나온다 (_photo). 둘을 같이 본다 (JM-152 검토:
  //   가렸다 풀린 글을 열고 돌아오면 photoHeld는 풀렸는데 썸네일 주소는 아직 비어 있어 안내 글 위에 그림이 얹혔다)
  bool _multiPhoto() {
    return post.photoCount > 1 && !post.photoHeld && post.thumbnailPath != null;
  }

  // 사진의 왼쪽 아래에 얹는 글자 (JM-140): 나만 보기 글이면 "나만 보기", 회원의 글이면 끼니 ("저녁"). 없으면 빈 목록
  // 나만 보기 글은 내 글에만 나온다 (피드와 검색에는 나만 보기 글이 없다). 끼니는 공개 값이라 피드에도 나온다 (웹 카드와 같다)
  List<String> _markTexts() {
    final texts = <String>[];
    if (post.privatePost) {
      texts.add('나만 보기');
    }
    final meal = post.mealLabel;
    if (meal != null) {
      texts.add(meal);
    }
    return texts;
  }

  // 나만 보기와 끼니의 띠 (JM-140). 웹 카드는 나만 보기를 왼쪽 위, 끼니를 오른쪽 위에 얹는다.
  // 앱 카드는 오른쪽 위에 올린 때의 띠가 있어서 둘을 사진의 왼쪽 아래에 나란히 둔다
  // 띠가 사진 폭보다 넓으면(글자를 아주 크게 키운 휴대폰) 각 띠의 끝을 …로 줄인다 (Flexible)
  Widget _marks(BuildContext context) {
    final texts = _markTexts();
    return Positioned(
      left: 4,
      right: 4,
      bottom: 4,
      child: Row(
        children: [
          for (var i = 0; i < texts.length; i++) ...[
            if (i > 0) const SizedBox(width: 3),
            Flexible(child: _band(context, texts[i])),
          ],
        ],
      ),
    );
  }

  // 사진 위에 얹는 작은 띠: 검정 60%에 흰 글자 (올린 때, 나만 보기, 끼니)
  // 글자 크기는 휴대폰 설정을 따르되 1.3배까지만 키운다: 더 키우면 띠가 사진을 많이 가린다
  // semanticsLabel: 화면 읽기 프로그램이 읽을 글 (주지 않으면 보이는 글 그대로)
  Widget _band(BuildContext context, String text, {String? semanticsLabel}) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 1),
      decoration: BoxDecoration(
        color: AppColors.whenBack,
        borderRadius: BorderRadius.circular(4),
      ),
      child: Text(
        text,
        semanticsLabel: semanticsLabel,
        textScaler: MediaQuery.textScalerOf(context).clamp(maxScaleFactor: 1.3),
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(
          fontSize: 10.4,
          height: 1.4,
          color: Colors.white,
        ),
      ),
    );
  }

  // 좋아요, 댓글, 조회수를 아이콘과 숫자로 보여 준다 (웹의 휴대폰 카드와 같은 아이콘: 하트, 말풍선, 눈)
  // 아이콘은 숫자와 상관없이 늘 같은 자리다 (운영자 12-05): 세 묶음 모두 "99+"가 들어갈 폭을 잡아 두고(_stat),
  //   하트는 왼쪽 끝, 말풍선은 가운데, 눈은 오른쪽 끝에 놓는다. 세 숫자가 모두 99+이면 눈의 "99+"가 카드의 오른쪽 끝에서 끝난다
  // 세 묶음이 칸보다 넓으면(360 폭 안드로이드, 글자를 키운 휴대폰) 줄 전체를 칸에 맞게 작게 그린다 (FittedBox). 모든 카드가 같은 비율이다
  //   끝을 …로 줄이면 마지막 숫자가 아이콘째 사라져서, 숫자를 하나도 가리지 않게 했다
  // 서버가 숫자를 보내지 않았으면(JM-124 배포 전) 비워 둔다
  Widget _stats() {
    final like = post.likeCount;
    final comment = post.commentCount;
    final view = post.viewCount;
    if (like == null || comment == null || view == null) {
      return const SizedBox();
    }
    // 화면 읽기 프로그램은 아이콘 대신 이 글을 읽는다 (웹의 "좋아요 3" 같은 숨은 글자와 같다). 99+가 아니라 정확한 숫자
    return Semantics(
      label: '좋아요 $like, 댓글 $comment, 조회 $view',
      excludeSemantics: true,
      // LayoutBuilder: 이 줄이 쓸 수 있는 폭(카드 폭)을 알아낸다
      child: LayoutBuilder(
        builder: (context, constraints) {
          // scaleDown: 줄이 칸보다 넓으면 칸에 맞게 줄이고, 아니면 그대로 둔다. 줄일 때는 왼쪽에 붙인다
          // minWidth: 줄을 적어도 카드 폭만큼 펴서, 남는 자리를 세 묶음 사이에 똑같이 나눈다 (spaceBetween)
          return FittedBox(
            fit: BoxFit.scaleDown,
            alignment: Alignment.centerLeft,
            child: ConstrainedBox(
              constraints: BoxConstraints(minWidth: constraints.maxWidth),
              child: DefaultTextStyle.merge(
                style: const TextStyle(fontSize: 11.2, color: AppColors.sub),
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.spaceBetween,
                  children: [
                    _stat(Icons.favorite_border, like),
                    // 묶음 사이는 적어도 2만큼 띄운다
                    const SizedBox(width: 2),
                    _stat(Icons.chat_bubble_outline, comment),
                    const SizedBox(width: 2),
                    _stat(Icons.visibility_outlined, view),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    );
  }

  // 아이콘 하나와 숫자 하나. 아이콘은 숫자와 2만큼 띄운다 (웹과 같은 크기)
  // 숫자 자리는 늘 "99+"만큼의 폭을 잡아 두고(보이지 않는 "99+"), 그 위에 실제 숫자를 왼쪽에 맞춰 놓는다
  //   → 숫자가 0이든 99+이든 묶음의 폭이 같아서 아이콘이 움직이지 않는다
  Widget _stat(IconData icon, int count) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(icon, size: 11, color: AppColors.hint),
        const SizedBox(width: 2),
        Stack(
          alignment: AlignmentDirectional.centerStart,
          children: [
            // maintainSize: 보이지는 않지만 자리는 차지한다
            const Visibility(
              visible: false,
              maintainSize: true,
              maintainAnimation: true,
              maintainState: true,
              child: Text('99+'),
            ),
            Text(formatCardCount(count)),
          ],
        ),
      ],
    );
  }

  // 가린 사진이면 안내, 아니면 썸네일
  // 안내 글은 위를 28 띄워 올린 때의 띠(1.3배 글자에서 높이 21쯤, 위에서 4) 아래에서 시작한다. 띠가 글을 가리지 않는다
  // 왼쪽 아래에 나만 보기나 끼니의 띠가 있으면 아래도 28 띄운다 (JM-140)
  Widget _photo() {
    final path = post.thumbnailPath;
    if (post.photoHeld || path == null) {
      return HeldPhoto(
        fontSize: 11.2,
        padding: 6,
        topPadding: 28,
        bottomPadding: _markTexts().isEmpty ? null : 28,
        background: AppColors.photoBack,
      );
    } else {
      return CardPhoto(
        url: api.imageUrl(path),
        headers: api.photoHeaders(post.privatePost),
      );
    }
  }

  // 분석이 끝난 글만 숫자를 보여 준다. 분석 중이면 "분석 중", 음식이 아니거나 실패한 글과 분석 기록이 없는 글은 비워 둔다 (웹 카드와 같다)
  Widget _kcal() {
    final kcal = post.totalKcal;
    if (post.analysisStatus == 'DONE' && kcal != null) {
      return Text.rich(
        TextSpan(
          children: [
            TextSpan(
              text: formatNumber(kcal),
              style: const TextStyle(
                fontSize: 13.6,
                fontWeight: FontWeight.w700,
              ),
            ),
            const TextSpan(text: ' kcal', style: TextStyle(fontSize: 10.4)),
          ],
        ),
        style: const TextStyle(color: AppColors.text),
      );
    } else if (post.analysisStatus == 'PENDING') {
      return const Text(
        '분석 중',
        style: TextStyle(fontSize: 11.2, color: AppColors.gray),
      );
    } else {
      return const SizedBox();
    }
  }
}
