import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'feed_page.dart';
import 'feedback_pages.dart';
import 'my_page.dart';
import 'notice_pages.dart';
import 'photo_picker.dart';
import 'styles.dart';

// 첫 화면: 아래 탭 막대로 피드, 공지, 피드백, 마이페이지를 오간다 (JM-134, 운영자가 고른 "아래 탭 막대". 마이페이지는 JM-136)
// 앞의 셋은 웹의 머리 아래 메뉴(피드, 공지, 개발자에게 피드백 보내기)와 같고, 마이페이지는 웹 머리의 "로그인" 또는 "마이페이지"다
// 위 막대는 탭마다 그 화면의 것이다
// 탭을 바꿔도 각 탭의 상태(받은 목록, 내린 자리, 검색 막대)는 그대로 남는다
// (IndexedStack: 네 화면을 겹쳐 두고 고른 하나만 보인다. 숨은 화면의 입력 칸은 자판을 받지 못한다)
// 공지, 피드백, 마이페이지는 처음 누를 때 화면을 만든다 (앱을 열자마자 세 목록을 다 받지 않게)
// 글 상세 같은 다음 화면은 탭 막대를 덮고 올라온다 (뒤로 가면 탭 막대가 다시 보인다)
class HomePage extends StatefulWidget {
  const HomePage({
    super.key,
    required this.api,
    this.picker = const DevicePhotoPicker(),
  });

  final ApiClient api;
  // 피드의 사진 올리기 화면이 쓰는 사진 찍기와 고르기 (테스트는 가짜를 넣는다)
  final PhotoPicker picker;

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  // 보이는 탭 (0 피드, 1 공지, 2 피드백, 3 마이페이지)
  int _tab = 0;
  // 한 번이라도 연 탭. 처음 열 때 그 화면을 만든다
  final Set<int> _opened = {0};
  // 다른 앱에 갔다가 이 앱으로 돌아올 때를 알려 준다 (JM-136)
  late final AppLifecycleListener _lifecycle;

  @override
  void initState() {
    super.initState();
    // 앱으로 돌아오면 로그인을 서버에 다시 묻는다 (로그인하지 않았으면 묻지 않는다)
    // 웹의 "다른 기기 모두 로그아웃"이나 비밀번호 바꾸기로 끝난 로그인을, 글을 올리거나 고치기 전에 알아챈다
    // 글 읽기는 끝난 로그인 값을 손님으로 읽어 주어서, 묻지 않으면 앱을 다시 켤 때까지 로그인한 모양으로 남는다
    _lifecycle = AppLifecycleListener(
      onResume: () => unawaited(widget.api.checkLogin()),
    );
  }

  @override
  void dispose() {
    _lifecycle.dispose();
    super.dispose();
  }

  // 탭을 고른다
  void _select(int tab) {
    setState(() {
      _tab = tab;
      _opened.add(tab);
    });
  }

  @override
  Widget build(BuildContext context) {
    // 피드가 아닌 탭에서 안드로이드의 뒤로 단추를 누르면 앱을 닫지 않고 피드 탭으로 간다
    // 피드 탭에서는 앱을 닫는다 (피드의 검색 막대가 열려 있으면 피드가 먼저 막고 검색을 닫는다)
    return PopScope(
      canPop: _tab == 0,
      onPopInvokedWithResult: (didPop, result) {
        if (!didPop && _tab != 0) {
          _select(0);
        }
      },
      child: Scaffold(
        body: IndexedStack(
          index: _tab,
          children: [
            FeedPage(api: widget.api, picker: widget.picker, active: _tab == 0),
            _opened.contains(1)
                ? NoticeListPage(api: widget.api)
                : const SizedBox.shrink(),
            _opened.contains(2)
                ? FeedbackListPage(api: widget.api)
                : const SizedBox.shrink(),
            _opened.contains(3)
                ? MyPage(api: widget.api, active: _tab == 3)
                : const SizedBox.shrink(),
          ],
        ),
        bottomNavigationBar: _tabBar(),
      ),
    );
  }

  // 아래 탭 막대: 웹처럼 흰 바탕에 초록. 고른 탭은 초록 아이콘과 글자에 옅은 초록 알약, 나머지는 회색
  // 위에 옅은 선 (위 막대 아래의 선과 같은 색). 휴대폰의 글자 크기를 아주 크게 해도 막대를 넘지 않게 글자는 1.3배까지만 커진다
  Widget _tabBar() {
    return MediaQuery.withClampedTextScaling(
      maxScaleFactor: 1.3,
      child: DecoratedBox(
        decoration: const BoxDecoration(
          border: Border(top: BorderSide(color: AppColors.line)),
        ),
        child: NavigationBarTheme(
          data: NavigationBarThemeData(
            backgroundColor: Colors.white,
            surfaceTintColor: Colors.transparent,
            elevation: 0,
            height: 64,
            indicatorColor: AppColors.realBack,
            labelTextStyle: WidgetStateProperty.resolveWith((states) {
              final selected = states.contains(WidgetState.selected);
              return TextStyle(
                fontSize: 12,
                fontWeight: selected ? FontWeight.w700 : FontWeight.w500,
                color: selected ? AppColors.green : AppColors.gray,
              );
            }),
            iconTheme: WidgetStateProperty.resolveWith((states) {
              final selected = states.contains(WidgetState.selected);
              return IconThemeData(
                size: 24,
                color: selected ? AppColors.green : AppColors.gray,
              );
            }),
          ),
          child: NavigationBar(
            selectedIndex: _tab,
            onDestinationSelected: _select,
            destinations: const [
              NavigationDestination(
                icon: Icon(Icons.grid_view_outlined),
                selectedIcon: Icon(Icons.grid_view),
                label: '피드',
              ),
              NavigationDestination(
                icon: Icon(Icons.campaign_outlined),
                selectedIcon: Icon(Icons.campaign),
                label: '공지',
              ),
              NavigationDestination(
                icon: Icon(Icons.forum_outlined),
                selectedIcon: Icon(Icons.forum),
                label: '피드백',
              ),
              NavigationDestination(
                icon: Icon(Icons.person_outline),
                selectedIcon: Icon(Icons.person),
                label: '마이페이지',
              ),
            ],
          ),
        ),
      ),
    );
  }
}
