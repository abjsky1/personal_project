package backend.post.controller;

import java.util.List;
import java.util.Set;

import org.springframework.validation.BindingResult;
import org.springframework.web.multipart.MultipartFile;

import backend.common.error.BusinessException;
import backend.common.error.ErrorCode;
import backend.post.model.entity.PostPhoto;

// 글쓰기의 사진 칸(image) 검사. 웹 글쓰기 폼(PostController.create)과 앱의 글 올리기 API(PostApiController.create)가 함께 쓴다 (JM-130)
// 사진을 골랐는지와, 사진 검사(ImageProcessor)에 걸린 이유를 사진 칸의 문구로 단다.
// 웹은 이 문구를 글쓰기 화면의 사진 칸 아래에, 앱은 400 응답의 칸마다의 문구(fieldErrors)로 받아 사진 칸 아래에 보여 준다
// → 검사와 문구를 여기 한곳에서만 정해, 웹과 앱이 늘 같다
// final class와 private 생성자: 이어 받거나 new로 만들지 않고, static 메서드만 부르는 도구 모음이라는 표시
final class PostImageField {

    // 칸 이름 (PostCreateForm의 image)
    static final String FIELD = "image";

    // 사진 검사에 걸린 이유 가운데 사진 칸에 보여 줄 것: 진짜 사진이 아님, 해상도가 너무 큼, 펼치면 너무 큼
    // 그 밖의 오류(횟수 제한 등)는 칸의 문구가 아니라 그대로 던져서 오류 화면이나 오류 JSON이 된다
    private static final Set<ErrorCode> IMAGE_ERRORS = Set.of(
            ErrorCode.INVALID_IMAGE , ErrorCode.IMAGE_TOO_LARGE , ErrorCode.IMAGE_DECODED_TOO_LARGE);

    private PostImageField(){
    }

    // 사진을 고르지 않았거나 너무 많이 골랐으면 사진 칸에 문구를 단다.
    // 사진을 골랐는지는 @NotBlank 같은 규칙으로 검사하기 어려워서 직접 본다.
    // 사진 형식(진짜 JPEG, PNG인지)은 파일 내용을 봐야 알 수 있어서 ImageProcessor가 본다.
    // photos: 고른 사진들 (빈 파일을 뺀 것, PostCreateForm.photos). 한 글에 4장까지 (JM-56, PostPhoto.MAX_PER_POST)
    static void rejectIfMissing(List<MultipartFile> photos , BindingResult bindingResult){
        if(photos.isEmpty()){
            // rejectValue(칸 이름, 에러 종류, 메시지): 그 칸 아래에 보여 줄 메시지를 추가한다.
            bindingResult.rejectValue(FIELD , "required" , "사진을 골라 주세요.");
        }
        else if(photos.size() > PostPhoto.MAX_PER_POST){
            bindingResult.rejectValue(FIELD , "tooMany" , "사진은 " + PostPhoto.MAX_PER_POST + "장까지 올릴 수 있어요.");
        }
    }

    // 사진 검사에 걸린 예외면 사진 칸에 그 문구를 달고 true를 돌려준다.
    // 다른 예외면 아무것도 하지 않고 false (부르는 쪽이 그 예외를 다시 던진다)
    static boolean reject(BusinessException e , BindingResult bindingResult){
        ErrorCode code = e.getErrorCode();
        if(!IMAGE_ERRORS.contains(code)){
            return false;
        }
        bindingResult.rejectValue(FIELD , code.name() , code.getMessage());
        return true;
    }
}
