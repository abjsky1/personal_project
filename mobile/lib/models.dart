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
    );
  }

  // 분석 상태와 칼로리, 사진 가림을 상세에서 받은 글로 바꾼 같은 글 (JM-130)
  // 상세에서 분석이 끝난 것을 본 뒤 피드로 돌아오면 카드도 "분석 중"이 아니라 칼로리를 보여 준다
  // 칼로리는 서버의 카드와 같다: 확정했으면 확정한 값, 아니면 AI의 첫 답 (FoodAnalysis.getShownTotalKcal)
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
    required this.photoHeld,
    required this.createdAt,
    required this.viewCount,
    required this.likeCount,
    required this.passwordPost,
    this.mine = false,
    required this.analysis,
  });

  final int id;
  final String nickname;
  // 메모 (없으면 null이나 빈 글자)
  final String? memo;
  // 큰 사진의 경로 (/images/파일이름). 사진을 가린 글은 null이고 photoHeld가 true다
  final String? imagePath;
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
  // AI 분석 결과. 분석 기록이 없는 옛날 글은 null
  final Analysis? analysis;

  factory PostDetail.fromJson(Map<String, dynamic> json) {
    final analysis = json['analysis'] as Map<String, dynamic>?;
    return PostDetail(
      id: json['id'] as int,
      nickname: json['nickname'] as String,
      memo: json['memo'] as String?,
      imagePath: json['imagePath'] as String?,
      photoHeld: json['photoHeld'] as bool,
      createdAt: DateTime.parse(json['createdAt'] as String),
      viewCount: json['viewCount'] as int,
      likeCount: (json['likeCount'] as num?)?.toInt(),
      passwordPost: json['passwordPost'] as bool? ?? false,
      mine: json['mine'] as bool? ?? false,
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
    required this.photo,
    this.nickname,
    this.password,
    required this.memo,
    required this.locationConsent,
    required this.uploadKey,
    this.confirmMode = 'AUTO',
  });

  // 고른 사진. 고르지 않았으면 null (서버가 "사진을 골라 주세요."로 답한다)
  final PickedPhoto? photo;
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
class CommentInput {
  CommentInput({
    required this.nickname,
    required this.password,
    required this.content,
  });

  final String nickname;
  // 지울 때 필요한 비밀번호 (서버는 해시로만 남긴다)
  final String password;
  final String content;

  Map<String, String> toJson() {
    return {'nickname': nickname, 'password': password, 'content': content};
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
class FeedbackInput {
  FeedbackInput({
    required this.title,
    required this.content,
    required this.nickname,
    required this.password,
  });

  final String title;
  final String content;
  final String nickname;
  // 지울 때 필요한 비밀번호 (서버는 해시로만 남긴다)
  final String password;

  Map<String, String> toJson() {
    return {
      'title': title,
      'content': content,
      'nickname': nickname,
      'password': password,
    };
  }
}
