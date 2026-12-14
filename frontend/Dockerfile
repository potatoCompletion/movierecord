# 웹 이미지: 운영 nginx 컨테이너 이미지(nginx:stable + React SPA 정적 파일, 비root UID 10002 로 실행).
# CD 가 ghcr.io/potatocompletion/movierecord-web:<커밋 SHA> 로 올리고 docker-compose.yml 의 nginx 서비스가 쓴다.
# 운영 설정(nginx/default.conf, nginx/snippets/)은 이미지에 굽지 않고 compose 가 마운트한다.
# OpenAPI 스펙(api/openapi.yaml)은 빌드 컨텍스트(frontend/) 밖에 있어 BuildKit named context 로 받는다.
#   docker build --build-context api=api -t movierecord-web frontend        (저장소 루트에서)
# 아래 빈 스테이지는 --build-context api=... 를 주면 그 디렉터리로 대체된다. 빠뜨리면 이 빈 스테이지를 쓰므로
# 아래 COPY 가 openapi.yaml not found 로 바로 실패한다(backend/Dockerfile 과 같은 방식).
FROM scratch AS api

FROM node:22-slim AS builder

WORKDIR /app/frontend

COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY . .
# orval.config.ts 는 ../api/openapi.yaml 을 읽는다(/app/frontend 기준 → /app/api).
COPY --from=api openapi.yaml /app/api/openapi.yaml

# prebuild 가 API 클라이언트를 생성한 뒤 타입 검사와 vite build 를 한다.
RUN npm run build


FROM nginx:stable

# nginx 는 마스터 프로세스까지 root 가 아닌 전용 사용자(고정 UID/GID 10002)로 실행한다. 앱 이미지(10001)와 겹치지 않게 하고,
# 베이스 이미지의 nginx 사용자(101)는 쓰지 않는다. 운영 호스트의 인증서 파일은 이 GID 에 읽기 권한을 주므로(docs/deploy.md
# "실행 사용자"), 호스트의 시스템 그룹과 겹치기 쉬운 낮은 번호를 피한다.
# - 1024 미만 포트에 바인드할 수 없으므로 컨테이너 안에서는 8080(http)·8443(https)으로 듣는다. 호스트 80·443 은 compose 가 매핑한다.
# - user 지시어는 root 마스터일 때만 의미가 있어(아니면 경고) 지운다. worker 도 같은 사용자로 돈다.
# - pid 파일은 root 만 쓸 수 있는 /run 대신 /tmp/nginx.pid 에 둔다(scripts/deploy.sh 의 기동 확인이 이 경로를 본다).
# - 요청 본문·프록시 임시 파일 경로(/var/cache/nginx/*_temp)는 nginx 가 기동할 때(nginx -t 포함) 만들므로 이 사용자에게 준다.
# 설정 파일·정적 파일은 root 소유로 두어 읽기만 한다.
RUN set -eux; \
    groupadd --system --gid 10002 movierecord-web; \
    useradd --system --uid 10002 --gid movierecord-web --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin movierecord-web; \
    sed -i -e '/^user[[:space:]]/d' -e 's|^pid[[:space:]].*|pid /tmp/nginx.pid;|' /etc/nginx/nginx.conf; \
    grep -q '^pid /tmp/nginx.pid;$' /etc/nginx/nginx.conf; \
    if grep -q '^user[[:space:]]' /etc/nginx/nginx.conf; then exit 1; fi; \
    mkdir -p /var/cache/nginx; \
    chown -R 10002:10002 /var/cache/nginx

# 이미지를 단독으로 띄울 때 쓰는 최소 설정. 운영에서는 compose 가 이 경로에 nginx/default.conf 를 마운트해 덮어쓴다.
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/frontend/dist /usr/share/nginx/html

EXPOSE 8080 8443

# 숫자로 적어 이미지 메타데이터만 보고도 root 가 아님을 알 수 있게 한다(앱 이미지와 같은 방식).
USER 10002:10002
