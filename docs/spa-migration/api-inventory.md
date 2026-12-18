# movierecord — Thymeleaf → React SPA 전환용 API 인벤토리

> 목적: `api/openapi.yaml`(spec-first) 작성의 출발점.
> 기준 코드: 로컬 `master`(ea4a261) + `origin/master`의 PR #14 "영화 상세에 영화관별 예매하기 드롭다운"(fd67d82, 1e01009, merge 8f30c92). 로컬 작업 트리는 건드리지 않았고 PR #14 부분은 `git show origin/master:<path>`로 읽었다.
> 표기: "확인 필요"는 코드로 확정하지 못했거나 라이브러리 버전에 따라 다른 사항이다.
> 비밀값, .env 내용, 실제 사용자 데이터는 포함하지 않았다.

---

## 0. 요약

| 태그 | 제안 `/api/**` 엔드포인트 수 | 비고 |
|---|---|---|
| auth | 8 (+ 브라우저 리다이렉트 2개는 /api 밖에 둠) | me, csrf, login, signup, refresh, logout (인증 1단계에서 구현, 경로는 `/api/me`, `/api/auth/*`). 2026-12-18 소셜 첫 가입(social-signup)과 회원 탈퇴(`/api/me/withdrawal`) 추가 |
| home | 6 | 섹션별로 나눔 (spotlights, box-office, now-playing, upcoming, top-ratings, recent-records) |
| content | 5 | movie, tv, movie booking-links (PR #14), movie·tv ratings(OMDb 평점 분리) |
| person | 1 | |
| search | 2 (+ 기존 `/api/tmdb/*` 2개는 deprecated alias로 둠) | 통합 검색, 기록 폼용 제목 검색 |
| records | 6 | list, get, create, update, delete, options |
| my-page | 3 | stats, nickname 변경, nickname 중복 확인 |
| admin | 4 | users list, approve, suspend(이용 정지, 2026-12-18 withdraw 에서 이름 변경), restore |
| **합계** | **33** | |

---

## 1. 현재 라우트 인벤토리

### 1.1 인가 규칙 (SecurityConfig 기준)

| 매처 | 규칙 |
|---|---|
| `/`, `/auth/login`, `/auth/signup`, `/css/**`, `/js/**`, `/images/**`, `/webjars/**`, `/error`, `/search`, `/movie/**`, `/tv/**`, `/person/**`, `/api/tmdb/search/unified` | permitAll |
| `POST /auth/token/refresh`(인증 1단계에서 제거, `POST /api/auth/refresh`로 이동), `POST /auth/logout` | permitAll |
| `GET /records/new` | authenticated |
| `GET /records`, `GET /records/*` (한 세그먼트만) | permitAll |
| `/admin/**` | `ROLE_ADMIN` |
| `/actuator/**` | permitAll (관리 포트에서만 노출) |
| 그 외 전부 | authenticated. `GET /api/tmdb/search`, `GET /records/{id}/edit`, `POST /records/**`, `/my-page/**`가 여기에 해당 |

- 세션 없음(STATELESS). `JwtAuthenticationFilter`가 `ACCESS_TOKEN` 쿠키(HttpOnly, Path=/, SameSite=Lax, 15분)를 매 요청 검증한다.
- `REFRESH_TOKEN` 쿠키는 HttpOnly, **Path=/auth**, 14일. 서버에는 SHA-256 해시로 보관하고, 재발급과 재사용 탐지(같은 family 전체 폐기)를 한다.
- CSRF: `CookieCsrfTokenRepository.withHttpOnlyFalse()`(`XSRF-TOKEN` 쿠키)와 `NullAuthenticatedSessionStrategy`.
  - 2026-12 PR #43 이후 운영 CSRF 쿠키 이름은 `__Host-XSRF-TOKEN`(로컬 HTTP 는 `XSRF-TOKEN`)이다. 이 문서의 CSRF 서술은 조사 당시 기록이며, 현행 동작은 [docs/auth.md 3장](../auth.md#3-인증-api와-csrf) 참고.
- 미인증 처리(`RestAuthenticationEntryPoint`): `/api/` 경로이거나 Accept에 JSON이 있고 HTML이 없으면 401 JSON(`ApiErrorResponse`), 그 밖에는 `/auth/login`으로 리다이렉트.
- 폼 로그인은 `POST /login`(Spring Security 처리)으로 받는다. 성공하면 토큰 쿠키를 발급하고 `/records`로 보낸다. 실패하면 `/auth/login?error|disabled|withdrawn`으로 보낸다.
- OAuth2(google, naver): `/oauth2/authorization/{id}`에서 시작하고 `/login/oauth2/code/{id}`로 콜백을 받는다. 결과 처리는 폼 로그인과 같다.

### 1.2 공통 레이아웃이 요구하는 정보 (`fragments/layout.html`)

- `sec:authorize isAuthenticated()`로 로그인 여부를 판단한다.
- `principal.displayNickname`(JWT nickname 클레임)으로 헤더 닉네임과 아바타 첫 글자를 그린다.
- `hasRole('ADMIN')`이면 관리자 링크를 보인다.
- 로그아웃은 `POST /auth/logout` 폼(CSRF hidden)으로 한다.
- 현재 URI로 내비게이션의 active 표시를 계산한다. SPA에서는 라우터가 맡는다.
- flash 영역에서 `success`, `error`, `info` 문자열을 보인다.
- 헤더 검색(`header-search.js`)은 `GET /api/tmdb/search/unified?query=`를 호출하고 `item.id`, `title`, `posterPath`, `mediaType`, `releaseDate`를 쓴다. 이동 경로는 `/movie|tv|person/{id}`, `/search?q=`이다.

→ SPA에는 **`GET /api/auth/me`** 가 꼭 필요하다(userId, nickname, role).

### 1.3 라우트별 상세

#### home — `HomeController`

| 메서드/경로 | 컨트롤러 | 인증 | 모델 → 템플릿 사용 필드 | 부작용 |
|---|---|---|---|---|
| GET `/` | `HomeController.index` | 공개 | `spotlights: List<SpotlightDto>`: tmdbId, title, originalTitle, posterPath(null 체크), posterUrl, backdropPath(null 체크), backdropUrl, releaseYear, overview, tmdbRating(소수 1자리), rtScore. 링크는 항상 `/movie/{tmdbId}`<br>`boxOfficeBaseDayText: String`("M월 d일", 어제)<br>`boxOffice: List<BoxOfficeItemDto>`: rank, movieNm, posterUrl(null 가능), audiAcc(콤마), tmdbId·mediaType(null이면 링크 없음)<br>`nowPlaying: List<NowPlayingItem>`: id, title, originalTitle, posterPath(null 체크), posterUrl. 개봉 전 작품은 컨트롤러에서 제외<br>`upcoming: List<UpcomingCard>`: id, title, originalTitle, posterPath, posterUrl, ddays, reRelease, releaseDateText("MM.dd")<br>`topRatings: List<TopRatingItem>`(최근 7일, **3건**. 주석에는 TOP 5라고 되어 있어 불일치): tmdbId, mediaType, title, posterUrl, avgRating(소수 2자리), reviewCount. 순위는 index로 매김<br>`recentReviews: List<RecentRecordItem>`(4건): id, title, posterUrl, nickname, createdAt("MM.dd"), rating, oneLiner, goodPoints | 없음. 캐시: spotlight(날짜 키), dailyBoxOffice(어제 키), nowPlaying(빈 목록은 캐시 안 함, PR #14), upcomingMovies |

외부 API 장애 시: 홈의 모든 외부 호출은 "부가 영역"이라 fallback으로 빈 목록이나 null을 돌려준다. 섹션은 `th:if`로 숨는다. 홈 자체가 503이 되는 경우는 없다(DB 장애 제외).

#### content — `ContentDetailController`

| 메서드/경로 | 인증 | 모델 → 사용 필드 | 실패/리다이렉트 |
|---|---|---|---|
| GET `/movie/{id}` | 공개 | `detail: TmdbMovieDetail`: id, title, originalTitle(title과 다를 때만 표시), tagline, overview, posterPath, posterUrl, backdropUrl, releaseDate, runtime, genres[].name. 기록 폼 링크에는 posterPath를 넘김. imdbId는 OMDb 조회에 씀<br>`records: List<WatchRecord>` **(엔티티 노출)**: id, user.displayNickname(지연 로딩 User), watchedDate, rating, oneLiner<br>`ratings: List<OmdbRating>`: source, value, cssClass, maxScore, count, emoji(). 첫 항목은 TMDB(value "%.1f", count "(1,234)" 형식 문자열)<br>`murabelAvg: double`, 개수는 `records.size()`<br>**`bookingLinks: List<BookingLink>`** (PR #14): cinema, url, kind.hint(), direct(). 빈 목록이면 "예매하기" 버튼 숨김 | `detail == null`이면 `redirect:/search`. TMDB 4xx는 `ExternalApiClientException`으로 404 페이지. TMDB 5xx/타임아웃/서킷 오픈은 503 페이지(핵심 콘텐츠라 fallback 없음). OMDb 실패는 빈 목록. 예매 링크 생성 중 예외(Redis 장애 등)는 컨트롤러가 잡아 빈 목록 처리 |
| GET `/tv/{id}` | 공개 | `detail: TmdbTvDetail`: id, name, originalName, overview, posterPath, posterUrl, backdropUrl, firstAirDate(연도만), numberOfSeasons, numberOfEpisodes, genres[].name<br>`records`, `ratings`, `murabelAvg`는 movie와 같음. IMDb ID는 `getTvExternalIds`로 얻고 실패하면 null(부가 영역) | movie와 같음. 예매 링크 없음 |

**PR #14 예매 링크 동작 (`BookingLinkService.linksFor(tmdbId, title, originalTitle)`)**

- 롯데시네마와 메가박스의 "예매 가능 영화 목록"(`CinemaMovieCatalog`, Redis 캐시 6시간, 빈 목록은 캐시 안 함)을 전용 풀(스레드 4, 큐 16)에서 **병렬로** 읽는다. 합쳐서 최대 **6초**까지만 기다린다. 시간을 넘기거나 예외가 나거나 풀이 꽉 차면 해당 체인은 이번 요청에서 빈 목록으로 본다.
- 제목(title, originalTitle) 매칭(`CinemaMovieMatcher`)으로 체인별 영화 코드를 찾는다.
- 예매 가능 판정: 롯데 코드가 있거나, 메가박스 코드가 있거나, TMDB nowPlaying(KR)에 이 tmdbId가 있으면 가능. 셋 다 아니면 `[]`이고 버튼을 숨긴다.
- 가능하면 4줄을 고정 순서로 만든다: CGV(MAIN, 항상 메인. Cloudflare 차단 때문), 롯데시네마(코드가 있으면 DIRECT로 `link_movieCd=`, 없으면 MAIN), 메가박스(DIRECT로 `rpstMovieNo=`, 없으면 MAIN), 기타 영화관(SEARCH, 네이버 검색 URL).
- Resilience: `lotteCinemaApi`/`megaboxApi` 각각 Bulkhead 2(max-wait 3s), CircuitBreaker(최근 5건, 최소 3건, OPEN 10분, 4xx와 파싱 오류도 실패로 집계), Retry 2회(일시 장애만), 연결 3s/읽기 5s. 서킷이 열리면 fallback으로 빈 목록을 준다.
- 결과적으로 예매 링크는 **절대 페이지를 실패시키지 않는다**. 다만 캐시 미스 때는 상세 페이지 응답을 **최대 약 6초 늦출 수 있다**. 이것이 API 분리를 권하는 근거다(2.3 참고).

#### person — `PersonDetailController`

| GET `/person/{id}` | 공개 | `detail: TmdbPersonDetail`: name, profilePath, profileUrl, knownForDepartment, birthday, biography, filmography[]: tmdbId, mediaType(movie가 아니면 tv로 링크), title, year, posterPath, posterUrl | null이면 `redirect:/search`. TMDB 4xx는 404, 장애는 503 |
|---|---|---|---|

#### search — `SearchController`, `TmdbController`(기존 JSON)

| 메서드/경로 | 인증 | 내용 | 실패 |
|---|---|---|---|
| GET `/search?q=` | 공개 | `query`, `results: List<TmdbSearchItem>`(통합: movie, tv, person): id, title, posterPath, posterUrl(w185), mediaType, releaseDate(연도만) | `searchMultiUnified`는 핵심 콘텐츠라 장애 시 503. q가 비면 빈 목록 |
| GET `/api/tmdb/search/unified?query=` (JSON) | 공개 | `List<TmdbSearchItem>`. 헤더 자동완성용 | **자동완성인데도 fallback 없는 unified 메서드를 써서 장애 시 503 JSON**. resilience.md는 자동완성을 "부가 영역"으로 분류하는데 실제 호출 경로와 맞지 않음 |
| GET `/api/tmdb/search?query=` (JSON) | **인증 필요**(anyRequest) | `List<TmdbSearchItem>`(person 제외). 기록 폼(`tmdb-search.js`)이 id, title, posterPath, mediaType, releaseDate를 hidden 필드에 채움 | fallback으로 빈 목록 |

#### records — `RecordController`

| 메서드/경로 | 인증 | 모델/입력 | 부작용/리다이렉트 |
|---|---|---|---|
| GET `/records?page=0&sort=latest&filter=all` | 공개(`filter=mine`은 비로그인이면 `/auth/login`으로 리다이렉트) | `items: List<RecordListItem>`: id, title, watchedDate, thumbnailUrl, rating, emotions[](code, displayName), detail.*(모달용 data-* 속성으로 전부 사용: title, watchedDate, thumbnailUrl, oneLiner, immersion, story, emotion, goodPoints, badPoints, taste, rating, nickname, userId)<br>`page: Page<WatchRecord>` **(엔티티 Page 노출)**: totalPages, number, isFirst, isLast<br>`currentSort: SortOption`(code, label), `sortOptions`, `currentFilter`, `recordCount`(totalElements), `currentUserId`, `isAdmin`(모달의 수정/삭제 버튼 노출 판단) | 페이지 크기는 20으로 고정. sort 값이 잘못되면 조용히 LATEST로 바뀜 |
| GET `/records/{id}` | 공개 | `item: RecordDetail`(표시 라벨 문자열 사용: immersion, story, emotion은 ", "로 join, taste), `currentUserId`, `isAdmin` | 없으면 `EntityNotFoundException`으로 404 |
| GET `/records/new?tmdbId&mediaType&title&posterPath` | 인증 | `movieForm: RecordForm`(쿼리로 미리 채움. mediaType이 movie·tv가 아니면 tmdbId·mediaType은 채우지 않음), `immersionOptions`, `storyOptions`, `emotionOptions`(code는 CSS용), `tasteOptions`, `mode=create`, `existingThumbnailUrl` | |
| POST `/records` (form-urlencoded) | 인증 | `RecordForm` 검증: title(필수, ≤200), watchedDate(필수, ISO), tmdbId/mediaType/posterPath(선택. mediaType은 비어 있거나 movie·tv, tmdbId가 있으면 movie·tv 필수 — 오류 필드 `contentSelectionValid`), oneLiner(≤1000), immersion(필수), story(필수), emotions(≥1), goodPoints/badPoints(≤1000), taste(필수), rating(필수, 0.0~5.0) | 검증 실패면 같은 폼을 다시 렌더(BindingResult. existingThumbnailUrl은 제출된 폼의 posterPath로 다시 만든다. 조사 당시 null로 리셋되던 버그는 PR #32(229ddb8)에서 고침). 성공하면 flash `success`를 남기고 `redirect:/records` |
| GET `/records/{id}/edit` | 인증 | `RecordForm.fromEntity`(연결된 작품의 tmdbId·mediaType·posterPath를 채움. 저장된 mediaType이 movie·tv가 아니면 작품을 옮기지 않고, posterPath는 형식에 맞을 때만 옮김), `mode=edit`, `movieId`, `existingThumbnailUrl`(폼의 posterPath 기준) | 본인도 관리자도 아니면 flash `error`를 남기고 `redirect:/records`. 권한 검사는 `WatchRecordService`(getForEdit·update·delete)가 하고 컨트롤러는 거부 예외를 이 응답으로 바꾼다 |
| POST `/records/{id}` | 인증 | `RecordForm` | 권한이 없으면 flash error와 리다이렉트. 검증 실패면 폼 재렌더. 성공하면 flash success와 `redirect:/records` |
| POST `/records/{id}/delete` | 인증 | 모달 폼(CSRF hidden을 직접 넣음) | 권한이 없으면 flash error. 성공하면 flash success와 `redirect:/records` |

#### my-page — `MyPageController`

| 메서드/경로 | 인증 | 모델/입력 | 부작용 |
|---|---|---|---|
| GET `/my-page` | 인증 | `stats: MyPageStats`: totalCount, yearlyCount, monthlyCount, averageRating, tasteMatchRate(0~1, null 가능), monthlyCounts[12](yearMonth.monthValue, count), maxMonthlyCount, emotionSegments[](code, label, count, percent, offset: SVG 도넛용), `activeTab`, `currentUserId`, `isAdmin` | |
| GET `/my-page/records?page&sort` | 인증 | `/records?filter=mine`과 같은 모델 | |
| GET `/my-page/profile` | 인증 | `nicknameForm`, `currentNickname`, `activeTab`. `?success`면 "닉네임이 변경되었습니다." 표시 | |
| POST `/my-page/profile` | 인증 | `NicknameUpdateForm.nickname`: NotBlank, 2~50자, `^[가-힣a-zA-Z0-9_]+$`. 중복이면 rejectValue. 저장 중 `DataIntegrityViolationException`도 중복으로 처리 | 성공하면 `redirect:/my-page/profile?success`. **JWT의 nickname 클레임은 갱신하지 않아** 헤더 표시는 다음 토큰 재발급 전까지 옛 닉네임 |
| GET `/my-page/check-nickname?nickname=` (`@ResponseBody`) | 인증 | `Map{available: boolean, message: String}` | 형식이 틀려도 200으로 available=false |
| 내비 링크 `/admin/users` | ADMIN | `AdminController`가 `/admin/members`로 리다이렉트 | |

#### admin — `AdminController`

| 메서드/경로 | 인증 | 모델 | 부작용 |
|---|---|---|---|
| GET `/admin/members` | ADMIN | `users: List<User>` **(엔티티 노출. password 해시 필드까지 모델에 실림)**: id, username, displayNickname, name, createdAt, provider(NAVER/GOOGLE/null), lastLoginAt, status. WITHDRAWN 제외, PENDING 우선 정렬<br>`withdrawnUsers: List<User>`: 위와 같음<br>`currentUsername`(본인 행에는 버튼 숨김) | |
| POST `/admin/members/{id}/approve` | ADMIN | | `approveUser`. id가 없으면 조용히 no-op. 그 뒤 `redirect:/admin/members` |
| POST `/admin/members/{id}/withdraw` | ADMIN | | 본인이면 flash `errorMessage`를 남기고 리다이렉트. **이 키는 layout의 flash 영역(success/error/info)에 없어 표시되지 않는 버그**. 대상이 없으면 `IllegalStateException`으로 **500**(404여야 함). 성공하면 WITHDRAWN 처리, 해당 사용자의 refresh 토큰 전부 폐기, 리다이렉트 |
| POST `/admin/members/{id}/restore` | ADMIN | | `restoreUser`(=approve). 상태 검사 없음 |
| GET `/admin/users` | ADMIN | | `redirect:/admin/members` |

#### auth — `AuthController`와 Security 핸들러

| 메서드/경로 | 인증 | 입력/모델 | 부작용 |
|---|---|---|---|
| GET `/auth/login` | 공개 | `param.error|disabled|withdrawn|logout|signupSuccess` 메시지. 소셜 링크 `/oauth2/authorization/google|naver` | |
| POST `/login` (Security formLogin) | 공개 | username, password(form) | 성공: lastLoginAt 기록, 토큰 쌍 쿠키 발급, `302 /records`. 실패: `302 /auth/login?error`(Locked는 withdrawn, Disabled는 disabled) |
| GET `/auth/signup` | 공개 | `signupForm` | |
| POST `/auth/signup` | 공개 | `SignupForm`: name(필수, ≤50), username(필수, 3~20, `google_`/`naver_` 접두 금지), password(8~72), passwordConfirm(일치 검사는 컨트롤러에서) | 실패하면 폼 재렌더. 아이디 중복이면 username 필드 에러. 성공하면 PENDING 상태로 가입되고 `redirect:/auth/login?signupSuccess` |
| POST `/auth/token/refresh` **(인증 1단계에서 제거. `POST /api/auth/refresh`로 이동)** | 공개(쿠키 필요) | REFRESH_TOKEN 쿠키 | 204와 새 쿠키 2개. 쿠키가 없거나 무효/만료면 401. **현재 어떤 JS도 이 엔드포인트를 호출하지 않는다** → 지금은 15분 뒤 사실상 로그아웃 상태가 되는 것으로 보임(확인 필요) |
| POST `/auth/logout` | 공개 | REFRESH_TOKEN 쿠키 | refresh 폐기, 쿠키 삭제, `redirect:/` |
| GET `/oauth2/authorization/{google|naver}` | 공개 | | IdP로 302. 인가 요청은 서명 쿠키에 저장 |
| GET `/login/oauth2/code/{id}` | 공개 | | 성공하면 쿠키 발급 후 `302 /records`. 실패하면 `302 /auth/login?disabled|withdrawn|error` |

#### error

- `error/404`, `error/500`, `error/503` 템플릿을 쓴다. `GlobalExceptionHandler.render()`가 REST 요청이면 `ApiErrorResponse{status, error, message, path}`로 JSON 응답한다.

---

## 2. 제안 `/api/**` 엔드포인트

### 2.0 공통 규약

- 기본 경로는 `/api`, JSON(UTF-8). 날짜는 `format: date`(yyyy-MM-dd), 일시는 아래 미결 사항 참고.
- 인증은 기존 그대로 쿠키(`ACCESS_TOKEN`)를 쓴다. SPA는 `credentials: 'same-origin'`으로 보낸다.
- 상태를 바꾸는 요청(POST/PUT/PATCH/DELETE)에는 `X-XSRF-TOKEN` 헤더가 필요하다(3.4 참고).
- 오류는 모두 `application/problem+json`(RFC 9457, 3.1의 `Problem` 스키마)으로 통일한다.
- 이미지 URL은 서버가 완성해 내려준다(`*Url`). `*Path`(TMDB 원본 경로)는 기록 생성처럼 서버로 다시 보내야 할 때만 남긴다.
- enum은 요청과 응답 모두 **Java enum name**(예: `FUNNY`)을 쓴다. 표시 라벨은 `GET /api/records/options`로 받거나 프런트 상수로 둔다.

**공통 스키마**

```yaml
PageResponse<T>:        # Spring Page 직렬화 금지 → 명시 DTO
  content: T[]
  page: integer          # 0-based (현행 유지)
  size: integer
  totalElements: integer(int64)
  totalPages: integer
  first: boolean
  last: boolean

Problem:                 # RFC 9457 + 확장
  type: string(uri)      # 예: https://murabel.example/problems/validation (가상 도메인)
  title: string
  status: integer
  detail: string         # 사용자 표시용 한국어 메시지(현 ApiErrorResponse.message 대응)
  instance: string       # 요청 경로(현 path 대응)
  code: string           # 기계 판독용 (아래 코드 표)
  errors?: FieldError[]  # 400 VALIDATION_FAILED 일 때만
FieldError:
  field: string          # 예: "rating", "emotions", "passwordConfirm"
  code: string           # NotBlank, Size, Pattern, duplicate, mismatch …
  message: string        # 현행 Bean Validation 한국어 메시지 그대로
```

공통 응답 코드: 모든 엔드포인트에 `500 INTERNAL_ERROR`. 인증이 필요한 엔드포인트에는 `401 UNAUTHENTICATED`. ADMIN 엔드포인트에는 `403 FORBIDDEN`. 외부 API(TMDB/KOBIS/OMDb/영화관)에 의존하는 핵심 엔드포인트에는 `503 EXTERNAL_UNAVAILABLE`(`Retry-After` 헤더 권장. CircuitBreaker open 대기가 10s이므로 `Retry-After: 10` 정도).

### 2.1 tag: auth (8)

| # | 메서드 경로 | 요청 | 응답 | 상태 코드 | 대체 대상 |
|---|---|---|---|---|---|
| A1 | GET `/api/auth/me` | — | `CurrentUser` | 200; 401 `UNAUTHENTICATED`(익명. SPA는 이 401을 계기로 refresh를 시도) | layout의 `sec:authorize`, `currentUserId`, `isAdmin` 모델 |
| A2 | GET `/api/auth/csrf` | — | 204 + `Set-Cookie: XSRF-TOKEN` | 204 | 지연 생성되는 CSRF 토큰을 SPA 부팅 시 확보(3.4) |
| A3 | POST `/api/auth/login` | `LoginRequest{username: string, password: string(format: password)}` | `CurrentUser` + Set-Cookie(ACCESS/REFRESH) | 200; 400 `VALIDATION_FAILED`; 401 `INVALID_CREDENTIALS`(없는 계정, 비밀번호 불일치, 소셜 전용 계정을 구분하지 않음); 403 `ACCOUNT_PENDING`; 403 `ACCOUNT_SUSPENDED`(2026-12-18 전에는 `ACCOUNT_WITHDRAWN`) | `POST /login` + Login*Handler 리다이렉트 |
| A4 | POST `/api/auth/signup` | `SignupRequest{username, password, passwordConfirm, ageConfirmed}`(SignupForm 제약 그대로. 2026-12-18 실명 `name` 제거, 만 14세 확인 `ageConfirmed` 추가) | 201 `SignupResponse{username, status: "PENDING"}` | 201; 400 `VALIDATION_FAILED`(passwordConfirm `mismatch`, ageConfirmed `NotNull`·`AssertTrue` 포함); 409 `USERNAME_TAKEN` | `POST /auth/signup` |
| A5 | POST `/api/auth/refresh` (구현 경로. 작성 당시 제안은 `/api/auth/token/refresh`) | 쿠키 REFRESH_TOKEN | 204 + 새 쿠키 | 204; 401 `REFRESH_INVALID`, `REFRESH_EXPIRED`(재사용 탐지도 401) | `POST /auth/token/refresh` |
| A6 | POST `/api/auth/logout` | 쿠키 | 204 + 쿠키 삭제 | 204 | `POST /auth/logout` |
| A7 | POST `/api/auth/social-signup` (2026-12-18) | `SocialSignupRequest{ageConfirmed}` + 쿠키 `SOCIAL_SIGNUP`(소셜 콜백이 설정한 서명 쿠키) | 201 `SocialSignupResponse{status: "PENDING"}` + 쿠키 삭제 | 201; 400 `SOCIAL_SIGNUP_EXPIRED`·`VALIDATION_FAILED`; 403 `CSRF_INVALID`; 409 `SOCIAL_ACCOUNT_EXISTS` | 소셜 첫 로그인의 자동 가입(만 14세 확인 없이 계정을 만들던 것) |
| A8 | POST `/api/me/withdrawal` (2026-12-18) | `WithdrawalRequest{password?, confirmation?}` | 204 + 인증 쿠키 삭제. 계정·감상 기록·리프레시 토큰 즉시 파기 | 204; 400 `VALIDATION_FAILED`(`password`·`confirmation`); 401; 403 `CSRF_INVALID`; 409 `CANNOT_WITHDRAW_ADMIN` | 없음(새 기능) |

```yaml
CurrentUser:
  userId: integer(int64)
  username: string
  nickname: string        # displayNickname (nickname ?? username)
  role: enum [ROLE_USER, ROLE_ADMIN]
  admin: boolean          # 편의 필드
```

- `CurrentUser`는 JWT 클레임(userId, username, role, nickname)만으로 만들 수 있다. 다만 nickname 클레임은 닉네임 변경 직후에는 옛 값이다(미결 사항 참고). DB를 조회할지 정해야 한다.
- **쿠키 Path 문제**: REFRESH_TOKEN이 `Path=/auth`라 `/api/auth/token/refresh`로는 브라우저가 보내지 않는다. 방안 (a) refresh/logout만 `/auth/token/refresh`, `/auth/logout`에 그대로 두고 OpenAPI에는 `servers` 예외로 문서화한다. (b) Path를 `/api/auth`로 바꾼다. 이 경우 배포 시점에 기존 refresh 쿠키가 무효가 되어 사용자 전원이 다시 로그인해야 하고, 전환 기간에 두 경로를 모두 지원해야 한다. → (b)로 결정·구현(브리지 없이 1회 재로그인 허용, [README](README.md) 결정 표).
- **브라우저 리다이렉트로 유지할 것(/api 밖, OpenAPI에는 참고용으로만 기재)**: `GET /oauth2/authorization/{registrationId}`(google|naver), `GET /login/oauth2/code/{registrationId}`. SPA는 `<a href>`로 이동한다(fetch 금지). 성공/실패 핸들러의 리다이렉트 대상(`/records`, `/auth/login?disabled|withdrawn|error`)은 SPA 라우트가 같은 경로와 쿼리를 처리하면 수정할 필요가 없다.

### 2.2 tag: home (6)

전부 공개이고 GET이며 페이지네이션이 없다. 외부 의존 섹션은 **장애 시 200 + 빈 배열**(현행 fallback 유지). 503을 쓰지 않는다.

> 구현(홈 단계, 2026-12-11): 6개 모두 `api/openapi.yaml`의 `home` 태그로 구현했다. 응답 모델 이름은 `HomeSpotlight`, `HomeBoxOffice`(+`HomeBoxOfficeItem`), `HomeNowPlayingMovie`, `HomeUpcomingMovie`, `HomeTopRating`, `HomeRecentRecord`다. 아래 표는 작성 당시 제안이고, 구현과 달라진 점은 다음과 같다.
> - degrade 범위: 외부 API 뿐 아니라 캐시(Redis)·DB 오류도 그 섹션만 200 빈 목록이다(H5·H6 포함). 박스오피스는 `baseDate`와 빈 `items`.
> - H1: `mediaType`(항상 `movie`)을 넣고 `posterPath`·`backdropPath`는 뺐다. `rtScore`·`tmdbRating`은 스포트라이트 선정 시점 값(OMDb 를 새로 부르지 않음, README 결정 표).
> - H2: `movieNm`→`title`, `audiAcc`→`audienceAccumulated`. `tmdbId`·`mediaType`은 둘 다 있을 때만 준다.
> - H3·H4: `posterPath` 제거. H4 는 `releaseDateText` 대신 `releaseDate`(date)·`ddays`·`reRelease`.
> - H4 의 "확인 필요"(`LocalDate.now()`): 운영 compose 가 앱 컨테이너에 `TZ: Asia/Seoul`을 두어 지금까지 어긋나지는 않았다. 설정 하나에 기대지 않도록 홈 단계에서 날짜·시각을 모두 `TimeConfig`의 `Clock`(Asia/Seoul) 기준으로 맞췄다: 홈 API 와 서버 렌더링 홈의 오늘·어제·최근 7일·D-day, 개봉 예정작 후보 기간과 한국 개봉일 조회 기준일(`TmdbClient`, `TmdbHomeService`), 스포트라이트 워밍(`SpotlightScheduler`, `@Scheduled(zone = "Asia/Seoul")`), 엔티티 저장 시각(JPA auditing `DateTimeProvider`). 박스오피스 캐시 키도 호출하는 쪽이 정한 기준일이라, 화면의 기준일과 읽은 날짜가 자정 전후에도 같다.
> - H5: `avgRating`→`averageRating`, `rank` 추가. 3건 유지(주석의 "TOP 5"는 고침).
> - H6: 작성 시각 대신 작성일 `createdDate`(date)만 준다. 서버 렌더링 홈도 "MM.dd" 날짜만 보였고 화면이 시각을 쓰지 않아서다(초 이하 정밀도까지 공개하지 않음). 서버 렌더링 홈이 보이던 필드만 주고 사용자 ID 등은 넣지 않는다.
> - 캐시: 박스오피스(`dailyBoxOffice`)와 개봉 예정작(`upcomingMovies`)도 `nowPlaying`처럼 빈 목록(외부 장애 fallback)은 캐시하지 않는다. 동시 미스는 `SingleFlight`로 한 번만 계산한다(`@Cacheable(sync = true)`는 `unless`와 함께 쓸 수 없다). 성공 결과의 TTL(1일)은 그대로다.
> - 캐시: 홈 API 가 Java 코드에서 필드를 읽는 `dailyBoxOffice`·`todaySpotlight`를 타입 고정 직렬화기로 바꿨다(캐시 버전은 그대로, [cache.md](../cache.md)).

| # | 경로 | 응답 | 재사용 DTO | 비고 |
|---|---|---|---|---|
| H1 | `/api/home/spotlights` | `SpotlightDto[]` | `SpotlightDto` 그대로(tmdbId, title, originalTitle, posterPath, backdropPath, posterUrl, backdropUrl, releaseYear, overview, tmdbRating: number, rtScore: string) | `mediaType` 필드 추가 권장(현재는 movie 고정 가정). path 필드 2개는 제거해도 됨 |
| H2 | `/api/home/box-office` | `BoxOfficeResponse{baseDate: date, items: BoxOfficeItem[]}` | `BoxOfficeItemDto`(rank, movieNm→`title`로 바꾸는 것을 권장, posterUrl?, audiAcc: int64, tmdbId?, mediaType?) | `boxOfficeBaseDayText`("M월 d일")는 서버에서 포맷하지 말고 `baseDate`(어제, Asia/Seoul)로 보냄 |
| H3 | `/api/home/now-playing` | `NowPlayingItem[]` | `NowPlayingItem`(id, title, originalTitle, posterUrl) | upcoming 중 D-1 이상인 것을 빼는 로직(`excludeNotYetReleased`)은 **서버에 유지** |
| H4 | `/api/home/upcoming` | `UpcomingCard[]` | `UpcomingCard` 수정: `releaseDateText` 대신 `releaseDate: date`, `ddays: int`, `reRelease: boolean` | ddays는 서버에서 요청 시점(KST)에 계산. 작성 당시 HomeController는 `LocalDate.now()`를 쓰고 TimeConfig의 `Clock`(Asia/Seoul)을 쓰지 않아 컨테이너 TZ에 따라 어긋날 수 있었음 → 홈 단계에서 `Clock` 사용으로 고침(위 구현 메모) |
| H5 | `/api/home/top-ratings` | `TopRatingItem[]` | `TopRatingItem`(tmdbId, mediaType, title, posterUrl, avgRating: number, reviewCount: int64) | `limit` 기본 3(현행). 주석의 TOP 5와 맞출지 결정 필요 |
| H6 | `/api/home/recent-records` | `RecentRecordItem[]` | `RecentRecordItem`(id, title, posterUrl, nickname, createdAt, rating, oneLiner, goodPoints) | 4건 |

- 섹션을 나누는 이유: 섹션마다 캐시와 fallback이 이미 독립적이다. React가 섹션별 skeleton과 병렬 로딩을 할 수 있다. 하나가 느려도 나머지는 그려진다.
- 대안: `GET /api/home` 단일 집계(`HomeResponse{spotlights, boxOffice, nowPlaying, upcoming, topRatings, recentRecords}`). 요청 수는 1개로 줄지만 가장 느린 섹션(캐시 미스 시 KOBIS + TMDB 보강)이 전체 응답을 막는다.

### 2.3 tag: content (5)

| # | 메서드 경로 | 응답 | 상태 코드 |
|---|---|---|---|
| C1 | GET `/api/movies/{tmdbId}` | `MovieDetailResponse` | 200; 400 `INVALID_PARAMETER`(id가 숫자가 아님); 404 `CONTENT_NOT_FOUND`(TMDB 4xx 또는 null 응답. 현행 `redirect:/search` 대체); 503 `EXTERNAL_UNAVAILABLE`(TMDB 장애). OMDb 를 부르지 않는다(`ratings`는 TMDB 평점만, OMDb 평점은 C4) |
| C2 | GET `/api/tv/{tmdbId}` | `TvDetailResponse` | C1과 같음(OMDb 평점은 C5) |
| C3 | GET `/api/movies/{tmdbId}/booking-links` (PR #14) | `BookingLink[]` | **항상 200**: 예매 불가, 영화관 목록 장애, 서킷 오픈, 6초 초과, 풀 포화, Redis 장애 모두 `[]`. 404/503을 쓰지 않음(현행 "버튼만 숨김" 정책과 같음). 400(id 형식) |
| C4 | GET `/api/movies/{tmdbId}/ratings` | `ExternalRating[]` | **항상 200**: OMDb 장애·시간 초과·서킷 오픈·호출 한도 초과, 영화 정보 조회 실패(없는 영화 포함), IMDb ID 없음 모두 `[]`. 400(id 형식). `Cache-Control: no-store`(평점은 캐시하지 않음) |
| C5 | GET `/api/tv/{tmdbId}/ratings` | `ExternalRating[]` | C4와 같음. IMDb ID 는 TMDB 외부 ID 조회(부가, 실패하면 `[]`) |

```yaml
MovieDetailResponse:
  movie: TmdbMovieDetail     # 재사용: id, title, originalTitle, tagline, overview, posterPath, posterUrl, backdropUrl,
                             #        releaseDate, runtime, genres[{id,name}], voteAverage, voteCount,
                             #        originalLanguage, productionCountries[], imdbId
  ratings: ExternalRating[]
  murabel: MurabelSummary
  records: ContentRecordItem[]
TvDetailResponse:
  tv: TmdbTvDetail           # 재사용: id, name, originalName, overview, posterPath, posterUrl, backdropUrl,
                             #        firstAirDate, numberOfSeasons, numberOfEpisodes, genres, voteAverage, voteCount
  ratings: ExternalRating[]
  murabel: MurabelSummary
  records: ContentRecordItem[]
ExternalRating:              # OmdbRating 대체. 표현 필드(cssClass, emoji) 제거 → 프런트에서 source로 매핑
  source: enum [TMDB, IMDb, Rotten Tomatoes, Metacritic]   # OMDb Source 값 그대로(확인 필요: 실제 수신 값 목록)
  value: string              # "7.8", "85%", "7.5/10" 등 원본
  maxScore: string?          # "/10"
  voteCount: integer?        # 현행 count "(1,234)" 문자열 → 숫자로
MurabelSummary:
  averageRating: number?     # 기록 없으면 null (현행 0.0 + 빈 목록 분기 대체)
  recordCount: integer
ContentRecordItem:           # WatchRecord 엔티티 노출 대체 (신규 DTO)
  id: int64
  nickname: string
  watchedDate: date
  rating: number             # BigDecimal(2,1)
  oneLiner: string?
BookingLink:                 # 재사용(booking.dto.BookingLink), 직렬화 형태 고정 필요
  cinema: string             # "CGV" | "롯데시네마" | "메가박스" | "기타 영화관"
  url: string(uri)           # 외부 예매/검색 URL (target=_blank, rel=noopener noreferrer)
  kind: enum [DIRECT, MAIN, SEARCH]
  hint: string               # Kind.hint() — 표시 문구. 프런트 상수로 옮기면 제거 가능
```

- **C3을 분리하는 이유**: `linksFor`는 캐시 미스 때 최대 약 6초(병렬 조회 대기 상한)가 걸린다. 상세 본문(C1)을 이 시간에 묶지 않고 버튼만 늦게 나타나게 하기 위해서다.
- C3 구현 시 주의할 점: `linksFor(tmdbId, title, originalTitle)`에는 제목이 필요하다. 방안은 (a) 서버가 `getMovieDetail`을 다시 호출하는 것과 (b) 클라이언트가 `?title=&originalTitle=`을 넘기는 것이다.
  - (a)는 `TmdbClient.getMovieDetail`에 `@Cacheable`이 없어 TMDB를 한 번 더 호출하게 된다. 또 핵심 경로 메서드라 예외가 전파되므로 C3에서 잡아 `[]`로 바꿔야 한다.
  - (b)는 클라이언트 입력이 네이버 검색 URL과 제목 매칭에만 쓰이므로 위험이 낮다. 그래도 길이 제한과 검증(≤200자)을 둬야 하고, 남용 시 영화관 목록 캐시 미스를 유발하지는 않는다(목록은 단일 키 캐시).
  - **권장은 (a) + 영화 상세 캐시 추가.** → (a)로 결정·구현(2026-12-09, [README](README.md) 결정 표). 캐시는 `movieDetail.v1`(1시간, 성공 응답만), 제목 조회 실패도 `[]`.
- C3에 `Cache-Control: private, max-age=300` 정도를 권장한다. 빈 목록은 짧게 하거나 no-store로 둔다(서버도 빈 목록을 캐시하지 않는 정책과 맞춤).
- TV에는 예매 링크가 없다(현행 유지).
- **C4·C5(OMDb 평점)를 분리한 이유**: OMDb 는 상세 본문(C1·C2)이 동기로 기다리던 유일한 부가 호출이라, OMDb 가 느리면(최악 약 3초) 상세 화면 전체가 로딩에 머물렀다. 화면은 본문·평점(·예매 링크)을 동시에 요청하고, 본문을 먼저 그린 뒤 평점 배지 자리만 따로 채운다.
  - C4 는 IMDb ID 를 클라이언트에게 받지 않고 영화 상세 캐시(`movieDetail.v1`)에서 읽는다. C1·C3 와 거의 동시에 오므로 TMDB 는 보통 한 번만 부른다. C5 는 TMDB 외부 ID 를 부르는데, C2 가 더는 부르지 않으므로 TMDB 호출 수는 그대로다.
  - 상세 진입 한 번에 OMDb 호출은 C4(또는 C5) 한 번이다(5xx·429 면 한 번 더). C1·C2 는 OMDb 를 부르지 않는다. IMDb ID 가 없으면 OMDb 를 부르지 않아 레이트리미터의 일일 허가를 쓰지 않는다.
  - 서버 렌더링 상세(`/movie/{id}`, `/tv/{id}`)는 그대로 OMDb 를 동기로 부른다(정리 단계까지 유지).
- `records`는 현재 전체를 돌려준다(페이지네이션 없음). 기록이 늘어날 것에 대비해 `GET /api/contents/{mediaType}/{tmdbId}/records?page` 분리를 추후 과제로 둔다(이번 집계에는 포함하지 않음).

### 2.4 tag: person (1)

| P1 | GET `/api/people/{tmdbId}` | `TmdbPersonDetail` 재사용(id, name, profileUrl, biography, birthday, knownForDepartment, filmography[]{tmdbId, mediaType: enum[movie,tv], title, year, posterUrl}) | 200; 400; 404 `CONTENT_NOT_FOUND`(TMDB 404 포함); 502 `EXTERNAL_ERROR`(TMDB 401·403 등 404가 아닌 4xx); 503 `EXTERNAL_UNAVAILABLE`(429·5xx·타임아웃·서킷 오픈). 성공 응답만 서버 캐시(`personDetail`, 기본 6시간) |
|---|---|---|---|

### 2.5 tag: search (2)

| # | 메서드 경로 | 인증 | 요청 | 응답 | 상태 코드 |
|---|---|---|---|---|---|
| S1 | GET `/api/search` | 공개 | `q`(필수, 1~100자, trim) | `SearchResultItem[]`(= `TmdbSearchItem`: id, title, posterPath, posterUrl, mediaType: enum[movie,tv,person], releaseDate?) | 200(q가 비면 `[]` 또는 400 중 결정. 현행은 빈 목록); 503(통합 검색은 핵심 콘텐츠) |
| S2 | GET `/api/search/titles` | 공개로 바꿀지 결정(현행 `/api/tmdb/search`는 인증 필요) | `q` | `TmdbSearchItem[]`(movie와 tv만) | 200(장애 시 `[]`, fallback) |

- 헤더 자동완성: 현행은 S1과 같은 unified(장애 시 503)를 쓴다. resilience.md의 분류(자동완성은 부가 영역)대로라면 S2처럼 fallback이 있는 경로를 쓰거나 `?mode=suggest`로 degrade하도록 맞춰야 한다. → 자동완성은 장애 시 200 빈 목록, S1은 503 유지로 결정(2026-12-09). 서버 렌더링 헤더의 `/api/tmdb/search/unified`는 fallback 있는 `TmdbClient.searchMultiSuggest`로 바꿨다. SPA 헤더 자동완성 API 는 SPA 헤더에 드롭다운을 옮길 때 정한다.
- S1 `q`: 없으면 400 `INVALID_PARAMETER`, 100자 초과 400, 공백만이면 `[]`(현행 화면과 같음). S2 는 로그인 필요를 유지했다(결정 표 참고).
- 페이지네이션: TMDB 첫 페이지(최대 20건)만 쓰는 현행을 유지한다. 필요하면 `page` 파라미터를 추가한다.
- 전환 기간에는 `/api/tmdb/search`와 `/api/tmdb/search/unified`를 `deprecated: true`로 남기고 이후 제거한다.

### 2.6 tag: records (5)

> 구현(기록 단계 API, 2026-12-16): R1~R5 를 `api/openapi.yaml`의 `records` 태그로 구현했다. 아래는 구현에 맞춘 내용이고 정확한 계약은 스펙이 기준이다. R6(`GET /api/records/options`)은 만들지 않는다(표시 라벨은 화면 상수). `userId`·일시 필드도 싣지 않는다.

| # | 메서드 경로 | 인증 | 요청 | 응답 | 상태 코드 |
|---|---|---|---|---|---|
| R1 | GET `/api/records` | 공개(`filter=mine`은 인증 필요) | `page`(≥0, 기본 0), `size`(기본 20, 최대 50), `sort`: enum[latest, rating, title](기본 latest), `filter`: enum[all, mine](기본 all) | `PageResponse<RecordSummary>` | 200; 400(파라미터가 허용 밖. 서버 렌더링 목록은 지금처럼 조용히 대체한다); 401(`filter=mine` + 익명. 현행 리다이렉트 대체) |
| R2 | GET `/api/records/{id}` | 공개 | — | `RecordResponse` | 200; 404 `RECORD_NOT_FOUND` |
| R3 | POST `/api/records` | 인증 | `RecordRequest` | 201 + `Location: /api/records/{id}` + `RecordResponse` | 201; 400 `VALIDATION_FAILED`(+errors[]); 401 |
| R4 | PUT `/api/records/{id}` | 인증(본인 또는 ADMIN) | `RecordRequest` | `RecordResponse` | 200; 400; 401; 403 `RECORD_FORBIDDEN`(현행 flash "본인의 감상평만 수정할 수 있습니다." 대체); 404. 입력 오류와 겹치면 403·404 가 먼저 |
| R5 | DELETE `/api/records/{id}` | 인증(본인 또는 ADMIN) | — | 204 | 204; 401; 403; 404 |

```yaml
RecordRequest:                 # RecordForm 대체(JSON). 제약 그대로 이관
  title: string (1..200, required)
  watchedDate: date (required)
  tmdbId: int64?               # tmdbId 있으면 mediaType 필수(현행 RecordForm 도 검증함)
  mediaType: enum [movie, tv]?
  posterPath: string?          # TMDB 원본 경로 "/abc.jpg". RecordForm 이 형식을 검사한다
  oneLiner: string? (≤1000)
  immersion: enum [GOOD, NORMAL, BAD] (required)
  story: enum [CONVINCING, SO_SO, BAD] (required)
  emotions: enum[] [FUNNY, TENSE, SAD, LINGERING, SCARY, NONE] (1개 이상, 중복은 한 번만 저장)
  goodPoints: string? (≤1000)
  badPoints: string? (≤1000)
  taste: enum [MATCH, MISMATCH] (required)
  rating: number (0.5..5.0, 0.5 단위, required)

RecordSummary:                 # RecordListItem 평탄화(중첩 detail 제거)
  id: int64
  title: string
  watchedDate: date
  thumbnailUrl: string?
  rating: number
  emotions: Emotion[]          # enum name
  oneLiner: string?            # 목록의 티켓 카드가 쓴다
  nickname: string             # 공개 이름(User#getPublicNickname), filter=mine 도 같다
  editable: boolean            # 서버 계산(본인 또는 ADMIN) → 클라이언트에 currentUserId/isAdmin 비교 로직 불필요

RecordResponse:                # RecordDetail 확장 — 상세 화면 + 수정 폼 prefill 겸용
  id, title, watchedDate, thumbnailUrl?, oneLiner?, goodPoints?, badPoints?, rating, nickname, editable
  immersion: enum              # 현행 RecordDetail 은 표시 라벨 문자열만 → enum name 으로 (라벨은 화면 상수)
  story: enum
  emotions: enum[]             # 현행 ", " join 문자열 대체
  taste: enum
  content: {tmdbId: int64, mediaType: enum[movie,tv], posterPath: string?}?   # 수정 폼 prefill 과 작품 링크용. movie·tv 가 아닌 예전 연결은 null
```

- 목록 모달은 없앤다. 카드를 누르면 상세 페이지로 이동하고 R2 를 부른다(2026-12-16 결정). 그래서 목록 항목에는 카드에 필요한 값만 싣는다.
- 수정 폼은 R2 의 `content`(tmdbId, mediaType, posterPath)를 받아 그대로 돌려보낸다. `tmdbId` 없이 저장하면 작품 연결이 해제된다.
- 저장 후에는 저장한 기록의 상세(`/records/{id}`)로 이동한다(2026-12-16 결정). 이동과 안내 문구는 클라이언트가 맡는다.

### 2.7 tag: my-page (3)

API 와 화면을 모두 구현했다(2026-12-17). nginx 는 `/my-page`, `/my-page/records`, `/my-page/profile`의 GET·HEAD 를 SPA 로, POST 를 Spring 으로 보낸다. 서버 렌더링 컨트롤러는 정리 단계까지 남는다.

| # | 메서드 경로 | 요청 | 응답 | 상태 코드 |
|---|---|---|---|---|
| M1 | GET `/api/me/stats` | — | `MyStats` | 200; 401 |
| M2 | PATCH `/api/me/nickname` | `{nickname: string}` | `CurrentUser`(바뀐 값). 액세스 토큰은 다시 발급하지 않는다(README 결정 표 Q4) | 200; 400 `VALIDATION_FAILED`; 401; 403 `CSRF_INVALID`; 409 `NICKNAME_TAKEN`(사전 검사와 저장할 때의 UNIQUE 제약 위반 둘 다) |
| M3 | GET `/api/me/nickname-availability?nickname=` | `nickname`(빈 값 허용) | `NicknameAvailability{available: boolean, reason: enum[OK, INVALID_FORMAT, TAKEN], message: string}` | 200(형식 오류도 200 + available=false); 400 `INVALID_PARAMETER`(파라미터 자체가 없음); 401 |

```yaml
MyStats:                       # MyPageStatsService 의 집계를 옮긴 것
  totalCount, yearlyCount, monthlyCount: int64
  averageRating: number?       # 소수 1자리. 기록이 없으면 null(서버 렌더링 화면이 받는 값은 0)
  tasteMatchRate: number?      # 0~1. 기록이 없으면 null
  monthlyCounts: [{yearMonth: "yyyy-MM", count: int64}]   # 최근 12개월, 오래된 달부터, 0건인 달 포함
  emotionDistribution: [{emotion: RecordEmotion, count: int64, percent: int32}]   # 많은 순, percent 합은 100
```

- 대상은 항상 인증 정보의 사용자이고 요청에서 사용자 id 를 받지 않는다. 토큰의 사용자가 없거나 `ACTIVE`가 아니면 401 이다(`GET /api/me`와 같은 기준). 다만 M2·M3 의 닉네임 형식 오류는 이 확인보다 먼저 알린다(기록 작성과 같은 순서).
- 닉네임 규칙(2~50자, `^[가-힣a-zA-Z0-9_]+$`)과 400 의 문구는 `NicknameUpdateForm` 한곳에 있고 M2·M3 이 함께 쓴다. 지금 내 닉네임은 M2 에서 200, M3 에서 `OK`다.
- M3 은 안내용이다. 확인한 뒤 다른 사용자가 먼저 저장할 수 있으므로 최종 판단은 M2 의 응답이다.
- `maxMonthlyCount`, 도넛 조각의 `offset`, 감정의 표시 라벨과 CSS code 는 싣지 않는다. 화면이 계산하거나 상수로 갖는다.
- "내 기록" 탭은 별도 엔드포인트를 두지 않고 `GET /api/records?filter=mine`(R1)을 재사용한다(현행 `/my-page/records`와 모델이 같음).
- 프로필 탭의 `currentNickname`은 `GET /api/me`의 nickname을 쓴다.
- 화면은 `percent`를 쓰지 않고 `count`로 비율을 계산한다. 취향에 맞은 편수는 `tasteMatchRate * totalCount`를 반올림해 구한다.

### 2.8 tag: admin (4) — 전부 `ROLE_ADMIN`

API 와 화면을 구현했다(2026-12-17). 2026-12-18 관리자 "탈퇴"를 "이용 정지"로 바꿨다(상태값 `WITHDRAWN` → `SUSPENDED`, `withdraw` → `suspend`, 응답의 실명 `name` 제거). 화면은 `/admin/members`(이용 정지 회원은 `?view=suspended`)이고, nginx 는 이 경로의 GET·HEAD 만 SPA 로 보낸다.

| # | 메서드 경로 | 요청 | 응답 | 상태 코드 |
|---|---|---|---|---|
| D1 | GET `/api/admin/users?status=` | `status`: enum[PENDING, ACTIVE, SUSPENDED] 배열(선택, `status=PENDING&status=ACTIVE`처럼 되풀이). 없으면 이용 정지되지 않은 회원 전체 | `AdminUser[]` | 200; 400 `INVALID_PARAMETER`(빈 값, 모르는 값); 401; 403 `FORBIDDEN` |
| D2 | POST `/api/admin/users/{id}/approve` | — | `AdminUser`(바뀐 값) | 200; 400; 401; 403 `FORBIDDEN`·`CSRF_INVALID`; 404 `USER_NOT_FOUND`; 409 `INVALID_STATUS_TRANSITION`(`PENDING`이 아님) |
| D3 | POST `/api/admin/users/{id}/suspend` | — | `AdminUser`(바뀐 값). 데이터는 지우지 않는다 | D2 와 같고 409 는 `CANNOT_SUSPEND_SELF`(본인) 또는 `INVALID_STATUS_TRANSITION`(이미 `SUSPENDED`) |
| D4 | POST `/api/admin/users/{id}/restore` | — | `AdminUser`(바뀐 값) | D2 와 같고 409 는 `INVALID_STATUS_TRANSITION`(`SUSPENDED`가 아님) |

```yaml
AdminUser:                    # User 엔티티 노출 대체 — password, providerId 필드 절대 미포함
  id: int64
  username: string            # 소셜 회원은 제공자 이름 + providerId 로 만든 값. 화면은 보이지 않는다
  nickname: string            # User#getDisplayNickname
  status: enum [PENDING, ACTIVE, SUSPENDED]   # 실명(name)은 2026-12-18 부터 받지도 싣지도 않는다
  role: enum [USER, ADMIN]    # CurrentUser 와 같은 표기
  provider: enum [GOOGLE, NAVER]?   # null = 아이디·비밀번호 가입
  createdAt: date-time        # 오프셋 포함(+09:00)
  lastLoginAt: date-time?
  self: boolean               # 요청한 관리자 본인. 본인은 이용 정지할 수 없으므로 화면이 버튼을 두지 않는다
```

- **순서**: 관리자, 승인 대기, 활성, 이용 정지 순이고 같은 묶음 안에서는 최근 가입 순이다. 가입 시각까지 같으면 id 가 큰 쪽이 먼저라 순서가 항상 같다. 이용 정지되지 않은 회원의 순서는 서버 렌더링 화면(`findAllForAdmin`)과 같다. 이용 정지된 관리자는 이용 정지 묶음에 넣는다.
- **권한**: 액세스 토큰의 역할은 `SecurityConfig`가, DB 의 현재 상태와 역할은 서비스가 확인한다. 토큰의 사용자가 없거나 `ACTIVE`가 아니면 401(`GET /api/me`와 같은 기준), 관리자가 아니면 403 이다.
- **상태 변경**은 지금 상태를 조건에 넣은 UPDATE 한 번이다(`UserRepository.changeStatusIfIn`). 이용 정지는 리프레시 토큰 폐기와 한 트랜잭션이라 하나만 반영되지 않는다. 승인과 이용 정지가 동시에 오면 승인 → 이용 정지 순서로 처리된 경우에만 둘 다 200 이고, 마지막 상태는 항상 이용 정지다.
- 상태 전이를 동사형 액션 엔드포인트로 둔 이유: suspend 에는 리프레시 토큰 전체 폐기라는 부수효과가 있다.
- 페이지 나누기는 하지 않는다(현재 화면에도 없다).
- 회원 목록 화면은 `status` 없이 한 번 조회해 승인 대기와 활성으로 나누고, 이용 정지 회원은 `status=SUSPENDED`로 조회한다.
- `/admin/users`에서 `/admin/members`로 가는 리다이렉트는 Spring(`AdminController`)이 그대로 한다. SPA 에는 이 주소로 가는 링크가 없다. 정리 단계에서 없앨지 nginx 로 옮길지 정한다.

---

## 3. 깔끔하게 대응되지 않는 것들

### 3.1 오류 본문 통일 — RFC 9457 ProblemDetail

현행 `GlobalExceptionHandler`는 HTML 뷰와 `ApiErrorResponse{status, error, message, path}`를 함께 쓰고, `isRestRequest()`(경로가 `/api/`이거나 Accept 헤더로 판단)로 분기한다. SPA로 전환하면 다음처럼 정리한다.

- `/api/**` 전용 `@RestControllerAdvice`가 `ProblemDetail`(Spring 6+ 내장)을 반환한다. `ApiErrorResponse`와 HTML 분기는 Thymeleaf를 제거할 때 함께 삭제한다. 전환 기간에는 두 핸들러가 공존하므로 `@Order`와 `basePackages`(또는 `assignableTypes`)로 범위를 분리한다.
- `RestAuthenticationEntryPoint`(401)와 **AccessDeniedHandler(403. 현재 커스텀 핸들러가 없음)** 도 같은 `Problem` 형식으로 응답하게 한다. 필터 단계 예외는 ControllerAdvice가 잡지 못하기 때문이다.

| 예외 (현행) | 현행 상태 | 제안 status / code |
|---|---|---|
| `NoResourceFoundException` | 404 | 404 `NOT_FOUND` |
| `HttpRequestMethodNotSupportedException` | 405 | 405 `METHOD_NOT_ALLOWED` |
| `EntityNotFoundException` | 404 | 404 `RECORD_NOT_FOUND` 등(리소스별) |
| `ExternalApiClientException`(TMDB 4xx) | 404 | 404 `CONTENT_NOT_FOUND` |
| `IllegalArgumentException`, `MethodArgumentNotValidException`, `BindException` | 400 | 400 `VALIDATION_FAILED` + `errors[]`(필드 에러를 FieldError로 변환) |
| **`HttpMessageNotReadableException`**(잘못된 JSON, 잘못된 enum 값) | 현재 미처리라 500 | 400 `MALFORMED_REQUEST` |
| **`MethodArgumentTypeMismatchException`**(`/api/movies/abc`) | 현재 미처리라 500(확인 필요) | 400 `INVALID_PARAMETER` |
| **`MissingServletRequestParameterException`**(`/api/search` q 누락) | 현재 미처리라 500(확인 필요) | 400 `INVALID_PARAMETER` |
| `InvalidRefreshTokenException`, `ExpiredRefreshTokenException` | 401 | 401 `REFRESH_INVALID` / `REFRESH_EXPIRED` |
| `AccessDeniedException` | 403 | 403 `FORBIDDEN`, 소유권 위반은 `RECORD_FORBIDDEN` |
| `ExternalApiTransientException`, `ResourceAccessException`, `CallNotPermittedException`, `RequestNotPermitted`, `BulkheadFullException` | 503 | 503 `EXTERNAL_UNAVAILABLE` + `Retry-After`. 확장 필드 `source: tmdb|kobis|omdb` 정도는 노출해도 무방(확인 필요: 내부 구성 노출 정책) |
| **`IllegalStateException`**(UserService.findById, "로그인된 사용자를 찾을 수 없습니다") | 500 | 대상 사용자는 404 `USER_NOT_FOUND`. 로그인 사용자가 DB에 없으면(토큰은 유효한데 삭제된 경우) 401 |
| `UserAlreadyExistsException` | 컨트롤러에서 잡음 | 409 `USERNAME_TAKEN` |
| `DataIntegrityViolationException`(닉네임) | 컨트롤러에서 잡음 | 409 `NICKNAME_TAKEN` |
| `Exception` | 500 | 500 `INTERNAL_ERROR`(detail은 일반 문구, 스택이나 내부 메시지는 노출 금지) |

- 의도적으로 503을 쓰지 않는 엔드포인트: home 6개, C3 booking-links, S2 titles, ratings 하위 데이터. 이들은 degrade(빈 배열이나 null)로 응답한다. 이 정책을 OpenAPI 각 operation의 `description`에 "degraded: 200 + []"로 명시한다.
- 응답 보안: 현행처럼 `detail`에 예외 메시지 원문(id 등)을 넣지 않는다. 로그에만 남긴다.

### 3.2 BindingResult와 서버 측 폼 검증

- 현행 3곳: RecordForm(생성/수정), SignupForm, NicknameUpdateForm. 모두 실패하면 같은 템플릿을 다시 렌더하고 `th:errors`로 필드 메시지를 보인다.
- API에서는 `@Valid @RequestBody`로 받는다. `MethodArgumentNotValidException`이 나면 400 Problem과 `errors[]{field, code, message}`를 반환하고, React 폼이 `field`로 매핑한다. 메시지는 현재 어노테이션의 한국어 메시지를 그대로 쓴다.
- 컨트롤러가 직접 하는 교차 검증과 중복 검사(`rejectValue`)는 400 `errors[]`와 409 중 하나를 골라야 한다. 권장: 비밀번호 확인 불일치는 400 `errors[{field: passwordConfirm, code: mismatch}]`, 아이디와 닉네임 중복은 409(동시성 경합 포함).
- 클라이언트 측 검증(OpenAPI 스키마로 생성한 zod 등)은 UX용일 뿐이다. 서버 검증이 기준이다.

### 3.3 flash 속성과 POST 후 리다이렉트

| 현행 | API 전환 |
|---|---|
| 기록 생성/수정/삭제 후 flash `success`와 `redirect:/records` | 201/200/204를 반환하고, 클라이언트가 토스트를 띄우고 라우팅한다 |
| 권한 없음이면 flash `error`와 리다이렉트 | 403 Problem. 클라이언트가 토스트와 라우팅을 처리 |
| 관리자 본인 탈퇴 시 flash `errorMessage`(표시 안 되는 버그) | 409 Problem |
| `redirect:/my-page/profile?success` | 200을 받고 클라이언트 토스트 |
| `redirect:/auth/login?signupSuccess` | 201을 받고 클라이언트가 `/auth/login`으로 이동하면서 상태를 전달 |
| 상세 null이면 `redirect:/search` | 404를 받고 클라이언트가 "찾을 수 없음" 화면 표시 |
| 로그아웃 후 `redirect:/` | 204를 받고 클라이언트가 홈으로 이동하며 쿼리 캐시 초기화 |

- Thymeleaf를 완전히 제거하면 `CookieFlashMapManager`(`FLASH` 쿠키)와 `WebConfig` 빈도 삭제 대상이다. 전환 기간에는 SSR 화면이 남아 있는 동안 유지한다.

### 3.4 쿠키, CSRF, 토큰 갱신

- **배포 형태**: SPA 정적 파일을 같은 오리진(Spring static 또는 앞단 리버스 프록시)에서 서빙할 것을 권장한다. 그러면 SameSite=Lax 쿠키와 CSRF 쿠키가 그대로 동작하고 CORS 설정이 필요 없다. 개발 중에는 Vite dev server의 `/api`, `/auth`, `/oauth2`, `/login/oauth2` 프록시를 쓴다.
- **CSRF**: 현행 `CookieCsrfTokenRepository.withHttpOnlyFalse()`를 유지한다. SPA는 `XSRF-TOKEN` 쿠키를 읽어 `X-XSRF-TOKEN` 헤더로 보낸다. 주의할 점은 두 가지다.
  1. Spring Security 6+ 기본 `XorCsrfTokenRequestAttributeHandler`(BREACH 마스킹)는 헤더로 받은 원문 쿠키 값을 그대로 검증하지 못할 수 있다. SPA용 요청 핸들러 설정이 필요하다(Spring Security 6.4+의 `csrf.spa()` 또는 공식 문서의 SPA 예제). **현재 Boot 4 / Security 7 버전에서 API 이름과 동작은 확인 필요**이며, 착수 전에 공식 문서로 확인한다.
  2. 토큰은 지연 생성되므로 첫 상태 변경 요청 전에 쿠키가 없을 수 있다. 부팅 시 `GET /api/auth/csrf`(A2)로 확보하거나 토큰을 강제로 로드하는 필터를 둔다.
  - `NullAuthenticatedSessionStrategy`는 유지한다(JSON 응답 후 XSRF 쿠키가 삭제되는 회귀를 막기 위해서다. `SecurityConfigCsrfCookieTest`가 이를 지킨다).
- **401과 refresh**: 액세스 토큰 TTL은 15분인데 현재 프런트는 refresh를 호출하지 않는다. SPA에는 다음이 필요하다.
  - fetch 래퍼가 401을 받으면 `POST refresh`를 한 번 호출한 뒤 원 요청을 재시도한다. refresh도 실패하면 로그인 화면으로 보낸다.
  - **refresh는 반드시 single-flight(동시 1회)여야 한다.** 리프레시 토큰은 일회용이고 재사용을 탐지하면 family 전체를 폐기한다. 병렬 요청 여러 개가 동시에 401을 받아 같은 refresh 쿠키로 갱신을 시도하면, 두 번째 요청이 "재사용"으로 판정되어 **사용자가 강제 로그아웃된다.** 여러 탭에서도 같은 일이 생길 수 있다. 이 경우 BroadcastChannel/Web Locks로 조율하거나, 서버에 짧은 유예(grace) 창을 두는 것을 검토한다(확인 필요).
- **nickname 클레임 지연**: 닉네임을 바꿔도 JWT 클레임은 다음 재발급 때까지 옛 값이다. 그래서 `GET /api/me`가 DB를 조회해 최신 값을 준다. M2 는 토큰을 다시 발급하지 않는다(README 결정 표 Q4).
- **refresh 쿠키 Path**: 2.1에서 다룬 `/auth`와 `/api/auth` 결정 사항.

### 3.5 브라우저 리다이렉트로 남아야 하는 것

- OAuth2 시작(`/oauth2/authorization/{id}`)과 콜백(`/login/oauth2/code/{id}`)은 IdP와 주고받는 302 왕복이라 XHR로 처리할 수 없다. 인가 요청 저장은 서명 쿠키(`CookieOAuth2AuthorizationRequestRepository`, 10분)를 그대로 쓴다.
- 성공 시 `/records`, 실패 시 `/auth/login?disabled|withdrawn|error`로 보낸다. SPA 라우트가 같은 경로를 처리하면 수정할 필요가 없다. 프런트 오리진이 다르다면 `app.frontend.base-url` 설정을 도입해야 한다.
- 폼 로그인 `POST /login`은 A3(JSON 컨트롤러)으로 대체한다. 구현 방식은 둘 중 하나다. (a) 별도 `@RestController`에서 `AuthenticationManager.authenticate()`를 호출한 뒤 `TokenService.issueTokenPair`와 `CookieUtil.writeTokens`를 실행한다(권장). (b) `formLogin`을 유지하되 JSON 성공/실패 핸들러를 추가한다. 상태 예외 매핑은 `DisabledException`→403 `ACCOUNT_PENDING`, `LockedException`→403 `ACCOUNT_WITHDRAWN`, 그 밖은 401이다.
- SPA fallback: `/api/**`, `/auth/token/**`, `/oauth2/**`, `/login/oauth2/**`, `/actuator/**`, 정적 자산을 제외한 GET 요청은 `index.html`로 forward해야 한다. 그래야 `/movie/123`을 새로고침해도 동작한다. 기존 Thymeleaf 경로와 겹치는 기간에는 화면 단위로 하나씩 넘긴다(4장).

### 3.6 그 밖의 매핑 이슈

- **엔티티 노출 3곳을 DTO로 바꿔야 한다.** `records: List<WatchRecord>`(content 상세) → `ContentRecordItem`. `users: List<User>`(admin, password 해시 포함) → `AdminUser`. `page: Page<WatchRecord>` → `PageResponse`.
- **표현용 필드를 서버에서 빼야 한다.** `OmdbRating.cssClass`와 `emoji()`, `BookingLink.Kind.hint()`, `boxOfficeBaseDayText`, `UpcomingCard.releaseDateText`, TMDB 평점 count의 `"(1,234)"` 포맷. 원시값으로 보내고 프런트에서 포맷한다.
- **Emotion 이중 코드**: enum name(`LINGERING`)과 CSS code(`linger`). API는 name으로 통일하고, CSS 키는 options의 `cssKey`로 준다.
- **일시 타입**: `createdAt`, `lastLoginAt`은 `LocalDateTime`(오프셋 없음)이다. 둘 다 서비스 `Clock`(Asia/Seoul)으로 만든 서울 시각이고 JVM 시간대에 의존하지 않는다(`JpaAuditingConfig`, `UserService.recordLogin`). API 는 일시를 오프셋을 포함한 ISO 8601(예 `2026-12-09T21:30:00+09:00`)로 보낸다(2026-12-09 결정). 일시를 싣는 API 는 관리자 회원 관리(2.8)뿐이다(홈의 최근 감상평은 날짜만 준다).
- **XSS**: 현행 템플릿은 `th:text`로 이스케이프한다. React도 기본적으로 이스케이프한다. 다만 `oneLiner`, `goodPoints`, `badPoints`, `biography`, `overview`를 `dangerouslySetInnerHTML`로 넣지 않는다. 외부 예매 URL(C3)은 서버가 만든 고정 호스트이므로 `href`에 그대로 써도 되지만, 프런트에서 `https:` 스킴 검사를 한 번 더 하기를 권장한다.

---

## 4. 권장 전환 순서

전제: Strangler 방식으로 진행한다. 화면 단위로 `/api` + React 라우트를 추가하고, 해당 Thymeleaf 경로를 SPA fallback으로 넘긴다. 같은 오리진과 쿠키 인증을 유지한다.

| 단계 | 대상 | 이유 |
|---|---|---|
| 0. 기반 | `Problem` 핸들러(`/api/**` 전용), `PageResponse`, 401/403 Problem 핸들러, A1 `me`, A2 `csrf`, CSRF SPA 설정, refresh single-flight fetch 래퍼, OpenAPI 골격과 코드 생성 파이프라인, SPA fallback forward | 이후 모든 화면이 기대는 공통 계약이다. CSRF와 refresh는 처음에 틀리면 화면마다 장애가 재발한다 |
| 1. 읽기 전용 공개 화면 | search(S1, S2), person(P1), content(C1, C2, C3 booking-links) | 부작용이 없고 인증 분기도 거의 없다. 외부 API 장애 계약(404/503/degrade)을 가장 먼저 검증할 수 있다. 응답 모델이 기존 DTO 재사용 위주라 작업량이 적다. C3 분리로 상세 페이지 지연(최대 약 6초)을 바로 개선할 수 있다 |
| 2. home | H1~H6 | 공개 화면이고 읽기 전용이다. 섹션 분리와 degrade 패턴이 1단계에서 검증된 상태다. 첫 화면이라 체감 효과가 크다. Swiper 등 UI 이식 비용이 있으므로 1단계 다음에 둔다 |
| 3. records | R1~R6 | 핵심 CRUD다. 검증 오류(errors[]), 소유권 403, CSRF 상태 변경을 처음으로 실제로 쓰는 곳이다. 0단계 기반이 안정된 뒤에 한다. 목록 모달과 수정 폼 prefill을 정리하는 것도 이 단계다 |
| 4. my-page | M1~M3 (+R1 `filter=mine` 재사용) | records 컴포넌트를 재사용한다. API 와 화면을 구현했다(2026-12-17) |
| 5. auth 화면 | A3 login, A4 signup, A5/A6, OAuth2 리다이렉트 경로 정리 | 로그인 화면은 마지막까지 SSR로 두어도 쿠키 기반이라 SPA 화면과 공존할 수 있다. refresh 쿠키 Path 변경처럼 전 사용자에게 영향을 주는 결정은 나머지 화면이 안정된 뒤 한 번에 처리하는 편이 안전하다 |
| 6. admin | D1~D4 | 사용자 수가 적고 영향 범위가 작다. User 엔티티 노출 제거가 필수다. 어느 단계에서든 할 수 있지만 우선순위는 낮다. API 와 화면을 구현했다(2026-12-17) |
| 7. 정리 | Thymeleaf, thymeleaf-extras-springsecurity, `CookieFlashMapManager`, `ApiErrorResponse`, `isRestRequest` 분기, `/api/tmdb/*` alias, error 템플릿, static/js 제거. `RestAuthenticationEntryPoint`를 단순화 | 공존 기간의 이중 경로를 제거한다. 구현했다(2026-12-18): 화면 컨트롤러·템플릿·`static/` 전부와 화면만 쓰던 서비스 메서드·DTO 를 지웠고, 배포 전에 열어 둔 화면의 폼 POST·`/admin/users` 리다이렉트도 끊었다. `POST /auth/logout`은 SPA 로그아웃의 대체 경로라 남겼다. 미인증·접근 거부와 핸들러 밖 오류(없는 경로 404, 405 등)·`/error`는 경로와 관계없이 `Problem`이다(3.1 표의 `NOT_FOUND`·`METHOD_NOT_ALLOWED` 코드). 화면용 nginx 분기 정리는 별도 PR(#76) |

---

## 5. 미결 사항과 결정 필요 목록

1. REFRESH_TOKEN 쿠키 Path: `/auth` 유지(refresh와 logout은 `/api` 밖에 둠)와 `/api/auth` 이전(전원 재로그인) 중 선택.
2. refresh single-flight와 다중 탭 조율. 서버 측 재사용 탐지 유예 창 도입 여부.
3. CSRF SPA 핸들러 설정. Boot 4 / Security 7에서 `csrf.spa()` 등 API 확인 필요.
4. ~~C3 booking-links에서 제목을 얻는 방식~~ → 서버 재조회 + 영화 상세 캐시(2026-12-09 결정, 구현).
5. ~~헤더 자동완성이 core(503)와 degrade 중 어느 쪽을 쓸지. `/api/tmdb/search`를 공개할지~~ → 자동완성은 200 빈 목록으로 degrade, `/search`(S1)는 503 유지(2026-12-09 결정). 제목 검색(S2 `/api/search/titles`)은 로그인 필요 유지.
6. ~~home 섹션 분리(6개)와 단일 집계 중 선택. TOP 평점 3건과 5건 중 선택~~ → 섹션 6개를 각각 엔드포인트로, 각각 빈 목록 degrade. TOP 평점 3건 유지(2026-12-09 결정, 홈 단계에서 구현).
7. ~~일시 직렬화(`LocalDateTime`과 `OffsetDateTime`). `YearMonth` 직렬화 형태~~ → 날짜 `yyyy-MM-dd`, 일시 ISO 8601 오프셋 포함(`+09:00`), 연월 `yyyy-MM`(2026-12-09 결정).
8. 미처리 예외(`HttpMessageNotReadable`, `MethodArgumentTypeMismatch`, `MissingServletRequestParameter`)가 지금 500인지 테스트로 확인하고 400으로 매핑.
9. 기존 버그로 함께 정리할 것: admin `errorMessage` flash가 표시되지 않음, `UserService.findById`가 500을 냄, approve와 restore에 상태 검사가 없음, 기록 생성 검증 실패 시 썸네일이 리셋됨, 수정 폼에 posterPath가 빠짐, ~~HomeController가 `Clock`을 쓰지 않음~~(홈 단계에서 `Clock` 사용으로 고침).
10. rating 단위: 0.5 단위 서버 강제(400)로 결정(2026-12-09, 기록 단계에서 구현). `tmdbId`/`mediaType` 동반 필수 검증은 현행 `RecordForm`이 이미 한다.
11. OMDb `Source` 실제 값 목록(enum으로 할지 string으로 할지)은 확인 필요.
