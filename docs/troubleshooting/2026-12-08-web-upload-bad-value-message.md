# 웹 글쓰기에 손으로 만든 확정 방식이나 동의 값을 보내면, 영어 문구가 나오거나 문구 없이 돌아옴

- **종류**: 찾은 문제 (PR 전 검토, 전부터 있던 것)
- **발견**: 2026-12-08, JM-130 PR 전 검토(서버의 웹과 같음과 테스트). 앱의 글 올리기 API에 같은 값을 보낼 때의 문구를 정하다가 웹과 견줘 찾았다
- **상태**: 해결 (JM-138, PR #132, 배포 전). 아래 "해결"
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

웹 일이라 윈도우 PC의 웹 일정에서 한다. → JM-138에서 1번과 2번을 했고, 3번은 실제 서버 테스트로 본다 (아래)

## 해결 (2026-12-10, JM-138)

- `messages.properties`를 새로 두고 `typeMismatch=보낼 수 있는 값이 아니에요.`를 적었다 (앱 API와 같은 문구). Spring Boot는 이 파일이 있으면 문구 목록으로 읽고, JSP의 `form:errors`는 칸의 오류 문구를 이 목록에서 먼저 찾는다. 검사 규칙에 문장을 적어 둔 오류(`@NotBlank(message = ...)` 등)는 목록에 그 이름이 없어 전과 같다
- 글쓰기 화면의 동의 칸 아래와, 회원의 글쓰기 화면의 공개 범위 칸 아래에 `form:errors`를 두었다 (공개 범위도 문구 자리가 없어 아무 말 없이 돌아왔다)

| 웹 글쓰기 `POST /posts` (로컬 서버, 진짜 사진과 함께) | 고치기 전 (12-10 09:56) | 고친 뒤 (10:20) |
|---|---|---|
| 확정 방식 `user` | 200, 칸 아래에 Spring의 영어 문장 (클래스 이름 `backend.analysis.model.entity.ConfirmMode`와 보낸 값) | 200, 칸 아래에 "보낼 수 있는 값이 아니에요." |
| 동의 `maybe` | 200, 문구 없음 | 200, 동의 칸 아래에 같은 문구 |
| 공개 범위 `SECRET` (회원, 테스트로 봄) | 문구 없음 | 공개 범위 칸 아래에 같은 문구 |
| 공개 범위 (비회원) | 200, 문구 없음 | 같다 (남김, 아래) |

- 남긴 것 (모두 화면의 칸으로는 보낼 수 없는 값이고 저장되지 않는다)
  - 비회원 화면에는 공개 범위 칸이 없어서, 비회원이 손으로 보낸 공개 범위는 문구 없이 글쓰기 화면이 다시 나온다
  - 다른 웹 폼 (코드로 봄): 몸 정보와 체성분 화면의 동의 칸(`consent`)은 문구 자리가 있어서, 같은 손으로 만든 값에 나오던 영어 문장이 같은 한국어 문구로 바뀐다 (화면으로는 보지 않음). 새 비밀번호 화면의 로그인 유지(`keep`)와 체성분의 "이대로 저장"(`accept`)은 문구 자리가 없어 전처럼 문구 없이 같은 화면이 다시 나온다. 로그인 화면의 로그인 유지는 칸 검사 결과를 받지 않는 폼이라 400 화면이다
- 테스트: `BrokenRequestValueTest`의 `웹_글쓰기에_손으로_만든_값을_보내면_그_칸_아래에_한국어_문구가_나온다`와 `회원의_글쓰기에_모르는_공개_범위를_보내면_공개_범위_칸_아래에_한국어_문구가_나온다`. 실제 Tomcat이 JSP를 그려야 문구가 보여서, MockMvc인 `PostControllerTest` 대신 여기서 본다 (3번의 기준을 바꿈). 둘 다 고치기 전의 화면과 문구 목록에서 실패했다
- 원본: 기록 저장소 `update_picture/JM-138/`의 `before-numbers.txt`, `draft1-numbers.txt`, `before-fix-tests-messages.txt`, 사진 `before-upload-mode-*`, `before-upload-consent-*`, `draft1-upload-*`

## 재는 법

- 로컬 서버에 `curl -F confirmMode=user ...`나 `-F locationConsent=maybe`로 웹 글쓰기를 보내고 돌아온 화면의 문구를 본다
