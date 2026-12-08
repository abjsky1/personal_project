# 앱의 댓글 쓰기와 좋아요 API는 Accept에 JSON이 없으면, 저장한 뒤에 406으로 답함

- **종류**: 찾은 문제 (PR 전 검토)
- **발견**: 2026-12-08, JM-130 PR 전 검토(서버의 웹과 같음과 테스트). 새 글 올리기 API에서 찾아 그 API는 머지 전에 고쳤고([빈틈 ③](2026-12-08-app-upload-gaps-before-merge.md)), 같은 모양의 앞선 API 둘에 남은 것을 적는다
- **상태**: 할 일 (작음)
- **영향**: 지금은 없다. 앱은 모든 요청에 `Accept: application/json`을 싣고, 웹 상세의 좋아요 단추(`fetch`)는 아무 형식이나 받는다(`*/*`). Accept를 `text/html`처럼 JSON 없이 보내는 손으로 만든 요청만 걸린다. 그런 요청이 406을 보고 다시 보내면 댓글이 둘 달리거나 좋아요가 두 번 오른다

## 현상

| API | 고치기 전 동작 (Accept: text/html) |
|---|---|
| `POST /api/posts` (글 올리기, JM-130) | 글을 저장하고 분석을 시작한 뒤 406 → 머지 전에 고침 (201 JSON) |
| `POST /api/posts/{id}/comments`, `.../replies` (JM-129) | 댓글을 저장한 뒤 406 (검토가 코드로 본 것, 아직 재지 않음) |
| `POST /api/posts/{id}/like` (JM-59) | 좋아요를 올린 뒤 406 (검토가 코드로 본 것, 아직 재지 않음) |

오류 응답(400, 404, 413, 429, 500)은 `ApiExceptionHandler`와 `FieldErrorResponse`가 형식을 JSON으로 정해 두어 걸리지 않는다. 지우기(204)는 본문이 없어 걸리지 않는다.

## 원인

- 성공의 답이 형식을 정하지 않으면, Spring은 Controller가 일을 다 한 뒤 답을 쓸 때 요청의 Accept를 보고 형식을 고른다. JSON밖에 쓸 수 없는데 Accept에 JSON이 없으면 그때 406(`HttpMediaTypeNotAcceptableException`)이 된다. 저장은 이미 끝났다

## 앞으로 해결해 나갈 것

1. 댓글 쓰기의 201(`CommentApiController`, 댓글과 답글)과 좋아요의 200(`PostLikeApiController`)에 글 올리기처럼 `contentType(APPLICATION_JSON)`을 정한다. 기준: `Accept: text/html` 테스트가 201, 200 JSON이고 댓글과 좋아요가 하나씩만 는다
2. 또는 `/api/**` 전체에서 답을 늘 JSON으로 하는 설정 하나로 바꾼다. 주소마다 빠뜨리는 일이 없지만 모든 앱 API에 걸려서 따로 검토한다

다음에 이 API들을 고치는 조각(메모 수정, 글 삭제, 칼로리 확정)에서 함께 한다.

## 재는 법

- MockMvc 테스트에서 `accept(MediaType.TEXT_HTML)`로 보내고 상태와 저장 수를 본다 (`PostCreateApiTest`의 `JSON을_받지_않는다고_한_요청도_올린_글의_번호를_JSON으로_받는다`와 같은 모양)
