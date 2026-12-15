package backend.member.model.dto;

// 앱의 계정 탭 (GET /api/me/account, POST /api/me/account/nickname, JM-154)
// 예: {"nickname":"찍먹러","nextNickname":"12월 8일 18:41","notice":"닉네임을 바꿨어요. 다음에는 하루 뒤에 바꿀 수 있어요."}
// nickname: 지금 닉네임 (닉네임 칸에 넣는다)
// nextNickname: 다음에 닉네임을 바꿀 수 있는 때. 웹 계정 화면과 같은 글자이고 ("12월 8일 18:41부터 다시 바꿀 수 있어요."), 지금 바꿀 수 있으면 null
// notice: 바꾼 뒤의 알림 (웹 계정 화면 맨 위의 알림과 같은 문구). 계정 탭을 열 때는 null
// 아이디, 이메일, 휴대폰 번호는 보내지 않는다: 앱이 아직 쓰지 않는 값을 보내지 않는다 (기획서 19.2, AppMe와 같다)
public record AppAccount(String nickname , String nextNickname , String notice) {
}
