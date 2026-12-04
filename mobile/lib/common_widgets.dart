import 'package:material_ui/material_ui.dart';

import 'styles.dart';

// 피드와 글 상세가 함께 쓰는 화면 조각: 사진, 가린 사진의 안내, 꼬리표, 안내 글, 안내 화면 (JM-90)

// 한국어 글이 단어 가운데에서 줄이 바뀌지 않게, 글자 사이에 "여기서 줄을 바꾸지 말라"는 보이지 않는 글자(U+2060)를 넣는다
// 웹의 word-break: keep-all과 같은 일이다. 좁은 칸에 들어가는 가린 사진의 안내에 쓴다 (웹도 이 안내에만 keep-all을 쓴다)
String keepWords(String text) {
  return text.split(' ').map((word) => word.split('').join('\u2060')).join(' ');
}

// 정사각형 칸을 채우도록 잘라 보여 준다 (웹의 object-fit: cover). 받는 동안과 받지 못했을 때는 회색 바탕만 남는다
class CardPhoto extends StatelessWidget {
  const CardPhoto({super.key, required this.url});

  final String url;

  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: AppColors.photoBack,
      child: Image.network(
        url,
        fit: BoxFit.cover,
        // 받지 못한 사진(끊긴 연결 등)은 회색 바탕만 남긴다
        errorBuilder: (context, error, stackTrace) => const SizedBox.expand(),
      ),
    );
  }
}

// 화면 폭에 맞추고, 높이는 화면의 80%까지. 더 긴 사진은 양옆을 비우고 다 보이게 줄인다 (웹의 상세 사진과 같다)
class DetailPhoto extends StatelessWidget {
  const DetailPhoto({super.key, required this.url});

  final String url;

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

// AI가 음식이 아니라고 본 사진(JM-80)은 운영자가 올리기 전까지 사진 대신 이 안내를 보여 준다 (웹과 같은 글)
class HeldPhoto extends StatelessWidget {
  const HeldPhoto({
    super.key,
    required this.fontSize,
    required this.padding,
    required this.background,
    this.topPadding,
  });

  final double fontSize;
  final double padding;
  final Color background;
  // 위쪽만 더 띄울 때. 피드 카드는 사진 위의 올린 때 띠가 안내 글을 가리지 않게 띠 아래에서 시작한다 (JM-124). 주지 않으면 padding과 같다
  final double? topPadding;

  @override
  Widget build(BuildContext context) {
    return Container(
      color: background,
      padding: EdgeInsets.fromLTRB(
        padding,
        topPadding ?? padding,
        padding,
        padding,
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
