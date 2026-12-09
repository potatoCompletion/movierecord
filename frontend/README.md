# frontend — 무라벨 React SPA

Thymeleaf 화면을 옮기고 있는 React SPA입니다. 지금은 인물 상세(`/person/:personId`)만 옮겼습니다. 설계는 [docs/spa-migration](../docs/spa-migration/README.md)에 있고, 디자인 토큰은 [design-direction.md](../docs/spa-migration/design-direction.md)("영사실")를 따릅니다.

Vite, React, TypeScript(strict), React Router, TanStack Query를 씁니다. API 클라이언트는 [orval](https://orval.dev)로 `api/openapi.yaml`에서 생성합니다.

## 필요한 것

- Node.js 22.22 이상(`.nvmrc`). `nvm use`로 맞춥니다.
- 로컬 백엔드. 실행 방법은 [루트 README](../README.md#로컬-실행)를 봅니다.

## 로컬 실행

```bash
# 1) 백엔드를 8080 에서 띄운다
cd backend
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun

# 2) 다른 터미널에서 프론트 개발 서버를 띄운다
cd frontend
npm ci
npm run dev
```

http://localhost:5173/person/287 처럼 엽니다. Vite 개발 서버가 `/api` 요청을 `http://localhost:8080`으로 넘기므로 CORS 설정이 필요 없습니다.

## 스크립트

| 명령 | 하는 일 |
|------|---------|
| `npm run dev` | 개발 서버(5173) |
| `npm run build` | 타입 검사 후 `dist/`에 정적 파일을 만듭니다 |
| `npm run preview` | 빌드 결과를 로컬에서 띄웁니다 |
| `npm run lint` | ESLint(typescript-eslint strict, 타입 정보 사용) |
| `npm run typecheck` | `tsc -b` |
| `npm test` | Vitest + Testing Library(jsdom) |
| `npm run generate` | API 클라이언트 생성 |

## API 코드 생성

- 입력은 `../api/openapi.yaml`, 설정은 [orval.config.ts](orval.config.ts)입니다.
- 출력은 `src/api/generated/`입니다. 태그별 react-query 훅(`useGetPerson` 등)과 모델 타입이 들어갑니다. **커밋하지 않습니다**(`.gitignore`).
- `dev`, `build`, `test`, `typecheck`, `lint` 전에 npm의 `pre*` 스크립트가 자동으로 다시 생성합니다. 스펙을 바꾸면 그대로 다시 실행하면 됩니다.
- 모든 요청은 [src/api/http.ts](src/api/http.ts)의 `customFetch`를 거칩니다. 2xx가 아니면 `ApiError`를 던지고, 서버가 보낸 `application/problem+json` 본문(스펙의 `Problem`)과 `Retry-After`를 담습니다. 훅의 `error` 타입도 `ApiError<Problem>`입니다.
- 자동 재시도는 네트워크 오류와 503이 아닌 5xx에 한 번만 합니다. 404와 503은 화면에서 사용자가 직접 다시 시도합니다.

## 구조

```text
src/
  api/          http.ts(fetch 래퍼), generated/(생성물, 커밋 안 함)
  app/          라우터, AppShell(헤더·푸터), QueryClient 설정
  components/   SiteHeader, DetailHero, PosterCard, ErrorState, Skeleton, Button ... (CSS Modules)
  pages/        라우트별 화면과 테스트
  styles/       tokens.css(디자인 토큰), base.css, index.css(@layer 순서와 서체)
  test/         테스트 설정, 생성 타입으로 검사되는 목 응답
```

- CSS는 `@layer reset, tokens, base, components, utilities` 순서를 고정합니다. 컴포넌트 CSS Module은 `@layer components` 안에 씁니다.
- 서체(Pretendard, Hahmlet)는 npm 패키지로 셀프 호스팅합니다. 외부 CDN을 쓰지 않습니다.
- 이미지는 API가 준 TMDB CDN URL을 그대로 씁니다. 클라이언트에서 URL을 조립하지 않고, `dangerouslySetInnerHTML`을 쓰지 않습니다.
- 아직 SPA로 옮기지 않은 화면(홈, 영화·TV 상세, 검색, 로그인 등)으로는 일반 `<a>` 링크로 이동합니다.

## Docker (웹 이미지)

운영 nginx 컨테이너가 이 이미지를 씁니다. CD가 커밋마다 `ghcr.io/potatocompletion/movierecord-web:<커밋 SHA>`로 올리고, `docker-compose.yml`의 `nginx` 서비스가 받습니다. 배포·롤백 동작은 [docs/deploy.md](../docs/deploy.md#웹-이미지-nginx--spa)를 봅니다. 저장소 루트에서 빌드합니다.

```bash
docker build --build-context api=api -t movierecord-web frontend
```

Node 단계에서 `dist/`를 만들고 `nginx:stable` 이미지의 `/usr/share/nginx/html`에 넣습니다. 빌드 자산은 `dist/spa-assets/`에 들어갑니다(`vite.config.ts`의 `build.assetsDir`).

- 이미지 안의 [nginx.conf](nginx.conf)는 이미지를 단독으로 띄울 때 쓰는 최소 설정(SPA fallback)입니다.
- 운영에서는 compose가 같은 자리에 [nginx/default.conf](../nginx/default.conf)를, `/etc/nginx/snippets/`에 [nginx/snippets/](../nginx/snippets/)를 마운트합니다. 운영 라우팅·보안 헤더는 그 파일들이 정합니다.
- 운영 설정으로 띄워 라우팅과 헤더를 확인하는 스모크 테스트가 있습니다(CI `frontend` 잡이 실행). Docker가 있으면 로컬에서도 돌릴 수 있습니다.

```bash
docker build --build-context api=api -t movierecord-web:local frontend
bash scripts/ci/web-smoke.sh movierecord-web:local
```

## 헤더

[SiteHeader](src/components/SiteHeader/SiteHeader.tsx)는 서버 렌더링 화면의 공통 헤더(`backend/src/main/resources/templates/fragments/layout.html`)와 같은 구성·문구를 둡니다.

- 로고(서버와 같은 `/images/murabel_logo.png`, alt `Murabel`, 높이 100px·좁은 화면 70px) → `/`, 메뉴 링크(홈 `/`, 감상평 `/records`, 마이페이지 `/my-page`), 로그인 링크 `/auth/login`. 모두 일반 `<a>`(전체 페이지 이동)입니다. 로고는 Spring 정적 경로라 nginx가 Spring으로 넘기고, 같은 출처라 CSP `img-src 'self'`로 허용됩니다.
- 검색은 서버 검색 화면으로 `GET /search?q=`를 제출하는 폼입니다. 서버 헤더처럼 앞뒤 공백을 지우고 빈 검색어는 보내지 않습니다. 자동완성 드롭다운은 아직 옮기지 않았습니다.
- 로그인 상태(닉네임·로그아웃)는 표시하지 않습니다. `/api/me`가 생긴 뒤 붙입니다.

서버 헤더와 다른 점:

- 모바일 서랍 메뉴(햄버거 버튼)와 하단 탭 바를 옮기지 않았습니다. 같은 메뉴 링크를 헤더 안에 두고, 좁은 화면에서는 로고·로그인 / 검색 / 메뉴 세 줄로 쌓습니다(헤더는 900px 이상에서만 고정).
- 로그인 상태에 따른 표시(닉네임, 아바타, 마이페이지·관리자 버튼, 로그아웃)가 없습니다. 로그인한 사용자에게도 "로그인" 링크가 보입니다. `/api/me` 이후 작업입니다.
- 검색 자동완성 드롭다운이 없습니다. 제출하면 서버 검색 화면으로 이동합니다.

## nginx 전환 체크리스트 (적용됨)

운영 nginx(`nginx/default.conf`)를 이 이미지로 바꾸면서 아래를 모두 적용했습니다. SPA로 옮기는 화면을 늘릴 때도 같은 규칙을 따릅니다.

- **`add_header` 상속**: `location`에 `add_header`가 하나라도 있으면 바깥(server) 블록의 `add_header`를 물려받지 않습니다. 보안 헤더를 [nginx/snippets/spa-security-headers.conf](../nginx/snippets/spa-security-headers.conf)로 빼고 `add_header`를 쓰는 SPA `location`(`/person/`, `/spa-assets/`)마다 include합니다. Spring으로 프록시하는 `location`에는 넣지 않습니다(Spring Security가 붙이므로 중복).
- **보안 헤더**: SPA HTML은 nginx가 직접 주므로 Spring Security가 지금 붙이는 것과 같은 값(`X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, `X-XSS-Protection: 0`, `Strict-Transport-Security`)을 nginx에서 붙입니다. 여기에 `Referrer-Policy`와 CSP를 더합니다.
- **SPA fallback 범위**: `location /`에는 `try_files`를 두지 않습니다. 옮긴 접두사에만 둡니다(`location ^~ /person/`, `try_files $uri /index.html =404`). `=404`를 마지막에 둬서 `/index.html`이 location 안에서 바로 서빙되고 Spring 프록시로 내부 리다이렉트되지 않습니다. `index.html`은 `Cache-Control: no-cache`입니다. 나머지 경로와 `/api/`는 계속 Spring으로 보냅니다.
- **자산 경로**: `location ^~ /spa-assets/`를 이미지의 정적 파일로 보내고 `Cache-Control: public, max-age=31536000, immutable`로 캐시합니다(해시 파일명). 없는 파일은 404이고 오래 캐시하지 않습니다. JS·CSS는 gzip으로 보냅니다. Spring 정적 경로(`/css/`, `/js/`, `/images/`)와 겹치지 않습니다.
- **CSP**: `img-src`에 `https://image.tmdb.org`를 넣었습니다. 클라이언트도 이 출처의 이미지만 그립니다(`src/lib/imageUrl.ts`). 빌드가 작은 서체 조각을 `data:` URI로 인라인하므로 `font-src`에 `data:`가 있습니다. 새 외부 출처(이미지·API·서체)를 쓰게 되면 이 파일의 CSP를 같이 고칩니다.
