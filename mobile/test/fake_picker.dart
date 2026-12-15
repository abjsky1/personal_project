import 'dart:async';

import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/photo_picker.dart';

// 휴대폰의 카메라와 사진 고르기 창 대신 정해 둔 사진을 돌려준다
class FakePicker extends PhotoPicker {
  // 다음에 돌려줄 사진 (null이면 고르지 않고 닫은 것)
  PickedPhoto? next;
  // 다음에 던질 오류 (한 번 던지면 지운다)
  Object? error;
  // 있으면 고르기 창을 열어 둔 채 이것이 끝날 때까지 답하지 않는다 (한 번 쓰면 지운다, JM-130 검토)
  Completer<PickedPhoto?>? hold;
  // 어디서 가져오라고 했는지 (부른 순서)
  final List<PhotoSource> asked = [];
  // 결과지 사진으로 고르라고 했는지 (부른 순서, JM-149)
  final List<bool> askedForSheet = [];
  // 앱이 닫히기 전에 고른 사진 (recoverLost가 한 번 돌려주고 지운다, JM-130 검토)
  PickedPhoto? lost;
  // recoverLost를 부른 횟수
  int recoverAsked = 0;

  @override
  Future<PickedPhoto?> pick(PhotoSource source, {bool forSheet = false}) async {
    asked.add(source);
    askedForSheet.add(forSheet);
    final failure = error;
    if (failure != null) {
      error = null;
      throw failure;
    }
    final waiting = hold;
    if (waiting != null) {
      hold = null;
      return waiting.future;
    }
    return next;
  }

  @override
  Future<PickedPhoto?> recoverLost() async {
    recoverAsked++;
    final photo = lost;
    lost = null;
    return photo;
  }
}
