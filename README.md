<a id="readme-top"></a>

<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://capsule-render.vercel.app/api?type=waving&color=0:7C2D12,100:EA580C&height=220&section=header&text=%EC%B0%8D%EB%A8%B9&fontSize=80&fontColor=FFF7ED&fontAlignY=38&desc=%EC%82%AC%EC%A7%84%20%ED%95%9C%20%EC%9E%A5%EC%9C%BC%EB%A1%9C%20%EC%B9%BC%EB%A1%9C%EB%A6%AC%EB%A5%BC%2C%20%EA%B0%80%EC%9E%85%20%EC%97%86%EC%9D%B4&descAlignY=60&descSize=20&animation=fadeIn" />
  <img src="https://capsule-render.vercel.app/api?type=waving&color=0:FDBA74,100:EA580C&height=220&section=header&text=%EC%B0%8D%EB%A8%B9&fontSize=80&fontColor=ffffff&fontAlignY=38&desc=%EC%82%AC%EC%A7%84%20%ED%95%9C%20%EC%9E%A5%EC%9C%BC%EB%A1%9C%20%EC%B9%BC%EB%A1%9C%EB%A6%AC%EB%A5%BC%2C%20%EA%B0%80%EC%9E%85%20%EC%97%86%EC%9D%B4&descAlignY=60&descSize=20&animation=fadeIn" width="100%" alt="찍먹" />
</picture>

**가입 없이 음식 사진 한 장을 올리면 AI가 칼로리와 탄수화물, 단백질, 지방을 추정해 주는 음식 기록 게시판**

혼자 기획부터 개발, 배포, 운영까지 맡아 실제 사용자와 함께 고쳐 가고 있는 서비스입니다.

[![jjikmuk.com](https://img.shields.io/website?url=https%3A%2F%2Fjjikmuk.com&style=for-the-badge&label=jjikmuk.com&up_message=%EC%9A%B4%EC%98%81%20%EC%A4%91&up_color=22C55E&down_message=%EC%A0%90%EA%B2%80%20%EC%A4%91)](https://jjikmuk.com)
[![CI](https://img.shields.io/github/actions/workflow/status/abjsky1/personal_project/ci.yml?branch=main&style=for-the-badge&label=CI%2FCD&logo=githubactions&logoColor=white)](https://github.com/abjsky1/personal_project/actions/workflows/ci.yml)

![기간](https://img.shields.io/badge/시작-2026.10.28-0F172A?style=flat-square)
![인원](https://img.shields.io/badge/인원-1명-2563EB?style=flat-square)
![Last commit](https://img.shields.io/github/last-commit/abjsky1/personal_project?style=flat-square&label=마지막%20커밋)
![Commit activity](https://img.shields.io/github/commit-activity/m/abjsky1/personal_project?style=flat-square&label=월간%20커밋)
![Closed PRs](https://img.shields.io/github/issues-pr-closed/abjsky1/personal_project?style=flat-square&label=닫힌%20PR)

<img src="https://skillicons.dev/icons?i=java,spring,mysql,docker,nginx,aws,githubactions,flutter,gradle&perline=9" alt="기술 아이콘" />

</div>

<br />

<details open>
<summary><b>📌 목차</b></summary>
<br />

1. [한눈에 보기](#-한눈에-보기)
2. [주요 기능](#-주요-기능)
3. [화면](#-화면)
4. [아키텍처](#-아키텍처)
5. [AI 분석은 이렇게 동작합니다](#-ai-분석은-이렇게-동작합니다)
6. [데이터베이스](#-데이터베이스)
7. [배포와 운영](#-배포와-운영)
8. [성능 개선](#-성능-개선)
9. [트러블슈팅](#-트러블슈팅)
10. [기술 결정](#-기술-결정)
11. [개발 과정](#-개발-과정)
12. [기술 스택](#-기술-스택)
13. [실행 방법](#%EF%B8%8F-실행-방법)
14. [폴더 구조와 문서](#-폴더-구조와-문서)
15. [라이선스와 데이터 출처](#-라이선스와-데이터-출처)
16. [후기](#-후기)

</details>

<br />

## 👀 한눈에 보기

<table>
<tr>
<td align="center" width="25%"><h3>206개</h3>첫 배포 뒤 26일 동안<br />AI가 분석한 글</td>
<td align="center" width="25%"><h3>13 / 15건</h3>반영한 사용자 피드백</td>
<td align="center" width="25%"><h3>2.4초</h3>AI 분석 p50<br /><sub>p95 4.1초, 운영 127건, 실패 0건</sub></td>
<td align="center" width="25%"><h3>87건 → 0건</h3>배포 때마다 나던 502</td>
</tr>
</table>

| 항목 | 내용 |
|---|---|
| 기간 | 2026.10.28 ~ 운영 중 (첫 배포 2026.11.03, 첫 자동 배포 2026.11.04) |
| 인원 | 1명 (기획, 백엔드, 화면, 배포, 운영 전체) |
| 목표 | 첫 방문자가 **가입 없이 30초 안에** "사진 올리기 → 칼로리 확인"까지 끝내기 |
| 기록 | 커밋 320개, PR #1 ~ #88, Jira 일감 키(JM-번호)로 PR과 기록을 이음 |

> [!NOTE]
> **왜 만들었나** 실서버 배포와 CI/CD, 실제 사용자 운영, 장애와 요청 대응을 직접 겪고 트러블슈팅 기록으로 남기려고 시작했습니다. 그래서 **꼭 필요한 것만 만들어 빨리 배포하고, 운영하면서 받은 피드백으로 짧게 고치는 방식**으로 진행했습니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## ✨ 주요 기능

| 기능 | 설명 |
|---|---|
| 📸 가입 없는 글쓰기 | 사진 1장, 닉네임, 비밀번호, 한 줄 메모만으로 올림. 글과 댓글은 비밀번호로 지움 |
| 🤖 AI 칼로리 분석 | Gemini가 음식별 이름, 양(g), kcal, 탄단지를 추정. 요청 밖에서 비동기로 돌리고 화면은 2초마다 상태를 확인 |
| ✍️ 내가 보고 확정 | AI가 음식마다 후보 3개를 내면, 사용자가 고르거나 직접 고쳐서 한 번만 확정. AI 답은 지우지 않고 함께 보여 줌 |
| 🔎 검색과 필터 | 닉네임이나 음식 이름으로 검색, 음식 태그와 칼로리 범위로 거르기 |
| 💬 소통 | 좋아요, 댓글과 답글, 피드백 게시판(반영 완료 표시와 운영자 답변), 공지 |
| 📍 위치 (동의한 경우만) | 촬영 위치는 동의한 글만 따로 저장하고 좌표는 공개하지 않음. 운영자 통계에서 행정동마다 글 수로만 씀. 공개 사진의 EXIF는 지움 |
| 🛡 운영자 화면 | 통계, 사진 검토와 가리기, 공지와 피드백 답변 |
| 📱 앱 | Flutter 앱에서 피드, 검색, 글 상세 보기 (같은 서버의 JSON API) |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📸 화면

<p align="center">
  <img src="docs/images/web-screens.png" width="100%" alt="사진 올리기, AI 칼로리 분석, PC와 휴대폰 피드" />
  <br /><sub>jjikmuk.com 실제 화면. 다른 사용자의 닉네임은 흐리게 처리했습니다.</sub>
</p>

<table>
<tr>
<td width="30%" align="center"><img src="docs/images/app-filter.png" width="220" alt="Flutter 앱 필터" /><br /><sub>Flutter 앱의 필터 (종류, 나라, 주식, 주재료, 맵기, 온도, 칼로리)</sub></td>
<td width="70%">

| 화면 | 할 수 있는 것 |
|---|---|
| 사진 올리기 | 닉네임과 비밀번호만으로 올리기, 확정 방식 고르기, 위치 동의 |
| 글 상세 | 음식별 양, kcal, 탄단지 표. AI 값과 내가 확정한 값 비교 |
| 피드 | 최신순 24개씩, 닉네임과 음식 이름 검색, 휴대폰과 PC 모두 대응 |
| 앱 | 같은 서버 API로 피드, 검색, 필터, 글 상세 |

</td>
</tr>
</table>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧱 아키텍처

![찍먹 배포 아키텍처](docs/diagrams/deploy-architecture.png)

> [!TIP]
> 위 그림은 2026-11-13 기준입니다. 2026-11-23부터 app을 두 개(app1, app2) 번갈아 쓰는 **무중단 배포**로 바뀌어, 배포 중에도 접속이 끊기지 않습니다.

<details>
<summary><b>자원 지도와 사이트 구조 그림 펼쳐 보기</b></summary>
<br />

| 자원 지도 (무엇이 어디에 있나) | 사이트 구조 (화면 11개와 메뉴) |
|:---:|:---:|
| <img src="docs/diagrams/resource-map.png" width="100%" /> | <img src="docs/diagrams/site-ia.png" width="100%" /> |

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🤖 AI 분석은 이렇게 동작합니다

AI 응답은 몇 초가 걸려서, 글 올리기 요청 안에서 기다리면 사용자가 그동안 아무것도 못 합니다. 그래서 글은 바로 저장하고 분석은 `@Async` 작업으로 넘긴 뒤, 화면이 2초마다 상태를 묻게 했습니다.

```mermaid
sequenceDiagram
    autonumber
    actor U as 사용자
    participant W as 웹 (JSP)
    participant A as Spring app
    participant E as 분석 스레드 (@Async)
    participant G as Gemini API
    participant D as MySQL
    U->>W: 사진, 닉네임, 비밀번호로 글 올리기
    W->>A: POST (사진)
    A->>A: 형식 검사, 줄이기, 썸네일, EXIF 지우기
    A->>D: 글 저장 (분석 상태 PENDING)
    A-->>W: 바로 글 화면으로 이동
    A->>E: 분석 맡기기
    E->>D: 상태를 원자적으로 차지 (두 번 분석하지 않게)
    E->>G: 사진 + 구조화된 출력 요청
    G-->>E: 음식, 양, kcal, 탄단지
    E->>D: 결과 저장 (DONE, NOT_FOOD, FAILED)
    loop 2초마다
        W->>A: 분석 상태 묻기
    end
    A-->>W: 결과 보여 주기
```

```mermaid
stateDiagram-v2
    direction LR
    [*] --> PENDING: 글 저장
    PENDING --> PENDING: 5분마다 버려진 분석 다시 넣기 (3번까지)
    PENDING --> DONE: 음식이고 값이 범위 안
    PENDING --> NOT_FOOD: 음식이 아님, 사진을 가리고 운영자 검토
    PENDING --> FAILED: 응답 오류, 범위 밖 값, 3번 맡아도 결과 없음
    PENDING --> LIMIT_EXCEEDED: 하루 분석 상한 도달
    DONE --> [*]
    NOT_FOOD --> [*]
    FAILED --> [*]
    LIMIT_EXCEEDED --> [*]
```

- **서버가 꺼져도 잃지 않게**: 꺼지면서 버려진 분석은 5분마다 찾아 다시 줄에 넣습니다 (3분 넘게 `PENDING`인 글, 한 번에 10개). 한 글은 3번까지만 맡고, 그래도 결과가 없으면 `FAILED`로 끝냅니다.
- **늦게 온 결과가 덮어쓰지 않게**: 저장 직전에 아직 내가 맡은 분석인지(`claimed_at`) 다시 확인합니다.
- **AI가 느려져도 서버가 밀리지 않게**: 작업 스레드 2개와 대기열 50개로 묶었습니다.
- **비용이 새지 않게**: 하루 분석 상한(전체 500건)과 글 올리기 횟수 제한(브라우저마다 1분 5번, 하루 30번)을 둡니다.

<details>
<summary><b>AI 분석 흐름 그림 펼쳐 보기</b></summary>
<br />

![AI 분석 흐름](docs/diagrams/ai-analysis-flow.png)

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🗄 데이터베이스

글(`posts`)과 AI 분석(`food_analyses`)은 1:1로 나누고, 동의한 글의 위치(`post_locations`)는 따로 둡니다. 글, 댓글, 피드백은 지워도 상태만 바꿔 남깁니다. 지운 글은 관리자 화면의 보관함에 모여서, 운영자가 지운 글은 되돌리고, 정말 지울 글은 댓글, 위치, AI 기록, 사진 파일까지 완전히 지웁니다 (2026-12-08, JM-132).

```mermaid
erDiagram
    posts ||--|| food_analyses : "분석 1:1"
    posts ||--o| post_locations : "동의한 경우만"
    posts ||--o{ post_tags : "음식 태그"
    posts ||--o{ comments : "댓글"
    comments |o--o{ comments : "답글"
    feedbacks ||--o{ feedback_replies : "운영자 답변"

    posts {
        bigint id PK
        varchar nickname
        varchar password_hash "BCrypt"
        varchar image_key "S3"
        varchar thumbnail_key
        varchar status "ACTIVE, DELETED_BY_AUTHOR, DELETED_BY_ADMIN"
        int like_count
        int view_count
        datetime photo_approved_at "NOT_FOOD 검토"
        varchar upload_key UK "앱의 같은 올리기는 한 번만"
    }
    food_analyses {
        bigint post_id PK, FK
        varchar status "PENDING, DONE, NOT_FOOD, FAILED, LIMIT_EXCEEDED"
        int total_kcal
        text items "음식별 JSON"
        varchar confirm_mode "AUTO, USER"
        text confirmed_items "사용자가 확정한 값"
        datetime claimed_at "맡은 시각"
        int claim_count "3번까지"
        int latency_ms
    }
    post_locations {
        bigint post_id PK, FK
        decimal latitude "공개하지 않음"
        decimal longitude
        datetime consented_at
    }
    post_tags {
        bigint post_id PK
        varchar tag PK
    }
    comments {
        bigint id PK
        bigint post_id
        bigint parent_id "답글은 한 단계"
        varchar status
    }
    feedbacks {
        bigint id PK
        varchar title
        varchar progress "RECEIVED, IN_PROGRESS, DONE, ON_HOLD"
    }
```

<details>
<summary><b>운영 기록용 표 펼쳐 보기</b></summary>
<br />

| 표 | 담는 것 |
|---|---|
| `page_views` | 사람이 받은 화면과 글 올리기를 방문 단위로 한 줄씩 (들어온 곳, 이전 화면, 기기) |
| `daily_region_counts` | 날짜와 지역별 방문, 올리기 수 (IP로는 시/도까지만) |
| `app_post_views` | 앱에서 본 글 (웹과 섞지 않음) |
| `notice_views` | 공지 조회수 (공지 본문은 파일) |
| `admin_device` | 운영자 등록 기기 |

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🚀 배포와 운영

`main`에 머지하면 테스트부터 서버 교체까지 사람 손 없이 진행됩니다.

```mermaid
flowchart LR
    A[main 머지] --> B[테스트<br/>MySQL + Gradle]
    B --> C[이미지 빌드<br/>GHCR에 커밋 SHA 태그]
    C --> D[배포 명령<br/>OIDC 임시 권한 + SSM]
    D --> E[쉬던 app 켜기<br/>app1 또는 app2]
    E --> F[상태 확인<br/>주요 화면 데우기]
    F --> G[nginx 바꿔치기]
    G --> H[사이트 응답 확인]
```

| 영역 | 구성 |
|---|---|
| 서버 | EC2 t3.small 한 대에 Docker Compose (nginx, app1, app2, certbot) |
| DB | RDS MySQL 8.4, 밖에서 접속할 수 없는 비공개 설정, 매일 자동 백업 |
| 사진 | 비공개 S3 버킷. app이 읽어서 `/images/{key}`로 내려 주고, 지운 글의 사진은 404 |
| 보안 | HTTPS(TLS 1.2, 1.3), HTTP/2, HSTS. GitHub에 AWS 키를 두지 않고 OIDC 임시 권한만 사용 |
| 감시 | CloudWatch Logs(traceId로 검색), ERROR가 찍히면 SNS 메일, UptimeRobot 다운 알림, 요금 알림 |
| 되돌리기 | `bash deploy.sh <예전 SHA>` 한 줄. GHCR에 남은 이미지를 다시 받고, 되돌릴 때도 끊기지 않음 |

> [!TIP]
> 첫 자동 배포(11-04)부터 11-30까지 **자동 배포 74번**, 11-26 ~ 12-03 일주일 동안 서버 5xx와 ERROR 로그 **0건**이었습니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📊 성능 개선

운영 기록과 측정 스크립트로 문제를 먼저 숫자로 찾고, 고친 뒤 같은 방법으로 다시 쟀습니다.[^perf]

| 문제 | 고치기 전 | 고친 뒤 | 한 일 |
|---|---:|---:|---|
| 배포할 때마다 약 20초 동안 502 | 14일 동안 **87건** | **0건** | 블루그린 무중단 배포 (JM-62) |
| 배포 직후 화면마다 첫 요청이 느림 | 2.4 ~ 2.9초 | **129 ms** | 바꿔치기 전에 주요 화면 데우기 |
| 피드 1쪽 썸네일 크기 | 2,026,070 B | **999,354 B** | 400px 썸네일 더하기 (JM-102) |
| 큰 사진(48MP, 50MP)이 메모리 부족으로 실패 | 최소 힙 896 ~ 1,024 MB | **320 MB** | 펼치면서 줄이기, 너무 크면 머리만 읽고 거절 |
| 글 올리기 서버 처리 p50 | 1,453 ms | **1,318 ms** | 줄여 읽기 (JM-94) |
| 잘못된 요청 69가지 중 5xx | **40건** | **0건** | 원인 9가지를 400번대와 WARN으로 (JM-107) |

```mermaid
xychart-beta
    title "피드 1쪽 썸네일 크기 (KB)"
    x-axis ["고치기 전", "400px 썸네일 뒤"]
    y-axis "KB" 0 --> 2100
    bar [1979, 976]
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🔥 트러블슈팅

만난 문제, 측정으로 찾은 문제, 미리 막은 문제를 모두 [`docs/troubleshooting`](docs/troubleshooting/README.md)에 남깁니다. 날짜가 붙은 기록만 **28건**입니다.

| 종류 | 파일 이름 | 적는 것 |
|---|---|---|
| 겪은 문제 (장애, 버그) | `YYYY-MM-DD-제목.md` | 영향, 현상, 원인, 해결, 재발 방지, 배운 것 |
| 찾은 문제 (측정, 점검) | `YYYY-MM-DD-제목.md` | 현상(숫자), 원인, 앞으로 해결할 순서와 목표 숫자, 재는 법 |
| 미리 막은 문제 (예방) | `prevent-영역.md` | 예상한 문제, 미리 한 것, 커밋, 실제 확인, 남은 것 |

<details>
<summary><b>대표 기록 펼쳐 보기</b></summary>
<br />

| 날짜 | 문제 | 한 일 |
|---|---|---|
| 2026-10-30 | [버튼 연속 누름으로 같은 글이 9개 올라감](docs/troubleshooting/2026-10-30-double-submit.md) | 처음 누를 때 버튼을 막음 |
| 2026-11-02 | [enum에 상태를 추가하니 저장 실패 (숨은 CHECK 제약)](docs/troubleshooting/2026-11-02-enum-check-constraint.md) | enum 칸에 CHECK 제약을 만들지 않는 방언 |
| 2026-11-04 | [자동 배포가 AWS 권한 단계에서 실패 (OIDC sub 형식)](docs/troubleshooting/2026-11-04-github-oidc-sub-claim.md) | 신뢰 정책의 `sub` 조건에 새 형식 추가 |
| 2026-11-10 | [배포할 때마다 20초쯤 502](docs/troubleshooting/2026-11-10-deploy-502.md) | 블루그린 무중단 배포 (JM-62) |
| 2026-11-19 | [화소 한도 안의 큰 사진이 메모리 부족으로 실패](docs/troubleshooting/2026-11-19-large-photo-oom.md) | 펼치면서 줄이고, 너무 큰 사진은 머리만 읽고 거절 (JM-94, JM-105) |
| 2026-11-19 | [지운 글과 가린 글의 사진이 예전 주소로 열림](docs/troubleshooting/2026-11-19-deleted-post-photos-open.md) | 보이는 글의 사진만 내려 주기 (JM-95) |
| 2026-11-20 | [잘못된 요청 하나로 500 오류와 에러 알림](docs/troubleshooting/2026-11-20-bad-request-values-alarm.md) | 원인 9가지를 400번대와 WARN으로 (JM-107) |
| 2026-11-23 | [서버를 끌 때 줄에서 기다리던 AI 분석이 PENDING으로 남음](docs/troubleshooting/2026-11-23-pending-analysis-left-on-shutdown.md) | 버려진 분석 다시 넣기 (JM-110) |
| 2026-11-27 | [EXIF 칸이 같은 값을 겹쳐 가리키는 작은 사진 한 장으로 메모리 부족](docs/troubleshooting/2026-11-27-exif-value-copies.md) | 위치와 시각 칸만 읽기 (JM-111) |

</details>

> [!CAUTION]
> 고치기 전의 보안 약점은 공개 저장소에 쓰지 않습니다. 비공개 기록에 먼저 적고, 고친 뒤 전후와 함께 이 폴더로 옮깁니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧭 기술 결정

결정과 이유는 기획서 [18절](docs/PLANNING.md)에 날짜와 함께 남기고, 바뀐 결정도 지우지 않습니다.

| 고민 | 고른 것 | 이유 |
|---|---|---|
| 화면 | **JSP + JSTL** (React 대신) | 서버 하나로 배포가 단순해지고, 최소 구성으로 빨리 시작 |
| 운영 DB | **RDS MySQL 8.4** (EC2 안 Docker MySQL 대신) | 2GB 서버에 Spring과 MySQL을 함께 두면 메모리 여유가 없다는 실측. 자동 백업과 분리도 이점 |
| AI 요금 | **Gemini 유료 등급** + 하루 상한 | 사진이 Google 제품 개선에 쓰이지 않게. 상한으로 비용 보호 |
| 배포 | **GHCR 이미지 + SSM**, AWS 권한은 **OIDC** | 서버에서 빌드하지 않고, GitHub에 AWS 키를 저장하지 않음 |
| 무중단 | **서버 한 대에서 app 두 자리 블루그린** | 서버를 늘리지 않고 배포 때의 502를 없앰 |
| 사용자 흐름 기록 | **우리 DB에 화면 이동 기록** (GA4 대신) | 데이터가 밖으로 나가지 않고, 무거운 스크립트로 사진 전송이 느려지지 않게 |
| 지역 통계 | **동의한 사진의 GPS + 행정동 경계** (IP 대신) | 무료 IP 데이터는 5km 안에 맞는 비율이 7 ~ 17%라 동네 단위로 믿기 어려움 |
| 검색 | **MySQL `JSON_TABLE` + `LIKE`** | 칸이나 표를 새로 만들지 않고 AI 결과 JSON의 음식 이름만 찾기 |
| 좋아요 중복 | **브라우저 기억 + 글마다 횟수 제한** (IP 대신) | 가입이 없어서 누가 눌렀는지 모르고, IP로 막으면 같은 와이파이의 여러 사람이 막힘 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🗓 개발 과정

1주 안팎의 스프린트로 나눠, 스프린트마다 만난 문제를 [`SPRINTS.md`](docs/SPRINTS.md)에 남겼습니다.

```mermaid
gantt
    title 스프린트 (2026)
    dateFormat YYYY-MM-DD
    axisFormat %m/%d
    S0 개발 환경              :done, 2026-10-27, 2026-10-29
    S1 게시판                 :done, 2026-10-29, 2026-10-30
    S2 AI 분석                :done, 2026-10-30, 2026-11-02
    S4 배포                   :done, 2026-10-31, 2026-11-04
    S3 댓글, 피드백, 운영       :done, 2026-11-04, 2026-11-05
    S5 지인 베타              :done, 2026-11-05, 2026-11-12
    S6 고쳐 쓰는 AI           :done, 2026-11-12, 2026-11-18
    S7 맥북과 아이폰 앱        :done, 2026-11-18, 2026-11-25
    S8 사진 지키기, 가볍게, 여러 장 :done, 2026-11-25, 2026-12-02
    S9 썸네일과 회원가입        :active, 2026-12-03, 2026-12-10
```

```mermaid
timeline
    title 주요 순간
    2026-10-28 : 첫 커밋
    2026-11-03 : 첫 배포 (jjikmuk.com)
    2026-11-04 : 첫 자동 배포 (GitHub Actions + SSM)
    2026-11-05 : 지인 베타 시작
    2026-11-13 : 고쳐 쓰는 AI (내가 보고 확정)
    2026-11-23 : 무중단 배포, 검색
    2026-11-27 : Flutter 앱 시작
    2026-12-03 : 400px 썸네일
```

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 🧰 기술 스택

| 분야 | 사용 기술 |
|---|---|
| 백엔드 | ![Java](https://img.shields.io/badge/Java_17-007396?style=flat-square&logo=openjdk&logoColor=white) ![Spring Boot](https://img.shields.io/badge/Spring_Boot_4.1-6DB33F?style=flat-square&logo=springboot&logoColor=white) ![JPA](https://img.shields.io/badge/Spring_Data_JPA-59666C?style=flat-square&logo=hibernate&logoColor=white) ![MyBatis](https://img.shields.io/badge/MyBatis_통계만-4B5563?style=flat-square) ![JSP](https://img.shields.io/badge/JSP_JSTL-4B5563?style=flat-square) |
| 사진 | ![thumbnailator](https://img.shields.io/badge/thumbnailator-4B5563?style=flat-square) ![metadata-extractor](https://img.shields.io/badge/metadata--extractor-4B5563?style=flat-square) ![S3](https://img.shields.io/badge/AWS_SDK_S3-FF9900?style=flat-square) |
| AI | ![Gemini](https://img.shields.io/badge/Gemini_API-8E75B2?style=flat-square&logo=googlegemini&logoColor=white) |
| 보호 | ![bucket4j](https://img.shields.io/badge/bucket4j_횟수_제한-4B5563?style=flat-square) ![Caffeine](https://img.shields.io/badge/Caffeine-4B5563?style=flat-square) ![BCrypt](https://img.shields.io/badge/BCrypt-4B5563?style=flat-square) |
| DB | ![MySQL](https://img.shields.io/badge/MySQL_8.4-4479A1?style=flat-square&logo=mysql&logoColor=white) |
| 인프라 | ![EC2](https://img.shields.io/badge/EC2-FF9900?style=flat-square) ![RDS](https://img.shields.io/badge/RDS-FF9900?style=flat-square) ![S3](https://img.shields.io/badge/S3-FF9900?style=flat-square) ![CloudWatch](https://img.shields.io/badge/CloudWatch-FF9900?style=flat-square) ![Docker](https://img.shields.io/badge/Docker_Compose-2496ED?style=flat-square&logo=docker&logoColor=white) ![Nginx](https://img.shields.io/badge/Nginx-009639?style=flat-square&logo=nginx&logoColor=white) |
| CI/CD | ![GitHub Actions](https://img.shields.io/badge/GitHub_Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white) ![GHCR](https://img.shields.io/badge/GHCR-181717?style=flat-square&logo=github&logoColor=white) ![OIDC](https://img.shields.io/badge/OIDC-4B5563?style=flat-square) ![SSM](https://img.shields.io/badge/SSM-FF9900?style=flat-square) |
| 앱 | ![Flutter](https://img.shields.io/badge/Flutter-02569B?style=flat-square&logo=flutter&logoColor=white) |
| 협업 | ![Jira](https://img.shields.io/badge/Jira-0052CC?style=flat-square&logo=jira&logoColor=white) ![Spotless](https://img.shields.io/badge/Spotless-4B5563?style=flat-square) |

백엔드 테스트 클래스 69개는 PR마다 MySQL을 띄워 모두 통과해야 머지할 수 있습니다. Flutter 앱 테스트는 10개입니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## ▶️ 실행 방법

**준비물**: JDK 17, Docker Desktop

```bash
git clone https://github.com/abjsky1/personal_project.git
cd personal_project

cp .env.example .env                  # MYSQL_PASSWORD, MYSQL_ROOT_PASSWORD, GEMINI_API_KEY 채우기
docker compose up -d --wait mysql     # MySQL 8.4가 localhost:3311에서 켜짐

cd backend
./gradlew bootRun                     # http://localhost:8080
```

| 명령 | 하는 일 |
|---|---|
| `./gradlew build` | 테스트 포함 빌드 (MySQL이 켜져 있어야 함) |
| `./gradlew spotlessApply` | 코드 모양 맞추기 |
| `bash deploy/deploy.sh <SHA>` | 운영 서버에서 그 커밋의 이미지로 배포 또는 되돌리기 |

<details>
<summary><b>Flutter 앱 실행</b></summary>
<br />

```bash
cd mobile
flutter run --dart-define=API_BASE_URL=http://localhost:8080
```

안드로이드 에뮬레이터에서는 `localhost` 대신 `10.0.2.2`를 씁니다.

</details>

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📁 폴더 구조와 문서

```
personal_project/
├─ backend/                       Spring Boot 앱 (JSP 화면 + 앱용 JSON API)
│  └─ src/main/
│     ├─ java/backend/
│     │  ├─ post/                 글, 피드, 검색, 좋아요
│     │  ├─ analysis/             AI 분석, 후보와 확정, 음식 태그
│     │  ├─ image/                사진 검사, 줄이기, 썸네일, EXIF 지우기, S3 저장
│     │  ├─ comment/              댓글과 답글
│     │  ├─ feedback/  notice/    피드백 게시판, 공지
│     │  ├─ location/             촬영 위치와 행정동 찾기
│     │  ├─ visit/  userevent/    방문 집계, 화면 흐름 기록
│     │  ├─ stats/                운영 통계 (MyBatis)
│     │  ├─ admin/                운영자 화면, 사진 검토
│     │  ├─ member/               회원가입, 로그인, 찾기, 계정 (2026-12-08부터 운영에서 켬)
│     │  └─ common/               비동기 설정, 예외 처리, traceId, 횟수 제한
│     ├─ resources/
│     └─ webapp/WEB-INF/views/    JSP 화면
├─ mobile/                        Flutter 앱
├─ deploy/                        운영 compose, nginx 설정, deploy.sh (무중단 배포)
├─ docs/                          기획서, 스프린트, 성능, 트러블슈팅, 구조 그림
├─ .github/workflows/ci.yml       테스트, 이미지 빌드, 배포
└─ compose.yaml                   로컬 MySQL
```

| 문서 | 내용 |
|---|---|
| [PLANNING.md](docs/PLANNING.md) | 기획서 (기능 범위, API 표, DB 표, 결정과 변경 이력) |
| [SPRINTS.md](docs/SPRINTS.md) | 스프린트 S0 ~ S9 기록과 스프린트마다 만난 문제 |
| [performance.md](docs/performance.md) | 성능 숫자 모음 |
| [ai-model-comparison.md](docs/ai-model-comparison.md) | AI 모델 비교 |
| [troubleshooting/](docs/troubleshooting/README.md) | 트러블슈팅 기록 |
| [diagrams/](docs/diagrams/README.md) | 배포 구조, 자원 지도, 사이트 구조, AI 분석 흐름 그림 |

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 📄 라이선스와 데이터 출처

- 코드는 학습과 포트폴리오 목적으로 공개합니다. 별도 라이선스 파일은 두지 않았습니다.
- 행정동 경계: [vuski/admdongkor](https://github.com/vuski/admdongkor) (원본 통계청 SGIS), CC BY 4.0
- IP 위치: [DB-IP](https://db-ip.com) IP to City Lite, CC BY 4.0

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

## 💬 후기

일찍 배포하고 지인들이 써 보게 하자 제가 생각하지 못한 문제가 계속 나왔습니다. 휴대폰 피드에서 한 칸만 넓게 보이는 화면, 발표 중 같은 와이파이의 20명 가까이가 업로드에 막힌 일처럼, 직접 운영하지 않았다면 몰랐을 문제들이었습니다.
그 뒤로는 "느린 것 같다" 대신 로그와 측정으로 먼저 숫자를 찾고, 고친 뒤 같은 방법으로 다시 재는 습관이 생겼습니다. 이 저장소의 트러블슈팅 기록은 그 과정을 그대로 남긴 것입니다.

<p align="right"><a href="#readme-top">⬆️ 맨 위로</a></p>

[^perf]: 숫자의 근거는 [`docs/performance.md`](docs/performance.md)와 [`docs/troubleshooting/README.md`](docs/troubleshooting/README.md)에 있습니다. AI 분석 시간은 운영 앱 로그(2026-11-04 ~ 11-19) 기준입니다.
