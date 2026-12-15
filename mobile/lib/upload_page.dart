import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'meal_fields.dart';
import 'models.dart';
import 'photo_picker.dart';
import 'styles.dart';

// 사진 올리기 화면 (JM-130). 웹의 글쓰기 화면(posts/new.jsp)과 같은 칸, 같은 문구, 같은 차례다
// 사진과 안내 둘, 닉네임, 비밀번호와 안내, 메모 (선택), 칼로리 확정 방식과 안내 (JM-135), 위치와 촬영 시각 제공 동의 (선택)와 안내, [올리기]
// 사진은 4장까지 (JM-152, 웹의 JM-56과 같다): 앨범에서는 여러 장을 고르고, 카메라는 한 장을 찍는다. 다시 고르면 고른 사진이 바뀐다
// 동의 안내의 개인정보처리방침 링크는 뒤의 조각(약관 링크)에서 붙인다
// 칸 검사(빈칸, 길이, 회원이 쓰는 닉네임, 진짜 사진인지)는 서버가 웹과 같은 규칙으로 하고, 앱은 서버가 준 문구를 그 칸 아래에 보여 준다
// 올리면 이 화면을 그 글의 상세로 바꾼다 (웹이 올린 뒤 그 글의 상세로 가는 것과 같다)
// 그때 넣은 비밀번호를 상세에 넘긴다: 방금 올린 글은 비밀번호를 다시 묻지 않고 확정할 수 있다 (JM-135, 웹의 confirmTrusted)
// 마이페이지에서 로그인했으면(JM-136) 닉네임과 비밀번호 칸 대신 "닉네임 님의 글로 올려요"를 보이고 회원의 글로 올린다 (웹과 같다)
// 회원의 글은 비밀번호가 없다. 상세가 로그인으로 내 글인지 알아 비밀번호 없이 고치게 한다
// 회원은 끼니와 먹은 날, 누가 볼까요(모두에게 공개, 나만 보기)도 고른다 (JM-143, 웹의 회원 글쓰기와 같은 칸과 문구)
// 끼니와 먹은 날은 화면을 열 때의 한국 시각으로 미리 골라 두고, 사진을 고르면 사진을 찍은 시각으로 다시 고른다 (웹의 script와 같다)
class UploadPage extends StatefulWidget {
  const UploadPage({
    super.key,
    required this.api,
    required this.picker,
    required this.detailPage,
    required this.onFeedChanged,
    this.initialPhotos = const [],
    this.initialTooMany = false,
  });

  // 한 글의 사진 수 한도 (JM-152, 서버의 PostPhoto.MAX_PER_POST와 웹 글쓰기의 MAX_PHOTOS와 같다)
  // 피드가 앱이 닫히기 전에 고른 사진을 찾을 때도 쓴다 (_recoverLostPhoto)
  static const int maxPhotos = 4;

  final ApiClient api;
  // 사진 찍기와 앨범에서 고르기 (테스트는 가짜를 넣는다)
  final PhotoPicker picker;
  // 처음부터 골라 둔 사진들. 안드로이드가 사진을 고르는 동안 앱을 닫았다가 다시 열었을 때, 그때의 사진을 넣는다 (JM-130 검토)
  // 보통은 빈 목록이다
  final List<PickedPhoto> initialPhotos;
  // 앱이 닫히기 전에 4장보다 많이 고르던 중이었는지 (옛 고르기 창, JM-152 검토). 사진 없이 열고 사진 칸에 문구를 보인다
  final bool initialTooMany;
  // 올린 글의 상세 화면을 만든다 (피드가 만든다: 카드 숫자를 맞추는 알림을 달아 준다)
  // password: 올릴 때 넣은 비밀번호 (JM-135). 상세가 떠 있는 동안만 들고 있다 (휴대폰에 남기지 않는다)
  //   어느 비밀번호로 올라간 글인지 모르면 null이다 (상세의 확정 칸이 비밀번호를 묻는다)
  final Widget Function(int postId, String? password) detailPage;
  // 글이 올라갔거나, 답을 받지 못해 올라갔는지 모를 때 부른다. 피드가 1쪽부터 다시 받아 새 글을 맨 위에 보인다
  final VoidCallback onFeedChanged;

  @override
  State<UploadPage> createState() => _UploadPageState();
}

class _UploadPageState extends State<UploadPage> {
  // 고른 사진들, 고른 차례대로 (고르기 전에는 빈 목록). 첫 장이 피드 카드에 보인다 (JM-152)
  List<PickedPhoto> _photos = const [];
  // 이 사진의 올리기 열쇠 (JM-131). 처음 [올리기]를 누를 때 만들고, 답을 받지 못해 다시 누르면 같은 열쇠를 보낸다
  // → 첫 요청이 이미 글을 만들었거나 늦게 닿아도 글은 하나다. 사진을 새로 고르면(같은 사진을 다시 골라도) 지워서
  //   다음 [올리기]에 새로 만든다. 고르다 그만두거나 사진을 가져오지 못했으면 그대로 둔다
  String? _uploadKey;
  // 이 열쇠로 보낸 올리기 가운데 올라갔을 수도 있는 것이 있었는지 (JM-131 검토)
  // 있었으면 그 뒤의 실패가 "올라가지 않았어요"로 확실해도 다시 누르라는 문구를 보인다: 앞서 보낸 것이 올라갔을 수 있다
  bool _maybeSaved = false;
  // 올라갔을 수도 있는 올리기(같은 열쇠)에 넣었던 비밀번호들 (JM-135 검토. 회원으로 올린 것은 null)
  // 그 올리기가 저장됐으면 서버는 다시 보낸 값을 버리고 그 글을 준다 (JM-131). 그사이 비밀번호를 바꿔 다시 보냈으면
  // 받은 글이 어느 비밀번호의 글인지 알 수 없어서, 상세에 비밀번호를 넘기지 않는다
  final Set<String?> _maybeSavedPasswords = {};
  final TextEditingController _nickname = TextEditingController();
  final TextEditingController _password = TextEditingController();
  final TextEditingController _memo = TextEditingController();
  // 칼로리 확정 방식 (JM-135): AUTO(AI가 바로 확정, 처음 값, 웹과 같다), USER(AI가 낸 후보를 보고 내가 확정)
  String _confirmMode = 'AUTO';
  // 위치와 촬영 시각 제공 동의 (처음에는 동의하지 않음, 웹과 같다)
  bool _consent = false;
  // 끼니와 먹은 날 (JM-143, 회원만 보낸다). 화면을 열 때의 한국 시각으로 미리 골라 둔다 (웹 글쓰기와 같다)
  late String _meal;
  late DateTime _eatenOn;
  // 화면을 열 때 고른 끼니와 날짜. 사진을 바꿨는데 새 사진에서 찍은 시각을 못 읽으면 이 값으로 되돌린다 (앞 사진의 시각이 남지 않게, 웹과 같다)
  late MealDay _firstMealDay;
  // 끼니 칸 아래의 안내. 사진의 찍은 시각으로 골랐으면 "사진을 찍은 때(12월 9일 12:31)로 골라 뒀어요. ..."
  String _mealHint = uploadMealHintText;
  // 회원이 끼니나 날짜를 직접 바꿨는지. 바꿨으면 사진을 골라도 건드리지 않는다 (웹의 mealTouched)
  bool _mealTouched = false;
  // 나만 보기를 골랐는지 (처음에는 모두에게 공개, 웹과 같다)
  bool _private = false;
  // 칸마다의 문구 (칸 이름 image, nickname, password, memo → 문구들). 서버가 준 것과, 보내기 전에 앱이 본 사진 크기
  Map<String, List<String>> _fieldErrors = {};
  // 칸과 상관없는 실패 문구 (예: 너무 자주 올림, 답을 받지 못함). 없으면 null
  String? _failure;
  // 보내고 답을 기다리는 중인지 (그동안 또 보내지 못하게 단추를 막는다)
  bool _sending = false;
  // 고르기 창이 열려 있거나 고른 사진을 가져오는 중인지 (두 번 눌러 창이 둘 열리지 않게)
  // 창이 닫힌 뒤에도 패키지가 사진을 줄이는 동안(여러 장이면 몇 초) 단추를 막고 "사진을 가져오는 중…"을 보인다 (JM-152 검토)
  bool _picking = false;
  // 첫 문구를 그린 자리. 실패하면 이 문구가 보이게 화면을 움직인다 (댓글 칸과 같다)
  final GlobalKey _messageKey = GlobalKey();

  // 사진 한 장의 한도 (서버의 spring.servlet.multipart.max-file-size와 같다)
  static const int maxPhotoBytes = 10 * 1024 * 1024;
  // 문구를 보일 칸의 이름, 위에서부터 (서버의 PostCreateForm 칸 가운데 이 화면에 있는 것)
  // 닉네임과 비밀번호는 비회원에게만, 끼니와 먹은 날과 공개는 회원에게만 있다 (_firstField)
  static const List<String> _shownFields = [
    'image',
    'nickname',
    'password',
    'meal',
    'eatenOn',
    'visibility',
    'memo',
    'confirmMode',
    'locationConsent',
  ];
  // 사진 칸 아래의 크기 문구 (웹이 보내기 전에 띄우는 알림과 같은 글. 4장까지 고르게 되며 "한 장에"를 넣었다, JM-56)
  static const String _tooLargeText = '사진은 한 장에 10MB까지 올릴 수 있어요.';
  // 4장보다 많이 왔을 때의 문구 (웹이 고른 뒤에 띄우는 알림과 같은 글, JM-152)
  // 아이폰과 사진 선택 도구는 4장까지만 고르게 막는다. 사진 선택 도구가 없는 안드로이드의 옛 고르기 창은 막지 못해 이 문구가 나온다
  //   (사진은 읽지 않는다: TooManyPhotos, JM-152 검토)
  static const String _tooManyText = '사진은 4장까지 올릴 수 있어요. 다시 골라 주세요.';
  // 회원에게만 있는 칸 (JM-143)
  static const List<String> _memberFields = ['meal', 'eatenOn', 'visibility'];

  @override
  void initState() {
    super.initState();
    _firstMealDay = mealDayNow();
    _meal = _firstMealDay.meal;
    _eatenOn = _firstMealDay.day;
    final photos = widget.initialPhotos;
    if (widget.initialTooMany || photos.length > UploadPage.maxPhotos) {
      _fieldErrors = {
        'image': [_tooManyText],
      };
    } else if (photos.isNotEmpty) {
      _photos = List.unmodifiable(photos);
      _pickMealFrom(photos.first);
    }
  }

  @override
  void dispose() {
    _nickname.dispose();
    _password.dispose();
    _memo.dispose();
    super.dispose();
  }

  // 사진을 찍거나 고른다. 새 사진을 고르면 고른 사진이 모두 바뀌고(웹과 같다), 사진 칸의 지난 문구를 지운다
  // 앨범은 4장까지 여러 장, 카메라는 한 장 (JM-152). 고르지 않고 닫았으면 고른 사진을 그대로 둔다
  // 4장보다 많이 왔으면(옛 고르기 창) 받지 않고 문구만 보인다. 고른 사진과 올리기 열쇠는 그대로 둔다
  Future<void> _pick(PhotoSource source) async {
    if (_picking || _sending) {
      return;
    }
    setState(() {
      _picking = true;
    });
    FocusScope.of(context).unfocus();
    try {
      final photos = await widget.picker.pickMany(
        source,
        limit: UploadPage.maxPhotos,
      );
      if (!mounted || photos.isEmpty) {
        return;
      }
      setState(() {
        _photos = List.unmodifiable(photos);
        _uploadKey = null;
        _maybeSaved = false;
        _maybeSavedPasswords.clear();
        _fieldErrors = Map.of(_fieldErrors)..remove('image');
        // 끼니와 먹은 날은 첫 장의 찍은 시각으로 (웹과 같다)
        _pickMealFrom(photos.first);
      });
    } on TooManyPhotos {
      if (!mounted) {
        return;
      }
      setState(() {
        _fieldErrors = {
          ..._fieldErrors,
          'image': [_tooManyText],
        };
      });
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _fieldErrors = {
          ..._fieldErrors,
          'image': [pickFailureText(error)],
        };
      });
    } finally {
      if (mounted) {
        setState(() {
          _picking = false;
        });
      }
    }
  }

  // 사진을 찍은 시각으로 끼니와 먹은 날을 다시 고른다 (JM-143, 웹 글쓰기의 script와 같다. setState 안에서 부른다)
  // 회원이 끼니나 날짜를 직접 바꿨으면 그대로 둔다. 찍은 시각이 없거나 고를 수 없는 날(1년보다 전, 오늘보다 뒤)이면
  // 화면을 열 때의 값과 안내로 되돌린다. 시각은 이 휴대폰에서만 읽고 서버로 보내지 않는다 (고른 끼니와 날만 간다)
  void _pickMealFrom(PickedPhoto photo) {
    if (_mealTouched) {
      return;
    }
    final takenAt = photoTakenAt(photo.bytes);
    final picked = takenAt == null
        ? null
        : mealDayFromTakenAt(takenAt, koreaToday());
    if (takenAt != null && picked != null) {
      _meal = picked.meal;
      _eatenOn = picked.day;
      _mealHint = takenAtHintText(takenAt);
    } else {
      _meal = _firstMealDay.meal;
      _eatenOn = _firstMealDay.day;
      _mealHint = uploadMealHintText;
    }
  }

  // 끼니를 바꿨다 (회원이 직접). 이제 사진을 골라도 끼니와 날짜를 건드리지 않는다
  void _changeMeal(String meal) {
    if (meal == _meal) {
      return;
    }
    setState(() {
      _meal = meal;
      _mealTouched = true;
    });
  }

  // 먹은 날 칸을 눌렀다: 날짜 고르기 창을 열고, 다른 날을 골랐으면 바꾼다 (회원이 직접 바꾼 것이 된다)
  // 자판은 칸의 초점을 직접 풀어 내린다 (글 화면의 _closeKeyboard와 같다). FocusScope.of(context).unfocus()는
  // 화면이 기억한 칸을 지우지 않아, 창이 닫히면 메모 칸에 초점이 돌아와 자판이 다시 올라온다 (JM-143 PR 전 검토)
  Future<void> _changeDay() async {
    FocusManager.instance.primaryFocus?.unfocus();
    final picked = await pickMealDay(context, _eatenOn);
    if (!mounted || picked == null || _sending) {
      return;
    }
    if (mealDayText(picked) == mealDayText(_eatenOn)) {
      return;
    }
    setState(() {
      _eatenOn = picked;
      _mealTouched = true;
    });
  }

  // [올리기]: 보내는 동안 단추를 막는다. 올라가면 이 화면을 그 글의 상세로 바꾼다
  // 올리지 못했으면 쓴 것과 고른 사진을 그대로 두고 문구를 보인다
  // 고르기 창이 열려 있는 동안에도 보내지 않는다: 보내는 사이에 사진이 바뀌면 열쇠가 어느 사진의 것인지 어긋난다 (JM-131 검토)
  Future<void> _submit() async {
    if (_sending || _picking) {
      return;
    }
    FocusScope.of(context).unfocus();
    final photos = _photos;
    // 1. 10MB가 넘는 사진이 한 장이라도 있으면 보내기 전에 막는다 (웹과 같다. 큰 파일을 끝까지 보낸 뒤에 거절당하면 그동안 기다려야 한다)
    if (photos.any((photo) => photo.bytes.length > maxPhotoBytes)) {
      setState(() {
        _fieldErrors = {
          'image': [_tooLargeText],
        };
        _failure = null;
      });
      _showMessage();
      return;
    }
    // 2. 보낸다. 열쇠는 단추를 막기 전에 만든다: 만들다 실패해도 단추가 막힌 채로 남지 않는다
    //    로그인했으면 회원으로 올린다: 닉네임과 비밀번호는 보내지 않는다 (JM-136)
    final uploadKey = _uploadKey ??= newUploadKey();
    final member = widget.api.session.loggedIn;
    setState(() {
      _sending = true;
      _fieldErrors = {};
      _failure = null;
    });
    // 회원이면 끼니와 먹은 날, 공개도 보낸다 (JM-143). 비회원의 글은 보내지 않는다 (서버도 보지 않는다)
    final upload = PostUpload(
      photos: photos,
      nickname: member ? null : _nickname.text,
      password: member ? null : _password.text,
      memo: _memo.text,
      locationConsent: _consent,
      uploadKey: uploadKey,
      confirmMode: _confirmMode,
      meal: member ? _meal : null,
      eatenOn: member ? mealDayText(_eatenOn) : null,
      visibility: member ? (_private ? 'PRIVATE' : 'PUBLIC') : null,
    );
    try {
      final id = await widget.api.uploadPost(upload);
      // 3. 올라갔다: 피드가 새 글을 받게 하고, 이 화면을 그 글의 상세로 바꾼다
      //    (답을 기다리는 사이에 이 화면을 나갔어도 피드는 새로 받는다)
      widget.onFeedChanged();
      // 나가는 중인 화면은 아직 mounted다. 이때 바꾸면 이 화면 대신 아래의 피드가 상세로 바뀌어,
      // 피드로 돌아갈 수 없게 된다 (JM-130 검토). 맨 위의 화면일 때만 바꾼다 (피드의 _openFilter와 같다)
      if (!mounted || !(ModalRoute.of(context)?.isCurrent ?? false)) {
        return;
      }
      // 올라갔을 수도 있는 앞선 올리기와 비밀번호가 다르면 넘기지 않는다 (위의 _maybeSavedPasswords)
      final password =
          _maybeSavedPasswords.every((sent) => sent == upload.password)
          ? upload.password
          : null;
      Navigator.of(context).pushReplacement(
        MaterialPageRoute(
          builder: (context) => widget.detailPage(id, password),
        ),
      );
    } catch (error) {
      // 4. 올라갔을 수도 있으면 피드를 새로 받게 해 두고, 다시 누르라고 알린다 (uploadMaybeSaved, 같은 열쇠라 글은 하나. JM-131)
      if (uploadMaybeSaved(error)) {
        _maybeSaved = true;
        _maybeSavedPasswords.add(upload.password);
        widget.onFeedChanged();
      }
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        _showError(error);
      });
      _showMessage();
    }
  }

  // 실패를 보일 문구로 바꾼다. 칸 검사에 걸렸으면 칸마다, 사진이 너무 크면 사진 칸에, 아니면 단추 아래에 하나
  void _showError(Object error) {
    if (error is ApiException && _firstField(error.fieldErrors) != null) {
      _fieldErrors = error.fieldErrors;
      _failure = null;
    } else if (error is ApiException && error.statusCode == 413) {
      // 서버의 FILE_TOO_LARGE, 또는 더 커서 서버 앞단(nginx)이 HTML로 답한 413
      _fieldErrors = {
        'image': [_tooLargeText],
      };
      _failure = null;
    } else {
      _fieldErrors = {};
      _failure = uploadFailureText(error, earlierMaybeSaved: _maybeSaved);
    }
  }

  // 첫 문구가 보이게 화면을 움직인다 (댓글 칸의 _showFailure와 같다: 이미 보이면 그대로 둔다)
  void _showMessage() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        return;
      }
      _messageKey.currentContext?.findRenderObject()?.showOnScreen(
        duration: const Duration(milliseconds: 200),
        curve: Curves.easeOut,
      );
    });
  }

  // 문구가 있는 첫 칸의 이름 (위에서부터. 화면에 있는 칸에 문구가 없으면 null)
  // 로그인했으면 닉네임과 비밀번호 칸이 없다 (JM-136). 서버가 그 칸의 문구를 주면(로그인을 모르는 서버) 단추 아래에 알린다 (JM-136 검토)
  // 로그인하지 않았으면 끼니와 먹은 날과 공개 칸이 없다 (JM-143)
  String? _firstField(Map<String, List<String>> errors) {
    final member = widget.api.session.loggedIn;
    for (final field in _shownFields) {
      if (member && (field == 'nickname' || field == 'password')) {
        continue;
      }
      if (!member && _memberFields.contains(field)) {
        continue;
      }
      if (errors[field]?.isNotEmpty ?? false) {
        return field;
      }
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    // 로그인 상태가 바뀌면 다시 그린다 (JM-136): 올리다가 로그인이 끝난 것을 알면 닉네임과 비밀번호 칸이 다시 보인다
    return ListenableBuilder(
      listenable: widget.api.session,
      builder: (context, child) => _page(),
    );
  }

  Widget _page() {
    final member = widget.api.session.user;
    // 첫 문구에만 키를 단다 (칸 문구가 있으면 위의 첫 칸, 없으면 단추 아래의 문구)
    final first = _firstField(_fieldErrors);
    Key? keyOf(String? field) => field == first ? _messageKey : null;
    return Scaffold(
      appBar: AppBar(title: const Text('사진 올리기')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
        children: [
          // 웹의 글쓰기 칸 폭(560)을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
          Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 560),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  // 1. 사진 (4장까지, JM-152. 이름과 안내는 웹 글쓰기와 같다)
                  const FormLabel('사진 (4장까지)', first: true),
                  _photoField(),
                  const Hint(
                    'JPEG 또는 PNG, 한 장에 10MB까지. 첫 장이 피드에 보이고, 글에서는 모두 넘겨 볼 수 있어요. '
                    '올린 사진의 위치 정보(EXIF)는 지우고 저장해요.',
                  ),
                  const Hint('칼로리 분석을 위해 위치 정보를 지운 사진을 Google(Gemini)로 보내요.'),
                  FieldErrors(_fieldErrors['image'], key: keyOf('image')),
                  // 2와 3. 로그인했으면 "닉네임 님의 글로 올려요" (웹의 .post-as, JM-136)와 끼니, 먹은 날, 누가 볼까요 (JM-143)
                  //       아니면 닉네임과 비밀번호
                  if (member != null) ...[
                    _PostAs(nickname: member.nickname),
                    ..._memberChoices(keyOf),
                  ] else ...[
                    // 2. 닉네임
                    const FormLabel('닉네임'),
                    CommentInputField(
                      controller: _nickname,
                      maxLength: 20,
                      label: '닉네임',
                    ),
                    FieldErrors(
                      _fieldErrors['nickname'],
                      key: keyOf('nickname'),
                    ),
                    // 3. 비밀번호
                    const FormLabel('비밀번호'),
                    CommentInputField(
                      controller: _password,
                      maxLength: 20,
                      label: '비밀번호',
                      password: true,
                    ),
                    const Hint('메모를 고치거나 글을 지울 때 필요해요. 잊으면 직접 고치거나 지울 수 없어요.'),
                    FieldErrors(
                      _fieldErrors['password'],
                      key: keyOf('password'),
                    ),
                  ],
                  // 4. 메모 (선택)
                  const FormLabel('메모 (선택)'),
                  CommentInputField(
                    controller: _memo,
                    maxLength: 300,
                    label: '메모',
                    lines: 3,
                  ),
                  FieldErrors(_fieldErrors['memo'], key: keyOf('memo')),
                  // 5. 칼로리 확정 방식 (JM-135, 웹의 fieldset: 이름과 둘 중 하나를 고르는 칸, 그 아래 안내)
                  _ConfirmModeChoice(
                    value: _confirmMode,
                    onChanged: _sending
                        ? null
                        : (mode) => setState(() {
                            _confirmMode = mode;
                          }),
                  ),
                  const Hint(
                    '내가 확정하기를 고르면 AI가 음식마다 후보 세 개와 양을 내요. '
                    '글을 올리면 바로 맞는 것을 고르거나, 후보에 없으면 이름을 직접 적고, 양을 고쳐서 확정할 수 있어요. '
                    '확정은 한 번만 할 수 있고, 확정하지 않으면 AI의 첫 답이 그대로 보여요.',
                  ),
                  FieldErrors(
                    _fieldErrors['confirmMode'],
                    key: keyOf('confirmMode'),
                  ),
                  // 6. 위치와 촬영 시각 제공 동의 (선택)
                  Padding(
                    padding: const EdgeInsets.only(top: 16),
                    child: _ConsentBox(
                      value: _consent,
                      onChanged: (value) => setState(() {
                        _consent = value;
                      }),
                    ),
                  ),
                  const Hint(
                    '사진에 담긴 위치(GPS)와 찍은 시각을 지역별, 시간대별 음식 통계에 써요. '
                    '위치는 다른 사람에게 공개되지 않아요. '
                    '동의하지 않아도 글을 올릴 수 있어요.',
                  ),
                  FieldErrors(
                    _fieldErrors['locationConsent'],
                    key: keyOf('locationConsent'),
                  ),
                  // 7. [올리기] (웹의 form button: 가득 채우고 위로 24)
                  Padding(
                    padding: const EdgeInsets.only(top: 24),
                    child: GreenButton(
                      text: _sending ? '올리는 중…' : '올리기',
                      onPressed: _sending || _picking ? null : _submit,
                    ),
                  ),
                  FieldErrors(
                    _failure == null ? null : [_failure!],
                    key: keyOf(null),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  // 회원의 끼니, 먹은 날, 누가 볼까요 (JM-143, 웹 글쓰기의 회원 칸과 같은 차례와 문구)
  // 끼니: 다섯 가운데 하나. 먹은 날: 누르면 날짜 고르기 창. 그 아래 안내(사진으로 골랐으면 찍은 때), 누가 볼까요와 안내
  // 앞서 보낸 것이 올라갔을 수도 있으면(_maybeSaved) 셋을 바꿀 수 없게 막고 까닭을 알린다 (JM-143 PR 전 검토):
  // 다시 누르면 같은 열쇠라, 이미 올라갔으면 서버는 새로 보낸 값을 버리고 그 글을 준다 (JM-131). 그사이 나만 보기로 바꿨으면
  // 나만 보기로 올린 줄 알지만 글은 공개로 남는다. 사진을 새로 고르면 열쇠가 새로 생겨 다시 고를 수 있다
  List<Widget> _memberChoices(Key? Function(String? field) keyOf) {
    final locked = _sending || _maybeSaved;
    return [
      if (_maybeSaved) const Hint(uploadChoicesKeptText),
      const FormLabel('끼니'),
      MealChoice(value: _meal, onChanged: locked ? null : _changeMeal),
      FieldErrors(_fieldErrors['meal'], key: keyOf('meal')),
      const FormLabel('먹은 날'),
      MealDayBox(day: _eatenOn, onTap: locked ? null : _changeDay),
      Hint(_mealHint),
      FieldErrors(_fieldErrors['eatenOn'], key: keyOf('eatenOn')),
      const FormLabel('누가 볼까요'),
      VisibilityChoice(
        private: _private,
        onChanged: locked
            ? null
            : (private) => setState(() {
                _private = private;
              }),
      ),
      const Hint(uploadPrivateHintText),
      FieldErrors(_fieldErrors['visibility'], key: keyOf('visibility')),
    ];
  }

  // 고른 사진(있으면)과 그 아래에 [사진 찍기] [앨범에서 고르기]
  // 웹은 사진 칸 하나를 누르면 휴대폰이 "사진 찍기 / 앨범에서 고르기"를 묻는다. 앱은 둘을 단추로 바로 보인다
  // 한 장이면 예전처럼 크게, 두 장 이상이면 고른 차례대로 작은 정사각형으로 (JM-152, 웹의 .photo-picks와 같은 72 크기)
  // 고른 사진을 가져오는 동안은 단추 아래에 "사진을 가져오는 중…" (고르기 창이 닫힌 뒤 패키지가 사진을 줄이는 몇 초, JM-152 검토)
  Widget _photoField() {
    final photos = _photos;
    final enabled = !_sending && !_picking;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (photos.length == 1)
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: _PickedPreview(photo: photos.first),
          )
        else if (photos.length > 1)
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: _PickedThumbs(photos: photos),
          ),
        Row(
          children: [
            Expanded(
              child: PhotoPickButton(
                icon: Icons.photo_camera_outlined,
                text: '사진 찍기',
                onPressed: enabled ? () => _pick(PhotoSource.camera) : null,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: PhotoPickButton(
                icon: Icons.photo_library_outlined,
                text: '앨범에서 고르기',
                onPressed: enabled ? () => _pick(PhotoSource.gallery) : null,
              ),
            ),
          ],
        ),
        if (_picking) const Hint('사진을 가져오는 중…'),
      ],
    );
  }
}

// 실패했지만 글이 올라갔을 수도 있는지 (JM-130 검토). 그렇다면 피드를 새로 받게 해 두고 다시 누르라고 알린다 (uploadFailureText)
// - 사진까지 다 보낸 뒤에 답을 받지 못함 (UploadInterrupted.sentAll): 서버가 글을 만들고 답만 오지 못했을 수 있다.
//   2분에 끊었어도 운영체제가 받아 둔 바이트가 뒤늦게 닿아 몇 분 뒤에 글이 생길 수 있다 (에뮬레이터에서 2분 26초 뒤)
// - 서버 앞단(nginx)의 502, 504: 뒤의 서버가 글을 저장한 뒤에 연결이 끊겼거나, 아직 저장하는 중일 수 있다
// - 그 밖의 뜻밖의 오류 (예: 201의 답을 읽지 못함): 올라갔을 수 있다고 본다
// 올라가지 않은 것이 확실한 실패: 사진을 다 보내기 전에 끊김(인터넷이 꺼짐 포함), 서버가 거절한 답(400, 413, 429 등)
bool uploadMaybeSaved(Object error) {
  if (error is UploadInterrupted) {
    return error.sentAll;
  } else if (error is ApiException) {
    return error.statusCode == 502 || error.statusCode == 504;
  } else {
    return true;
  }
}

// 앞서 보낸 올리기가 올라갔을 수도 있을 때 회원의 끼니, 먹은 날, 공개 위에 보이는 안내 (JM-143 PR 전 검토)
const String uploadChoicesKeptText =
    '앞서 보낸 글이 올라갔을 수 있어서 끼니와 먹은 날, 공개는 지금 바꿀 수 없어요. 글이 열리면 글 화면에서 바꿔 주세요.';

// 올리지 못했을 때 단추 아래에 보일 문구 (칸 검사와 사진 크기가 아닌 실패)
// 너무 자주 올렸으면(429) 서버의 문구를 그대로 (웹의 에러 화면과 같은 문구: 잠시 뒤에, 또는 내일 다시)
// 회원으로 올렸는데 로그인이 끝났으면(401 LOGIN_EXPIRED, JM-136) 이 화면에 맞는 문구. 이번 것은 저장되지 않았다
//   이 화면은 닉네임과 비밀번호 칸을 다시 보인다. 마이페이지로 가면 고른 사진과 메모가 없어지므로 비회원으로 올리는 길을 먼저 알린다 (JM-136 검토)
//   앞서 보낸 것이 올라갔을 수도 있으면 다시 눌렀을 때 그 글이 열린다고 알린다 (같은 열쇠. 그 글은 회원의 글로 올라가 있다)
// 올라갔을 수도 있으면 이 화면에서 다시 누르라고 한다: 같은 올리기 열쇠를 보내서 (JM-131),
// 이미 올라갔으면 서버가 그 글의 번호를 주고 이 화면이 그 글로 바뀐다. 올라가지 않았으면 이번에 올라간다. 어느 쪽이든 글은 하나다
// earlierMaybeSaved: 같은 열쇠로 앞서 보낸 것이 올라갔을 수도 있다. 이번 실패가 확실해도 다시 누르라고 한다 (JM-131 검토)
// 사진을 다 보내지 못했으면 올라가지 않은 것이 확실하니 연결을 보고 다시 올리라고 한다
String uploadFailureText(Object error, {bool earlierMaybeSaved = false}) {
  if (error is ApiException && error.tooMany && error.message != null) {
    return error.message!;
  } else if (error is ApiException && error.code == 'LOGIN_EXPIRED') {
    return earlierMaybeSaved
        ? '로그인이 끝났어요. 닉네임과 비밀번호를 넣고 [올리기]를 다시 눌러 주세요. 앞서 보낸 글이 올라갔으면 그 글이 열려요.'
        : '로그인이 끝났어요. 닉네임과 비밀번호를 넣어 올리거나, 마이페이지에서 다시 로그인한 뒤 새로 올려 주세요.';
  } else if (earlierMaybeSaved || uploadMaybeSaved(error)) {
    return '답을 받지 못했어요. [올리기]를 다시 눌러 주세요. 이미 올라갔으면 그 글이 열려요.';
  } else if (error is UploadInterrupted) {
    return '사진을 다 보내지 못해 글이 올라가지 않았어요. 인터넷 연결을 확인하고 다시 올려 주세요.';
  } else {
    return '글을 올리지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

// 로그인한 회원의 글쓴이 줄 (JM-136, 웹의 .post-as: 위 16, 닉네임을 굵게)
// 그 아래에 있던 끼니 안내("끼니와 먹은 날은 올리는 때로 정해져요...")는 뺐다: 이제 이 화면에서 고른다 (JM-143)
class _PostAs extends StatelessWidget {
  const _PostAs({required this.nickname});

  final String nickname;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 16),
      child: Text.rich(
        TextSpan(
          children: [
            TextSpan(
              text: nickname,
              style: const TextStyle(fontWeight: FontWeight.w700),
            ),
            const TextSpan(text: ' 님의 글로 올려요'),
          ],
        ),
        style: const TextStyle(fontSize: 16, color: AppColors.text),
      ),
    );
  }
}

// 고른 사진 보기 (상세 사진처럼 폭에 맞추고 다 보이게 줄인다. 높이는 280까지)
// cacheWidth: 2560 사진을 그대로 펼치지 않고 보일 만큼(폭 1080)만 펼쳐 메모리를 아낀다
class _PickedPreview extends StatelessWidget {
  const _PickedPreview({required this.photo});

  final PickedPhoto photo;

  @override
  Widget build(BuildContext context) {
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: ColoredBox(
        color: AppColors.detailPhotoBack,
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxHeight: 280),
          child: Image.memory(
            photo.bytes,
            width: double.infinity,
            fit: BoxFit.contain,
            cacheWidth: 1080,
            semanticLabel: '고른 사진',
            // 펼치지 못한 사진(서버도 받지 않을 파일)은 빈 회색 칸만 남긴다
            errorBuilder: (context, error, stackTrace) =>
                const AspectRatio(aspectRatio: 4 / 3),
          ),
        ),
      ),
    );
  }
}

// 고른 사진 여러 장 (JM-152, 웹 글쓰기의 .photo-picks): 고른 차례대로 72 크기의 정사각형, 사이는 8, 모서리 6
// 정사각형을 채우도록 잘라 보인다 (웹의 object-fit: cover). 넘치면 다음 줄로 (4장은 좁은 휴대폰에서도 한 줄이다: 72 × 4 + 8 × 3 = 312)
// cacheWidth: 작게 보이는 만큼(216, 3배 화면의 72)만 펼쳐 메모리를 아낀다
class _PickedThumbs extends StatelessWidget {
  const _PickedThumbs({required this.photos});

  final List<PickedPhoto> photos;

  @override
  Widget build(BuildContext context) {
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: [
        for (var i = 0; i < photos.length; i++)
          ClipRRect(
            borderRadius: BorderRadius.circular(6),
            child: Container(
              width: 72,
              height: 72,
              color: AppColors.photoBack,
              child: Image.memory(
                photos[i].bytes,
                fit: BoxFit.cover,
                cacheWidth: 216,
                // 웹의 미리보기와 같은 이름 ("1번째 사진". "1/3"은 분수로 읽힐 수 있다, JM-152 검토)
                semanticLabel: '${i + 1}번째 사진',
                errorBuilder: (context, error, stackTrace) =>
                    const SizedBox.expand(),
              ),
            ),
          ),
      ],
    );
  }
}

// 칼로리 확정 방식 (JM-135, 웹의 fieldset.choice): 굵은 이름 "칼로리 확정 방식"과 둘 중 하나를 고르는 동그라미 칸 둘
// 글을 눌러도 고를 수 있다 (웹의 label.checkbox). RadioGroup: 안의 동그라미 칸들이 한 값을 나눠 쓰고, 하나를 고르면 onChanged를 부른다
// onChanged가 null이면(올리는 중) 고를 수 없다
class _ConfirmModeChoice extends StatelessWidget {
  const _ConfirmModeChoice({required this.value, required this.onChanged});

  final String value;
  final ValueChanged<String>? onChanged;

  @override
  Widget build(BuildContext context) {
    final changed = onChanged;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        const FormLabel('칼로리 확정 방식'),
        RadioGroup<String>(
          groupValue: value,
          onChanged: (mode) {
            if (mode != null && changed != null) {
              changed(mode);
            }
          },
          child: Column(
            children: [
              _modeTile('AUTO', 'AI가 바로 확정해요', changed != null),
              _modeTile('USER', 'AI가 낸 후보를 보고 내가 확정할게요', changed != null),
            ],
          ),
        ),
      ],
    );
  }

  // 동그라미 칸과 글 한 줄 (동의 칸과 같은 크기와 글자)
  Widget _modeTile(String mode, String text, bool enabled) {
    return RadioListTile<String>(
      value: mode,
      enabled: enabled,
      controlAffinity: ListTileControlAffinity.leading,
      contentPadding: EdgeInsets.zero,
      dense: true,
      activeColor: AppColors.green,
      title: Text(
        text,
        style: const TextStyle(fontSize: 16, color: AppColors.text),
      ),
    );
  }
}

// 동의 칸 (웹의 label.checkbox: 네모 칸과 글을 한 줄에, 글을 눌러도 칸이 바뀐다)
class _ConsentBox extends StatelessWidget {
  const _ConsentBox({required this.value, required this.onChanged});

  final bool value;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) {
    return CheckboxListTile(
      value: value,
      onChanged: (checked) => onChanged(checked ?? false),
      controlAffinity: ListTileControlAffinity.leading,
      contentPadding: EdgeInsets.zero,
      dense: true,
      activeColor: AppColors.green,
      title: const Text(
        '위치와 촬영 시각 제공에 동의해요 (선택)',
        style: TextStyle(fontSize: 16, color: AppColors.text),
      ),
    );
  }
}
