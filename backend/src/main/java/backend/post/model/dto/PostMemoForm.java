package backend.post.model.dto;

import backend.common.web.FormText;
import jakarta.validation.constraints.Size;

// 글 상세의 "메모 수정" 칸에서 보낸 값을 받는 클래스 (JM-53, 지인 피드백 7번)
// 고칠 수 있는 것은 메모뿐이라 칸이 둘이다: 새 메모와, 글을 올릴 때 넣은 비밀번호.
// 회원의 글(JM-115)은 비밀번호 칸이 없다. 그래서 비밀번호가 비었는지는 여기가 아니라 Controller가 본다 (로그인하지 않았을 때만)
// 앱의 메모 수정 API(JM-135)도 이 클래스로 JSON을 받는다. 앱도 로그인하지 않았을 때만 비밀번호가 있어야 한다 (JM-136, PostEditApiController)
// 검사 규칙을 적는 방식은 글쓰기의 PostCreateForm과 같다. 걸리면 상세 화면으로 돌아가 메모 수정 칸 아래에 메시지를 보여 준다.
public class PostMemoForm {

    // 비밀번호가 비었을 때의 문구. 웹의 메모 수정(로그인하지 않았을 때)과 앱의 메모 수정 API(JM-135)가 함께 쓴다
    public static final String PASSWORD_REQUIRED = "비밀번호를 입력해 주세요.";

    // 글을 올릴 때와 같은 규칙(300자). 비워서 보내면 메모를 지운다.
    @Size(max = 300 , message = "메모는 300자까지 쓸 수 있어요.")
    private String memo;

    // 맞는 비밀번호인지는 Service가 저장된 해시와 비교해서 확인한다.
    private String password;

    public String getMemo(){
        return memo;
    }

    // 웹 폼의 줄바꿈(CR LF)을 앱과 같은 LF 한 글자로 맞춘 뒤 300자를 센다 (JM-139, FormText.oneCharLineBreaks)
    public void setMemo(String memo){
        this.memo = FormText.oneCharLineBreaks(memo);
    }

    public String getPassword(){
        return password;
    }

    public void setPassword(String password){
        this.password = password;
    }
}
