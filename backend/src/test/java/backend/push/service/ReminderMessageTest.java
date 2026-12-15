package backend.push.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import backend.post.model.entity.Meal;

// 끼니 알림의 글 (JM-120, 기획서 20.8)
class ReminderMessageTest {

    @Test
    void 끼니와_오늘_지금까지의_칼로리와_권장량을_쓴다(){
        ReminderMessage message = ReminderMessage.meal(Meal.LUNCH , false , 1250 , 2500 , "권장" , null);

        assertThat(message.title()).isEqualTo("점심 30분 전이에요");
        assertThat(message.body()).isEqualTo("오늘 지금까지 1,250 kcal / 권장 2,500 kcal");
        assertThat(message.url()).isEqualTo("/posts/new");
        assertThat(message.tag()).isEqualTo("meal-LUNCH");
    }

    @Test
    void 몸_정보가_없으면_칼로리만_쓴다(){
        assertThat(ReminderMessage.meal(Meal.DINNER , false , 0 , null , null , null).body()).isEqualTo("오늘 지금까지 0 kcal");
    }

    @Test
    void 숫자를_숨기면_끼니만_알린다(){
        ReminderMessage message = ReminderMessage.meal(Meal.BREAKFAST , true , 1250 , 2500 , "권장" , null);

        assertThat(message.title()).isEqualTo("아침 30분 전이에요");
        assertThat(message.body()).isEqualTo(ReminderMessage.HIDDEN_BODY).doesNotContain("kcal");
    }

    @Test
    void 시험_알림은_설정_화면으로_돌아온다(){
        ReminderMessage message = ReminderMessage.test(false , 300 , null , null , null);

        assertThat(message.title()).isEqualTo("알림이 이렇게 와요");
        assertThat(message.url()).isEqualTo("/me/account/reminders");
    }
}
