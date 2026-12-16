package backend.member.model.dto;

// 앱에 알림 문구 하나만 주는 답 (JM-155: 가입과 비밀번호 찾기의 코드 다시 받기). 예: {"notice":"코드를 다시 보냈어요. 앞에 받은 코드는 쓸 수 없어요."}
public record AppNotice(String notice) {
}
