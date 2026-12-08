# 웹 글쓰기에 손으로 만든 확정 방식이나 동의 값을 보내면, 영어 문구가 나오거나 문구 없이 돌아옴

- **종류**: 찾은 문제 (PR 전 검토, 전부터 있던 것)
- **발견**: 2026-12-08, JM-130 PR 전 검토(서버의 웹과 같음과 테스트). 앱의 글 올리기 API에 같은 값을 보낼 때의 문구를 정하다가 웹과 견줘 찾았다
- **상태**: 할 일 (작음)
- **영향**: 화면의 라디오 단추와 체크 칸으로는 보낼 수 없는 값이라, 손으로 만든 요청만 걸린다. 저장은 되지 않는다 (검사에 걸려 글쓰기 화면으로 돌아간다)

## 현상

| 보낸 값 | 앱 API (JM-130) | 웹 글쓰기 `POST /posts` |
|---|---|---|
| `confirmMode=user` 같은 모르는 값 | 400, 그 칸에 "보낼 수 있는 값이 아니에요." | 확정 방식 라디오 아래에 Spring의 영어 문장 (서버 안의 클래스 이름 `backend.analysis.model.entity.ConfirmMode`와 보낸 값이 들어 있다) |
| `locationConsent=maybe` 같은 true, false가 아닌 값 | 400, 그 칸에 같은 문구 | 문구 없이 글쓰기 화면으로 돌아온다 (동의 칸에 문구 자리가 없다) |

웹 쪽은 검토가 코드(`posts/new.jsp`, `PostControllerTest`)로 본 것이고, 화면으로는 아직 보지 않았다. `PostControllerTest`는 오류가 있는지만 보고 문구는 보지 않는다.

## 원인

- 값을 칸의 모양(정해진 이름, true와 false)으로 바꾸지 못한 오류(`typeMismatch`)의 문구를 서버가 정해 두지 않아 Spring의 기본 문장이 나온다. 앱 API는 이번에 그 문구를 바꿔 내보낸다(`FieldErrorResponse.BINDING_FAILURE_MESSAGE`)
- 웹 글쓰기 화면에 동의 칸의 오류를 보이는 자리(`form:errors path="locationConsent"`)가 없다

## 앞으로 해결해 나갈 것

1. `messages.properties`에 `typeMismatch=보낼 수 있는 값이 아니에요.`를 두어 웹의 모든 폼이 같은 문구를 쓰게 한다 (JSP의 `form:errors`가 이 문구를 읽는다). 모든 웹 폼의 같은 오류 문구가 바뀌므로 다른 폼도 함께 본다
2. 글쓰기 화면의 동의 칸 아래에 `form:errors path="locationConsent"`를 둔다
3. 기준: `PostControllerTest`가 두 값의 문구를 화면에서 본다 (영어 문장과 클래스 이름이 없다)

웹 일이라 윈도우 PC의 웹 일정에서 한다.

## 재는 법

- 로컬 서버에 `curl -F confirmMode=user ...`나 `-F locationConsent=maybe`로 웹 글쓰기를 보내고 돌아온 화면의 문구를 본다
