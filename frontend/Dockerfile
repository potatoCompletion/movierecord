# React SPA 정적 파일 이미지. 아직 배포에 연결하지 않았다(운영 nginx 전환은 별도 PR).
# OpenAPI 스펙(api/openapi.yaml)은 빌드 컨텍스트(frontend/) 밖에 있어 BuildKit named context 로 받는다.
#   docker build --build-context api=api -t movierecord-frontend frontend        (저장소 루트에서)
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

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/frontend/dist /usr/share/nginx/html

EXPOSE 80
