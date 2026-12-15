import 'package:material_ui/material_ui.dart';

// 웹(app.css)과 같은 색을 모아 둔다 (JM-90)
// 글자 크기도 웹의 휴대폰 화면과 같은 값을 쓴다. 웹의 1rem은 16px이고, 앱도 같은 단위(논리 픽셀)라 0.8rem은 12.8이 된다
class AppColors {
  // 찍먹의 초록 (웹의 링크와 단추 색)
  static const Color green = Color(0xFF2F7D32);
  // 본문 글자
  static const Color text = Color(0xFF222222);
  // 보조 글자 (시각, 조회수, 분석 중)
  static const Color gray = Color(0xFF666666);
  // 카드 아래 줄의 숫자와 날짜
  static const Color sub = Color(0xFF777777);
  // 안내 글 (AI의 설명, 확신 정도, 끝 표시)과 카드 아래 줄의 아이콘
  static const Color hint = Color(0xFF888888);
  // 흐리게 보이는 값 (확정한 글의 AI 줄, 바꾸거나 뺀 음식의 AI 줄)
  static const Color faded = Color(0xFF999999);
  // 줄 사이의 선
  static const Color line = Color(0xFFEEEEEE);
  // 카드 사진이 오기 전이나 가린 사진 자리의 바탕
  static const Color photoBack = Color(0xFFEEEEEE);
  // 카드 사진 위에 얹는 올린 때의 띠: 검정 60% (흰 사진 위에서도 흰 글자가 읽힌다, 대비 5.7:1)
  static const Color whenBack = Color(0x99000000);
  // 상세 사진 자리의 바탕
  static const Color detailPhotoBack = Color(0xFFF0F0F0);
  // 꼬리표 AI (회색)
  static const Color tagBack = Color(0xFFEEEEEE);
  static const Color tagText = Color(0xFF555555);
  // 꼬리표 REAL (초록)
  static const Color realBack = Color(0xFFE3F2E4);
  static const Color realText = Color(0xFF1F5F24);
  // 꼬리표 확정 전 (노랑)
  static const Color waitBack = Color(0xFFFFF4D6);
  static const Color waitText = Color(0xFF7A5200);
  // 좋아요 단추의 테두리와 글자 (웹의 .like-button. 빈 하트는 hint 색)
  static const Color likeBorder = Color(0xFFCCCCCC);
  static const Color likeText = Color(0xFF444444);
  // 누른 뒤의 테두리, 글자, 채운 하트 (웹의 .like-button.liked)
  static const Color liked = Color(0xFFD6455D);
  // 오류 문구와 지우기 단추 (웹의 .error, button.danger, JM-129)
  static const Color danger = Color(0xFFC62828);
  // 입력 칸의 테두리 (웹은 브라우저 기본 테두리라 크롬의 기본 색, JM-129)
  static const Color inputBorder = Color(0xFF767676);
  // 누를 수 없는 테두리 단추의 테두리 (보내는 동안의 사진 단추, JM-130)
  static const Color disabledLine = Color(0xFFDDDDDD);
  // 피드백 처리 상태 배지의 바탕과 글자 (웹의 .badge-received, .badge-in-progress, .badge-done, .badge-on-hold, JM-134)
  static const Color receivedBack = Color(0xFFEEEEEE);
  static const Color receivedText = Color(0xFF555555);
  static const Color inProgressBack = Color(0xFFE3F2FD);
  static const Color inProgressText = Color(0xFF1565C0);
  static const Color doneBack = Color(0xFFE8F5E9);
  static const Color doneText = Color(0xFF2E7D32);
  static const Color onHoldBack = Color(0xFFFFF3E0);
  static const Color onHoldText = Color(0xFFEF6C00);
  // 운영자 답변 상자의 바탕 (웹의 .admin-reply, JM-134)
  static const Color replyBack = Color(0xFFF7F7F7);
  // 공지 상세의 [목록으로] 테두리와 글자 (웹의 .notice-back, JM-134. 좋아요 단추와 같은 색)
  static const Color backBorder = Color(0xFFCCCCCC);
  static const Color backText = Color(0xFF444444);
  // 내 기록 (JM-140, 웹의 .day-total, .kcal-bar, .macro-band, .day-status.warn, .day-nav-end)
  // 하루 합계 상자의 바탕
  static const Color dayBox = Color(0xFFF6F8F6);
  // 칼로리 막대의 빈 자리와 체성분 기준 막대 (권장량 막대는 green)
  static const Color barBack = Color(0xFFE1E6E1);
  static const Color compBar = Color(0xFF8FBF91);
  // 탄단지 띠의 바탕과 권장 범위
  static const Color bandBack = Color(0xFFECEEEC);
  static const Color bandRange = Color(0xFFB8DCBC);
  // 한 마디 꼬리표 가운데 "알맞아요"가 아닌 것 (적어요, 많아요, 부족해요). "알맞아요"는 realBack과 realText
  static const Color warnBack = Color(0xFFFDECEA);
  static const Color warnText = Color(0xFFB3261E);
  // 오늘이라 갈 수 없는 "다음 날 →"
  static const Color navEnd = Color(0xFFCCCCCC);
  // 몸의 권장량 상자에서 칼로리 옆의 목표 알약 바탕 (웹의 .body-goal, JM-144. 글자는 realText)
  static const Color goalBack = Color(0xFFE3EFE4);
  // 체성분 (JM-147): 맞춰 보기에 걸린 칸의 테두리와 바탕, 어긋난 검사 상자의 왼쪽 띠 (웹의 .comp-field.comp-flag input, .comp-mismatch)
  static const Color flagLine = Color(0xFFD4A017);
  static const Color flagBack = Color(0xFFFFF8DB);
  // "확인" 꼬리표의 바탕과 글자 (웹의 .comp-flag-tag)
  static const Color flagTagBack = Color(0xFFFFF3C4);
  static const Color flagTagText = Color(0xFF7A5B00);
  // 체성분 목록 한 줄의 값 (웹의 .comp-row-values)
  static const Color compValues = Color(0xFF444444);
  // 결과지 확인 화면의 줄 사이 선 (JM-149, 웹의 .comp-row + .comp-row: #f0f0f0)
  static const Color rowLine = Color(0xFFF0F0F0);
}

// 숫자마다 폭이 같은 글꼴 모양 (웹의 font-variant-numeric: tabular-nums)
// 1과 8의 폭이 달라 위아래 줄의 숫자 자리가 어긋나는 일이 없다. 합계 줄과 음식 표의 숫자에 쓴다
const List<FontFeature> tabularFigures = [FontFeature.tabularFigures()];
