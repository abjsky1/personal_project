import 'dart:io';

import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'api_config.dart';
import 'app_agent.dart';
import 'home_page.dart';
import 'styles.dart';

// 서버 주소를 고르고, 앱 이름표를 모든 연결에 붙인 뒤 첫 화면(아래 탭 막대와 피드)을 띄운다 (JM-90, JM-134, 기획서 19절)
Future<void> main() async {
  // 1. 플러그인(앱 버전, 기기 정보)을 쓰기 전에 플러터 엔진과 연결한다
  WidgetsFlutterBinding.ensureInitialized();
  // 2. 서버 주소를 고른다 (출시 빌드는 https 주소만)
  final baseUrl = ApiConfig.baseUrl();
  // 3. 앱 이름표를 만들어, 앱이 만드는 모든 HTTP 연결(API 호출과 사진 받기)에 붙인다 (기획서 19.3절)
  final userAgent = await AppAgent.load();
  HttpOverrides.global = AppHttpOverrides(userAgent);
  // 4. 화면을 띄운다
  runApp(JjikmukApp(api: ApiClient(baseUrl: baseUrl)));
}

// 앱 전체의 색과 첫 화면(아래 탭 막대로 피드, 공지, 피드백을 오가는 화면, JM-134)을 정한다
class JjikmukApp extends StatelessWidget {
  const JjikmukApp({super.key, required this.api});

  final ApiClient api;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: '찍먹',
      // 웹처럼 흰 바탕에 초록을 쓴다. 위 막대도 흰색, 아래에 옅은 선 (웹의 머리 아래 선)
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
      home: HomePage(api: api),
    );
  }
}
