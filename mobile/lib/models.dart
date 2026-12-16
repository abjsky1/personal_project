import 'dart:math' show Random;
import 'dart:typed_data';

// 서버가 JSON으로 준 값을 담는 클래스들 (JM-90, 기획서 13절 JSON API 표)
// 칸 이름은 서버의 record(AppFeedPage, AppPostCard, AppPostDetail, AppCommentPage, AppComment, 공지와 피드백의 App 이름들)와 같다
// 분석 상태(status)와 확정 방식(confirmMode), 음식을 어떻게 했는지(change)는 서버가 보낸 글자 그대로 둔다 (웹 화면의 JSP와 같은 글자로 견준다)

// JSON의 숫자는 225처럼 정수로도, 212.4처럼 소수로도 오므로 double로 맞춘다. 값이 없으면 null
double? _toDouble(Object? value) {
  return (value as num?)?.toDouble();
}

// GET /api/posts?page=N의 답
class FeedPage {
  FeedPage({
    required this.posts,
    required this.page,
    required this.totalPages,
    required this.total,
  });

  // 이 쪽의 글. 마지막 쪽 뒤의 번호면 빈 목록이다 (앱은 빈 목록을 보고 그만 받는다)
  final List<FeedPost> posts;
  // 이 쪽의 번호 (1부터)
  final int page;
  // 전체 쪽 수 (글이 하나도 없으면 0)
  final int totalPages;
  // 조건(검색어, 필터)에 맞는 글의 수. 결과 줄의 "검색 결과 N개"에 쓴다 (JM-123)
  // 서버가 이 칸을 보내기 전(JM-123 배포 전)에는 null이다
  final int? total;

  factory FeedPage.fromJson(Map<String, dynamic> json) {
    final posts = json['posts'] as List<dynamic>;
    return FeedPage(
      posts: posts
          .map((post) => FeedPost.fromJson(post as Map<String, dynamic>))
          .toList(),
      page: json['page'] as int,
      totalPages: json['totalPages'] as int,
      total: (json['total'] as num?)?.toInt(),
    );
  }
}

// 피드에 보이는 글 하나 (웹 피드 카드와 같은 기준의 값)
class FeedPost {
  FeedPost({
    required this.id,
    required this.nickname,
    required this.thumbnailPath,
    required this.photoHeld,
    required this.analysisStatus,
    required this.totalKcal,
    required this.likeCount,
    required this.commentCount,
    required this.viewCount,
    required this.createdAt,
    this.mealLabel,
    this.privatePost = false,
    this.photoCount = 1,
  });

  final int id;
  final String nickname;
  // 썸네일의 경로 (/images/파일이름). 사진을 가린 글(JM-80)은 null이고 photoHeld가 true다
  final String? thumbnailPath;
  final bool photoHeld;
  // 분석 상태: PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED. 분석 기록이 없는 옛날 글은 null
  final String? analysisStatus;
  // 보여 줄 칼로리 (확정했으면 확정한 값, 아니면 AI의 첫 답). 분석 기록이 없는 글은 null
  final double? totalKcal;
  // 카드 둘째 줄의 좋아요 수, 댓글 수, 조회수 (JM-124, 웹 카드와 같은 값. 조회수는 웹 조회수다)
  // 서버가 이 칸을 보내기 전(JM-124 배포 전)에는 null이다. 그때 카드는 날짜만 보여 준다
  final int? likeCount;
  final int? commentCount;
  final int? viewCount;
  // 올린 시각 (서버는 UTC로 보낸다. 화면에서 휴대폰의 시간대로 바꾼다)
  final DateTime createdAt;
  // 끼니 이름 ("저녁", JM-140). 회원의 글에만 있고 비회원의 글은 null이다 (웹 카드의 끼니 표시와 같은 값)
  // 서버가 이 칸을 보내기 전(JM-140 배포 전)에도 null이다. 그때 카드는 끼니를 보여 주지 않는다
  final String? mealLabel;
  // 나만 보기 글인지 (JM-140). 내 글(GET /api/me/posts)에서만 true가 온다 (피드와 검색에는 나만 보기 글이 없다)
  final bool privatePost;
  // 글의 사진 수 (JM-152, 4장까지). 2장 이상이면 카드 사진 위에 여러 장 그림을 얹는다 (웹 카드와 같다)
  // 서버가 이 칸을 보내기 전(JM-152 배포 전)에는 1로 읽는다. 그때 카드는 그림 없이 예전과 같다
  final int photoCount;

  factory FeedPost.fromJson(Map<String, dynamic> json) {
    return FeedPost(
      id: json['id'] as int,
      nickname: json['nickname'] as String,
      thumbnailPath: json['thumbnailPath'] as String?,
      photoHeld: json['photoHeld'] as bool,
      analysisStatus: json['analysisStatus'] as String?,
      totalKcal: _toDouble(json['totalKcal']),
      likeCount: (json['likeCount'] as num?)?.toInt(),
      commentCount: (json['commentCount'] as num?)?.toInt(),
      viewCount: (json['viewCount'] as num?)?.toInt(),
      createdAt: DateTime.parse(json['createdAt'] as String),
      mealLabel: json['mealLabel'] as String?,
      privatePost: json['privatePost'] as bool? ?? false,
      photoCount: (json['photoCount'] as num?)?.toInt() ?? 1,
    );
  }

  // 좋아요 수만 바꾼 같은 글. 상세에서 좋아요를 누른 뒤 피드 카드의 숫자를 맞춘다 (JM-127)
  FeedPost withLikeCount(int count) {
    return FeedPost(
      id: id,
      nickname: nickname,
      thumbnailPath: thumbnailPath,
      photoHeld: photoHeld,
      analysisStatus: analysisStatus,
      totalKcal: totalKcal,
      likeCount: count,
      commentCount: commentCount,
      viewCount: viewCount,
      createdAt: createdAt,
      mealLabel: mealLabel,
      privatePost: privatePost,
      photoCount: photoCount,
    );
  }

  // 댓글 수만 바꾼 같은 글. 상세에서 댓글을 달거나 지운 뒤 피드 카드의 숫자를 맞춘다 (JM-129)
  FeedPost withCommentCount(int count) {
    return FeedPost(
      id: id,
      nickname: nickname,
      thumbnailPath: thumbnailPath,
      photoHeld: photoHeld,
      analysisStatus: analysisStatus,
      totalKcal: totalKcal,
      likeCount: likeCount,
      commentCount: count,
      viewCount: viewCount,
      createdAt: createdAt,
      mealLabel: mealLabel,
      privatePost: privatePost,
      photoCount: photoCount,
    );
  }

  // 분석 상태와 칼로리, 사진 가림을 상세에서 받은 글로 바꾼 같은 글 (JM-130)
  // 상세에서 분석이 끝난 것을 본 뒤 피드로 돌아오면 카드도 "분석 중"이 아니라 칼로리를 보여 준다
  // 칼로리는 서버의 카드와 같다: 확정했으면 확정한 값, 아니면 AI의 첫 답 (FoodAnalysis.getShownTotalKcal)
  // 끼니와 나만 보기도 상세의 값으로 맞춘다 (JM-143): 글 화면에서 끼니나 공개를 바꾸고 돌아오면 내 글의 카드도 바뀐다
  FeedPost withAnalysisOf(PostDetail post) {
    final analysis = post.analysis;
    return FeedPost(
      id: id,
      nickname: nickname,
      thumbnailPath: thumbnailPath,
      photoHeld: post.photoHeld,
      analysisStatus: analysis?.status,
      totalKcal: analysis == null
          ? null
          : analysis.confirmedTotals?.kcal ?? analysis.aiTotals?.kcal,
      likeCount: likeCount,
      commentCount: commentCount,
      viewCount: viewCount,
      createdAt: createdAt,
      mealLabel: post.mealLabel,
      privatePost: post.privatePost,
      // 사진 수는 올린 뒤에 바뀌지 않는다 (사진을 고치는 칸이 없다). 가린 사진이 되면 카드가 그림을 그리지 않는다
      photoCount: photoCount,
    );
  }
}

// GET /api/posts/{id}의 답 (웹 글 상세에 보이는 값)
class PostDetail {
  PostDetail({
    required this.id,
    required this.nickname,
    required this.memo,
    required this.imagePath,
    List<String>? imagePaths,
    required this.photoHeld,
    required this.createdAt,
    required this.viewCount,
    required this.likeCount,
    required this.passwordPost,
    this.mine = false,
    this.mealLabel,
    this.privatePost = false,
    this.meal,
    this.eatenOn,
    required this.analysis,
  }) : imagePaths = imagePaths ?? (imagePath == null ? const [] : [imagePath]);

  final int id;
  final String nickname;
  // 메모 (없으면 null이나 빈 글자)
  final String? memo;
  // 큰 사진의 경로 (/images/파일이름). 사진을 가린 글은 null이고 photoHeld가 true다
  final String? imagePath;
  // 사진 모두의 큰 사진 경로, 올린 차례대로 (JM-152. 서버는 JM-56부터 보낸다). 첫 장은 imagePath와 같다
  // 2장 이상이면 글 화면이 넘겨 보기로 그린다. 사진을 가린 글은 빈 목록이다
  // 이 칸이 없는 답(JM-56 배포 전의 서버, 테스트의 짧은 답)은 imagePath 하나로 만든다 (위의 생성자)
  final List<String> imagePaths;
  final bool photoHeld;
  final DateTime createdAt;
  // 웹 조회수 (앱에서 연 것은 여기에 더하지 않고 따로 센다, 기획서 19.3절)
  final int viewCount;
  // 좋아요 수 (JM-127, 웹 상세의 "좋아요 N"과 같은 값)
  // 서버가 이 칸을 보내기 전(JM-127 배포 전)에는 null이다. 그때 좋아요 단추는 숫자 없이 "좋아요"만 보여 준다
  final int? likeCount;
  // 글을 올릴 때 넣은 비밀번호로 고치는 글인지 (JM-135, 웹의 passwordPost). 비회원의 글이면 true다
  // true인 글에는 비밀번호를 묻는 메모 수정, 글 삭제, 확정 칸을 그린다. 회원의 글과 탈퇴한 회원의 글은 false다
  // 서버가 이 칸을 보내기 전(JM-135 배포 전)에는 칸이 없어 false로 읽는다: 그때는 고치는 칸이 나오지 않는다
  final bool passwordPost;
  // 이 앱에 로그인한 회원의 글인지 (JM-136). true면 비밀번호를 묻지 않는 메모 수정, 글 삭제, 확정 칸을 그린다 (웹의 owner)
  // 로그인하지 않았거나 남의 글이면 false다. 서버가 이 칸을 보내기 전(JM-136 배포 전)에는 칸이 없어 false로 읽는다
  final bool mine;
  // 끼니 이름 ("저녁", JM-140). 회원의 글에만 있다. 닉네임 줄에 보인다 (웹 상세와 같다)
  // 서버가 이 칸을 보내기 전(JM-140 배포 전)에는 null이다
  final String? mealLabel;
  // 나만 보기 글인지 (JM-140). 글쓴 회원에게만 오는 글이다. 웹 상세처럼 조회수 대신 "나만 보기"를 보이고, 좋아요와 댓글을 두지 않는다
  // (서버가 나만 보기 글의 좋아요와 댓글에 404로 답한다)
  final bool privatePost;
  // 끼니의 이름표("LUNCH")와 먹은 날("2026-12-09") (JM-143). 글 화면의 "끼니와 날짜" 칸이 처음에 골라 둘 값이다
  // 글쓴 회원(mine)에게만 온다. 남의 글과 비회원의 글, 끼니를 채우기 전의 예전 글은 null이다
  // 서버가 이 칸을 보내기 전(JM-143 배포 전)에도 null이다. 그때 "끼니와 날짜" 칸은 아무것도 골라 두지 않는다
  final String? meal;
  final String? eatenOn;
  // AI 분석 결과. 분석 기록이 없는 옛날 글은 null
  final Analysis? analysis;

  factory PostDetail.fromJson(Map<String, dynamic> json) {
    final analysis = json['analysis'] as Map<String, dynamic>?;
    return PostDetail(
      id: json['id'] as int,
      nickname: json['nickname'] as String,
      memo: json['memo'] as String?,
      imagePath: json['imagePath'] as String?,
      // 읽을 때 한 번에 글자로 바꾼다 (cast는 그릴 때 꺼내면서야 틀린 값을 알아, 글을 받지 못한 화면 대신 그리기 오류가 된다. JM-152 검토)
      imagePaths: (json['imagePaths'] as List<dynamic>?)
          ?.map((each) => each as String)
          .toList(),
      photoHeld: json['photoHeld'] as bool,
      createdAt: DateTime.parse(json['createdAt'] as String),
      viewCount: json['viewCount'] as int,
      likeCount: (json['likeCount'] as num?)?.toInt(),
      passwordPost: json['passwordPost'] as bool? ?? false,
      mine: json['mine'] as bool? ?? false,
      mealLabel: json['mealLabel'] as String?,
      privatePost: json['privatePost'] as bool? ?? false,
      meal: json['meal'] as String?,
      eatenOn: json['eatenOn'] as String?,
      analysis: analysis == null ? null : Analysis.fromJson(analysis),
    );
  }
}

// 웹 글 상세의 분석 칸과 같은 값
class Analysis {
  Analysis({
    required this.status,
    required this.confirmMode,
    required this.aiTotals,
    required this.confirmedTotals,
    required this.foods,
    required this.confidenceLabel,
    required this.comment,
    required this.confirmRows,
    required this.typedAllowed,
  });

  // 분석 상태: PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED
  final String status;
  // 올릴 때 고른 확정 방식: AUTO(AI가 바로 확정), USER(내가 보고 확정, JM-74)
  final String confirmMode;
  // AI의 첫 답의 합계 (AI 줄). 분석이 끝난 글에만 있다
  final Totals? aiTotals;
  // 확정한 합계 (REAL 줄). 확정하지 않았으면 null
  final Totals? confirmedTotals;
  // 음식 표의 줄들
  final List<FoodRow> foods;
  // AI가 얼마나 확신하는지 (높음, 보통, 낮음)
  final String? confidenceLabel;
  // AI의 설명
  final String? comment;
  // 확정 칸의 줄들 (JM-135, 웹의 확정 칸과 같은 재료): 음식마다 후보 셋과 AI가 본 양
  // 확정할 수 있는 글(내가 보고 확정으로 올림, 후보가 있음, 아직 확정 전, 비밀번호로 고치는 글)에만 있고, 나머지는 빈 목록이다
  final List<ConfirmRow> confirmRows;
  // 후보에 없는 음식의 이름을 직접 적을 수 있는지. 직접 적기는 AI를 한 번 더 부르므로 글마다 한 번이고, 쓰면 false가 된다
  final bool typedAllowed;

  // "내가 보고 확정"으로 올린 글인지. 이런 글에만 REAL 줄을 그린다 (웹과 같다)
  bool get userMode => confirmMode == 'USER';

  // 확정을 마쳤는지
  bool get confirmed => confirmedTotals != null;

  factory Analysis.fromJson(Map<String, dynamic> json) {
    final aiTotals = json['aiTotals'] as Map<String, dynamic>?;
    final confirmedTotals = json['confirmedTotals'] as Map<String, dynamic>?;
    final foods = json['foods'] as List<dynamic>? ?? [];
    // JM-135 배포 전의 서버는 두 칸을 보내지 않는다: 확정 칸이 없는 글로 읽는다
    final confirmRows = json['confirmRows'] as List<dynamic>? ?? [];
    return Analysis(
      status: json['status'] as String,
      confirmMode: json['confirmMode'] as String,
      aiTotals: aiTotals == null ? null : Totals.fromJson(aiTotals),
      confirmedTotals: confirmedTotals == null
          ? null
          : Totals.fromJson(confirmedTotals),
      foods: foods
          .map((food) => FoodRow.fromJson(food as Map<String, dynamic>))
          .toList(),
      confidenceLabel: json['confidenceLabel'] as String?,
      comment: json['comment'] as String?,
      confirmRows: confirmRows
          .map((row) => ConfirmRow.fromJson(row as Map<String, dynamic>))
          .toList(),
      typedAllowed: json['typedAllowed'] as bool? ?? false,
    );
  }
}

// 확정 칸의 한 줄 (JM-135, 서버의 FoodAnalysisView.ConfirmRow): 몇 번째 음식인지(0부터), 후보들, AI가 본 양(g)
class ConfirmRow {
  ConfirmRow({
    required this.index,
    required this.options,
    required this.amountG,
  });

  final int index;
  final List<ConfirmOption> options;
  final double amountG;

  factory ConfirmRow.fromJson(Map<String, dynamic> json) {
    final options = json['options'] as List<dynamic>? ?? [];
    return ConfirmRow(
      index: (json['index'] as num).toInt(),
      options: options
          .map(
            (option) => ConfirmOption.fromJson(option as Map<String, dynamic>),
          )
          .toList(),
      amountG: _toDouble(json['amountG']) ?? 0,
    );
  }
}

// 후보 하나: 고를 때 보내는 값("0"이 AI의 첫 답, 그다음 "1", "2"), 음식 이름, 100g당 칼로리
class ConfirmOption {
  ConfirmOption({
    required this.value,
    required this.name,
    required this.kcalPer100g,
  });

  final String value;
  final String name;
  final double kcalPer100g;

  factory ConfirmOption.fromJson(Map<String, dynamic> json) {
    return ConfirmOption(
      value: json['value'] as String,
      name: json['name'] as String,
      kcalPer100g: _toDouble(json['kcalPer100g']) ?? 0,
    );
  }
}

// 확정할 때 음식마다 보내는 값 (JM-135, 서버의 AppPostConfirmForm.Food, 웹 확정 폼의 pick, amount, name과 같다)
// pick: 고른 후보의 값("0", "1", "2"), 직접 적기면 "typed", 이 음식 아님이면 "-1"
// amount: 양(g)을 쓴 그대로 (뺀 음식은 서버가 보지 않는다), name: 직접 적은 이름 (직접 적기가 아니면 빈 글자)
class ConfirmFood {
  ConfirmFood({required this.pick, required this.amount, required this.name});

  final String pick;
  final String amount;
  final String name;

  Map<String, String> toJson() {
    return {'pick': pick, 'amount': amount, 'name': name};
  }
}

// 칼로리와 탄수화물, 단백질, 지방(g). 값이 빠진 칸은 null
class Totals {
  Totals({
    required this.kcal,
    required this.carbsG,
    required this.proteinG,
    required this.fatG,
  });

  final double? kcal;
  final double? carbsG;
  final double? proteinG;
  final double? fatG;

  factory Totals.fromJson(Map<String, dynamic> json) {
    return Totals(
      kcal: _toDouble(json['kcal']),
      carbsG: _toDouble(json['carbsG']),
      proteinG: _toDouble(json['proteinG']),
      fatG: _toDouble(json['fatG']),
    );
  }
}

// AI가 본 음식 하나
// change: NONE(확정 전), SAME(AI와 같음), CHANGED(바꿈: 아래에 REAL 줄), REMOVED(이 음식 아님: confirmed가 null)
class FoodRow {
  FoodRow({required this.ai, required this.confirmed, required this.change});

  final FoodItem ai;
  final FoodItem? confirmed;
  final String change;

  factory FoodRow.fromJson(Map<String, dynamic> json) {
    final confirmed = json['confirmed'] as Map<String, dynamic>?;
    return FoodRow(
      ai: FoodItem.fromJson(json['ai'] as Map<String, dynamic>),
      confirmed: confirmed == null ? null : FoodItem.fromJson(confirmed),
      change: json['change'] as String,
    );
  }
}

// 이름, 양(g), 칼로리, 탄수화물, 단백질, 지방(g)
class FoodItem {
  FoodItem({
    required this.name,
    required this.amountG,
    required this.kcal,
    required this.carbsG,
    required this.proteinG,
    required this.fatG,
  });

  final String name;
  final double amountG;
  final double kcal;
  final double carbsG;
  final double proteinG;
  final double fatG;

  factory FoodItem.fromJson(Map<String, dynamic> json) {
    return FoodItem(
      name: json['name'] as String,
      amountG: _toDouble(json['amountG']) ?? 0,
      kcal: _toDouble(json['kcal']) ?? 0,
      carbsG: _toDouble(json['carbsG']) ?? 0,
      proteinG: _toDouble(json['proteinG']) ?? 0,
      fatG: _toDouble(json['fatG']) ?? 0,
    );
  }
}

// GET /api/tags의 답: 필터 판을 그리는 재료 (JM-123, 서버의 AppTagCatalog)
// 묶음 여섯(종류, 나라, 주식, 주재료, 맵기, 온도)과 태그, 칼로리 범위를 고르는 단위(200)와 끝(3000). 웹의 필터 창과 같은 순서와 이름이다
class TagCatalog {
  TagCatalog({
    required this.groups,
    required this.kcalStep,
    required this.kcalTop,
  });

  final List<TagGroup> groups;
  final int kcalStep;
  final int kcalTop;

  // 주소에 넣는 이름(KOREAN)의 보이는 이름(한식). 모르는 이름이면 받은 이름 그대로
  String labelOf(String value) {
    for (final group in groups) {
      for (final tag in group.tags) {
        if (tag.value == value) {
          return tag.label;
        }
      }
    }
    return value;
  }

  // 고른 태그를 목록의 순서(서버의 순서)로 줄 세운다. 결과 줄과 주소의 순서가 늘 같게
  List<String> ordered(Iterable<String> values) {
    final picked = values.toSet();
    return [
      for (final group in groups)
        for (final tag in group.tags)
          if (picked.contains(tag.value)) tag.value,
    ];
  }

  factory TagCatalog.fromJson(Map<String, dynamic> json) {
    final groups = json['groups'] as List<dynamic>;
    return TagCatalog(
      groups: groups
          .map((group) => TagGroup.fromJson(group as Map<String, dynamic>))
          .toList(),
      kcalStep: json['kcalStep'] as int,
      kcalTop: json['kcalTop'] as int,
    );
  }
}

// 보이는 이름(종류)과 그 묶음의 태그들
class TagGroup {
  TagGroup({required this.label, required this.tags});

  final String label;
  final List<TagItem> tags;

  factory TagGroup.fromJson(Map<String, dynamic> json) {
    final tags = json['tags'] as List<dynamic>;
    return TagGroup(
      label: json['label'] as String,
      tags: tags
          .map((tag) => TagItem.fromJson(tag as Map<String, dynamic>))
          .toList(),
    );
  }
}

// 주소에 넣는 이름(MEAL)과 보이는 이름(식사)
class TagItem {
  TagItem({required this.value, required this.label});

  final String value;
  final String label;

  factory TagItem.fromJson(Map<String, dynamic> json) {
    return TagItem(
      value: json['value'] as String,
      label: json['label'] as String,
    );
  }
}

// GET /api/posts/{id}/comments?cursor=N의 답 (JM-128, 웹 글 상세의 댓글 칸과 같은 값)
class CommentPage {
  CommentPage({
    required this.comments,
    required this.nextCursor,
    required this.totalCount,
  });

  // 이 쪽의 댓글 (오래된 순, 20개까지). 답글은 댓글마다 replies 안에 있다
  final List<PostComment> comments;
  // 다음 쪽을 받을 때 보낼 위치 (이 쪽 마지막 댓글의 번호). 더 없으면 null이고, 그때는 "댓글 더 보기"를 감춘다
  final int? nextCursor;
  // 이 글의 살아 있는 댓글 수 (답글 포함, 웹의 "댓글 N개")
  final int totalCount;

  factory CommentPage.fromJson(Map<String, dynamic> json) {
    final comments = json['comments'] as List<dynamic>;
    return CommentPage(
      comments: comments
          .map(
            (comment) => PostComment.fromJson(comment as Map<String, dynamic>),
          )
          .toList(),
      nextCursor: (json['nextCursor'] as num?)?.toInt(),
      totalCount: (json['totalCount'] as num).toInt(),
    );
  }
}

// 댓글이나 답글 하나 (웹의 댓글 하나와 같은 값)
class PostComment {
  PostComment({
    required this.id,
    required this.nickname,
    required this.content,
    required this.createdAt,
    required this.deletedMessage,
    required this.replies,
    this.passwordComment = true,
    this.mine = false,
  });

  final int id;
  // 닉네임, 내용, 단 시각 (서버는 UTC로 보낸다. 화면에서 휴대폰의 시간대로 바꾼다). 지운 댓글은 셋 다 null이다
  final String? nickname;
  final String? content;
  final DateTime? createdAt;
  // 지운 댓글이면 내용 대신 보여 줄 안내 글 (웹과 같은 글, 예: "작성자에 의해 삭제된 댓글입니다."), 살아 있는 댓글이면 null
  // 지운 댓글은 답글이 남아 있을 때만 이 글로 자리를 지킨다
  final String? deletedMessage;
  // 이 댓글에 달린 답글 (오래된 순). 답글은 한 단계만이라 답글의 replies는 비어 있다
  final List<PostComment> replies;
  // 비회원이 비밀번호로 단 댓글인지 (JM-142, 웹과 같다). 그러면 누구에게나 비밀번호로 지우는 칸이 있다
  // 회원이 단 댓글(false)은 단 회원에게만 비밀번호 없는 삭제가 있고, 남에게는 삭제가 없다. 지운 댓글은 false다
  // 이 칸이 없는 답(옛 서버)이면 전처럼 비밀번호로 지우는 칸을 둔다
  final bool passwordComment;
  // 로그인 값을 실어 받았을 때, 로그인한 회원 자신이 단 댓글인지 (JM-142, 서버가 정한다). 없으면 false
  final bool mine;

  factory PostComment.fromJson(Map<String, dynamic> json) {
    final createdAt = json['createdAt'] as String?;
    final replies = json['replies'] as List<dynamic>? ?? [];
    return PostComment(
      id: (json['id'] as num).toInt(),
      nickname: json['nickname'] as String?,
      content: json['content'] as String?,
      createdAt: createdAt == null ? null : DateTime.parse(createdAt),
      deletedMessage: json['deletedMessage'] as String?,
      replies: replies
          .map((reply) => PostComment.fromJson(reply as Map<String, dynamic>))
          .toList(),
      passwordComment: json['passwordComment'] as bool? ?? true,
      mine: json['mine'] as bool? ?? false,
    );
  }
}

// 글 올리기에 보낼 사진 하나 (JM-130): 고른 사진의 바이트와 보낼 파일 이름
class PickedPhoto {
  PickedPhoto({required this.bytes, required this.fileName});

  final Uint8List bytes;
  // photo.jpg 또는 photo.png (서버는 이름이 아니라 파일 앞의 바이트로 사진인지 본다)
  final String fileName;

  // 파일 앞의 바이트로 이름을 정한다. PNG는 89 50 4E 47로 시작하고, 그 밖은 JPEG로 적는다
  // (고르기 창은 HEIC 같은 다른 형식을 JPEG로 바꿔 준다)
  factory PickedPhoto.of(Uint8List bytes) {
    final png =
        bytes.length >= 4 &&
        bytes[0] == 0x89 &&
        bytes[1] == 0x50 &&
        bytes[2] == 0x4E &&
        bytes[3] == 0x47;
    return PickedPhoto(bytes: bytes, fileName: png ? 'photo.png' : 'photo.jpg');
  }
}

// 글을 올릴 때 보내는 칸들 (JM-130, 웹 글쓰기 폼과 같은 이름)
// 쓴 그대로 보낸다: 앞뒤 빈칸을 떼는 것과 길이 검사, 사진 검사는 서버가 웹과 같은 규칙으로 한다
class PostUpload {
  // 로그인한 회원으로 올리면 nickname과 password를 넣지 않는다 (JM-136)
  PostUpload({
    required this.photos,
    this.nickname,
    this.password,
    required this.memo,
    required this.locationConsent,
    required this.uploadKey,
    this.confirmMode = 'AUTO',
    this.meal,
    this.eatenOn,
    this.visibility,
  });

  // 고른 사진들, 고른 차례대로 (JM-152, 4장까지. 웹 글쓰기와 같은 칸 이름 image로 한 장씩 보낸다)
  // 고르지 않았으면 빈 목록 (서버가 "사진을 골라 주세요."로 답한다)
  final List<PickedPhoto> photos;
  // 비회원의 글의 닉네임. 회원으로 올리면 null이다 (서버가 회원의 닉네임을 쓴다)
  final String? nickname;
  // 비회원의 글을 고치거나 지울 때 필요한 비밀번호 (서버는 해시로만 남긴다). 회원으로 올리면 null이다
  final String? password;
  final String memo;
  // 위치와 촬영 시각 제공 동의 (웹의 체크박스처럼 true나 false를 보낸다)
  final bool locationConsent;
  // 올리기 열쇠 (JM-131, newUploadKey): 같은 올리기를 다시 보낼 때 같은 값을 보낸다.
  // 서버는 이 열쇠로 이미 만든 글이 있으면 새 글을 만들지 않고 그 글의 번호를 준다 (웹 글쓰기는 보내지 않는다)
  final String uploadKey;
  // 칼로리 확정 방식 (JM-135, 웹 글쓰기와 같은 값): AUTO(AI가 바로 확정, 처음 값), USER(AI가 낸 후보를 보고 내가 확정)
  final String confirmMode;
  // 끼니("LUNCH")와 먹은 날("2026-12-09"), 공개(PUBLIC 또는 PRIVATE) (JM-143, 웹의 회원 글쓰기와 같은 칸)
  // 회원으로 올릴 때만 넣는다. 비회원의 글은 null이라 보내지 않는다 (서버도 비회원의 글에서는 보지 않는다)
  final String? meal;
  final String? eatenOn;
  final String? visibility;

  // 로그인한 회원으로 올리는지 (JM-136). 그러면 ApiClient가 로그인 값을 머리글에 싣는다
  bool get asMember => nickname == null && password == null;

  // 사진 밖의 글자 칸들. 회원으로 올리면 닉네임과 비밀번호 칸은 보내지 않는다 (?: 값이 null이면 그 칸을 빼고 만든다)
  Map<String, String> fields() {
    return {
      'nickname': ?nickname,
      'password': ?password,
      'memo': memo,
      'locationConsent': '$locationConsent',
      'uploadKey': uploadKey,
      'confirmMode': confirmMode,
      'meal': ?meal,
      'eatenOn': ?eatenOn,
      'visibility': ?visibility,
    };
  }
}

// 올리기 열쇠를 새로 만든다 (JM-131): 16바이트(128비트)의 난수를 32글자의 16진수(0 ~ 9, a ~ f)로 (서버가 받는 모양)
// Random.secure(): 운영체제가 주는 예측할 수 없는 난수. 다른 기기, 다른 올리기의 열쇠와 겹칠 일이 없다
// random은 테스트가 정해진 난수를 넣을 때만 쓴다
String newUploadKey([Random? random]) {
  final source = random ?? Random.secure();
  final key = StringBuffer();
  for (var i = 0; i < 16; i++) {
    key.write(source.nextInt(256).toRadixString(16).padLeft(2, '0'));
  }
  return key.toString();
}

// 댓글이나 답글을 달 때 보내는 세 칸 (JM-129, 웹의 댓글 폼과 같은 칸)
// 쓴 그대로 보낸다: 앞뒤 빈칸을 떼는 것과 길이 검사는 서버가 웹과 같은 규칙으로 한다
// 로그인한 회원으로 달면 nickname과 password를 넣지 않는다 (JM-142, 웹과 같다)
class CommentInput {
  CommentInput({this.nickname, this.password, required this.content});

  // 비회원의 닉네임. 회원으로 달면 null이다 (서버가 회원의 닉네임을 쓴다)
  final String? nickname;
  // 지울 때 필요한 비밀번호 (서버는 해시로만 남긴다). 회원으로 달면 null이다
  final String? password;
  final String content;

  // 로그인한 회원으로 다는지 (JM-142). 그러면 ApiClient가 로그인 값을 머리글에 싣는다
  bool get asMember => nickname == null && password == null;

  // 회원으로 달면 닉네임과 비밀번호 칸은 보내지 않는다 (?: 값이 null이면 그 칸을 빼고 만든다)
  Map<String, String> toJson() {
    return {'nickname': ?nickname, 'password': ?password, 'content': content};
  }
}

// GET /api/notices?page=N의 답 (JM-134, 웹 공지 목록과 같은 줄, 같은 순서)
class NoticePage {
  NoticePage({
    required this.notices,
    required this.page,
    required this.totalPages,
  });

  // 이 쪽의 줄 (20줄까지, 지운 공지의 자리 포함). 마지막 쪽 뒤의 번호면 빈 목록이다 (앱은 빈 목록을 보고 그만 받는다)
  final List<NoticeSummary> notices;
  // 이 쪽의 번호 (1부터)
  final int page;
  // 전체 쪽 수 (공지가 하나도 없으면 0)
  final int totalPages;

  factory NoticePage.fromJson(Map<String, dynamic> json) {
    final notices = json['notices'] as List<dynamic>;
    return NoticePage(
      notices: notices
          .map(
            (notice) => NoticeSummary.fromJson(notice as Map<String, dynamic>),
          )
          .toList(),
      page: (json['page'] as num).toInt(),
      totalPages: (json['totalPages'] as num).toInt(),
    );
  }
}

// 공지 목록의 한 줄 (웹 목록의 한 줄과 같은 값)
// 지운 공지의 자리(deleted)는 번호만 있다: 분류, 제목, 날짜는 null이고 조회수는 0이다 (웹의 "삭제된 공지입니다." 줄)
class NoticeSummary {
  NoticeSummary({
    required this.id,
    required this.category,
    required this.title,
    required this.date,
    required this.views,
    required this.deleted,
  });

  final int id;
  // 분류 (예: 안내, 업데이트)
  final String? category;
  final String? title;
  // 공지의 날짜. 시각이 없는 한국 날짜라서 시간대를 바꾸지 않는다 (서버는 "2026-12-09"처럼 보낸다)
  final DateTime? date;
  // 웹의 조회수 (앱에서 연 것은 세지 않는다, 기획서 19.3절)
  final int views;
  final bool deleted;

  factory NoticeSummary.fromJson(Map<String, dynamic> json) {
    final date = json['date'] as String?;
    return NoticeSummary(
      id: (json['id'] as num).toInt(),
      category: json['category'] as String?,
      title: json['title'] as String?,
      date: date == null ? null : DateTime.parse(date),
      views: (json['views'] as num).toInt(),
      deleted: json['deleted'] as bool,
    );
  }
}

// GET /api/notices/{id}의 답 (JM-134, 웹 공지 상세와 같은 값)
class NoticeDetail {
  NoticeDetail({
    required this.id,
    required this.category,
    required this.title,
    required this.date,
    required this.views,
    required this.blocks,
  });

  final int id;
  final String category;
  final String title;
  // 목록과 같은 날짜 (시간대를 바꾸지 않는다)
  final DateTime date;
  final int views;
  // 본문 덩어리들 (웹 상세와 같은 순서)
  final List<NoticeBlock> blocks;

  factory NoticeDetail.fromJson(Map<String, dynamic> json) {
    final blocks = json['blocks'] as List<dynamic>;
    return NoticeDetail(
      id: (json['id'] as num).toInt(),
      category: json['category'] as String,
      title: json['title'] as String,
      date: DateTime.parse(json['date'] as String),
      views: (json['views'] as num).toInt(),
      blocks: blocks
          .map((block) => NoticeBlock.fromJson(block as Map<String, dynamic>))
          .toList(),
    );
  }
}

// 공지 본문의 덩어리 하나: items가 비어 있으면 문단 하나(text), 있으면 점 목록 하나(items)
// 공지 파일에서 "- "로 시작한 줄들이 점 목록 하나로 묶여 온다 (서버의 NoticeCatalog.toBlocks)
class NoticeBlock {
  NoticeBlock({required this.text, required this.items});

  final String text;
  final List<String> items;

  // 점 목록인지 (아니면 문단)
  bool get isList => items.isNotEmpty;

  factory NoticeBlock.fromJson(Map<String, dynamic> json) {
    final items = json['items'] as List<dynamic>? ?? [];
    return NoticeBlock(
      text: json['text'] as String? ?? '',
      items: items.map((item) => item as String).toList(),
    );
  }
}

// GET /api/feedbacks?page=N의 답 (JM-134, 웹 피드백 목록과 같은 글, 같은 순서)
class FeedbackPage {
  FeedbackPage({
    required this.feedbacks,
    required this.page,
    required this.totalPages,
  });

  // 이 쪽의 글 (20개까지, 지운 글의 자리 포함). 마지막 쪽 뒤의 번호면 빈 목록이다
  final List<FeedbackSummary> feedbacks;
  final int page;
  // 전체 쪽 수 (글이 하나도 없으면 0)
  final int totalPages;

  factory FeedbackPage.fromJson(Map<String, dynamic> json) {
    final feedbacks = json['feedbacks'] as List<dynamic>;
    return FeedbackPage(
      feedbacks: feedbacks
          .map(
            (feedback) =>
                FeedbackSummary.fromJson(feedback as Map<String, dynamic>),
          )
          .toList(),
      page: (json['page'] as num).toInt(),
      totalPages: (json['totalPages'] as num).toInt(),
    );
  }
}

// 피드백 목록의 한 줄 (웹 목록의 한 줄과 같은 값)
// 지운 피드백의 자리(deleted)는 번호만 있다: 나머지는 null이고 hasReply는 false다 (웹의 "삭제된 피드백입니다." 줄)
class FeedbackSummary {
  FeedbackSummary({
    required this.id,
    required this.title,
    required this.progress,
    required this.progressLabel,
    required this.nickname,
    required this.createdAt,
    required this.hasReply,
    required this.deleted,
  });

  final int id;
  final String? title;
  // 처리 상태의 이름 (RECEIVED, IN_PROGRESS, DONE, ON_HOLD). 배지의 색을 고른다
  final String? progress;
  // 처리 상태의 글자 ("접수", "진행 중", "반영 완료", "보류"). 서버가 웹의 배지와 같은 글자를 보낸다
  final String? progressLabel;
  final String? nickname;
  // 남긴 시각 (서버는 UTC로 보낸다. 화면에서 휴대폰의 시간대로 바꾼다)
  final DateTime? createdAt;
  // 운영자 답변이 하나라도 있는지 (웹의 "답변 있음")
  final bool hasReply;
  final bool deleted;

  factory FeedbackSummary.fromJson(Map<String, dynamic> json) {
    final createdAt = json['createdAt'] as String?;
    return FeedbackSummary(
      id: (json['id'] as num).toInt(),
      title: json['title'] as String?,
      progress: json['progress'] as String?,
      progressLabel: json['progressLabel'] as String?,
      nickname: json['nickname'] as String?,
      createdAt: createdAt == null ? null : DateTime.parse(createdAt),
      hasReply: json['hasReply'] as bool,
      deleted: json['deleted'] as bool,
    );
  }
}

// GET /api/feedbacks/{id}의 답 (JM-134, 웹 피드백 상세와 같은 값)
class FeedbackDetail {
  FeedbackDetail({
    required this.id,
    required this.title,
    required this.content,
    required this.progress,
    required this.progressLabel,
    required this.nickname,
    required this.createdAt,
    required this.replies,
    this.passwordFeedback = true,
    this.mine = false,
  });

  final int id;
  final String title;
  // 쓴 그대로의 내용 (줄바꿈 포함)
  final String content;
  final String progress;
  final String progressLabel;
  final String nickname;
  final DateTime createdAt;
  // 운영자 답변 (달린 순서대로, 지운 답변은 빼고). 없으면 빈 목록
  final List<FeedbackReply> replies;
  // 비회원이 비밀번호로 남긴 피드백인지 (JM-142, 웹과 같다). 그러면 누구에게나 비밀번호로 지우는 칸이 있다
  // 회원이 남긴 피드백(false)은 남긴 회원에게만 비밀번호 없는 삭제가 있고, 남에게는 지우는 칸이 없다
  // 이 칸이 없는 답(옛 서버)이면 전처럼 비밀번호로 지우는 칸을 둔다
  final bool passwordFeedback;
  // 로그인 값을 실어 받았을 때, 로그인한 회원 자신이 남긴 피드백인지 (JM-142, 서버가 정한다). 없으면 false
  final bool mine;

  factory FeedbackDetail.fromJson(Map<String, dynamic> json) {
    final replies = json['replies'] as List<dynamic>;
    return FeedbackDetail(
      id: (json['id'] as num).toInt(),
      title: json['title'] as String,
      content: json['content'] as String,
      progress: json['progress'] as String,
      progressLabel: json['progressLabel'] as String,
      nickname: json['nickname'] as String,
      createdAt: DateTime.parse(json['createdAt'] as String),
      replies: replies
          .map((reply) => FeedbackReply.fromJson(reply as Map<String, dynamic>))
          .toList(),
      passwordFeedback: json['passwordFeedback'] as bool? ?? true,
      mine: json['mine'] as bool? ?? false,
    );
  }
}

// 운영자 답변 하나 (웹 상세의 "운영자 답변" 상자)
class FeedbackReply {
  FeedbackReply({
    required this.id,
    required this.content,
    required this.createdAt,
  });

  final int id;
  final String content;
  final DateTime createdAt;

  factory FeedbackReply.fromJson(Map<String, dynamic> json) {
    return FeedbackReply(
      id: (json['id'] as num).toInt(),
      content: json['content'] as String,
      createdAt: DateTime.parse(json['createdAt'] as String),
    );
  }
}

// 피드백을 남길 때 보내는 네 칸 (JM-134, 웹의 피드백 남기기 폼과 같은 칸)
// 쓴 그대로 보낸다: 앞뒤 빈칸을 떼는 것과 길이 검사는 서버가 웹과 같은 규칙으로 한다
// 로그인한 회원으로 남기면 nickname과 password를 넣지 않는다 (JM-142, 웹과 같다)
class FeedbackInput {
  FeedbackInput({
    required this.title,
    required this.content,
    this.nickname,
    this.password,
  });

  final String title;
  final String content;
  // 비회원의 닉네임. 회원으로 남기면 null이다 (서버가 회원의 닉네임을 쓴다)
  final String? nickname;
  // 지울 때 필요한 비밀번호 (서버는 해시로만 남긴다). 회원으로 남기면 null이다
  final String? password;

  // 로그인한 회원으로 남기는지 (JM-142). 그러면 ApiClient가 로그인 값을 머리글에 싣는다
  bool get asMember => nickname == null && password == null;

  // 회원으로 남기면 닉네임과 비밀번호 칸은 보내지 않는다
  Map<String, String> toJson() {
    return {
      'title': title,
      'content': content,
      'nickname': ?nickname,
      'password': ?password,
    };
  }
}

// GET /api/me/days의 답: 내 기록의 하루 (JM-140). 웹의 내 기록(member/my-days.jsp)에 보이는 값이다
// 칼로리와 g은 서버가 웹 화면처럼 반올림한 정수로 보낸다. 앱은 세 자리마다 쉼표만 찍는다 (formatCount)
class MyDay {
  MyDay({
    required this.day,
    required this.dayLabel,
    required this.today,
    required this.previousDay,
    required this.nextDay,
    required this.totalKcal,
    required this.carbsG,
    required this.proteinG,
    required this.fatG,
    required this.carbsPercent,
    required this.proteinPercent,
    required this.fatPercent,
    required this.aiCount,
    required this.uncountedCount,
    required this.meals,
    required this.compare,
    required this.targetName,
    required this.comp,
    required this.bodyHint,
    required this.hasBody,
  });

  // 보는 날 ("2026-12-09"). 날짜를 옮길 때 서버에 보내는 값과 같은 모양이다
  final String day;
  // 화면에 보이는 날 ("12월 9일 (수)")
  final String dayLabel;
  // 먹은 날로 치는 오늘인지 (새벽 5시 전이면 어제가 오늘이다). 오늘이면 날짜 뒤에 "오늘"이 붙고 다음 날로 갈 수 없다
  final bool today;
  // 전날 ("2026-12-08")
  final String previousDay;
  // 다음 날. 오늘이면 null
  final String? nextDay;
  // 더한 칼로리와 탄단지 g
  final int totalKcal;
  final int carbsG;
  final int proteinG;
  final int fatG;
  // 탄단지를 에너지(1 g에 4, 4, 9 kcal)로 바꾼 비율 (%)
  final int carbsPercent;
  final int proteinPercent;
  final int fatPercent;
  // 더한 글 가운데 확정하지 않아 AI의 첫 답으로 더한 글 수
  final int aiCount;
  // 더하지 못한 글 수 (분석 중이거나 음식으로 보지 않은 글)
  final int uncountedCount;
  // 끼니별 묶음 (글이 있는 끼니만, 아침, 점심, 저녁, 야식, 간식 차례). 비어 있으면 그날 먹은 기록이 없다
  final List<MyMeal> meals;
  // 권장량과 견준 것. 몸 정보로 권장량을 구하지 못하면 null
  final DayCompare? compare;
  // 권장량의 이름 ("권장량" 또는 "감량 목표"). 기록이 없는 날의 "하루 권장량 2,300 kcal"에 쓴다. 권장량이 없으면 null
  final String? targetName;
  // 체성분 기준 줄 (측정이 없거나 권장량이 없으면 null)
  final CompLine? comp;
  // 몸 정보 안내 한 줄 (무엇을 넣으면 되는지). 몸 정보를 다 넣었으면 null
  final String? bodyHint;
  // 몸 정보가 있는지 (안내 뒤의 링크가 "몸 정보 고치기"인지 "몸 정보 넣기"인지)
  final bool hasBody;

  factory MyDay.fromJson(Map<String, dynamic> json) {
    final meals = json['meals'] as List<dynamic>;
    final compare = json['compare'] as Map<String, dynamic>?;
    final comp = json['comp'] as Map<String, dynamic>?;
    return MyDay(
      day: json['day'] as String,
      dayLabel: json['dayLabel'] as String,
      today: json['today'] as bool,
      previousDay: json['previousDay'] as String,
      nextDay: json['nextDay'] as String?,
      totalKcal: (json['totalKcal'] as num).toInt(),
      carbsG: (json['carbsG'] as num).toInt(),
      proteinG: (json['proteinG'] as num).toInt(),
      fatG: (json['fatG'] as num).toInt(),
      carbsPercent: (json['carbsPercent'] as num).toInt(),
      proteinPercent: (json['proteinPercent'] as num).toInt(),
      fatPercent: (json['fatPercent'] as num).toInt(),
      aiCount: (json['aiCount'] as num).toInt(),
      uncountedCount: (json['uncountedCount'] as num).toInt(),
      meals: meals
          .map((meal) => MyMeal.fromJson(meal as Map<String, dynamic>))
          .toList(),
      compare: compare == null ? null : DayCompare.fromJson(compare),
      targetName: json['targetName'] as String?,
      comp: comp == null ? null : CompLine.fromJson(comp),
      bodyHint: json['bodyHint'] as String?,
      hasBody: json['hasBody'] as bool,
    );
  }
}

// 내 기록의 끼니 하나: 끼니 이름 ("아침"), 이 끼니에서 더한 칼로리, 그 끼니의 글 (올린 차례)
class MyMeal {
  MyMeal({required this.label, required this.kcal, required this.items});

  final String label;
  final int kcal;
  final List<MyDayItem> items;

  factory MyMeal.fromJson(Map<String, dynamic> json) {
    final items = json['items'] as List<dynamic>;
    return MyMeal(
      label: json['label'] as String,
      kcal: (json['kcal'] as num).toInt(),
      items: items
          .map((item) => MyDayItem.fromJson(item as Map<String, dynamic>))
          .toList(),
    );
  }
}

// 내 기록의 글 하나
class MyDayItem {
  MyDayItem({
    required this.postId,
    required this.thumbnailPath,
    required this.photoHeld,
    required this.kcal,
    required this.shownBy,
    required this.note,
    required this.privatePost,
  });

  final int postId;
  // 썸네일의 경로 (/images/파일이름). 사진을 가린 글(JM-80)은 null이고 photoHeld가 true다
  final String? thumbnailPath;
  final bool photoHeld;
  // 더한 칼로리. 더하지 못한 글은 null이고 그 까닭이 note에 있다
  final int? kcal;
  // "REAL"(확정한 값) 또는 "AI"(AI의 첫 답). 더하지 못한 글은 null
  final String? shownBy;
  // 더하지 못한 까닭 ("분석 중", "음식이 아님" 등)
  final String? note;
  final bool privatePost;

  factory MyDayItem.fromJson(Map<String, dynamic> json) {
    return MyDayItem(
      postId: (json['postId'] as num).toInt(),
      thumbnailPath: json['thumbnailPath'] as String?,
      photoHeld: json['photoHeld'] as bool,
      kcal: (json['kcal'] as num?)?.toInt(),
      shownBy: json['shownBy'] as String?,
      note: json['note'] as String?,
      privatePost: json['privatePost'] as bool,
    );
  }
}

// 하루를 권장량과 견준 것 (서버의 DayCompare 그대로, 웹의 내 기록과 같은 값)
class DayCompare {
  DayCompare({
    required this.counted,
    required this.eatenKcal,
    required this.targetKcal,
    required this.kcalPercent,
    required this.kcalBar,
    required this.kcalStatus,
    required this.kcalLine,
    required this.macros,
    required this.lackLine,
  });

  // 더한 글이 하나라도 있는지. 없으면 탄단지 줄을 그리지 않는다
  final bool counted;
  // 먹은 칼로리와 권장 칼로리 (반올림한 정수)
  final int eatenKcal;
  final int targetKcal;
  // 먹은 칼로리가 권장의 몇 %인지와 막대의 너비 (0 ~ 100)
  final int kcalPercent;
  final int kcalBar;
  // 지난 날의 한 마디 ("적어요", "알맞아요", "많아요"). 오늘은 null
  final String? kcalStatus;
  // 칼로리 아래 안내 한 줄 ("목표까지 1,500 kcal 남았어요" 등). 없으면 null
  final String? kcalLine;
  // 탄수화물, 단백질, 지방 차례의 줄
  final List<MacroRow> macros;
  // 오늘 지금까지 모자란 것 한 줄. 없으면 null
  final String? lackLine;

  factory DayCompare.fromJson(Map<String, dynamic> json) {
    final macros = json['macros'] as List<dynamic>;
    return DayCompare(
      counted: json['counted'] as bool,
      eatenKcal: (json['eatenKcal'] as num).toInt(),
      targetKcal: (json['targetKcal'] as num).toInt(),
      kcalPercent: (json['kcalPercent'] as num).toInt(),
      kcalBar: (json['kcalBar'] as num).toInt(),
      kcalStatus: json['kcalStatus'] as String?,
      kcalLine: json['kcalLine'] as String?,
      macros: macros
          .map((row) => MacroRow.fromJson(row as Map<String, dynamic>))
          .toList(),
      lackLine: json['lackLine'] as String?,
    );
  }
}

// 탄단지 줄 하나: 먹은 g과 에너지 비율, 권장 범위(에너지적정비율), 띠 위의 점 자리, 한 마디, 권장 g
class MacroRow {
  MacroRow({
    required this.name,
    required this.grams,
    required this.percent,
    required this.from,
    required this.to,
    required this.dot,
    required this.status,
    required this.gramTarget,
    required this.lacking,
  });

  // "탄수화물", "단백질", "지방"
  final String name;
  final int grams;
  // 먹은 탄단지 에너지 가운데 이것의 비율 (%)
  final int percent;
  // 권장 범위 (%): from ~ to
  final int from;
  final int to;
  // 띠 위의 점 자리 (0 ~ 100)
  final int dot;
  // 지난 날의 한 마디 ("적어요", "알맞아요", "많아요"). 오늘은 null
  final String? status;
  // 권장 g ("130 g 이상"). 지방은 없어 null
  final String? gramTarget;
  // 권장 g보다 모자란지 (지난 날만). true면 "부족해요"
  final bool lacking;

  factory MacroRow.fromJson(Map<String, dynamic> json) {
    return MacroRow(
      name: json['name'] as String,
      grams: (json['grams'] as num).toInt(),
      percent: (json['percent'] as num).toInt(),
      from: (json['from'] as num).toInt(),
      to: (json['to'] as num).toInt(),
      dot: (json['dot'] as num).toInt(),
      status: json['status'] as String?,
      gramTarget: json['gramTarget'] as String?,
      lacking: json['lacking'] as bool,
    );
  }
}

// 체성분 기준 줄 (JM-118): 체성분 기준 하루 칼로리, 먹은 칼로리가 그 몇 %인지, 막대의 너비 (0 ~ 100), 쓴 측정의 날 ("12월 7일")
class CompLine {
  CompLine({
    required this.kcal,
    required this.percent,
    required this.bar,
    required this.measuredLabel,
  });

  final int kcal;
  final int percent;
  final int bar;
  final String measuredLabel;

  factory CompLine.fromJson(Map<String, dynamic> json) {
    return CompLine(
      kcal: (json['kcal'] as num).toInt(),
      percent: (json['percent'] as num).toInt(),
      bar: (json['bar'] as num).toInt(),
      measuredLabel: json['measuredLabel'] as String,
    );
  }
}

// GET /api/me/body의 답: 마이페이지의 몸 (JM-144). 웹의 몸 탭(member/my-body.jsp)의 권장량 상자와 몸 정보 칸에 보이는 값이다
// 권장량 상자의 문장은 서버가 웹 화면과 같은 글자로 만들어 보내고 앱은 그대로 그린다 (문구를 고쳐도 앱을 새로 내지 않아도 된다)
// 저장하거나 지운 뒤의 답(POST /api/me/body, /api/me/body/delete)도 같은 모양이고, notice에 웹과 같은 알림이 온다
class MyBody {
  MyBody({
    required this.target,
    required this.nextHint,
    required this.form,
    required this.hasBody,
    required this.consentedOn,
    required this.weightCompHint,
    required this.hasComps,
    required this.compHint,
    required this.yearFrom,
    required this.yearTo,
    required this.adultAge,
    required this.choices,
    required this.notice,
    required this.comps,
    required this.compChart,
    required this.compNotice,
  });

  // 지금의 하루 권장량. 몸 정보가 모자라거나 19세 아래면 null ("아직 권장량이 없어요")
  final BodyTarget? target;
  // 무엇을 넣으면 권장량이 나오거나 더 맞춰지는지 한 줄 (상자 안의 초록 굵은 글). 다 넣었으면 null
  final String? nextHint;
  // 칸에 넣을 저장한 값 (넣지 않은 칸은 null)
  final BodyValues form;
  // 저장한 몸 정보가 있는지. 없으면 처음 저장이라 동의 칸을, 있으면 동의한 날과 "몸 정보 지우기"를 보인다
  final bool hasBody;
  // 몸 정보에 동의한 날 ("2026년 12월 10일"). 몸 정보가 없으면 null
  final String? consentedOn;
  // 권장량에 더 최근인 체성분 측정의 체중을 넣고 있을 때 몸무게 칸 아래의 안내. 아니면 null
  final String? weightCompHint;
  // 체성분 측정이 있는지 ("몸 정보 지우기"의 안내에 체성분은 따로 지운다는 말을 붙인다)
  final bool hasComps;
  // 체성분 칸의 안내 (웹 체성분 칸의 측정 목록 아래 문장과 같은 글자와 조건: 측정이 없다, 권장량이 나오면 함께 보인다,
  // 넣을 칸이 없다, 하루 800 kcal 이하라서 보이지 않는다). 상자에 체성분 기준 줄이 있으면 null
  final String? compHint;
  // 출생 연도 칸 아래 안내의 숫자: 넣을 수 있는 해 (yearFrom ~ yearTo)와 권장량이 나오는 나이
  final int yearFrom;
  final int yearTo;
  final int adultAge;
  // 고르는 칸의 값과 이름 (웹 화면과 같은 차례)
  final BodyChoices choices;
  // 저장하거나 지운 뒤의 알림 ("몸 정보를 저장했어요."). 그냥 받을 때는 null
  final String? notice;
  // 체성분 측정 목록 (JM-147, 최근부터. 웹 몸 화면의 측정 목록과 같은 줄)
  final List<CompRow> comps;
  // 체성분 변화 그래프. 측정이 둘보다 적거나 값이 둘 이상인 그래프가 없으면 null
  final CompChart? compChart;
  // 체성분을 넣고 고치고 지운 뒤의 알림 ("체성분 측정을 저장했어요."). 그 밖에는 null
  final String? compNotice;

  factory MyBody.fromJson(Map<String, dynamic> json) {
    final target = json['target'] as Map<String, dynamic>?;
    return MyBody(
      target: target == null ? null : BodyTarget.fromJson(target),
      nextHint: json['nextHint'] as String?,
      form: BodyValues.fromJson(json['form'] as Map<String, dynamic>),
      hasBody: json['hasBody'] as bool,
      consentedOn: json['consentedOn'] as String?,
      weightCompHint: json['weightCompHint'] as String?,
      hasComps: json['hasComps'] as bool,
      compHint: json['compHint'] as String?,
      yearFrom: (json['yearFrom'] as num).toInt(),
      yearTo: (json['yearTo'] as num).toInt(),
      adultAge: (json['adultAge'] as num).toInt(),
      choices: BodyChoices.fromJson(json['choices'] as Map<String, dynamic>),
      notice: json['notice'] as String?,
      comps: (json['comps'] as List<dynamic>)
          .map((row) => CompRow.fromJson(row as Map<String, dynamic>))
          .toList(),
      compChart: json['compChart'] == null
          ? null
          : CompChart.fromJson(json['compChart'] as Map<String, dynamic>),
      compNotice: json['compNotice'] as String?,
    );
  }
}

// 하루 권장량 (몸의 권장량 상자): 칼로리, 칼로리 옆의 목표 이름(건강 유지면 null), 점을 찍은 줄 둘 (단백질과 탄수화물, 에너지 비율),
// 어떻게 구했는지의 안내, 목표를 어떻게 넣었는지의 초록 줄, 체성분 기준 둘째 줄 (측정이 없으면 null)
class BodyTarget {
  BodyTarget({
    required this.kcal,
    required this.goalLabel,
    required this.lines,
    required this.hints,
    required this.goalNotes,
    required this.comp,
  });

  final int kcal;
  final String? goalLabel;
  final List<String> lines;
  final List<String> hints;
  final List<String> goalNotes;
  final BodyCompTarget? comp;

  factory BodyTarget.fromJson(Map<String, dynamic> json) {
    final comp = json['comp'] as Map<String, dynamic>?;
    return BodyTarget(
      kcal: (json['kcal'] as num).toInt(),
      goalLabel: json['goalLabel'] as String?,
      lines: _strings(json['lines']),
      hints: _strings(json['hints']),
      goalNotes: _strings(json['goalNotes']),
      comp: comp == null ? null : BodyCompTarget.fromJson(comp),
    );
  }
}

// 체성분 기준 하루 칼로리와 그 안내 (어느 측정의 기초대사량에 활동의 PAL을 곱했는지)
class BodyCompTarget {
  BodyCompTarget({required this.kcal, required this.hint});

  final int kcal;
  final String hint;

  factory BodyCompTarget.fromJson(Map<String, dynamic> json) {
    return BodyCompTarget(
      kcal: (json['kcal'] as num).toInt(),
      hint: json['hint'] as String,
    );
  }
}

// 몸 정보 칸의 값 (서버의 BodyForm과 같은 이름). 받을 때는 저장한 값, 보낼 때는 칸에 넣은 값이다
// 고르는 칸(sex 등)은 고른 것의 값("MALE"), 글자 칸은 쓴 그대로. 고르지 않았거나 받은 값이 없으면 null
class BodyValues {
  const BodyValues({
    this.sex,
    this.birthYear,
    this.heightCm,
    this.weightKg,
    this.workStyle,
    this.exerciseBand,
    this.strengthTraining,
    this.goal,
  });

  final String? sex;
  final String? birthYear;
  final String? heightCm;
  final String? weightKg;
  final String? workStyle;
  final String? exerciseBand;
  final String? strengthTraining;
  final String? goal;

  factory BodyValues.fromJson(Map<String, dynamic> json) {
    return BodyValues(
      sex: json['sex'] as String?,
      birthYear: json['birthYear'] as String?,
      heightCm: json['heightCm'] as String?,
      weightKg: json['weightKg'] as String?,
      workStyle: json['workStyle'] as String?,
      exerciseBand: json['exerciseBand'] as String?,
      strengthTraining: json['strengthTraining'] as String?,
      goal: json['goal'] as String?,
    );
  }

  // 저장할 때 보내는 JSON. consent: 처음 저장할 때의 동의 칸 (몸 정보가 있으면 서버가 보지 않는다)
  Map<String, Object?> toJson({required bool consent}) {
    return {
      'sex': sex,
      'birthYear': birthYear,
      'heightCm': heightCm,
      'weightKg': weightKg,
      'workStyle': workStyle,
      'exerciseBand': exerciseBand,
      'strengthTraining': strengthTraining,
      'goal': goal,
      'consent': consent,
    };
  }
}

// 고르는 칸 하나의 값과 이름 (예: "MALE", "남자")
class BodyChoice {
  BodyChoice({required this.value, required this.label});

  final String value;
  final String label;

  factory BodyChoice.fromJson(Map<String, dynamic> json) {
    return BodyChoice(
      value: json['value'] as String,
      label: json['label'] as String,
    );
  }
}

// 몸 정보의 고르는 칸들: 성별, 하루를 어떻게 보내나요, 빠르게 걷기 이상의 운동, 근력운동, 목표
class BodyChoices {
  BodyChoices({
    required this.sex,
    required this.workStyle,
    required this.exerciseBand,
    required this.strengthTraining,
    required this.goal,
  });

  final List<BodyChoice> sex;
  final List<BodyChoice> workStyle;
  final List<BodyChoice> exerciseBand;
  final List<BodyChoice> strengthTraining;
  final List<BodyChoice> goal;

  factory BodyChoices.fromJson(Map<String, dynamic> json) {
    List<BodyChoice> listOf(String name) {
      return (json[name] as List<dynamic>)
          .map((choice) => BodyChoice.fromJson(choice as Map<String, dynamic>))
          .toList();
    }

    return BodyChoices(
      sex: listOf('sex'),
      workStyle: listOf('workStyle'),
      exerciseBand: listOf('exerciseBand'),
      strengthTraining: listOf('strengthTraining'),
      goal: listOf('goal'),
    );
  }
}

// 체성분 측정 목록의 한 줄 (JM-147, 서버의 CompRow. 웹 몸 화면의 목록 한 줄과 같은 값)
// day: 검사일 ("12월 7일", 올해가 아니면 "2025년 12월 7일") / time: 검사 시각 ("07:30", 넣지 않았으면 null)
// weight, muscle, fatPct: 체중, 골격근량, 체지방률 (소수 첫째 자리 "70.0", 비웠으면 null. 화면은 "-")
// device: 기종 (없으면 null) / source: 넣은 방법 ("직접 입력", "결과지 사진", "지난 측정") / flagged: 맞춰 보기에 걸린 채로 저장했는지 ("확인")
class CompRow {
  CompRow({
    required this.id,
    required this.day,
    required this.time,
    required this.weight,
    required this.muscle,
    required this.fatPct,
    required this.device,
    required this.source,
    required this.flagged,
  });

  final int id;
  final String day;
  final String? time;
  final String? weight;
  final String? muscle;
  final String? fatPct;
  final String? device;
  final String source;
  final bool flagged;

  factory CompRow.fromJson(Map<String, dynamic> json) {
    return CompRow(
      id: (json['id'] as num).toInt(),
      day: json['day'] as String,
      time: json['time'] as String?,
      weight: json['weight'] as String?,
      muscle: json['muscle'] as String?,
      fatPct: json['fatPct'] as String?,
      device: json['device'] as String?,
      source: json['source'] as String,
      flagged: json['flagged'] as bool,
    );
  }
}

// 체성분 변화 그래프 (JM-147, 서버의 AppBodyPage.Chart): 가로축 양 끝의 날과 그래프들 (체중, 골격근량, 체지방률 가운데 값이 둘 이상인 것)
class CompChart {
  CompChart({
    required this.firstDay,
    required this.lastDay,
    required this.series,
  });

  final String firstDay;
  final String lastDay;
  final List<CompSeries> series;

  factory CompChart.fromJson(Map<String, dynamic> json) {
    return CompChart(
      firstDay: json['firstDay'] as String,
      lastDay: json['lastDay'] as String,
      series: (json['series'] as List<dynamic>)
          .map((one) => CompSeries.fromJson(one as Map<String, dynamic>))
          .toList(),
    );
  }
}

// 그래프 하나: 이름 ("체중"), 가장 최근 값 ("68.0 kg"), 첫 점과 견준 문구 ("12월 1일보다 -2.1 kg"), 점들 (왼쪽이 오래된 측정)
class CompSeries {
  CompSeries({
    required this.name,
    required this.latest,
    required this.change,
    required this.dots,
  });

  final String name;
  final String latest;
  final String change;
  final List<CompDot> dots;

  factory CompSeries.fromJson(Map<String, dynamic> json) {
    return CompSeries(
      name: json['name'] as String,
      latest: json['latest'] as String,
      change: json['change'] as String,
      dots: (json['dots'] as List<dynamic>)
          .map((dot) => CompDot.fromJson(dot as Map<String, dynamic>))
          .toList(),
    );
  }
}

// 그래프의 점: 그래프 상자 안의 자리 (x, y는 %, 왼쪽 위가 0)와 날짜와 값 ("12월 5일 68.0 kg")
class CompDot {
  CompDot({required this.x, required this.y, required this.label});

  final double x;
  final double y;
  final String label;

  factory CompDot.fromJson(Map<String, dynamic> json) {
    return CompDot(
      x: (json['x'] as num).toDouble(),
      y: (json['y'] as num).toDouble(),
      label: json['label'] as String,
    );
  }
}

// 체성분 측정 하나 (JM-147, GET /api/me/body/compositions/{id}): 고치기 화면의 칸과 맞춰 본 결과
// form: 칸 이름 → 웹 화면의 칸과 같은 글자 (비운 칸은 null. 서버가 계산해 채운 칸도 비워 두고 check.computed로 보인다)
class CompDetail {
  CompDetail({required this.id, required this.form, required this.check});

  final int id;
  final Map<String, String?> form;
  final CompCheck check;

  factory CompDetail.fromJson(Map<String, dynamic> json) {
    return CompDetail(
      id: (json['id'] as num).toInt(),
      form: (json['form'] as Map<String, dynamic>).map(
        (name, value) => MapEntry(name, value as String?),
      ),
      check: CompCheck.fromJson(json['check'] as Map<String, dynamic>),
    );
  }
}

// 칸을 채우고 맞춰 본 결과 (서버의 AppComp.Check. 웹 화면의 노란 칸, 어긋난 검사의 상자, "비워 두어 계산한 값"의 값)
// computed: 비워 두어 서버가 계산한 칸의 값 (칸 이름 → "20.9") / mismatches: 어긋난 검사
class CompCheck {
  CompCheck({required this.computed, required this.mismatches});

  final Map<String, String> computed;
  final List<CompMismatch> mismatches;

  // 노랗게 하고 "확인"을 붙일 칸인지 (어긋난 검사 가운데 하나라도 그 칸을 가리키면)
  bool flagged(String field) {
    return mismatches.any((mismatch) => mismatch.fields.contains(field));
  }

  factory CompCheck.fromJson(Map<String, dynamic> json) {
    return CompCheck(
      computed: (json['computed'] as Map<String, dynamic>).map(
        (name, value) => MapEntry(name, value as String),
      ),
      mismatches: (json['mismatches'] as List<dynamic>)
          .map((one) => CompMismatch.fromJson(one as Map<String, dynamic>))
          .toList(),
    );
  }
}

// 어긋난 검사 하나: 문구와 노랗게 할 칸들
class CompMismatch {
  CompMismatch({required this.message, required this.fields});

  final String message;
  final List<String> fields;

  factory CompMismatch.fromJson(Map<String, dynamic> json) {
    return CompMismatch(
      message: json['message'] as String,
      fields: _strings(json['fields']),
    );
  }
}

// 결과지 사진을 읽은 답 (JM-149, 서버의 AppSheet). 웹의 결과지 확인 화면(body-composition.jsp의 sheet)에 보이는 값과 같다
// form: 칸 이름 → AI가 읽은 값 (읽지 못한 칸은 null. CompDetail.form과 같은 모양이고, 검사일과 시각, 기종도 든다)
// fieldErrors: 읽은 값을 처음부터 검사한 칸의 문구 (AI가 칸의 범위를 넘는 값을 읽었을 때. 칸 이름 → 문구들)
// check: 칸을 채우고 맞춰 본 결과 (칸 검사에 걸렸으면 null) / info: 결과지에서 온 것 (열쇠, 읽은 칸 수, 신장, 신체변화)
class AppSheet {
  AppSheet({
    required this.form,
    required this.fieldErrors,
    required this.check,
    required this.info,
  });

  final Map<String, String?> form;
  final Map<String, List<String>> fieldErrors;
  final CompCheck? check;
  final SheetInfo info;

  factory AppSheet.fromJson(Map<String, dynamic> json) {
    final check = json['check'];
    return AppSheet(
      form: (json['form'] as Map<String, dynamic>).map(
        (name, value) => MapEntry(name, value as String?),
      ),
      fieldErrors: fieldErrorsOf(json['fieldErrors']),
      check: check is Map<String, dynamic> ? CompCheck.fromJson(check) : null,
      info: SheetInfo.fromJson(json['sheet'] as Map<String, dynamic>),
    );
  }
}

// 결과지에서 온 것 (JM-149, 서버의 AppSheet.Info). 저장하지 못한 답(400)에도 다시 구해 온다
// token: 읽은 값의 열쇠 (저장할 때 보낸다. 읽은 지 오래되어 지웠으면 null: 사진과 신체변화를 빼고 칸만 저장한다)
// read: AI가 읽은 숫자 칸 수 / heightCm: 결과지의 신장 ("173.4". 읽지 못했으면 null)
// history: 결과지의 신체변화 줄들 / importable: 그 가운데 가져올 수 있는 줄 수
// hasComps: 이 회원의 측정이 이미 있는지 (없으면 처음 넣는 것이라 동의 칸을 보인다)
class SheetInfo {
  SheetInfo({
    required this.token,
    required this.read,
    required this.heightCm,
    required this.history,
    required this.importable,
    required this.hasComps,
  });

  final String? token;
  final int read;
  final String? heightCm;
  final List<SheetHistoryRow> history;
  final int importable;
  final bool hasComps;

  factory SheetInfo.fromJson(Map<String, dynamic> json) {
    return SheetInfo(
      token: json['token'] as String?,
      read: (json['read'] as num).toInt(),
      heightCm: json['heightCm'] as String?,
      history: (json['history'] as List<dynamic>)
          .map((one) => SheetHistoryRow.fromJson(one as Map<String, dynamic>))
          .toList(),
      importable: (json['importable'] as num).toInt(),
      hasComps: json['hasComps'] as bool,
    );
  }
}

// 결과지의 신체변화 줄 하나 (서버의 AppSheet.History, 웹의 "어떤 측정인지 보기" 목록의 한 줄)
// when: "2026년 10월 27일 00:04" / values: "체중 68.5 kg, 골격근량 30.5 kg, 체지방률 21.0%"
// importable: 가져올 수 있는 줄인지 / note: 가져오지 않는 까닭 ("지금 측정", "이미 있는 날" 등. 없으면 null)
class SheetHistoryRow {
  SheetHistoryRow({
    required this.when,
    required this.values,
    required this.importable,
    required this.note,
  });

  final String when;
  final String values;
  final bool importable;
  final String? note;

  factory SheetHistoryRow.fromJson(Map<String, dynamic> json) {
    return SheetHistoryRow(
      when: json['when'] as String,
      values: json['values'] as String,
      importable: json['importable'] as bool,
      note: json['note'] as String?,
    );
  }
}

// 계정 탭 (JM-154, GET /api/me/account와 POST /api/me/account/nickname의 답, 서버의 AppAccount)
// nickname: 지금 닉네임 (닉네임 칸에 넣는다)
// nextNickname: 다음에 닉네임을 바꿀 수 있는 때 ("12월 8일 18:41", 웹 계정 화면과 같은 글자). 지금 바꿀 수 있으면 null
// notice: 바꾼 뒤의 알림 ("닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요."). 계정 탭을 열 때는 null
class MyAccount {
  const MyAccount({required this.nickname, this.nextNickname, this.notice});

  final String nickname;
  final String? nextNickname;
  final String? notice;

  factory MyAccount.fromJson(Map<String, dynamic> json) {
    return MyAccount(
      nickname: json['nickname'] as String,
      nextNickname: json['nextNickname'] as String?,
      notice: json['notice'] as String?,
    );
  }

  // 닉네임 칸 아래의 안내 (웹 계정 화면의 .hint와 같은 글자)
  String get nicknameHint {
    final next = nextNickname;
    if (next == null) {
      return '하루에 한 번 바꿀 수 있어요.';
    }
    return '$next부터 다시 바꿀 수 있어요.';
  }
}

// 가입이나 비밀번호 찾기를 시작한 답 (JM-155, POST /api/signup, POST /api/find/password)
// ticket: 이 가입이나 찾기의 표. 화면이 들고 있다가 코드를 넣을 때와 다시 받을 때 보낸다 (휴대폰의 보관함에는 남기지 않는다)
// email: 메일을 보낸 주소 (서버가 소문자로 맞춘 값). 코드 칸 위의 "...로 메일을 보냈어요."에 쓴다
class CodeSent {
  const CodeSent({required this.ticket, required this.email});

  final String ticket;
  final String email;

  factory CodeSent.fromJson(Map<String, dynamic> json) {
    return CodeSent(
      ticket: json['ticket'] as String,
      email: json['email'] as String,
    );
  }

  // 개발 로그에 찍혀도 표는 보이지 않게 가린다
  @override
  String toString() {
    return 'CodeSent(ticket: (가림), email: $email)';
  }
}

// 비밀번호 찾기에서 코드를 맞힌 답 (JM-155, POST /api/find/password/code)
// ticket: 새 찾기표 (코드를 맞히면 서버가 표를 새것으로 바꾼다). 새 비밀번호를 정할 때 보낸다
// loginId: 새 비밀번호를 정할 아이디 (새 비밀번호 칸 위의 "아이디 ...의 새 비밀번호를 정해요.")
class CodeChecked {
  const CodeChecked({required this.ticket, required this.loginId});

  final String ticket;
  final String loginId;

  factory CodeChecked.fromJson(Map<String, dynamic> json) {
    return CodeChecked(
      ticket: json['ticket'] as String,
      loginId: json['loginId'] as String,
    );
  }

  @override
  String toString() {
    return 'CodeChecked(ticket: (가림), loginId: $loginId)';
  }
}

// 서버의 칸 문구들 [{"field": "nickname", "message": "..."}, ...]를 "칸 이름 → 문구들"로 묶는다 (한 칸에 문구가 둘일 수 있다)
// 오류 답(ApiException)과 결과지를 읽은 답(AppSheet, JM-149)이 같이 쓴다. 모양이 다른 것은 건너뛴다
Map<String, List<String>> fieldErrorsOf(Object? list) {
  final grouped = <String, List<String>>{};
  if (list is! List) {
    return grouped;
  }
  for (final item in list) {
    if (item is Map && item['field'] is String && item['message'] is String) {
      grouped.putIfAbsent(item['field'] as String, () => []);
      grouped[item['field'] as String]!.add(item['message'] as String);
    }
  }
  return grouped;
}

// 글자 목록 (JSON의 배열)
List<String> _strings(Object? list) {
  return (list as List<dynamic>).map((item) => item as String).toList();
}
