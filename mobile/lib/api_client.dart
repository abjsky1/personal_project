import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;

import 'feed_query.dart';
import 'login_session.dart';
import 'models.dart';

// 로그인이 끝났을 때의 문구 (서버의 ErrorCode.LOGIN_EXPIRED와 같은 문구, JM-136)
// 회원으로 고치려는데 그사이 로그아웃해 실을 로그인 값이 없을 때도 이 문구로 알린다
const String loginEndedText = '로그인이 끝났어요. 마이페이지에서 다시 로그인해 주세요.';

// 찍먹 서버의 앱 API를 부른다 (JM-90, 기획서 19.2절, 13절 JSON API 표)
// 앱 이름표(User-Agent)는 여기서 붙이지 않는다. 앱이 만드는 모든 연결에 main이 한 번에 붙인다 (AppHttpOverrides)
// 로그인했으면(JM-136) 회원으로 하는 요청(글 상세, 회원으로 올리기, 내 글 고치기, 내 정보, 로그아웃, 내 글과 내 기록)에만 로그인 값을 싣는다
// 댓글과 피드백(JM-142)도 같다: 목록과 상세를 받을 때, 회원으로 쓰거나 내 것을 지울 때
class ApiClient {
  // client: 테스트에서 가짜 서버(MockClient)를 넣을 수 있게 받는다. 앱에서는 넘기지 않아 진짜 연결을 쓴다
  // session: 앱의 로그인 상태 (JM-136). 앱은 휴대폰의 보관함에 남기는 것을 넣는다. 넣지 않으면(테스트) 휴대폰에 남기지 않는다
  ApiClient({required this.baseUrl, http.Client? client, LoginSession? session})
    : _client = client ?? http.Client(),
      session = session ?? LoginSession();

  // 부를 서버 주소 (끝에 /가 없다. 예: https://jjikmuk.com)
  final String baseUrl;
  final http.Client _client;
  // 앱의 로그인 상태 (JM-136). 서버가 로그인이 끝났다고 답하면 여기서 지운다 (_memberError)
  final LoginSession session;
  // 앱의 글 화면에서 끼니나 공개를 바꾼 글 (JM-143)
  // 피드와 내 글은 다른 탭이라, 글 화면을 연 쪽의 목록만 그 화면의 답(onLoaded)을 받는다
  // 두 탭이 이 값을 듣고 카드를 맞춘다: 피드에서 나만 보기로 숨긴 글을 내 글에서 다시 공개하면 피드에도 그 자리에 다시 보인다
  final ValueNotifier<PostDetail?> changedPost = ValueNotifier(null);

  // 서버가 이 시간 안에 답하지 않으면 실패로 본다
  static const Duration _timeout = Duration(seconds: 15);
  // 글 올리기는 사진(몇 MB)을 보내고 서버가 줄여 저장하기까지 기다리므로 더 길게 둔다 (JM-130)
  // 2MB 사진을 약한 신호(초당 140kbit 정도)에서도 보낼 수 있는 길이. 지나면 보내던 것을 끊는다 (uploadPost)
  // 여러 장은 한 장마다 이만큼 기다린다 (uploadTimeoutFor, JM-152 검토)
  // 결과지 사진 읽기(JM-149)도 이 시간을 쓴다: 가린 사진(1MB 안팎)을 보내고, 서버가 AI의 답(길어야 30초)을 기다린다
  static const Duration uploadTimeout = Duration(seconds: 120);

  // 사진 photos장을 올릴 때 기다릴 시간: 한 장마다 uploadTimeout (4장이면 8분)
  // 여러 장도 한 요청으로 보내므로, 한 장의 2분에 묶으면 약한 신호에서는 다시 눌러도 늘 다 보내지 못하고 끊긴다 (JM-152 검토)
  static Duration uploadTimeoutFor(int photos) {
    if (photos < 2) {
      return uploadTimeout;
    }
    return uploadTimeout * photos;
  }

  // 확정은 직접 적은 음식이 있으면 서버가 AI에게 사진과 그 이름을 보내 답을 기다린다 (JM-135, 웹에서 35초쯤 걸린 적이 있다)
  // 서버가 AI를 기다리는 끝(연결 5초, 답 30초)보다 넉넉하게 둔다
  static const Duration confirmTimeout = Duration(seconds: 60);

  // 서버가 준 경로(/images/파일이름) 앞에 부른 서버 주소를 붙인다 (기획서 19.2절)
  String imageUrl(String path) {
    return '$baseUrl$path';
  }

  // 사진을 받을 때 실을 머리글 (JM-140)
  // 서버는 나만 보기 글의 사진을 글쓴 회원에게만 보낸다. 웹은 로그인 쿠키로, 앱은 이 머리글의 로그인 값으로 알아본다
  // 공개 글의 사진이거나 로그인하지 않았으면 null: 머리글 없이 받는다 (공개 사진은 누구나 받는다)
  Map<String, String>? photoHeaders(bool privatePost) {
    final token = session.token;
    if (!privatePost || token == null) {
      return null;
    }
    return _loginHeaders(token);
  }

  // 웹 화면의 주소 (JM-136). 가입 화면 아래의 이용약관과 개인정보처리방침을 연다 (가입과 찾기는 JM-155부터 앱 화면이다)
  Uri webPage(String path) {
    return Uri.parse('$baseUrl$path');
  }

  // POST /api/login (JM-136). 웹의 로그인 화면과 같은 확인, 같은 문구, 같은 횟수 제한이다. 앱의 로그인은 늘 30일 이어진다
  // 200이면 받은 로그인 값과 닉네임을 로그인 상태(session)에 두고 휴대폰의 보관함에도 남긴다
  // 200이 아니면 ApiException을 던진다. 문구(message)는 웹의 로그인 화면과 같다:
  // 아이디나 비밀번호가 다르면 401 LOGIN_FAILED (막히기 5번 전부터는 남은 횟수가 붙는다), 10번 틀려 막혔으면 403 LOGIN_LOCKED,
  // 같은 IP에서 1분에 30번을 넘으면 429 TOO_MANY_LOGINS, 회원 기능을 끈 서버면 404
  Future<void> login(String loginId, String password) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/login'),
          headers: _jsonHeaders,
          body: jsonEncode({'loginId': loginId, 'password': password}),
        )
        .timeout(_timeout);
    final json = _readJson(response);
    await session.save(
      LoginUser(
        token: json['token'] as String,
        nickname: json['nickname'] as String,
      ),
    );
  }

  // POST /api/logout (JM-136). 휴대폰의 로그인을 먼저 지우고, 서버에 이 로그인을 끝내라고 알린다
  // 먼저 지우는 까닭 (JM-136 검토): 알리는 동안(약한 신호에서 15초까지) 다른 화면이 이 로그인으로 글을 올리지 않게,
  // 그사이 앱이 꺼져도 다음에 켤 때 로그인이 되살아나지 않게, 그사이 다시 로그인해도 늦게 끝난 로그아웃이 새 로그인을 지우지 않게
  // 서버는 늘 204로 답한다. 알리지 못해도(인터넷이 꺼짐) 이 휴대폰에서는 로그아웃한 것이다 (서버의 로그인은 30일이 지나면 끝난다)
  Future<void> logout() async {
    final token = session.token;
    if (token == null) {
      return;
    }
    await session.clear();
    try {
      await _client
          .post(Uri.parse('$baseUrl/api/logout'), headers: _loginHeaders(token))
          .timeout(_timeout);
    } catch (error) {
      debugPrint('로그아웃을 서버에 알리지 못했다: $error');
    }
  }

  // 앱을 켤 때 (main): 휴대폰에 남긴 로그인을 읽고(있으면 로그인한 모양으로), 서버에 아직 쓸 수 있는지 묻는다 (끝났으면 지운다)
  Future<void> restoreLogin() async {
    await session.restore();
    await checkLogin();
  }

  // 묻는 중인 로그인 확인 (JM-136 검토). 앞의 확인이 끝나기 전에 또 부르면 새로 묻지 않고 그 확인을 함께 기다린다
  // 앱으로 돌아올 때마다(제어 센터를 내렸다 올려도) 묻는데, 겹쳐 물으면 늦게 온 앞의 답이 새 닉네임을 옛 닉네임으로 되돌릴 수 있다
  Future<void>? _checking;

  // GET /api/me (JM-136). 앱을 켤 때와 앱으로 돌아올 때 휴대폰에 남긴 로그인을 아직 쓸 수 있는지 묻는다
  // 쓸 수 있으면 닉네임을 맞춘다 (웹에서 바꿨을 수 있다). 로그인이 끝났으면(401) 휴대폰의 로그인을 지운다 (_memberError)
  // 묻지 못했으면(인터넷이 꺼짐) 그대로 둔다. 다음에 회원으로 보내는 요청이 끝난 것을 알게 된다
  Future<void> checkLogin() {
    return _checking ??= _askLogin().whenComplete(() => _checking = null);
  }

  Future<void> _askLogin() async {
    final token = session.token;
    if (token == null) {
      return;
    }
    final writes = _nicknameWrites;
    try {
      final response = await _client
          .get(Uri.parse('$baseUrl/api/me'), headers: _readHeaders(token))
          .timeout(_timeout);
      final json = _readMemberJson(response, token);
      final nickname = json['nickname'] as String;
      if (writes == _nicknameWrites &&
          session.token == token &&
          session.user?.nickname != nickname) {
        await session.save(LoginUser(token: token, nickname: nickname));
      }
    } catch (error) {
      debugPrint('로그인을 확인하지 못했다: $error');
    }
  }

  // GET /api/posts?page=N. 조건(query)을 주면 검색어와 필터도 함께 보낸다 (JM-123)
  Future<FeedPage> fetchFeed(
    int page, {
    FeedQuery query = FeedQuery.none,
  }) async {
    // Uri.replace : 주소 뒤에 ?page=1&q=... 를 붙인다. 한글과 빈칸은 주소에 쓸 수 있는 글자로 바꿔 준다
    final uri = Uri.parse('$baseUrl/api/posts')
        .replace(queryParameters: query.toParameters(page));
    final json = await _getJson(uri);
    return FeedPage.fromJson(json);
  }

  // GET /api/tags. 필터 판을 처음 열 때 한 번 부른다 (JM-123)
  Future<TagCatalog> fetchTags() async {
    final json = await _getJson(Uri.parse('$baseUrl/api/tags'));
    return TagCatalog.fromJson(json);
  }

  // GET /api/me/posts?page=N (JM-140). 내 글: 웹 마이페이지의 내 글과 같은 글(나만 보기 글도)을 24개씩 최신순으로 받는다
  // 카드는 피드와 같은 모양에 끼니와 나만 보기가 붙어 FeedPage로 읽는다. 마지막 쪽 뒤의 번호면 빈 목록이다
  // 로그인 값을 싣는다. 그사이 로그아웃했으면 보내지 않고 401 LOGIN_EXPIRED를 던진다 (_memberToken)
  // 로그인이 끝났다는 답(401)이면 휴대폰의 로그인을 지우고 던진다: 마이페이지가 로그인 칸으로 바뀐다 (_memberError)
  Future<FeedPage> fetchMyPosts(int page) async {
    final token = _memberToken();
    final uri = Uri.parse('$baseUrl/api/me/posts')
        .replace(queryParameters: {'page': '$page'});
    final response = await _client
        .get(uri, headers: _readHeaders(token))
        .timeout(_timeout);
    return FeedPage.fromJson(_readMemberJson(response, token));
  }

  // GET /api/me/days?date=2026-12-09 (JM-140). 내 기록의 하루. date가 없으면 먹은 날로 치는 오늘이다
  // 틀린 날짜, 앞날, 아주 먼 옛날은 서버가 오늘로 답한다 (웹의 내 기록과 같다). 로그인 값은 fetchMyPosts처럼 싣는다
  Future<MyDay> fetchMyDay([String? date]) async {
    final token = _memberToken();
    var uri = Uri.parse('$baseUrl/api/me/days');
    if (date != null) {
      uri = uri.replace(queryParameters: {'date': date});
    }
    final response = await _client
        .get(uri, headers: _readHeaders(token))
        .timeout(_timeout);
    return MyDay.fromJson(_readMemberJson(response, token));
  }

  // GET /api/me/account (JM-154). 계정 탭: 지금 닉네임과 다음에 닉네임을 바꿀 수 있는 때. 로그인 값은 fetchMyPosts처럼 싣는다
  Future<MyAccount> fetchAccount() async {
    final token = _memberToken();
    final writes = _nicknameWrites;
    final response = await _client
        .get(Uri.parse('$baseUrl/api/me/account'), headers: _readHeaders(token))
        .timeout(_timeout);
    final account = MyAccount.fromJson(_readMemberJson(response, token));
    if (writes == _nicknameWrites) {
      await _syncNickname(token, account.nickname);
    }
    return account;
  }

  // 닉네임 바꾸기를 보내고 답을 받은 횟수 (보낼 때와 답이 끝날 때 하나씩, JM-154 검토)
  // 읽기(fetchAccount, checkLogin)는 읽는 사이 이 수가 바뀌었으면 받은 닉네임을 로그인 상태에 넣지 않는다:
  // 바꾸기 전에 서버가 읽은 옛 닉네임이 바꾸기의 답보다 늦게 와 새 닉네임을 되돌릴 수 있다
  int _nicknameWrites = 0;

  // POST /api/me/account/nickname (JM-154, 웹 계정 화면의 [닉네임 바꾸기]와 같은 규칙과 문구)
  // 200이면 바꾼 뒤의 계정 탭을 돌려주고(notice "닉네임을 바꿨어요. …"), 로그인 상태의 닉네임도 바꾼다 (마이페이지의 "닉네임 님")
  // 200이 아니면 ApiException을 던진다: 바꾸지 못하면 400과 nickname 칸의 문구 (빈 칸, 20자 넘음, 쓸 수 없는 글자, 지금과 같음,
  // 다른 회원이 씀, 하루가 안 됨), 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  // 같은 닉네임을 다시 보내면 "지금 닉네임과 같아요."라서, 답을 받지 못해 바뀌었는지 모를 때 다시 눌러도 두 번 바뀌지 않는다
  Future<MyAccount> changeNickname(String nickname) async {
    final token = _memberToken();
    _nicknameWrites++;
    try {
      final response = await _client
          .post(
            Uri.parse('$baseUrl/api/me/account/nickname'),
            headers: _writeHeaders(token),
            body: jsonEncode({'nickname': nickname}),
          )
          .timeout(_timeout);
      final account = MyAccount.fromJson(_readMemberJson(response, token));
      await _syncNickname(token, account.nickname);
      return account;
    } finally {
      _nicknameWrites++;
    }
  }

  // POST /api/me/account/password (JM-154, 웹의 비밀번호 바꾸기와 같은 규칙과 문구). 돌려주는 것은 바꾼 뒤의 알림
  // 서버는 이 회원의 로그인을 모두 끝내고(이 앱이 보낸 값도) 새 로그인 값을 준다. 그 값을 로그인 상태와 휴대폰의 보관함에 둔다
  // 그사이 로그아웃했거나 다른 계정으로 로그인했으면 새 값을 두지 않고 서버에 그 로그인을 끝내라고 알린다 (남은 로그인이 없게)
  // 200이 아니면 ApiException을 던진다: 칸이 틀리면 400과 칸의 문구 (currentPassword, password, passwordFits, passwordSame),
  // 지금 비밀번호가 틀렸거나 막혔거나 너무 자주 했거나 오늘 20번을 넘었으면 400과 currentPassword의 문구,
  // 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  // 답을 받지 못했으면 바뀌었는지 모른다: 바뀌었으면 이 휴대폰의 로그인 값도 끝났다 (화면이 checkLogin으로 묻는다)
  Future<String> changePassword({
    required String currentPassword,
    required String password,
    required String passwordAgain,
  }) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/account/password'),
          headers: _writeHeaders(token),
          body: jsonEncode({
            'currentPassword': currentPassword,
            'password': password,
            'passwordAgain': passwordAgain,
          }),
        )
        .timeout(_timeout);
    final json = _readMemberJson(response, token);
    final renewed = json['token'] as String;
    // 보낸 값이 아직 로그인 상태이거나, 그사이 옛 값의 401로만 지워졌으면(다시 로그인하거나 로그아웃하지 않음) 새 값을 둔다
    if (session.token == token ||
        (session.token == null && session.endedToken == token)) {
      await session.save(
        LoginUser(token: renewed, nickname: json['nickname'] as String),
      );
    } else {
      unawaited(_endLogin(renewed));
    }
    return json['notice'] as String;
  }

  // POST /api/me/account/withdraw (JM-154, 웹의 탈퇴와 같은 규칙과 문구). 지금 비밀번호를 보낸다
  // 204면 탈퇴했다: 휴대폰의 로그인을 지운다 (서버에서도 이 회원의 로그인이 모두 지워졌다)
  // 204가 아니면 ApiException을 던진다: 비밀번호가 비었거나 틀렸거나 막혔거나 너무 자주 했으면 400과 password 칸의 문구,
  // 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  // 답을 받지 못했으면 탈퇴했는지 모른다: 탈퇴했으면 이 로그인 값도 끝났다 (화면이 checkLogin으로 묻는다)
  Future<void> withdraw(String password) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/account/withdraw'),
          headers: _writeHeaders(token),
          body: jsonEncode({'password': password}),
        )
        .timeout(_timeout);
    if (response.statusCode != 204) {
      throw _memberError(response, token);
    }
    if (session.token == token) {
      await session.clear();
    }
  }

  // ---- 가입과 아이디, 비밀번호 찾기 (JM-155) ----
  // 로그인하지 않고 부른다. 웹의 가입 화면, 찾기 화면과 같은 처리, 같은 칸 검사, 같은 문구, 같은 횟수 제한이다
  // 표(ticket)는 서버가 답으로 준 값을 화면이 들고 있다가 다음 요청에 싣는다 (웹은 쿠키에 둔다)
  // 200이 아니면 ApiException을 던진다: 칸이 틀리면 400과 칸마다의 문구 (코드 칸은 code), 회원 기능이 없는 서버면 404,
  // 가입이나 찾기가 없으면 410 (SIGNUP_GONE, FIND_GONE), 새 비밀번호가 이미 정해졌으면 409 PASSWORD_ALREADY_RESET

  // POST /api/signup. 아이디와 이메일의 앞뒤 빈칸은 떼고 보낸다 (웹은 브라우저의 칸이 뗀다). 비밀번호와 닉네임은 쓴 그대로
  Future<CodeSent> startSignup({
    required String loginId,
    required String email,
    required String password,
    required String nickname,
    required bool over14,
  }) async {
    final json = await _postPublic('/api/signup', {
      'loginId': loginId.trim(),
      'email': email.trim(),
      'password': password,
      'nickname': nickname,
      'over14': over14,
    });
    return CodeSent.fromJson(json);
  }

  // POST /api/signup/code. 맞으면 회원이 되고 로그인한다: 받은 로그인 값과 닉네임을 로그인 상태와 휴대폰의 보관함에 둔다
  Future<void> confirmSignup(String ticket, String code) async {
    final json = await _postPublic('/api/signup/code', {
      'ticket': ticket,
      'code': code.trim(),
    });
    await _startLogin(json);
  }

  // POST /api/signup/code/resend. 돌려주는 것은 다시 보냈다는 알림
  Future<String> resendSignupCode(String ticket) async {
    final json = await _postPublic('/api/signup/code/resend', {
      'ticket': ticket,
    });
    return json['notice'] as String;
  }

  // POST /api/find/id. 가입한 이메일이든 아니든 같은 답이다. 돌려주는 것은 메일을 보낸 이메일
  Future<String> findId(String email) async {
    final json = await _postPublic('/api/find/id', {'email': email.trim()});
    return json['email'] as String;
  }

  // POST /api/find/password. 아이디와 이메일이 맞지 않아도 같은 답이다 (메일로만 갈린다)
  Future<CodeSent> startPasswordFind(String loginId, String email) async {
    final json = await _postPublic('/api/find/password', {
      'loginId': loginId.trim(),
      'email': email.trim(),
    });
    return CodeSent.fromJson(json);
  }

  // POST /api/find/password/code. 맞으면 새 찾기표와 아이디를 돌려준다
  Future<CodeChecked> confirmPasswordFind(String ticket, String code) async {
    final json = await _postPublic('/api/find/password/code', {
      'ticket': ticket,
      'code': code.trim(),
    });
    return CodeChecked.fromJson(json);
  }

  // POST /api/find/password/code/resend. 돌려주는 것은 다시 보냈다는 알림
  Future<String> resendPasswordCode(String ticket) async {
    final json = await _postPublic('/api/find/password/code/resend', {
      'ticket': ticket,
    });
    return json['notice'] as String;
  }

  // POST /api/find/password/new. 정하면 그 계정의 로그인이 모두 끝나고 이 앱만 새로 로그인한다
  // 받은 로그인 값을 로그인 상태와 휴대폰의 보관함에 두고, 서버의 알림을 돌려준다
  Future<String> resetPassword({
    required String ticket,
    required String password,
    required String passwordAgain,
  }) async {
    final json = await _postPublic('/api/find/password/new', {
      'ticket': ticket,
      'password': password,
      'passwordAgain': passwordAgain,
    });
    await _startLogin(json);
    return json['notice'] as String;
  }

  // 가입이나 새 비밀번호로 받은 로그인을 둔다
  // 앞서 다른 로그인이 있었으면(계정 탭의 "지금 비밀번호를 모르겠어요"로 연 비밀번호 찾기) 그 로그인을 서버에서 끝낸다:
  // 같은 계정이면 서버가 이미 끝냈고(새 비밀번호를 정하면 그 계정의 로그인이 모두 끝난다), 다른 계정이면 남지 않게 끝낸다 (웹도 이 브라우저의 앞 로그인을 끝낸다)
  Future<void> _startLogin(Map<String, dynamic> json) async {
    final previous = session.token;
    final token = json['token'] as String;
    await session.save(
      LoginUser(token: token, nickname: json['nickname'] as String),
      newMember: true,
    );
    if (previous != null && previous != token) {
      unawaited(_endLogin(previous));
    }
  }

  // 로그인 없이 JSON을 보내고 200의 JSON을 읽는다 (가입과 찾기). 200이 아니면 ApiException을 던진다
  Future<Map<String, dynamic>> _postPublic(
    String path,
    Map<String, Object> body,
  ) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl$path'),
          headers: _jsonHeaders,
          body: jsonEncode(body),
        )
        .timeout(_timeout);
    return _readJson(response);
  }

  // 받은 닉네임이 로그인 상태의 닉네임과 다르면 맞춘다 (그사이 로그아웃했거나 다른 계정이면 그대로 둔다. _askLogin과 같다)
  Future<void> _syncNickname(String token, String nickname) async {
    if (session.token == token && session.user?.nickname != nickname) {
      await session.save(LoginUser(token: token, nickname: nickname));
    }
  }

  // 이 로그인 값을 서버에서 끝낸다 (로그아웃처럼 보낸다. 알리지 못해도 30일이 지나면 끝난다)
  // 비밀번호를 바꾼 답이 늦게 온 때(JM-154)와, 가입이나 새 비밀번호로 앞의 로그인을 바꾼 때(JM-155) 부른다
  Future<void> _endLogin(String token) async {
    try {
      await _client
          .post(Uri.parse('$baseUrl/api/logout'), headers: _loginHeaders(token))
          .timeout(_timeout);
    } catch (error) {
      debugPrint('남은 로그인을 서버에서 끝내지 못했다: $error');
    }
  }

  // GET /api/me/body (JM-144). 마이페이지의 몸: 권장량 상자의 문장과 몸 정보 칸의 값 (웹의 몸 탭과 같은 값). 로그인 값은 fetchMyPosts처럼 싣는다
  Future<MyBody> fetchBody() async {
    final token = _memberToken();
    final response = await _client
        .get(Uri.parse('$baseUrl/api/me/body'), headers: _readHeaders(token))
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // POST /api/me/body (JM-144, 웹 몸 탭의 [저장]과 같은 규칙). values는 칸에 넣은 그대로, consent는 처음 저장할 때의 동의 칸
  // 200이면 저장한 뒤의 몸을 돌려준다 (notice "몸 정보를 저장했어요."). 보내지 않은 칸(null)은 비운다 (웹과 같다)
  // 200이 아니면 ApiException을 던진다: 칸이 틀리면 400과 칸마다의 문구(웹과 같은 문구. 모든 칸이 비었으면 폼 전체의 문구로 칸 이름 "form"),
  // 처음 저장인데 동의하지 않았으면 400과 consent의 문구, 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  // 같은 값을 다시 저장해도 한 번 저장한 것과 같다 (답을 받지 못했으면 다시 눌러도 된다)
  Future<MyBody> saveBody(BodyValues values, {required bool consent}) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/body'),
          headers: _writeHeaders(token),
          body: jsonEncode(values.toJson(consent: consent)),
        )
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // POST /api/me/body/delete (JM-144, 웹의 "몸 정보 지우기"). 본문은 없다. 체성분 측정은 지우지 않는다 (따로 동의했다)
  // 200이면 지운 뒤의 몸을 돌려준다 (notice "몸 정보를 지웠어요.", 이미 없었으면 "지울 몸 정보가 없어요.")
  // 200이 아니면 ApiException을 던진다: 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<MyBody> deleteBody() async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/body/delete'),
          headers: _readHeaders(token),
        )
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // GET /api/me/body/compositions/{id} (JM-147, 웹의 체성분 측정 화면). 고치기 화면의 칸과 맞춰 본 결과 (노란 칸, 계산한 값)
  // 200이 아니면 ApiException을 던진다: 다른 회원의 측정이거나 그사이 지웠으면 404 BODY_COMP_NOT_FOUND (문구는 서버의 것을 그대로 보인다),
  // 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  Future<CompDetail> fetchComp(int id) async {
    final token = _memberToken();
    final response = await _client
        .get(
          Uri.parse('$baseUrl/api/me/body/compositions/$id'),
          headers: _readHeaders(token),
        )
        .timeout(_timeout);
    return CompDetail.fromJson(_readMemberJson(response, token));
  }

  // 체성분 넣기 (id가 null이면 POST /api/me/body/compositions) 와 고치기 (POST /api/me/body/compositions/{id}) (JM-147, 웹 체성분 화면의 [저장])
  // values: 칸 이름 → 칸에 쓴 그대로 (검사일 "2026-12-14", 검사 시각 "07:30"이나 null, 숫자 칸과 기종은 쓴 글자). 맞는 값인지는 서버가 웹과 같은 규칙으로 본다
  // consent: 처음 넣을 때의 동의 칸. accept: 맞춰 보기에 걸린 뒤 [이대로 저장]을 눌렀는지
  // 200이면 저장한 뒤의 몸을 돌려준다 (compNotice "체성분 측정을 저장했어요." 또는 "측정을 고쳤어요.")
  // 200이 아니면 ApiException을 던진다: 400이면 칸마다의 문구(fieldErrors. 폼 전체는 "form")와 맞춰 본 결과(body의 "check".
  // 칸 검사에 걸려 맞춰 보기 전에 멈췄으면 null), 고치는 측정이 없으면 404 BODY_COMP_NOT_FOUND, 로그인이 끝났으면 401 LOGIN_EXPIRED
  // 넣기는 답을 받지 못해 같은 값으로 다시 눌러도 측정이 둘 생기지 않는다: 같은 검사일시의 측정이 있으면 서버가 400과 검사일 칸의 문구를 준다.
  // 그 문구는 앞서 보낸 것이 저장된 것일 수 있어서, 측정 화면이 몸 탭의 목록을 보라고 함께 알린다 (compMaybeSaved, JM-147 PR 전 검토)
  Future<MyBody> saveComp(
    int? id,
    Map<String, String?> values, {
    required bool consent,
    required bool accept,
  }) async {
    final token = _memberToken();
    final path = id == null
        ? '/api/me/body/compositions'
        : '/api/me/body/compositions/$id';
    final response = await _client
        .post(
          Uri.parse('$baseUrl$path'),
          headers: _writeHeaders(token),
          body: jsonEncode({...values, 'consent': consent, 'accept': accept}),
        )
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // POST /api/me/body/compositions/{id}/delete (JM-147, 웹의 "측정 지우기"). 본문은 없다
  // 200이면 지운 뒤의 몸을 돌려준다 (compNotice "측정을 지웠어요.", 이미 없었으면 "지울 측정이 없어요.")
  // 200이 아니면 ApiException을 던진다: 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<MyBody> deleteComp(int id) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/body/compositions/$id/delete'),
          headers: _readHeaders(token),
        )
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // POST /api/me/body/sheet/read (JM-149, 웹 결과지 사진의 [가리고 읽기]). 회원번호를 가린 결과지 사진(JPEG)을 업로드 모양(multipart)의 photo로 보낸다
  // 서버가 사진을 Google(Gemini)로 보내 칸을 읽고, 읽은 값을 잠시 들고 있다가 열쇠(info.token)를 준다. 사진은 저장하지 않는다
  // 200이면 웹의 결과지 확인 화면과 같은 값(AppSheet)을 돌려준다
  // 200이 아니면 ApiException을 던진다 (문구는 웹과 같은 서버의 것): 사진이 아니거나 4MB를 넘으면 400 BODY_SHEET_BAD_PHOTO,
  // 결과지가 아니면 400 BODY_SHEET_NOT_SHEET, 오늘의 상한이면 429 BODY_SHEET_LIMIT, AI가 답하지 못하면 502 BODY_SHEET_FAILED,
  // 한꺼번에 많으면 503 BODY_SHEET_BUSY, 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  // 저장은 하지 않으니 답을 받지 못했으면 다시 읽어도 된다 (오늘 읽은 횟수에는 든다)
  Future<AppSheet> readSheet(Uint8List jpeg) async {
    final token = _memberToken();
    final request = http.MultipartRequest(
      'POST',
      Uri.parse('$baseUrl/api/me/body/sheet/read'),
    );
    request.headers.addAll(_readHeaders(token));
    // 파일 이름이 있어야 서버가 글자 칸이 아니라 파일로 받는다 (서버는 이름이 아니라 앞의 바이트로 JPEG인지 본다)
    request.files.add(
      http.MultipartFile.fromBytes('photo', jpeg, filename: 'sheet.jpg'),
    );
    final response = await _client
        .send(request)
        .then(http.Response.fromStream)
        .timeout(uploadTimeout);
    return AppSheet.fromJson(_readMemberJson(response, token));
  }

  // POST /api/me/body/sheet/save (JM-149, 웹 결과지 확인 화면의 [확인하고 저장]). 체성분 넣기(saveComp)와 같은 칸에 셋이 더 붙는다
  // read: 읽은 값의 열쇠 (사라졌으면 null). 서버가 읽은 값을 찾으면 AI가 처음 읽은 값과 결과지의 신장을 함께 남긴다
  // history: 결과지의 지난 측정도 가져올지 (읽은 값이 사라졌으면 가져오지 못한다)
  // 200이면 저장한 뒤의 몸을 돌려준다 (compNotice "체성분 측정을 저장했어요. 지난 측정 2개도 가져왔어요." 처럼 웹의 알림과 같다)
  // 200이 아니면 ApiException을 던진다: 400이면 칸마다의 문구와 맞춰 본 결과(body의 "check"), 그리고 다시 구한 결과지의 것
  // (body의 "sheet". 보낸 검사일로 다시 본 신체변화, 읽은 값이 사라졌으면 열쇠가 null), 로그인이 끝났으면 401 LOGIN_EXPIRED
  // 답을 받지 못해 다시 눌러도 측정이 둘 생기지 않는다: 같은 검사일시의 측정이 있으면 400과 검사일 칸의 문구 (saveComp와 같다)
  Future<MyBody> saveSheet(
    String? read,
    Map<String, String?> values, {
    required bool history,
    required bool consent,
    required bool accept,
  }) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/body/sheet/save'),
          headers: _writeHeaders(token),
          body: jsonEncode({
            ...values,
            'read': read,
            'history': history,
            'consent': consent,
            'accept': accept,
          }),
        )
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // POST /api/me/body/compositions/delete-all (JM-147, 웹의 "체성분 모두 지우기". 동의를 거두는 것과 같다)
  // confirm: "모두 지울게요" 칸에 표시했는지. 표시하지 않았으면 서버가 지우지 않고 400과 "confirm"의 문구를 준다
  // 200이면 지운 뒤의 몸을 돌려준다 (compNotice "체성분 측정 3개를 모두 지웠어요.", 지울 것이 없었으면 "지울 측정이 없어요.")
  // 200이 아니면 ApiException을 던진다: 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<MyBody> deleteAllComps({required bool confirm}) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/me/body/compositions/delete-all'),
          headers: _writeHeaders(token),
          body: jsonEncode({'confirm': confirm}),
        )
        .timeout(_timeout);
    return MyBody.fromJson(_readMemberJson(response, token));
  }

  // GET /api/posts/{id}. 없는 글이나 지운 글이면 ApiException(404)을 던진다
  // 로그인했으면 로그인 값을 싣는다 (JM-136): 서버가 내 글인지(mine) 알려 준다
  // 끝난 로그인 값이어도 서버는 401로 막지 않고 로그인하지 않은 것으로 본다 (읽기는 누구나 할 수 있다)
  Future<PostDetail> fetchPost(int id) async {
    final response = await _client
        .get(
          Uri.parse('$baseUrl/api/posts/$id'),
          headers: _readHeaders(session.token),
        )
        .timeout(_timeout);
    return PostDetail.fromJson(_readJson(response));
  }

  // GET /api/posts/{id}/comments?cursor=N (JM-128). 웹 글 상세의 댓글과 같은 댓글을 20개씩, 오래된 순으로 받는다
  // cursor가 없으면 처음부터, 있으면 그 번호 다음 댓글부터 (앞 쪽의 nextCursor를 그대로 보낸다)
  // 200이 아니면 ApiException을 던진다 (없는 글이나 지운 글이면 404)
  // 로그인했으면 로그인 값을 싣는다 (JM-142): 서버가 댓글마다 내 댓글인지(mine) 알려 준다
  // 끝난 로그인 값이어도 서버는 401로 막지 않고 로그인하지 않은 것으로 본다 (글 상세와 같다)
  Future<CommentPage> fetchComments(int id, {int? cursor}) async {
    final uri = Uri.parse(
      '$baseUrl/api/posts/$id/comments',
    ).replace(queryParameters: cursor == null ? null : {'cursor': '$cursor'});
    final response = await _client
        .get(uri, headers: _readHeaders(session.token))
        .timeout(_timeout);
    return CommentPage.fromJson(_readJson(response));
  }

  // GET /api/posts/{id}/analysis (JM-130). 분석 상태 글자만 받는다 (PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED)
  // 웹 글 상세가 분석이 끝났는지 2초마다 묻는 것과 같은 API다. 200이 아니면 ApiException을 던진다 (분석 기록이 없는 글이면 404)
  // 로그인했으면 로그인 값을 싣는다 (JM-140 PR 전 검토): 서버는 나만 보기 글의 분석 상태를 글쓴 회원에게만 알려 준다.
  // 싣지 않으면 내 나만 보기 글이 분석 중일 때 404를 받아 묻기를 멈추고, 결과가 나와도 "분석 중"에 멈춘다
  Future<String> fetchAnalysisStatus(int id) async {
    final response = await _client
        .get(
          Uri.parse('$baseUrl/api/posts/$id/analysis'),
          headers: _readHeaders(session.token),
        )
        .timeout(_timeout);
    return _readJson(response)['status'] as String;
  }

  // POST /api/posts (JM-130). 웹 글쓰기 폼과 같은 칸을 업로드 모양(multipart)으로 보낸다: 사진(image, 4장까지. JM-152)과 글자 칸들
  // 201이면 새 글의 번호를 돌려준다. 아니면 ApiException을 던진다:
  // 칸 검사나 사진 검사에 걸리면 400과 칸마다의 문구(fieldErrors, 웹 폼이 칸 아래에 보여 주는 문구. 4장을 넘으면 사진 칸의 문구),
  // 사진 한 장이 10MB를 넘으면 413 FILE_TOO_LARGE, 너무 자주 올리면 429 (웹과 같은 횟수 제한, 문구는 message)
  // 답을 받지 못하면(끊긴 연결, 2분 넘김. 여러 장이면 한 장마다 2분) UploadInterrupted를 던진다. 본문을 다 보냈는지(sentAll)를 담는다
  // 한글이 든 글자 칸은 http 패키지가 UTF-8이라고 적어 보낸다
  // 회원으로 올리면(JM-136) 로그인 값을 싣는다. 로그인이 끝났으면 401 LOGIN_EXPIRED (글은 저장되지 않는다)
  Future<int> uploadPost(PostUpload upload) async {
    // 0. 회원으로 올리는데 그사이 로그아웃했으면 보내지 않는다 (타이머를 만들기 전에)
    final token = upload.asMember ? _memberToken() : null;
    // 1. 2분이 지나면 보내던 것을 끊는다 (abortTrigger). 끊으면 아직 연결에 넘기지 않은 바이트는 더 보내지 않는다 (JM-130 검토)
    //    다만 이미 넘긴 바이트는 휴대폰 운영체제가 끊은 뒤에도 마저 보낸다. 안드로이드 에뮬레이터는 1MB 사진을 처음에 다 받아 두었고,
    //    앱이 끊고 2분 26초 뒤에 서버에 다 닿아 글이 생겼다 (JM-130 draft2). 그래서 다 넘긴 뒤 끊기면 "올라갔는지 모른다"로 본다 (sentAll)
    //    여러 장이면 한 장마다 2분을 기다린다 (uploadTimeoutFor, JM-152 검토)
    final limit = uploadTimeoutFor(upload.photos.length);
    final deadline = Completer<void>();
    final timer = Timer(limit, deadline.complete);
    final request = _UploadRequest(
      Uri.parse('$baseUrl/api/posts'),
      abortTrigger: deadline.future,
    );
    request.headers['Accept'] = 'application/json';
    if (token != null) {
      request.headers.addAll(_loginHeaders(token));
    }
    request.fields.addAll(upload.fields());
    // 사진은 고른 차례대로 같은 칸 이름(image)으로 한 장씩 (JM-152, 웹 글쓰기와 같다. 서버는 받은 차례를 그대로 지킨다)
    for (final photo in upload.photos) {
      // 파일 이름이 있어야 서버가 글자 칸이 아니라 파일로 받는다
      request.files.add(
        http.MultipartFile.fromBytes(
          'image',
          photo.bytes,
          filename: photo.fileName,
        ),
      );
    }
    // 2. 보내기 시작해서 답을 다 받을 때까지를 한 번에 잰다
    //    timeout은 끊기를 따르지 않는 연결(테스트의 가짜 서버)에서도 같은 때에 멈추게 한다
    final http.Response response;
    try {
      response = await _client
          .send(request)
          .then(http.Response.fromStream)
          .timeout(limit);
    } catch (error) {
      throw UploadInterrupted(sentAll: request.sentAll, cause: error);
    } finally {
      timer.cancel();
    }
    if (response.statusCode != 201) {
      throw _memberError(response, token);
    }
    final json = jsonDecode(_text(response)) as Map<String, dynamic>;
    return (json['id'] as num).toInt();
  }

  // POST /api/posts/{id}/app-view (기획서 19.3절). 글 상세를 처음 열 때 한 번 부른다
  Future<void> sendAppView(int id) {
    return _sendView(Uri.parse('$baseUrl/api/posts/$id/app-view'));
  }

  // 앱 조회 기록 하나를 보낸다 (글과 공지가 같이 쓴다)
  // 운영자가 참고하는 기록이라, 실패해도 화면에는 알리지 않고 개발 로그에만 남긴다
  Future<void> _sendView(Uri uri) async {
    try {
      final response = await _client.post(uri).timeout(_timeout);
      if (response.statusCode != 204) {
        debugPrint('앱 조회 기록을 남기지 못했다: ${response.statusCode}');
      }
    } catch (error) {
      debugPrint('앱 조회 기록을 보내지 못했다: $error');
    }
  }

  // POST /api/posts/{id}/like (JM-59, 웹과 같은 API). 좋아요를 1 올리고, 서버가 센 수를 돌려준다 (JM-127)
  // 200이 아니면 ApiException을 던진다: 한 글에 짧은 시간 동안 너무 많이 눌렸으면 429, 없는 글이나 지운 글이면 404
  Future<int> like(int id) async {
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/like'),
          headers: {'Accept': 'application/json'},
        )
        .timeout(_timeout);
    final json = _readJson(response);
    return (json['likeCount'] as num).toInt();
  }

  // POST /api/posts/{id}/memo (JM-135, 웹의 메모 수정과 같은 규칙). 메모와 글을 올릴 때 넣은 비밀번호를 보낸다
  // password가 null이면 로그인한 글쓴이로 고친다 (JM-136, 내 글): 비밀번호 대신 로그인 값을 싣는다
  // 200이면 고친 뒤의 글(GET /api/posts/{id}와 같은 모양)을 돌려준다. 앞뒤 빈칸은 서버가 떼고, 빈 메모는 메모가 없어진다
  // 200이 아니면 ApiException을 던진다: 칸 검사에 걸리면 400과 칸마다의 문구(memo, password, 웹과 같은 문구),
  // 비밀번호가 틀리면 403 INVALID_PASSWORD, 남의 회원 글이면 403 NOT_POST_OWNER, 없거나 지운 글이면 404 POST_NOT_FOUND,
  // 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  Future<PostDetail> updateMemo(int id, String memo, String? password) async {
    final token = password == null ? _memberToken() : null;
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/memo'),
          headers: _writeHeaders(token),
          body: jsonEncode({'memo': memo, 'password': ?password}),
        )
        .timeout(_timeout);
    return PostDetail.fromJson(_readMemberJson(response, token));
  }

  // POST /api/posts/{id}/meal (JM-143, 웹 글 화면의 "끼니와 날짜"와 같은 규칙). 로그인한 글쓴이만 (내 글)
  // meal은 끼니의 이름표("LUNCH"), eatenOn은 먹은 날("2026-12-09"). 고르지 않았으면 null을 그대로 보내 서버의 문구를 받는다
  // 200이면 고친 뒤의 글을 돌려준다. 200이 아니면 ApiException을 던진다: 칸이 비었거나 틀리거나 고를 수 없는 날이면
  // 400과 칸마다의 문구(meal, eatenOn, 웹과 같은 문구), 남의 글이면 403 NOT_POST_OWNER, 없거나 지운 글이면 404 POST_NOT_FOUND,
  // 로그인이 끝났으면 401 LOGIN_EXPIRED (휴대폰의 로그인도 지운다)
  Future<PostDetail> changeMeal(int id, String? meal, String? eatenOn) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/meal'),
          headers: _writeHeaders(token),
          body: jsonEncode({'meal': meal, 'eatenOn': eatenOn}),
        )
        .timeout(_timeout);
    return PostDetail.fromJson(_readMemberJson(response, token));
  }

  // POST /api/posts/{id}/visibility (JM-143, 웹 글 화면의 "공개 바꾸기"와 같다). 로그인한 글쓴이만 (내 글)
  // private이 true면 나만 보기로, false면 모두에게 공개로 바꾼다. 200이면 바꾼 뒤의 글을 돌려준다
  // 200이 아니면 ApiException을 던진다: 남의 글이면 403 NOT_POST_OWNER, 없거나 지운 글이면 404 POST_NOT_FOUND,
  // 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<PostDetail> changeVisibility(int id, {required bool private}) async {
    final token = _memberToken();
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/visibility'),
          headers: _writeHeaders(token),
          body: jsonEncode({'visibility': private ? 'PRIVATE' : 'PUBLIC'}),
        )
        .timeout(_timeout);
    return PostDetail.fromJson(_readMemberJson(response, token));
  }

  // POST /api/posts/{id}/delete (JM-135, 웹의 글 삭제와 같다). 글을 올릴 때 넣은 비밀번호를 보내 지운다
  // password가 null이면 로그인한 글쓴이로 지운다 (JM-136, 내 글. 본문은 빈 JSON)
  // 204가 아니면 ApiException을 던진다: 비밀번호가 틀리면 403 INVALID_PASSWORD(문구는 message, 웹과 같다),
  // 남의 회원 글이면 403 NOT_POST_OWNER, 없거나 이미 지운 글이면 404 POST_NOT_FOUND, 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<void> deletePost(int id, String? password) async {
    final token = password == null ? _memberToken() : null;
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/delete'),
          headers: _writeHeaders(token),
          body: jsonEncode({'password': ?password}),
        )
        .timeout(_timeout);
    if (response.statusCode != 204) {
      throw _memberError(response, token);
    }
  }

  // POST /api/posts/{id}/confirm (JM-135, 웹의 확정하기와 같은 규칙). 비밀번호와, 음식마다 고른 것, 양, 직접 적은 이름을 보낸다
  // 200이면 확정한 뒤의 글을 돌려준다 (REAL 줄이 생기고, 확정은 한 번뿐이라 확정 칸의 재료는 빈 목록이다)
  // 200이 아니면 ApiException을 던진다. 문구(message)는 웹이 확정 칸에 보여 주는 문구와 같다:
  // 비밀번호가 틀리면 403 INVALID_PASSWORD, 값이 맞지 않으면 400 INVALID_CONFIRMATION, 이미 확정했으면 409 ALREADY_CONFIRMED,
  // 직접 적기를 이미 썼으면 409 TYPED_ALREADY_USED, 직접 적은 것이 음식이 아니면 400 TYPED_NOT_FOOD,
  // AI가 계산하지 못했으면 502 TYPED_AI_FAILED나 503 TYPED_AI_UNAVAILABLE, 없거나 지운 글이면 404 POST_NOT_FOUND
  // password가 null이면 로그인한 글쓴이로 확정한다 (JM-136, 내 글). 남의 회원 글이면 403 NOT_POST_OWNER,
  // 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<PostDetail> confirmAnalysis(
    int id,
    String? password,
    List<ConfirmFood> foods,
  ) async {
    final token = password == null ? _memberToken() : null;
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$id/confirm'),
          headers: _writeHeaders(token),
          body: jsonEncode({
            'password': ?password,
            'foods': [for (final food in foods) food.toJson()],
          }),
        )
        .timeout(confirmTimeout);
    return PostDetail.fromJson(_readMemberJson(response, token));
  }

  // POST /api/posts/{id}/comments (JM-129). 웹 댓글 폼과 같은 세 칸을 보낸다
  // 201이 아니면 ApiException을 던진다: 칸 검사에 걸리면 400과 칸마다의 문구(fieldErrors, 웹 폼이 칸 아래에 보여 주는 문구),
  // 없는 글이나 지운 글이면 404 POST_NOT_FOUND
  // 서버는 201과 함께 단 댓글을 주지만 읽지 않는다. 글 상세가 목록을 다시 받아 보이므로, 읽다 틀려 남은 댓글을 실패로 알리는 일이 없게 한다
  // 회원으로 달면(JM-142) 내용만 보내고 로그인 값을 싣는다. 로그인이 끝났으면 401 LOGIN_EXPIRED (댓글은 남지 않는다)
  Future<void> writeComment(int postId, CommentInput input) async {
    await _postCreated(
      Uri.parse('$baseUrl/api/posts/$postId/comments'),
      input.toJson(),
      input.asMember ? _memberToken() : null,
    );
  }

  // POST /api/posts/{id}/comments/{commentId}/replies (JM-129). commentId: 답글이 달릴 댓글
  // 보내는 값, 오류, 응답을 읽지 않는 것, 회원으로 다는 것은 댓글 달기와 같고, 그 댓글이 지워졌으면 404 COMMENT_NOT_FOUND
  Future<void> writeReply(int postId, int commentId, CommentInput input) async {
    await _postCreated(
      Uri.parse('$baseUrl/api/posts/$postId/comments/$commentId/replies'),
      input.toJson(),
      input.asMember ? _memberToken() : null,
    );
  }

  // POST /api/posts/{id}/comments/{commentId}/delete (JM-129). 단 때의 비밀번호를 보내 댓글이나 답글을 지운다
  // 204가 아니면 ApiException을 던진다: 비밀번호가 틀리면 403 INVALID_PASSWORD(문구는 message, 웹과 같다),
  // 없거나 이미 지운 댓글이면 404 COMMENT_NOT_FOUND
  // password가 null이면 로그인한 회원 자신의 댓글을 지운다 (JM-142, 본문은 빈 JSON에 로그인 값을 싣는다. 글 삭제와 같다)
  // 남의 회원 댓글이면 403 NOT_COMMENT_OWNER, 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<void> deleteComment(
    int postId,
    int commentId,
    String? password,
  ) async {
    final token = password == null ? _memberToken() : null;
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/posts/$postId/comments/$commentId/delete'),
          headers: _writeHeaders(token),
          body: jsonEncode({'password': ?password}),
        )
        .timeout(_timeout);
    if (response.statusCode != 204) {
      throw _memberError(response, token);
    }
  }

  // GET /api/notices?page=N (JM-134). 웹 공지 목록과 같은 줄을 20줄씩, 새 공지부터 받는다
  Future<NoticePage> fetchNotices(int page) async {
    final uri = Uri.parse('$baseUrl/api/notices')
        .replace(queryParameters: {'page': '$page'});
    final json = await _getJson(uri);
    return NoticePage.fromJson(json);
  }

  // GET /api/notices/{id} (JM-134). 없는 공지나 지운 공지면 ApiException(404 NOTICE_NOT_FOUND)을 던진다
  // 앱이 열어도 웹의 조회수는 오르지 않는다 (기획서 19.3절). 앱에서 본 것은 sendNoticeAppView로 따로 센다
  Future<NoticeDetail> fetchNotice(int id) async {
    final json = await _getJson(Uri.parse('$baseUrl/api/notices/$id'));
    return NoticeDetail.fromJson(json);
  }

  // POST /api/notices/{id}/app-view (JM-134, 기획서 19.3절). 공지 상세를 처음 열 때 한 번 부른다 (글과 같다)
  Future<void> sendNoticeAppView(int id) {
    return _sendView(Uri.parse('$baseUrl/api/notices/$id/app-view'));
  }

  // GET /api/feedbacks?page=N (JM-134). 웹 피드백 목록과 같은 글을 20개씩, 새 글부터 받는다
  Future<FeedbackPage> fetchFeedbacks(int page) async {
    final uri = Uri.parse('$baseUrl/api/feedbacks')
        .replace(queryParameters: {'page': '$page'});
    final json = await _getJson(uri);
    return FeedbackPage.fromJson(json);
  }

  // GET /api/feedbacks/{id} (JM-134). 없는 피드백이나 지운 피드백이면 ApiException(404 FEEDBACK_NOT_FOUND)을 던진다
  // 로그인했으면 로그인 값을 싣는다 (JM-142): 서버가 내 피드백인지(mine) 알려 준다. 끝난 로그인 값은 로그인하지 않은 것으로 본다
  Future<FeedbackDetail> fetchFeedback(int id) async {
    final response = await _client
        .get(
          Uri.parse('$baseUrl/api/feedbacks/$id'),
          headers: _readHeaders(session.token),
        )
        .timeout(_timeout);
    return FeedbackDetail.fromJson(_readJson(response));
  }

  // POST /api/feedbacks (JM-134). 웹의 피드백 남기기 폼과 같은 네 칸을 보낸다. 201이면 남긴 피드백의 번호를 돌려준다
  // 201이 아니면 ApiException을 던진다: 칸 검사에 걸리면 400과 칸마다의 문구(fieldErrors, 웹 폼이 칸 아래에 보여 주는 문구)
  // 회원으로 남기면(JM-142) 제목과 내용만 보내고 로그인 값을 싣는다. 로그인이 끝났으면 401 LOGIN_EXPIRED (남지 않는다)
  Future<int> writeFeedback(FeedbackInput input) async {
    final token = input.asMember ? _memberToken() : null;
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/feedbacks'),
          headers: _writeHeaders(token),
          body: jsonEncode(input.toJson()),
        )
        .timeout(_timeout);
    if (response.statusCode != 201) {
      throw _memberError(response, token);
    }
    final json = jsonDecode(_text(response)) as Map<String, dynamic>;
    return (json['id'] as num).toInt();
  }

  // POST /api/feedbacks/{id}/delete (JM-134). 남길 때의 비밀번호를 보내 지운다
  // 204가 아니면 ApiException을 던진다: 비밀번호가 틀리면 403 INVALID_PASSWORD(문구는 message, 웹과 같다),
  // 없거나 이미 지운 피드백이면 404 FEEDBACK_NOT_FOUND
  // password가 null이면 로그인한 회원 자신의 피드백을 지운다 (JM-142, 댓글과 같다)
  // 남의 회원 피드백이면 403 NOT_FEEDBACK_OWNER, 로그인이 끝났으면 401 LOGIN_EXPIRED
  Future<void> deleteFeedback(int id, String? password) async {
    final token = password == null ? _memberToken() : null;
    final response = await _client
        .post(
          Uri.parse('$baseUrl/api/feedbacks/$id/delete'),
          headers: _writeHeaders(token),
          body: jsonEncode({'password': ?password}),
        )
        .timeout(_timeout);
    if (response.statusCode != 204) {
      throw _memberError(response, token);
    }
  }

  // 쓰기 요청의 머리글: JSON을 보내고 JSON으로 받는다
  static const Map<String, String> _jsonHeaders = {
    'Accept': 'application/json',
    'Content-Type': 'application/json',
  };

  // 로그인 값의 머리글 (JM-136): Authorization: Bearer 로그인 값 (서버의 AppLoginReader가 읽는다)
  static Map<String, String> _loginHeaders(String token) {
    return {'Authorization': 'Bearer $token'};
  }

  // 읽기 요청의 머리글. 로그인 값(token)이 있으면 함께 싣는다
  static Map<String, String> _readHeaders(String? token) {
    return {
      'Accept': 'application/json',
      if (token != null) ..._loginHeaders(token),
    };
  }

  // 쓰기 요청의 머리글. 로그인 값(token)이 있으면 함께 싣는다
  static Map<String, String> _writeHeaders(String? token) {
    return {..._jsonHeaders, if (token != null) ..._loginHeaders(token)};
  }

  // 회원으로 하는 쓰기에 실을 로그인 값 (JM-136)
  // 그사이 로그아웃했거나 로그인이 끝났으면 보내지 않고, 서버가 답하는 것과 같은 오류(401 LOGIN_EXPIRED)를 던진다
  String _memberToken() {
    final token = session.token;
    if (token == null) {
      throw ApiException(401, 'LOGIN_EXPIRED', message: loginEndedText);
    }
    return token;
  }

  // 회원으로 보낸 요청(token은 실어 보낸 로그인 값, 없으면 null)의 답을 JSON으로 읽는다
  // 200이 아니면 ApiException을 던진다 (_memberError)
  Map<String, dynamic> _readMemberJson(http.Response response, String? token) {
    if (response.statusCode != 200) {
      throw _memberError(response, token);
    }
    return jsonDecode(_text(response)) as Map<String, dynamic>;
  }

  // 회원으로 보낸 요청이 기다린 답이 아닐 때 던질 오류 (JM-136)
  // 실어 보낸 로그인 값이 끝났다는 답(401 LOGIN_EXPIRED)이면 휴대폰의 로그인을 지운다.
  // 웹에서 "다른 기기 모두 로그아웃"을 했거나, 비밀번호를 바꿨거나, 30일이 지났을 때다
  // 지우기(보관함에서 지우기)는 기다리지 않는다. 로그인 상태는 바로 바뀌어 화면들이 로그인하지 않은 모양으로 다시 그린다
  ApiException _memberError(http.Response response, String? token) {
    final error = _error(response);
    if (token != null &&
        error.statusCode == 401 &&
        error.code == 'LOGIN_EXPIRED') {
      unawaited(session.expire(token));
    }
    return error;
  }

  // GET으로 받아 JSON을 읽는다. 200이 아니면 ApiException을 던진다
  Future<Map<String, dynamic>> _getJson(Uri uri) async {
    final response = await _client
        .get(uri, headers: {'Accept': 'application/json'})
        .timeout(_timeout);
    return _readJson(response);
  }

  // JSON을 보내고 201(새로 만듦)인지만 본다. 201이 아니면 ApiException을 던진다
  // token: 회원으로 보낼 때 실을 로그인 값 (JM-142). 그 값이 끝났다는 답이면 휴대폰의 로그인도 지운다 (_memberError)
  Future<void> _postCreated(
    Uri uri,
    Map<String, String> body,
    String? token,
  ) async {
    final response = await _client
        .post(uri, headers: _writeHeaders(token), body: jsonEncode(body))
        .timeout(_timeout);
    if (response.statusCode != 201) {
      throw _memberError(response, token);
    }
  }

  // 서버의 답을 JSON으로 읽는다. 200이 아니면 ApiException을 던진다
  Map<String, dynamic> _readJson(http.Response response) {
    if (response.statusCode != 200) {
      throw _error(response);
    }
    return jsonDecode(_text(response)) as Map<String, dynamic>;
  }

  // 응답 바이트를 UTF-8로 읽는다 (기획서 19.2절)
  // 서버는 Content-Type에 charset을 붙이지 않는다. http 패키지(1.6)는 그런 application/json을 UTF-8로 읽지만,
  // Content-Type이 다르거나 없으면 latin1로 읽어 한글이 깨진다. 머리글에 기대지 않게 바이트를 직접 읽는다
  // allowMalformed: UTF-8이 아닌 바이트(예: 다른 서버의 오류 화면)가 와도 멈추지 않고 읽는다
  String _text(http.Response response) {
    return utf8.decode(response.bodyBytes, allowMalformed: true);
  }

  // 기다린 답이 아닐 때 던질 오류. 서버의 JSON 오류에서 이름(code), 문구(message), 칸마다의 문구(fieldErrors)를 꺼낸다
  // 서버의 오류 모양: {"code": "...", "message": "...", "traceId": "..."}
  // 칸 검사에 걸린 쓰기(JM-129)는 "fieldErrors": [{"field": "nickname", "message": "..."}]가 더 붙는다
  // JSON이 아니면(예: 옛 서버의 오류 화면) 상태만 담는다
  ApiException _error(http.Response response) {
    Object? json;
    try {
      json = jsonDecode(_text(response));
    } catch (error) {
      json = null;
    }
    if (json is! Map<String, dynamic>) {
      return ApiException(response.statusCode, null);
    }
    final code = json['code'];
    final message = json['message'];
    return ApiException(
      response.statusCode,
      code is String ? code : null,
      message: message is String ? message : null,
      fieldErrors: fieldErrorsOf(json['fieldErrors']),
      body: json,
    );
  }
}

// 서버가 기다린 답(200, 201, 204)이 아닌 답을 줬을 때 던진다
class ApiException implements Exception {
  ApiException(
    this.statusCode,
    this.code, {
    this.message,
    this.fieldErrors = const {},
    this.body,
  });

  // HTTP 상태 (예: 404)
  final int statusCode;
  // 서버의 오류 이름 (예: POST_NOT_FOUND). 오류 JSON이 없으면 null
  final String? code;
  // 서버의 오류 문구 (예: "비밀번호가 맞지 않습니다."). 웹이 보여 주는 문구와 같다. 오류 JSON이 없으면 null (JM-129)
  final String? message;
  // 칸 검사에 걸린 쓰기의 칸마다의 문구 ("nickname" → ["닉네임을 입력해 주세요."]). 없으면 빈 Map (JM-129)
  final Map<String, List<String>> fieldErrors;
  // 오류 JSON 전체. 앞의 셋 말고 더 붙은 값을 읽을 때 쓴다 (체성분 저장의 맞춰 본 결과 "check", JM-147). JSON이 아니면 null
  final Map<String, dynamic>? body;

  // 없거나 지운 것인지 (글 화면에서는 글, 댓글 쓰기에서는 글이나 댓글. 어느 것인지는 code가 가른다)
  bool get notFound => statusCode == 404;

  // 짧은 시간에 너무 많이 불렀는지 (좋아요가 한 글에 몰렸을 때 TOO_MANY_LIKES, JM-127)
  bool get tooMany => statusCode == 429;

  @override
  String toString() {
    return 'ApiException($statusCode, $code)';
  }
}

// 글 올리기의 답을 받지 못했을 때 던진다 (JM-130): 연결이 안 됨, 보내다 끊김, 2분 넘김
// sentAll: 본문(글자 칸과 사진)을 연결에 다 넘겼는지
// - false: 서버는 본문을 끝까지 받아야 글을 만든다 (서버 앞단 nginx가 본문을 다 받은 뒤에 넘기고, Tomcat도 다 읽은 뒤에 Controller를 부른다).
//   그래서 글은 올라가지 않았다. 인터넷이 꺼져 연결부터 안 된 경우도 여기다 (0바이트)
// - true: 서버가 다 받아 글을 만들었는데 답만 오지 않았을 수 있다. 운영체제가 아직 보내는 중이라 조금 뒤에 글이 생길 수도 있다
class UploadInterrupted implements Exception {
  UploadInterrupted({required this.sentAll, required this.cause});

  final bool sentAll;
  // 끊긴 이유 (연결 오류, 시간 넘김 등). 개발 로그에서 보려고 담아 둔다
  final Object cause;

  @override
  String toString() {
    return 'UploadInterrupted(sentAll: $sentAll, cause: $cause)';
  }
}

// 글 올리기 요청 (JM-130): 업로드 모양(multipart) 요청에 두 가지를 더한다
// 1. abortTrigger(http 패키지의 Abortable): 이 Future가 끝나면 연결이 보내던 것을 끊는다
// 2. sentBytes: 연결이 받아 간 본문의 바이트 수. 끊겼을 때 다 보냈는지(UploadInterrupted.sentAll) 가른다
//    연결은 운영체제가 보내려고 쌓아 두는 칸(버퍼)에 들어가는 만큼만 받아 간다 (사진을 다 넘기기 전에는 본문 끝의 경계 표시를 받아 가지 않는다).
//    그래서 다 받아 가지 않았으면 서버에도 본문 끝이 닿지 않았다. 그 칸이 크면 사진이 처음에 통째로 넘어간다 (에뮬레이터에서 1MB)
// with Abortable: 다른 클래스(MultipartRequest)를 이으면서 Abortable의 틀도 함께 갖춘다 (http 패키지의 AbortableMultipartRequest와 같은 모양)
class _UploadRequest extends http.MultipartRequest with http.Abortable {
  _UploadRequest(Uri url, {required this.abortTrigger}) : super('POST', url);

  @override
  final Future<void>? abortTrigger;

  int sentBytes = 0;

  // 본문을 다 넘겼는지. 본문 길이(contentLength)는 칸과 사진의 길이로 정해진다
  bool get sentAll => sentBytes >= contentLength;

  // 연결이 본문을 받아 갈 때마다 그 길이를 더한다
  // finalize: 보내기 직전에 http 패키지가 한 번 불러 본문(바이트의 흐름)을 받아 가는 메서드
  @override
  http.ByteStream finalize() {
    final body = super.finalize();
    return http.ByteStream(
      body.map((chunk) {
        sentBytes += chunk.length;
        return chunk;
      }),
    );
  }
}
