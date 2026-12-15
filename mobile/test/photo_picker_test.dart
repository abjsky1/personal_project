import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:flutter/services.dart';
import 'package:image/image.dart' as img;
import 'package:image_picker_android/image_picker_android.dart';
import 'package:image_picker_platform_interface/image_picker_platform_interface.dart';
import 'package:jjikmuk/photo_picker.dart';
import 'package:shared_preferences/shared_preferences.dart';

// 휴대폰의 사진 고르기(DevicePhotoPicker)가 결과지 사진을 다루는 것 (JM-149 PR 전 검토)와 사진 여러 장 (JM-152)
// 화면 테스트는 가짜 고르기(FakePicker)를 넣어 이 클래스를 거치지 않는다. 여기서는 패키지의 휴대폰 쪽(ImagePickerPlatform)만 가짜로 바꾼다
// 고르기 창이 넘겨주는 파일은 테스트가 임시 폴더에 만든다. 안드로이드의 진짜 고르기 창과 앱이 닫히는 것은 JM-90 실기기 시험에서 본다
class _FakePlatform extends ImagePickerPlatform {
  // 고르기 창이 넘겨줄 파일과, 앱이 닫혔다 다시 열렸을 때 패키지가 남겨 둔 파일
  String? picked;
  String? lost;
  // 여러 장 고르기 창이 넘겨줄 파일들과, 그 창을 연 사이 앱이 닫혔을 때 남겨 둔 파일들 (JM-152)
  List<String> pickedMany = const [];
  List<String>? lostMany;
  // 여러 장 고르기를 열 때 받은 값 (몇 장까지, 줄일 길이와 품질)
  MultiImagePickerOptions? manyOptions;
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
  Future<List<XFile>> getMultiImageWithOptions({
    MultiImagePickerOptions options = const MultiImagePickerOptions(),
  }) async {
    calls.add('pickMany');
    manyOptions = options;
    return [for (final path in pickedMany) XFile(path)];
  }

  // 여러 장을 남겼으면 패키지처럼 files에 모두, file에는 마지막 장을 담는다
  @override
  Future<LostDataResponse> getLostData() async {
    calls.add('lost');
    final many = lostMany;
    if (many != null) {
      return LostDataResponse(
        file: XFile(many.last),
        files: [for (final path in many) XFile(path)],
        type: RetrieveType.image,
      );
    }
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

  // 장마다 다른 사진 (폭이 다르다): 차례를 볼 때 쓴다
  Uint8List jpegOfWidth(int width) {
    return Uint8List.fromList(
      img.encodeJpg(img.Image(width: width, height: 20), quality: 90),
    );
  }

  String photoFileOf(String name, Uint8List bytes) {
    final file = File('${folder.path}/$name');
    file.writeAsBytesSync(bytes);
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
      // 카메라로 찍던 중이었으면 패키지는 줄이기 전의 원본을 남기고 그 옆에 줄인 사본(scaled_)을 만들어 사본만 준다.
      // 원본(찍은 그대로의 결과지)도 지운다 (JM-152 PR 전 검토)
      final original = photoFile('lost_sheet.jpg');
      platform.lost = photoFile('scaled_lost_sheet.jpg');
      expect(await const DevicePhotoPicker().recoverLost(limit: 4), isEmpty);
      expect(File(platform.lost!).existsSync(), isFalse);
      expect(File(original).existsSync(), isFalse);
      expect(platform.calls, ['pick', 'lost']);
    },
  );

  test(
    '음식 사진을 고르는 동안 앱이 닫혔으면 다시 열 때 그 사진을 되살린다 (결과지를 고른 적이 있어도 마지막 고르기를 본다)',
    () async {
      platform.picked = photoFile('scaled_sheet.jpg');
      await const DevicePhotoPicker().pick(PhotoSource.gallery, forSheet: true);
      // 음식 사진은 올리기 화면이 여러 장 고르기로 찍는다 (카메라는 한 장, JM-152)
      platform.picked = null;
      await const DevicePhotoPicker().pickMany(PhotoSource.camera, limit: 4);
      final store = await SharedPreferences.getInstance();
      expect(store.getBool('photo_pick_sheet'), isFalse);

      final original = photoFile('lost_food.jpg');
      platform.lost = photoFile('scaled_lost_food.jpg');
      final recovered = await const DevicePhotoPicker().recoverLost(limit: 4);
      expect(recovered, hasLength(1));
      expect(recovered.single.bytes, jpeg);
      expect(recovered.single.fileName, 'photo.jpg');
      // 음식 사진은 사본도 원본도 그대로 둔다 (평소에 고른 음식 사진과 같다)
      expect(File(platform.lost!).existsSync(), isTrue);
      expect(File(original).existsSync(), isTrue);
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
    expect(await const DevicePhotoPicker().recoverLost(limit: 4), isEmpty);
    expect(platform.calls, ['pick']);
  });

  test(
    '사진 올리기의 앨범은 여러 장 고르기 창을 4장까지로 열고, 고른 차례대로 돌려준다. 파일은 지우지 않는다 (JM-152)',
    () async {
      final png = img.encodePng(img.Image(width: 10, height: 10));
      final second = File('${folder.path}/second.png')..writeAsBytesSync(png);
      platform.pickedMany = [photoFile('first.jpg'), second.path];

      final photos = await const DevicePhotoPicker().pickMany(
        PhotoSource.gallery,
        limit: 4,
      );

      expect(platform.calls, ['pickMany']);
      expect(platform.manyOptions!.limit, 4);
      // 한 장을 고를 때와 같은 길이와 품질로 줄인다 (긴 변 2560, JPEG 품질 90)
      expect(platform.manyOptions!.imageOptions.maxWidth, 2560);
      expect(platform.manyOptions!.imageOptions.maxHeight, 2560);
      expect(platform.manyOptions!.imageOptions.imageQuality, 90);
      // 사진 보관함 권한을 묻지 않게 (한 장을 고를 때와 같다)
      expect(platform.manyOptions!.imageOptions.requestFullMetadata, isFalse);
      expect(photos.map((photo) => photo.fileName), ['photo.jpg', 'photo.png']);
      expect(photos.first.bytes, jpeg);
      expect(File(platform.pickedMany.first).existsSync(), isTrue);
      // 음식 사진을 고르는 중이라고 남긴다 (앱이 닫혔다 열리면 되살린다)
      final store = await SharedPreferences.getInstance();
      expect(store.getBool('photo_pick_sheet'), isFalse);
    },
  );

  test('사진 올리기의 카메라는 한 장만 찍고, 찍지 않고 닫으면 빈 목록이다 (JM-152)', () async {
    platform.picked = photoFile('camera.jpg');
    final photos = await const DevicePhotoPicker().pickMany(
      PhotoSource.camera,
      limit: 4,
    );
    expect(photos, hasLength(1));
    expect(photos.single.bytes, jpeg);

    platform.picked = null;
    expect(
      await const DevicePhotoPicker().pickMany(PhotoSource.camera, limit: 4),
      isEmpty,
    );
    expect(platform.calls, ['pick', 'pick']);
  });

  test(
    '여러 장을 고르는 동안 앱이 닫혔으면 다시 열 때 고른 사진 모두를 되살린다. 차례는 패키지가 준 그대로다 (JM-152)',
    () async {
      platform.pickedMany = const [];
      await const DevicePhotoPicker().pickMany(PhotoSource.gallery, limit: 4);
      // 진짜 패키지는 차례 없는 모음으로 남겨 고른 차례가 아니다 (PR 전 검토). 앱은 받은 차례를 바꾸지 않는다
      final shots = [jpegOfWidth(31), jpegOfWidth(32), jpegOfWidth(33)];
      platform.lostMany = [
        photoFileOf('lost_b.jpg', shots[0]),
        photoFileOf('lost_c.jpg', shots[1]),
        photoFileOf('lost_a.jpg', shots[2]),
      ];

      final recovered = await const DevicePhotoPicker().recoverLost(limit: 4);

      expect(recovered.map((photo) => photo.bytes), shots);
      expect(recovered.every((photo) => photo.fileName == 'photo.jpg'), isTrue);
      expect(
        platform.lostMany!.every((path) => File(path).existsSync()),
        isTrue,
      );
    },
  );

  test(
    '옛 고르기 창이 4장보다 많이 주면 사진을 읽지 않고 TooManyPhotos를 던지고, 그 파일들을 지운다 (PR 전 검토)',
    () async {
      platform.pickedMany = [
        for (var i = 1; i <= 5; i++) photoFile('scaled_$i.jpg'),
      ];
      await expectLater(
        const DevicePhotoPicker().pickMany(PhotoSource.gallery, limit: 4),
        throwsA(isA<TooManyPhotos>()),
      );
      expect(
        platform.pickedMany.any((path) => File(path).existsSync()),
        isFalse,
      );

      // 4장은 받는다
      platform.pickedMany = [
        for (var i = 1; i <= 4; i++) photoFile('scaled_$i.jpg'),
      ];
      final photos = await const DevicePhotoPicker().pickMany(
        PhotoSource.gallery,
        limit: 4,
      );
      expect(photos, hasLength(4));

      // 앱이 닫혔다 열렸을 때도 같다
      platform.lostMany = [
        for (var i = 1; i <= 5; i++) photoFile('lost_$i.jpg'),
      ];
      await expectLater(
        const DevicePhotoPicker().recoverLost(limit: 4),
        throwsA(isA<TooManyPhotos>()),
      );
      expect(
        platform.lostMany!.any((path) => File(path).existsSync()),
        isFalse,
      );
    },
  );

  test(
    '두 장이 같은 파일이면(이름이 같은 사진) 받지 않고 다시 고르라고 알린다. 파일은 지운다 (PR 전 검토)',
    () async {
      // 안드로이드 패키지는 줄인 사진을 "scaled_원래이름"에 써서, 이름이 같은 두 사진은 한 파일이 된다
      final same = photoFile('scaled_images.jpeg');
      platform.pickedMany = [same, photoFile('scaled_other.jpg'), same];

      Object? thrown;
      try {
        await const DevicePhotoPicker().pickMany(PhotoSource.gallery, limit: 4);
      } catch (error) {
        thrown = error;
      }

      expect(thrown, isA<PlatformException>());
      expect((thrown! as PlatformException).code, 'same_file_name');
      expect(
        pickFailureText(thrown),
        '파일 이름이 같은 사진이 있어 가져오지 못했어요. 다른 사진을 골라 주세요.',
      );
      expect(File(same).existsSync(), isFalse);
    },
  );

  test('앱을 켤 때 안드로이드 패키지의 사진 선택 도구를 켠다. 다른 패키지(아이폰)는 그대로 둔다 (PR 전 검토)', () {
    final android = ImagePickerAndroid();
    expect(android.useAndroidPhotoPicker, isFalse);
    ImagePickerPlatform.instance = android;
    usePhotoPickerOnAndroid();
    expect(android.useAndroidPhotoPicker, isTrue);

    // 아이폰 등 다른 패키지면 아무것도 하지 않는다
    ImagePickerPlatform.instance = platform;
    usePhotoPickerOnAndroid();
    expect(ImagePickerPlatform.instance, same(platform));
  });

  test(
    '결과지 사진을 고르던 중이었으면 여러 장이 남아 있어도 모두 버리고 파일도 지운다 (JM-149, JM-152)',
    () async {
      await const DevicePhotoPicker().pick(PhotoSource.gallery, forSheet: true);
      platform.lostMany = [photoFile('sheet_1.jpg'), photoFile('sheet_2.jpg')];

      expect(await const DevicePhotoPicker().recoverLost(limit: 4), isEmpty);
      expect(
        platform.lostMany!.any((path) => File(path).existsSync()),
        isFalse,
      );
    },
  );
}
