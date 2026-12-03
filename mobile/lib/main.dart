import 'dart:io';

import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'api_config.dart';
import 'app_agent.dart';
import 'feed_page.dart';
import 'styles.dart';

//  [앱 시작] 서버 주소를 고르고, 앱 이름표를 모든 연결에 붙인 뒤 피드 화면을 띄운다 (JM-90, 기획서 19절)
//  [새 문법] Future<void> : 나중에 끝나는 일을 나타내는 값. main도 async로 쓰면 플러그인의 답을 await로 기다릴 수 있다
Future<void> main() async {
  //  1. 플러그인(앱 버전, 기기 정보)을 쓰기 전에 플러터 엔진과 연결한다
  //  [새 문법] WidgetsFlutterBinding.ensureInitialized() : runApp 전에 플러그인을 부르려면 먼저 부른다
  WidgetsFlutterBinding.ensureInitialized();
  //  2. 서버 주소를 고른다 (출시 빌드는 https 주소만)
  final baseUrl = ApiConfig.baseUrl();
  //  3. 앱 이름표를 만들어, 앱이 만드는 모든 HTTP 연결(API 호출과 사진 받기)에 붙인다 (기획서 19.3절)
  final userAgent = await AppAgent.load();
  HttpOverrides.global = AppHttpOverrides(userAgent);
  //  4. 화면을 띄운다
  runApp(JjikmukApp(api: ApiClient(baseUrl: baseUrl)));
}

//  [앱] 앱 전체의 색과 첫 화면(피드)을 정한다
//  [새 문법] StatelessWidget : 스스로 바뀌는 값이 없는 화면 조각(위젯). build가 그릴 것을 돌려준다
class JjikmukApp extends StatelessWidget {
  //  [새 문법] const 생성자 : 값이 바뀌지 않는 위젯이라, 같은 값이면 한 번 만든 것을 다시 쓸 수 있다
  //  [새 문법] super.key : 받은 key를 부모 클래스(StatelessWidget)의 생성자로 넘긴다. 플러터가 위젯을 구별할 때 쓴다
  //  [새 문법] {required this.api} : 이름을 붙여 넘기는 매개변수. required는 꼭 넘겨야 하고, this.api는 받은 값을 같은 이름의 칸에 바로 넣는다
  const JjikmukApp({super.key, required this.api});

  final ApiClient api;

  //  [새 문법] @override : 부모 클래스의 메서드를 다시 쓴다는 표시 (자바의 @Override와 같다)
  //  [새 문법] BuildContext : 위젯 트리(위젯이 서로를 품는 나무 모양 구조)에서 이 위젯의 자리. 위쪽에 있는 테마나 화면 크기를 찾을 때 쓴다
  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: '찍먹',
      //  웹처럼 흰 바탕에 초록을 쓴다. 위 막대도 흰색, 아래에 옅은 선 (웹의 머리 아래 선)
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(
          seedColor: AppColors.green,
          primary: AppColors.green,
          surface: Colors.white,
        ),
        scaffoldBackgroundColor: Colors.white,
        appBarTheme: const AppBarTheme(
          backgroundColor: Colors.white,
          foregroundColor: AppColors.text,
          surfaceTintColor: Colors.transparent,
          scrolledUnderElevation: 0,
          centerTitle: false,
          shape: Border(bottom: BorderSide(color: AppColors.line)),
          titleTextStyle: TextStyle(
            fontSize: 19.2,
            fontWeight: FontWeight.w700,
            color: AppColors.text,
          ),
        ),
      ),
      home: FeedPage(api: api),
    );
  }
}
