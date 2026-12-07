import 'package:flutter_test/flutter_test.dart';
import 'package:jjikmuk/post_detail_page.dart';
import 'package:material_ui/material_ui.dart';

import 'fake_server.dart';

// 글 상세의 좋아요 단추를 찾고, 보낸 좋아요를 센다 (JM-127). 상세 테스트와 피드 테스트가 함께 쓴다

// 좋아요 단추에서 보이는 단추 (InkWell). 단추는 글자만큼의 폭이라 LikeButton 전체(줄 폭)의 가운데를 누르면 단추 밖이다
Finder likeTap() {
  return find.descendant(
    of: find.byType(LikeButton),
    matching: find.byType(InkWell),
  );
}

// 좋아요 단추의 하트 (빈 하트면 아직 누르지 않음, 채운 하트면 누름)
Finder heart(IconData icon) {
  return find.descendant(
    of: find.byType(LikeButton),
    matching: find.byIcon(icon),
  );
}

// 받은 요청 가운데 글 203에 좋아요를 보낸 수
int likesSent(FakeServer server) {
  return server.received
      .where((key) => key == 'POST /api/posts/203/like')
      .length;
}
