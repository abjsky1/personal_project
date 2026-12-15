import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'models.dart';

// 사진 찍기와 앨범에서 고르기 (JM-130)
// 사진 올리기 화면과 결과지 사진 화면(JM-149)은 이 틀만 안다. 앱은 휴대폰의 카메라와 사진 고르기 창(DevicePhotoPicker)을, 테스트는 가짜를 넣는다
abstract class PhotoPicker {
  const PhotoPicker();

  // 고른 사진. 고르지 않고 닫았으면 null
  // 카메라를 쓰도록 허락하지 않았거나 사진을 읽지 못하면 PlatformException을 던진다 (code는 pickFailureText가 본다)
  // forSheet: 체성분 결과지 사진인지 (JM-149). 회원번호를 가리기 전의 사진이라, 고르는 동안 앱이 닫혔어도 되살리지 않는다 (recoverLost)
  Future<PickedPhoto?> pick(PhotoSource source, {bool forSheet = false});

  // 앱이 닫혔다 다시 열리기 전에 찍거나 고른 사진. 없으면 null (JM-130 검토)
  // 안드로이드는 메모리가 모자라면 카메라나 고르기 창을 여는 동안 뒤에 있는 찍먹을 닫는다.
  // 그러면 pick의 답은 오지 않고, 다시 연 찍먹은 피드부터 보인다. 사진은 패키지가 남겨 두어 여기서 찾는다
  Future<PickedPhoto?> recoverLost() async {
    return null;
  }
}

// 사진을 어디서 가져오는지: 카메라로 찍기, 앨범에서 고르기
enum PhotoSource { camera, gallery }

// 휴대폰의 카메라와 사진 고르기 창 (image_picker 패키지)
// - 긴 변을 2560으로 줄이고 JPEG 품질 90으로 다시 저장한다. 서버는 긴 변 1280으로 저장하므로 넉넉하고,
//   원본(아이폰 사진은 3~5MB)보다 적게 보낸다. 서버의 사진 한도(10MB)에 걸리는 일도 거의 없다
// - 다시 저장해도 위치(GPS), 찍은 시각, 회전 정보는 옮겨 담는다 (서버가 동의했을 때만 쓰고, 저장하는 사진에서는 지운다)
//   다만 휴대폰이 넘겨주는 사진에 위치가 없으면 옮길 것도 없다 (JM-130에서 찾음):
//   안드로이드의 사진 고르기 창(Photo Picker)은 위치를 지운 사진을 준다. 찍은 시각은 남는다
//   아이폰 카메라로 찍은 사진에도 위치가 없는 것으로 보인다 (패키지 코드로 본 것. 실기기에서 확인한다, JM-90)
// - 아이폰의 HEIC 사진은 JPEG로 바꿔 준다 (서버는 JPEG와 PNG만 받는다). PNG는 PNG로 둔다
// - requestFullMetadata: false. 지금 패키지(image_picker_ios 0.8.13)는 이 값을 거의 보지 않는다.
//   앨범 고르기 창(PHPicker)은 값과 상관없이 사진 보관함 권한 없이 열리고, 사진에 든 정보를 옮겨 담는다.
//   카메라는 true면 사진 보관함에서 원본을 찾지만, 방금 찍은 사진은 원본이 없어 달라지는 것이 없다.
//   사진 보관함 권한을 물을 일이 없게 false로 둔다
// - 결과지 사진(forSheet)은 읽자마자 고르기 창이 넘겨준 파일을 지운다 (JM-149 PR 전 검토. 회원번호를 가리기 전의 사진이다)
//   카메라로 찍은 결과지는 그 파일 하나뿐이라 휴대폰에 남지 않는다 (안드로이드 패키지는 줄인 뒤 찍은 원본을 지우고, 아이폰은 줄인 파일 하나만 만든다)
//   안드로이드에서 앨범에서 고르면 패키지가 원본을 앱 전용 캐시에 복사해 두고 지우지 않는다. 그 사진은 이미 앨범에 있는 것이고, 캐시는 운영체제가 치운다
class DevicePhotoPicker extends PhotoPicker {
  const DevicePhotoPicker();

  // 줄일 긴 변의 길이와 JPEG 품질 (서버가 사진을 읽을 때 줄이는 길이와 같다, ImageProcessor의 READ_MAX_SIZE)
  static const double maxSide = 2560;
  static const int quality = 90;
  // 안드로이드에서 고르기 창을 열 때 결과지 사진을 고르는지 남겨 두는 이름 (앱이 닫혔다 다시 열리면 recoverLost가 본다, JM-149)
  static const String _sheetPickKey = 'photo_pick_sheet';

  @override
  Future<PickedPhoto?> pick(PhotoSource source, {bool forSheet = false}) async {
    if (defaultTargetPlatform == TargetPlatform.android) {
      final store = await SharedPreferences.getInstance();
      await store.setBool(_sheetPickKey, forSheet);
    }
    final file = await ImagePicker().pickImage(
      source: source == PhotoSource.camera
          ? ImageSource.camera
          : ImageSource.gallery,
      maxWidth: maxSide,
      maxHeight: maxSide,
      imageQuality: quality,
      requestFullMetadata: false,
    );
    if (file == null) {
      return null;
    }
    final bytes = await file.readAsBytes();
    if (forSheet) {
      await _deleteQuietly(file.path);
    }
    return PickedPhoto.of(bytes);
  }

  // 안드로이드만 찾는다 (아이폰은 고르는 동안 앱을 닫지 않고, 패키지도 이 기능이 없다)
  // 패키지는 남겨 둔 사진을 pick과 같은 길이와 품질로 줄여서 주고, 한 번 주면 지운다 (다음에 열 때는 없다)
  // 결과지 사진을 고르던 중이었으면 받아서 버린다 (JM-149): 회원번호를 가리기 전의 결과지가 사진 올리기 화면에 들어가지 않게
  @override
  Future<PickedPhoto?> recoverLost() async {
    if (defaultTargetPlatform != TargetPlatform.android) {
      return null;
    }
    final lost = await ImagePicker().retrieveLostData();
    final file = lost.file;
    // 사진을 가져오다 실패한 기록(lost.exception)만 남은 경우도 사진이 없으니 null
    if (lost.isEmpty || file == null) {
      return null;
    }
    final store = await SharedPreferences.getInstance();
    if (store.getBool(_sheetPickKey) ?? false) {
      await _deleteQuietly(file.path);
      return null;
    }
    return PickedPhoto.of(await file.readAsBytes());
  }
}

// 고르기 창이 남긴 결과지 사진 파일을 지운다 (JM-149 PR 전 검토). 지우지 못해도 넘어간다 (앱 전용 캐시라 운영체제가 언젠가 치운다)
Future<void> _deleteQuietly(String path) async {
  try {
    await File(path).delete();
  } catch (error) {
    debugPrint('고른 결과지 사진 파일을 지우지 못했다: $error');
  }
}

// 사진을 가져오지 못했을 때 사진 칸 아래에 보일 문구
// 카메라나 사진을 쓰도록 허락하지 않은 경우는 어디서 켜는지 알린다 (휴대폰의 설정 앱)
// 사진 권한(photo_access_*)은 지금 설정에서는 묻지 않아 오지 않는다. 패키지가 정해 둔 코드라 설정이 바뀔 때를 위해 둔다
String pickFailureText(Object error) {
  final code = error is PlatformException ? error.code : null;
  if (code == 'camera_access_denied' || code == 'camera_access_restricted') {
    return '카메라를 쓸 수 없어요. 휴대폰 설정에서 찍먹의 카메라 권한을 켜 주세요.';
  } else if (code == 'photo_access_denied' ||
      code == 'photo_access_restricted') {
    return '사진을 볼 수 없어요. 휴대폰 설정에서 찍먹의 사진 권한을 켜 주세요.';
  } else if (code == 'no_available_camera') {
    return '이 휴대폰에서는 카메라를 쓸 수 없어요. 앨범에서 골라 주세요.';
  } else {
    return '사진을 가져오지 못했어요. 다시 골라 주세요.';
  }
}
