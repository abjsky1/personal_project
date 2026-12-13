# 배포용 Docker 이미지: 이 서버(war)를 어느 컴퓨터에서든 똑같이 실행할 수 있게 "실행 환경째로" 포장한다.
# 만들기: backend 폴더에서 docker build -t macros-app .   (보통은 deploy/compose.yaml이 대신 실행한다)
#
# 두 단계로 나눈다 (multi-stage build)
#   1단계(build): JDK와 Gradle로 war 파일을 만들고, 폴더에 풀어 둔다.
#   2단계(실행):  풀어 둔 war 폴더만 새 이미지에 복사해서 실행한다.
#   → 소스 코드, Gradle, 빌드 중에 받은 라이브러리 캐시는 최종 이미지에 남지 않아서 이미지가 가볍고, 서버에 소스가 올라가지 않는다.

# ---- 1단계: war 만들기 ----
# amazoncorretto:17-alpine: build.gradle의 toolchain과 같은 Amazon Corretto 17. alpine = 아주 작은 리눅스
# AS build: 이 단계에 이름을 붙인다 (2단계에서 "build 단계의 파일을 가져와"라고 부를 때 쓴다)
FROM amazoncorretto:17-alpine AS build
# 컨테이너 안의 작업 폴더 (없으면 만든다)
WORKDIR /src
# backend 폴더를 통째로 복사한다 (.dockerignore에 적은 build, 테스트 코드 등은 빼고)
COPY . .
# bootWar: 실행 가능한 war 하나만 만든다 (테스트는 CI가 push마다 이미 돌린다)
# --mount=type=cache: Gradle이 내려받은 라이브러리를 빌드가 끝나도 지우지 않고 보관한다
#   → 다음 빌드부터는 다시 내려받지 않아서 빨라진다. (이 보관함은 이미지에는 들어가지 않는다)
# --no-daemon: Gradle을 백그라운드에 띄워 두지 않는다 (한 번 빌드하고 끝나는 컨테이너라 필요 없다)
RUN --mount=type=cache,target=/root/.gradle ./gradlew bootWar --no-daemon
# 만든 war를 /war 폴더에 풀어 둔다 (jar -xf: 압축 풀기). 2단계는 war 파일이 아니라 이 폴더를 실행한다 (JM-91)
# 왜: war 파일째로 실행하면 Tomcat이 war 안에 든 라이브러리 jar(149개)를 읽는다.
#     war 안의 jar는 따로 열 수 있는 파일이 아니라서, 무엇이 들었는지 목록을 만들려면 jar를 처음부터 끝까지 읽으며
#     안의 클래스 파일을 모두 풀어야 한다. Tomcat은 그 목록을 10초마다 버리고, 화면을 그리다 없는 클래스를 찾을 때마다
#     149개를 다시 풀어서 배포 뒤 회원 화면의 첫 요청이 2 ~ 4초 걸렸다 (docs/troubleshooting/2026-12-13-member-pages-first-request-slow.md)
#     풀어 둔 폴더에서는 jar가 따로 놓인 파일이라, 목록을 jar 끝의 목차에서 바로 읽는다
# set -- ...*.war: 찾은 war 파일들을 $1, $2...로 둔다. 하나가 아니면([ "$#" -eq 1 ]이 거짓) 빌드를 멈춘다
#   (war가 둘이면 jar -xf가 둘째를 "꺼낼 파일 이름"으로 보고 아무것도 풀지 않은 채 끝나, 켜지지 않는 이미지가 만들어진다)
# test -f ...WarLauncher.class: 다 푼 뒤 시작 프로그램이 있는지 확인한다. 없으면 빌드를 멈춘다
RUN set -- /src/build/libs/*.war && [ "$#" -eq 1 ] && mkdir /war && cd /war && jar -xf "$1" \
    && test -f org/springframework/boot/loader/launch/WarLauncher.class

# ---- 2단계: 실행 ----
FROM amazoncorretto:17-alpine
WORKDIR /app
# 관리자(root)가 아닌 일반 사용자 app을 만들어 그 권한으로 실행한다.
# 서버 프로그램에 빈틈이 있어 누가 들어오더라도 컨테이너 안에서 할 수 있는 일을 줄인다.
# uploads: 사진을 S3 대신 폴더에 저장할 때(내 PC에서 시험할 때) 쓰는 폴더. app 사용자가 쓸 수 있게 주인을 바꿔 둔다.
RUN addgroup -S app && adduser -S app -G app && mkdir uploads && chown app:app uploads
# 1단계(build)에서 풀어 둔 war 폴더만 가져온다. 파일의 주인은 root 그대로라 app 사용자는 읽기만 한다
COPY --from=build /war war
USER app
# 이 컨테이너가 8080번으로 요청을 받는다는 표시 (실제로 밖에 여는 것은 compose.yaml이 정한다)
EXPOSE 8080
# 컨테이너가 켜지면 실행할 명령. 메모리 같은 JVM 옵션은 compose.yaml의 JAVA_TOOL_OPTIONS로 넣는다.
# WarLauncher: Spring Boot가 war 안에 넣어 둔 시작 프로그램이다. java -jar app.war가 하던 일을 풀어 둔 폴더에서 똑같이 한다
#   (-cp /app/war: 풀어 둔 폴더에서 시작 프로그램을 찾는다. 화면 파일(JSP)의 뿌리도 이 폴더가 된다)
ENTRYPOINT ["java", "-cp", "/app/war", "org.springframework.boot.loader.launch.WarLauncher"]
