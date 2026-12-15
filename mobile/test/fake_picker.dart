import 'dart:async';

import 'package:jjikmuk/models.dart';
import 'package:jjikmuk/photo_picker.dart';

// 휴대폰의 카메라와 사진 고르기 창 대신 정해 둔 사진을 돌려준다
class FakePicker extends PhotoPicker {
  // 다음에 돌려줄 사진 (null이면 고르지 않고 닫은 것)
  // 사진 올리기 화면의 여러 장 고르기(pickMany)도 nextMany가 없으면 이 한 장을 돌려준다
  PickedPhoto? next;
  // 여러 장 고르기(pickMany, JM-152)가 다음에 돌려줄 사진들 (null이면 위의 next 한 장)
  // limit장보다 많으면 휴대폰의 고르기처럼 TooManyPhotos를 던진다 (옛 고르기 창, JM-152 검토)
  List<PickedPhoto>? nextMany;
  // 다음에 던질 오류 (한 번 던지면 지운다)
  Object? error;
  // 있으면 고르기 창을 열어 둔 채 이것이 끝날 때까지 답하지 않는다 (한 번 쓰면 지운다, JM-130 검토)
  Completer<PickedPhoto?>? hold;
  // 어디서 가져오라고 했는지 (부른 순서)
  final List<PhotoSource> asked = [];
  // 결과지 사진으로 고르라고 했는지 (부른 순서, JM-149. 여러 장 고르기는 늘 false)
  final List<bool> askedForSheet = [];
  // 여러 장 고르기에서 몇 장까지 고르라고 했는지 (부른 순서, JM-152)
  final List<int> askedLimits = [];
  // 앱이 닫히기 전에 고른 사진들 (recoverLost가 한 번 돌려주고 지운다, JM-130 검토)
  // limit장보다 많으면 휴대폰의 되살리기처럼 TooManyPhotos를 던진다 (JM-152 검토)
  List<PickedPhoto> lost = const [];
  // recoverLost를 부른 횟수
  int recoverAsked = 0;

  @override
  Future<PickedPhoto?> pick(PhotoSource source, {bool forSheet = false}) async {
    asked.add(source);
    askedForSheet.add(forSheet);
    return _answer();
  }

  @override
  Future<List<PickedPhoto>> pickMany(
    PhotoSource source, {
    required int limit,
  }) async {
    asked.add(source);
    askedForSheet.add(false);
    askedLimits.add(limit);
    final many = nextMany;
    if (many != null) {
      final failure = error;
      if (failure != null) {
        error = null;
        throw failure;
      }
      if (many.length > limit) {
        throw const TooManyPhotos();
      }
      return many;
    }
    final photo = await _answer();
    return photo == null ? const [] : [photo];
  }

  // 오류를 던지거나, 붙잡아 두었다가 답하거나, next를 돌려준다
  Future<PickedPhoto?> _answer() async {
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
  Future<List<PickedPhoto>> recoverLost({required int limit}) async {
    recoverAsked++;
    final photos = lost;
    lost = const [];
    if (photos.length > limit) {
      throw const TooManyPhotos();
    }
    return photos;
  }
}
