# AI에 사진을 보내다 연결이 끊기면 뜻밖의 오류로 끝나 에러 메일이 감

- **종류**: 찾은 문제 (오류 처리의 빈틈). 음식 분석은 Gemini를 처음 부를 때(S2)부터, 결과지 읽기는 JM-119(12-11)부터 있던 것. 보내는 본문이 클수록 쓰는 중에 끊길 틈이 길어, 사진 여러 장(JM-56)으로 조금 더 잘 걸린다
- **발견**: 2026-12-14, JM-145를 로컬 가짜 Gemini로 재다가 ([JM-145의 찾은 문제](2026-12-14-safety-block-not-held.md)의 남긴 것). 가짜 서버가 요청 본문을 다 읽기 전에 답하고 연결을 닫자 사진 3장 글의 분석이 `UNEXPECTED`가 됐다
- **상태**: 해결 (JM-148, PR #165, 2026-12-15 11:44 배포). 운영 로그에는 이 일이 한 번도 없었다 (12-15 확인, 아래 "확인"의 운영 로그. 실제 Gemini는 본문을 다 받고 답하므로 드물다). 일어나기 전에 막은 고침이다
- **영향** (고치기 전)
  - 글을 올릴 때의 분석: 사용자에게는 다른 실패와 같은 분석 실패(FAILED)다. 다만 ERROR 줄이 남아 운영자에게 에러 경보 메일이 갔다. 시간 초과 같은 보통의 연결 실패는 `NETWORK`로 WARN 한 줄이다
  - 직접 적은 음식의 계산: 예외가 확정 요청 밖으로 나가 500과 ERROR 줄이 됐다. 확정은 AI를 기다리는 동안 DB 연결을 잡지 않으려고 트랜잭션 없이 돌아서, 미리 차지한 "직접 적기 한 번"이 돌아오지 않았다. 그 글은 1분 동안 "AI가 계산하는 중"으로 보이다가, 다시 적으면 이미 썼다(`TYPED_ALREADY_USED`)가 됐다 (코드로 봄)
  - 결과지 읽기: 예외가 `BodySheetService`를 지나쳐 500 화면과 ERROR 줄이 됐다. 화면의 스크립트는 답을 읽지 못해 "결과지를 읽지 못했어요. 화면을 새로 고친 뒤 다시 해 주세요."를 보였다 (보통의 실패는 "잠시 뒤 다시 해 주세요"). 읽기 기록은 남지 않았다 (코드로 봄)
  - 태그 채우기: 예상하지 못한 오류로 그 글의 실패(WARN)가 되어, 한 글에 세 번까지 맡는 횟수 가운데 한 번을 썼다. 답을 받지 못한 실패는 횟수를 돌려주고 다음 회차에 다시 한다 (코드로 봄)

## 현상 (로컬, 2026-12-15)

로컬 서버에 가짜 Gemini를 붙이고, 가짜 Gemini가 본문을 읽지 않은 채 연결을 끊게(RST) 했다. 사진은 스크립트로 만든 4032 x 3024 (3.2MB) 그림이다.

| 글 | 고치기 전 | 고친 뒤 |
|---|---|---|
| 보통 답, 사진 1장 | DONE | DONE |
| 보내는 중에 끊김, 사진 1장 | FAILED, `NETWORK` | FAILED, `NETWORK` |
| 보내는 중에 끊김, 사진 3장 | FAILED, `UNEXPECTED` | FAILED, `NETWORK` |
| 보통 답, 사진 3장 | DONE | DONE |
| 서버 로그의 ERROR 줄 | 1 | 0 |

- 1장은 끊기기 전에 본문이 다 나가, 답을 읽다 실패해서(`RestClientException`) 이미 `NETWORK`였다. 3장은 본문을 쓰는 중에 끊겼다

## 원인

- Gemini를 부르는 RestClient(`SimpleClientHttpRequestFactory`)는 요청 본문(JSON)을 만들면서 바로 보낸다. 보내다 끊기면 Jackson이 JSON을 쓰다 실패한 것이 되어 Spring이 `HttpMessageNotWritableException`("Could not write JSON")으로 감싼다. 로그의 원인 사슬: `HttpMessageNotWritableException` ← `DatabindException` ← `IOException: Error writing request body to server`
- 두 `call`(`GeminiFoodAnalyzer`, `GeminiBodySheetReader`)은 `RestClientResponseException`(에러 응답)과 `RestClientException`(시간 초과, 연결 실패)만 잡았다. `HttpMessageNotWritableException`은 `RestClientException`의 한 종류가 아니라서 그대로 지나갔다

## 해결

- `GeminiConfig.cutWhileSending`: `HttpMessageNotWritableException`의 원인을 따라가 `IOException`이 있으면 보내다 끊긴 것으로 본다
- 두 `call`이 이 예외도 잡아, 끊긴 것이면 `NETWORK`로 실패한다. 그래서 다른 연결 실패와 같이 "답을 받지 못한 실패"가 된다: 글의 분석은 WARN 한 줄, 직접 적기는 한 번을 돌려주고 "AI가 지금 직접 적은 음식을 계산할 수 없어요", 결과지 읽기는 "결과지를 읽지 못했어요", 태그 채우기는 횟수를 돌려주고 이번 회차를 멈춘 뒤 다음 회차에 다시
- 원인에 `IOException`이 없으면 JSON을 만들지 못한 코드 문제라서 그대로 던진다 (에러 메일이 가야 할 일)

## 확인

- 테스트: 본문을 쓰면 `IOException`이 나는 가짜 요청으로, 두 `call`이 `NETWORK`로 실패한다 (`GeminiFoodAnalyzerTest`, `GeminiBodySheetReaderTest`. 고치기 전 코드에서는 둘 다 `HttpMessageNotWritableException`으로 실패). 시험 사진은 10,000바이트로 Jackson의 버퍼보다 커서 운영과 같은 원인 사슬이 된다. 원인이 끊김이 아니면 그대로 던진다 (두 클래스 모두. 이 시험은 너무 많이 잡지 않는지를 지키는 것이라 고치기 전에도 통과한다)
- 로컬: 위 표. 숫자와 도구는 기록 저장소 `update_picture/JM-148` (JM-145의 가짜 Gemini에 "보내는 중에 끊기"를 더함)
- 운영: 12-15 11:37 머지, 11:44:36 배포 성공 (머지부터 7분). 밖에서 피드 200, health UP. 운영자가 배포 뒤 사진 글을 올려 AI 분석이 예전처럼 나오는 것을 봤다. 보내다 끊기는 일은 운영에서 일부러 만들지 않는다
- 운영 로그 (12-15, CloudWatch 로그 분석으로 90일을 읽기만 했다. 앱 기록은 11-05 00:47부터 남아 있다): 고치기 전 이 일이 남겼을 ERROR 줄이 앱 전체에서 0줄이고, 분석과 결과지 쪽 로거의 WARN과 ERROR도 0줄이다. 운영에서는 일어난 적이 없다. 쿼리와 결과는 기록 저장소 `update_picture/JM-145/prod-log-check.txt`

## 남긴 것

- 보내는 쪽(HttpURLConnection)에는 쓰기 시간 제한이 없다. Gemini가 연결을 닫지 않고 받기만 멈추면, 읽기 시간 제한 30초를 넘어 기다릴 수 있다 (PR 전 검토에서 코드로 봄, 처음부터 있던 것. 실제로 본 적은 없다)

## 배운 것

- "연결 실패"를 예외 종류 하나로 잡으면, 보내는 쪽에서 난 실패는 다른 이름으로 올 수 있다. 실패를 일부러 만들어 보고 어떤 예외가 오는지 확인해야 안다
- 가짜 서버의 실수(본문을 다 읽지 않음)가 진짜 빈틈을 보여 줬다. 재다가 난 뜻밖의 오류는 버리지 말고 따로 적어 둔다
