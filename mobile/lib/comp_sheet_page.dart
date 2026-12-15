import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/gestures.dart';
import 'package:image/image.dart' as img;
import 'package:material_ui/material_ui.dart';

import 'api_client.dart';
import 'comment_forms.dart';
import 'common_widgets.dart';
import 'comp_form_page.dart';
import 'models.dart';
import 'photo_picker.dart';
import 'styles.dart';

// 결과지 사진으로 넣기의 첫 화면 (JM-149). 웹의 결과지 사진 화면(member/body-sheet.jsp, JM-119)과 같은 차례, 같은 문구다
// 사진을 찍거나 고르면 회원번호 칸 자리에 검은 상자가 놓인다. 상자는 끌어 옮기고, 오른쪽 아래 동그라미를 끌어 크기를 바꾼다
// [가리고 읽기]를 누르면 휴대폰이 사진을 긴 변 2048로 줄이고 상자 자리를 검게 칠한 JPEG를 새로 만들어 보낸다
// (새로 만든 사진이라 사진 속 위치나 찍은 시각 같은 정보는 빠진다. 웹과 같다)
// 서버가 AI로 읽은 값을 받으면 결과지 확인 화면(CompFormPage의 sheet)을 연다. 저장하면 서버가 돌려준 몸을 들고 몸 탭으로 돌아간다
// 가린 사진은 확인 화면에서 다시 보이려고 이 화면이 메모리에 들고 있다가 넘긴다 (파일로 쓰지 않는다)
// 고르기 창이 넘겨준 가리기 전의 사진 파일은 읽자마자 지운다 (DevicePhotoPicker의 forSheet, PR 전 검토)
// 긴 글은 웹의 회원 화면(.member-page의 word-break: keep-all)처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
class CompSheetPage extends StatefulWidget {
  const CompSheetPage({
    super.key,
    required this.api,
    required this.hasComps,
    this.picker = const DevicePhotoPicker(),
  });

  final ApiClient api;
  // 측정이 이미 있는지 ("사진 없이 직접 입력"이 여는 체성분 화면의 동의 칸. 확인 화면은 서버가 읽은 답에 준 값을 쓴다)
  final bool hasComps;
  // 사진 찍기와 앨범에서 고르기 (테스트는 가짜를 넣는다)
  final PhotoPicker picker;

  @override
  State<CompSheetPage> createState() => _CompSheetPageState();
}

class _CompSheetPageState extends State<CompSheetPage> {
  // 고른 사진 (긴 변 2048까지 줄여 읽은 그림). 고르기 전과 [다른 사진]을 누른 뒤에는 null
  ui.Image? _image;
  // 검은 상자의 자리와 크기 (사진의 폭과 높이에 대한 %)
  SheetBox _box = SheetBox.start;
  // 사진을 가져오는 중 (고르기 창을 열었거나 고른 사진을 읽는 중), 가려서 읽는 중
  // 읽는 동안에는 상자를 움직이지 못하게 한다 (보낸 사진과 확인 화면의 사진이 같게 가려지도록. 웹과 같다)
  bool _picking = false;
  bool _reading = false;
  // 사진 아래의 빨간 문구 (사진을 가져오지 못함, 만들지 못함, 읽지 못함)
  String? _error;
  // 문구를 그린 자리 (문구가 보이게 화면을 움직인다)
  final GlobalKey _errorKey = GlobalKey();

  @override
  void dispose() {
    _image?.dispose();
    super.dispose();
  }

  // [사진 찍기]와 [앨범에서 고르기]: 고른 사진을 읽어 그 위에 처음 자리의 상자를 놓는다
  // 고르지 않고 닫았으면 그대로 둔다. 사진을 가져오거나 읽지 못하면 단추 아래에 문구
  Future<void> _pick(PhotoSource source) async {
    if (_picking || _reading) {
      return;
    }
    setState(() {
      _picking = true;
      _error = null;
    });
    final PickedPhoto? photo;
    try {
      photo = await widget.picker.pick(source, forSheet: true);
    } catch (error) {
      _fail(pickFailureText(error));
      return;
    }
    if (photo == null) {
      if (mounted) {
        setState(() {
          _picking = false;
        });
      }
      return;
    }
    final ui.Image image;
    try {
      image = await decodeSheetPhoto(photo.bytes);
    } catch (error) {
      // 고르기 창은 HEIC도 JPEG로 바꿔 주어서, 웹과 달리 HEIC의 안내는 붙이지 않는다
      _fail('이 사진은 열 수 없어요. 다른 사진을 골라 주세요.');
      return;
    }
    if (!mounted) {
      image.dispose();
      return;
    }
    final old = _image;
    setState(() {
      _image = image;
      _box = SheetBox.start;
      _picking = false;
    });
    // 화면의 그림(RawImage)은 제 것을 따로 들고 있어서 바로 놓아도 된다
    old?.dispose();
  }

  // [다른 사진]: 고른 사진을 놓고 고르는 단추로 돌아간다
  void _again() {
    final old = _image;
    setState(() {
      _image = null;
      _error = null;
    });
    old?.dispose();
  }

  // [가리고 읽기]: 누른 때의 상자 자리로 칠한 사진을 보내고, 읽은 값을 받으면 결과지 확인 화면을 연다
  // 확인 화면에서 저장하면 서버가 돌려준 몸을 들고 몸 탭으로 돌아간다. 그냥 돌아오면(뒤로) 같은 사진과 상자로 다시 읽을 수 있다
  // 가리는 동안 이 화면을 나갔으면 보내지 않는다 (PR 전 검토. 웹도 사진을 만드는 동안 화면을 떠나면 보내지 않는다)
  // 보낸 뒤에 나가면 그때 온 답은 버린다 (저장하는 것이 없다). 보내던 것을 끊지는 않는다:
  // 휴대폰이 이미 받아 간 바이트는 끊어도 마저 간다 (JM-130 draft2). 가린 사진은 1MB도 안 되어 누르자마자 거의 다 넘어간다
  Future<void> _read() async {
    final image = _image;
    if (image == null || _reading) {
      return;
    }
    setState(() {
      _reading = true;
      _error = null;
    });
    final Uint8List jpeg;
    try {
      jpeg = await maskSheetPhoto(image, _box);
    } catch (error) {
      // 휴대폰이 그림을 만들 메모리가 모자랄 때 (웹과 같은 문구)
      _fail('사진을 만들지 못했어요. 다른 사진을 골라 주세요.');
      return;
    }
    if (!mounted || !_isCurrentRoute()) {
      return;
    }
    final AppSheet sheet;
    try {
      sheet = await widget.api.readSheet(jpeg);
    } catch (error) {
      _fail(sheetReadFailureText(error));
      return;
    }
    // 답이 오기 전에 뒤로 갔으면 확인 화면을 열지 않는다 (닫히는 중에 열면 몸 탭 위에 뜬다, PR 전 검토)
    if (!mounted || !_isCurrentRoute()) {
      return;
    }
    setState(() {
      _reading = false;
    });
    final body = await Navigator.of(context).push<MyBody>(
      MaterialPageRoute(
        builder: (context) => CompFormPage(
          api: widget.api,
          hasComps: sheet.info.hasComps,
          sheet: sheet,
          sheetPhoto: jpeg,
        ),
      ),
    );
    if (body != null && mounted) {
      Navigator.of(context).pop(body);
    }
  }

  // "사진 없이 직접 입력": 체성분 직접 입력 화면을 연다. 거기서 저장하면 받은 몸을 들고 몸 탭으로 돌아간다
  Future<void> _manual() async {
    final body = await Navigator.of(context).push<MyBody>(
      MaterialPageRoute(
        builder: (context) =>
            CompFormPage(api: widget.api, hasComps: widget.hasComps),
      ),
    );
    if (body != null && mounted) {
      Navigator.of(context).pop(body);
    }
  }

  // 이 화면이 맨 위인지. 뒤로 가기로 닫히는 동안(짧은 움직임)에는 mounted가 아직 true라서, mounted와 함께 라우트로 본다
  // (닫히는 라우트는 맨 위로 치지 않는다: Navigator의 popping)
  bool _isCurrentRoute() {
    return ModalRoute.of(context)?.isCurrent ?? false;
  }

  // 실패: 단추를 원래대로 돌려놓고 문구를 보인다
  void _fail(String message) {
    if (!mounted) {
      return;
    }
    setState(() {
      _picking = false;
      _reading = false;
      _error = message;
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) {
        return;
      }
      _errorKey.currentContext?.findRenderObject()?.showOnScreen(
        duration: const Duration(milliseconds: 200),
        curve: Curves.easeOut,
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    final image = _image;
    final error = _error;
    return Scaffold(
      appBar: AppBar(title: const Text('결과지 사진으로 넣기')),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 32),
        children: [
          // 체성분 화면과 같은 폭을 넘지 않게 가운데에 둔다 (태블릿, 가로 화면)
          Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 400),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  _hint(
                    '인바디 같은 체성분 결과지를 찍거나 캡처한 사진을 골라 주세요. 회원번호 칸을 검은 상자로 가린 뒤, 가린 사진만 Google(Gemini)로 보내 칸을 읽어요. 사진은 찍먹에 저장하지 않아요.',
                  ),
                  if (image == null) ..._pickPart() else ..._maskPart(image),
                  // 사진을 열지 못했을 때도 보이게 가리기 묶음 밖에 둔다 (웹과 같다)
                  FieldErrors(
                    error == null ? null : [keepWords(error)],
                    key: error == null ? null : _errorKey,
                  ),
                  // 웹의 .sheet-manual: 위 20, 초록 밑줄 링크
                  Padding(
                    padding: const EdgeInsets.only(top: 20),
                    child: Align(
                      alignment: Alignment.centerLeft,
                      child: _TextLink(
                        text: '사진 없이 직접 입력',
                        onTap: _reading ? null : _manual,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  // 고르기 전: 칸 이름과 [사진 찍기] [앨범에서 고르기] (웹은 파일 칸 하나를 누르면 휴대폰이 둘 가운데 하나를 묻는다. 사진 올리기 화면과 같다)
  List<Widget> _pickPart() {
    final enabled = !_picking;
    return [
      const FormLabel('결과지 사진'),
      Row(
        children: [
          Expanded(
            child: PhotoPickButton(
              icon: Icons.photo_camera_outlined,
              text: '사진 찍기',
              onPressed: enabled ? () => _pick(PhotoSource.camera) : null,
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            child: PhotoPickButton(
              icon: Icons.photo_library_outlined,
              text: '앨범에서 고르기',
              onPressed: enabled ? () => _pick(PhotoSource.gallery) : null,
            ),
          ),
        ],
      ),
    ];
  }

  // 고른 뒤: 안내, 사진과 검은 상자, [가리고 읽기] [다른 사진] (웹의 .sheet-mask)
  List<Widget> _maskPart(ui.Image image) {
    return [
      _hint('검은 상자를 끌어 회원번호(전화번호) 칸 위에 놓아 주세요. 오른쪽 아래 동그라미를 끌면 크기가 바뀌어요.'),
      Padding(
        padding: const EdgeInsets.only(top: 8),
        child: _MaskStage(
          image: image,
          box: _box,
          enabled: !_reading,
          onChanged: (box) => setState(() => _box = box),
        ),
      ),
      // 웹의 .comp-buttons: 위 20, 사이 8. 폼 밖의 단추라 글자 폭만큼이다 (좁으면 다음 줄로)
      Padding(
        padding: const EdgeInsets.only(top: 20),
        child: Wrap(
          spacing: 8,
          runSpacing: 8,
          children: [
            GreenButton(
              text: _reading ? '읽는 중… (5초쯤 걸려요)' : '가리고 읽기',
              onPressed: _reading ? null : _read,
            ),
            PlainButton(text: '다른 사진', onPressed: _reading ? null : _again),
          ],
        ),
      ),
    ];
  }
}

// 결과지를 읽지 못했을 때 [가리고 읽기] 아래의 문구 (웹의 결과지 사진 화면과 같은 규칙)
// 서버가 문구를 줬으면 그대로 (사진이 아님, 결과지가 아님, 오늘의 상한, AI가 답하지 못함, 한꺼번에 많음, 로그인이 끝남: 웹과 같은 문구),
// 결과지 사진 기능이 없는 서버(404 NOT_FOUND)면 안내, 문구 없이 거절했으면(서버 앞단의 오류 화면) 다시 하라는 문구,
// 답을 받지 못했으면 연결을 보라고 한다 (웹은 "화면을 새로 고친 뒤 다시 해 주세요". 앱에는 새로 고칠 화면이 없다)
String sheetReadFailureText(Object error) {
  if (error is ApiException && error.notFound) {
    return '지금은 결과지를 읽을 수 없어요. 잠시 뒤에 다시 시도해 주세요.';
  } else if (error is ApiException && error.message != null) {
    return error.message!;
  } else if (error is ApiException) {
    return '결과지를 읽지 못했어요. 잠시 뒤 다시 해 주세요.';
  } else {
    return '결과지를 읽지 못했어요. 인터넷 연결을 확인하고 다시 해 주세요.';
  }
}

// 보내는 사진의 긴 변 (px)과 JPEG 품질 (웹의 SEND_SIDE, toBlob의 0.9와 같다)
const int sheetSendSide = 2048;
const int sheetQuality = 90;

// 검은 상자의 자리와 크기 (사진의 폭과 높이에 대한 %, 웹의 rect와 같다)
class SheetBox {
  const SheetBox(this.left, this.top, this.width, this.height);

  final double left;
  final double top;
  final double width;
  final double height;

  // 인바디 결과지의 회원번호 칸 자리에서 시작한다 (웹의 START: 실제 결과지 7장으로 맞춤)
  static const SheetBox start = SheetBox(1.5, 5.5, 20, 4.5);

  // 끌어 옮긴 상자 (dx, dy: 끌기를 시작한 뒤 움직인 %). 사진 밖으로 나가지 않는다
  SheetBox moved(double dx, double dy) {
    return SheetBox(
      _clamp(left + dx, 0, 100 - width),
      _clamp(top + dy, 0, 100 - height),
      width,
      height,
    );
  }

  // 오른쪽 아래 동그라미를 끌어 크기를 바꾼 상자: 폭은 3% 이상, 높이는 1.5% 이상, 사진의 오른쪽과 아래를 넘지 않는다
  SheetBox resized(double dx, double dy) {
    return SheetBox(
      left,
      top,
      _clamp(width + dx, 3, 100 - left),
      _clamp(height + dy, 1.5, 100 - top),
    );
  }

  // 폭 pixelWidth, 높이 pixelHeight인 그림에서 칠할 자리 (px)
  // 바깥쪽으로 반올림한다 (왼쪽과 위는 내리고 오른쪽과 아래는 올린다): 화면의 상자보다 한 픽셀이라도 좁게 칠하지 않게 (웹과 같다)
  Rect paintRect(int pixelWidth, int pixelHeight) {
    return Rect.fromLTRB(
      (left / 100 * pixelWidth).floorToDouble(),
      (top / 100 * pixelHeight).floorToDouble(),
      ((left + width) / 100 * pixelWidth).ceilToDouble(),
      ((top + height) / 100 * pixelHeight).ceilToDouble(),
    );
  }

  // value를 min과 max 사이로 (웹의 clamp와 같다: min이 max보다 크면 max)
  static double _clamp(double value, double min, double max) {
    return math.min(math.max(value, min), max);
  }
}

// 고른 사진을 읽는다. 긴 변이 2048을 넘으면 2048로 줄여 읽는다 (휴대폰의 그림 읽기가 줄인다)
// 화면에 보이는 그림과 칠해 보내는 그림이 이 하나라서, 사진의 회전 정보를 어떻게 읽든 보이는 대로 가려진다
// 읽지 못하는 사진이면 오류를 던진다
Future<ui.Image> decodeSheetPhoto(Uint8List bytes) async {
  final buffer = await ui.ImmutableBuffer.fromUint8List(bytes);
  // 긴 쪽 하나만 정한다: 다른 쪽은 비율대로 줄어든다 (회전 정보가 있어도 긴 변은 긴 변이다)
  final codec = await ui.instantiateImageCodecWithSize(
    buffer,
    getTargetSize: (width, height) {
      if (math.max(width, height) <= sheetSendSide) {
        return ui.TargetImageSize();
      }
      return width >= height
          ? ui.TargetImageSize(width: sheetSendSide)
          : ui.TargetImageSize(height: sheetSendSide);
    },
  );
  try {
    final frame = await codec.getNextFrame();
    return frame.image;
  } finally {
    codec.dispose();
  }
}

// 상자 자리를 검게 칠한 사진을 JPEG로 만든다 (웹의 masked와 toBlob)
// 1. 흰 바탕에 사진을 그리고 상자 자리를 검게 칠한다 (투명한 곳이 있는 PNG도 검지 않고 희게 나온다)
// 2. 그 그림의 픽셀을 받아, 화면이 멈추지 않게 다른 isolate(compute)에서 JPEG로 만든다 (image 패키지)
// 새로 만든 그림이라 사진 속 위치, 찍은 시각, 회전 정보는 들어가지 않는다
Future<Uint8List> maskSheetPhoto(ui.Image image, SheetBox box) async {
  final width = image.width;
  final height = image.height;
  final recorder = ui.PictureRecorder();
  final canvas = Canvas(recorder);
  canvas.drawColor(const Color(0xFFFFFFFF), BlendMode.src);
  canvas.drawImage(image, Offset.zero, Paint());
  canvas.drawRect(
    box.paintRect(width, height),
    Paint()..color = const Color(0xFF000000),
  );
  final picture = recorder.endRecording();
  final ui.Image masked;
  try {
    masked = await picture.toImage(width, height);
  } finally {
    picture.dispose();
  }
  final ByteData? pixels;
  try {
    pixels = await masked.toByteData(format: ui.ImageByteFormat.rawRgba);
  } finally {
    masked.dispose();
  }
  if (pixels == null) {
    throw StateError('가린 사진의 픽셀을 받지 못했다');
  }
  return compute(
    encodeSheetJpeg,
    SheetPixels(
      pixels.buffer.asUint8List(pixels.offsetInBytes, pixels.lengthInBytes),
      width,
      height,
    ),
  );
}

// 가린 그림의 픽셀 (한 점에 R, G, B, A 네 바이트, 위 줄부터)
class SheetPixels {
  const SheetPixels(this.rgba, this.width, this.height);

  final Uint8List rgba;
  final int width;
  final int height;
}

// 픽셀을 JPEG로 (품질 90). compute가 다른 isolate에서 부르도록 맨 바깥의 함수로 둔다
Uint8List encodeSheetJpeg(SheetPixels pixels) {
  final image = img.Image.fromBytes(
    width: pixels.width,
    height: pixels.height,
    bytes: pixels.rgba.buffer,
    bytesOffset: pixels.rgba.offsetInBytes,
    numChannels: 4,
  );
  return img.encodeJpg(image, quality: sheetQuality);
}

// 고른 사진과 그 위의 검은 상자 (웹의 .sheet-stage, .sheet-box, .sheet-handle)
// 사진은 칸의 폭에 맞춰 그리고, 상자의 자리는 사진에 대한 %라서 화면이 몇 px이든 같은 곳을 가린다
// 사진의 옅은 테두리는 사진 바깥 1px에 그린다 (웹은 그림자로 그린다: 테두리가 사진 안에 있으면 상자의 %가 어긋난다)
// 상자와 동그라미는 누르자마자 끌기를 맡는다 (_GrabRecognizer). 사진의 다른 곳을 밀면 화면이 그대로 내려간다 (웹의 touch-action과 같다)
// 화면 읽기 프로그램에는 상자와 동그라미를 따로 읽어 준다 (container). 끌기는 손가락으로만 한다 (웹도 끌기만 있다)
class _MaskStage extends StatefulWidget {
  const _MaskStage({
    required this.image,
    required this.box,
    required this.enabled,
    required this.onChanged,
  });

  final ui.Image image;
  final SheetBox box;
  // 끌 수 있는지 (읽는 동안은 끌 수 없다)
  final bool enabled;
  final ValueChanged<SheetBox> onChanged;

  @override
  State<_MaskStage> createState() => _MaskStageState();
}

class _MaskStageState extends State<_MaskStage> {
  // 끌기를 시작한 때의 상자와 그 뒤로 움직인 거리. 움직인 만큼을 이 상자에 더한다 (웹과 같다)
  // 끄는 것이 동그라미(크기)인지 상자(자리)인지. 끌지 않으면 null
  // 한 번에 하나만 끈다: 상자를 끄는 동안 동그라미를 잡거나 그 반대여도 먼저 잡은 것만 따른다 (웹의 dragging과 같다, PR 전 검토)
  // 손가락의 자리가 아니라 움직인 거리(delta)를 쌓는다: 끄는 중에 다른 손가락이 닿으면 끌기는 그 손가락을 따르는데
  // (PanGestureRecognizer의 latestPointer), 자리로 계산하면 두 손가락 사이만큼 상자가 튀었다
  SheetBox? _from;
  Offset _moved = Offset.zero;
  bool? _resizing;

  void _begin({required bool resize}) {
    if (_resizing != null) {
      return;
    }
    _from = widget.box;
    _moved = Offset.zero;
    _resizing = resize;
  }

  void _drag(DragUpdateDetails details, Size size, {required bool resize}) {
    final from = _from;
    if (from == null || _resizing != resize) {
      return;
    }
    _moved += details.delta;
    final dx = _moved.dx / size.width * 100;
    final dy = _moved.dy / size.height * 100;
    widget.onChanged(resize ? from.resized(dx, dy) : from.moved(dx, dy));
  }

  void _end({required bool resize}) {
    if (_resizing != resize) {
      return;
    }
    _let();
  }

  // 끄던 것을 놓는다
  void _let() {
    _from = null;
    _moved = Offset.zero;
    _resizing = null;
  }

  // 끌 수 없게 되면(읽기를 시작하면) 끄던 것을 놓는다. 그때는 인식기가 사라져 끝 알림(onEnd, onCancel)이 오지 않아서,
  // 놓지 않으면 읽지 못하고 돌아온 뒤에도 지난 끌기가 남아 _begin이 막힌다 (상자를 끌던 중이면 동그라미가 움직이지 않는다)
  @override
  void didUpdateWidget(_MaskStage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!widget.enabled) {
      _let();
    }
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        // 테두리 1px씩을 뺀 폭에 사진을 그리고, 높이는 사진의 비율대로
        final width = constraints.maxWidth - 2;
        final height = width * widget.image.height / widget.image.width;
        final size = Size(width, height);
        final box = widget.box;
        final rect = Rect.fromLTWH(
          box.left / 100 * width,
          box.top / 100 * height,
          box.width / 100 * width,
          box.height / 100 * height,
        );
        return DecoratedBox(
          decoration: BoxDecoration(
            border: Border.all(color: AppColors.disabledLine),
          ),
          child: Padding(
            padding: const EdgeInsets.all(1),
            child: SizedBox(
              width: width,
              height: height,
              child: Stack(
                clipBehavior: Clip.none,
                children: [
                  Positioned.fill(
                    child: RawImage(
                      image: widget.image,
                      fit: BoxFit.fill,
                      filterQuality: FilterQuality.medium,
                    ),
                  ),
                  Positioned.fromRect(
                    rect: rect,
                    child: _grab(
                      size,
                      resize: false,
                      child: Semantics(
                        container: true,
                        label: '회원번호를 가리는 검은 상자',
                        child: const CustomPaint(painter: _BoxPainter()),
                      ),
                    ),
                  ),
                  // 동그라미는 상자의 오른쪽 아래 모서리가 가운데다. 보이는 고리는 24, 누르는 자리는 48
                  Positioned(
                    left: rect.right - 24,
                    top: rect.bottom - 24,
                    width: 48,
                    height: 48,
                    child: _grab(
                      size,
                      resize: true,
                      child: Semantics(
                        container: true,
                        label: '상자 크기 바꾸기',
                        child: const Center(
                          child: CustomPaint(
                            size: Size(24, 24),
                            painter: _HandlePainter(),
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }

  // 누르자마자 끌기를 맡는 자리. 끌 수 없을 때(읽는 동안)는 맡지 않는다 (사진 위를 밀면 화면이 내려간다)
  Widget _grab(Size size, {required bool resize, required Widget child}) {
    if (!widget.enabled) {
      return child;
    }
    return RawGestureDetector(
      behavior: HitTestBehavior.opaque,
      gestures: {
        _GrabRecognizer: GestureRecognizerFactoryWithHandlers<_GrabRecognizer>(
          _GrabRecognizer.new,
          (recognizer) {
            recognizer.onStart = (details) {
              _begin(resize: resize);
            };
            recognizer.onUpdate = (details) {
              _drag(details, size, resize: resize);
            };
            recognizer.onEnd = (details) {
              _end(resize: resize);
            };
            recognizer.onCancel = () {
              _end(resize: resize);
            };
          },
        ),
      },
      child: child,
    );
  }
}

// 누르자마자 끌기를 맡는 인식기: 손가락을 대는 순간 화면 내리기(ListView)와의 겨루기에서 이긴다
// 보통의 끌기(PanGestureRecognizer)는 손가락이 조금(36px) 움직인 뒤에 정해져서, 위아래로 끌면 화면 내리기(18px)가 먼저 이긴다
class _GrabRecognizer extends PanGestureRecognizer {
  @override
  void addAllowedPointer(PointerDownEvent event) {
    super.addAllowedPointer(event);
    resolve(GestureDisposition.accepted);
  }
}

// 검은 상자: 검게 칠하고, 안쪽에 노란 점선 2px (웹의 background: #000, outline: 2px dashed #d4a017, outline-offset: -2px)
// 선을 상자 안쪽에 그린다: 바깥에 그리면 보낼 때 칠하지 않는 곳까지 가린 것처럼 보인다
class _BoxPainter extends CustomPainter {
  const _BoxPainter();

  @override
  void paint(Canvas canvas, Size size) {
    canvas.drawRect(
      Offset.zero & size,
      Paint()..color = const Color(0xFF000000),
    );
    final line = Paint()
      ..color = AppColors.flagLine
      ..strokeWidth = 2
      ..style = PaintingStyle.stroke;
    final edge = (Offset.zero & size).deflate(1);
    _dashed(canvas, edge.topLeft, edge.topRight, line);
    _dashed(canvas, edge.topRight, edge.bottomRight, line);
    _dashed(canvas, edge.bottomRight, edge.bottomLeft, line);
    _dashed(canvas, edge.bottomLeft, edge.topLeft, line);
  }

  // from에서 to까지 6 긋고 4 띄운 점선
  static void _dashed(Canvas canvas, Offset from, Offset to, Paint paint) {
    final length = (to - from).distance;
    if (length <= 0) {
      return;
    }
    final step = (to - from) / length;
    for (double done = 0; done < length; done += 10) {
      canvas.drawLine(
        from + step * done,
        from + step * math.min(done + 6, length),
        paint,
      );
    }
  }

  @override
  bool shouldRepaint(_BoxPainter oldDelegate) {
    return false;
  }
}

// 크기 바꾸는 동그라미 (웹의 .sheet-handle): 가운데가 비친 초록 고리(3px, 85%)와 그 바깥의 흰 고리(1px, 90%)
// 가운데가 비쳐서 그 밑의 글자가 가려지는지 눈으로 볼 수 있다
class _HandlePainter extends CustomPainter {
  const _HandlePainter();

  @override
  void paint(Canvas canvas, Size size) {
    final center = size.center(Offset.zero);
    final radius = size.shortestSide / 2;
    canvas.drawCircle(
      center,
      radius + 0.5,
      Paint()
        ..color = const Color(0xE6FFFFFF)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1,
    );
    canvas.drawCircle(
      center,
      radius - 1.5,
      Paint()
        ..color = const Color(0xD92F7D32)
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3,
    );
  }

  @override
  bool shouldRepaint(_HandlePainter oldDelegate) {
    return false;
  }
}

// 초록 밑줄 링크 글자 (웹의 링크). 누르는 자리는 48 높이다. onTap이 null이면(읽는 동안) 흐리게
class _TextLink extends StatelessWidget {
  const _TextLink({required this.text, required this.onTap});

  final String text;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return TextButton(
      onPressed: onTap,
      style: TextButton.styleFrom(
        foregroundColor: AppColors.green,
        minimumSize: const Size(0, 48),
        padding: const EdgeInsets.symmetric(horizontal: 6),
        textStyle: const TextStyle(
          fontSize: 16,
          decoration: TextDecoration.underline,
        ),
      ),
      child: Text(text),
    );
  }
}

// 안내 글 (웹의 .hint). 웹의 회원 화면처럼 낱말 가운데에서 줄을 바꾸지 않는다 (keepWords)
Widget _hint(String text) {
  return Hint(keepWords(text));
}
