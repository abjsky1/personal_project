package backend.member.model.dto;

// 앱의 아이디 찾기의 답 (POST /api/find/id, JM-155). 예: {"email":"jjikmuk@example.com"}
// email: 넣은 이메일에서 앞뒤 빈칸만 뗀 값 (웹의 "...로 메일을 보냈어요."와 같다). 가입한 이메일이든 아니든 같은 답이다
public record AppMailSent(String email) {
}
