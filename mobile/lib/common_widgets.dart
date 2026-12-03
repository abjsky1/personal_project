import 'package:material_ui/material_ui.dart';

import 'styles.dart';

//  [함께 쓰는 위젯] 피드와 글 상세가 함께 쓰는 화면 조각: 사진, 가린 사진의 안내, 꼬리표, 안내 글, 안내 화면 (JM-90)

//  [단어 가운데 줄바꿈 막기] 한국어 글이 단어 가운데에서 줄이 바뀌지 않게, 글자 사이에 "여기서 줄을 바꾸지 말라"는 보이지 않는 글자(U+2060)를 넣는다
//  웹의 word-break: keep-all과 같은 일이다. 좁은 칸에 들어가는 가린 사진의 안내에 쓴다 (웹도 이 안내에만 keep-all을 쓴다)
//  [새 문법] .map(...).join(' ') : 목록의 값마다 함수를 부르고, 그 결과를 사이에 ' '를 넣어 한 글자로 잇는다
String keepWords(String text) {
  return text.split(' ').map((word) => word.split('').join('⁠')).join(' ');
}

//  [카드 사진] 정사각형 칸을 채우도록 잘라 보여 준다 (웹의 object-fit: cover). 받는 동안과 받지 못했을 때는 회색 바탕만 남는다
//  [새 문법] StatelessWidget : 스스로 바뀌는 값이 없는 화면 조각(위젯). build가 그릴 것을 돌려준다
class CardPhoto extends StatelessWidget {
  //  [새 문법] const 생성자 : 값이 바뀌지 않는 위젯이라, 같은 값이면 한 번 만든 것을 다시 쓸 수 있다
  //  [새 문법] super.key : 받은 key를 부모 클래스(StatelessWidget)의 생성자로 넘긴다. 플러터가 위젯을 구별할 때 쓴다
  //  [새 문법] {required this.url} : 이름을 붙여 넘기는 매개변수. required는 꼭 넘겨야 하고, this.url은 받은 값을 같은 이름의 칸에 바로 넣는다
  const CardPhoto({super.key, required this.url});

  final String url;

  //  [새 문법] @override : 부모 클래스의 메서드를 다시 쓴다는 표시 (자바의 @Override와 같다)
  //  [새 문법] BuildContext : 위젯 트리(위젯이 서로를 품는 나무 모양 구조)에서 이 위젯의 자리. 위쪽에 있는 화면 크기나 테마를 찾을 때 쓴다
  @override
  Widget build(BuildContext context) {
    return ColoredBox(
      color: AppColors.photoBack,
      child: Image.network(
        url,
        fit: BoxFit.cover,
        //  받지 못한 사진(끊긴 연결 등)은 회색 바탕만 남긴다
        errorBuilder: (context, error, stackTrace) => const SizedBox.expand(),
      ),
    );
  }
}

//  [상세 사진] 화면 폭에 맞추고, 높이는 화면의 80%까지. 더 긴 사진은 양옆을 비우고 다 보이게 줄인다 (웹의 상세 사진과 같다)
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
            //  사진이 오기 전에는 4:3 회색 칸을 둔다. 사진이 오면서 아래 글이 갑자기 밀리는 것을 줄인다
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

//  [가린 사진] AI가 음식이 아니라고 본 사진(JM-80)은 운영자가 올리기 전까지 사진 대신 이 안내를 보여 준다 (웹과 같은 글)
class HeldPhoto extends StatelessWidget {
  const HeldPhoto({
    super.key,
    required this.fontSize,
    required this.padding,
    required this.background,
  });

  final double fontSize;
  final double padding;
  final Color background;

  @override
  Widget build(BuildContext context) {
    return Container(
      color: background,
      padding: EdgeInsets.all(padding),
      alignment: Alignment.center,
      child: Text(
        keepWords('관리자가 사진을 검토 중입니다'),
        textAlign: TextAlign.center,
        style: TextStyle(fontSize: fontSize, color: AppColors.gray),
      ),
    );
  }
}

//  [꼬리표] 값이 누구의 것인지 보여 주는 작은 딱지 (웹의 .tag): AI(회색), REAL(초록), 확정 전(노랑)
class Tag extends StatelessWidget {
  //  [새 문법] Tag.ai() : 이름 붙은 생성자. 클래스 하나에 생성자를 여러 개 두고 이름으로 고른다
  //  [새 문법] : text = 'AI', ... : 생성자의 본문보다 먼저 칸을 채우는 자리 (초기화 목록). final 칸은 여기서 채운다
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

//  [안내 글] 회색의 작은 글 (웹의 .hint)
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

//  [안내 화면] 화면 가운데에 안내 글, 다시 받을 수 있으면 그 아래에 [다시 시도] 단추
class MessageView extends StatelessWidget {
  const MessageView({super.key, required this.text, this.onRetry});

  final String text;
  //  누르면 다시 받는 함수. null이면 단추를 그리지 않는다
  //  [새 문법] VoidCallback? : 값을 받지도 돌려주지도 않는 함수의 타입. ?가 붙어서 null일 수도 있다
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
            //  [새 문법] 목록 안의 if : 조건이 맞을 때만 이 위젯을 목록에 넣는다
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
