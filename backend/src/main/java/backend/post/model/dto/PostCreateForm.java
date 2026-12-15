package backend.post.model.dto;

import java.util.ArrayList;
import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import backend.analysis.model.entity.ConfirmMode;
import backend.common.web.FormText;
import backend.member.web.MemberNicknames;
import backend.post.model.entity.PostVisibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 글쓰기 화면의 form에서 보낸 값을 받는 클래스
// form의 input name과 필드 이름이 같으면 Spring이 값을 자동으로 채운다. (name="nickname" → nickname 필드)
//
// 필드 위의 @NotBlank, @Size: 값이 규칙에 맞는지 검사하는 규칙 (Bean Validation)
// Controller에서 @Valid를 붙이면 검사가 실행되고, 어긋나면 message의 문장이 화면에 표시된다.
//
// 닉네임과 비밀번호는 비회원만 넣는다 (JM-115). 회원은 로그인한 닉네임으로 올리고 비밀번호가 없다.
// 그래서 두 칸의 규칙은 Guest 묶음(groups)에 두고, 비회원의 글일 때만 Controller가 이 묶음으로 한 번 더 검사한다.
// @Valid만으로는 묶음이 없는 규칙(메모 300자)만 검사한다
public class PostCreateForm {

    // 비회원의 글에만 거는 규칙 묶음의 이름표. 안은 비어 있다 (이름만 쓴다)
    public interface Guest {
    }

    // @NotBlank: null, 빈 문자열, 공백만 있는 값을 거절한다.
    @NotBlank(message = "닉네임을 입력해 주세요." , groups = Guest.class)
    @Size(max = 20 , message = "닉네임은 20자까지 쓸 수 있어요." , groups = Guest.class)
    @Pattern(regexp = MemberNicknames.ALLOWED , message = MemberNicknames.ALLOWED_MESSAGE , groups = Guest.class)
    private String nickname;

    // @Size(min, max): 글자 수 범위. 빈 값("")도 4자 미만이라 여기서 걸린다.
    // 다만 칸이 아예 없는 요청(null)은 @Size를 통과해서, 사진을 S3에 올린 뒤 비밀번호 없이 저장하다 DB 오류(500, ERROR)가 났다 → @NotNull (JM-107)
    @NotNull(message = "비밀번호는 4~20자로 입력해 주세요." , groups = Guest.class)
    @Size(min = 4 , max = 20 , message = "비밀번호는 4~20자로 입력해 주세요." , groups = Guest.class)
    private String password;

    // 공개와 나만 보기 (JM-115). 회원만 고른다. 비회원의 글은 보내도 보지 않고 언제나 공개다. 처음에는 공개가 골라져 있다
    private PostVisibility visibility = PostVisibility.PUBLIC;

    // 끼니와 먹은 날 (JM-51). 회원만 고른다. 비회원의 글은 보내도 보지 않는다
    // 화면이 보낸 글자 그대로 받는다 ("LUNCH", "2026-12-09"): enum이나 날짜로 받으면 손으로 만든 틀린 값에
    // Spring의 영어 문구(클래스 이름이 든)가 칸 아래에 나온다. 맞는지는 Controller가 보고(MealFields) 우리 문구를 단다
    // 글쓰기 화면을 열 때 Controller가 지금 시각으로 미리 채운다 (MealDay.guess)
    private String meal;

    private String eatenOn;

    @Size(max = 300 , message = "메모는 300자까지 쓸 수 있어요.")
    private String memo;

    // MultipartFile: form으로 올린 파일. 파일이 있는지, 형식이 맞는지는 Controller에서 직접 검사한다.
    // 사진 여러 장 (JM-56): 한 글에 4장까지(PostPhoto.MAX_PER_POST). 웹은 사진 칸 하나에서 여러 장을 고르고(multiple), 앱도 앨범에서 4장까지 골라 같은 이름으로 보낸다 (JM-152).
    // 같은 이름(image)의 파일이 여럿 오면 모두, 하나만 오면 한 장짜리 목록으로 Spring이 채운다 → 앱의 글 올리기 API는 그대로 돈다
    private List<MultipartFile> image = new ArrayList<>();

    // 위치, 촬영 시각 제공 동의 (체크박스). 기본값 false = 동의하지 않음
    private boolean locationConsent;

    // 칼로리 확정 방식 (JM-74, 고쳐 쓰는 AI). 화면의 둥근 선택 칸 둘 중 하나가 온다 (AUTO, USER).
    // 기본값은 처음부터 있던 방식(AI가 바로 확정)이다. 고르지 않고 보내도 이 값이 된다.
    private ConfirmMode confirmMode = ConfirmMode.AUTO;

    // 올리기 열쇠 (JM-131, 앱만 보낸다): 앱이 사진을 고른 뒤 처음 [올리기]를 누를 때 만드는 32글자 (0 ~ 9, a ~ f, 128비트의 난수)
    // 답을 받지 못한 올리기를 다시 보낼 때 같은 열쇠가 와서, 서버가 이미 만든 글을 알아본다 (PostService.create)
    // 보내지 않으면(웹 글쓰기, 예전 앱) 예전처럼 올릴 때마다 새 글이다. @Pattern은 값이 없으면(null) 검사하지 않는다
    @Pattern(regexp = "[0-9a-f]{32}" , message = "올리기 열쇠가 올바르지 않아요.")
    private String uploadKey;

    // Spring이 form 값을 채울 때 setter를, JSP가 값을 다시 보여 줄 때 getter를 쓴다.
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

    public String getMemo(){
        return memo;
    }

    // 웹 폼의 줄바꿈(CR LF)을 앱과 같은 LF 한 글자로 맞춘 뒤 300자를 센다 (JM-139, FormText.oneCharLineBreaks)
    public void setMemo(String memo){
        this.memo = FormText.oneCharLineBreaks(memo);
    }

    public List<MultipartFile> getImage(){
        return image;
    }

    public void setImage(List<MultipartFile> image){
        this.image = image;
    }

    // 고른 사진들, 고른 차례대로. 빈 파일은 뺀다: 웹에서 사진을 고르지 않고 보내면 브라우저가 이름 없는 빈 파일 하나를 보낸다
    public List<MultipartFile> photos(){
        if(image == null){
            return List.of();
        }
        return image.stream().filter(file -> file != null && !file.isEmpty()).toList();
    }

    public PostVisibility getVisibility(){
        return visibility;
    }

    public void setVisibility(PostVisibility visibility){
        this.visibility = visibility;
    }

    public String getMeal(){
        return meal;
    }

    public void setMeal(String meal){
        this.meal = meal;
    }

    public String getEatenOn(){
        return eatenOn;
    }

    public void setEatenOn(String eatenOn){
        this.eatenOn = eatenOn;
    }

    public ConfirmMode getConfirmMode(){
        return confirmMode;
    }

    public void setConfirmMode(ConfirmMode confirmMode){
        this.confirmMode = confirmMode;
    }

    public String getUploadKey(){
        return uploadKey;
    }

    public void setUploadKey(String uploadKey){
        this.uploadKey = uploadKey;
    }

    // boolean 필드의 getter는 get 대신 is로 시작하는 것이 자바의 관례다.
    public boolean isLocationConsent(){
        return locationConsent;
    }

    public void setLocationConsent(boolean locationConsent){
        this.locationConsent = locationConsent;
    }
}
