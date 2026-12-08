# 회원 기능을 켜는 값을 서버 .env에 넣어도, app 컨테이너에 닿지 않아 켜지지 않았을 것

- **종류**: 찾은 문제 (켜기 전 점검)
- **발견**: 2026-12-08, JM-114를 운영에서 켜는 순서를 쓰려고 배포 설정을 읽다가
- **상태**: 고침 (12-08, JM-114, PR #99). 켜기 전에 찾아서 겪은 사람은 없다
- **영향**: 기획서와 운영 설정의 주석대로 서버 `.env`에 `APP_MEMBER_ENABLED=true`를 넣고 `bash deploy.sh current`를 해도, 회원 화면은 계속 404였을 것이다. 오류도 로그도 없이 꺼진 채라, 켜졌는지 밖에서 열어 보기 전에는 모른다

## 원인

Docker Compose는 `deploy/.env`의 값을 `compose.yaml` 안의 `${...}`를 채우는 데만 쓰고, 컨테이너의 환경 변수로 통째로 넘기지 않는다. 그래서 app에 줄 값은 `compose.yaml`의 `environment`에 하나씩 적어 왔다 (`DB_HOST`, `MYSQL_PASSWORD`, `APP_ADMIN_TOKEN`, `APP_ADMIN_PASSWORD` 등). JM-114 첫 조각(12-04)이 운영 설정에 `app.member.enabled=${APP_MEMBER_ENABLED:false}`를 더하면서 `compose.yaml`에는 같은 줄을 더하지 않았다. 그 뒤 네 조각 모두 "운영에서는 꺼 둔 채"로 배포해서, 값이 닿지 않는다는 것이 드러날 일이 없었다.

## 해결

- `deploy/compose.yaml`의 app 설정 묶음에 `APP_MEMBER_ENABLED: ${APP_MEMBER_ENABLED:-false}`를 더했다. `.env`에 값이 없으면 지금처럼 꺼진다 (머지만으로는 운영이 바뀌지 않는다)
- 다시 빠지지 않게 테스트 `ProdEnvPassedTest`를 더했다: `application.properties`와 `application-prod.properties`가 읽는 환경 변수(`${대문자 이름`)가 모두 `compose.yaml`에서 app으로 넘어가는지 본다

## 전후

시험용 `.env`(`APP_MEMBER_ENABLED=true`)로 `docker compose -f deploy/compose.yaml --env-file 시험.env config`를 펼쳐, app1과 app2의 환경에 이 값이 있는지 봤다.

| | app1, app2의 `APP_MEMBER_ENABLED` | `ProdEnvPassedTest` |
|---|---|---|
| 고치기 전 (46ace9e) | 없음 (Spring은 기본값 false) | 실패: `application-prod.properties의 APP_MEMBER_ENABLED` |
| 고친 뒤 | `"true"` (`.env`에 false면 `"false"`, 없으면 `"false"`) | 통과 |

nginx와 certbot에는 넘어가지 않는다.

운영 (12-08 11:34, PR #99 배포 뒤 운영자가 `.env`에 켜는 값을 넣고 `bash deploy.sh current`): 밖에서 가입, 로그인, 아이디 찾기, 비밀번호 찾기 화면이 404에서 200이 되고, 첫 화면 머리 메뉴에 로그인 링크가 생겼다. 그 뒤 운영자가 운영에서 가입, 코드 확인, 로그인, 로그아웃, 비밀번호 찾기, 탈퇴를 해 봤다. 원본은 기록 저장소 `update_picture/JM-114/after-on-check.txt`

## 배운 것

운영 설정에 `${이름}`을 더할 때는 그 값이 서버에서 컨테이너까지 가는 길(`.env` → `compose.yaml` → 컨테이너)을 같이 더한다. 꺼 둔 채 배포하는 기능은 켜는 길이 끊겨 있어도 아무 일이 없어 보여서, 켜는 날에야 드러난다.
