import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/semantics.dart';
import 'package:material_ui/material_ui.dart';

import 'styles.dart';

// 여러 화면이 함께 쓰는 화면 조각: 사진, 가린 사진의 안내, 꼬리표, 안내 글, 안내 화면 (JM-90), 위 막대의 초록 단추 (JM-134),
// 사진 찍기와 고르기 단추 (JM-149), 사진 여러 장의 그림과 넘겨 보기 (JM-152), 칸의 초점을 떼어 자판 내리기 (JM-159)

// 자판을 내린다: 이 화면의 칸에 초점이 있으면 떼고, 화면이 그 칸을 기억하지 않게 한다 (JM-159에서 한 곳으로 모았다)
// 화면 하나(route)는 마지막에 초점이 있던 칸을 기억했다가, 위에 연 화면이나 창이 닫히면 그 칸에 초점을 되돌린다 (자판이 다시 뜬다)
// - FocusScope.of(context).unfocus()는 화면의 묶음(scope)에서 초점을 뗄 뿐 그 기억이 남는다. 앱에서는 쓰지 않는다 (keyboard_test가 본다)
// - 칸 자신의 unfocus()는 그 기억을 지운다 (Flutter의 FocusNode.unfocus: UnfocusDisposition.scope)
// 칸이 있는 화면에서 보내거나 고르기 전, 다른 화면이나 창을 열기 전, 펼친 칸을 접기 전에 부른다
// 칸에 초점이 있을 때만 기억이 지워지므로, 먼저 떼는 쪽이 이 함수여야 한다 (한 번 다른 방법으로 뗀 뒤에 불러도 기억은 남는다)
// 초점이 다른 화면이나 위의 창에 있으면 아무것도 하지 않는다: 답을 기다리는 사이 다른 글에 댓글을 쓰고 있으면 그 자판을 내리지 않는다 (PR 전 검토)
void forgetFocus(BuildContext context) {
  if (FocusScope.of(context, createDependency: false).hasFocus) {
    FocusManager.instance.primaryFocus?.unfocus();
  }
}

// 한국어 글이 단어 가운데에서 줄이 바뀌지 않게, 글자 사이에 "여기서 줄을 바꾸지 말라"는 보이지 않는 글자(U+2060)를 넣는다
// 웹의 word-break: keep-all과 같은 일이다. 웹이 keep-all을 쓰는 곳에 쓴다:
// 좁은 칸에 들어가는 가린 사진의 안내, 공지의 제목과 본문 (웹의 .notice-title, .notice-body 등, JM-134), 마이페이지의 몸 탭 (JM-144)
// 낱말은 사람이 보는 글자 하나씩(characters) 나눈다: 그림 글자(이모지)처럼 여러 코드로 된 글자 가운데에 넣으면 글자가 깨진다 (JM-144 PR 전 검토)
String keepWords(String text) {
  return text
      .split(' ')
      .map((word) => word.characters.join('\u2060'))
      .join(' ');
}

// 정사각형 칸을 채우도록 잘라 보여 준다 (웹의 object-fit: cover). 받는 동안과 받지 못했을 때는 회색 바탕만 남는다
class CardPhoto extends StatelessWidget {
  const CardPhoto({super.key, required this.url, this.headers});

  final String url;
  // 사진을 받을 때 실을 머리글. 나만 보기 글의 사진만 로그인 값을 싣는다 (ApiClient.photoHeaders, JM-140)
  final Map<String, String>? headers;

  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: AppColors.photoBack,
      child: Image.network(
        url,
        headers: headers,
        fit: BoxFit.cover,
        // 받지 못한 사진(끊긴 연결 등)은 회색 바탕만 남긴다
        errorBuilder: (context, error, stackTrace) => const SizedBox.expand(),
      ),
    );
  }
}

// 화면 폭에 맞추고, 높이는 화면의 80%까지. 더 긴 사진은 양옆을 비우고 다 보이게 줄인다 (웹의 상세 사진과 같다)
class DetailPhoto extends StatelessWidget {
  const DetailPhoto({super.key, required this.url, this.headers});

  final String url;
  // CardPhoto의 headers와 같다
  final Map<String, String>? headers;

  @override
  Widget build(BuildContext context) {
    final maxHeight = MediaQuery.sizeOf(context).height * 0.8;
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: ColoredBox(
        color: AppColors.detailPhotoBack,
        child: ConstrainedBox(
          constraints: BoxConstraints(maxHeight: maxHeight),
          child: Image.network(
            url,
            headers: headers,
            width: double.infinity,
            fit: BoxFit.contain,
            // 사진이 오기 전에는 4:3 회색 칸을 둔다. 사진이 오면서 아래 글이 갑자기 밀리는 것을 줄인다
            frameBuilder: (context, child, frame, wasSynchronouslyLoaded) {
              if (frame == null) {
                return const AspectRatio(aspectRatio: 4 / 3);
              } else {
                return child;
              }
            },
            errorBuilder: (context, error, stackTrace) =>
                const AspectRatio(aspectRatio: 4 / 3),
          ),
        ),
      ),
    );
  }
}

// 사진 여러 장의 글 화면 (JM-152, 웹 글 화면의 넘겨 보기 .photo-slider와 같다): 손가락으로 옆으로 밀어 한 장씩 넘긴다
// - 칸의 높이: 화면 폭에 맞춘 사진들 가운데 가장 긴 사진의 높이, 화면의 80%까지 (웹도 가로로 늘어놓은 사진 가운데 가장 긴 것에 맞춘다)
//   아직 오지 않았거나 받지 못한 사진은 4:3으로 친다 (DetailPhoto, 웹의 aspect-ratio: auto 4 / 3과 같다. JM-152 검토)
//   그래서 칸은 4:3에서 시작해 긴 사진이 오면 늘고, 4:3보다 낮아지는 것은 모두 온 뒤다 (오는 사이에 줄었다 늘었다 하지 않는다)
//   짧은 사진은 위아래를 비우고 다 보이게 줄인다
// - 오른쪽 위에 지금 몇 번째인지 "1 / 3" (웹의 .photo-now: 흰 바탕의 둥근 이름표)
// - 양옆에 이전과 다음 사진 화살표 (웹의 .photo-prev, .photo-next). 첫 장에서는 이전이, 마지막 장에서는 다음이 보이지 않는다
//   웹은 PC를 위해 두었다. 앱에서는 손가락으로 밀기 어려운 사람과 화면 읽기 프로그램이 누를 수 있게 둔다
//   보이지 않는 화살표도 자리에 두고 쓸 수 없다고만 알린다 (JM-152 검토): 눌러서 끝 장에 닿아도 화면 읽기 프로그램의 초점이 사라지지 않게
//   (웹은 반대쪽 화살표로 초점을 옮긴다. 앱은 초점을 옮기는 방법이 없다)
// - 장이 바뀌면 화면 읽기 프로그램에 "사진 3장 중 2번째"를 알린다 (초점이 누른 화살표에 남아 "1 / 3" 이름표를 다시 읽지 않으므로)
// - 늘 첫 장부터 열린다 (웹과 같다). 글 화면을 다시 그려도(분석이 끝남, 좋아요), 아래로 내렸다 올라와도 사람이 넘긴 장에 그대로 남는다
// 사진은 모두 바로 받는다 (웹과 같다: 넘길 때 받으면 회색 칸이 먼저 보이고, 칸의 높이를 재려면 모든 사진의 크기를 알아야 한다)
class DetailPhotoSlider extends StatefulWidget {
  const DetailPhotoSlider({
    super.key,
    required this.urls,
    this.headers,
    this.imageOf = _networkImage,
  });

  // 사진 주소들, 올린 차례대로 (2장 이상)
  final List<String> urls;
  // CardPhoto의 headers와 같다
  final Map<String, String>? headers;
  // 주소와 머리글로 사진을 받을 곳을 만든다. 앱은 NetworkImage, 테스트는 크기를 정해 둔 사진을 넣어 칸의 높이를 본다
  final ImageProvider Function(String url, Map<String, String>? headers)
  imageOf;

  @override
  State<DetailPhotoSlider> createState() => _DetailPhotoSliderState();
}

// 앱의 사진 받기: 주소에서 받는다 (머리글은 나만 보기 글의 사진에만 있다)
ImageProvider _networkImage(String url, Map<String, String>? headers) {
  return NetworkImage(url, headers: headers);
}

class _DetailPhotoSliderState extends State<DetailPhotoSlider>
    with AutomaticKeepAliveClientMixin {
  // 몇 번째 장을 보이는지 정하고 알려 주는 것 (처음은 0, 첫 장)
  final PageController _pages = PageController();
  // 지금 보이는 사진의 차례 (0부터)
  int _index = 0;
  // 사진마다 받을 곳 (화면의 Image와 크기를 재는 쪽이 같은 것을 써서 한 번만 받는다)
  List<ImageProvider> _images = const [];
  // 사진마다 폭 나누기 높이. 아직 오지 않았거나 받지 못했으면 null
  List<double?> _ratios = const [];
  // 크기를 재려고 지켜보는 사진들 (화면이 닫히면 그만 본다)
  final List<(ImageStream, ImageStreamListener)> _watching = [];

  // 글 화면(ListView)은 화면 밖으로 멀리 나간 칸을 버렸다가 다시 만든다. 이 칸은 남겨 두어 넘긴 장을 잃지 않는다 (JM-152 검토)
  @override
  bool get wantKeepAlive => true;

  @override
  void initState() {
    super.initState();
    _watch();
  }

  @override
  void didUpdateWidget(DetailPhotoSlider oldWidget) {
    super.didUpdateWidget(oldWidget);
    // 같은 글을 다시 받아 그리면 주소와 머리글이 같다. 바뀌었을 때만 받을 곳을 새로 만든다
    // 머리글만 바뀌었으면(공개와 나만 보기를 바꿈, JM-143) 같은 사진이라 잰 크기는 둔다 (JM-152 검토:
    //   전에는 머리글을 보지 않아, 받지 못했던 사진을 나만 보기로 바꾼 뒤 로그인 값 없이 다시 받으려다 거절당했다)
    final urlsChanged = !listEquals(oldWidget.urls, widget.urls);
    if (urlsChanged || !mapEquals(oldWidget.headers, widget.headers)) {
      _unwatch();
      _watch(keepRatios: !urlsChanged);
      if (_index >= widget.urls.length) {
        _index = 0;
        _pages.jumpToPage(0);
      }
    }
  }

  @override
  void dispose() {
    _unwatch();
    _pages.dispose();
    super.dispose();
  }

  // 사진마다 받기 시작하고, 받으면 크기를 적는다 (setState로 칸의 높이를 다시 잰다)
  // 받은 사진 정보(ImageInfo)는 지켜보는 쪽마다 따로 주는 복사본이라 크기만 읽고 바로 놓는다 (dispose)
  // keepRatios: 같은 사진들을 머리글만 바꿔 다시 받을 때 잰 크기를 그대로 둔다
  void _watch({bool keepRatios = false}) {
    _images = [
      for (final url in widget.urls) widget.imageOf(url, widget.headers),
    ];
    if (!keepRatios) {
      _ratios = List<double?>.filled(widget.urls.length, null);
    }
    for (var i = 0; i < _images.length; i++) {
      final stream = _images[i].resolve(ImageConfiguration.empty);
      final listener = ImageStreamListener(
        (info, synchronousCall) {
          final ratio = info.image.width / info.image.height;
          info.dispose();
          if (mounted && _ratios[i] != ratio) {
            setState(() {
              _ratios[i] = ratio;
            });
          }
        },
        // 받지 못한 사진은 크기를 모르는 채로 둔다 (그 장은 회색 칸, 아래 errorBuilder)
        onError: (error, stackTrace) {},
      );
      stream.addListener(listener);
      _watching.add((stream, listener));
    }
  }

  void _unwatch() {
    for (final (stream, listener) in _watching) {
      stream.removeListener(listener);
    }
    _watching.clear();
  }

  // 화살표: 한 장 앞이나 뒤로 넘긴다 (손가락으로 넘길 때와 같은 움직임)
  void _go(int index) {
    _pages.animateToPage(
      index,
      duration: const Duration(milliseconds: 250),
      curve: Curves.easeOut,
    );
  }

  // 넘긴 장을 적고, 화면 읽기 프로그램이 켜져 있으면 몇 번째인지 알린다 (JM-152 검토)
  // 글을 다시 받아 장수가 줄어 첫 장으로 돌아갈 때(didUpdateWidget)는 _index를 먼저 0으로 두어 알리지 않는다
  void _changed(int index) {
    if (index == _index) {
      return;
    }
    setState(() {
      _index = index;
    });
    if (MediaQuery.accessibleNavigationOf(context)) {
      SemanticsService.sendAnnouncement(
        View.of(context),
        '사진 ${widget.urls.length}장 중 ${index + 1}번째',
        Directionality.of(context),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final maxHeight = MediaQuery.sizeOf(context).height * 0.8;
    final count = widget.urls.length;
    // LayoutBuilder: 이 칸이 쓸 수 있는 폭(화면 폭에서 좌우 여백을 뺀 것)을 알아낸다
    return LayoutBuilder(
      builder: (context, constraints) {
        // 가장 긴 사진 = 폭 나누기 높이가 가장 작은 사진. 아직 오지 않았거나 받지 못한 사진은 4:3으로 친다
        //   모두 온 가로 사진들이면 4:3보다 낮아진다 (16:9 사진만 있으면 16:9)
        final narrowest = _ratios.isEmpty
            ? 4 / 3
            : _ratios.map((ratio) => ratio ?? 4 / 3).reduce(math.min);
        final height = math.min(constraints.maxWidth / narrowest, maxHeight);
        return ClipRRect(
          borderRadius: BorderRadius.circular(8),
          child: ColoredBox(
            color: AppColors.detailPhotoBack,
            child: SizedBox(
              height: height,
              child: Stack(
                children: [
                  PageView.builder(
                    controller: _pages,
                    itemCount: count,
                    onPageChanged: _changed,
                    // 화면 읽기 프로그램은 "음식 사진 3장 중 1번째"로 읽는다 ("1/3"은 분수로 읽힐 수 있다, JM-152 검토)
                    // 받지 못한 장(회색 칸)도 같은 이름으로 읽는다: errorBuilder가 돌려준 것에는 Image의 이름이 붙지 않는다
                    // gaplessPlayback: 머리글이 바뀌어 다시 받는 동안 받아 둔 사진을 그대로 보인다
                    itemBuilder: (context, i) {
                      final label = '음식 사진 $count장 중 ${i + 1}번째';
                      return Image(
                        image: _images[i],
                        width: double.infinity,
                        height: double.infinity,
                        fit: BoxFit.contain,
                        gaplessPlayback: true,
                        semanticLabel: label,
                        errorBuilder: (context, error, stackTrace) => Semantics(
                          image: true,
                          label: label,
                          child: const SizedBox.expand(),
                        ),
                      );
                    },
                  ),
                  Positioned(
                    top: 8,
                    right: 8,
                    child: _PhotoNow(index: _index, count: count),
                  ),
                  // 보이는 동그라미가 칸의 끝에서 8 안쪽에 오게 둔다 (누르는 자리의 둘레 6을 뺀 2)
                  // 끝 장에서는 그 쪽 화살표를 감추고 쓸 수 없게 한다 (onTap이 null. 자리는 남는다)
                  Positioned(
                    left: 2,
                    top: 0,
                    bottom: 0,
                    child: Center(
                      child: _PhotoArrow(
                        text: '‹',
                        label: '이전 사진',
                        onTap: _index > 0 ? () => _go(_index - 1) : null,
                      ),
                    ),
                  ),
                  Positioned(
                    right: 2,
                    top: 0,
                    bottom: 0,
                    child: Center(
                      child: _PhotoArrow(
                        text: '›',
                        label: '다음 사진',
                        onTap: _index < count - 1
                            ? () => _go(_index + 1)
                            : null,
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
}

// 넘겨 보기의 "1 / 3" (웹의 .photo-now: 흰 94%의 둥근 이름표, 진한 회색 굵은 글자, 옅은 그림자)
// 화면 읽기 프로그램은 "사진 3장 중 1번째"로 읽는다. 글자는 휴대폰 설정을 따르되 1.3배까지만 키운다 (카드의 띠와 같다)
class _PhotoNow extends StatelessWidget {
  const _PhotoNow({required this.index, required this.count});

  final int index;
  final int count;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 1),
      decoration: BoxDecoration(
        color: const Color(0xF0FFFFFF),
        borderRadius: BorderRadius.circular(999),
        boxShadow: const [
          BoxShadow(
            color: Color(0x33000000),
            offset: Offset(0, 1),
            blurRadius: 3,
          ),
        ],
      ),
      child: Text(
        '${index + 1} / $count',
        semanticsLabel: '사진 $count장 중 ${index + 1}번째',
        textScaler: MediaQuery.textScalerOf(context).clamp(maxScaleFactor: 1.3),
        style: const TextStyle(
          fontSize: 12.5,
          fontWeight: FontWeight.w600,
          height: 1.5,
          color: Color(0xFF333333),
        ),
      ),
    );
  }
}

// 넘겨 보기의 화살표 (웹의 .photo-prev, .photo-next: 36 크기의 흰 85% 동그라미에 ‹ 또는 ›, 그림자)
// 누르는 자리는 둘레로 6씩 넓혀 48이다 (보이는 동그라미는 36 그대로, 좋아요 단추와 같은 까닭, JM-127)
// 화면 읽기 프로그램에는 이름이 있는 단추 하나로 알린다. 두 번 눌러도 넘어간다 (Semantics의 onTap)
// onTap이 null이면(끝 장) 보이지 않고 눌리지 않는다. 화면 읽기 프로그램에는 쓸 수 없는 단추로 남는다 (JM-152 검토)
class _PhotoArrow extends StatelessWidget {
  const _PhotoArrow({
    required this.text,
    required this.label,
    required this.onTap,
  });

  final String text;
  // 화면 읽기 프로그램이 읽을 이름 ("이전 사진", "다음 사진". 웹의 aria-label과 같다)
  final String label;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final enabled = onTap != null;
    return Semantics(
      container: true,
      button: true,
      enabled: enabled,
      label: label,
      onTap: onTap,
      excludeSemantics: true,
      child: IgnorePointer(
        ignoring: !enabled,
        child: Opacity(opacity: enabled ? 1 : 0, child: _arrow()),
      ),
    );
  }

  // 누르는 자리(48)와 보이는 동그라미(36)
  Widget _arrow() {
    return GestureDetector(
      onTap: onTap,
      behavior: HitTestBehavior.opaque,
      child: Padding(
        padding: const EdgeInsets.all(6),
        child: Container(
          width: 36,
          height: 36,
          alignment: Alignment.center,
          decoration: const BoxDecoration(
            color: Color(0xD9FFFFFF),
            shape: BoxShape.circle,
            boxShadow: [
              BoxShadow(
                color: Color(0x40000000),
                offset: Offset(0, 1),
                blurRadius: 4,
              ),
            ],
          ),
          child: Text(
            text,
            textScaler: TextScaler.noScaling,
            style: const TextStyle(
              fontSize: 22.4,
              height: 1,
              color: Color(0xFF222222),
            ),
          ),
        ),
      ),
    );
  }
}

// 사진 여러 장 그림 (JM-152): 웹 카드의 .card-multi와 같은 모양. 뒤에 겹친 사각형의 테두리(위와 오른쪽)와 앞의 흰 사각형
// 웹 SVG(24칸 좌표)와 같은 좌표를 size에 맞게 늘려 그린다. 그림자도 웹과 같다 (아래로 1, 번짐 2, 검정 55%)
// 화면 읽기 프로그램은 "사진 여러 장"으로 읽는다 (웹의 sr-only 글자와 같다)
// 크기 16 (웹은 20): 옆에 놓는 올린 때 띠(글자 크기 그대로일 때 높이 17)보다 조금 작게 둔다
// 띠의 자리는 카드가 지킨다: 그림을 높이 0의 칸에 넘쳐 그려 줄의 높이에 들지 않게 한다 (feed_page의 _when, JM-152 검토)
class MultiPhotoMark extends StatelessWidget {
  const MultiPhotoMark({super.key, this.size = 16});

  final double size;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      label: '사진 여러 장',
      child: CustomPaint(
        size: Size.square(size),
        painter: const _MultiPhotoPainter(),
      ),
    );
  }
}

class _MultiPhotoPainter extends CustomPainter {
  const _MultiPhotoPainter();

  @override
  void paint(Canvas canvas, Size size) {
    final scale = size.width / 24;
    // 1. 웹 SVG의 두 모양을 24칸 좌표로 만들고 크기에 맞게 늘린다
    //    뒤 사각형: (8, 3.5)에서 오른쪽으로, 모서리를 반지름 2로 돌아 (20.5, 16)까지 내려오는 선
    //    앞 사각형: (3.5, 7.5)에서 13 × 13, 모서리 반지름 2.5, 흰색으로 채움
    final back =
        (Path()
              ..moveTo(8, 3.5)
              ..lineTo(18.5, 3.5)
              ..arcToPoint(
                const Offset(20.5, 5.5),
                radius: const Radius.circular(2),
              )
              ..lineTo(20.5, 16))
            .transform(Matrix4.diagonal3Values(scale, scale, 1).storage);
    final front = RRect.fromLTRBR(
      3.5 * scale,
      7.5 * scale,
      16.5 * scale,
      20.5 * scale,
      Radius.circular(2.5 * scale),
    );
    // 2. 그림자: 같은 모양을 아래로 1 옮겨 흐린 검정으로 먼저 그린다 (웹의 drop-shadow(0 1px 2px rgba(0, 0, 0, 0.55)))
    //    번짐 2는 흐림 정도(sigma) 1과 같다
    const shadow = Color(0x8C000000);
    const blur = MaskFilter.blur(BlurStyle.normal, 1);
    canvas.save();
    canvas.translate(0, 1);
    canvas.drawPath(back, _line(scale, shadow)..maskFilter = blur);
    canvas.drawRRect(
      front,
      Paint()
        ..color = shadow
        ..maskFilter = blur,
    );
    canvas.restore();
    // 3. 흰 모양
    canvas.drawPath(back, _line(scale, Colors.white));
    canvas.drawRRect(front, Paint()..color = Colors.white);
  }

  // 뒤 사각형의 선: 굵기 2(24칸 기준), 끝이 둥근 선 (웹의 stroke-width="2" stroke-linecap="round")
  Paint _line(double scale, Color color) {
    return Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = 2 * scale
      ..strokeCap = StrokeCap.round;
  }

  @override
  bool shouldRepaint(_MultiPhotoPainter oldDelegate) => false;
}

// AI가 음식이 아니라고 본 사진(JM-80)은 운영자가 올리기 전까지 사진 대신 이 안내를 보여 준다 (웹과 같은 글)
class HeldPhoto extends StatelessWidget {
  const HeldPhoto({
    super.key,
    required this.fontSize,
    required this.padding,
    required this.background,
    this.topPadding,
    this.bottomPadding,
  });

  final double fontSize;
  final double padding;
  final Color background;
  // 위쪽만 더 띄울 때. 피드 카드는 사진 위의 올린 때 띠가 안내 글을 가리지 않게 띠 아래에서 시작한다 (JM-124). 주지 않으면 padding과 같다
  final double? topPadding;
  // 아래쪽만 더 띄울 때. 피드 카드의 왼쪽 아래에 끼니나 나만 보기 띠가 있으면 그 위에서 끝난다 (JM-140). 주지 않으면 padding과 같다
  final double? bottomPadding;

  @override
  Widget build(BuildContext context) {
    return Container(
      color: background,
      padding: EdgeInsets.fromLTRB(
        padding,
        topPadding ?? padding,
        padding,
        bottomPadding ?? padding,
      ),
      alignment: Alignment.center,
      child: Text(
        keepWords('관리자가 사진을 검토 중입니다'),
        textAlign: TextAlign.center,
        style: TextStyle(fontSize: fontSize, color: AppColors.gray),
      ),
    );
  }
}

// 값이 누구의 것인지 보여 주는 작은 딱지 (웹의 .tag): AI(회색), REAL(초록), 확정 전(노랑)
class Tag extends StatelessWidget {
  const Tag.ai({super.key})
    : text = 'AI',
      background = AppColors.tagBack,
      color = AppColors.tagText;

  const Tag.real({super.key})
    : text = 'REAL',
      background = AppColors.realBack,
      color = AppColors.realText;

  const Tag.wait({super.key})
    : text = '확정 전',
      background = AppColors.waitBack,
      color = AppColors.waitText;

  final String text;
  final Color background;
  final Color color;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 1),
      decoration: BoxDecoration(
        color: background,
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 11.5,
          fontWeight: FontWeight.w600,
          color: color,
        ),
      ),
    );
  }
}

// 회색 알약 꼬리표 (웹의 .meal-tag, .private-tag, JM-140): 글 상세의 끼니와 나만 보기, 내 기록의 나만 보기
class GrayTag extends StatelessWidget {
  const GrayTag(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 1),
      decoration: BoxDecoration(
        color: AppColors.tagBack,
        borderRadius: BorderRadius.circular(10),
      ),
      child: Text(
        text,
        style: const TextStyle(fontSize: 12.8, color: AppColors.tagText),
      ),
    );
  }
}

// 회색의 작은 글 (웹의 .hint)
class Hint extends StatelessWidget {
  const Hint(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 4),
      child: Text(
        text,
        style: const TextStyle(fontSize: 13.6, color: AppColors.hint),
      ),
    );
  }
}

// 화면 가운데에 안내 글, 다시 받을 수 있으면 그 아래에 [다시 시도] 단추
class MessageView extends StatelessWidget {
  const MessageView({super.key, required this.text, this.onRetry});

  final String text;
  // 누르면 다시 받는 함수. null이면 단추를 그리지 않는다
  final VoidCallback? onRetry;

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              text,
              textAlign: TextAlign.center,
              style: const TextStyle(fontSize: 15, color: AppColors.gray),
            ),
            if (onRetry != null)
              Padding(
                padding: const EdgeInsets.only(top: 12),
                child: FilledButton(
                  onPressed: onRetry,
                  child: const Text('다시 시도'),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

// 위 막대 오른쪽 끝의 초록 단추 (웹의 .button: 초록 바탕, 흰 글자, 모서리 8)
// 피드의 [사진 올리기](JM-130)와 피드백 목록의 [피드백 남기기](JM-134)가 함께 쓴다
// 위 막대에 들어가게 웹(안쪽 위아래 10, 높이 약 40)보다 낮은 36으로 두되, 누르는 자리는 48이다 (tapTargetSize)
// 휴대폰의 글자 크기를 아주 크게 해도 위 막대를 넘지 않게, 단추 글자는 1.3배까지만 커진다 (카드 사진 위의 띠와 같다)
class BarButton extends StatelessWidget {
  const BarButton({super.key, required this.text, required this.onPressed});

  final String text;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return MediaQuery.withClampedTextScaling(
      maxScaleFactor: 1.3,
      child: _button(),
    );
  }

  Widget _button() {
    return FilledButton(
      onPressed: onPressed,
      style: FilledButton.styleFrom(
        backgroundColor: AppColors.green,
        foregroundColor: Colors.white,
        minimumSize: const Size(0, 36),
        tapTargetSize: MaterialTapTargetSize.padded,
        padding: const EdgeInsets.symmetric(horizontal: 14),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: const TextStyle(fontSize: 15, fontWeight: FontWeight.w600),
      ),
      child: Text(text),
    );
  }
}

// 위에 옅은 선을 긋고 나눈 칸 (웹의 .account-section: 선 위로 top, 선 아래 16. 몸 탭과 체성분 화면, JM-144, JM-147)
class LineSection extends StatelessWidget {
  const LineSection({super.key, required this.top, required this.children});

  final double top;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Container(
      margin: EdgeInsets.only(top: top),
      padding: const EdgeInsets.only(top: 16),
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: AppColors.line)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: children,
      ),
    );
  }
}

// 나눈 칸의 제목: 체성분, 몸 정보 지우기, 이 측정 지우기 (웹의 .account-section h2: 여백 없이 16 굵게)
class SectionTitle extends StatelessWidget {
  const SectionTitle(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      header: true,
      child: Text(
        text,
        style: const TextStyle(
          fontSize: 16,
          fontWeight: FontWeight.w700,
          color: AppColors.text,
        ),
      ),
    );
  }
}

// [사진 찍기], [앨범에서 고르기]: 초록 테두리와 글자, 높이 48 (누르는 자리의 기준)
// 누를 수 없을 때(보내는 동안)는 글자처럼 테두리도 흐리게 한다. 초록 테두리가 남으면 눌리는 단추로 보인다
// 사진 올리기 화면(JM-130)과 결과지 사진 화면(JM-149)이 함께 쓴다
class PhotoPickButton extends StatelessWidget {
  const PhotoPickButton({
    super.key,
    required this.icon,
    required this.text,
    required this.onPressed,
  });

  final IconData icon;
  final String text;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final enabled = onPressed != null;
    return OutlinedButton.icon(
      onPressed: onPressed,
      icon: Icon(icon, size: 20),
      label: Text(text),
      style: OutlinedButton.styleFrom(
        foregroundColor: AppColors.green,
        side: BorderSide(
          color: enabled ? AppColors.green : AppColors.disabledLine,
        ),
        minimumSize: const Size(0, 48),
        padding: const EdgeInsets.symmetric(horizontal: 8),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: const TextStyle(fontSize: 15),
      ),
    );
  }
}
