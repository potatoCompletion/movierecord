# OpenAPI 스펙(api/openapi.yaml)은 빌드 컨텍스트(backend/) 밖에 있어 BuildKit named context로 받는다.
#   docker build --build-context api=../api -t movierecord .        (backend/ 에서)
# 아래 빈 스테이지는 --build-context api=... 를 주면 그 디렉터리로 대체된다. 빠뜨리면 Docker Hub 에서
# 'api' 이미지를 찾지 않고 이 빈 스테이지를 쓰므로, 아래 COPY 가 openapi.yaml not found 로 바로 실패한다.
FROM scratch AS api

FROM eclipse-temurin:21-jdk AS builder

WORKDIR /app

# 의존성 레이어: 빌드 스크립트·wrapper 만 먼저 복사해 Gradle 배포판·플러그인·라이브러리를 받는다(build.gradle 의 resolveDependencies).
# 이 파일들이 그대로면 BuildKit 이 이 레이어를 캐시에서 재사용하므로, 소스만 바뀐 빌드는 Maven Central 을 다시 부르지 않는다.
# CI·CD 는 이 레이어 캐시를 GitHub Actions 캐시(type=gha)에 남겨 다음 실행에서 쓴다. 로컬 docker build 는 로컬 빌드 캐시를 쓴다.
COPY gradlew settings.gradle build.gradle gradle.properties ./
COPY gradle gradle
RUN chmod +x ./gradlew && ./gradlew resolveDependencies

COPY . .
# build.gradle 은 ../api/openapi.yaml 을 읽는다(/app 기준 → /api).
COPY --from=api openapi.yaml /api/openapi.yaml

RUN chmod +x ./gradlew
RUN ./gradlew clean bootJar -x test


FROM eclipse-temurin:21-jre

# 앱은 root 가 아닌 전용 사용자(고정 UID/GID 10001)로 실행한다. UID 를 고정해 두면 나중에 호스트 디렉터리를
# 마운트할 때 chown 할 대상이 분명하다. 베이스 이미지의 ubuntu 사용자(1000)와 겹치지 않는 값이다.
# 컨테이너가 쓰는 곳은 /tmp 뿐이다(docker-compose.yml 의 JAVA_TOOL_OPTIONS: GC 로그·OOM 힙 덤프, 내장 Tomcat 임시 디렉터리).
# /tmp 는 베이스 이미지에서 누구나 쓸 수 있고(1777), 앱 로그는 표준 출력으로만 나간다. app.jar 는 root 소유로 두어 읽기만 한다.
RUN groupadd --system --gid 10001 movierecord \
    && useradd --system --uid 10001 --gid movierecord --create-home --home-dir /home/movierecord \
        --shell /usr/sbin/nologin movierecord

WORKDIR /app

COPY --from=builder /app/build/libs/*.jar app.jar

EXPOSE 8080

# 숫자로 적어 이미지 메타데이터만 보고도 root 가 아님을 알 수 있게 한다(docker inspect, runAsNonRoot 류 검사).
USER 10001:10001

CMD ["java", "-jar", "app.jar"]
