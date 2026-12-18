# SPA 전환 설계

Thymeleaf 서버 렌더링 화면을 React SPA로 옮기기 위한 설계 문서 모음입니다. 화면 단위(Strangler)로 옮겼고 전환은 끝났습니다(2026-12-18 정리 완료). 아래 진행 상태의 "남겨 둡니다" 같은 표현은 그 단계 당시의 기록이며, 각 문서의 `파일:줄` 표기는 작성 시점 master 기준입니다. 직접 검증하지 못한 항목은 문서 안에 "확인 필요"로 표시했습니다.

현재 상태(전환 순서는 [api-inventory.md 4장](api-inventory.md#4-권장-전환-순서)):

- 끝남: 기반(spec-first `api/openapi.yaml`과 코드 생성, RFC 9457 `Problem` 오류, CSRF·silent refresh 래퍼), 인증 화면(`/auth/login`, `/auth/signup`), 1단계 읽기 전용 공개 화면 — 인물 상세(`/person/{id}`), 검색(`/search`), 영화·TV 상세(`/movie/{id}`, `/tv/{id}`, 예매 링크는 `GET /api/movies/{id}/booking-links`, OMDb 평점은 `GET /api/movies/{id}/ratings`·`GET /api/tv/{id}/ratings`로 따로 불러옴). nginx 가 이 경로들을 SPA 로 서빙하고, 같은 화면의 서버 렌더링 컨트롤러는 정리 단계까지 남겨 둡니다
- 끝남: 2단계 홈(`/`). 섹션마다 API(`GET /api/home/spotlights`, `box-office`, `now-playing`, `upcoming`, `top-ratings`, `recent-records`)를 따로 불러 섹션별로 불러오는 중·빈 상태를 둡니다. nginx 는 정확히 `/`만 SPA 로 서빙하고, 서버 렌더링 `HomeController`는 정리 단계까지 남겨 둡니다
- 끝남: 3단계 기록. API(`/api/records`)와 목록·상세·삭제(`/records`, `/records/{id}`), 작성·수정(`/records/new`, `/records/{id}/edit`) 화면을 옮겼습니다. nginx 가 같은 경로를 메서드로 나눠 GET·HEAD 는 SPA 로, POST 는 Spring 으로 보냅니다. 남은 POST 는 배포 전에 열어 둔 서버 렌더링 화면의 저장(`/records`, `/records/{id}`)과 삭제(`/records/{id}/delete`)이고, 서버 렌더링 `RecordController`·템플릿과 함께 정리 단계에서 지웁니다
- 끝남: 4단계 마이페이지. API(`GET /api/me/stats`, `PATCH /api/me/nickname`, `GET /api/me/nickname-availability`)와 통계(`/my-page`), 내 기록(`/my-page/records`), 내 정보 수정(`/my-page/profile`) 화면을 옮겼습니다. nginx 는 정확히 이 세 경로를 감상평처럼 메서드로 나눠 GET·HEAD 는 SPA 로, POST 는 Spring 으로 보냅니다. 남은 POST 는 배포 전에 열어 둔 서버 렌더링 폼의 닉네임 저장(`/my-page/profile`)이고, 그 폼의 중복 확인(`/my-page/check-nickname`)도 Spring 으로 갑니다. 서버 렌더링 `MyPageController`·템플릿과 함께 정리 단계에서 지웁니다
- 끝남: 관리자. API(`GET /api/admin/users`, `POST /api/admin/users/{id}/approve`·`withdraw`·`restore`)와 회원 관리 화면(`/admin/members`)을 옮겼습니다. nginx 는 정확히 `/admin/members`의 GET·HEAD 만 SPA 로 보냅니다. 배포 전에 열어 둔 서버 렌더링 화면의 승인·탈퇴·복구(`POST /admin/members/{id}/approve` 등)와 `/admin/users` 리다이렉트는 Spring 이고, 서버 렌더링 `AdminController`·템플릿과 함께 정리 단계에서 지웁니다
- 끝남: 정리(2026-12-18). 서버 렌더링 화면 컨트롤러·템플릿·정적 파일(`static/`), Thymeleaf 의존성, 쿠키 flash(`CookieFlashMapManager`), 예전 오류 본문(`ApiErrorResponse`)과 화면용 오류 분기, 예전 검색 JSON(`/api/tmdb/*`)을 지웠습니다. 배포 전에 열어 둔 화면의 폼 POST 와 `/admin/users` 리다이렉트도 이때 끊었습니다(404). 로그아웃 대체 경로(`POST /auth/logout`)는 SPA 가 쓰므로 남겼습니다. Spring 이 내는 오류는 경로와 관계없이 `Problem` JSON 이고, `/api` 밖의 처리기 없는 경로는 로그인 여부와 관계없이 404 입니다(nginx 가 SPA 404 화면으로 바꿉니다, [auth.md 3장](../auth.md#3-인증-api와-csrf)의 오류 응답 경계)

## 문서

| 문서 | 내용 |
|------|------|
| [api-inventory.md](api-inventory.md) | 현재 라우트 인벤토리와 제안 `/api/**` 엔드포인트 31개, 오류 형식, 화면 단위 전환 순서 |
| [auth-design.md](auth-design.md) | 쿠키 기반 JWT 유지, `csrf.spa()`, JSON 로그인, OAuth2 리다이렉트, silent refresh single-flight, nginx 변경, 테스트 계획 |
| [openapi-tooling.md](openapi-tooling.md) | spec-first 도구 조사: openapi-generator(Boot 4·Jackson 3), 프론트 코드 생성기 비교, 스펙 린트, REST Docs 정리 |
| [design-direction.md](design-direction.md) | 디자인 방향 "영사실": 현재 UI 비평, 토큰(색·타이포·간격·모션), 컴포넌트 인벤토리, 시그니처 화면 |

## 목표 구조

- EC2 인스턴스 1대에서 Docker Compose로 컨테이너 4개를 운영합니다: nginx, Spring Boot, MySQL, Redis. 지금과 같은 구성입니다.
- React SPA는 Vite로 빌드하고, 빌드 산출물을 nginx 이미지에 넣습니다. nginx가 TLS 종료, 정적 파일 서빙, SPA fallback(`index.html`)을 맡습니다.
- Spring은 `/api/**`와 OAuth2 브라우저 리다이렉트 경로(`/oauth2/authorization/*`, `/login/oauth2/code/*`)만 받습니다. SPA와 API가 같은 origin이므로 CORS 설정이 없습니다.
- API 계약은 spec-first로 `api/openapi.yaml`에 둡니다. 백엔드 인터페이스와 프론트 클라이언트를 이 스펙에서 생성합니다.
- 저장소는 모노레포로 바꿉니다.

```text
backend/    Spring Boot (PR #15에서 이동)
frontend/   React + Vite SPA
api/        openapi.yaml
```

## 결정 사항

| 항목 | 내용 | 상태 |
|------|------|------|
| 저장소 구조 | `backend/` + `frontend/` + `api/` 모노레포. 백엔드 이동은 PR #15 | 결정 |
| SPA 정적 파일 위치 | nginx 이미지에 포함. Spring jar에 넣지 않고, 별도 Node 서버도 두지 않음 | 결정 |
| 디자인 방향 | "영사실"([design-direction.md](design-direction.md)) | 결정 |
| 리프레시 쿠키 Path | `/auth`에서 `/api/auth`로 변경. 기존 로그인 사용자는 배포 후 한 번 다시 로그인, 이전 경로 브리지 없음 (auth-design Q2) | 결정, 인증 1단계에서 구현 |
| 인증 API 경로 | `GET /api/me`, `GET /api/auth/csrf`, `POST /api/auth/login`, `POST /api/auth/signup`, `POST /api/auth/refresh`, `POST /api/auth/logout`로 통일 | 결정, 인증 1단계에서 구현 |
| 현재 사용자 (Q4) | `GET /api/me`는 DB를 조회해 최신 닉네임 등을 준다. 닉네임 변경 때 토큰을 다시 발급하지 않는다 | 결정, 인증 1단계에서 구현 |
| CSRF 부트스트랩 (Q6) | 전용 `GET /api/auth/csrf`(비로그인도 204, CSRF 쿠키 발급. 쿠키 이름은 PR #43 이후 운영 `__Host-XSRF-TOKEN`, 로컬 http `XSRF-TOKEN`). CSRF 설정은 `csrf.spa()` | 결정, 인증 1단계에서 구현 |
| 인증 오류 본문 | 다른 API와 같은 RFC 9457 `Problem` + `code`. 코드 값은 기존 규칙대로 대문자 snake_case(`INVALID_CREDENTIALS`, `ACCOUNT_PENDING`, `ACCOUNT_WITHDRAWN`, `VALIDATION_FAILED`, `USERNAME_TAKEN`, `REFRESH_INVALID`, `REFRESH_EXPIRED`, `UNAUTHENTICATED`, `FORBIDDEN`, `CSRF_INVALID`) | 결정, 인증 1단계에서 구현 |
| refresh grace window (Q1) | 넣지 않음. 동시 재발급은 클라이언트 single-flight로 막는다 | 결정 |
| `ACCESS_TOKEN` Path (Q5) | `/` 유지. 서버 렌더링 화면이 읽었고, 지금은 로그아웃 대체 경로(`POST /auth/logout`)가 읽는다 | 결정 |
| `AUTH_HINT` 쿠키 (Q8) | 넣지 않음 | 결정 |
| OAuth2 리다이렉트 대상 | 설정(`app.auth.oauth2-redirect.*`)의 고정 경로. 실패는 SPA 로그인 화면의 안내 쿼리(취소·실패는 `?oauthError`), 성공은 `/records`. `/auth/callback` 없음 | 인증 1·2단계에서 구현 |
| 코드 생성·린트 도구 | openapi-generator(`spring`, `interfaceOnly`), orval, Redocly CLI | 제안. 시험 생성 후 확정 |
| 전환 순서 | api-inventory 4장 순서: 검색·상세 → 홈 → 기록 → 마이페이지 → 관리자 → 정리 (2026-12-09) | 결정 |
| 날짜·일시 직렬화 | 날짜 `yyyy-MM-dd`, 일시 ISO 8601 오프셋 포함(예 `2026-12-09T21:30:00+09:00`), 연월 `yyyy-MM` (2026-12-09) | 결정. 일시·연월은 해당 화면 단계에서 적용 |
| 헤더 자동완성 장애 처리 | TMDB 장애 시 200 빈 목록(부가 영역). 검색 결과 화면(`GET /api/search`, SSR `/search`)은 503 유지 (2026-12-09) | 결정. SSR 자동완성(`/api/tmdb/search/unified`)에 적용했고 정리 단계에서 SSR 과 함께 지웠다 |
| 예매 링크 제목 | `GET /api/movies/{id}/booking-links`는 TMDB ID 만 받는다. 서버가 영화 상세(캐시 `movieDetail.v1`, 1시간)에서 제목을 다시 읽고, 제목 조회 실패도 `[]` (api-inventory 2.3 방안 (a), 2026-12-09) | 결정, 구현 |
| 상세의 OMDb 평점 | SPA 상세 본문 API 는 OMDb 를 부르지 않는다. OMDb 평점은 `GET /api/movies/{id}/ratings`·`GET /api/tv/{id}/ratings`(항상 200, 실패하면 `[]`, 캐시 없음)로 따로 받고, 화면은 본문을 먼저 그린 뒤 평점 배지 자리만 채운다 (2026-12-14) | 결정, 구현 |
| 기록 폼 제목 검색 공개 여부 | `GET /api/search/titles`는 지금(`/api/tmdb/search`)처럼 로그인 필요. 쓰는 화면이 로그인 전용 기록 작성뿐이고, 비로그인 검색은 공개 `GET /api/search`가 맡는다. 나중에 여는 것은 호환되지만 닫는 것은 호환되지 않는다 | 결정, 구현 |
| SPA 화면의 없는 작품·오류 응답 | SPA 로 옮긴 상세 화면(`/person/{id}`, `/movie/{id}`, `/tv/{id}`, `/records/{id}`)은 없는 작품도 nginx 가 index.html 을 HTTP 200 으로 주고 SPA 가 404 화면을 그린다(soft 404). 서버 렌더링 HTML(제목·본문)은 첫 응답에 없다. `/person` 전환 때와 같이 받아들인다. 보완으로 SPA 의 404·오류 화면에만 `<meta name="robots" content="noindex">`를 단다(정상 상세 화면에는 달지 않음) (2026-12-11) | 결정, 구현 |
| 홈 API | 섹션 6개를 각각 엔드포인트로 두고 각각 장애 시 빈 목록으로 degrade (2026-12-09). 외부 API 뿐 아니라 캐시·DB 오류도 그 섹션만 200 빈 목록. 날짜는 `Clock`(Asia/Seoul) 기준 | 결정, 구현됨 |
| 홈 TOP 평점 | 3건 유지. "TOP 5" 주석을 고친다 (2026-12-09) | 결정, 구현됨 |
| 홈 스포트라이트 평점 | `rtScore`·`tmdbRating`은 스포트라이트 선정 시점 값(DB 이력·하루 캐시 `todaySpotlight`, 최대 하루 지난 값일 수 있음). 홈 API 가 OMDb 를 새로 부르지 않고 OMDb 평점 캐시도 새로 두지 않는다 (2026-12-11) | 결정, 구현됨 |
| 기록 평점 단위 | 0.5 단위, 최솟값 0.5, 최댓값 5.0 을 서버에서 강제(어긋나면 400) (2026-12-09, 최솟값은 2026-12-16). 규칙은 `RecordForm` 한곳에 있어 서버 렌더링 폼에도 적용된다 | 결정, 구현 |
| 기록 화면 이동 | 목록에서 모달 없이 상세 페이지로 이동하고, 저장한 뒤에는 저장한 기록의 상세로 이동한다 (2026-12-16) | 결정, 구현 |
| 기록 목록의 조건과 페이지 | 서버 렌더링 목록과 같은 쿼리(`page` 0부터, `sort`, `filter`)를 URL 에 두고, 번호·이전·다음 링크로 20건씩 넘긴다(무한 스크롤 없음). 허용 밖 값은 화면이 기본값으로 바꿔 API 에 보내지 않는다. 포스터 그리드 보기 전환과 포스터 색 배경은 넣지 않았다 (2026-12-16) | 결정, 구현 |
| 기록 조회와 로그인 확인 순서 | 액세스 토큰이 만료된 공개 조회는 401 이 아니라 `editable`=false 로 온다. SPA 는 `GET /api/me`(필요하면 재발급)를 마친 뒤 기록을 조회하고, 쿼리 키에 누구의 응답인지를 넣는다. 로그인 확인이 실패해도 공개 조회는 한다 (2026-12-16) | 결정, 구현 |
| 기록 API 의 작성자 정보 | `userId`·아이디는 싣지 않고 공개 이름(`nickname`)만 준다. 수정·삭제 가능 여부는 서버가 계산한 `editable`(작성자 또는 관리자)로 준다 (2026-12-16) | 결정, 구현 |
| 기록 선택지 API | `GET /api/records/options`는 만들지 않는다. enum 값은 Java 이름 그대로 주고받고 표시 라벨은 화면이 상수로 갖는다 (2026-12-16) | 결정 |
| 감정 "없음" | 다른 감정과 함께 고를 수 없게 작성 화면에서 막는다("없음"을 고르면 나머지를, 다른 감정을 고르면 "없음"을 뺀다). 서버 규칙은 그대로이고, 함께 저장된 예전 기록은 사용자가 감정을 다시 고를 때만 정리된다 (2026-12-16) | 결정, 구현 |
| 작성 화면의 작품 연결 | 작품은 목록에서 고를 때만 연결하고, 고른 뒤 제목을 바꾸면 연결을 푼다(화면에 알리고 되돌릴 수 있다). 검색에 없으면 제목만 저장한다. 쿼리로 미리 채우는 규칙은 서버 렌더링 화면과 같고, 작품 종류가 movie·tv 가 아니면 포스터도 함께 버린다 (2026-12-16) | 결정, 구현 |
| 감상평 임시 저장 | 이 기기의 `localStorage` 에 사용자 id 와 화면(작성 / 수정할 기록)별로 하나씩 둔다. 저장 성공·"새로 쓰기"·로그아웃(서버 렌더링 화면 포함) 때 지우고 7일이 지나면 버린다. 형식 버전이 다르거나 모양이 깨졌으면 버린다. 임시 저장이 있으면 폼보다 먼저 이어 쓸지 묻고, 다른 작품의 "감상평 남기기"로 들어와도 먼저 묻는다(새로 쓰기를 고르면 그 작품으로 시작) (2026-12-16) | 결정, 구현 |
| 응답 없는 작성 | 작성은 되풀이하면 기록이 두 개 생기므로 자동으로 다시 보내지 않는다. 앱의 응답을 받지 못하면(네트워크 오류, Problem 본문 없는 5xx 등) 저장됐을 수 있다고 알리고 내 감상평에서 확인하게 한다. 중복을 막는 서버 장치(멱등 키)는 두지 않았다 (2026-12-16) | 결정, 구현 |
| 마이페이지 통계 API | 서버 렌더링 화면과 같은 집계를 쓰되 화면용 파생값(월별 최댓값, 도넛 시작 위치, 감정 라벨·CSS code)은 싣지 않는다. 기록이 없으면 평균 별점과 취향 적중률은 null 이다 (2026-12-17) | 결정, 구현 |
| 닉네임 중복 응답 | 변경은 409 `NICKNAME_TAKEN`(사전 검사와 저장할 때의 UNIQUE 제약 위반 모두), 사용 가능 여부 확인은 항상 200 과 `reason` (2026-12-17) | 결정, 구현 |
| 마이페이지 화면 구성 | 주소 세 개를 그대로 두고, 사이드 메뉴 대신 위쪽의 탭 모양 링크(`nav` + `aria-current`)로 오간다. 관리자 링크와 로그아웃은 헤더에만 둔다 (2026-12-17) | 결정, 구현 |
| 마이페이지 월별 기록 | 건수를 적은 막대로 그리고 0건인 달은 막대를 두지 않는다. 월별 포스터 컨택트 시트(design-direction 4-3)는 API 에 월별 포스터가 없어 이번에 하지 않는다 (2026-12-17) | 결정, 구현 |
| 감정 분포의 비율 | 화면이 `count` 로 계산한다. API 의 `percent` 는 합을 100 으로 맞추려고 나머지를 마지막 항목에 몰아줘 건수가 같아도 다를 수 있다 (2026-12-17) | 결정, 구현 |
| 상세에서 돌아갈 목록 | 감상평 목록과 마이페이지의 내 기록 중 온 곳으로 같은 조건으로 돌아간다. history state 에는 주소가 아니라 목록 이름과 쿼리만 싣고, 읽을 때 정해진 두 목록과 허용된 조건으로만 해석한다 (2026-12-17) | 결정, 구현 |
| 닉네임 변경 화면 | 중복 확인은 안내이고 저장의 조건이 아니다. 로그인이 만료되면 화면을 옮기지 않고 새 탭 로그인 링크를 보이며, 그사이 다른 사용자가 로그인했으면 저장하지 않는다 (2026-12-17) | 결정, 구현 |
| 관리자 API 경로 | `/api/admin/users`. 화면 URL 은 `/admin/members` 유지 (2026-12-09) | 결정, 구현 |
| 관리자 회원 상태 변경 | 허용되는 전이만 받는다: 승인은 승인 대기에서, 탈퇴는 승인 대기·활성에서, 복구는 탈퇴에서. 그 밖은 409 `INVALID_STATUS_TRANSITION`, 본인 탈퇴는 409 `CANNOT_WITHDRAW_SELF`. 바꾼 뒤의 회원을 200 으로 준다 (2026-12-17) | 결정, 구현. 서버 렌더링 화면은 그대로 |
| 관리자 회원 목록의 순서 | 관리자, 승인 대기, 활성, 탈퇴 순이고 같은 묶음은 최근 가입 순. 페이지는 나누지 않는다 (2026-12-17) | 결정, 구현 |
| 관리자 화면의 승인 대기 회원 | 회원 목록 위에 "승인 대기 N명" 구역으로 따로 모으고, 승인 대기 회원이 없으면 구역을 두지 않는다 (2026-12-17) | 결정, 구현 |
| 관리자 화면의 소셜 회원 | 소셜 회원의 `username`은 제공자 이름과 소셜 계정 번호로 만든 값이라 화면에 보이지 않는다. 아이디 대신 "구글 로그인"·"네이버 로그인"으로 적고, 닉네임이 없는 소셜 회원은 "닉네임 없음"과 이름으로 구분한다 (2026-12-17) | 결정, 구현 |
| 관리자 화면의 처리 | 승인은 확인 창 없이 바로, 탈퇴는 행의 "관리" 메뉴 안에서 확인 창을 거쳐, 복구는 확인 창을 거쳐 한다. 미리 바꿔 그리지 않고 처리한 뒤 목록을 다시 받으며, 실패한 변경은 자동으로 다시 보내지 않는다 (2026-12-17) | 결정, 구현 |
| 공존 기간 경로 정리 | 정리 단계에서 배포 전에 열어 둔 서버 렌더링 화면의 경로(폼 POST, `/my-page/check-nickname`, `/admin/users` 리다이렉트)를 모두 끊는다. `POST /auth/logout`은 SPA 로그아웃의 대체 경로라 남긴다 (2026-12-18) | 결정, 구현. 공존 관련 결정(서버 렌더링 화면 유지, 메서드별 nginx 분기 등)은 이것으로 마감 |
| 정리 뒤 오류 응답 | Spring 이 내는 오류는 경로·`Accept`와 관계없이 상태별 고정 문구의 `Problem`(예외 정보 없음, Whitelabel 없음). `/api` 밖 처리기 없는 경로는 로그인 여부와 관계없이 404(`NOT_FOUND`), 받지 않는 메서드는 405(`METHOD_NOT_ALLOWED`). 예전 화면 경로의 미인증 로그인 리다이렉트는 없앴다 (2026-12-18) | 결정, 구현 |

## 열린 질문

인증([auth-design.md](auth-design.md) 10장). Q1·Q2·Q4·Q5·Q6·Q8은 위 결정 표로 옮겼습니다.

- Q3 로그인 실패 응답 정책은 별도 작업이라 이 설계 범위에서 뺍니다. 계정 단위 잠금 정책은 확정했고 구현 예정입니다(잠긴 동안의 응답은 일반 실패와 같음).
- Q7 로컬 OAuth2 개발을 Vite 프록시(5173)로 할지, 8080 직접 접속으로 할지
- Q9 nginx 레이트리밋 수치. 1단계는 `/api/auth/refresh`에 30r/m(burst 10)을 두고 로그인·회원가입 API는 기존 `auth_post` 존(5r/m)에 묶었습니다. 운영 지표를 보고 조정합니다. OAuth2 시작·콜백 전용 존은 아직 없습니다
- 인증 2단계(로그인 화면 SPA 전환)는 적용했습니다: 폼 로그인(`POST /login`)과 Thymeleaf 로그인·회원가입 화면 제거, nginx 가 `GET /auth/login`·`/auth/signup`만 SPA 로 서빙, SPA 의 CSRF 래퍼와 silent refresh single-flight, 헤더 로그인 상태. OAuth2 실패 리다이렉트는 SPA 로그인 화면의 안내 쿼리(`/auth/login?disabled|withdrawn|oauthError`)이고, `/auth/callback`은 만들지 않았습니다(성공 리다이렉트 응답에 토큰 쿠키가 이미 실려 `/records`로 바로 갑니다). 자세한 동작은 [auth.md 4장](../auth.md#4-spa-로그인회원가입-화면)

API([api-inventory.md](api-inventory.md) 5장): booking-links 제목, 헤더 자동완성 장애 처리, home 섹션 분리, 일시 직렬화, rating 0.5 단위, 관리자 경로는 2026-12-09 에 정해 위 결정 표로 옮겼습니다. 현재 사용자·refresh 경로와 오류 본문·코드 대소문자도 결정 표대로 맞췄습니다(설계 문서 본문은 작성 당시 표기 그대로입니다).

그 밖의 "확인 필요":

- 도구: `cleanupOutput` 옵션과 `requestMappingMode=api_interface` 조합, OpenAPI 3.0.3과 3.1 중 선택, `openapi-request-validator-mockmvc`의 Boot 4 호환성
- 인증: CSP에 넣을 실제 origin, `navigator.locks` 지원 범위. CSRF 실패에 커스텀 `AccessDeniedHandler`가 쓰이는지는 `AuthApiIntegrationTest`로 고정했습니다(7.0.4에서 `accessDeniedHandler(...)`로 등록하면 쓰입니다)
- 디자인: 서체(Hahmlet, MaruBuri)와 UI 패키지의 라이선스, `color-mix()`·OKLCH·View Transitions 브라우저 지원, TMDB 이미지 CORS 헤더
- 외부 패키지는 설치 전에 공식 배포처, 최신 버전, 라이선스를 다시 확인합니다
