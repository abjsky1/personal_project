import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:url_launcher/url_launcher.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'login_session.dart';
import 'my_body_tab.dart';
import 'my_days_tab.dart';
import 'my_posts_tab.dart';
import 'styles.dart';

// 마이페이지 탭 (JM-136). 로그인하지 않았으면 로그인 칸, 로그인했으면 탭 넷: 내 글 | 내 기록 | 몸 | 계정 (JM-140, 몸은 JM-144)
// 로그인 칸은 웹의 로그인 화면(member/login.jsp)과 같은 칸, 같은 문구, 같은 차례다.
// 앱의 로그인은 늘 30일 이어져서 웹의 "로그인 유지 (30일)" 칸 대신 안내 한 줄을 둔다
// 회원가입, 아이디 찾기, 비밀번호 찾기는 앱 안의 브라우저로 웹 화면을 연다 (앱 안의 가입과 찾기는 뒤의 조각)
// 로그인 상태(api.session)가 바뀌면 다시 그린다: 로그인, 로그아웃, 다른 화면에서 로그인이 끝난 것을 알았을 때
// (ListenableBuilder: listenable이 바뀌었다고 알릴 때마다 builder를 다시 부른다)
class MyPage extends StatelessWidget {
  const MyPage({super.key, required this.api, this.active = true});

  final ApiClient api;
  // 아래 탭 막대에서 마이페이지 탭이 보이는지 (JM-140). 다른 탭에 갔다가 돌아오면 보이는 탭(내 글이나 내 기록)을 조용히 다시 받는다
  final bool active;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: api.session,
      builder: (context, child) {
        final user = api.session.user;
        if (user == null) {
          return Scaffold(
            appBar: AppBar(title: const Text('마이페이지')),
            body: ListView(
              padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
              children: [
                // 웹의 회원 화면 폭(.narrow, 400)을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
                Center(
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 400),
                    child: LoginForm(api: api),
                  ),
                ),
              ],
            ),
          );
        }
        return _MemberTabs(api: api, user: user, active: active);
      },
    );
  }
}

// 로그인한 회원의 마이페이지 (JM-140): 위 막대 아래에 탭 넷. 웹 마이페이지의 탭(내 글 | 내 기록 | 몸 | 계정)과 같은 차례다
// 몸 탭은 JM-144에서 앱에 들어왔다 (전에는 내 기록의 몸 정보 링크가 앱 안의 브라우저로 웹의 몸 탭을 열었다). 탭은 눌러서도, 옆으로 밀어서도 바꾼다
// 고른 탭은 초록 굵은 글자에 초록 밑줄, 나머지는 회색 (웹의 .me-tabs). 위 막대 아래의 옅은 선은 탭 아래로 내려온다
// 마이페이지 위의 탭 막대: 글자는 휴대폰의 글자 크기를 따르되 1.3배까지만 커진다 (아래 탭 막대 HomePage._tabBar, BarButton과 같다)
// AppBar의 bottom은 높이를 아는 화면(PreferredSizeWidget)이라야 해서 TabBar의 높이를 그대로 알린다
class _MemberTabBar extends StatelessWidget implements PreferredSizeWidget {
  const _MemberTabBar(this.tabBar);

  final TabBar tabBar;

  @override
  Size get preferredSize => tabBar.preferredSize;

  @override
  Widget build(BuildContext context) {
    return MediaQuery.withClampedTextScaling(
      maxScaleFactor: 1.3,
      child: tabBar,
    );
  }
}

class _MemberTabs extends StatelessWidget {
  const _MemberTabs({
    required this.api,
    required this.user,
    required this.active,
  });

  final ApiClient api;
  final LoginUser user;
  final bool active;

  @override
  Widget build(BuildContext context) {
    // DefaultTabController: 아래의 탭 막대(TabBar)와 탭 화면(TabBarView)이 함께 쓰는 "지금 고른 탭"을 들고 있다
    return DefaultTabController(
      length: 4,
      child: Scaffold(
        appBar: AppBar(
          title: const Text('마이페이지'),
          bottom: const _MemberTabBar(
            TabBar(
              // 탭이 넷이라 탭마다의 폭이 좁다: 글자 양옆 여백을 기본 16에서 8로 줄이고, 글자는 1.3배까지만 커진다 (_MemberTabBar)
              // 360 폭 휴대폰에서 글자를 1.3배로 키워도 "내 기록"이 흐려지지 않는다 (JM-144 PR 전 검토)
              labelPadding: EdgeInsets.symmetric(horizontal: 8),
              labelColor: AppColors.green,
              unselectedLabelColor: AppColors.gray,
              indicatorColor: AppColors.green,
              indicatorWeight: 2,
              dividerColor: Colors.transparent,
              labelStyle: TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
              unselectedLabelStyle: TextStyle(fontSize: 16),
              tabs: [
                Tab(text: '내 글'),
                Tab(text: '내 기록'),
                Tab(text: '몸'),
                Tab(text: '계정'),
              ],
            ),
          ),
        ),
        // 탭마다 active는 "마이페이지 탭이 보이고 그 탭을 골랐는지"다 (JM-140 PR 전 검토)
        // 내 글과 내 기록은 다시 보일 때마다 조용히 다시 받는다: 한쪽에서 연 글을 지우거나 확정하면 다른 쪽에도 맞는다
        // Builder: DefaultTabController 아래의 context라야 DefaultTabController.of로 그 TabController를 찾는다
        body: Builder(
          builder: (context) {
            final tabs = DefaultTabController.of(context);
            // 탭마다 고른 탭이 바뀌는 것을 직접 듣고 다시 그린다 (탭 화면은 keep-alive라 받은 것을 잃지 않는다)
            // TabBarView 밖에서 다시 그리면 안 된다: TabBarView는 탭이 넘어가는 동안 안쪽 화면을 바꾸지 않아서,
            // 처음 여는 내 기록이 "안 보임"으로 만들어졌다가 넘어간 뒤에 "보임"을 받아 같은 날을 두 번 받았다
            return TabBarView(
              children: [
                ListenableBuilder(
                  listenable: tabs,
                  builder: (context, child) =>
                      MyPostsTab(api: api, active: active && tabs.index == 0),
                ),
                // 내 기록의 몸 정보 링크는 몸 탭으로 옮긴다 (JM-144)
                ListenableBuilder(
                  listenable: tabs,
                  builder: (context, child) => MyDaysTab(
                    api: api,
                    active: active && tabs.index == 1,
                    onOpenBody: () => tabs.animateTo(2),
                  ),
                ),
                ListenableBuilder(
                  listenable: tabs,
                  builder: (context, child) =>
                      MyBodyTab(api: api, active: active && tabs.index == 2),
                ),
                ListView(
                  padding: const EdgeInsets.fromLTRB(16, 16, 16, 32),
                  children: [
                    Center(
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 400),
                        child: _MemberView(api: api, user: user),
                      ),
                    ),
                  ],
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

// 로그인 칸: 아이디, 비밀번호, 안내, 문구, [로그인], 회원가입과 찾기 링크
class LoginForm extends StatefulWidget {
  const LoginForm({super.key, required this.api});

  final ApiClient api;

  @override
  State<LoginForm> createState() => _LoginFormState();
}

class _LoginFormState extends State<LoginForm> {
  final TextEditingController _loginId = TextEditingController();
  final TextEditingController _password = TextEditingController();
  // 로그인하지 못한 까닭 (서버의 문구, 웹의 로그인 화면과 같다). 없으면 null
  String? _error;
  // 보내고 답을 기다리는 중인지 (그동안 또 보내지 못하게 단추를 막는다)
  bool _sending = false;

  // 빈 칸으로 누른 때의 문구 (웹은 빈 칸도 보내 서버가 "아이디나 비밀번호가 맞지 않아요."로 답한다. 앱은 보내지 않는다)
  static const String _emptyText = '아이디와 비밀번호를 입력해 주세요.';

  @override
  void dispose() {
    _loginId.dispose();
    _password.dispose();
    super.dispose();
  }

  // [로그인]: 로그인하면 로그인 상태가 바뀌어 이 칸 대신 닉네임과 [로그아웃]이 보인다 (MyPage가 다시 그린다)
  // 로그인하지 못하면 서버의 문구를 단추 위에 보이고 비밀번호 칸을 비운다 (웹은 화면을 다시 열어 비밀번호 칸이 빈다)
  Future<void> _submit() async {
    if (_sending) {
      return;
    }
    FocusScope.of(context).unfocus();
    // 1. 빈 칸은 보내지 않는다 (아이디의 앞뒤 빈칸은 서버가 뗀다)
    if (_loginId.text.trim().isEmpty || _password.text.isEmpty) {
      setState(() {
        _error = _emptyText;
      });
      return;
    }
    // 2. 보낸다. 단추는 웹처럼 "확인하는 중…"이고 눌리지 않는다
    setState(() {
      _sending = true;
      _error = null;
    });
    try {
      await widget.api.login(_loginId.text, _password.text);
      // 3. 로그인했다: 휴대폰의 비밀번호 저장(자동 채우기)에 이 칸들을 저장할지 묻게 한다
      TextInput.finishAutofillContext();
    } catch (error) {
      if (!mounted) {
        return;
      }
      setState(() {
        _sending = false;
        _error = loginFailureText(error);
        _password.clear();
      });
    }
  }

  // 앱 안의 브라우저로 웹 화면을 연다 (회원가입, 아이디 찾기, 비밀번호 찾기)
  Future<void> _openWeb(String path) async {
    final opened = await openWebPage(widget.api.webPage(path));
    if (!opened && mounted) {
      ScaffoldMessenger.of(context)
          .showSnackBar(const SnackBar(content: Text('웹 화면을 열지 못했어요.')));
    }
  }

  @override
  Widget build(BuildContext context) {
    final notice = widget.api.session.notice;
    // AutofillGroup: 안의 아이디와 비밀번호 칸을 한 계정으로 묶어 휴대폰의 비밀번호 저장에 알린다
    return AutofillGroup(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // 0. 로그인이 끝나 기기의 로그인을 지웠으면 그 안내 (웹의 .notice: 초록 글자)
          if (notice != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Text(
                notice,
                style: const TextStyle(fontSize: 16, color: AppColors.green),
              ),
            ),
          // 1. 아이디 (웹과 같이 20자까지). 영문과 숫자만 쓰니 아이폰은 영문 자판으로 연다
          const FormLabel('아이디', first: true),
          CommentInputField(
            controller: _loginId,
            maxLength: 20,
            label: '아이디',
            autofill: const [AutofillHints.username],
            latinOnly: true,
          ),
          // 2. 비밀번호 (웹과 같이 64자까지). 자판의 완료를 누르면 [로그인]을 누른 것과 같다
          const FormLabel('비밀번호'),
          CommentInputField(
            controller: _password,
            maxLength: 64,
            label: '비밀번호',
            password: true,
            autofill: const [AutofillHints.password],
            onSubmitted: _submit,
          ),
          const Hint('앱에서 로그인하면 30일 동안 로그인이 이어져요.'),
          // 3. 로그인하지 못한 까닭
          FieldErrors(_error == null ? null : [_error!]),
          // 4. [로그인] (웹의 form button: 가득 채우고 위로 16)
          Padding(
            padding: const EdgeInsets.only(top: 16),
            child: GreenButton(
              text: _sending ? '확인하는 중…' : '로그인',
              onPressed: _sending ? null : _submit,
            ),
          ),
          // 5. 회원가입과 찾기 (웹의 .form-links: 가운데, 회색 글자에 초록 링크)
          Padding(
            padding: const EdgeInsets.only(top: 16),
            child: Wrap(
              alignment: WrapAlignment.center,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                const Text(
                  '처음이세요?',
                  style: TextStyle(fontSize: 16, color: AppColors.gray),
                ),
                _WebLink(text: '회원가입', onTap: () => _openWeb('/signup')),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.only(top: 4),
            child: Wrap(
              alignment: WrapAlignment.center,
              spacing: 12,
              children: [
                _WebLink(text: '아이디 찾기', onTap: () => _openWeb('/find/id')),
                _WebLink(
                  text: '비밀번호 찾기',
                  onTap: () => _openWeb('/find/password'),
                ),
              ],
            ),
          ),
          const Hint('회원가입과 아이디, 비밀번호 찾기는 웹 화면에서 해요. 마치고 이 앱으로 돌아와 로그인해 주세요.'),
        ],
      ),
    );
  }
}

// 계정 탭: "닉네임 님", 이 앱에서 할 수 있는 것의 안내, [로그아웃] (웹의 계정 화면의 이름 줄과 로그아웃 단추)
class _MemberView extends StatefulWidget {
  const _MemberView({required this.api, required this.user});

  final ApiClient api;
  final LoginUser user;

  @override
  State<_MemberView> createState() => _MemberViewState();
}

class _MemberViewState extends State<_MemberView> {
  // 로그아웃을 서버에 알리는 중인지 (그동안 단추를 막는다)
  bool _leaving = false;

  // [로그아웃]: 서버에 알리고 휴대폰의 로그인을 지운다. 로그인 상태가 바뀌어 로그인 칸이 보인다 (MyPage가 다시 그린다)
  Future<void> _logout() async {
    if (_leaving) {
      return;
    }
    setState(() {
      _leaving = true;
    });
    await widget.api.logout();
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        // 1. 닉네임 님 (웹의 .account-name: 1.1rem)
        Text.rich(
          TextSpan(
            children: [
              TextSpan(
                text: widget.user.nickname,
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              const TextSpan(text: ' 님'),
            ],
          ),
          style: const TextStyle(fontSize: 17.6, color: AppColors.text),
        ),
        // 2. 이 앱에서 회원으로 할 수 있는 것
        const Hint('이 앱에서는 닉네임과 비밀번호 없이 글을 올리고, 내 글은 비밀번호 없이 고치거나 지울 수 있어요.'),
        const Hint('계정 설정과 체성분의 결과지 사진으로 넣기는 아직 웹의 마이페이지에서 할 수 있어요.'),
        // 3. [로그아웃] (웹의 .plain-button: 흰 바탕, 옅은 테두리, 가득 채움)
        Padding(
          padding: const EdgeInsets.only(top: 24),
          child: OutlinedButton(
            onPressed: _leaving ? null : _logout,
            style: OutlinedButton.styleFrom(
              foregroundColor: AppColors.text,
              side: const BorderSide(color: AppColors.backBorder),
              padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 18),
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(8),
              ),
              textStyle: const TextStyle(fontSize: 16),
            ),
            child: Text(_leaving ? '로그아웃하는 중…' : '로그아웃'),
          ),
        ),
      ],
    );
  }
}

// 웹 화면을 여는 링크 글자 (웹의 링크: 초록 밑줄). 누르는 자리는 48 높이다
class _WebLink extends StatelessWidget {
  const _WebLink({required this.text, required this.onTap});

  final String text;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return TextButton(
      onPressed: onTap,
      style: TextButton.styleFrom(
        foregroundColor: AppColors.green,
        minimumSize: const Size(0, 48),
        padding: const EdgeInsets.symmetric(horizontal: 6),
        textStyle: const TextStyle(
          fontSize: 16,
          decoration: TextDecoration.underline,
        ),
      ),
      child: Text(text),
    );
  }
}

// 로그인하지 못했을 때 보일 문구
// 서버가 문구를 줬으면 그대로 (틀림, 막힘, 너무 자주: 웹의 로그인 화면과 같은 문구), 회원 기능이 없는 서버(404)면 안내,
// 답을 받지 못했으면 연결을 보라고 한다
String loginFailureText(Object error) {
  if (error is ApiException && error.notFound) {
    return '지금은 로그인할 수 없어요. 잠시 뒤에 다시 시도해 주세요.';
  } else if (error is ApiException && error.message != null) {
    return error.message!;
  } else if (error is ApiException) {
    return '로그인하지 못했어요. 잠시 뒤에 다시 시도해 주세요.';
  } else {
    return '로그인하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.';
  }
}

// 웹 화면을 앱 안의 브라우저로 연다 (아이폰은 사파리 보기, 안드로이드는 크롬 맞춤 탭). 열었으면 true
// 테스트는 openWebPage를 가짜로 바꿔 연 주소만 적는다
Future<bool> Function(Uri uri) openWebPage = (uri) async {
  try {
    return await launchUrl(uri, mode: LaunchMode.inAppBrowserView);
  } catch (error) {
    debugPrint('웹 화면을 열지 못했다: $error');
    return false;
  }
};
