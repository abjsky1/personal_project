import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'formats.dart';
import 'meal_fields.dart';
import 'models.dart';
import 'styles.dart';

// 글을 올린 사람이 고치는 칸들 (JM-135). 웹 글 상세의 메모 수정, 글 삭제, 확정하기와 같은 칸, 같은 문구, 같은 모양이다 (값은 app.css)
// - 메모 아래의 "메모 수정", "글 삭제" (.post-actions): 누르면 그 자리에 칸이 펼쳐진다. 하나를 펼치면 다른 하나는 접힌다
// - 분석 칸 아래의 "후보에서 고르거나 직접 적어서 확정하기" (.analysis-confirm): 음식마다 후보를 고르거나 이름을 직접 적고 양을 고친다
// 비밀번호로 고치는 글(비회원의 글)과, 이 앱에 로그인한 회원 자신의 글(JM-136, 내 글)에 나온다
// 내 글이면 비밀번호 칸이 없다 (웹에서 로그인한 글쓴이가 보는 칸과 같다. 서버는 로그인 값으로 글쓴이인지 본다)
// 내 글에는 "끼니와 날짜", "공개 바꾸기"도 있다 (JM-143, 웹 글 화면에서 글쓴 회원만 보는 칸)
// 칸에 쓴 것과 보내는 중인지는 아래의 MemoDraft, ConfirmDraft(그리고 댓글과 같은 DeleteDraft)가 들고 있고, 글 상세가 지킨다
// 보내고 받는 일은 글 상세(PostDetailPage)가 맡는다

// 비밀번호 칸을 비우고 누른 때의 문구 (웹의 메모 수정이 서버에서 받는 문구와 같다, 서버의 PostMemoForm.PASSWORD_REQUIRED)
// 웹은 브라우저가 빈 비밀번호 칸을 막는다 (required). 앱은 보내기 전에 이 문구로 막는다
const String passwordRequiredText = '비밀번호를 입력해 주세요.';

// 확정할 값이 맞지 않을 때의 문구 (서버의 ErrorCode.INVALID_CONFIRMATION과 같은 문구)
// 웹은 브라우저가 칸의 규칙(양은 1부터 5,000, 직접 적는 이름은 꼭)으로 막는다. 앱은 보내기 전에 이 문구로 막는다
const String invalidConfirmText =
    '확정할 수 없는 값이에요. 양은 1g부터 5,000g까지, 직접 적는 이름은 30자까지 적고, 음식은 하나 이상 남겨 주세요.';

// 메모 아래에서 펼칠 수 있는 칸 (끼니와 날짜, 공개 바꾸기는 내 글에만, JM-143)
enum PostAction { memo, delete, meal, visibility }

// 내 글을 로그인으로 고치려는데 그럴 수 없게 됐다는 답인지 (JM-136)
// 로그인이 끝남(401 LOGIN_EXPIRED: 웹에서 다른 기기 모두 로그아웃, 비밀번호 바꿈, 30일 지남), 내 글이 아님(403 NOT_POST_OWNER)
bool lostOwnership(ApiException error) {
  return error.code == 'LOGIN_EXPIRED' || error.code == 'NOT_POST_OWNER';
}

// 메모 수정 칸의 입력과 상태
class MemoDraft {
  final TextEditingController memo = TextEditingController();
  final TextEditingController password = TextEditingController();
  // 지금의 메모를 칸에 채웠는지. 처음 펼칠 때 채우고, 접었다 다시 펼쳐도 고쳐 쓰던 것은 그대로 둔다 (웹의 details와 같다)
  // 저장하면 다시 false로 돌려, 다음에 펼칠 때 저장한 메모를 채운다
  bool filled = false;
  // 서버가 준 칸마다의 문구 (칸 이름 memo, password → 문구들)
  Map<String, List<String>> fieldErrors = {};
  // 칸과 상관없는 실패 문구 (비밀번호가 틀림, 보내지 못함). 없으면 null
  String? failure;
  // 보내고 답을 기다리는 중인지 (그동안 또 보내지 못하게 단추를 막는다)
  bool sending = false;
  // 문구를 그린 자리. 실패하면 글 상세가 이 문구가 보이게 화면을 움직인다
  final GlobalKey messageKey = GlobalKey();

  // 칸 아래에 보일 문구들: 메모 칸, 비밀번호 칸의 문구, 그 밖의 실패 차례로
  List<String> get messages {
    return [...?fieldErrors['memo'], ...?fieldErrors['password'], ?failure];
  }

  // 보내기 전에 지난 문구를 지운다
  void clearMessages() {
    fieldErrors = {};
    failure = null;
  }

  void dispose() {
    memo.dispose();
    password.dispose();
  }
}

// 끼니와 날짜 칸의 입력과 상태 (JM-143)
class MealDraft {
  // 고른 끼니("LUNCH")와 먹은 날. 끼니를 채우기 전의 예전 글은 null이라 아무것도 골라져 있지 않다 (웹과 같다)
  String? meal;
  DateTime? day;
  // 지금의 끼니와 날짜를 칸에 채웠는지 (MemoDraft.filled와 같다: 접었다 다시 펼쳐도 고르던 것은 그대로 둔다)
  bool filled = false;
  // 서버가 준 칸마다의 문구 (칸 이름 meal, eatenOn → 문구들)
  Map<String, List<String>> fieldErrors = {};
  // 칸과 상관없는 실패 문구 (보내지 못함). 없으면 null
  String? failure;
  // 보내고 답을 기다리는 중인지
  bool sending = false;
  // 문구를 그린 자리 (MemoDraft.messageKey와 같다)
  final GlobalKey messageKey = GlobalKey();

  // 칸 아래에 보일 문구들: 끼니, 먹은 날, 그 밖의 실패 차례로
  List<String> get messages {
    return [...?fieldErrors['meal'], ...?fieldErrors['eatenOn'], ?failure];
  }

  // 보내기 전에 지난 문구를 지운다
  void clearMessages() {
    fieldErrors = {};
    failure = null;
  }

  // 글의 지금 끼니와 날짜를 채운다 (처음 펼칠 때)
  void fill(PostDetail post) {
    meal = post.meal;
    day = parseMealDay(post.eatenOn);
    filled = true;
  }
}

// 공개 바꾸기 칸의 상태 (JM-143)
class VisibilityDraft {
  // 바꾸지 못했을 때의 문구. 없으면 null
  String? failure;
  // 보내고 답을 기다리는 중인지
  bool sending = false;
  // 문구를 그린 자리
  final GlobalKey messageKey = GlobalKey();
}

// 확정 칸의 입력과 상태: 음식마다의 줄과 비밀번호
class ConfirmDraft {
  // trusted: 비밀번호를 묻지 않는지 (웹의 confirmTrusted). 그러면 칸을 처음부터 펼친다 (웹과 같다)
  //   이 앱에서 방금 올린 글이거나, 로그인한 회원 자신의 글(mine)이다
  // mine: 로그인한 회원 자신의 글이라 비밀번호 대신 로그인으로 확정하는지 (JM-136). 그러면 trusted도 true다
  ConfirmDraft(
    List<ConfirmRow> rows, {
    required bool trusted,
    this.mine = false,
  }) : rows = [for (final row in rows) ConfirmRowDraft(row)],
       trusted = trusted || mine,
       open = trusted || mine;

  final List<ConfirmRowDraft> rows;
  final TextEditingController password = TextEditingController();
  bool trusted;
  final bool mine;
  // 칸을 펼쳤는지
  bool open;
  // 확정하지 못했을 때의 문구. 없으면 null
  String? error;
  // 보내고 답을 기다리는 중인지
  bool sending = false;
  // 보내는 동안 단추에 쓸 글 (웹처럼 직접 적은 음식이 있으면 "AI가 계산하는 중…", 아니면 "확정하는 중…")
  String busyText = '확정하는 중…';
  // 문구를 그린 자리 (MemoDraft.messageKey와 같다)
  final GlobalKey messageKey = GlobalKey();

  // 서버가 준 줄들과 같은 칸인지 (음식 수와 음식마다의 후보 수). 다르면 글 상세가 새로 만든다
  bool matches(List<ConfirmRow> serverRows) {
    if (serverRows.length != rows.length) {
      return false;
    }
    for (var i = 0; i < rows.length; i++) {
      if (serverRows[i].options.length != rows[i].row.options.length) {
        return false;
      }
    }
    return true;
  }

  // 직접 적은 음식이 있는지
  bool get hasTyped => rows.any((row) => row.typed);

  // 직접 적기를 더 쓸 수 없게 된 글이면(직접 적기를 한 번 써서 typedAllowed가 false) 직접 적기를 고른 줄을 AI의 첫 답으로 돌린다
  // 웹도 그 선택지가 사라져 첫 후보가 골라진다. 적어 둔 양은 그대로 둔다
  void dropTyped() {
    for (final row in rows) {
      if (row.typed) {
        row.pick = '0';
      }
    }
  }

  // 보내기 전에 값을 본다 (웹은 브라우저가 칸의 규칙으로 막는다. 서버도 같은 규칙으로 다시 본다)
  // 뺀 음식이 아닌 줄은 양이 1부터 5,000까지여야 하고, 직접 적는 줄은 이름이 있어야 하고, 음식은 하나 이상 남아야 한다
  // 이름의 길이(30자)는 칸이 막는다 (이모지를 세는 법이 달라 넘치면 서버가 같은 문구로 막는다)
  bool get valid {
    var kept = 0;
    for (final row in rows) {
      if (row.removed) {
        continue;
      }
      kept++;
      final grams = int.tryParse(row.amount.text);
      if (grams == null || grams < 1 || grams > 5000) {
        return false;
      }
      if (row.typed && row.name.text.trim().isEmpty) {
        return false;
      }
    }
    return kept > 0;
  }

  // 서버에 보낼 값들 (음식 차례대로). 직접 적기가 아닌 줄의 이름은 보내지 않는다 (빈 글자)
  List<ConfirmFood> foods() {
    return [
      for (final row in rows)
        ConfirmFood(
          pick: row.pick,
          amount: row.amount.text,
          name: row.typed ? row.name.text : '',
        ),
    ];
  }

  void dispose() {
    for (final row in rows) {
      row.dispose();
    }
    password.dispose();
  }
}

// 확정 칸의 한 줄: 고른 것(처음에는 AI의 첫 답 "0"), 양(처음에는 AI가 본 양), 직접 적는 이름
class ConfirmRowDraft {
  // 양은 웹(fmt:formatNumber)과 같이 반올림한 정수로 채운다
  ConfirmRowDraft(this.row)
    : amount = TextEditingController(text: '${roundHalfEven(row.amountG)}');

  final ConfirmRow row;
  String pick = '0';
  final TextEditingController amount;
  final TextEditingController name = TextEditingController();

  // 이 음식 아님 (빼기)
  bool get removed => pick == '-1';

  // 후보에 없어요 (직접 적기)
  bool get typed => pick == 'typed';

  // 지금 고른 대로면 몇 kcal인지: 100g당 칼로리 × 양 ÷ 100을 반올림 (웹의 미리 보기와 같은 계산)
  // 보여 주기만 하는 숫자다. 확정할 때는 서버가 저장해 둔 후보로 다시 계산한다
  // 뺀 음식은 0, 직접 적은 음식은 확정할 때 AI가 계산해서 여기서는 0이다
  int get kcal {
    if (removed || typed) {
      return 0;
    }
    final grams = int.tryParse(amount.text) ?? 0;
    for (final option in row.options) {
      if (option.value == pick) {
        return (option.kcalPer100g * grams / 100).round();
      }
    }
    return 0;
  }

  void dispose() {
    amount.dispose();
    name.dispose();
  }
}

// 메모를 고치지 못했을 때의 문구 (칸 검사가 아닌 실패). 비밀번호가 틀리면 서버의 문구를 그대로 (웹과 같은 "비밀번호가 맞지 않습니다.")
// 답을 받지 못했으면 다시 저장해도 된다 (같은 메모를 두 번 저장해도 결과는 같다)
String memoFailureText(Object error) {
  if (error is ApiException && error.statusCode == 403) {
    return error.message ?? '비밀번호가 맞지 않습니다.';
  } else if (error is! ApiException) {
    return '답을 받지 못했어요. 잠시 뒤에 다시 저장해 주세요.';
  } else {
    return '메모를 고치지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 끼니와 날짜, 공개를 바꾸지 못했을 때의 문구 (JM-143. 칸 검사가 아닌 실패)
// 답을 받지 못했으면 다시 눌러도 된다 (같은 값을 두 번 보내도 결과는 같다)
String mealFailureText(Object error) {
  if (error is! ApiException) {
    return '답을 받지 못했어요. 잠시 뒤에 다시 저장해 주세요.';
  } else {
    return '끼니와 날짜를 고치지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

String visibilityFailureText(Object error) {
  if (error is! ApiException) {
    return '답을 받지 못했어요. 잠시 뒤에 다시 눌러 주세요.';
  } else {
    return '공개를 바꾸지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 글을 지우지 못했을 때의 문구. 비밀번호가 틀리면 서버의 문구를 그대로
// 답을 받지 못했으면 글 상세가 글을 다시 받아 본다 (지워졌으면 "없는 글이거나 지운 글이에요." 화면이 된다)
String postDeleteFailureText(Object error) {
  if (error is ApiException && error.statusCode == 403) {
    return error.message ?? '비밀번호가 맞지 않습니다.';
  } else if (error is! ApiException) {
    return '답을 받지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  } else {
    return '글을 지우지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 확정됐는지 모르는 실패인지: 답을 받지 못했거나, 서버 앞단(nginx)이나 서버가 까닭을 말하지 않고 실패했다(5xx)
// 서버 앞단의 502, 504는 오류 JSON이 없고(code가 null), 서버의 500은 INTERNAL_ERROR다. 확정한 뒤에 실패했을 수도 있다 (JM-135 검토)
// AI의 실패(502 TYPED_AI_FAILED, 503 TYPED_AI_UNAVAILABLE)는 까닭이 있는 실패라 여기에 들지 않는다
bool confirmOutcomeUnknown(Object error) {
  if (error is! ApiException) {
    return true;
  }
  return error.statusCode >= 500 &&
      (error.code == null || error.code == 'INTERNAL_ERROR');
}

// 확정하지 못했을 때의 문구. 서버가 준 문구가 있으면 그대로 (웹이 확정 칸에 보여 주는 문구와 같다)
// 확정됐는지 모르면 글 상세가 글을 다시 받아 두니, 확정되지 않았으면 다시 누르라고 한다
// (확정은 한 번뿐이라 두 번 눌러도 두 번 확정되지 않는다. 이미 확정됐으면 서버가 "이미 확정한 글입니다."로 답한다)
// typed: 보낸 값에 직접 적은 음식이 있었는지. 그러면 서버가 아직 AI의 답을 기다리고 있을 수 있다 (길게는 35초쯤).
// 그사이 다시 받은 확정 칸은 직접 적기가 없어진 채라, 바로 다시 누르면 후보로만 확정될 수 있어 기다렸다가 당겨 보라고 한다 (JM-135 검토)
String confirmFailureText(Object error, {bool typed = false}) {
  if (confirmOutcomeUnknown(error)) {
    return typed
        ? '답을 받지 못해 확정됐는지 알 수 없어요. 직접 적은 음식은 AI가 계산하는 데 30초쯤 걸릴 수 있으니, 잠시 뒤에 당겨서 확인해 주세요.'
        : '답을 받지 못해 확정됐는지 알 수 없어요. 확정되지 않았으면 다시 눌러 주세요.';
  } else if (error is ApiException && error.message != null) {
    return error.message!;
  } else {
    return '확정하지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 보내기 전에 한 번 더 묻는다 (웹의 confirm() 창과 같은 질문, 단추도 브라우저처럼 [취소] [확인]). [확인]이면 true
Future<bool> askBeforeSending(BuildContext context, String question) async {
  final answer = await showDialog<bool>(
    context: context,
    builder: (context) => AlertDialog(
      content: Text(question, style: const TextStyle(fontSize: 16)),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(false),
          child: const Text('취소'),
        ),
        TextButton(
          onPressed: () => Navigator.of(context).pop(true),
          child: const Text('확인'),
        ),
      ],
    ),
  );
  return answer ?? false;
}

// 메모 아래의 "메모 수정", "글 삭제" (웹의 .post-actions: 댓글의 "답글", "삭제"와 같은 모양)
// 내 글이면 그 뒤에 "끼니와 날짜 (점심, 12월 9일)", "공개 바꾸기"도 있다 (JM-143. mealForm, visibilityForm이 있을 때)
// 접힌 것들은 한 줄에 이어 놓고 (사이 12, 넘치면 다음 줄), 펼친 것은 웹처럼 혼자 한 줄을 쓰고 펼친 칸이 그 아래에 온다
// 하나를 펼치면 다른 것은 접힌다 (웹의 같은 name을 단 details와 같다)
class PostActions extends StatelessWidget {
  const PostActions({
    super.key,
    required this.open,
    required this.onToggle,
    required this.memoForm,
    required this.deleteForm,
    this.mealText,
    this.mealForm,
    this.visibilityForm,
  });

  // 펼친 칸 (접혀 있으면 null)
  final PostAction? open;
  final ValueChanged<PostAction> onToggle;
  final Widget memoForm;
  final Widget deleteForm;
  // "끼니와 날짜" 글자 (괄호 안에 지금의 끼니와 날짜. mealToggleText)
  final String? mealText;
  // 끼니와 날짜 칸, 공개 바꾸기 칸 (내 글에만. 없으면 그 글자도 없다)
  final Widget? mealForm;
  final Widget? visibilityForm;

  @override
  Widget build(BuildContext context) {
    final meal = mealForm;
    final visibility = visibilityForm;
    final actions = <(PostAction, String, Widget)>[
      (PostAction.memo, '메모 수정', memoForm),
      (PostAction.delete, '글 삭제', deleteForm),
      if (meal != null) (PostAction.meal, mealText ?? '끼니와 날짜', meal),
      if (visibility != null) (PostAction.visibility, '공개 바꾸기', visibility),
    ];
    final children = <Widget>[];
    var closed = <Widget>[];
    // 모아 둔 접힌 글자들을 한 줄(넘치면 다음 줄)로 놓는다
    void addClosed() {
      if (closed.isNotEmpty) {
        children.add(Wrap(spacing: 12, children: closed));
        closed = [];
      }
    }

    for (final (action, text, form) in actions) {
      final toggle = ActionToggle(
        text: text,
        open: open == action,
        onTap: () => onToggle(action),
      );
      if (open == action) {
        addClosed();
        children.add(Align(alignment: Alignment.centerLeft, child: toggle));
        children.add(form);
      } else {
        closed.add(toggle);
      }
    }
    addClosed();
    if (children.length == 1) {
      return children.first;
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: children,
    );
  }
}

// "끼니와 날짜"의 글자 (JM-143, 웹과 같다): 먹은 날이 있으면 괄호 안에 끼니와 날짜 ("끼니와 날짜 (점심, 12월 9일)")
// 끼니를 채우기 전의 예전 글은 괄호가 없다
String mealToggleText(PostDetail post) {
  final day = parseMealDay(post.eatenOn);
  if (day == null) {
    return '끼니와 날짜';
  }
  var label = '';
  for (final (meal, name) in mealChoices) {
    if (meal == post.meal) {
      label = name;
    }
  }
  return '끼니와 날짜 ($label, ${day.month}월 ${day.day}일)';
}

// 끼니와 날짜 칸 (JM-143, 웹의 .post-meal-form): 끼니 다섯을 한 줄에 이어 놓고(넘치면 다음 줄),
// 그 아래 한 줄에 먹은 날 칸과 작은 [저장], 그 아래 안내와 문구 (웹의 칸 사이 8)
// 먹은 날 칸을 누르면 날짜 고르기 창 (1년 전부터 오늘까지. 1년이 지난 글은 그 글의 날짜부터, 웹과 같다)
// onSubmit이 null이면(보내는 중) 단추를 누를 수 없고, 단추는 "저장하는 중…"이 된다
class MealEditForm extends StatelessWidget {
  const MealEditForm({
    super.key,
    required this.draft,
    required this.onMeal,
    required this.onDay,
    this.onSubmit,
  });

  final MealDraft draft;
  final ValueChanged<String> onMeal;
  final VoidCallback onDay;
  final VoidCallback? onSubmit;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          MealChoice(
            value: draft.meal,
            onChanged: draft.sending ? null : onMeal,
          ),
          const SizedBox(height: 8),
          // 한 줄에 놓고, 자리가 모자라면 [저장]을 다음 줄로 내린다 (JM-143 PR 전 검토: 폭 360의 휴대폰에서 글자를 1.5배로
          // 키우면 Row가 108만큼 넘쳐 [저장하는 중…]이 잘렸다). 날짜 칸은 안에서 Align으로 줄의 폭을 다 차지하려 해서
          // IntrinsicWidth로 글자 폭만큼만 쓰게 한다 (Row 안에서와 같은 크기)
          Wrap(
            spacing: 8,
            runSpacing: 8,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              IntrinsicWidth(
                child: MealDayBox(
                  day: draft.day,
                  onTap: draft.sending ? null : onDay,
                ),
              ),
              SmallButton(
                text: draft.sending ? '저장하는 중…' : '저장',
                color: AppColors.green,
                onPressed: onSubmit,
              ),
            ],
          ),
          const Padding(
            padding: EdgeInsets.only(top: 4),
            child: Hint(mealHintText),
          ),
          FieldErrors(draft.messages, key: draft.messageKey),
        ],
      ),
    );
  }
}

// 공개 바꾸기 칸 (JM-143, 웹의 .post-visibility-form): 작은 초록 단추 하나와 그 아래 안내
// 나만 보기 글이면 [모두에게 공개하기], 공개 글이면 [나만 보기로 바꾸기]. 웹처럼 다시 묻지 않는다 (언제든 되돌릴 수 있다)
// onSubmit이 null이면(보내는 중) 단추를 누를 수 없고, 단추는 "바꾸는 중…"이 된다
class VisibilityForm extends StatelessWidget {
  const VisibilityForm({
    super.key,
    required this.draft,
    required this.privatePost,
    this.onSubmit,
  });

  final VisibilityDraft draft;
  final bool privatePost;
  final VoidCallback? onSubmit;

  @override
  Widget build(BuildContext context) {
    final failure = draft.failure;
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Align(
            alignment: Alignment.centerLeft,
            child: SmallButton(
              text: draft.sending
                  ? '바꾸는 중…'
                  : (privatePost ? '모두에게 공개하기' : '나만 보기로 바꾸기'),
              color: AppColors.green,
              onPressed: onSubmit,
            ),
          ),
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Hint(privatePost ? toPublicHintText : toPrivateHintText),
          ),
          FieldErrors(
            failure == null ? null : [failure],
            key: draft.messageKey,
          ),
        ],
      ),
    );
  }
}

// 메모 수정 칸 (웹의 .memo-edit-form): 메모(세 줄)가 한 줄을 다 쓰고, 그 아래 한 줄에 비밀번호와 작은 [저장], 그 아래 안내와 문구
// 비밀번호 칸에서 키보드의 완료를 누르면 [저장]을 누른 것과 같다 (웹은 Enter로 보낸다)
// onSubmit이 null이면(보내는 중) 단추를 누를 수 없고, 단추는 웹처럼 "저장하는 중…"이 된다
// mine이면(JM-136, 로그인한 회원 자신의 글) 비밀번호 칸 없이 [저장]만 오른쪽 끝에 두고, 안내에서 비밀번호 줄을 뺀다 (웹과 같다)
class MemoEditForm extends StatelessWidget {
  const MemoEditForm({
    super.key,
    required this.draft,
    this.onSubmit,
    this.mine = false,
  });

  final MemoDraft draft;
  final VoidCallback? onSubmit;
  final bool mine;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          CommentInputField(
            controller: draft.memo,
            maxLength: 300,
            label: '메모',
            placeholder: true,
            lines: 3,
          ),
          const SizedBox(height: 8),
          Row(
            children: [
              Expanded(
                child: mine
                    ? const SizedBox.shrink()
                    : CommentInputField(
                        controller: draft.password,
                        maxLength: 20,
                        label: '비밀번호',
                        placeholder: true,
                        password: true,
                        onSubmitted: () => onSubmit?.call(),
                      ),
              ),
              const SizedBox(width: 8),
              SmallButton(
                text: draft.sending ? '저장하는 중…' : '저장',
                color: AppColors.green,
                onPressed: onSubmit,
                large: true,
              ),
            ],
          ),
          // 웹은 칸 사이를 8 띄운다 (Hint의 위 4에 4를 더한다)
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Hint(
              mine
                  ? '메모를 비우고 저장하면 메모가 없어져요.'
                  : '글을 올릴 때 넣은 비밀번호를 입력해 주세요. 메모를 비우고 저장하면 메모가 없어져요.',
            ),
          ),
          FieldErrors(draft.messages, key: draft.messageKey),
        ],
      ),
    );
  }
}

// 확정 칸 (웹의 .analysis-confirm): "후보에서 고르거나 직접 적어서 확정하기"를 누르면 그 자리에 펼쳐진다
// 펼치면 음식마다 한 묶음(고르는 칸, 직접 적을 때만 이름 칸, 그 아래 양과 칼로리), 그 아래 합계, 비밀번호와 작은 [확정], 문구와 안내
// 방금 올린 글(trusted)이면 비밀번호 칸이 없고, 합계 글자 오른쪽에 [확정]이 온다 (웹과 같다)
// 양을 고칠 때마다 줄의 칼로리와 합계를 다시 계산해 보인다 (ListenableBuilder: 양 칸이 바뀌면 이 칸만 다시 그린다)
class ConfirmForm extends StatelessWidget {
  const ConfirmForm({
    super.key,
    required this.draft,
    required this.typedAllowed,
    required this.onToggle,
    required this.onPick,
    required this.onSubmit,
  });

  final ConfirmDraft draft;
  // 직접 적기를 고를 수 있는지 (글마다 한 번)
  final bool typedAllowed;
  final VoidCallback onToggle;
  final void Function(ConfirmRowDraft row, String pick) onPick;
  // 보내는 중이면 null
  final VoidCallback? onSubmit;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Align(
            alignment: Alignment.centerLeft,
            child: ActionToggle(
              text: '후보에서 고르거나 직접 적어서 확정하기',
              open: draft.open,
              onTap: onToggle,
            ),
          ),
          if (draft.open)
            ListenableBuilder(
              listenable: Listenable.merge([
                for (final row in draft.rows) row.amount,
              ]),
              builder: (context, child) => _form(),
            ),
        ],
      ),
    );
  }

  Widget _form() {
    // 1. 합계: 직접 적은 음식은 아직 몇 kcal인지 모른다. 나머지의 합계 뒤에 덧붙이고, 나머지가 없으면 안내만 (웹과 같다)
    var total = 0;
    for (final row in draft.rows) {
      total += row.kcal;
    }
    var totalText = '${formatNumber(total.toDouble())} kcal';
    if (draft.hasTyped) {
      totalText = total > 0 ? '$totalText + 직접 적은 음식' : '확정할 때 AI가 계산';
    }
    final totalLine = Text.rich(
      TextSpan(
        children: [
          const TextSpan(text: '합계 '),
          TextSpan(
            text: totalText,
            style: const TextStyle(fontWeight: FontWeight.w700),
          ),
        ],
      ),
      style: const TextStyle(fontSize: 16, color: AppColors.text),
    );
    final button = SmallButton(
      text: draft.sending ? draft.busyText : '확정',
      color: AppColors.green,
      onPressed: onSubmit,
      large: true,
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        // 2. 음식마다 한 묶음
        for (final row in draft.rows)
          _ConfirmRowView(
            row: row,
            typedAllowed: typedAllowed,
            onPick: (pick) => onPick(row, pick),
          ),
        // 3. 합계와 [확정]. 방금 올린 글이면 한 줄에, 아니면 합계는 오른쪽 끝에 두고 그 아래 한 줄에 비밀번호와 [확정]
        if (draft.trusted)
          Row(
            children: [
              Expanded(child: totalLine),
              const SizedBox(width: 8),
              button,
            ],
          )
        else ...[
          Align(alignment: Alignment.centerRight, child: totalLine),
          const SizedBox(height: 8),
          Row(
            children: [
              Expanded(
                child: CommentInputField(
                  controller: draft.password,
                  maxLength: 20,
                  label: '비밀번호',
                  placeholder: true,
                  password: true,
                  onSubmitted: () => onSubmit?.call(),
                ),
              ),
              const SizedBox(width: 8),
              button,
            ],
          ),
        ],
        // 4. 확정하지 못한 까닭 (단추 바로 아래. 웹은 화면을 다시 열어 칸의 맨 위에 둔다)
        FieldErrors(
          draft.error == null ? null : [draft.error!],
          key: draft.messageKey,
        ),
        // 5. 안내 (웹과 같은 글. 웹의 "이 브라우저에서"는 앱에서 "이 앱에서")
        Padding(
          padding: const EdgeInsets.only(top: 4),
          child: Hint(
            draft.mine
                ? '내 글이라 비밀번호 없이 확정할 수 있어요.'
                : draft.trusted
                ? '이 앱에서 방금 올린 글이라 비밀번호 없이 확정할 수 있어요.'
                : '글을 올릴 때 넣은 비밀번호를 입력해 주세요.',
          ),
        ),
        Hint(
          typedAllowed
              ? '확정은 한 번만 할 수 있고, 확정한 뒤에는 바꿀 수 없어요. 후보에 없는 음식은 이름을 직접 적으면 AI가 사진과 함께 보고 다시 계산해요 (글마다 한 번).'
              : '확정은 한 번만 할 수 있고, 확정한 뒤에는 바꿀 수 없어요. 직접 적기는 이미 한 번 써서, 이제 후보에서만 고를 수 있어요.',
        ),
      ],
    );
  }
}

// 확정 칸의 음식 한 묶음 (웹의 .confirm-row): 고르는 칸이 한 줄을 다 쓰고, 직접 적을 때만 그 아래에 이름 칸,
// 그 아래 한 줄에 양(폭 96), g, 그 줄의 칼로리(오른쪽 끝). 아래에 옅은 선
// 뺀 음식은 양과 칼로리를 흐리게 (웹의 opacity 0.4), 직접 적는 줄의 칼로리 자리에는 작고 흐린 "확정할 때 AI가 계산"
class _ConfirmRowView extends StatelessWidget {
  const _ConfirmRowView({
    required this.row,
    required this.typedAllowed,
    required this.onPick,
  });

  final ConfirmRowDraft row;
  final bool typedAllowed;
  final ValueChanged<String> onPick;

  @override
  Widget build(BuildContext context) {
    final number = row.row.index + 1;
    final faded = row.removed ? 0.4 : 1.0;
    return Container(
      margin: const EdgeInsets.only(bottom: 8),
      padding: const EdgeInsets.only(bottom: 8),
      decoration: const BoxDecoration(
        border: Border(bottom: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _PickBox(
            label: '음식 $number',
            value: row.pick,
            options: row.row.options,
            typedAllowed: typedAllowed,
            onChanged: onPick,
          ),
          if (row.typed) ...[
            const SizedBox(height: 6),
            CommentInputField(
              controller: row.name,
              maxLength: 30,
              label: '음식 $number의 이름',
              hint: '음식 이름 (예: 마라샹궈)',
            ),
          ],
          const SizedBox(height: 6),
          Row(
            children: [
              Opacity(
                opacity: faded,
                child: SizedBox(
                  width: 96,
                  child: CommentInputField(
                    controller: row.amount,
                    maxLength: 4,
                    label: '음식 $number의 양 (g)',
                    number: true,
                  ),
                ),
              ),
              const SizedBox(width: 8),
              Opacity(
                opacity: faded,
                child: const Text(
                  'g',
                  style: TextStyle(fontSize: 16, color: AppColors.text),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Align(
                  alignment: Alignment.centerRight,
                  child: Opacity(opacity: faded, child: _kcal()),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _kcal() {
    if (row.typed) {
      return const Text(
        '확정할 때 AI가 계산',
        style: TextStyle(fontSize: 13.6, color: AppColors.hint),
      );
    }
    return Text(
      '${formatNumber(row.kcal.toDouble())} kcal',
      style: const TextStyle(
        fontSize: 16,
        fontWeight: FontWeight.w600,
        color: AppColors.text,
        fontFeatures: tabularFigures,
      ),
    );
  }
}

// 고르는 칸 (웹의 select: 테두리, 안쪽 8, 글자 16, 한 줄을 다 쓴다)
// 후보들(AI의 첫 답에는 " (AI의 첫 답)"), 직접 적기를 쓸 수 있으면 "후보에 없어요 (직접 적기)", 그리고 "이 음식 아님 (빼기)"
// label: 화면 읽기 프로그램이 읽는 이름 ("음식 1"). 긴 음식 이름은 줄 끝에서 …로 줄인다
class _PickBox extends StatelessWidget {
  const _PickBox({
    required this.label,
    required this.value,
    required this.options,
    required this.typedAllowed,
    required this.onChanged,
  });

  final String label;
  final String value;
  final List<ConfirmOption> options;
  final bool typedAllowed;
  final ValueChanged<String> onChanged;

  @override
  Widget build(BuildContext context) {
    final items = <(String, String)>[
      for (final option in options)
        (
          option.value,
          option.value == '0' ? '${option.name} (AI의 첫 답)' : option.name,
        ),
      if (typedAllowed) ('typed', '후보에 없어요 (직접 적기)'),
      ('-1', '이 음식 아님 (빼기)'),
    ];
    // 고른 값이 목록에 없으면(직접 적기를 고른 채로 직접 적기가 없어진 글) 첫 후보를 보인다. 목록에 없는 값을 주면 고르는 칸이 그리지 못한다
    final shown = items.any((item) => item.$1 == value)
        ? value
        : items.first.$1;
    const border = OutlineInputBorder(
      borderRadius: BorderRadius.all(Radius.circular(2)),
      borderSide: BorderSide(color: AppColors.inputBorder),
    );
    return Semantics(
      label: label,
      child: InputDecorator(
        decoration: const InputDecoration(
          isDense: true,
          contentPadding: EdgeInsets.symmetric(horizontal: 8),
          constraints: BoxConstraints(minHeight: 48),
          border: border,
          enabledBorder: border,
        ),
        // DropdownButtonHideUnderline: 고르는 칸의 밑줄을 그리지 않는다 (테두리가 따로 있다)
        child: DropdownButtonHideUnderline(
          child: DropdownButton<String>(
            value: shown,
            isExpanded: true,
            style: const TextStyle(fontSize: 16, color: AppColors.text),
            items: [
              for (final (itemValue, text) in items)
                DropdownMenuItem<String>(
                  value: itemValue,
                  child: Text(text, overflow: TextOverflow.ellipsis),
                ),
            ],
            onChanged: (picked) {
              if (picked != null) {
                onChanged(picked);
              }
            },
          ),
        ),
      ),
    );
  }
}
