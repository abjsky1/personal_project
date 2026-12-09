package backend.member.model.dto;

// 앱의 내 정보 (GET /api/me, JM-136). 지금은 닉네임 하나다 (앱의 마이페이지에 보인다. 웹에서 바꾸면 바뀐 닉네임)
// 아이디와 이메일은 보내지 않는다: 앱이 아직 쓰지 않는 값을 보내지 않는다 (기획서 19.2)
public record AppMe(String nickname) {
}
