# 웹 이미지: 운영 nginx 컨테이너 이미지(nginx:stable + React SPA 정적 파일).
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

# 이미지를 단독으로 띄울 때 쓰는 최소 설정. 운영에서는 compose 가 이 경로에 nginx/default.conf 를 마운트해 덮어쓴다.
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/frontend/dist /usr/share/nginx/html

EXPOSE 80
