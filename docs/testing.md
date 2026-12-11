# 테스트와 CI

> [← README](../README.md)

테스트 클래스 103개, 테스트 891개(매개변수 테스트는 경우마다 셈, 2026-12-11 홈 API 추가 기준). `backend/`에서 `./gradlew test`로 전부 실행되며 외부 API·Redis·MySQL 없이 H2와 목만으로 돌아갑니다. 예외로 `RefreshTokenMySqlRevokeTest` 등 MySQL 테스트는 Testcontainers 로 운영과 같은 MySQL(`mysql:8.4`)을, `MovieDetailRedisContainerTest`·`HomeCacheRedisContainerTest`는 운영 compose 와 같은 Redis(`redis:8.6.3-alpine`)를 띄워 돌고, Docker 가 없으면 건너뜁니다. CI 에서는 `DockerAvailableInCiTest`가 Docker 를 쓸 수 있는지 확인해 이 테스트가 조용히 건너뛰어지지 않게 합니다. 스키마는 테스트에서도 Flyway 마이그레이션으로 만들어 마이그레이션 파일과 엔티티의 불일치를 바로 잡아냅니다.

## 계층별 구성

| 계층 | 도구 | 대상 |
|------|------|------|
| 단위 | JUnit 5 + Mockito | 토큰 발급·재발급·폐기, JWT 파싱, 통계 계산기, 이미지 URL 조립, OAuth 속성 매핑, 캐시 설정, 한국 개봉일 선택·D-Day 계산 |
| 컨트롤러 | `@WebMvcTest` + 실제 `SecurityConfig`, standalone MockMvc | 인증·기록·마이페이지·홈 컨트롤러의 인가 규칙과 뷰 렌더링 |
| 리포지토리 | `@DataJpaTest` | 감상 기록 조회 쿼리, JPA Auditing |
| 통합 | `@SpringBootTest` | Resilience4j 데코레이터, 리프레시 토큰 캐시, 동시 재발급, 운영 데이터 시딩, 컨텍스트 로딩 |

테스트 프로파일(`backend/src/test/resources/application-test.properties`)은 더미 API 키와 JWT 시크릿을 제공하고, 컨텍스트마다 다른 이름의 인메모리 H2(`MODE=MySQL`)를 씁니다. `@DataJpaTest`가 MODE 없는 임베디드 DB로 바꾸지 않도록 `spring.test.database.replace=none`을 둡니다.

## 설계 결정을 검증하는 테스트

동작만이 아니라 문서에 적은 설계 결정이 실제로 지켜지는지를 테스트로 검증합니다.

- **중요도별 장애 대응** — `ExternalClientResilienceTest`: RestClient 빈을 항상 전송 오류를 내는 스텁으로 바꿔 놓고, 부가 호출(홈 캐러셀, OMDb 평점, 작품별 한국 개봉일)은 빈 결과·null을 반환하고(TMDB 부가 호출은 재시도 소진 후, OMDb는 전송 오류를 재시도하지 않고 바로) 핵심 호출(영화 상세)은 예외를 전파하는지 각각 검증합니다.
- **OMDb 지연이 상세 화면을 오래 붙잡지 않는지** — `OmdbClientResilienceTest`: 읽기 타임아웃은 재시도 없이 한 번만 호출하고 빈 목록으로 degrade하는지, 5xx는 최대 2회 호출하는지, 서킷이 열려 있으면 OMDb를 부르지 않는지, 다른 API의 재시도 설정은 그대로인지 검증합니다. `OmdbConfigTimeoutTest`는 실제 클라이언트를 응답하지 않는 로컬 소켓에 붙여 4초 안에(읽기 타임아웃 2s) 끊기는지 봅니다.
- **OMDb 서킷이 닫혀 있지 않을 때 스포트라이트** — `SpotlightServiceOmdbCircuitTest`: 홈 요청은 서킷이 `OPEN`·`FORCED_OPEN`·`HALF_OPEN`이면, 23:00 워밍은 `OPEN`·`FORCED_OPEN`이면 TMDB·OMDb를 부르지 않고 폴백하는지, 워밍은 `HALF_OPEN`에서 시험 호출 허용 수만큼만 OMDb를 불러 서킷이 닫히면 3편을 채우고 다시 열리거나 허가가 거절되면 멈추는지(`SpotlightSchedulerTest`는 스케줄러가 워밍 경로를 부르는지), 탐색 중 열리면 멈추는지, 그때의 덜 채워진 결과를 하루짜리 캐시에 넣지 않는지, 같은 날짜 이력을 동시에 저장하려 해도 한 번만 저장하는지 검증합니다.
- **스포트라이트 날짜** — `SpotlightHistoryRepositoryTest`: 그 날짜 이력만 찾고(23:00 워밍이 저장한 내일 이력 무시), 폴백은 그 날짜보다 앞선 가장 최근 이력에서 고르는지 검증합니다.
- **Resilience4j 애너테이션이 실제로 동작하는지** — `KobisClientResilienceTest`: 벤더 SDK를 목으로 대체해 재시도 횟수와 최종 fallback을 확인합니다. 프록시 설정이 빠지면 바로 실패합니다.
- **리프레시 토큰 one-time-use** — `TokenServiceConcurrencyTest`: 같은 토큰으로 스레드 2개를 `CountDownLatch`로 동시에 출발시켜 정확히 하나만 재발급에 성공하고 나머지는 재사용 탐지로 실패하는지, 그 결과 family 전체(승자가 받은 새 토큰 포함)가 폐기된 채로 남는지 검증합니다. 재발급 실패 경로(재사용, 비활성 사용자, 만료)의 폐기가 오류 응답 뒤에도 확정돼 있는지, 로그아웃·회원 탈퇴 폐기가 family·사용자 단위로 되는지(다른 사용자 id 로는 폐기되지 않음)는 `TokenServiceRevocationIntegrationTest`가 실제 트랜잭션으로 봅니다. `RefreshTokenFamilyRevokeIsolationTest`는 family 폐기(조건부 UPDATE)가 트랜잭션 시작 뒤 다른 트랜잭션이 커밋한 토큰까지 폐기하는지 봅니다. 테스트 DB(H2)는 READ COMMITTED 로 둡니다. H2 의 REPEATABLE READ 는 UPDATE 도 스냅샷으로 읽어 운영 MySQL(InnoDB, UPDATE 는 최신 커밋 기준)과 다르므로, REPEATABLE READ 에서의 동작은 `RefreshTokenMySqlRevokeTest`가 MySQL 에서 봅니다(스냅샷 뒤에 커밋된 같은 family 토큰을 일반 조회는 못 보고 조건부 UPDATE 는 폐기하는지, 동시 재발급 뒤 family 전체가 폐기되는지).
- **만료된 리프레시 토큰 정리** — `RefreshTokenCleanupIntegrationTest`(H2)와 `RefreshTokenCleanupMySqlTest`(MySQL, Testcontainers)가 같은 검사(`RefreshTokenCleanupTestBase`)를 돌립니다: 만료 뒤 보관 기간이 넘은 행만 지우고 경계 시각에 만료된 행·보관 중인 행·폐기됐지만 만료 전인 행·살아 있는 행은 남기는지, 묶음 크기보다 많으면 나눠 모두 지우는지, 정리 뒤에도 재발급으로 폐기된 토큰이 다시 오면 family 전체가 폐기되는지(재사용 탐지 회귀), 지워진 토큰은 모르는 토큰으로 거부되는지. 설정 기본값·검증은 `RefreshTokenCleanupPropertiesTest`, 스케줄 시간대(Asia/Seoul)와 실패 처리는 `RefreshTokenCleanupSchedulerTest`가 봅니다.
- **CSRF 쿠키 회귀** — `SecurityConfigCsrfCookieTest`: JWT 인증 요청이 기존 `XSRF-TOKEN` 쿠키를 삭제하지 않는지 검증합니다. 운영 설정(`app.cookie.secure=true`)은 `SecurityConfigHostCsrfCookieTest`가 봅니다: 쿠키 이름 `__Host-XSRF-TOKEN`(Secure, `Path=/`, Domain 없음, HttpOnly 아님), 예전 `XSRF-TOKEN` 쿠키 만료 헤더, 예전 값으로 보낸 상태 변경 요청 거절(403, API 는 `CSRF_INVALID`), 새 이름으로는 통과, JWT 인증 요청이 새 이름 쿠키를 건드리지 않음.
- **로그아웃 대체 경로** — `AuthApiIntegrationTest`, `AuthControllerTest`, `JwtProviderTest`: 리프레시 쿠키가 실리지 않는 `POST /auth/logout`이 액세스 토큰의 로그인 id(`sid`)로 그 로그인의 리프레시 토큰을 폐기해 이후 재발급이 401 인지, 만료된 지 리프레시 토큰 수명 이내인 액세스 토큰의 `sid`는 읽고 더 오래된 토큰·서명이 틀리거나 없는(`alg=none`) 토큰·클레임 타입이 다른 토큰은 버리는지, 다른 사용자의 family 는 폐기하지 않는지, 폐기가 실패해도 쿠키를 지우는지 확인합니다. 로그아웃과 토큰 재발급의 순서(진행 중인 재발급 뒤에 보냄, 락 대기 한도, 로그아웃 뒤에 끝난 재발급이면 다시 로그아웃)는 `frontend/src/api/http.test.ts`가 봅니다.
- **서명 쿠키 위변조** — `CookieOAuth2AuthorizationRequestRepositoryTest`: 서명이 변조되거나 다른 키로 서명된 OAuth2 인가 요청 쿠키를 무시하는지 검증합니다.
- **음수 D-Day 회귀** — `HomeControllerRenderTest`, `HomeControllerTest`, `UpcomingCardTest`: 재개봉작이 "재개봉" 뱃지와 한국 개봉일 기준 D-Day로 렌더되고 `D--` 문자열이 나오지 않는지(`HomeControllerRenderTest`), 요청 시각 기준으로 ddays가 계산되고 개봉일이 지난 항목이 제외되는지(`HomeControllerTest`, `UpcomingCardTest`) 검증합니다.
- **영화관 예매 링크** — `CinemaClientParsingTest`, `BookingLinkServiceTest`, `MovieDetailBookingRenderTest`: 롯데 응답이 charset 없는 `text/html`이어도 한글 제목이 깨지지 않는지, 응답 구조가 바뀌면 예외를 던지는지, 예매 가능 목록과 TMDB 현재 상영작 중 어디에도 없으면 버튼을 숨기는지, 영화 번호를 찾은 체인만 영화가 선택된 링크를 주는지, 두 체인을 병렬로 읽고 대기 시간을 넘긴 체인은 빈 목록으로 보는지, 링크 생성이 실패해도 상세 페이지가 버튼 없이 렌더되는지 검증합니다. 체인 API 장애 시 빈 목록 degrade는 `ExternalClientResilienceTest`, 4xx·구조 오류의 서킷 집계, 재시도 횟수, 반복 실패 시 서킷이 열려 호출이 멈추는지는 `CinemaClientResilienceTest`, `nowPlaying`이 빈 목록을 캐시하지 않는지는 `TmdbHomeServiceCacheTest`가 다룹니다.
- **API 계약** — `PersonApiContractTest`, `SearchApiContractTest`, `ContentApiContractTest`, `HomeApiContractTest`: `/api/**` JSON 응답(200, 400, 401, 404, 502, 503, 500)의 상태 코드, 헤더, 본문이 [`api/openapi.yaml`](../api/openapi.yaml)과 맞는지 `openapi-request-validator-mockmvc`로 검증하고, 오류 본문의 `code`와 `Retry-After`를 따로 확인합니다. 검색·상세는 핵심이라 TMDB 장애가 503 인지, 제목 검색·예매 링크는 부가라 어떤 실패도 200 빈 목록인지(예매 링크는 없는 영화·서킷 오픈 포함, 빈 목록과 영화관 목록 일부가 실패한 결과는 `Cache-Control: no-store`), 응답에 엔티티·표현용 필드(`cssClass`, `hint`)가 없는지도 봅니다. 홈 섹션 6개(`HomeApiContractTest`)는 섹션마다 의존 서비스(외부 API·Redis·DB)가 실패해도 200 빈 목록이고 한 섹션의 실패가 다른 섹션에 번지지 않는지, 날짜가 JVM 시간대가 아니라 `Clock`(Asia/Seoul) 기준인지(UTC 와 날짜가 다른 고정 시각), 최근 감상평이 서버 렌더링 홈이 보이던 필드만 주고 작성 시각에 `+09:00`을 붙이는지 봅니다. 홈 캐시(`dailyBoxOffice`·`todaySpotlight`)가 예전 범용 직렬화기로 저장된 값도 DTO 로 읽는지는 `HomeCacheSerializationTest`와 `HomeCacheRedisContainerTest`(실제 Redis)가, 서버 렌더링 홈 템플릿이 DTO 값으로도 같은 HTML 을 그리는지는 `HomeControllerRenderTest`가 봅니다. 영화 상세 캐시(성공만 캐시, 동시 미스 한 번 호출)는 `MovieDetailCacheTest`가, 실제 Redis 에서의 키·TTL·직렬화·깨진 값 덮어쓰기는 `MovieDetailRedisContainerTest`가 봅니다. 생성 인터페이스의 반환 타입 `@Valid`는 응답 본문을 검증하지 않고, 반환값 위반이 생기더라도 400 이 아니라 500 으로 나가는지는 `ApiResponseValidationTest`가 고정합니다. 컨트롤러는 스펙에서 생성한 인터페이스(`build/generated/openapi`, 커밋하지 않음)를 구현하므로 경로와 시그니처 불일치는 컴파일 단계에서 잡힙니다. 오류 본문 핸들러(`ApiExceptionHandler`)는 `@ApiController`가 붙은 컨트롤러에만 적용되는데, `ApiControllerConventionTest`가 생성 인터페이스 구현체에 이 애너테이션이 빠지면 실패하고, `ApiExceptionHandlerScopeTest`가 페이지와 기존 `/api/tmdb/*` 컨트롤러의 오류 처리가 그대로인지 확인합니다.
- **서버 렌더링 경로의 숫자 id 변환 실패** — `RecordControllerPathVariableTest`, `AdminControllerPathVariableTest`, `PersonDetailControllerTest`, `GlobalExceptionHandlerTest`: `/records/{id}`(상세·수정·저장·삭제), `/admin/members/{id}/*`, `/person/{id}`의 `{id}`가 숫자로 읽을 수 없는 값(문자·소수·`Long` 범위 초과)이면 500 이 아니라 404 화면이고 로그는 스택트레이스 없는 WARN 인지, 인증·관리자 권한·CSRF 검사가 그보다 먼저인지(비로그인은 로그인으로, 비관리자·CSRF 없는 요청은 403), 숫자형 요청 파라미터(`page`, `tmdbId`) 변환 실패는 400 인지 검증합니다. `@ApiController`는 같은 입력에 지금처럼 400 `INVALID_PARAMETER`다(`PersonApiContractTest`, `ApiExceptionHandlerScopeTest`). `/movie/{id}`·`/tv/{id}`는 TMDB id 범위까지 컨트롤러에서 검사합니다(`ContentDetailIdRangeTest`).
- **인증 API 계약** — `AuthApiContractTest`: `/api/auth/*`, `/api/me` 의 성공·실패 응답이 스펙과 맞는지 검증합니다. CSRF 는 SPA 와 같은 경로(`GET /api/auth/csrf` 쿠키 → `X-XSRF-TOKEN` 헤더)로 얻고, 리프레시 쿠키 `Path=/api/auth`, 로그아웃 때 새·이전 Path 쿠키 삭제, 미인증 401·CSRF 실패 403 의 `Problem` 본문을 확인합니다. spring-security-test 의 `csrf()` 후처리기는 공유 `CsrfFilter`의 저장소를 바꿔 두므로 이 클래스에서는 쓰지 않습니다.
- **인증 공존(서버 렌더링 + API)** — `AuthApiIntegrationTest`: 전체 컨텍스트에서 JSON 로그인이 상태 안내를 비밀번호가 맞을 때만 주는지, 로그인→현재 사용자→재발급→로그아웃이 실제 토큰으로 이어지는지, Thymeleaf 가 그린 `_csrf` 숨은 필드(로그인한 마이페이지의 로그아웃 폼)가 `csrf.spa()`에서도 통과하는지, CSRF 실패가 `/api/**`에서는 커스텀 핸들러의 403 `Problem`이고 화면 경로에서는 기존 처리인지, 화면 경로 미인증은 원래 경로를 `next`로 붙여 SPA 로그인 화면으로 리다이렉트하는지, Spring 이 `/auth/login`·`/auth/signup` 화면을 더 그리지 않는지(404) 검증합니다. 아이디·비밀번호 로그인의 계정 종류 × 비밀번호 일치 전 조합과 모든 실패가 비밀번호 비교를 한 번 거치는지는 `PasswordLoginFailureTest`가 봅니다. OAuth2 리다이렉트 대상(설정값)은 `OAuth2LoginHandlerRedirectTest`, `OAuth2RedirectPropertiesTest`가 기본값 회귀와 같은 오리진 경로 제한을 확인합니다.
- **CSRF 테스트 규칙** — spring-security-test 의 `csrf()` 후처리기는 공유 `CsrfFilter`의 저장소를 세션 기반 테스트 저장소로 바꿔 두고 되돌리지 않습니다. 같은 컨텍스트를 이어 받는 다른 테스트 클래스에서는 `XSRF-TOKEN` 쿠키가 더 이상 발급되지 않아, 쿠키에 관한 단언이 틀려도 통과할 수 있습니다. 그래서 (1) CSRF 쿠키(`XSRF-TOKEN`, 운영 이름 `__Host-XSRF-TOKEN`) 발급·유지를 단언하는 테스트 클래스(`SecurityConfigCsrfCookieTest`, `SecurityConfigHostCsrfCookieTest`, `AuthApiContractTest`, `AuthApiIntegrationTest`)는 `@DirtiesContext(classMode = BEFORE_CLASS)`로 새 컨텍스트에서 시작하고 `csrf()`를 쓰지 않으며, (2) 쿠키가 실제로 발급되는 대조군 단언을 함께 둡니다. CSRF 토큰은 실제 경로로 얻습니다: API 는 `GET /api/auth/csrf`가 준 쿠키 값을 `X-XSRF-TOKEN` 헤더로, 화면 폼은 Thymeleaf 가 그린 `_csrf` 숨은 필드 값을 파라미터로 보냅니다. 쿠키 자체를 다루지 않는 컨트롤러 테스트는 지금처럼 `csrf()`를 써도 됩니다.
- **로그인 후 돌아갈 경로** — `SameOriginPathsTest`, `LoginRedirectsTest`: 같은 오리진 경로 규칙(점 세그먼트·퍼센트 인코딩된 점·슬래시 거절 포함)과 `next`를 붙이는 조건(GET, 홈·로그인 화면 제외). SPA 쪽 같은 검사는 `frontend/src/lib/safeNextPath.test.ts`(정리한 결과 재검사).
- **회원가입** — `SignupFormBoundaryTest`: 아이디 3/20자, 비밀번호 8/72자·72바이트, `google_`/`naver_` 예약 접두사 경계값. 같은 표가 SPA 의 `frontend/src/pages/auth/signupRules.test.ts`에 있어 손으로 옮긴 클라이언트 규칙이 서버와 어긋나면 한쪽이 깨집니다. `UserServiceSignupNicknameRaceTest`는 닉네임 확인과 저장 사이에 다른 가입이 닉네임을 차지하면 접미사로 한 번만 다시 저장하는지 봅니다(테스트 트랜잭션 없이, 실제 스키마 제약으로).
- **정적 JS** — `backend/src/test/js/*.test.mjs`: 서버 렌더링 화면의 JS(`static/js`)를 Node 내장 테스트 러너로 검증합니다(외부 패키지 없음, CI `backend-js` 잡). 지금은 `logout.js`가 API 로그아웃이 2xx 가 아니거나 네트워크 오류일 때 원래 폼으로 넘어가는지 봅니다. 로컬에서는 `node --test backend/src/test/js/*.test.mjs`.
- **운영 데이터 시딩** — `ProdDataInitializerTest`: `DEMO_PASSWORD`가 있을 때만 `demo` 계정이 ACTIVE/ROLE_USER로 생성되고, 없으면 예외 없이 건너뛰며, 이미 있으면 중복 생성하지 않는지, 반대로 `ADMIN_PASSWORD`가 없으면 기동 자체를 실패시키는지 검증합니다.

## CI

master push, PR, 수동 실행 시 GitHub Actions([`.github/workflows/ci.yml`](../.github/workflows/ci.yml))가 다음을 실행합니다. Gradle 단계는 `backend/`에서 돌고, Docker 빌드는 `backend/`를 빌드 컨텍스트로 씁니다.

1. temurin 21 + Gradle 캐시 준비
2. `./gradlew test` — 실패해도 `backend/build/reports/tests`, `backend/build/test-results`를 아티팩트로 업로드
3. `./gradlew bootJar`
4. `backend/Dockerfile` 이미지 빌드(push 없음, `docker/build-push-action`, named context `api=api`) — 현재 소스와 OpenAPI 스펙으로 빌드되는지 확인. Dockerfile의 의존성 레이어는 GitHub Actions 캐시(`scope=ci-app`, master만 쓰기)에서 재사용합니다([deploy.md](deploy.md#ci와-docker-빌드의-역할-분담))
5. 앱 이미지 스모크 테스트([`scripts/ci/app-smoke.sh`](../scripts/ci/app-smoke.sh)) — 운영 `docker-compose.yml`의 app·mysql·redis 정의로 띄워 app healthcheck가 `healthy`가 되는지, 앱 프로세스(PID 1)가 UID/GID 10001로 도는지, `/tmp/gc.log`를 쓰는지 확인. 시크릿은 실행마다 만든 임의 값이고 운영 `.env`는 쓰지 않습니다

별도 `spec-lint` 잡은 고정 버전 Redocly CLI로 `api/openapi.yaml`을 린트합니다(설정은 루트 `redocly.yaml`, 텔레메트리 끔). `backend-js` 잡은 서버 렌더링 화면의 정적 JS 테스트(`node --test backend/src/test/js/*.test.mjs`)를 돌립니다.

시크릿은 필요 없습니다. master는 브랜치 보호 규칙으로 직접 push가 막혀 있고 `build` job 통과가 머지 조건입니다. CD가 배포용 이미지를 빌드할 때는 테스트가 CI에서 끝났다는 전제로 `-x test`를 씁니다([deploy.md](deploy.md#cd-자동-배포)).
