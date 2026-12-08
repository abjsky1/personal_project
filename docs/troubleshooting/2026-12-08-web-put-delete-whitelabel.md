# 웹 주소에 PUT이나 DELETE를 보내면, 찍먹의 오류 화면 대신 Spring의 기본 오류 화면이 나옴

- **종류**: 찾은 문제 (배포 뒤 확인, 전부터 있던 것)
- **발견**: 2026-12-08, JM-130(앱의 사진 올리기) 배포 뒤 운영 확인. 앱 API 주소의 405가 JSON으로 바뀐 것을 본 뒤, 웹 주소에 같은 방식을 보내 견줬다
- **상태**: 할 일 (작음)
- **영향**: 브라우저의 form과 찍먹의 화면은 PUT, DELETE를 보내지 않아 손으로 만든 요청만 걸린다. 답은 405 그대로이고 저장되거나 바뀌는 것은 없다. 다만 찍먹의 오류 화면(돌아갈 링크, traceId) 대신 영어로 된 기본 화면이 나온다. 서버가 Spring Boot라는 것이 보이지만 저장소가 공개라 새로 알려지는 것은 없고, 오류의 자세한 내용(스택, 클래스 이름)은 나오지 않는다

## 현상 (숫자)

운영, 12-08 17:31, 봇 이름표 (원본은 기록 저장소의 `update_picture/JM-130/after-api-check.log` 끝)

| 요청 | 답 | 화면 |
|---|---|---|
| `POST /notice` | 405, `text/html`, 5,128바이트 | 찍먹의 오류 화면 ("문제가 생겼어요 - 찍먹") |
| `PUT /notice` | 405, `text/html`, 284바이트 | Spring Boot의 기본 오류 화면 (Whitelabel Error Page, "type=Method Not Allowed, status=405") |
| `DELETE /notice` | 405, `text/html`, 284바이트 | 같은 기본 화면 |

배포 전에는 보지 않았지만, 웹 주소의 오류를 화면으로 그리는 처리(`PageExceptionHandler`의 화면 쪽)는 JM-130에서 바뀌지 않았다. 앱 API 주소(`/api/...`)는 같은 방식에 405 JSON이다 (JM-130).

## 원인 (코드로 본 추정, 로컬에서 재현 전)

- `PageExceptionHandler`는 웹 주소의 405를 찍먹의 오류 화면(`common/error.jsp`)으로 넘긴다(forward). 넘겨도 요청의 방식은 PUT, DELETE 그대로다
- JSP는 GET, POST, HEAD가 아닌 요청을 받지 않는다 (JSP 2.3부터의 규칙이라 Tomcat이 만든 JSP 코드가 405로 돌려보낸다). 오류를 보이려고 넘어온 요청(`ERROR` dispatch)만 예외다
- 돌려보낸 405는 Spring Boot의 `/error`로 가고, 그곳에는 찍먹의 화면이 없어 기본 화면(Whitelabel)이 나온다. POST는 JSP가 받아서 찍먹의 화면이 나온다

## 앞으로 해결해 나갈 것

1. 먼저 로컬 서버에서 재현하고 원인을 확인한다 (아래 재는 법)
2. Spring Boot의 `/error`도 찍먹의 오류 화면을 쓰게 한다 (예: `ErrorViewResolver`로 `common/error`를 고른다). `/error`로 넘어온 요청은 `ERROR` dispatch라 JSP가 어느 방식이든 받는다. 이 경우 말고도 기본 화면이 나오던 곳이 함께 바뀐다
3. 기준: 로컬 서버에서 웹 주소에 `PUT`, `DELETE`, `PATCH`를 보내면 405와 찍먹의 오류 화면 ("Whitelabel"이 없다). JSP를 실제로 그려야 보이는 것이라 MockMvc 테스트로는 볼 수 없어, 실제 서버를 띄우는 테스트나 배포 뒤 확인으로 본다

웹 일이라 윈도우 PC의 웹 일정에서 한다.

## 재는 법

- 로컬 서버(`./gradlew bootRun`)에 `curl -s -o /dev/null -w '%{http_code} %{size_download}\n' -X PUT http://localhost:8080/notice` (DELETE, PATCH도). 고치기 전 405와 284바이트, 고친 뒤 405와 찍먹의 오류 화면 크기
- 운영은 같은 요청을 봇 이름표(`-A 'jjikmuk-dev-bot (...)'`)로 보낸다
