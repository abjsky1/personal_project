# 요청을 맡을 곳을 고르기 전에 난 오류(405 등)의 화면은 지문 없는 CSS 주소를 불러, 옛 CSS가 브라우저에 1년 동안 남을 수 있음

- **종류**: 찾은 문제 (PR 전 검토, 전부터 있던 것)
- **발견**: 2026-12-10, JM-138(웹의 작은 고침 넷) PR 전 검토. 웹 주소의 PUT, DELETE, PATCH도 찍먹의 오류 화면을 그리게 하면서, 그 화면이 CSS를 어느 주소로 부르는지 봤다
- **상태**: 해결 (JM-139, PR #136, 12-10 16:41 배포). 아래 "해결"
- **영향**: 거의 없다. Spring이 요청을 맡을 곳(Controller나 정적 파일)을 고르기 전에 난 오류의 화면만이다: 받지 않는 방식의 405(`POST /notice` 같은 것, JM-138부터 PUT, DELETE, PATCH도)와 업로드 본문 자체의 오류(한도를 넘는 사진, 끊긴 본문). 화면의 단추와 칸으로는 거의 생기지 않는다 (글쓰기 화면은 10MB가 넘는 사진을 보내기 전에 막는다). 이 화면을 본 브라우저는 지문 없는 `/css/app.css`를 1년 동안 기억해서, CSS를 바꿔 배포한 뒤 같은 종류의 오류 화면을 다시 보면 옛 CSS로 그려질 수 있다. 다른 화면은 404도 지문이 붙은 주소라 상관없다

## 현상 (숫자)

운영, 2026-12-10 10:49, 봇 이름표 (원본은 기록 저장소의 `update_picture/JM-138/draft1-numbers.txt` 끝)

| 요청 | 답 | 화면이 부르는 CSS |
|---|---|---|
| `GET /notice` | 200, 12,116바이트 | `/css/app-91f9a34d….css` (지문) |
| `GET /no-such-page`, `GET /posts/999999999` | 404, 6,118바이트와 6,111바이트 | 같은 지문 주소 |
| `POST /notice` | 405, 5,952바이트 | `/css/app.css` (지문 없음). 아이콘도 `/brand/favicon-16.png` 등 지문 없음 |
| `GET /css/app.css` | 200, 65,999바이트, `Cache-Control: max-age=31536000` (365일) | |

- JM-138 배포 뒤 (12-10 11:45, 원본은 `after-numbers.txt`): 이제 찍먹의 오류 화면이 된 `PUT`, `DELETE`, `PATCH /notice`의 405 화면(5,952바이트)도 `/css/app.css`를 부른다. 없는 주소의 404 화면(6,118바이트)은 새 지문 주소(`/css/app-96a92005….css`)다

## 원인

- 운영은 CSS와 그림의 주소에 파일 내용의 지문을 붙인다 (`application-prod.properties`의 `spring.web.resources.chain.strategy.content`, JSP의 `c:url`). 내용이 바뀌면 주소가 바뀌어서 1년 동안 기억하게 해도 된다 (`spring.web.resources.cache.cachecontrol.max-age=365d`)
- `c:url`이 지문을 붙이려면 요청에 지문 계산기(`ResourceUrlProvider`)가 들어 있어야 한다. 이것은 Spring이 요청을 맡을 곳을 고른 뒤에 도는 인터셉터(`ResourceUrlProviderExposingInterceptor`)가 넣는다
- 받지 않는 방식의 405와 업로드 본문의 오류는 맡을 곳을 고르기 전에 나서 인터셉터가 돌지 않는다. 그래서 오류 화면의 `c:url`이 지문 없는 주소를 낸다. 없는 주소의 404는 정적 파일 쪽이 맡은 뒤에 나서 지문이 붙는다
- 1년 동안 기억하라는 머리글은 지문이 있든 없든 모든 정적 파일에 붙는다

## 앞으로 해결해 나갈 것

1. 오류 화면을 그릴 때(`PageExceptionHandler`) 요청에 지문 계산기가 없으면 인터셉터와 같은 이름으로 넣는다. 그러면 이 화면도 지문 주소를 부른다. 지문 계산이 실패해도 오류 화면은 그려지게 한다 (오류 화면에서 다시 오류가 나면 안 된다)
2. 기준: 운영의 지문 설정을 켠 테스트에서 `POST /notice`와 `PUT /notice`의 화면이 지문 붙은 CSS 주소를 부른다. 배포 뒤 운영의 `POST /notice` 화면을 본다
3. 이미 지문 없는 `/css/app.css`를 기억한 브라우저는 그대로지만, 고친 뒤에는 그 주소를 부르는 화면이 없어 드러나지 않는다

작은 일이라, JM-137 뒤에 하는 웹의 작은 일들과 함께 한다. → JM-139에서 했다 (아래)

## 해결 (2026-12-10, JM-139)

- 오류 화면을 그릴 때(`PageExceptionHandler.exposeResourceUrls`) 요청에 지문 계산기가 없으면 인터셉터와 같은 이름으로 넣는다. 앱 API의 JSON 오류는 화면이 없어 넣지 않는다
- 넣기 전에, Spring의 필터(`ResourceUrlEncodingFilter`)가 계산기를 받을 때 하는 계산(요청 주소에서 맡을 곳을 찾는 주소의 자리)을 먼저 해 보고 자리를 찾을 때만 넣는다. 못 찾는 요청에 넣으면 필터가 예외를 던지고 그 뒤 화면의 `c:url`마다 다시 예외가 나서, 오류 화면이 그려지지 않는다. 그런 요청에는 넣지 않아 전처럼 지문 없는 주소로 그린다. 이 앱의 실제 요청에서는 늘 찾는다 (DispatcherServlet이 "/"를 맡아서 맡을 곳을 찾는 주소가 요청 주소의 끝부분이다, PR 전 검토에서 Spring 7.0.10의 코드로 확인). 혹시 모를 때를 막는 안전장치라, 그런 요청을 흉내 낸 테스트로 봤다
- 테스트: 운영의 지문 설정을 켠 실제 서버 테스트에서 `POST`, `PUT`, `DELETE`, `PATCH /notice`의 405 화면과 깨진 업로드 본문의 400 화면이 지문 붙은 CSS와 그림 주소를 부른다. 고친 줄을 빼면 실패한다

| 로컬, 운영과 같은 지문 설정 (12-10) | 고치기 전 | 고친 뒤 |
|---|---|---|
| `GET /notice` | 200, `/css/app-584d5ff1….css` | 같다 |
| `POST`, `PUT`, `DELETE /notice`, `PUT /n%6Ftice` | 405, 6,100바이트, `/css/app.css` | 405, 6,265바이트, `/css/app-584d5ff1….css` |
| 끝 표시가 없는 업로드 본문 `POST /posts` | 400, 6,100바이트, `/css/app.css` | 400, 6,265바이트, 지문 주소 |
| `GET /no-such-page` | 404, 6,266바이트, 지문 주소 | 같다 |

- 늘어난 165바이트는 화면이 부르는 주소 다섯(CSS, 아이콘 셋, 링크 미리보기 그림)에 붙은 지문이다 (33글자씩)
- 배포 뒤 운영 (위 기준 2의 뒷부분, 봇 이름표): 배포가 끝난(16:41:06) 뒤 16:41:30의 `POST /notice` 405 화면이 6,117바이트에 `/css/app-96a92005….css`를 부른다 (배포 전 10:49에는 5,952바이트에 `/css/app.css`). 12-11 02:05에 다시 보니 `POST`, `PUT`, `DELETE /notice`와 `PUT /n%6Ftice`의 405 화면, 끝 표시가 없는 업로드 본문 `POST /posts`의 400 화면이 모두 6,117바이트에 같은 지문 주소이고, `GET /no-such-page`는 전처럼 404와 6,118바이트에 지문 주소다. 늘어난 165바이트는 로컬과 같다
- 운영의 지문(`96a92005`)이 로컬(`584d5ff1`)과 다른 것은 이 PC의 작업 사본이 CSS 파일의 줄 끝을 CR LF로 두기 때문이다 (저장소의 LF 파일은 `96a92005`, 이 PC의 파일은 `584d5ff1`로 계산된다. 다른 것은 줄 끝 3,007개뿐이다)
- 원본: 기록 저장소 `update_picture/JM-139/`의 `before-numbers.txt`, `draft1-numbers.txt`, 배포 뒤 `after-numbers.txt`

## 재는 법

- 운영에 봇 이름표로 `curl -s -H 'Accept: text/html' https://jjikmuk.com/notice`와 같은 요청의 `-X POST`를 보내고, 답에서 `/css/...css` 주소를 견준다
- `curl -sI https://jjikmuk.com/css/app.css`의 `Cache-Control`
