//  [앱 API의 값] 서버가 JSON으로 준 값을 담는 클래스들 (JM-90, 기획서 13절 JSON API 표)
//  칸 이름은 서버의 record(AppFeedPage, AppPostCard, AppPostDetail)와 같다
//  분석 상태(status)와 확정 방식(confirmMode), 음식을 어떻게 했는지(change)는 서버가 보낸 글자 그대로 둔다 (웹 화면의 JSP와 같은 글자로 견준다)

//  [숫자 읽기] JSON의 숫자는 225처럼 정수로도, 212.4처럼 소수로도 오므로 double로 맞춘다. 값이 없으면 null
//  [새 문법] 타입 뒤의 ? (double?, Object?) : null일 수도 있는 타입. ?가 없는 타입에는 null을 넣을 수 없다
//  [새 문법] as num? : 값을 num(정수와 소수를 함께 부르는 타입) 또는 null로 보고 쓴다. 다른 타입이면 오류가 난다
//  [새 문법] ?. : 앞의 값이 null이면 뒤의 메서드를 부르지 않고 null을 돌려준다
//  [새 문법] 이름 앞의 _ : 이 파일 안에서만 쓰는 이름 (자바의 private과 비슷하다)
double? _toDouble(Object? value) {
  return (value as num?)?.toDouble();
}

//  [피드 한 쪽] GET /api/posts?page=N의 답
class FeedPage {
  //  [새 문법] {required this.posts} : 이름을 붙여 넘기는 매개변수. required는 꼭 넘겨야 하고, this.posts는 받은 값을 같은 이름의 칸에 바로 넣는다
  FeedPage({required this.posts, required this.page, required this.totalPages});

  //  이 쪽의 글. 마지막 쪽 뒤의 번호면 빈 목록이다 (앱은 빈 목록을 보고 그만 받는다)
  final List<FeedPost> posts;
  //  이 쪽의 번호 (1부터)
  final int page;
  //  전체 쪽 수 (글이 하나도 없으면 0)
  final int totalPages;

  //  [새 문법] factory : 값을 읽어 객체를 만들어 돌려주는 생성자. FeedPage.fromJson(json)처럼 부른다
  //  [새 문법] dynamic : 어떤 타입이든 담는 타입. JSON은 칸마다 타입이 달라서 이렇게 받는다
  factory FeedPage.fromJson(Map<String, dynamic> json) {
    final posts = json['posts'] as List<dynamic>;
    return FeedPage(
      //  [새 문법] .map(...).toList() : 목록의 값마다 함수를 불러 그 결과로 새 목록을 만든다 (자바 스트림의 map과 같다)
      posts: posts
          .map((post) => FeedPost.fromJson(post as Map<String, dynamic>))
          .toList(),
      page: json['page'] as int,
      totalPages: json['totalPages'] as int,
    );
  }
}

//  [피드 카드] 피드에 보이는 글 하나 (웹 피드 카드와 같은 기준의 값)
class FeedPost {
  FeedPost({
    required this.id,
    required this.nickname,
    required this.thumbnailPath,
    required this.photoHeld,
    required this.analysisStatus,
    required this.totalKcal,
    required this.createdAt,
  });

  final int id;
  final String nickname;
  //  썸네일의 경로 (/images/파일이름). 사진을 가린 글(JM-80)은 null이고 photoHeld가 true다
  final String? thumbnailPath;
  final bool photoHeld;
  //  분석 상태: PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED. 분석 기록이 없는 옛날 글은 null
  final String? analysisStatus;
  //  보여 줄 칼로리 (확정했으면 확정한 값, 아니면 AI의 첫 답). 분석 기록이 없는 글은 null
  final double? totalKcal;
  //  올린 시각 (서버는 UTC로 보낸다. 화면에서 휴대폰의 시간대로 바꾼다)
  final DateTime createdAt;

  factory FeedPost.fromJson(Map<String, dynamic> json) {
    return FeedPost(
      id: json['id'] as int,
      nickname: json['nickname'] as String,
      thumbnailPath: json['thumbnailPath'] as String?,
      photoHeld: json['photoHeld'] as bool,
      analysisStatus: json['analysisStatus'] as String?,
      totalKcal: _toDouble(json['totalKcal']),
      createdAt: DateTime.parse(json['createdAt'] as String),
    );
  }
}

//  [글 상세] GET /api/posts/{id}의 답 (웹 글 상세에 보이는 값)
class PostDetail {
  PostDetail({
    required this.id,
    required this.nickname,
    required this.memo,
    required this.imagePath,
    required this.photoHeld,
    required this.createdAt,
    required this.viewCount,
    required this.analysis,
  });

  final int id;
  final String nickname;
  //  메모 (없으면 null이나 빈 글자)
  final String? memo;
  //  큰 사진의 경로 (/images/파일이름). 사진을 가린 글은 null이고 photoHeld가 true다
  final String? imagePath;
  final bool photoHeld;
  final DateTime createdAt;
  //  웹 조회수 (앱에서 연 것은 여기에 더하지 않고 따로 센다, 기획서 19.3절)
  final int viewCount;
  //  AI 분석 결과. 분석 기록이 없는 옛날 글은 null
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
      analysis: analysis == null ? null : Analysis.fromJson(analysis),
    );
  }
}

//  [분석 결과] 웹 글 상세의 분석 칸과 같은 값
class Analysis {
  Analysis({
    required this.status,
    required this.confirmMode,
    required this.aiTotals,
    required this.confirmedTotals,
    required this.foods,
    required this.confidenceLabel,
    required this.comment,
  });

  //  분석 상태: PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED
  final String status;
  //  올릴 때 고른 확정 방식: AUTO(AI가 바로 확정), USER(내가 보고 확정, JM-74)
  final String confirmMode;
  //  AI의 첫 답의 합계 (AI 줄). 분석이 끝난 글에만 있다
  final Totals? aiTotals;
  //  확정한 합계 (REAL 줄). 확정하지 않았으면 null
  final Totals? confirmedTotals;
  //  음식 표의 줄들
  final List<FoodRow> foods;
  //  AI가 얼마나 확신하는지 (높음, 보통, 낮음)
  final String? confidenceLabel;
  //  AI의 설명
  final String? comment;

  //  [새 문법] get : 칸처럼 괄호 없이 읽는 메서드. analysis.userMode처럼 부른다
  //  "내가 보고 확정"으로 올린 글인지. 이런 글에만 REAL 줄을 그린다 (웹과 같다)
  bool get userMode => confirmMode == 'USER';

  //  확정을 마쳤는지
  bool get confirmed => confirmedTotals != null;

  factory Analysis.fromJson(Map<String, dynamic> json) {
    final aiTotals = json['aiTotals'] as Map<String, dynamic>?;
    final confirmedTotals = json['confirmedTotals'] as Map<String, dynamic>?;
    //  [새 문법] ?? : 앞의 값이 null이면 뒤의 값을 쓴다
    final foods = json['foods'] as List<dynamic>? ?? [];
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
    );
  }
}

//  [합계 한 줄] 칼로리와 탄수화물, 단백질, 지방(g). 값이 빠진 칸은 null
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

//  [음식 표의 한 줄] AI가 본 음식 하나
//  change: NONE(확정 전), SAME(AI와 같음), CHANGED(바꿈: 아래에 REAL 줄), REMOVED(이 음식 아님: confirmed가 null)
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

//  [음식 하나] 이름, 양(g), 칼로리, 탄수화물, 단백질, 지방(g)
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
