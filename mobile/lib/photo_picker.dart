import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:image_picker/image_picker.dart';
import 'package:image_picker_android/image_picker_android.dart';
import 'package:image_picker_platform_interface/image_picker_platform_interface.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'models.dart';

// 사진 찍기와 앨범에서 고르기 (JM-130)
// 사진 올리기 화면과 결과지 사진 화면(JM-149)은 이 틀만 안다. 앱은 휴대폰의 카메라와 사진 고르기 창(DevicePhotoPicker)을, 테스트는 가짜를 넣는다
abstract class PhotoPicker {
  const PhotoPicker();

  // 고른 사진 한 장. 고르지 않고 닫았으면 null (결과지 사진 화면이 쓴다)
  // 카메라를 쓰도록 허락하지 않았거나 사진을 읽지 못하면 PlatformException을 던진다 (code는 pickFailureText가 본다)
  // forSheet: 체성분 결과지 사진인지 (JM-149). 회원번호를 가리기 전의 사진이라, 고르는 동안 앱이 닫혔어도 되살리지 않는다 (recoverLost)
  Future<PickedPhoto?> pick(PhotoSource source, {bool forSheet = false});

  // 사진 올리기 화면의 사진 (JM-152): 앨범에서는 limit장까지 여러 장을 고른 차례대로, 카메라는 찍은 한 장
  // 고르지 않고 닫았으면 빈 목록. 실패는 pick과 같이 PlatformException
  // limit장보다 많이 왔으면 사진을 읽지 않고 TooManyPhotos를 던진다 (고르기 창이 장수를 막지 못하는 휴대폰, JM-152 검토)
  Future<List<PickedPhoto>> pickMany(PhotoSource source, {required int limit});

  // 앱이 닫혔다 다시 열리기 전에 찍거나 고른 사진들. 없으면 빈 목록 (JM-130 검토, 여러 장은 JM-152)
  // 안드로이드는 메모리가 모자라면 카메라나 고르기 창을 여는 동안 뒤에 있는 찍먹을 닫는다.
  // 그러면 pick의 답은 오지 않고, 다시 연 찍먹은 피드부터 보인다. 사진은 패키지가 남겨 두어 여기서 찾는다
  // 여러 장이면 고른 차례는 지키지 못한다 (패키지가 차례 없는 모음으로 남긴다, JM-152 검토). limit장보다 많으면 pickMany와 같이 TooManyPhotos
  Future<List<PickedPhoto>> recoverLost({required int limit}) async {
    return const [];
  }
}

// 고르기 창이 limit장보다 많이 돌려줬다 (JM-152 검토). 사진은 읽지 않았고, 패키지가 만든 파일은 지웠다
// 안드로이드의 옛 고르기 창(사진 선택 도구가 없는 휴대폰)은 여러 장 고르기의 장수를 막지 못한다
class TooManyPhotos implements Exception {
  const TooManyPhotos();
}

// 앱을 켤 때 한 번 부른다 (main): 안드로이드 15 이하에서도 사진 선택 도구(Photo Picker)로 고르게 한다 (JM-152 검토)
// 패키지는 이 값이 꺼져 있으면 안드로이드 16보다 낮은 휴대폰에서 옛 고르기 창(ACTION_GET_CONTENT)을 여는데, 그 창은 장수를 막지 못한다:
//   12장을 고르면 12장을 모두 복사하고 줄인 뒤에야 앱이 받지 않는다고 알린다. 사진 선택 도구는 4장까지만 고르게 하고, 권한을 묻지 않는다.
//   에뮬레이터(안드로이드 17)는 값과 상관없이 늘 사진 선택 도구라, 켜면 낮은 안드로이드도 확인한 것과 같은 길로 간다
// 사진 선택 도구도 없는 휴대폰(안드로이드 10 이하 등)에서는 androidx가 다시 옛 창(ACTION_OPEN_DOCUMENT)을 연다. 그때는 pickMany가 읽기 전에 막는다
// 아이폰은 고르기 창(PHPicker)이 늘 장수를 막아 할 것이 없다
void usePhotoPickerOnAndroid() {
  final platform = ImagePickerPlatform.instance;
  if (platform is ImagePickerAndroid) {
    platform.useAndroidPhotoPicker = true;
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
    await _markSheet(forSheet);
    final file = await _pickOne(
      source == PhotoSource.camera ? ImageSource.camera : ImageSource.gallery,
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

  // 앨범은 패키지의 여러 장 고르기(pickMultiImage)로 연다. limit: 고르기 창이 그 수보다 많이 고르지 못하게 막는다
  //   (아이폰 PHPicker의 selectionLimit, 안드로이드 사진 선택 도구의 최대 수. 사진 선택 도구는 usePhotoPickerOnAndroid로 켠다)
  //   줄이는 길이와 품질은 한 장일 때와 같다
  // 카메라는 한 번에 한 장만 찍는다 (웹의 사진 칸도 휴대폰 카메라로는 한 장이다)
  // 읽기 전에 둘을 본다 (_checkPicked, JM-152 검토): limit장보다 많은지, 두 장이 한 파일인지
  @override
  Future<List<PickedPhoto>> pickMany(
    PhotoSource source, {
    required int limit,
  }) async {
    await _markSheet(false);
    final List<XFile> files;
    if (source == PhotoSource.camera) {
      final file = await _pickOne(ImageSource.camera);
      files = file == null ? const [] : [file];
    } else {
      files = await ImagePicker().pickMultiImage(
        maxWidth: maxSide,
        maxHeight: maxSide,
        imageQuality: quality,
        limit: limit,
        requestFullMetadata: false,
      );
    }
    await _checkPicked(files, limit);
    final photos = <PickedPhoto>[];
    for (final file in files) {
      photos.add(PickedPhoto.of(await file.readAsBytes()));
    }
    return photos;
  }

  // 고르기 창이 준 파일들을 읽기 전에 본다 (JM-152 검토). 걸리면 파일을 지우고 던진다
  // 1. limit장보다 많으면 TooManyPhotos: 옛 고르기 창은 장수를 막지 못해, 모두 읽으면 메모리에 끝없이 올라갈 수 있다
  // 2. 두 장이 같은 파일이면 PlatformException(same_file_name): 안드로이드 패키지는 줄인 사진을 캐시의 "scaled_원래이름"에 써서,
  //    이름이 같은 두 사진(예: 내려받은 images.jpeg 둘)을 고르면 뒤의 것이 앞의 것을 덮고 두 장 모두 그 파일을 가리킨다.
  //    그대로 두면 한 사진이 두 번 올라가고 다른 한 장은 빠진다
  Future<void> _checkPicked(List<XFile> files, int limit) async {
    final paths = {for (final file in files) file.path};
    if (files.length > limit) {
      await _deleteAll(paths);
      throw const TooManyPhotos();
    }
    if (paths.length < files.length) {
      await _deleteAll(paths);
      throw PlatformException(code: 'same_file_name');
    }
  }

  // 카메라나 앨범에서 한 장 (pick과 pickMany의 카메라가 같이 쓴다)
  Future<XFile?> _pickOne(ImageSource source) {
    return ImagePicker().pickImage(
      source: source,
      maxWidth: maxSide,
      maxHeight: maxSide,
      imageQuality: quality,
      requestFullMetadata: false,
    );
  }

  // 안드로이드에서 고르기 창을 열기 전에 결과지 사진을 고르는지 남겨 둔다 (앱이 닫혔다 다시 열리면 recoverLost가 본다, JM-149)
  Future<void> _markSheet(bool forSheet) async {
    if (defaultTargetPlatform == TargetPlatform.android) {
      final store = await SharedPreferences.getInstance();
      await store.setBool(_sheetPickKey, forSheet);
    }
  }

  // 안드로이드만 찾는다 (아이폰은 고르는 동안 앱을 닫지 않고, 패키지도 이 기능이 없다)
  // 패키지는 남겨 둔 사진을 pick과 같은 길이와 품질로 줄여서 주고, 한 번 주면 지운다 (다음에 열 때는 없다)
  // 여러 장을 고르던 중이었으면 files에 모두 있다 (JM-152). 한 장이면 file 하나뿐이다
  //   차례는 고른 차례가 아니다: 패키지가 경로들을 차례 없는 모음(HashSet)으로 남긴다 (JM-152 검토). 같은 경로는 하나로 남는다
  // 결과지 사진을 고르던 중이었으면 받아서 버린다 (JM-149): 회원번호를 가리기 전의 결과지가 사진 올리기 화면에 들어가지 않게
  //   받은 사본 옆에 남은 원본도 지운다 (_originalOf, JM-152 PR 전 검토)
  // limit장보다 많으면 읽지 않고 TooManyPhotos (옛 고르기 창, JM-152 검토)
  @override
  Future<List<PickedPhoto>> recoverLost({required int limit}) async {
    if (defaultTargetPlatform != TargetPlatform.android) {
      return const [];
    }
    final lost = await ImagePicker().retrieveLostData();
    final one = lost.file;
    final files = lost.files ?? (one == null ? const <XFile>[] : [one]);
    // 사진을 가져오다 실패한 기록(lost.exception)만 남은 경우도 사진이 없으니 빈 목록
    if (lost.isEmpty || files.isEmpty) {
      return const [];
    }
    final store = await SharedPreferences.getInstance();
    if (store.getBool(_sheetPickKey) ?? false) {
      for (final file in files) {
        await _deleteQuietly(file.path);
        final original = File(_originalOf(file.path));
        if (await original.exists()) {
          await _deleteQuietly(original.path);
        }
      }
      return const [];
    }
    if (files.length > limit) {
      await _deleteAll({for (final file in files) file.path});
      throw const TooManyPhotos();
    }
    final photos = <PickedPhoto>[];
    for (final file in files) {
      photos.add(PickedPhoto.of(await file.readAsBytes()));
    }
    return photos;
  }
}

// 고르기 창이 남긴 사진 파일을 지운다 (결과지 사진은 JM-149 PR 전 검토, 받지 않는 사진은 JM-152 검토)
// 지우지 못해도 넘어간다 (앱 전용 캐시라 운영체제가 언젠가 치운다)
Future<void> _deleteQuietly(String path) async {
  try {
    await File(path).delete();
  } catch (error) {
    debugPrint('고른 사진 파일을 지우지 못했다: $error');
  }
}

// 패키지가 줄인 사본 "폴더/scaled_이름"의 원본 자리 "폴더/이름" (줄인 사본이 아니면 받은 자리 그대로)
// 앱이 닫혀 있는 사이 카메라로 찍으면 패키지는 찍은 원본을 줄이지 않고 그 자리만 남긴다. 다시 열린 앱이 찾을 때
// 원본 옆에 줄인 사본을 만들어 사본만 주고, 원본은 지우지 않는다 (평소의 카메라는 줄인 뒤 원본을 지운다, JM-152 PR 전 검토)
// 앨범에서 고른 사진의 원본 사본은 패키지가 만든 다른 폴더에 있어 여기서는 찾지 못한다 (JM-149 문서의 남긴 것 ⓑ)
String _originalOf(String path) {
  final slash = path.lastIndexOf('/');
  final name = path.substring(slash + 1);
  const scaled = 'scaled_';
  if (!name.startsWith(scaled)) {
    return path;
  }
  return path.substring(0, slash + 1) + name.substring(scaled.length);
}

Future<void> _deleteAll(Set<String> paths) async {
  for (final path in paths) {
    await _deleteQuietly(path);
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
  } else if (code == 'same_file_name') {
    // 이름이 같은 두 사진을 함께 골랐다 (안드로이드, DevicePhotoPicker._checkPicked)
    return '파일 이름이 같은 사진이 있어 가져오지 못했어요. 다른 사진을 골라 주세요.';
  } else {
    return '사진을 가져오지 못했어요. 다시 골라 주세요.';
  }
}
