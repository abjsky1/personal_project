import 'package:flutter/foundation.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:shared_preferences/shared_preferences.dart';

// 앱의 로그인 상태 (JM-136): 로그인한 회원의 로그인 값과 닉네임을 들고, 휴대폰의 안전한 보관함에 남긴다
// 로그인 값은 웹의 로그인 쿠키와 같은 값이다 (64글자. 서버는 해시로만 남기고, 30일 동안 쓴다)
// 앱은 이 값을 요청의 머리글(Authorization: Bearer 로그인 값)에 실어 보낸다 (ApiClient)
// 화면들은 로그인, 로그아웃, 로그인이 끝남에 따라 다시 그린다
// (ChangeNotifier: 값이 바뀌면 notifyListeners로 듣는 쪽을 부른다. 화면은 ListenableBuilder로 듣는다)

// 로그인한 회원: 로그인 값과 닉네임
class LoginUser {
  const LoginUser({required this.token, required this.nickname});

  final String token;
  final String nickname;

  // 개발 로그에 찍혀도 로그인 값이 보이지 않게 가린다 (서버의 AppLoggedIn과 같다)
  @override
  String toString() {
    return 'LoginUser(nickname: $nickname, token: (가림))';
  }
}

// 로그인을 남기는 곳 (앱은 SecureLoginStorage, 테스트는 MemoryLoginStorage)
abstract class LoginStorage {
  // 남긴 로그인. 없거나 읽지 못하면 null
  Future<LoginUser?> read();

  Future<void> write(LoginUser user);

  Future<void> clear();
}

// 휴대폰의 안전한 보관함 (flutter_secure_storage)
// - 아이폰: 키체인. 잠금을 푼 동안에만 읽고(unlocked), 이 기기에만 둔다(this_device: 백업으로 다른 기기에 옮겨지지 않는다)
// - 안드로이드: 키스토어의 열쇠로 암호화해 앱의 저장소에 둔다. 열쇠는 기기 밖으로 나가지 않아서,
//   백업으로 다른 기기에 옮겨진 값은 풀 수 없다. 풀지 못하면 보관함이 스스로 지운다 (resetOnError, 기본값)
// 로그인 값과 함께 그 값을 준 서버의 주소도 남긴다 (JM-136 검토). 다른 서버를 부르는 빌드를 같은 앱 위에 깔면
// (실제 서버에 로그인한 휴대폰에 맥북의 로컬 서버를 부르는 개발 빌드) 남긴 로그인을 읽지 않고 지운다:
// 실제 서버의 로그인 값을 다른 서버로(http로) 보내지 않게
class SecureLoginStorage implements LoginStorage {
  SecureLoginStorage({required this.server});

  // 이 앱이 부르는 서버의 주소 (ApiConfig.baseUrl)
  final String server;

  static const String _tokenKey = 'login_token';
  static const String _nicknameKey = 'login_nickname';
  static const String _serverKey = 'login_server';
  // 이 설치에서 보관함을 쓰기 시작했다는 표시 (shared_preferences에 둔다. 앱을 지우면 함께 지워진다)
  static const String _readyKey = 'login_storage_ready';

  final FlutterSecureStorage _storage = const FlutterSecureStorage(
    iOptions: IOSOptions(
      accessibility: KeychainAccessibility.unlocked_this_device,
    ),
  );

  @override
  Future<LoginUser?> read() async {
    try {
      await _startOnce();
      final token = await _storage.read(key: _tokenKey);
      final nickname = await _storage.read(key: _nicknameKey);
      final savedServer = await _storage.read(key: _serverKey);
      if (token == null || nickname == null) {
        return null;
      }
      // 다른 서버가 준 로그인이면 지운다 (위의 까닭). 서버 주소를 남기기 전에 멈춘 쓰기도 여기서 지워진다
      if (savedServer != server) {
        await clear();
        return null;
      }
      return LoginUser(token: token, nickname: nickname);
    } catch (error) {
      // 읽지 못하면(보관함이 망가짐 등) 로그인하지 않은 것으로 본다. 다음 로그인이 새로 쓴다
      debugPrint('남긴 로그인을 읽지 못했다: $error');
      return null;
    }
  }

  // 서버 주소를 맨 뒤에 쓴다: 쓰다가 멈춰도, 다른 서버의 주소가 남아 있으면 읽을 때 지워진다
  @override
  Future<void> write(LoginUser user) async {
    await _startOnce();
    await _storage.write(key: _tokenKey, value: user.token);
    await _storage.write(key: _nicknameKey, value: user.nickname);
    await _storage.write(key: _serverKey, value: server);
  }

  @override
  Future<void> clear() async {
    await _storage.delete(key: _tokenKey);
    await _storage.delete(key: _nicknameKey);
    await _storage.delete(key: _serverKey);
  }

  // 이 설치에서 처음 쓸 때 지난 설치가 남긴 로그인을 지운다
  // 아이폰의 키체인은 앱을 지워도 남는다. 앱을 지웠다가 다시 깔았는데 로그인이 이어지면 뜻밖이라 지운다
  Future<void> _startOnce() async {
    final prefs = await SharedPreferences.getInstance();
    if (prefs.getBool(_readyKey) == true) {
      return;
    }
    await clear();
    await prefs.setBool(_readyKey, true);
  }
}

// 휴대폰에 남기지 않고 앱이 켜져 있는 동안만 드는 곳 (테스트와, 보관함을 넣지 않은 ApiClient)
class MemoryLoginStorage implements LoginStorage {
  MemoryLoginStorage([this._user]);

  LoginUser? _user;

  @override
  Future<LoginUser?> read() async {
    return _user;
  }

  @override
  Future<void> write(LoginUser user) async {
    _user = user;
  }

  @override
  Future<void> clear() async {
    _user = null;
  }
}

// 앱의 로그인 상태. 로그인한 회원(user)이 있으면 로그인한 것이다
// 서버에 묻는 일(로그인, 로그아웃, 아직 쓸 수 있는지)은 ApiClient가 하고, 그 결과를 여기에 남긴다
class LoginSession extends ChangeNotifier {
  // storage를 넣지 않으면 휴대폰에 남기지 않는다 (테스트). user: 처음부터 로그인한 회원 (테스트)
  LoginSession({LoginStorage? storage, LoginUser? user})
    : _storage = storage ?? MemoryLoginStorage(user),
      _user = user;

  // 로그인이 끝났을 때 마이페이지의 로그인 칸 위에 보일 안내
  static const String endedText = '로그인이 끝났어요. 다시 로그인해 주세요.';

  final LoginStorage _storage;
  LoginUser? _user;
  // 로그인이 끝나 기기의 로그인을 지웠을 때의 안내 (마이페이지가 로그인 칸 위에 보인다). 다시 로그인하면 지운다
  String? _notice;
  // 로그인 상태를 바꾼 횟수. 휴대폰에 남긴 로그인을 읽는 사이에 로그인하거나 로그아웃했으면, 읽은 값으로 덮지 않는다
  int _changes = 0;

  LoginUser? get user => _user;

  String? get token => _user?.token;

  bool get loggedIn => _user != null;

  String? get notice => _notice;

  // 서버가 끝났다고 답해 지운 로그인 값 (expire). 다시 로그인하거나 로그아웃하면 잊는다 (JM-154 검토)
  // 비밀번호를 바꾸는 사이 옛 값으로 보낸 다른 요청의 401이 바꾸기의 답보다 먼저 와 로그인이 지워졌으면,
  // 바꾸기의 답으로 받은 새 값은 이 휴대폰의 것이라 다시 둔다 (ApiClient.changePassword)
  String? _endedToken;

  String? get endedToken => _endedToken;

  // 로그인한 채 다른 회원으로 바로 바꾼 횟수 (JM-155 리뷰). 마이페이지가 탭의 열쇠로 써서, 바뀌면 탭을 새로 만든다
  // (전에는 다른 회원이 되려면 늘 로그아웃을 거쳐 탭이 새로 만들어졌다. 계정 탭에서 다른 계정의 비밀번호를 찾아 정하면
  // 로그아웃 없이 바뀌어, 앞 회원의 계정 탭, 내 글, 몸 탭의 칸이 남았다)
  int _switches = 0;

  int get switches => _switches;

  // 앱을 켤 때 휴대폰에 남긴 로그인을 읽는다 (main이 부르고, 이어서 ApiClient.checkLogin이 서버에 묻는다)
  Future<void> restore() async {
    final changes = _changes;
    final saved = await _storage.read();
    if (changes != _changes || saved == null) {
      return;
    }
    _user = saved;
    notifyListeners();
  }

  // 로그인했다 (닉네임이 바뀐 것을 알았을 때도). 화면을 먼저 바꾸고 휴대폰에 남긴다
  // newMember: 가입이나 비밀번호 찾기로 새 로그인을 받았다. 그때 로그인해 있던 회원과 닉네임이 다르면 다른 회원이다
  // (닉네임은 겹치지 않는다. 같은 회원이면 탭을 그대로 둬 계정 탭에서 연 찾기를 마치고도 계정 탭에 남는다)
  Future<void> save(LoginUser user, {bool newMember = false}) async {
    if (newMember && _user != null && _user!.nickname != user.nickname) {
      _switches++;
    }
    _changes++;
    _user = user;
    _notice = null;
    _endedToken = null;
    notifyListeners();
    await _keep(() => _storage.write(user));
  }

  // 로그아웃했다. 로그인이 끝났다는 안내도 지운다 (스스로 로그아웃했는데 "로그인이 끝났어요"가 보이지 않게, JM-136 검토)
  Future<void> clear() async {
    _changes++;
    _user = null;
    _notice = null;
    _endedToken = null;
    notifyListeners();
    await _keep(_storage.clear);
  }

  // 서버가 이 로그인 값은 끝났다고 답했다 (401 LOGIN_EXPIRED). 기기의 로그인을 지우고 마이페이지에 안내를 남긴다
  // sentToken: 그 요청에 실어 보낸 값. 그사이 다시 로그인해 값이 바뀌었으면 새 로그인은 그대로 둔다
  Future<void> expire(String sentToken) async {
    if (_user?.token != sentToken) {
      return;
    }
    _changes++;
    _user = null;
    _notice = endedText;
    _endedToken = sentToken;
    notifyListeners();
    await _keep(_storage.clear);
  }

  // 로그인이 끝난 까닭을 더 알맞은 말로 바꾼다 (JM-154): 비밀번호를 바꾸는 답을 받지 못했는데 로그인이 끝났으면, 비밀번호가 바뀌었을 수 있다
  // null이면 안내를 지운다 (답을 받지 못한 탈퇴가 로그인이 끝난 것으로 마쳐졌을 때. 탈퇴의 204가 clear로 지우는 것과 같다)
  // 로그인한 동안에는 아무것도 하지 않는다 (마이페이지의 로그인 칸 위에만 보이는 안내다)
  void explainEnded(String? text) {
    if (_user != null) {
      return;
    }
    _notice = text;
    notifyListeners();
  }

  // 보관함에 쓰거나 지운다. 실패해도(보관함이 망가짐 등) 앱이 켜져 있는 동안의 로그인 상태는 그대로 쓴다
  // (남기지 못한 로그인은 앱을 다시 켜면 없고, 지우지 못한 로그인은 다음에 켤 때 서버가 끝났다고 답한다)
  Future<void> _keep(Future<void> Function() work) async {
    try {
      await work();
    } catch (error) {
      debugPrint('로그인을 휴대폰의 보관함에 남기거나 지우지 못했다: $error');
    }
  }
}
