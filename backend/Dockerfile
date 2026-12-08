# OpenAPI 스펙(api/openapi.yaml)은 빌드 컨텍스트(backend/) 밖에 있어 BuildKit named context로 받는다.
#   docker build --build-context api=../api -t movierecord .        (backend/ 에서)
# 아래 빈 스테이지는 --build-context api=... 를 주면 그 디렉터리로 대체된다. 빠뜨리면 Docker Hub 에서
# 'api' 이미지를 찾지 않고 이 빈 스테이지를 쓰므로, 아래 COPY 가 openapi.yaml not found 로 바로 실패한다.
FROM scratch AS api

FROM eclipse-temurin:21-jdk AS builder

WORKDIR /app

COPY . .
# build.gradle 은 ../api/openapi.yaml 을 읽는다(/app 기준 → /api).
COPY --from=api openapi.yaml /api/openapi.yaml

RUN chmod +x ./gradlew
RUN ./gradlew clean bootJar -x test


FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=builder /app/build/libs/*.jar app.jar

EXPOSE 8080

CMD ["java", "-jar", "app.jar"]
