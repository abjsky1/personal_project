package backend.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;

// 칸 검사에 걸린 요청의 오류 응답 (JM-144에서 폼 전체의 문구를 더했다)
// 스프링 없이 BindingResult만 만들어 본다
class FieldErrorResponseTest {

    // 칸 둘짜리 폼 (BindingResult가 칸 이름을 읽을 수 있게 getter를 둔다)
    static class TwoFields {

        private String birthYear;
        private String heightCm;

        public String getBirthYear(){
            return birthYear;
        }

        public String getHeightCm(){
            return heightCm;
        }
    }

    @Test
    void 폼_전체의_문구가_칸의_문구보다_먼저고_칸의_차례는_넣은_차례다(){
        BindingResult bindingResult = new BeanPropertyBindingResult(new TwoFields() , "form");
        bindingResult.rejectValue("heightCm" , "range" , "키는 50 ~ 250 cm로 넣어 주세요.");
        bindingResult.reject("blank" , "몸 정보를 하나 이상 넣어 주세요.");
        bindingResult.rejectValue("birthYear" , "range" , "출생 연도를 다시 확인해 주세요.");

        FieldErrorResponse response = FieldErrorResponse.of(bindingResult);

        assertThat(response.code()).isEqualTo("INVALID_REQUEST");
        assertThat(response.fieldErrors()).extracting(FieldErrorResponse.FieldMessage::field).containsExactly("form" , "heightCm" , "birthYear");
        assertThat(response.fieldErrors().get(0).message()).isEqualTo("몸 정보를 하나 이상 넣어 주세요.");
    }

    @Test
    void 문구_없이_코드만_넣은_폼_전체의_오류는_요청의_기본_문구를_쓴다(){
        BindingResult bindingResult = new BeanPropertyBindingResult(new TwoFields() , "form");
        bindingResult.reject("blank");

        FieldErrorResponse response = FieldErrorResponse.of(bindingResult);

        assertThat(response.fieldErrors()).singleElement().satisfies(error -> {
            assertThat(error.field()).isEqualTo(FieldErrorResponse.FORM);
            assertThat(error.message()).isEqualTo(ErrorCode.INVALID_REQUEST.getMessage());
        });
    }
}
