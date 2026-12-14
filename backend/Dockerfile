# 배포용 Docker 이미지: 이 서버(war)를 어느 컴퓨터에서든 똑같이 실행할 수 있게 "실행 환경째로" 포장한다.
# 만들기: backend 폴더에서 docker build -t macros-app .   (보통은 deploy/compose.yaml이 대신 실행한다)
#
# 두 단계로 나눈다 (multi-stage build)
#   1단계(build): JDK와 Gradle로 war 파일을 만들고, 폴더에 풀어 둔 뒤 화면 파일(JSP)을 미리 컴파일한다.
#   2단계(실행):  풀어 둔 war 폴더와 컴파일한 JSP만 새 이미지에 복사해서 실행한다.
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
# jspcLibs: JSP를 미리 컴파일할 때만 쓰는 라이브러리(Ant)를 build/jspc-libs에 모아 둔다 (war에는 들어가지 않는다, build.gradle)
# --mount=type=cache: Gradle이 내려받은 라이브러리를 빌드가 끝나도 지우지 않고 보관한다
#   → 다음 빌드부터는 다시 내려받지 않아서 빨라진다. (이 보관함은 이미지에는 들어가지 않는다)
# --no-daemon: Gradle을 백그라운드에 띄워 두지 않는다 (한 번 빌드하고 끝나는 컨테이너라 필요 없다)
RUN --mount=type=cache,target=/root/.gradle ./gradlew bootWar jspcLibs --no-daemon
# 만든 war를 /app/war 폴더에 풀어 둔다 (jar -xf: 압축 풀기). 2단계는 war 파일이 아니라 이 폴더를 실행한다 (JM-91)
#   2단계와 같은 /app/war에 푸는 까닭: 아래 JSP 컴파일 결과에 태그 라이브러리 jar의 절대 경로가 적히고, 실행할 때 그 경로로 확인하기 때문
# 왜: war 파일째로 실행하면 Tomcat이 war 안에 든 라이브러리 jar(149개)를 읽는다.
#     war 안의 jar는 따로 열 수 있는 파일이 아니라서, 무엇이 들었는지 목록을 만들려면 jar를 처음부터 끝까지 읽으며
#     안의 클래스 파일을 모두 풀어야 한다. Tomcat은 그 목록을 10초마다 버리고, 화면을 그리다 없는 클래스를 찾을 때마다
#     149개를 다시 풀어서 배포 뒤 회원 화면의 첫 요청이 2 ~ 4초 걸렸다 (docs/troubleshooting/2026-12-13-member-pages-first-request-slow.md)
#     풀어 둔 폴더에서는 jar가 따로 놓인 파일이라, 목록을 jar 끝의 목차에서 바로 읽는다
# set -- ...*.war: 찾은 war 파일들을 $1, $2...로 둔다. 하나가 아니면([ "$#" -eq 1 ]이 거짓) 빌드를 멈춘다
#   (war가 둘이면 jar -xf가 둘째를 "꺼낼 파일 이름"으로 보고 아무것도 풀지 않은 채 끝나, 켜지지 않는 이미지가 만들어진다)
# test -f ...WarLauncher.class: 다 푼 뒤 시작 프로그램이 있는지 확인한다. 없으면 빌드를 멈춘다
RUN set -- /src/build/libs/*.war && [ "$#" -eq 1 ] && mkdir -p /app/war && cd /app/war && jar -xf "$1" \
    && test -f org/springframework/boot/loader/launch/WarLauncher.class
# 화면 파일(JSP)을 미리 컴파일해 /app/jsp에 둔다 (JM-91 2단계)
# 왜: 배포 뒤 회원이 화면을 처음 열면 Tomcat이 그때 JSP를 자바 코드로 바꾸고 컴파일해서 화면마다 0.1 ~ 0.4초(운영은 더)를 더 기다렸다.
#     실행할 때 Tomcat은 /app/jsp에 같은 이름의 클래스가 있고 그 시각이 JSP 파일과 같으면 컴파일하지 않고 그대로 쓴다
# org.apache.jasper.JspC: Tomcat에 들어 있는 JSP 컴파일러를 명령으로 실행한다 (실행 중에 컴파일하는 것과 같은 프로그램)
#   -uriroot: 풀어 둔 war 폴더 / -d: 결과를 둘 폴더 / -compile: 자바 코드에서 클래스까지 만든다
#   -failFast: JSP 하나라도 틀리면 거기서 멈춘다 / -die1: 그때 실패 코드 1로 끝나 빌드를 멈춘다 (없으면 틀려도 성공으로 끝난다)
#   -smap -mapped: 실행 중에 컴파일할 때와 같게 만든다. -smap은 오류가 난 JSP의 줄 번호를 찾는 정보(SMAP)를 클래스에 넣는다
#     (없으면 운영에서 화면 오류가 나도 JSP 몇째 줄인지 알 수 없다), -mapped는 HTML을 줄마다 따로 쓴다 (나오는 HTML은 같다)
# find ... -delete: 클래스를 만들고 남은 자바 코드는 실행에 쓰지 않아 지운다
# test ...: 컴파일한 JSP 클래스 수가 JSP 파일 수와 같은지 확인한다. 다르면 빌드를 멈춘다
# TZ=Asia/Seoul: 운영(deploy/compose.yaml의 TZ)과 같은 시간대로 컴파일한다. 컴파일 결과에는 JSTL jar 안 태그 설명 파일(c.tld 등)의 시각이 적히는데,
#   그 jar는 시각을 시간대 없이 적어 두어서 읽는 시간대마다 값이 다르다 (UTC와 서울이 9시간 차이). 실행할 때 값이 다르면 Tomcat이 다시 컴파일한다
RUN TZ=Asia/Seoul java -cp "/app/war/WEB-INF/lib/*:/src/build/jspc-libs/*" org.apache.jasper.JspC -uriroot /app/war -d /app/jsp -compile -failFast -die1 -smap -mapped \
    && find /app/jsp -name '*.java' -delete \
    && test "$(find /app/jsp -name '*_jsp.class' | wc -l)" -eq "$(find /app/war -name '*.jsp' | wc -l)"

# ---- 2단계: 실행 ----
FROM amazoncorretto:17-alpine
WORKDIR /app
# 관리자(root)가 아닌 일반 사용자 app을 만들어 그 권한으로 실행한다.
# 서버 프로그램에 빈틈이 있어 누가 들어오더라도 컨테이너 안에서 할 수 있는 일을 줄인다.
# uploads: 사진을 S3 대신 폴더에 저장할 때(내 PC에서 시험할 때) 쓰는 폴더. app 사용자가 쓸 수 있게 주인을 바꿔 둔다.
RUN addgroup -S app && adduser -S app -G app && mkdir uploads && chown app:app uploads
# 서울 시각. 운영은 compose.yaml이 TZ를 다시 넣지만, 이미지만으로도 JSP를 미리 컴파일한 시간대와 같게 둔다 (1단계 JspC의 TZ 참고)
ENV TZ=Asia/Seoul
# 1단계(build)에서 풀어 둔 war 폴더만 가져온다. 파일의 주인은 root 그대로라 app 사용자는 읽기만 한다
COPY --from=build /app/war war
# 미리 컴파일한 JSP 클래스를 가져온다. 주인을 app으로 바꾸는 까닭: Tomcat은 JSP 작업 폴더에 쓸 수 없으면 JSP를 아예 그리지 못한다 (모든 화면 500).
#   또 미리 컴파일한 클래스가 없거나 맞지 않는 화면은 실행 중에 이 폴더에 컴파일한다 (COPY는 파일의 시각을 그대로 옮긴다)
COPY --from=build --chown=app:app /app/jsp jsp
USER app
# 이 컨테이너가 8080번으로 요청을 받는다는 표시 (실제로 밖에 여는 것은 compose.yaml이 정한다)
EXPOSE 8080
# 컨테이너가 켜지면 실행할 명령. 메모리 같은 JVM 옵션은 compose.yaml의 JAVA_TOOL_OPTIONS로 넣는다.
# WarLauncher: Spring Boot가 war 안에 넣어 둔 시작 프로그램이다. java -jar app.war가 하던 일을 풀어 둔 폴더에서 똑같이 한다
#   (-cp /app/war: 풀어 둔 폴더에서 시작 프로그램을 찾는다. 화면 파일(JSP)의 뿌리도 이 폴더가 된다)
# -Dserver.servlet.jsp.init-parameters.scratchdir=/app/jsp: JSP 작업 폴더를 미리 컴파일해 둔 폴더로 정한다 (정하지 않으면 켤 때마다 새로 만드는 빈 임시 폴더)
ENTRYPOINT ["java", "-Dserver.servlet.jsp.init-parameters.scratchdir=/app/jsp", "-cp", "/app/war", "org.springframework.boot.loader.launch.WarLauncher"]
