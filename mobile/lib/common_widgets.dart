import 'package:material_ui/material_ui.dart';

import 'styles.dart';

// 여러 화면이 함께 쓰는 화면 조각: 사진, 가린 사진의 안내, 꼬리표, 안내 글, 안내 화면 (JM-90), 위 막대의 초록 단추 (JM-134),
// 사진 찍기와 고르기 단추 (JM-149)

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
