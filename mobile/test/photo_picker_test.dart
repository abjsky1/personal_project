import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image/image.dart' as img;
import 'package:image_picker_platform_interface/image_picker_platform_interface.dart';
import 'package:jjikmuk/photo_picker.dart';
import 'package:shared_preferences/shared_preferences.dart';

// 휴대폰의 사진 고르기(DevicePhotoPicker)가 결과지 사진을 다루는 것 (JM-149 PR 전 검토)
// 화면 테스트는 가짜 고르기(FakePicker)를 넣어 이 클래스를 거치지 않는다. 여기서는 패키지의 휴대폰 쪽(ImagePickerPlatform)만 가짜로 바꾼다
// 고르기 창이 넘겨주는 파일은 테스트가 임시 폴더에 만든다. 안드로이드의 진짜 고르기 창과 앱이 닫히는 것은 JM-90 실기기 시험에서 본다
class _FakePlatform extends ImagePickerPlatform {
  // 고르기 창이 넘겨줄 파일과, 앱이 닫혔다 다시 열렸을 때 패키지가 남겨 둔 파일
  String? picked;
  String? lost;
  final List<String> calls = [];

  @override
  Future<XFile?> getImageFromSource({
    required ImageSource source,
    ImagePickerOptions options = const ImagePickerOptions(),
  }) async {
    calls.add('pick');
    final path = picked;
    return path == null ? null : XFile(path);
  }

  @override
  Future<LostDataResponse> getLostData() async {
    calls.add('lost');
    final path = lost;
    if (path == null) {
      return LostDataResponse.empty();
    }
    return LostDataResponse(file: XFile(path), type: RetrieveType.image);
  }
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late Directory folder;
  late _FakePlatform platform;
  final jpeg = Uint8List.fromList(
    img.encodeJpg(img.Image(width: 30, height: 20), quality: 90),
  );

  // 고르기 창이 앱 캐시에 남기는 것과 같은 파일
  String photoFile(String name) {
    final file = File('${folder.path}/$name');
    file.writeAsBytesSync(jpeg);
    return file.path;
  }

  setUp(() {
    folder = Directory.systemTemp.createTempSync('jm149_picker_');
    platform = _FakePlatform();
    ImagePickerPlatform.instance = platform;
    SharedPreferences.setMockInitialValues({});
    debugDefaultTargetPlatformOverride = TargetPlatform.android;
  });

  tearDown(() {
    debugDefaultTargetPlatformOverride = null;
    folder.deleteSync(recursive: true);
  });

  test(
    '결과지 사진을 고르면 사진을 읽은 뒤 고르기 창이 넘겨준 파일을 지운다. 음식 사진은 둔다 (PR 전 검토)',
    () async {
      platform.picked = photoFile('scaled_sheet.jpg');
      final sheet = await const DevicePhotoPicker().pick(
        PhotoSource.gallery,
        forSheet: true,
      );
      expect(sheet!.bytes, jpeg);
      expect(File(platform.picked!).existsSync(), isFalse);

      platform.picked = photoFile('scaled_food.jpg');
      final food = await const DevicePhotoPicker().pick(PhotoSource.camera);
      expect(food!.bytes, jpeg);
      expect(File(platform.picked!).existsSync(), isTrue);
    },
  );

  test(
    '결과지 사진을 고르는 동안 앱이 닫혔으면, 다시 열 때 그 사진을 되살리지 않고 파일도 지운다 (PR 전 검토)',
    () async {
      // 결과지 사진을 고르러 간다. 고르기 창을 연 사이 안드로이드가 앱을 닫아 답은 오지 않는다
      platform.picked = null;
      await const DevicePhotoPicker().pick(PhotoSource.gallery, forSheet: true);
      final store = await SharedPreferences.getInstance();
      expect(store.getBool('photo_pick_sheet'), isTrue);

      // 다시 연 앱이 남은 사진을 찾는다: 패키지가 남겨 둔 결과지는 버린다
      platform.lost = photoFile('scaled_lost_sheet.jpg');
      expect(await const DevicePhotoPicker().recoverLost(), isNull);
      expect(File(platform.lost!).existsSync(), isFalse);
      expect(platform.calls, ['pick', 'lost']);
    },
  );

  test(
    '음식 사진을 고르는 동안 앱이 닫혔으면 다시 열 때 그 사진을 되살린다 (결과지를 고른 적이 있어도 마지막 고르기를 본다)',
    () async {
      platform.picked = photoFile('scaled_sheet.jpg');
      await const DevicePhotoPicker().pick(PhotoSource.gallery, forSheet: true);
      platform.picked = null;
      await const DevicePhotoPicker().pick(PhotoSource.camera);
      final store = await SharedPreferences.getInstance();
      expect(store.getBool('photo_pick_sheet'), isFalse);

      platform.lost = photoFile('scaled_lost_food.jpg');
      final recovered = await const DevicePhotoPicker().recoverLost();
      expect(recovered!.bytes, jpeg);
      expect(recovered.fileName, 'photo.jpg');
      expect(File(platform.lost!).existsSync(), isTrue);
    },
  );

  test('아이폰은 남은 사진을 찾지 않고, 고를 때 표시도 남기지 않는다 (아이폰은 고르는 동안 앱을 닫지 않는다)', () async {
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    platform.picked = photoFile('image_picker_sheet.jpg');
    await const DevicePhotoPicker().pick(PhotoSource.gallery, forSheet: true);
    expect(File(platform.picked!).existsSync(), isFalse);
    final store = await SharedPreferences.getInstance();
    expect(store.getBool('photo_pick_sheet'), isNull);
    platform.lost = photoFile('lost.jpg');
    expect(await const DevicePhotoPicker().recoverLost(), isNull);
    expect(platform.calls, ['pick']);
  });
}
