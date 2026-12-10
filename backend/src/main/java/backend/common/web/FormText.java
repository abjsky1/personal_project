package backend.common.web;

// 웹 폼과 앱 API가 보낸 글을 받을 때 함께 쓰는 규칙 둘 (JM-139)
// 1. 보이는 글자가 하나라도 있는지 (VISIBLE, @Pattern에 넣는다)
// 2. 줄바꿈을 LF 한 글자로 맞추기 (oneCharLineBreaks, 값을 받는 setter에서 부른다)
public final class FormText {

    // 보이지 않는 글자. 이 글자들로만 된 칸은 화면에서 빈칸처럼 보인다
    // - \p{javaWhitespace}: 자바가 빈칸으로 보는 글자 (Character.isWhitespace: 빈칸, 탭, 줄바꿈, 전각 빈칸 U+3000 등)
    // - \p{Z}: 유니코드의 빈칸 묶음. 위에 더해 줄이 안 바뀌는 빈칸(U+00A0 등)까지
    // - \p{Cc}: 제어 글자, \p{Cf}: 서식 글자 (폭 없는 빈칸 U+200B, U+FEFF, 방향 표시 등)
    // - 채움 글자: 한글 채움 글자(U+3164, U+115F, U+1160, U+FFA0), 점자 빈칸(U+2800), 거란 소자 채움 글자(U+16FE4)
    // - 홀로는 보이지 않는 글자: 글자 잇기(U+034F), 크메르 모음(U+17B4, U+17B5), 몽골 글자 고르개(U+180B ~ U+180F), 글자 모양 고르개(U+FE00 ~ U+FE0F, U+E0100 ~ U+E01EF)
    // - 유니코드가 보이지 않게 그리라고 정해 둔 자리 가운데 아직 글자가 없는 곳까지 (U+2065, U+FFF0 ~ U+FFF8, U+E0000 ~ U+E0FFF):
    //   앞으로 이 자리에 들어올 글자도 보이지 않는다. U+E0100 ~ U+E01EF의 글자 모양 고르개도 이 안에 있다
    // 그 밖에 아직 자바가 모르는 새 글자(새 이모지 등)는 보이는 글자로 둔다: 그런 글자만으로 된 제목을 막지 않게
    private static final String INVISIBLE = "\\p{javaWhitespace}\\p{Z}\\p{Cc}\\p{Cf}"
            + "\\u3164\\u115F\\u1160\\uFFA0\\u2800\\x{16FE4}"
            + "\\u034F\\u17B4\\u17B5\\u180B-\\u180F\\uFE00-\\uFE0F"
            + "\\u2065\\uFFF0-\\uFFF8\\x{E0000}-\\x{E0FFF}";

    // 보이지 않는 글자가 아닌 글자가 하나라도 있어야 맞는 정규식
    // @Pattern은 칸 전체가 맞는지 보므로 앞뒤에 .*를 둔다. (?s): 점(.)이 줄바꿈도 받게 해서 여러 줄의 글도 본다
    // 빈 값("")도 여기에 걸린다. 칸이 아예 없는 요청(null)은 @Pattern이 통과시키므로 @NotNull을 함께 단다 (FeedbackCreateForm)
    // 찾은 문제 2026-12-09-feedback-title-overflow의 2번: 폭 없는 빈칸 둘만 든 피드백 제목이 빈 제목으로 저장됐다
    public static final String VISIBLE = "(?s).*[^" + INVISIBLE + "].*";

    private FormText(){
    }

    // 줄바꿈을 LF(\n) 한 글자로 맞춘다 (찾은 문제 2026-12-08-web-comment-line-breaks)
    // 웹의 폼은 칸의 줄바꿈을 CR LF(\r\n) 두 글자로 보내고(HTML 표준의 폼 보내기), 앱은 LF 한 글자로 보낸다.
    // 브라우저 칸의 maxlength는 줄바꿈을 한 글자로 세어서, 칸에 다 들어간 글이 서버의 글자 수 검사(@Size)에서 줄바꿈 수만큼 길어져 걸렸다
    // (크롬: 글자 490과 줄바꿈 10은 칸에 500자로 들어가는데 "댓글은 500자까지 쓸 수 있어요.").
    // 그래서 검사하기 전, 값을 받는 setter에서 맞춘다. 저장도 웹과 앱이 같은 글자가 된다.
    // CR 하나만 있는 줄바꿈도 LF로 맞춘다 (브라우저가 칸의 값을 맞추는 방식과 같다)
    public static String oneCharLineBreaks(String text){
        if(text == null){
            return null;
        }
        return text.replace("\r\n" , "\n").replace('\r' , '\n');
    }
}
