# frontend — 무라벨 React SPA

Thymeleaf 화면을 옮긴 React SPA입니다. 홈(`/`), 검색(`/search?q=`), 영화·TV·인물 상세(`/movie/:movieId`, `/tv/:tvId`, `/person/:personId`), 감상평 목록·상세·작성·수정(`/records`, `/records/:recordId`, `/records/new`, `/records/:recordId/edit`), 마이페이지(`/my-page`, `/my-page/records`, `/my-page/profile`), 관리자 회원 관리(`/admin/members`)와 로그인·회원가입(`/auth/login`, `/auth/signup`)이 있습니다. 화면은 모두 옮겼고 서버 렌더링 코드(Thymeleaf 템플릿·정적 파일·화면 컨트롤러)는 정리 단계에서 지웠습니다. 설계는 [docs/spa-migration](../docs/spa-migration/README.md)에 있고, 디자인 토큰은 [design-direction.md](../docs/spa-migration/design-direction.md)("영사실")를 따릅니다.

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

http://localhost:5173/person/287, http://localhost:5173/auth/login 처럼 엽니다. Vite 개발 서버가 `/api` 요청을 `http://localhost:8080`으로 넘기므로 CORS 설정이 필요 없습니다. 헤더·푸터 로고(`/images/*`)는 [public/images/](public/images/)의 파일이라 개발 서버가 직접 줍니다.

- 로그인 쿠키는 5173 에서 받으므로 SPA 화면끼리는 로그인 상태가 이어집니다. 8080 의 Spring 은 화면을 그리지 않습니다(`/api/**`, OAuth2 리다이렉트, 로그아웃 대체 경로 `POST /auth/logout`만 받습니다).
- 그래서 8080 에서 `/auth/login` 같은 화면 주소를 열면 404(`Problem` JSON)입니다. 화면과 로그인은 5173 에서 엽니다.
- 소셜 로그인(`/oauth2/*`)은 Vite 가 넘기지 않습니다. 로컬에서 확인하려면 8080 에서 시작하고 IdP 콘솔 설정이 필요합니다(확인 필요).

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
- `customFetch`는 상태를 바꾸는 요청에 CSRF 헤더(`X-XSRF-TOKEN`)를 붙이고, 401 이면 토큰 재발급을 탭 안·탭 사이에서 한 번만 해 원 요청을 한 번 다시 보냅니다. 규칙은 [docs/auth.md 4장](../docs/auth.md#4-spa-로그인회원가입-화면)에 있습니다.
- 자동 재시도는 네트워크 오류와 503이 아닌 5xx에 한 번만 합니다. 404와 503은 화면에서 사용자가 직접 다시 시도합니다.

## 구조

```text
src/
  api/          http.ts(fetch 래퍼: CSRF, silent refresh), generated/(생성물, 커밋 안 함)
  app/          라우터, AppShell(헤더·푸터), QueryClient 설정
  auth/         로그인 상태(GET /api/me 쿼리, 세션 만료 시 캐시 비우기), 로그인이 필요한 화면의 문(RequireUser)
  components/   SiteHeader, AuthCard, FormField, FormMessage, DetailHero, PosterCard, ErrorState, Skeleton, Button ... (CSS Modules)
  pages/        라우트별 화면과 테스트
  styles/       tokens.css(디자인 토큰), base.css, index.css(@layer 순서와 서체)
  test/         테스트 설정, 생성 타입으로 검사되는 목 응답
```

- CSS는 `@layer reset, tokens, base, components, utilities` 순서를 고정합니다. 컴포넌트 CSS Module은 `@layer components` 안에 씁니다.
- 서체(Pretendard, Hahmlet)는 npm 패키지로 셀프 호스팅합니다. 외부 CDN을 쓰지 않습니다.
- 이미지는 API가 준 TMDB CDN URL을 그대로 씁니다. 예외는 포스터 경로만 있는 감상평 작성 화면(쿼리, 임시 저장)이고, `src/lib/imageUrl.ts`의 `posterUrlFromPath`가 고정된 TMDB 주소와 허용된 파일 이름으로만 만듭니다. `dangerouslySetInnerHTML`을 쓰지 않습니다.
- 화면 사이는 라우터 `Link`(버튼 모양은 `ButtonRouterLink`)로 이동합니다. Spring 으로 가는 주소(`/oauth2/*` 등)만 일반 `<a>` 링크를 씁니다.
- 홈 레일의 포스터를 누르면 그 포스터가 상세 화면의 포스터 자리로 이어집니다. React `<ViewTransition>`으로 만들었고 이름·링크 state·검사는 `src/lib/posterTransition.ts`, 길이·가속은 `src/styles/viewTransitions.css`에 있습니다. 라우터의 deprecated `viewTransition` prop과 `useTransitions={false}`는 쓰지 않습니다. 자세한 규칙은 [design-direction.md 2-8 "페이지 전환"](../docs/spa-migration/design-direction.md#2-8-모션)을 봅니다.
- 확인 창은 `ConfirmDialog`(포커스, Esc, 요청 중 닫기 방지), 탭 모양 링크는 `TabLinks`, 펼침 메뉴는 `lib/useDisclosure.ts`를 함께 씁니다.
- 소셜 회원의 `username`에는 소셜 계정 번호가 들어 있어 관리자 화면에 보이지 않습니다. 회원의 아이디와 닉네임은 `pages/admin/memberModel.ts`의 함수로만 꺼냅니다.
- 감상평 임시 저장은 `src/lib/draftStorage.ts`가 맡습니다. 값의 모양(`RecordFormValues`)을 바꾸면 `DRAFT_VERSION`을 올리고, 키 이름(`DRAFT_KEY_PREFIX`, `DRAFTS_CLEARED_AT_KEY`)은 이미 배포된 브라우저에 남아 있으므로 바꾸지 않습니다(바꾸면 예전 임시 저장을 읽지도 지우지도 못합니다. `draftStorage.test.ts`가 이름을 고정합니다).
- 홈의 가로 레일은 라이브러리 없이 CSS scroll-snap 으로 만들었습니다(`src/pages/home/Rail.tsx`). 마우스를 쓰는 넓은 화면에서는 좌우 버튼이 늘 흐리게 보이고, 레일이 처음 화면에 들어올 때 한 번 포스터가 차례로 등장합니다(`useRailEntrance.ts`, 움직임 줄이기를 켜면 등장하지 않음). 스포트라이트는 8초마다 넘기고 정지 버튼이 있으며, 움직임 줄이기를 켜면 자동으로 넘기지 않습니다.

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

[SiteHeader](src/components/SiteHeader/SiteHeader.tsx)는 서버 렌더링 시절의 공통 헤더와 같은 구성·문구를 이어받았습니다(그 템플릿은 정리 단계에서 지웠습니다).

- 로고(`/images/murabel_logo.png`, alt `Murabel`, 높이 100px·좁은 화면 70px) → `/`, 메뉴 링크(홈 `/`, 감상평 `/records`, 마이페이지 `/my-page`). 모두 SPA 화면이라 라우터 `Link`로 이동하고 페이지를 다시 받지 않습니다. 로고 파일은 [public/images/](public/images/)에 있어 빌드 결과(`dist/images/`)에 들어가고, 운영 nginx가 이미지 안의 파일을 바로 줍니다. 같은 출처라 CSP `img-src 'self'`로 허용됩니다.
- 검색은 SPA 검색 화면(`/search?q=`)으로 라우터 이동합니다(폼의 `action`·`method`는 스크립트가 없을 때를 위해 같은 주소로 둡니다). 서버 헤더처럼 앞뒤 공백을 지우고 빈 검색어는 보내지 않습니다. 자동완성 드롭다운은 아직 옮기지 않았습니다.
- 좁은 화면(600px 미만)에서는 메뉴 줄에 같은 링크가 있으므로 계정 영역의 마이페이지를 숨기고, 로고 칸이 먼저 폭을 잡은 뒤 계정 영역이 남은 폭에서 줄바꿈합니다.
- 계정 영역은 `GET /api/me`로 정합니다([HeaderAccount](src/components/SiteHeader/HeaderAccount.tsx)). 로그인하면 닉네임, 마이페이지, 관리자 페이지(ADMIN 만, `/admin/members`), 로그아웃 버튼. 아니면 로그인 링크(`/auth/login?next=<지금 화면>`, SPA 로그인 화면으로 라우터 이동, 로그인 화면에서는 숨김). 확인 중이거나 확인이 실패했으면(429·5xx) 자리만 잡아 둡니다(로그인 상태를 모르므로 로그인 링크도 두지 않음).
- 로그아웃은 `POST /api/auth/logout`이 성공해야 감상평 임시 저장을 지우고 `/`로 전체 이동합니다. 실패하면 헤더에 오류를 알리고 로그인 상태를 그대로 둡니다.

서버 헤더와 다른 점:

- 모바일 서랍 메뉴(햄버거 버튼)와 하단 탭 바를 옮기지 않았습니다. 같은 메뉴 링크를 헤더 안에 두고, 좁은 화면에서는 로고·로그인 / 검색 / 메뉴 세 줄로 쌓습니다(헤더는 900px 이상에서만 고정).
- 아바타(닉네임 첫 글자)는 옮기지 않았습니다. 닉네임은 메뉴와 구분되도록 굵게 둡니다.
- 검색 자동완성 드롭다운이 없습니다. 제출하면 SPA 검색 화면(`/search?q=`)으로 라우터 이동합니다.

## nginx 전환 체크리스트 (적용됨)

운영 nginx(`nginx/default.conf`)를 이 이미지로 바꾸면서 아래를 모두 적용했습니다. SPA로 옮기는 화면을 늘릴 때도 같은 규칙을 따릅니다.

- **`add_header` 상속**: `location`에 `add_header`가 하나라도 있으면 바깥(server) 블록의 `add_header`를 물려받지 않습니다. 보안 헤더를 [nginx/snippets/spa-security-headers.conf](../nginx/snippets/spa-security-headers.conf)로 빼고 `add_header`를 쓰는 SPA `location`(`= /`, `/person/`, `/movie/`, `/tv/`, `= /search`, `= /records`, `~ ^/records/(?:new|[0-9]+(?:/edit)?)$`, `~ ^/my-page(?:/records|/profile)?$`, `= /admin/members`, `= /auth/login`, `= /auth/signup`, `/spa-assets/`, `/images/`, SPA 404 화면의 `= /.spa-not-found`)마다 include합니다. Spring으로 프록시하는 `location`에는 넣지 않습니다(Spring Security가 붙이므로 중복).
- **보안 헤더**: SPA HTML은 nginx가 직접 주므로 Spring Security가 지금 붙이는 것과 같은 값(`X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, `X-XSS-Protection: 0`, `Strict-Transport-Security`)을 nginx에서 붙입니다. 여기에 `Referrer-Policy`와 CSP를 더합니다.
- **SPA fallback 범위**: `location /`에는 `try_files`를 두지 않습니다. 옮긴 접두사에만 둡니다(`location ^~ /person/`, `^~ /movie/`, `^~ /tv/`, `try_files $uri /index.html =404`). 다른 경로와 섞인 `/`, `/auth/*`, `/search`는 정확히 일치하는 경로만 둡니다(`location = /`, `= /auth/login`, `= /search`, `try_files /index.html =404`, `/search/`는 `/search`로 301). 감상평·마이페이지·회원 관리도 화면 경로만 정확히 맞춰 둡니다(`= /records`, `~ ^/records/(?:new|[0-9]+(?:/edit)?)$`, `~ ^/my-page(?:/records|/profile)?$`, `= /admin/members`). 화면은 정적 파일이라 GET·HEAD 만 받고, 그 밖의 메서드는 nginx 가 405 로 끝냅니다(Spring 으로 보내지 않습니다. 예전 폼이 보내던 `/auth/login`·`/auth/signup` POST 만 같은 화면으로 303). `/api/search`·`/api/movies/*` 같은 API 는 접두사가 달라 Spring 으로 갑니다. `POST /auth/logout` 등 나머지 `/auth/*`는 Spring 입니다. `=404`를 마지막에 둬서 `/index.html`이 location 안에서 바로 서빙되고 Spring 프록시로 내부 리다이렉트되지 않습니다. `index.html`은 `Cache-Control: no-cache`입니다. 나머지 경로와 `/api/`는 계속 Spring으로 보냅니다.
- **SPA 에 없는 주소**: `/api` 밖의 경로에서 Spring 이 404 를 주면 nginx 가 받아(`proxy_intercept_errors` + `error_page 404`) `index.html`을 404 상태로 주고, SPA 가 "페이지를 찾을 수 없어요" 화면([NotFoundPage](src/pages/not-found/NotFoundPage.tsx), `ErrorState`가 `noindex`를 단다)을 그립니다. 이 응답에도 보안 헤더와 `Cache-Control: no-cache`가 붙습니다. `/api/**`(정확히 `/api` 포함)의 404 는 Spring 의 Problem JSON 그대로이고, 소셜 로그인(`/oauth2/*`, `/login/oauth2/*`)과 `POST /auth/logout`은 Spring 응답을 그대로 넘깁니다. 404 가 아닌 오류는 가로채지 않습니다.
- **자산 경로**: `location ^~ /spa-assets/`를 이미지의 정적 파일로 보내고 `Cache-Control: public, max-age=31536000, immutable`로 캐시합니다(해시 파일명). 없는 파일은 404이고 오래 캐시하지 않습니다. JS·CSS는 gzip으로 보냅니다.
- **로고 이미지**: `location ^~ /images/`도 이미지의 정적 파일(`public/images/` → `dist/images/`)로 보냅니다. 파일명에 해시가 없으므로 `Cache-Control: no-cache`로 쓸 때마다 재검증합니다(ETag·Last-Modified 로 304). 없는 파일은 404 이고 Spring 으로 넘기지 않습니다. `public/`에 새 이미지를 둘 때 `/images/` 밖의 경로에 두면 nginx 가 그 경로를 Spring 으로 보내므로, 이미지는 `public/images/`에 둡니다.
- **CSP**: `img-src`에 `https://image.tmdb.org`를 넣었습니다. 클라이언트도 이 출처의 이미지만 그립니다(`src/lib/imageUrl.ts`). 빌드가 작은 서체 조각을 `data:` URI로 인라인하므로 `font-src`에 `data:`가 있습니다. 새 외부 출처(이미지·API·서체)를 쓰게 되면 이 파일의 CSP를 같이 고칩니다.
