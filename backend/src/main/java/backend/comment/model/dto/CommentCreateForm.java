package backend.comment.model.dto;

import backend.common.web.FormText;
import backend.member.web.MemberNicknames;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 상세 화면의 댓글 입력 form에서 보낸 값을 받는 클래스 (PostCreateForm과 같은 방식)
// 앱의 댓글 쓰기 API(JM-129)도 같은 세 칸을 JSON으로 받아 이 클래스에 담는다 (같은 검사, 같은 문구)
// 글자 수 규칙은 기획서 5절: 닉네임 20자, 비밀번호 4~20자, 내용 500자
// 로그인한 회원(JM-137)은 닉네임과 비밀번호를 보내지 않는다 (회원의 닉네임으로 단다).
// 그래서 두 칸의 규칙은 Guest 묶음(groups)에 두고, 비회원일 때만 Controller가 이 묶음으로 한 번 더 검사한다 (PostCreateForm과 같다)
public class CommentCreateForm {

    // 비회원만 검사하는 규칙의 묶음 이름 (닉네임과 비밀번호)
    public interface Guest {
    }

    @NotBlank(message = "닉네임을 입력해 주세요." , groups = Guest.class)
    @Size(max = 20 , message = "닉네임은 20자까지 쓸 수 있어요." , groups = Guest.class)
    @Pattern(regexp = MemberNicknames.ALLOWED , message = MemberNicknames.ALLOWED_MESSAGE , groups = Guest.class)
    private String nickname;

    // @Size는 칸이 아예 없는 요청(null)을 통과시켜서, 비밀번호 없이 저장하다 DB 오류(500, ERROR)가 났다 → @NotNull로 막는다 (JM-107)
    @NotNull(message = "비밀번호는 4~20자로 입력해 주세요." , groups = Guest.class)
    @Size(min = 4 , max = 20 , message = "비밀번호는 4~20자로 입력해 주세요." , groups = Guest.class)
    private String password;

    // 보이는 글자가 하나도 없는 댓글(빈칸, 폭 없는 빈칸, 한글 채움 글자만 등)도 "댓글 내용을 입력해 주세요." (JM-139, FormText.VISIBLE)
    // @NotBlank 대신 @NotNull과 @Pattern: 빈칸만 든 댓글에 같은 문구가 두 번 나오지 않게 (피드백의 제목, 내용과 같다)
    // 줄바꿈은 받을 때 LF 한 글자로 맞춘 뒤 500자를 센다 (아래 setContent)
    @NotNull(message = "댓글 내용을 입력해 주세요.")
    @Pattern(regexp = FormText.VISIBLE , message = "댓글 내용을 입력해 주세요.")
    @Size(max = 500 , message = "댓글은 500자까지 쓸 수 있어요.")
    private String content;

    public String getNickname(){
        return nickname;
    }

    public void setNickname(String nickname){
        this.nickname = nickname;
    }

    public String getPassword(){
        return password;
    }

    public void setPassword(String password){
        this.password = password;
    }

    public String getContent(){
        return content;
    }

    // 웹 폼의 줄바꿈(CR LF)을 앱과 같은 LF 한 글자로 맞춘다. 검사(@Size)는 값을 다 받은 뒤에 돌아서 맞춘 글자 수로 센다 (JM-139)
    // 찾은 문제 2026-12-08-web-comment-line-breaks: 크롬 칸에 다 들어간 글자 490과 줄바꿈 10이 서버에서는 510자로 세어져 걸렸다
    public void setContent(String content){
        this.content = FormText.oneCharLineBreaks(content);
    }
}
