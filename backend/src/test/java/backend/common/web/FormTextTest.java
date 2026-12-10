package backend.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

// 보이는 글자 규칙(FormText.VISIBLE)과 줄바꿈 맞추기(FormText.oneCharLineBreaks)를 검사한다 (JM-139)
// @Pattern은 칸 전체가 맞는지(matches) 보므로 여기서도 matches로 본다
// 보이지 않는 글자는 코드에서 알아볼 수 있게 유니코드 이스케이프(역슬래시, u, 16진수 네 자리)로 쓴다
class FormTextTest {

    private static final Pattern VISIBLE = Pattern.compile(FormText.VISIBLE);

    @Test
    void 보이지_않는_글자만_있으면_맞지_않는다(){
        String[] invisible = {
                "", " ", "\t\n",
                "\u200b\u200b", // 폭 없는 빈칸
                "\u00a0", "\u3000", "\u2007", // 줄이 안 바뀌는 빈칸, 전각 빈칸, 숫자 폭 빈칸
                "\u3164", "\u115f\u1160", "\uffa0", // 한글 채움 글자
                "\u2800", // 점자 빈칸
                new String(Character.toChars(0x16FE4)), // 거란 소자 채움 글자 (두 칸 글자)
                "\ufeff", "\u00ad", "\u2060", "\u202e", // 서식 글자 (바이트 순서 표시, 줄 나눔 표시, 단어 잇기, 방향 바꾸기)
                "\ufe0f", "\u034f", // 홀로는 보이지 않는 글자 (글자 모양 고르개, 글자 잇기)
                new String(Character.toChars(0xE0100)), // 글자 모양 고르개 (두 칸 글자)
                "\u2065", "\ufff0", "\ufff8", // 유니코드가 보이지 않게 그리라고 정해 둔 자리 가운데 아직 글자가 없는 곳
                new String(Character.toChars(0xE0000)), new String(Character.toChars(0xE0FFF)), // 같은 자리 (두 칸 글자)
                "\u200b \u3164\u00a0\n\u2800" // 섞인 것
        };
        assertThat(invisible).noneMatch(text -> VISIBLE.matcher(text).matches());
    }

    @Test
    void 보이는_글자가_하나라도_있으면_맞는다(){
        String[] visible = {
                "가", "a", "!", " 가 ", "\u200b가\u200b", "첫 줄\n\n셋째 줄",
                "❤\ufe0f", // 빨간 하트 이모지 (글자와 모양 고르개)
                new String(Character.toChars(0x1F600)), // 웃는 얼굴 이모지 (두 칸 글자)
                new String(Character.toChars(0x1FAE0)) // 녹는 얼굴 이모지: 자바 17이 아직 모르는 새 글자도 보이는 글자로 본다
        };
        assertThat(visible).allMatch(text -> VISIBLE.matcher(text).matches());
    }

    @Test
    void 줄바꿈은_CR_LF와_CR을_LF_한_글자로_맞춘다(){
        assertThat(FormText.oneCharLineBreaks("가\r\n나\r다\n라")).isEqualTo("가\n나\n다\n라");
        assertThat(FormText.oneCharLineBreaks("\r\r\n")).isEqualTo("\n\n");
        // 브라우저 칸(maxlength 500)에 다 들어가는 글자 490과 줄바꿈 10: 폼은 510자로 보내고, 맞추면 500자
        assertThat(FormText.oneCharLineBreaks(("a".repeat(49) + "\r\n").repeat(10))).hasSize(500);
        assertThat(FormText.oneCharLineBreaks("줄바꿈 없음")).isEqualTo("줄바꿈 없음");
        assertThat(FormText.oneCharLineBreaks(null)).isNull();
    }
}
