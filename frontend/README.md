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
  app/          라우터, AppShell(헤더·푸터 자리), QueryClient 설정
  components/   DetailHero, PosterCard, ErrorState, Skeleton, Button ... (CSS Modules)
  pages/        라우트별 화면과 테스트
  styles/       tokens.css(디자인 토큰), base.css, index.css(@layer 순서와 서체)
  test/         테스트 설정, 생성 타입으로 검사되는 목 응답
```

- CSS는 `@layer reset, tokens, base, components, utilities` 순서를 고정합니다. 컴포넌트 CSS Module은 `@layer components` 안에 씁니다.
- 서체(Pretendard, Hahmlet)는 npm 패키지로 셀프 호스팅합니다. 외부 CDN을 쓰지 않습니다.
- 이미지는 API가 준 TMDB CDN URL을 그대로 씁니다. 클라이언트에서 URL을 조립하지 않고, `dangerouslySetInnerHTML`을 쓰지 않습니다.
- 아직 SPA로 옮기지 않은 화면(홈, 영화·TV 상세)으로는 일반 `<a>` 링크로 이동합니다.

## Docker

배포에는 아직 연결하지 않았습니다. 저장소 루트에서 빌드합니다.

```bash
docker build --build-context api=api -t movierecord-frontend frontend
```

Node 단계에서 `dist/`를 만들고 `nginx:stable` 이미지의 `/usr/share/nginx/html`에 넣습니다. 빌드 자산은 `dist/spa-assets/`에 들어갑니다(`vite.config.ts`의 `build.assetsDir`). 이미지 안의 [nginx.conf](nginx.conf)는 단독 확인용 최소 설정(SPA fallback)이고, 운영 nginx 전환은 별도 PR에서 합니다.

## nginx 전환 시 체크리스트

운영 nginx(`nginx/default.conf`)를 이 이미지로 바꾸고 화면을 SPA로 보낼 때 확인할 것입니다. 지금 운영 설정에는 적용하지 않았습니다.

- **`add_header` 상속**: `location`에 `add_header`가 하나라도 있으면 바깥(server) 블록의 `add_header`를 물려받지 않습니다. 보안 헤더를 include 파일로 빼고 `add_header`를 쓰는 모든 `location`에서 include합니다.
- **보안 헤더**: 지금은 HTML을 Spring이 내려서 Spring Security의 보안 헤더(`X-Frame-Options`, `X-Content-Type-Options` 등)가 붙습니다. SPA HTML은 nginx가 직접 주므로 같은 헤더를 nginx에서 붙여야 합니다.
- **SPA fallback 범위**: `location /`에 `try_files ... /index.html`을 두지 않습니다. 옮긴 접두사에만 둡니다(예: `location ^~ /person/`). 나머지는 계속 Spring으로 보냅니다.
- **자산 경로**: `location ^~ /spa-assets/`를 이미지의 정적 파일로 보내고, 해시 파일명이므로 오래 캐시합니다. Spring 정적 경로(`/css/`, `/js/`, `/images/`)와 겹치지 않습니다.
- **CSP**: `img-src`에 `https://image.tmdb.org`를 넣습니다. 클라이언트도 이 출처의 이미지만 그립니다(`src/lib/imageUrl.ts`).
