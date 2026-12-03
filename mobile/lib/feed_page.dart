import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'models.dart';
import 'post_detail_page.dart';
import 'styles.dart';

//  [피드] 최신 글을 한 줄에 세 장씩 보여 주는 첫 화면 (JM-90, 기획서 19.1절)
//  웹의 휴대폰 피드처럼 세 장씩 놓는다 (지인 피드백 3번, JM-50). 아래로 내리면 다음 쪽을 받아 붙이고, 위에서 당기면 1쪽부터 다시 받는다
//  [새 문법] StatefulWidget : 스스로 바뀌는 값(받아 온 글, 받는 중인지)이 있는 위젯. 바뀌는 값은 짝이 되는 State 클래스에 둔다
class FeedPage extends StatefulWidget {
  //  [새 문법] const 생성자 : 값이 바뀌지 않는 위젯이라, 같은 값이면 한 번 만든 것을 다시 쓸 수 있다
  //  [새 문법] super.key : 받은 key를 부모 클래스의 생성자로 넘긴다. 플러터가 위젯을 구별할 때 쓴다
  //  [새 문법] {required this.api} : 이름을 붙여 넘기는 매개변수. required는 꼭 넘겨야 하고, this.api는 받은 값을 같은 이름의 칸에 바로 넣는다
  const FeedPage({super.key, required this.api});

  final ApiClient api;

  //  [새 문법] @override : 부모 클래스의 메서드를 다시 쓴다는 표시 (자바의 @Override와 같다)
  //  [새 문법] 이름 앞의 _ : 이 파일 안에서만 쓰는 이름 (자바의 private과 비슷하다)
  @override
  State<FeedPage> createState() => _FeedPageState();
}

class _FeedPageState extends State<FeedPage> {
  //  화면에 보이는 글 (받은 순서 = 최신순)
  final List<FeedPost> _posts = [];
  //  이미 받은 글 번호. 다음 쪽을 받기 전에 새 글이 올라오면 같은 글이 다음 쪽에 또 와서 걸러 낸다 (기획서 19.2절)
  //  [새 문법] Set : 같은 값을 한 번만 담는 묶음. add는 처음 넣을 때만 true를 돌려준다
  final Set<int> _knownIds = {};
  //  다음에 받을 쪽 번호
  int _nextPage = 1;
  //  다음 쪽을 받는 중인지 (같은 쪽을 두 번 받지 않게)
  bool _loading = false;
  //  위에서 당겨 1쪽부터 다시 받는 중인지 (그동안 다음 쪽은 받지 않는다)
  bool _refreshing = false;
  //  빈 목록을 받아서 더 받을 글이 없는지
  bool _ended = false;
  //  마지막으로 다음 쪽을 받다가 난 오류
  //  [새 문법] Object? : 어떤 값이든 담는 타입에 ?를 붙여 null도 담는다. 오류가 없으면 null이다
  Object? _error;
  //  새로 고칠 때마다 1씩 오르는 번호. 새로 고치기 전에 보낸 요청의 답이 늦게 오면 번호가 달라서 버린다
  int _generation = 0;
  //  목록이 얼마나 내려갔는지 알려 준다. 끝에 가까워지면 다음 쪽을 받는다
  final ScrollController _scroll = ScrollController();

  //  [새 문법] initState : 위젯이 화면에 처음 붙을 때 한 번 불린다
  @override
  void initState() {
    super.initState();
    _scroll.addListener(_loadMoreIfNeeded);
    _loadMore();
  }

  //  [새 문법] dispose : 위젯이 화면에서 빠질 때 불린다. 만들어 둔 컨트롤러를 정리한다
  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  //  [다음 쪽이 필요한지] 아래에 남은 길이가 800보다 짧으면 다음 쪽을 받는다 (오류가 난 뒤에는 [다시 시도]를 누를 때까지 받지 않는다)
  void _loadMoreIfNeeded() {
    if (_error != null || !_scroll.hasClients) {
      return;
    }
    if (_scroll.position.extentAfter < 800) {
      _loadMore();
    }
  }

  //  [다음 쪽 받기] 다음 쪽을 받아 이미 받은 글을 빼고 뒤에 붙인다
  //  [새 문법] Future<void> : 나중에 끝나는 일을 나타내는 값. async 함수는 Future를 돌려주고, 부르는 쪽은 await로 기다릴 수 있다
  Future<void> _loadMore() async {
    if (_loading || _refreshing || _ended) {
      return;
    }
    final generation = _generation;
    //  [새 문법] setState : 값을 바꾸고 화면을 다시 그리라고 알린다
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      //  1. 다음 쪽을 받는다
      final page = await widget.api.fetchFeed(_nextPage);
      //  [새 문법] mounted : 이 화면이 아직 떠 있는지. 받는 사이에 화면이 닫혔으면 아무것도 하지 않는다
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        //  2. 빈 목록이면 마지막 쪽을 지났다
        if (page.posts.isEmpty) {
          _ended = true;
        }
        //  3. 처음 보는 글만 뒤에 붙인다
        _addNew(page.posts);
        _nextPage++;
        _loading = false;
      });
      //  4. 받은 글이 화면을 다 채우지 못했으면 다음 쪽을 더 받는다 (다 그린 뒤에 남은 길이를 본다)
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

  //  [새로 고침] 위에서 당기면 1쪽부터 다시 받아 목록을 바꾼다. 받지 못하면 보던 목록을 그대로 두고 알린다
  Future<void> _refresh() async {
    _generation++;
    final generation = _generation;
    //  받는 중이던 다음 쪽의 답은 번호가 달라져 버려지므로, 받는 중 표시를 여기서 내린다
    setState(() {
      _refreshing = true;
      _loading = false;
    });
    try {
      final page = await widget.api.fetchFeed(1);
      if (!mounted || generation != _generation) {
        return;
      }
      setState(() {
        _posts.clear();
        _knownIds.clear();
        _addNew(page.posts);
        _nextPage = 2;
        _ended = page.posts.isEmpty;
        _error = null;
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
      //  새로 고치는 동안 버린 다음 쪽이 있으면 다시 받는다 (목록이 짧아 내릴 수 없을 때 멈춰 있지 않게)
      WidgetsBinding.instance.addPostFrameCallback((_) => _loadMoreIfNeeded());
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('새로 고치지 못했어요. 잠시 뒤에 다시 당겨 주세요.')),
      );
    }
  }

  //  [처음 보는 글만 붙이기] 이미 받은 번호의 글은 건너뛴다
  void _addNew(List<FeedPost> posts) {
    for (final post in posts) {
      if (_knownIds.add(post.id)) {
        _posts.add(post);
      }
    }
  }

  //  [다시 시도] 오류를 지우고 다음 쪽을 다시 받는다
  void _retry() {
    setState(() {
      _error = null;
    });
    _loadMore();
  }

  //  [글 열기] 카드를 누르면 글 상세 화면으로 간다
  void _open(FeedPost post) {
    //  [새 문법] Navigator.push : 새 화면을 지금 화면 위에 올린다. 뒤로 가면 이 화면으로 돌아온다
    Navigator.of(context).push(
      MaterialPageRoute(
        builder: (context) => PostDetailPage(api: widget.api, postId: post.id),
      ),
    );
  }

  //  [새 문법] BuildContext : 위젯 트리(위젯이 서로를 품는 나무 모양 구조)에서 이 위젯의 자리. 위쪽에 있는 화면 이동(Navigator)이나 알림(ScaffoldMessenger)을 찾을 때 쓴다
  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('찍먹')),
      body: _buildBody(),
    );
  }

  //  [화면 몸통] 받는 중, 받지 못함, 글 없음, 카드 목록 가운데 하나
  Widget _buildBody() {
    //  1. 첫 쪽을 받는 중
    if (_posts.isEmpty && _error == null && !_ended) {
      return const Center(child: CircularProgressIndicator());
    }
    //  2. 첫 쪽을 받지 못함
    if (_posts.isEmpty && _error != null) {
      return MessageView(text: '피드를 불러오지 못했어요.', onRetry: _retry);
    }
    //  3. 카드 목록: 세 장씩 한 줄, 맨 아래 칸은 받는 중이나 끝 표시
    //  [새 문법] ~/ : 나눈 몫(정수). 글 7개면 (7 + 2) ~/ 3 = 3줄
    final rowCount = (_posts.length + 2) ~/ 3;
    //  [새 문법] RefreshIndicator : 목록을 위에서 당기면 onRefresh를 부르고, 끝날 때까지 도는 표시를 보여 준다
    return RefreshIndicator(
      onRefresh: _refresh,
      child: ListView.builder(
        controller: _scroll,
        //  글이 적어 화면이 차지 않아도 당겨서 새로 고칠 수 있게 한다
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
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

  //  [카드 한 줄] row번째 줄의 카드 세 장. 마지막 줄이 세 장이 안 되면 빈칸을 남겨 칸 폭을 맞춘다 (웹의 격자와 같다)
  Widget _buildRow(int row) {
    //  [새 문법] <Widget>[] : Widget만 담는 빈 목록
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

  //  [맨 아래 칸] 받는 중이면 도는 표시, 받지 못했으면 [다시 시도], 끝까지 받았으면 끝 표시
  Widget _buildFooter() {
    if (_loading) {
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
        padding: EdgeInsets.only(top: 120),
        child: Center(
          child: Text(
            '아직 올라온 글이 없어요.',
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

//  [피드 카드] 사진, 닉네임과 칼로리, 날짜 (웹의 휴대폰 카드와 같은 자리)
//  웹 카드의 좋아요, 댓글, 조회 수는 앱 API에 없어서 뺐다 (기획서 19.1절의 카드: 사진, 닉네임, 칼로리)
class FeedCard extends StatelessWidget {
  const FeedCard({
    super.key,
    required this.post,
    required this.api,
    required this.onTap,
  });

  final FeedPost post;
  final ApiClient api;
  //  카드를 눌렀을 때 부를 함수
  //  [새 문법] VoidCallback : 값을 받지도 돌려주지도 않는 함수의 타입
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    //  [새 문법] GestureDetector : 안의 위젯을 눌렀을 때 onTap을 부른다
    return GestureDetector(
      onTap: onTap,
      //  사진과 글 사이의 빈 곳을 눌러도 열리게 한다
      behavior: HitTestBehavior.opaque,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          //  1. 사진: 정사각형, 모서리를 둥글게 (가린 사진은 안내 글)
          AspectRatio(
            aspectRatio: 1,
            child: ClipRRect(
              borderRadius: BorderRadius.circular(8),
              child: _photo(),
            ),
          ),
          const SizedBox(height: 6),
          //  2. 닉네임(왼쪽, 길면 …로 줄임)과 칼로리(오른쪽 끝). 두 글자의 바닥선을 맞춘다
          Row(
            crossAxisAlignment: CrossAxisAlignment.baseline,
            textBaseline: TextBaseline.alphabetic,
            children: [
              Expanded(
                child: Text(
                  post.nickname,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(fontSize: 12.8, color: AppColors.text),
                ),
              ),
              const SizedBox(width: 4),
              _kcal(),
            ],
          ),
          const SizedBox(height: 2),
          //  3. 날짜 (오른쪽 끝). 올해 글은 11.28, 지난해까지의 글은 25.12.31
          Text(
            formatCardDate(post.createdAt, DateTime.now()),
            textAlign: TextAlign.right,
            style: const TextStyle(fontSize: 11.2, color: AppColors.sub),
          ),
        ],
      ),
    );
  }

  //  [카드 사진] 가린 사진이면 안내, 아니면 썸네일
  Widget _photo() {
    final path = post.thumbnailPath;
    if (post.photoHeld || path == null) {
      return const HeldPhoto(
        fontSize: 11.2,
        padding: 6,
        background: AppColors.photoBack,
      );
    } else {
      return CardPhoto(url: api.imageUrl(path));
    }
  }

  //  [카드의 칼로리] 분석이 끝난 글만 숫자를 보여 준다. 분석 중이면 "분석 중", 음식이 아니거나 실패한 글과 분석 기록이 없는 글은 비워 둔다 (웹 카드와 같다)
  Widget _kcal() {
    final kcal = post.totalKcal;
    if (post.analysisStatus == 'DONE' && kcal != null) {
      //  [새 문법] Text.rich와 TextSpan : 한 줄 안에서 글자마다 다른 모양을 쓴다 (숫자는 굵게, kcal은 작게)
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
