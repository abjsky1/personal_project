package backend.post.model.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;

// 앱의 칼로리 확정에서 보내는 값 (POST /api/posts/{id}/confirm, JM-135, 고쳐 쓰는 AI JM-74)
// 예: {"password":"1234","foods":[{"pick":"0","amount":"300"},{"pick":"typed","amount":"100","name":"마라샹궈"},{"pick":"-1"}]}
// foods: 확정 칸의 줄마다 하나씩. 글 상세의 analysis.confirmRows와 같은 순서, 같은 수다 (웹 폼의 pick, amount, name 칸과 같다)
//   pick: 고른 후보의 value ("0" = AI의 첫 답), "typed" = 후보에 없어서 직접 적기, "-1" = 이 음식 아님 (빼기)
//   amount: 양(g). 웹 폼처럼 글자로 받는다. 비우거나 잘못 적어도 확정 칸의 문구(400 INVALID_CONFIRMATION)로 알린다
//   name: 직접 적은 이름 (pick이 typed일 때만 본다)
// 값의 검사(양 1 ~ 5,000g, 이름 30자, 음식 하나 이상, 합계, 줄 수)는 웹과 같은 FoodAnalysisService.confirm이 한다
// foods 칸이 없거나 foods에 빈 줄(null)이 있으면 400 INVALID_REQUEST. 빈 비밀번호는 웹처럼 틀린 비밀번호(403)다
// password는 로그인하지 않았을 때만 있어야 한다 (없으면 400 INVALID_REQUEST, PostEditApiController). 앱에 로그인한 회원의 자기 글은 빼도 된다 (JM-136)
// List<@NotNull Food>: 목록 안의 줄 하나하나도 검사한다 (빈 줄을 꺼내다 500이 되지 않게)
public record AppPostConfirmForm(String password , @NotNull List<@NotNull Food> foods) {

    // 확정 칸의 한 줄
    public record Food(String pick , String amount , String name) {
    }

    // 웹 폼이 보내는 것과 같은 세 목록으로 바꾼다 (줄마다 하나씩, 같은 순서). 빠진 값은 웹 폼의 빈 칸처럼 빈 글자로 둔다
    public List<String> picks(){
        return foods.stream().map(food -> textOf(food.pick())).toList();
    }

    public List<String> amounts(){
        return foods.stream().map(food -> textOf(food.amount())).toList();
    }

    public List<String> names(){
        return foods.stream().map(food -> textOf(food.name())).toList();
    }

    private static String textOf(String value){
        return value == null ? "" : value;
    }
}
