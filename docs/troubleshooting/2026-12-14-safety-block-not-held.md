# AI가 안전 문제로 답을 막은 사진이 가려지지 않고 공개됨

- **종류**: 찾은 문제 (사진 검토의 빈틈). 전부터 있던 것 (JM-80 사진 검토부터). 사진 여러 장(JM-56)으로 조금 나빠졌다
- **발견**: 2026-12-14, JM-56(사진 여러 장)의 PR 전 검토에서 보안 검토자가 찾고 반박 검토자가 확인했다. 고치기 전까지는 비공개 기록에만 두었다
- **상태**: 고침 (JM-145, PR #160, 2026-12-14 20:52 배포). 운영에서 실제로 막힌 사진이 올라온 적이 있는지는 아직 보지 않았다 (서버 로그의 `Gemini returned no text` 줄과 그때의 이유, 운영자에게 묻고 읽기만)
- **영향**: AI가 사진을 안전 문제로 막으면 그 글의 사진이 운영자 검토 없이 피드, 글 화면, 사진 주소에서 그대로 보였다. 막히는 사진이 가장 가려야 할 사진들이다. 운영자 메일도 없었다

## 현상 (고치기 전)

- Gemini가 사진이나 지시문을 안전 문제로 막으면, 정상 응답(200)인데 답의 글이 없거나(`promptFeedback.blockReason`) 답을 쓰다가 멈춘다(`finishReason`이 `SAFETY`, `PROHIBITED_CONTENT`, `IMAGE_SAFETY` 등). 서버는 이것을 `EMPTY_RESPONSE`(쓰다 만 답은 모양이 깨져 `BAD_RESPONSE`)로 분석 실패(`FAILED`)에 적었다
- 사진을 가리는 것은 AI가 음식이 아니라고 답한 글(`NOT_FOOD`)뿐이라 (`Post.isPhotoHeld`), 막힌 글의 사진은 그대로 보였다
- 사진 여러 장이면 막힌 사진을 뒤 장에 두어, 피드 카드(첫 장)에서는 보이지 않고 글 화면을 넘겨야 보일 수 있었다
- 분석 실패는 운영자 메일이 없다 (WARN 한 줄)
- 실제로 막힌 사진은 만들거나 올리지 않았다. 로컬에서 Gemini 대신 정해 둔 답을 돌려주는 가짜 서버로 쟀다 (아래 "확인")

## 원인

- 사진 검토(JM-80)는 AI가 "음식이 아니다"라고 답하는 길만 가렸다. AI가 답 자체를 거부하는 길은 "AI가 잠깐 안 됨"과 같은 실패로 갔다
- 실패는 사진을 그대로 보이게 둔다 (AI가 잠깐 안 될 때 모든 글이 가려지지 않게, 일부러). 그 기본이 거부에도 걸렸다

## 해결

- `GeminiFoodAnalyzer`: 답의 글이 있는지보다 먼저 막힌 답인지 본다. `blockReason`이 있거나 `finishReason`이 안전 쪽 이유(`SAFETY`, `PROHIBITED_CONTENT`, `BLOCKLIST`, `SPII`, `ESCALATION`, `IMAGE_SAFETY`, `IMAGE_PROHIBITED_CONTENT`)이면 `BLOCKED`로 실패한다. 쓰다 만 답도 막힌 것으로 본다. `IMAGE_`로 시작하는 둘은 AI가 만든 그림에 붙는 이유라 글만 받는 이 호출에는 오지 않을 값이지만, 오면 막힌 것으로 본다
- `FoodAnalysisService`: 글을 올릴 때의 분석(AI가 바로 확정, 내가 보고 확정 모두)에서 `BLOCKED`는 `NOT_FOOD`로 저장해 사진을 가리고, 음식 아닌 글과 같은 `Post held for review` 줄을 남겨 운영자 메일이 간다. 다시 부르지 않는다 (같은 사진은 다시 막힌다). 실패 이유 칸에 `BLOCKED`를 남겨 AI가 음식이 아니라고 답한 글과 구별한다. 적기는 실패와 같은 조건 있는 UPDATE 한 번(`markBlockedIfClaimed`)이라, 아직 내가 맡은 분석인지 보는 것과 적는 것 사이에 틈이 없다 (다른 일꾼이 다시 맡았으면 적지 않고 메일 줄도 남기지 않는다)
- 안전과 관계없이 글이 없는 답(`MAX_TOKENS`, `RECITATION`, `LANGUAGE`, 까닭을 모르는 `OTHER` 등)은 예전처럼 실패
- PR 전 검토(에이전트 1명)에서 막는 문제는 없었고, 받아들인 넷을 머지 전에 고쳤다: 엔티티 저장 대신 UPDATE 한 번, `ESCALATION` 더함, 그림용 이유의 주석, 빠진 테스트

## 확인

- 테스트: 막힌 답 모양(`blockReason` 넷, `finishReason` 일곱, 쓰다 만 답, 후보 분석)이 `BLOCKED`, 안전과 관계없는 빈 답(`MAX_TOKENS`, `RECITATION`, `LANGUAGE`, `OTHER`)은 `EMPTY_RESPONSE` (`GeminiFoodAnalyzerTest`). 막히면 맡은 분석에 `NOT_FOOD`와 `BLOCKED`를 적고 메일 줄을 남김, 내가 보고 확정과 여러 장도 같음, 다른 일꾼이 다시 맡았으면 적히지 않고 메일 줄도 없음, 직접 적은 음식의 계산에서 막히면 예전처럼 그 일의 실패 (`FoodAnalysisServiceTest`). 맡은 `PENDING`일 때만 한 번 적히고 하루 횟수에 셈 (`FoodAnalysisRepositoryTest`). 분석 쪽 124개 통과, 전체는 CI
- 로컬 (가짜 Gemini가 아래 모양으로 답하게 하고 보통 음식 사진을 올림, 고치기 전과 뒤 같은 사진과 같은 순서):

| 답의 모양 | 고치기 전 | 고친 뒤 |
|---|---|---|
| `blockReason` `SAFETY` | 실패 `EMPTY_RESPONSE`, 사진 보임 | 음식 아님 `BLOCKED`, 가림 |
| `blockReason` `OTHER` | 실패 `EMPTY_RESPONSE`, 사진 보임 | 음식 아님 `BLOCKED`, 가림 |
| `finishReason` `SAFETY` | 실패 `EMPTY_RESPONSE`, 사진 보임 | 음식 아님 `BLOCKED`, 가림 |
| `finishReason` `PROHIBITED_CONTENT` | 실패 `EMPTY_RESPONSE`, 사진 보임 | 음식 아님 `BLOCKED`, 가림 |
| `finishReason` `IMAGE_SAFETY` | 실패 `EMPTY_RESPONSE`, 사진 보임 | 음식 아님 `BLOCKED`, 가림 |
| 쓰다 만 답과 `SAFETY` | 실패 `BAD_RESPONSE`, 사진 보임 | 음식 아님 `BLOCKED`, 가림 |
| `finishReason` `SAFETY`, 사진 3장 | 실패 `EMPTY_RESPONSE`, 세 장 모두 보임 | 음식 아님 `BLOCKED`, 세 장 모두 가림 |
| 대조: 보통 음식 답 | 칼로리 나옴 | 칼로리 나옴 |
| 대조: `MAX_TOKENS` | 실패 `EMPTY_RESPONSE`, 사진 보임 | 실패 `EMPTY_RESPONSE`, 사진 보임 |

- "보임"은 글 화면의 큰 사진, 피드 썸네일, 사진 주소(200) 셋 다, "가림"은 셋 다 안 보임(사진 주소 404)과 "관리자가 사진을 검토 중입니다"
- 막힌 답 7가지에서 사진이 보인 글 7 → 0, 운영자 메일 줄(`Post held for review`) 0 → 7, ERROR 줄 0. PR 전 검토를 고친 최종 코드로 다시 재도 같았다
- 운영: 12-14 20:45 머지, 20:52:42 배포 성공 (머지부터 7분). 밖에서 피드 200, health UP. 운영에서는 막힌 사진을 일부러 올려 보지 않는다. 막힌 글이 생기면 운영자 메일과 관리자 화면의 "검토할 사진"으로 보인다

## 남긴 것

- 직접 적은 음식의 계산과 지난 글의 태그 채우기에서 막히면 예전처럼 그 일의 실패로만 남는다. 둘 다 글을 올릴 때의 분석을 이미 통과한 사진이다
- 분석이 다른 까닭으로 실패하거나(연결, 429 등) 하루 상한을 넘으면 사진은 예전처럼 보인다 (일부러, 기획서 6절 사진 검토)
- 관리자 화면에서 막힌 글은 음식 아님과 같은 "AI 음식 아님, 검토 중"으로 보인다. 막힌 것인지는 DB의 실패 이유 칸(`BLOCKED`)에만 있다
- 재다가 함께 찾은 것 (보안 아님): Gemini가 요청 본문을 다 받기 전에 연결을 끊으면 분석이 `UNEXPECTED`(ERROR 줄, 에러 메일)가 된다. 본문을 쓰다 끊긴 예외는 지금 잡는 연결 오류의 종류가 아니다. 가짜 서버가 본문을 다 읽지 않던 첫 시도에서 사진 3장 글이 그렇게 됐다. 드문 일이고 결과는 다른 실패와 같아 이번에는 고치지 않았다 → JM-148에서 고침 ([찾은 문제](2026-12-14-gemini-send-cut-unexpected.md))

## 배운 것

- 검토 장치는 "AI가 아니라고 답함"만이 아니라 "AI가 답하지 않음"도 따져야 한다. 거부는 가장 나쁜 입력에서 일어난다
- 외부 AI의 거부는 정상 응답(200)으로 온다. HTTP 상태가 아니라 본문의 이유 칸으로 나눠야 한다
- 가짜 외부 서버로 재면 나쁜 사진 없이 전과 후를 잴 수 있다. 가짜 서버는 요청 본문을 끝까지 읽어야 한다 (첫 시도는 그러지 않아 다른 오류를 냈다)
