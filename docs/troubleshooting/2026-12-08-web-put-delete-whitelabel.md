# 웹 주소에 PUT이나 DELETE를 보내면, 찍먹의 오류 화면 대신 Spring의 기본 오류 화면이 나옴

- **종류**: 찾은 문제 (배포 뒤 확인, 전부터 있던 것)
- **발견**: 2026-12-08, JM-130(앱의 사진 올리기) 배포 뒤 운영 확인. 앱 API 주소의 405가 JSON으로 바뀐 것을 본 뒤, 웹 주소에 같은 방식을 보내 견줬다
- **상태**: 해결 (JM-138, PR #132, 12-10 11:44 배포). 아래 "해결"
- **영향**: 브라우저의 form과 찍먹의 화면은 PUT, DELETE를 보내지 않아 손으로 만든 요청만 걸린다. 답은 405 그대로이고 저장되거나 바뀌는 것은 없다. 다만 찍먹의 오류 화면(돌아갈 링크, traceId) 대신 영어로 된 기본 화면이 나온다. 서버가 Spring Boot라는 것이 보이지만 저장소가 공개라 새로 알려지는 것은 없고, 오류의 자세한 내용(스택, 클래스 이름)은 나오지 않는다

## 현상 (숫자)

운영, 12-08 17:31, 봇 이름표 (원본은 기록 저장소의 `update_picture/JM-130/after-api-check.log` 끝)

| 요청 | 답 | 화면 |
|---|---|---|
| `POST /notice` | 405, `text/html`, 5,128바이트 | 찍먹의 오류 화면 ("문제가 생겼어요 - 찍먹") |
| `PUT /notice` | 405, `text/html`, 284바이트 | Spring Boot의 기본 오류 화면 (Whitelabel Error Page, "type=Method Not Allowed, status=405") |
| `DELETE /notice` | 405, `text/html`, 284바이트 | 같은 기본 화면 |

배포 전에는 보지 않았지만, 웹 주소의 오류를 화면으로 그리는 처리(`PageExceptionHandler`의 화면 쪽)는 JM-130에서 바뀌지 않았다. 앱 API 주소(`/api/...`)는 같은 방식에 405 JSON이다 (JM-130).

## 원인 (12-10 로컬에서 재서 확인)

- `PageExceptionHandler`는 웹 주소의 405를 찍먹의 오류 화면(`common/error.jsp`)으로 넘긴다(forward). 넘겨도 요청의 방식은 PUT, DELETE 그대로다
- JSP는 GET, POST, HEAD가 아닌 요청을 받지 않는다 (JSP 2.3부터의 규칙이라 Tomcat이 만든 JSP 코드가 405로 돌려보낸다). 오류를 보이려고 넘어온 요청(`ERROR` dispatch)만 예외다
- 돌려보낸 405는 Spring Boot의 `/error`로 가고, 그곳에는 찍먹의 화면이 없어 기본 화면(Whitelabel)이 나온다. POST는 JSP가 받아서 찍먹의 화면이 나온다

로컬 서버(12-10 09:53, 원본은 기록 저장소의 `update_picture/JM-138/before-numbers.txt`)에서 위 추정대로였고, 더 본 것:

- 웹 주소 다섯(`/notice`, `/`, `/feedback`, `/posts/new`, 없는 주소)에 PUT, DELETE, PATCH를 보낸 15가지(Accept 둘로 30번)가 모두 405다. Accept가 `text/html`이면 기본 화면(284바이트), `*/*`이면 Spring Boot의 기본 JSON(93 ~ 105바이트, `timestamp`, `status`, `error`, `path`)이다
- 없는 주소도 405다: 원래의 404가 JSP의 405로 바뀌었다. 같은 주소의 POST는 404와 찍먹의 화면이다
- 함께 나간 `Allow` 머리글은 JSP가 받는 방식(`GET, HEAD, POST, OPTIONS`)이라 그 주소가 받는 방식이 아니다
- OPTIONS도 JSP가 그리지 않는 방식이라, 없는 주소의 OPTIONS는 404와 빈 본문이었다
- 앱 API 주소(`/api/...`)는 같은 방식에 405 JSON이다 (JM-130)

## 앞으로 해결해 나갈 것

1. 먼저 로컬 서버에서 재현하고 원인을 확인한다 (아래 재는 법)
2. Spring Boot의 `/error`도 찍먹의 오류 화면을 쓰게 한다 (예: `ErrorViewResolver`로 `common/error`를 고른다). `/error`로 넘어온 요청은 `ERROR` dispatch라 JSP가 어느 방식이든 받는다. 이 경우 말고도 기본 화면이 나오던 곳이 함께 바뀐다
3. 기준: 로컬 서버에서 웹 주소에 `PUT`, `DELETE`, `PATCH`를 보내면 405와 찍먹의 오류 화면 ("Whitelabel"이 없다). JSP를 실제로 그려야 보이는 것이라 MockMvc 테스트로는 볼 수 없어, 실제 서버를 띄우는 테스트나 배포 뒤 확인으로 본다

웹 일이라 윈도우 PC의 웹 일정에서 한다. → JM-138에서 1번과 3번을 했고, 2번 대신 다른 방법으로 고쳤다 (아래)

## 해결 (2026-12-10, JM-138)

- `PageExceptionHandler`가 GET, POST, HEAD가 아닌 방식으로 온 웹 주소의 오류를 같은 에러 화면 JSP로 넘기되, 그리는 동안만 요청을 "오류를 보이려고 넘어온 요청(`ERROR` dispatch)"으로 보이게 감싸서 넘긴다 (`AnyMethodErrorView`). JSP는 이런 요청을 방식과 상관없이 그린다. 상태, 문구, traceId는 POST의 오류 화면과 같은 처리에서 나온다
- 2번(`/error`도 찍먹의 화면을 쓰게)은 하지 않았다: `/error`에 닿을 때는 이미 JSP가 405로 바꾼 뒤라 없는 주소의 404가 405로 남고, 찍먹의 문구와 traceId도 `/error` 쪽에서 다시 만들어야 한다

| 로컬 서버 (Accept `text/html`과 `*/*` 모두) | 고치기 전 (12-10 09:53) | 고친 뒤 (10:20) |
|---|---|---|
| `PUT`, `DELETE`, `PATCH` → `/notice`, `/`, `/feedback`, `/posts/new` (Accept 둘로 24번) | 405, 기본 화면(Whitelabel) 284바이트나 기본 JSON 93 ~ 102바이트 | 405, 찍먹의 오류 화면 6,100바이트 ("지원하지 않는 요청 방식입니다."와 traceId) |
| 같은 셋 → 없는 주소 (6번) | 405, 기본 화면이나 기본 JSON 105바이트 | 404, 찍먹의 오류 화면 6,101바이트 ("요청한 주소를 찾을 수 없습니다.") |
| `OPTIONS` → 없는 주소 (Accept `text/html`) | 404, 빈 본문 | 404, 찍먹의 오류 화면 6,101바이트 |
| 같은 주소의 `POST` | 찍먹의 오류 화면 (405, 없는 주소는 404). `/feedback`은 피드백을 받는 주소라 200과 피드백 폼 | 같다 |
| 앱 API 주소(`/api/posts`)의 `PUT`, `DELETE`, `PATCH` | 405 JSON 106바이트 (`Allow: POST, GET`) | 같다 |

- 배포 뒤 운영 (12-10 11:45, 봇 이름표. 배포는 11:44에 끝남): `PUT`, `DELETE`, `PATCH` → `/notice` (Accept 둘로 6번) 모두 405와 찍먹의 오류 화면 5,952바이트 (배포 전 11:38의 `PUT /notice`는 405와 기본 화면 284바이트). 없는 주소 `/no-such-page`는 6번 모두 404와 찍먹의 오류 화면 6,118바이트. `POST /notice`는 전처럼 405와 찍먹의 오류 화면 5,952바이트, 앱 API의 `PUT /api/posts`는 405 JSON 106바이트. 이 405 화면도 `POST`의 405 화면처럼 지문 없는 `/css/app.css`를 부른다 ([찾은 문제](2026-12-10-error-page-plain-css-url.md), 할 일)
- 남긴 것
  - `TRACE`: Tomcat이 앱에 넘기기 전에 막아서, 로컬은 전처럼 405와 기본 화면이다 (앱 API 주소도). 운영은 nginx가 `TRACE`를 스스로 405로 막아 Tomcat까지 오지 않는다 (12-10 10:36 밖에서 확인: `/notice`와 없는 주소 모두 405와 nginx의 150바이트 화면. nginx 설정에 적은 규칙이 아니라 nginx가 원래 받지 않는 방식이다)
  - 웹 주소의 405에 `Allow` 머리글이 없다: 같은 주소의 `POST` 화면과 같다 (화면으로 답할 때는 머리글을 싣지 않는다는 앞선 결정, `PageExceptionHandler.headersOf`). 전에 PUT, DELETE에 나가던 `Allow`는 JSP가 받는 방식이라 맞지도 않았다
  - `OPTIONS`가 있는 주소(`/notice`)는 전처럼 200과 빈 본문, `Allow: GET,HEAD,OPTIONS`다 (Spring의 기본 처리)
- 테스트: `BrokenRequestValueTest`의 `PUT_DELETE_PATCH로_웹_주소를_부르면_찍먹의_에러_화면이고_상태도_맞다` (실제 Tomcat에 소켓으로 보낸다. 세 방식과 두 Accept, 있는 주소와 없는 주소, 없는 주소의 `OPTIONS`). 고치기 전 코드에서는 기본 화면(Whitelabel)으로 실패했다
- 원본: 기록 저장소 `update_picture/JM-138/`의 `before-numbers.txt`, `draft1-numbers.txt`, `before-fix-tests.txt`, 사진 `before-put-notice-*`, `draft1-put-notice-*`, 배포 뒤 `after-numbers.txt`와 사진 `after-put-notice-*`

## 재는 법

- 로컬 서버(`./gradlew bootRun`)에 `curl -s -o /dev/null -w '%{http_code} %{size_download}\n' -X PUT -H 'Accept: text/html' http://localhost:8080/notice` (DELETE, PATCH도). 고치기 전 405와 284바이트, 고친 뒤 405와 찍먹의 오류 화면 크기. Accept를 빼면 curl은 `*/*`를 보내서 고치기 전에는 기본 JSON(99바이트)이다
- 운영은 같은 요청을 봇 이름표(`-A 'jjikmuk-dev-bot (...)'`)로 보낸다
