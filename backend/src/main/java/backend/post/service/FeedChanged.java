package backend.post.service;

// 피드에 보이는 것이 바뀌었다는 알림 (JM-158). FirstPageFeed가 받아서 들고 있던 첫 화면을 버린다
// 알리는 곳: PostService(올리기, 지우기, 공개 바꾸기, 메모, 끼니, 확정, 되돌리기, 사진 올리기)와 AccountService(닉네임 바꾸기)
// 받는 쪽을 직접 부르지 않고 Spring에 알림을 맡기는 이유: FirstPageFeed가 1쪽을 읽으려고 PostService를 쓴다.
// PostService가 거꾸로 FirstPageFeed를 쓰면 둘이 서로를 먼저 필요로 해서 Spring이 둘 다 만들지 못한다
// 담는 값은 없다: 무엇이 바뀌었든 첫 화면을 통째로 버리기 때문
public record FeedChanged() {
}
