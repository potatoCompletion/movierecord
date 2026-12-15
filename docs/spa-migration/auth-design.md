# React SPA 전환에 따른 인증 설계안

- 대상: `movierecord` (Spring Boot 4.0.5 / Spring Security 7.0.4, `backend/build.gradle:3`, Boot BOM의 `spring-security.version=7.0.4`)
- 목표 구조: nginx가 TLS 종료 + React(Vite) 정적 파일 서빙, 같은 origin에서 `/api/**`·OAuth2 브라우저 리다이렉트 경로만 Spring으로 프록시
- 이 문서는 설계만 다룬다. 저장소 파일은 수정하지 않았다.
- 표기: 코드 위치는 줄 번호 대신 클래스·메서드·설정 키 이름으로 가리킨다(2026-12-15 master `51fc242`와 대조). 본문의 "현재"·"현"은 설계 당시(master `ea4a261`)를 뜻한다. 그 뒤 삭제되거나 옮겨진 코드는 "→ 현재 …"로 지금 대응하는 곳을 덧붙였다. 설계 이후 구현된 현재 동작은 [docs/auth.md](../auth.md)와 [결정 사항](README.md#결정-사항)에 있다. "확인 필요"는 직접 검증하지 못한 항목.

---

## 0. 현재 동작 요약 (근거)

| 영역 | 현재 동작 | 근거 |
|---|---|---|
| 필터 체인 | 단일 체인, STATELESS, 폼 로그인 + OAuth2 로그인 | `config/SecurityConfig#securityFilterChain` |
| 폼 로그인 | `loginProcessingUrl("/login")`, 성공/실패 핸들러가 302 리다이렉트 | `SecurityConfig#securityFilterChain`의 `formLogin(...)`, `LoginSuccessHandler`(→`/records`), `LoginFailureHandler`(→`/auth/login?withdrawn|disabled|error`). 셋 다 PR #29에서 삭제 → 현재 `auth/api/AuthApiController#login` |
| 계정 상태 | PENDING·WITHDRAWN·OAuth 전용 계정을 각각 다른 인증 예외로 구분 | `auth/service/UserService#loadUserByUsername` → 현재는 상태를 플래그로만 넘기고 `config/FormLoginAuthenticationConfig`가 판정 |
| OAuth2 상태 | `CustomOAuth2UserService`가 `account_pending`/`account_withdrawn` 에러코드로 예외 | `CustomOAuth2UserService#loadUser` |
| OAuth2 핸들러 | 성공→토큰 쿠키 + `/records`, 실패→에러코드 switch로 `/auth/login?…` | `OAuth2LoginSuccessHandler#onAuthenticationSuccess`, `OAuth2LoginFailureHandler#onAuthenticationFailure` → 현재 리다이렉트 대상은 설정 `app.auth.oauth2-redirect.*` |
| 토큰 쿠키 | `ACCESS_TOKEN`(Path=/), `REFRESH_TOKEN`(Path=**/auth**), 둘 다 HttpOnly·SameSite=Lax·prod Secure | `auth/security/CookieUtil`(쿠키 이름·Path 상수, `cookie()`) → 현재 리프레시 Path는 `REFRESH_PATH`(`/api/auth`), [docs/auth.md 2장](../auth.md#2-토큰-기반-stateless-인증--jwt-액세스-토큰--서버-보관-리프레시-토큰) |
| JWT 필터 | 매 요청 `ACCESS_TOKEN` 쿠키 파싱 → SecurityContext 구성. 실패는 조용히 무시 | `JwtAuthenticationFilter#doFilterInternal` |
| 리프레시 | `POST /auth/token/refresh` → 204 + 새 쿠키, 로그아웃 `POST /auth/logout` → `redirect:/` | `AuthController#refresh`(PR #26에서 삭제 → 현재 `AuthApiController#refreshTokens`), `AuthController#logout`, permitAll: `SecurityConfig#securityFilterChain` |
| 재발급/재사용 탐지 | 폐기된 토큰 재제출 또는 CAS 0행이면 **family 전체 폐기** | `TokenService#refresh`(재사용 탐지, 조건부 UPDATE CAS), [docs/auth.md 2장](../auth.md#2-토큰-기반-stateless-인증--jwt-액세스-토큰--서버-보관-리프레시-토큰), [docs/troubleshooting.md](../troubleshooting.md#리프레시-토큰-동시-재발급-레이스) |
| CSRF | `CookieCsrfTokenRepository.withHttpOnlyFalse()` + `NullAuthenticatedSessionStrategy`(XSRF 쿠키 삭제 회귀 방지) | `SecurityConfig#securityFilterChain`의 `csrf(...)`, [docs/troubleshooting.md](../troubleshooting.md#json-응답-뒤-폼-post가-403), [docs/auth.md 2장](../auth.md#2-토큰-기반-stateless-인증--jwt-액세스-토큰--서버-보관-리프레시-토큰) |
| 미인증 처리 | `/api/` 또는 JSON Accept면 401 JSON, 아니면 `/auth/login` 302 | `RestAuthenticationEntryPoint#commence` |
| 접근 거부 | 필터 단계: 별도 핸들러 없음(기본 403). MVC 단계: `GlobalExceptionHandler`가 뷰 또는 JSON | `SecurityConfig#securityFilterChain`의 `exceptionHandling(...)` → 현재 `ApiAccessDeniedHandler`도 등록, `GlobalExceptionHandler#handleForbidden`·`isRestRequest` |
| 에러 바디 | `ApiErrorResponse(status, error, message, path)` — 기계가 읽을 `code` 없음 | `common/exception/ApiErrorResponse` |
| 관리자 | `/admin/**` hasRole ADMIN, 강제 탈퇴 시 `revokeAllForUser` | `SecurityConfig#securityFilterChain`, `AdminController#withdrawUser` |
| OAuth2 인가요청 저장 | 서명 쿠키 `OAUTH2_AUTH_REQUEST`, SameSite=Lax, 10분 | `CookieOAuth2AuthorizationRequestRepository`(`COOKIE_NAME`, `SAME_SITE`, `MAX_AGE`) |
| 프록시 | prod `server.forward-headers-strategy=framework`, redirect-uri `{baseUrl}/login/oauth2/code/{registrationId}` | `application-prod.properties`의 `server.forward-headers-strategy`, `application.properties`의 `spring.security.oauth2.client.registration.naver.redirect-uri` |
| nginx 레이트리밋 | `auth` zone 5r/m, `location ~ ^/(login|auth/(login|signup))` | `nginx/default.conf`의 `auth` zone과 해당 `location` → 현재 `auth_post` zone과 `location ~ ^/api/auth/(login|signup)$` |

> 참고(현재 동작의 부수 효과): `nginx/default.conf`의 `location ~ ^/(login|auth/(login|signup))` 정규식은 끝 앵커가 없어 `/login/oauth2/code/*`(OAuth2 콜백)와 `GET /auth/login`(페이지 조회)까지 5r/m `auth` zone에 걸린다. 이번 전환에서 의도적으로 다시 정리한다(7장).

---

## 1. 토큰 전달 방식: 쿠키 유지 vs JS Bearer

### 결정: **HttpOnly 쿠키 기반 JWT를 유지한다.** (같은 origin이므로 CORS 없음)

| 기준 | HttpOnly 쿠키 (권장) | JS가 Bearer 헤더로 전송 |
|---|---|---|
| XSS 시 토큰 탈취 | 불가. XSS는 "사용자 브라우저 안에서 요청 대행"까지만 가능, 토큰을 외부로 가져가 장기 악용 불가 | 메모리 보관이라도 XSS 코드가 읽어 유출 가능. localStorage면 더 나쁨 |
| CSRF | 쿠키가 자동 전송되므로 CSRF 방어 필요 → 이미 구현되어 있음(2장) | 자동 전송이 없으니 CSRF 불필요 |
| 리프레시 토큰 | 기존 HttpOnly + 좁은 Path 쿠키 그대로 | 결국 리프레시는 HttpOnly 쿠키에 둬야 안전 → 하이브리드가 되어 복잡도만 증가 |
| 새로고침/멀티탭 | 쿠키 jar 공유로 자연스럽게 유지 | 메모리 토큰은 새로고침마다 refresh 필요, 탭 간 동기화 필요 |
| 서버 변경량 | 최소(`JwtAuthenticationFilter`, `TokenService`, `CookieUtil` 재사용) | 필터에 헤더 파싱 추가, 응답 바디로 토큰 전달, 프론트 저장 로직 |

근거 요약:
- 같은 origin(nginx가 SPA와 API를 같이 서빙)이라 쿠키의 단점(CORS·서드파티 쿠키)이 없다.
- 기존 설계([docs/auth.md 2장](../auth.md#2-토큰-기반-stateless-인증--jwt-액세스-토큰--서버-보관-리프레시-토큰))와 재발급/재사용 탐지 원장을 그대로 쓸 수 있다.
- CSRF는 이미 쿠키 저장소 기반으로 운영 중이며 Spring Security 7에 SPA 전용 설정이 있다(2장).
- `mu-ra-bel.com`과 `www.mu-ra-bel.com`은 **같은 site**이므로 SameSite=Lax만으로는 CSRF 방어가 완전하지 않다 → CSRF 토큰 유지가 필요하다.

유지/변경할 쿠키 속성:
- `ACCESS_TOKEN`: HttpOnly, Secure(prod), SameSite=Lax, Path=`/` 유지. (Path를 `/api`로 좁히는 것도 가능하지만 OAuth2 성공 직후 `/auth/callback` 정적 페이지는 쿠키가 필요 없으므로 `/api`로 좁혀도 무방. 선택 사항, 열린 질문 Q5)
- `REFRESH_TOKEN`: Path를 **`/auth` → `/api/auth`** 로 변경(`CookieUtil`의 리프레시 Path 상수, 현재 `REFRESH_PATH`). 이유는 4장·3장 참조. SameSite=Lax 유지(OAuth2 IdP 리다이렉트 직후 발급되므로 Strict는 이점이 작고 검증 비용이 큼, 확인 필요).
- `OAUTH2_AUTH_REQUEST`: 변경 없음. 콜백은 IdP→우리 도메인 최상위 GET이라 Lax 필수.

XSS 방어는 쿠키 방식에서도 여전히 중요하다(요청 대행은 가능하므로):
- React 기본 이스케이프에 의존, `dangerouslySetInnerHTML` 금지(불가피하면 검증된 sanitizer).
- `index.html`은 nginx가 서빙하므로 **CSP 헤더를 nginx에서** 설정(Spring의 `headers()`는 API 응답에만 적용됨). 예: `default-src 'self'; script-src 'self'; img-src 'self' https://image.tmdb.org data:; object-src 'none'; base-uri 'self'; frame-ancestors 'none'` — 실제 사용 origin(TMDB 이미지 CDN 등)은 확인 필요.

---

## 2. CSRF (Spring Security 7)

> 2026-12 PR #43 이후 운영 CSRF 쿠키 이름은 `__Host-XSRF-TOKEN`(로컬 HTTP 는 `XSRF-TOKEN`)이다. 아래는 설계 당시 기록이며, 현행 동작은 [docs/auth.md 3장](../auth.md#3-인증-api와-csrf) 참고.

### 공식 권장안 확인 결과
- Spring Security 7.0 레퍼런스 "Single-Page Applications" 절: `http.csrf((csrf) -> csrf.spa())` 사용을 권장 (Context7: docs.spring.io/spring-security/reference/7.0/servlet/exploits/csrf.html).
- `CsrfConfigurer.spa()`는 7.0부터 존재(`@since 7.0`). 프로젝트가 쓰는 7.0.4 jar에서 `spa()`와 `CsrfConfigurer$SpaCsrfTokenRequestHandler`가 있는 것을 `javap`로 확인했다.
- 구현 내용(7.1.0 소스 `CsrfConfigurer.java:234-238, 397-418` 기준, 7.0.4도 같은 클래스 구성):
  - 저장소 = `CookieCsrfTokenRepository.withHttpOnlyFalse()` (쿠키 `XSRF-TOKEN`, 헤더 `X-XSRF-TOKEN`; `CookieCsrfTokenRepository.java:45,49`)
  - 요청 핸들러 = `SpaCsrfTokenRequestHandler`
    - `handle()`: `XorCsrfTokenRequestAttributeHandler`에 `csrfRequestAttributeName=null` → **지연 로딩을 끄고 매 요청 토큰을 로드** → 쿠키가 없으면 응답에 새 `XSRF-TOKEN` Set-Cookie
    - `resolveCsrfTokenValue()`: 헤더가 있으면 **평문 비교**(JS가 쿠키 원문을 헤더에 넣는 경우), 없으면(폼 파라미터) XOR(BREACH 보호) 비교

### 설계
```java
.csrf(csrf -> csrf
        .spa()
        // 기존 회귀 방지 유지: JWT 필터가 매 요청 인증을 채우므로 기본 CsrfAuthenticationStrategy가
        // 매 요청 XSRF 쿠키를 삭제/재발급하게 된다. spa()는 eager 로딩이라 "삭제만 되고 재발급 안 됨" 문제는
        // 사라지지만, 대신 매 요청 토큰이 재발급되어 동시 요청 간 쿠키 churn이 생긴다. 세션이 없으므로 no-op 유지.
        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
```
- 현재 `SecurityConfig#securityFilterChain`의 `csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())`를 `spa()`로 교체. 현재는 기본 `XorCsrfTokenRequestAttributeHandler`라서 JS가 쿠키 원문을 헤더로 보내면 **XOR 디코딩 실패로 403**이 된다 — SPA 전환 시 반드시 바꿔야 하는 부분.
- `NullAuthenticatedSessionStrategy` 유지 이유: 위 주석 + [docs/troubleshooting.md](../troubleshooting.md#json-응답-뒤-폼-post가-403). `spa()` 이후에도 회귀 테스트(`SecurityConfigCsrfCookieTest`)는 "쿠키가 이미 있으면 Set-Cookie가 없어야 한다"로 유효하다.
- 로그아웃은 커스텀 엔드포인트라 `CsrfLogoutHandler`가 동작하지 않는다(`SecurityConfig#securityFilterChain`의 `logout(logout -> logout.disable())`) → 로그아웃 후에도 XSRF 쿠키 유지, SPA 재요청 시 문제없음.
- CSRF 적용 범위: `/api/**`의 모든 상태 변경 메서드(로그인·회원가입·리프레시·로그아웃 포함). **로그인 CSRF**(공격자 계정으로 로그인시키기) 방지를 위해 `/api/auth/login`도 예외로 두지 않는다. OAuth2 콜백은 GET + state 검증이라 CSRF 대상 아님.

### 프론트엔드 전송 방법 (외부 라이브러리 없이 `fetch` 래퍼)
```ts
// 설계 스케치. 구현은 frontend/src/api/http.ts
const XSRF_COOKIE = 'XSRF-TOKEN';
const XSRF_HEADER = 'X-XSRF-TOKEN';
const SAFE = new Set(['GET', 'HEAD', 'OPTIONS', 'TRACE']);

export function readXsrfToken(): string | null {
  const match = document.cookie.split('; ').find(c => c.startsWith(`${XSRF_COOKIE}=`));
  return match ? decodeURIComponent(match.slice(XSRF_COOKIE.length + 1)) : null;
}

export function withCsrf(init: RequestInit = {}): RequestInit {
  const method = (init.method ?? 'GET').toUpperCase();
  if (SAFE.has(method)) return init;
  const token = readXsrfToken();
  const headers = new Headers(init.headers);
  if (token) headers.set(XSRF_HEADER, token);
  return { ...init, headers };
}
```
- 쿠키 부트스트랩: `spa()`는 eager 로딩이므로 **앱 시작 시 `GET /api/me` 한 번**이면(401이어도) `XSRF-TOKEN` 쿠키가 내려온다. 쿠키가 없는 상태에서 상태 변경 요청을 보내려 하면 래퍼가 먼저 `GET /api/me`를 호출해 확보(또는 전용 `GET /api/auth/csrf` 204 엔드포인트를 두는 선택지 — Q6).
- `credentials`: 같은 origin `fetch`의 기본값 `same-origin`으로 쿠키가 전송되므로 별도 설정 불필요.
- axios 등 HTTP 라이브러리를 도입한다면 XSRF 자동 헤더 동작이 버전별로 다르므로 공식 문서 확인 필요, 패키지 실존·라이선스 확인 필요.
- CSRF 실패는 403 JSON `code=csrf_invalid`(5장)로 내려 SPA가 "쿠키 재확보 후 1회 재시도"할 수 있게 한다.

---

## 3. 로그인 / 회원가입 / 로그아웃 / 리프레시 / 현재 사용자

### 3.1 JSON 로그인: **컨트롤러 + `AuthenticationManager`** 방식 채택

| 대안 | 장점 | 단점 |
|---|---|---|
| A. `formLogin` 유지(`/login` form-urlencoded) + 핸들러를 JSON으로 | 변경 최소 | SPA가 form 인코딩으로 보내야 함, 경로가 `/api` 밖이라 nginx·엔트리포인트 규칙 예외, `@Valid` 검증 불가 |
| B. 커스텀 JSON `AbstractAuthenticationProcessingFilter` | 기존 핸들러 구조 재사용 | 필터 코드·테스트 부담, 7.x API 변화 추적 필요 |
| **C. `POST /api/auth/login` 컨트롤러가 `AuthenticationManager.authenticate()` 호출 (권장)** | 일반 MVC라 `@Valid`·MockMvc 테스트 쉬움, 예외→JSON 매핑을 한 곳에서 | `formLogin`이 만들던 `AuthenticationManager`를 직접 빈으로 등록해야 함 |

구성:
- `formLogin` 제거(`SecurityConfig#securityFilterChain`). `AuthenticationManager` 빈 등록(→ 현재 `config/FormLoginAuthenticationConfig#apiAuthenticationManager`):
  ```java
  @Bean
  AuthenticationManager authenticationManager(UserService userService, PasswordEncoder encoder) {
      DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userService); // 7.0.4: 생성자 인자로 UDS 받음(javap 확인)
      provider.setPasswordEncoder(encoder);
      return new ProviderManager(provider);
  }
  ```
- `LoginSuccessHandler`/`OAuth2LoginSuccessHandler`의 공통 로직(`recordLogin` → `findByUsername` → `issueTokenPair` → `writeTokens`, 두 핸들러의 `onAuthenticationSuccess` 중복)을 `AuthSessionService.establish(String username, HttpServletResponse)`로 추출해 로그인 컨트롤러와 OAuth2 성공 핸들러가 공유.
- `LoginSuccessHandler`, `LoginFailureHandler` 삭제(테스트 지원 `SecurityTestConfig`의 두 핸들러 목 빈도 정리).

요청/응답 계약:
```
POST /api/auth/login        (CSRF 헤더 필요)
Content-Type: application/json
{ "username": "...", "password": "..." }

200 { "user": { "id", "username", "nickname", "role" } }   + Set-Cookie ACCESS_TOKEN, REFRESH_TOKEN(Path=/api/auth)
400 { "code": "validation_failed", "fieldErrors": [...] }
401 { "code": "invalid_credentials" }      // BadCredentials, UsernameNotFound, OAuth 전용 계정
403 { "code": "account_pending" }          // DisabledException  (현 ?disabled)
403 { "code": "account_withdrawn" }        // LockedException    (현 ?withdrawn)
```
- 예외 매핑 기준은 현재 `LoginFailureHandler#onAuthenticationFailure`(PR #29에서 삭제 → 현재 `common/api/ApiExceptionHandler#handleAuthentication`)와 동일하게 Locked → withdrawn, Disabled → pending 순서를 유지.
- OAuth 전용 계정은 `UsernameNotFoundException`(`UserService#loadUserByUsername`) → `DaoAuthenticationProvider`가 BadCredentials로 숨김 → `invalid_credentials`. "소셜 로그인 계정입니다" 안내를 원하면 별도 코드가 필요하지만 계정 존재 여부 노출이므로 비권장.
- 로그인 요청에 기존 `REFRESH_TOKEN` 쿠키가 실려 오면(같은 Path) 새 쌍 발급 전 기존 토큰을 `revoke`해 고아 family를 줄인다(선택).
- 로그인 실패 응답 정책은 별도 수정 예정.

### 3.2 회원가입
```
POST /api/auth/signup   { name, username, password, passwordConfirm }
201 { "status": "PENDING" }          // 관리자 승인 대기
400 validation_failed (+ fieldErrors; passwordConfirm 불일치 포함, 현 AuthController#signup 로직 이전 → 현재 AuthApiController#signup)
409 { "code": "username_taken" }     // UserAlreadyExistsException (현 AuthController#signup)
```
- 자동 로그인 없음(PENDING이므로). SPA가 `/auth/login?signup=success` 화면으로 이동.

### 3.3 로그아웃
```
POST /api/auth/logout   (permitAll, CSRF 필요)
204 + ACCESS_TOKEN/REFRESH_TOKEN Max-Age=0
```
- 현재 로직(`AuthController#logout`) 그대로, 반환만 `redirect:/` → 204.
- 액세스 토큰이 만료돼 있어도 동작해야 하므로 permitAll 유지(현 `SecurityConfig#securityFilterChain`).
- 리프레시 쿠키 Path 변경에 따른 **구 쿠키 정리**: 전환 후 일정 기간 `clearTokens`가 `Path=/auth`의 구 `REFRESH_TOKEN`도 Max-Age=0으로 내려 고아 쿠키를 제거(구 쿠키는 `/api/auth/*`로 전송되지 않으므로 서버 측 revoke는 불가 → 14일 TTL로 자연 만료).

### 3.4 리프레시
```
POST /api/auth/refresh  (permitAll, CSRF 필요)
204 + 새 쿠키
401 { "code": "refresh_invalid" }   // 없음/폐기/재사용/사용자 비활성 (InvalidRefreshTokenException)
401 { "code": "refresh_expired" }   // ExpiredRefreshTokenException
```
- 서비스 로직(`TokenService.refresh`) 변경 없음. 컨트롤러는 경로만 이동(`AuthController#refresh` → 현재 `AuthApiController#refreshTokens`).
- 왜 경로/쿠키 Path를 `/api/auth`로 옮기나: SPA 전환 후 `/auth/*`는 **SPA 라우트**(`/auth/login`, `/auth/callback`)가 되어 nginx가 정적 파일로 처리한다. `/auth/token/refresh`만 Spring으로 보내는 예외 규칙은 혼란스럽고, 리프레시 쿠키가 SPA 페이지 요청(`GET /auth/login`)에도 실리게 된다.
- 마이그레이션 영향: 배포 시점에 로그인해 있던 사용자는 구 Path 쿠키가 새 엔드포인트로 안 가므로, 액세스 토큰 만료(최대 15분) 후 **1회 재로그인**이 필요하다. 이를 피하려면 전환 기간에 구 경로 `POST /auth/token/refresh`를 nginx에서 Spring으로 남겨 새 Path 쿠키를 발급하는 브리지를 둘 수 있다 → Q2

### 3.5 현재 사용자: `GET /api/me`
```
GET /api/me  (authenticated)
200 { "id", "username", "nickname", "role", "provider" }
401 { "code": "unauthenticated" }
```
- **DB에서 조회**해 반환 권장. JWT의 닉네임 클레임은 닉네임 변경 시 재발급되지 않아(`MyPageController#updateProfile`에 토큰 재발급 없음) 최대 15분 stale. `/api/me`가 DB 값을 주면 SPA 헤더 표시가 즉시 맞는다. 비용은 사용자당 앱 부팅/포커스 시 1쿼리 수준.
- 대안: 닉네임 변경 API가 성공 시 새 액세스 토큰을 재발급(`issueTokenPair`가 아닌 액세스만 재발급하는 메서드 필요). → Q4
- SPA는 부팅 시 `/api/me` → 401이면 1회 silent refresh(6장) → 다시 401이면 비로그인 상태로 확정.

---

## 4. OAuth2

### 유지
- 시작: `GET /oauth2/authorization/{google|naver}` — SPA는 `<a href>`로 **최상위 내비게이션**(fetch 금지).
- 콜백: `GET /login/oauth2/code/{registrationId}` (`application.properties`의 `spring.security.oauth2.client.registration.naver.redirect-uri`), 인가요청 서명 쿠키 저장소 유지.
- `oauth2Login().loginPage("/auth/login")` 는 유지: 미설정 시 Spring이 기본 로그인 페이지 생성 필터를 등록한다. 값은 SPA 라우트 경로로 남겨두되 Spring이 그 경로를 서빙하지는 않는다(nginx가 SPA로 처리).

### 변경: 성공/실패 리다이렉트 대상을 **고정된 SPA 라우트**로
```
성공: 302 /auth/callback                     (+ 토큰 쿠키)
실패: 302 /auth/callback?error=<code>
  code ∈ { account_pending, account_withdrawn, oauth_cancelled, oauth_failed }
```
- `OAuth2LoginFailureHandler#onAuthenticationFailure`의 switch를 위 화이트리스트로 교체. `access_denied`(사용자가 IdP에서 취소) → `oauth_cancelled`, 나머지 전부 `oauth_failed`. **예외 메시지·description은 절대 URL에 반영하지 않는다**(반사형 XSS/피싱 문구 주입 방지).
- 성공 핸들러는 `AuthSessionService.establish` 후 `/auth/callback`으로 고정 리다이렉트. SPA의 `/auth/callback` 화면은 `error`가 있으면 해당 안내, 없으면 `GET /api/me`로 사용자 확정 후 이동.

### Open redirect 안전성
- 서버는 **요청에서 리다이렉트 대상을 받지 않는다**(쿼리·헤더·Referer 모두 무시) → open redirect 표면 0.
- "로그인 후 원래 페이지로" 요구는 SPA가 처리: OAuth2 시작 전에 `sessionStorage.setItem('postLoginPath', location.pathname + location.search)`, 콜백에서 꺼내 검증 후 `navigate`.
  ```ts
  function safeInternalPath(p: string | null): string {
    if (!p || !p.startsWith('/') || p.startsWith('//') || p.startsWith('/\\')) return '/';
    return p;
  }
  ```
- 리다이렉트는 상대 경로(`/auth/callback`)로 내려 Host 기준으로 해석되므로 prod(`forward-headers-strategy=framework`)·로컬 Vite 프록시 모두에서 동작.
- 서버가 리다이렉트 대상을 받아야 하는 요구가 생기면: 시작 시점에 서명 쿠키(기존 `CookieOAuth2AuthorizationRequestRepository`와 같은 HMAC 방식)에 저장 + 상대경로 화이트리스트 검증. 현재 범위에서는 불필요.

### 로컬 개발(Vite) 메모
- Vite dev server(예: 5173)에서 `/api`, `/oauth2`, `/login/oauth2`를 8080으로 프록시해 같은 origin 유지. 이때 `{baseUrl}`이 프록시 Host 기준이 되도록 Host 헤더를 보존하거나 local 프로필에도 forward-headers 처리가 필요하고, IdP 콘솔에 `http://localhost:5173/login/oauth2/code/*`를 등록해야 한다(확인 필요, Q7).

---

## 5. 엔트리 포인트 / 접근 거부 / 관리자

### 공통 에러 바디
`ApiErrorResponse`에 기계 판독용 `code` 추가(`common/exception/ApiErrorResponse`):
```java
public record ApiErrorResponse(int status, String error, String code, String message, String path) { ... }
```
SPA는 `code`로만 분기하고 `message`는 표시용.

### 미인증 → 항상 401 JSON
- `RestAuthenticationEntryPoint#commence`의 리다이렉트 분기와 `isRestRequest` 제거 → 항상 401 JSON `code=unauthenticated`. Spring은 이제 `/api/**`·OAuth2 경로만 받으므로 HTML 분기 불필요.
- `WWW-Authenticate` 헤더는 넣지 않는다(브라우저 기본 인증창 방지 목적이면 Basic만 피하면 됨; 넣는다면 `Bearer`가 아닌 커스텀 스킴은 비표준이므로 생략).
- 참고: 액세스 쿠키 Max-Age가 TTL과 같아서(`CookieUtil` 생성자의 `app.jwt.access-token-ttl-seconds`) 만료 시 브라우저가 쿠키를 지워 버린다 → 서버는 "만료"와 "비로그인"을 구분할 수 없다. 따라서 SPA는 401이면 무조건 1회 refresh를 시도하는 설계로 간다(6장). 비로그인 사용자의 불필요한 refresh 호출을 줄이고 싶으면 비-HttpOnly 힌트 쿠키(`AUTH_HINT=1`, refresh TTL, 값에 비밀 없음)를 둘 수 있다(선택, Q8).

### 접근 거부 → 403 JSON
- `exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint).accessDeniedHandler(jsonAccessDeniedHandler))` 추가.
  - `CsrfException` 계열 → `code=csrf_invalid`
  - 그 외 → `code=forbidden`
- `CsrfConfigurer`는 `exceptionHandling`에 설정된 `AccessDeniedHandler`를 CSRF 실패에도 쓰도록 구성된다(`CsrfConfigurer.java:333-344`의 `getDefaultAccessDeniedHandler`, 확인 필요: 7.0.4 동작을 통합 테스트로 고정 → 현재 `AuthApiIntegrationTest#API_CSRF_실패는_커스텀_핸들러의_403_Problem이다`).
- `GlobalExceptionHandler`는 JSON 전용으로 단순화: `render()`/`isRestRequest()`/뷰 분기 제거, 401(`handleUnauthorized`)은 `refresh_invalid`/`refresh_expired`, 403(`handleForbidden`)은 `forbidden`, 400은 `validation_failed` + 필드 에러.

### 인가 규칙(초안)
```java
.authorizeHttpRequests(auth -> auth
    .requestMatchers(HttpMethod.POST,
        "/api/auth/login", "/api/auth/signup", "/api/auth/refresh", "/api/auth/logout").permitAll()
    .requestMatchers(HttpMethod.GET,
        "/api/home/**", "/api/search/**", "/api/movies/**", "/api/tv/**", "/api/people/**",
        "/api/tmdb/search/unified", "/api/records", "/api/records/*").permitAll()   // 현 SecurityConfig#securityFilterChain의 공개 범위를 API로 대응
    .requestMatchers("/api/admin/**").hasRole("ADMIN")
    .requestMatchers("/actuator/**").permitAll()   // 관리 포트 전용(현 actuator 규칙의 주석 유지)
    .requestMatchers("/error").permitAll()
    .anyRequest().authenticated())
```
- 공개 GET 목록은 API 설계가 확정되면 맞춰야 한다(현재 Thymeleaf 경로 `/`, `/search`, `/movie/**`, `/tv/**`, `/person/**`, `GET /records`, `/records/*`가 공개). `GET /records/new`(현 `authenticated()` 규칙)는 SPA 라우트로 이동하므로 서버 규칙에서 빠진다.
- `/oauth2/**`, `/login/oauth2/**`는 OAuth2 필터가 처리하므로 별도 규칙 불필요.

### 관리자
- `/admin/**` → `/api/admin/**` (`hasRole("ADMIN")`), 엔드포인트:
  - `GET /api/admin/members` → 회원/탈퇴 회원 목록
  - `POST /api/admin/members/{id}/withdraw|approve|restore` → 204
  - 본인 탈퇴 시도(`AdminController#withdrawUser`의 본인 확인) → 409 `code=cannot_withdraw_self`
  - 강제 탈퇴 후 `revokeAllForUser`(`AdminController#withdrawUser`) 유지. 액세스 토큰 최대 15분 잔존 트레이드오프도 그대로([docs/auth.md 2장](../auth.md#2-토큰-기반-stateless-인증--jwt-액세스-토큰--서버-보관-리프레시-토큰)의 "강제 로그아웃의 트레이드오프").
- SPA의 `/admin` 라우트 가드는 UX일 뿐, 권한 판단은 서버(`/api/me`의 `role`로 메뉴만 숨김).
- 역할 변경도 JWT 클레임 기반이라 다음 refresh(≤15분)까지 반영 지연 — 현재와 동일.

---

## 6. SPA silent refresh (single-flight)

### 왜 반드시 single-flight여야 하나
- 같은 리프레시 토큰으로 두 요청이 동시에 오면 CAS(`TokenService#refresh`의 `RefreshTokenRepository#revokeIfActive`)로 정확히 하나만 이기고, **진 쪽은 재사용으로 판정되어 family 전체를 폐기**한다. 이긴 쪽이 방금 발급받은 새 리프레시 토큰도 같은 family라(`TokenService#refresh`가 같은 family id로 새 쌍 발급) 함께 폐기될 수 있다 → 15분 후 사용자가 강제 로그아웃된다.
- 즉 [docs/troubleshooting.md](../troubleshooting.md#리프레시-토큰-동시-재발급-레이스)의 레이스 수정은 "탈취 탐지 정확성"을 지킨 것이고, 정상 클라이언트의 동시 refresh는 **클라이언트가 막아야** 한다.
- SPA에서는 동시 401이 흔하다(대시보드가 API 여러 개를 병렬 호출 → 모두 401). 멀티탭도 쿠키 jar를 공유하므로 탭 간에도 같은 문제가 있다.

### 설계
1. **탭 내부 single-flight**: 진행 중인 refresh `Promise`를 모듈 변수에 보관, 동시 401은 같은 Promise를 await.
2. **탭 간 직렬화**: Web Locks API `navigator.locks.request('movierecord-auth-refresh', …)`. 락 안에서 "내가 401을 받은 이후 다른 탭이 이미 refresh했는지"를 확인하고, 했다면 refresh 없이 원 요청만 재시도(새 쿠키는 jar에 이미 반영됨). 타임스탬프는 `localStorage['auth:lastRefreshAt']`에 기록.
3. **재시도 1회 제한**: 원 요청은 최대 1회 재시도. `/api/auth/(login|signup|refresh|logout)` 응답에는 인터셉터를 적용하지 않음(무한 루프 방지).
4. refresh 실패(401) → 사용자 상태 비움, `BroadcastChannel('auth')`로 다른 탭에 로그아웃 통지, `/auth/login?expired`로 이동.
5. 401 응답은 필터 단계에서 거절된 것이라 컨트롤러가 실행되지 않았다 → POST도 안전하게 재시도 가능.

```ts
// 설계 스케치(요지). 구현은 frontend/src/api/http.ts
let inflight: Promise<boolean> | null = null;
const AUTH_PATHS = /^\/api\/auth\/(login|signup|refresh|logout)$/;

async function refreshOnce(failedAt: number): Promise<boolean> {
  if (!inflight) {
    inflight = navigator.locks.request('movierecord-auth-refresh', async () => {
      const last = Number(localStorage.getItem('auth:lastRefreshAt') ?? 0);
      if (last > failedAt) return true;                 // 다른 탭이 이미 재발급함 → 재시도만
      const res = await fetch('/api/auth/refresh', withCsrf({ method: 'POST' }));
      if (res.ok) localStorage.setItem('auth:lastRefreshAt', String(Date.now()));
      return res.ok;
    }).finally(() => { inflight = null; });
  }
  return inflight;
}

export async function api(path: string, init?: RequestInit): Promise<Response> {
  const res = await fetch(path, withCsrf(init));
  if (res.status !== 401 || AUTH_PATHS.test(path)) return res;
  const ok = await refreshOnce(Date.now());
  if (!ok) { onSessionExpired(); return res; }
  return fetch(path, withCsrf(init));                  // 1회만 재시도
}
```
- `navigator.locks`는 최신 주요 브라우저에서 지원되지만 지원 범위는 확인 필요. 미지원 시 탭 내부 single-flight만 동작하도록 폴백(탭 간 충돌 확률은 낮지만 0은 아님).
- 선제 갱신(만료 1분 전 타이머)은 선택. 백그라운드 탭 타이머 지연 때문에 401 기반 반응형이 기본이어야 한다.

### 서버 측 보완(선택, Q1)
- 정상 클라이언트의 경합을 서버에서도 흡수하려면 "재발급으로 폐기된 직후 N초 이내 재제출은 family 폐기 대신 409 `refresh_already_rotated`" 같은 grace window가 필요하다. 그러나 현재 `RefreshToken`은 폐기 사유(재발급 vs 로그아웃 vs 재사용)를 구분하지 않으므로 스키마 변경(`rotated_at`/`replaced_by`)이 필요하고, 탈취 탐지가 N초만큼 약해진다. 1차 전환에서는 **클라이언트 single-flight만으로 충분**하다고 판단.

---

## 7. nginx 변경

현재 `nginx/default.conf`의 `location ~ ^/(login|auth/(login|signup))`는 SPA 전환 후 의미가 바뀐다(`/auth/login`은 정적 SPA 라우트, `/login` 폼 처리 경로는 사라짐).

```nginx
limit_req_zone $binary_remote_addr zone=general:10m rate=10r/s;
limit_req_zone $binary_remote_addr zone=auth:10m    rate=5r/m;   # 로그인·회원가입
limit_req_zone $binary_remote_addr zone=refresh:10m rate=30r/m;  # 토큰 재발급 (값은 운영 지표로 조정, 확인 필요)
limit_req_zone $binary_remote_addr zone=oauth:10m   rate=20r/m;  # OAuth2 시작/콜백 (확인 필요)

server {
    listen 443 ssl;
    # ... (기존 ssl_*, limit_conn 유지)
    root /usr/share/nginx/html;          # Vite build 산출물 (경로는 Docker 구성에 맞춰 확인 필요)

    # 1) 로그인·회원가입 무차별 대입 차단 (POST만 오는 API)
    location ~ ^/api/auth/(login|signup)$ {
        limit_req zone=auth burst=5 nodelay;
        include /etc/nginx/snippets/proxy-to-app.conf;
    }

    # 2) 리프레시 — 정상 사용자도 15분마다 호출, 멀티탭·NAT 고려해 별도 zone
    location = /api/auth/refresh {
        limit_req zone=refresh burst=10 nodelay;
        include /etc/nginx/snippets/proxy-to-app.conf;
    }

    # 3) OAuth2 시작/콜백 — Spring으로 프록시 (SPA fallback에 먹히면 안 됨)
    location ~ ^/(oauth2/authorization|login/oauth2/code)/ {
        limit_req zone=oauth burst=10 nodelay;
        include /etc/nginx/snippets/proxy-to-app.conf;
    }

    # 4) 나머지 API
    location /api/ {
        limit_req zone=general burst=20 nodelay;
        include /etc/nginx/snippets/proxy-to-app.conf;
    }

    # 5) 해시된 정적 자산: 장기 캐시
    location /assets/ {
        expires 1y;
        add_header Cache-Control "public, immutable";
        try_files $uri =404;
    }

    # 6) SPA fallback: index.html은 캐시 금지 + CSP 등 보안 헤더
    location / {
        limit_req zone=general burst=20 nodelay;
        add_header Cache-Control "no-cache";
        add_header Content-Security-Policy "<1장 예시를 실제 origin에 맞춰 확정>" always;
        add_header X-Content-Type-Options nosniff always;
        add_header Referrer-Policy strict-origin-when-cross-origin always;
        try_files $uri /index.html;
    }
}
# proxy-to-app.conf: proxy_pass http://app:8080; proxy_http_version 1.1;
#                    proxy_set_header Host/X-Real-IP/X-Forwarded-For/X-Forwarded-Proto (현 default.conf의 location 안 설정과 동일)
```
- 정규식에 `$` 끝 앵커를 둬서 현재처럼 의도치 않은 경로(`/login/oauth2/code/*`, `GET /auth/login` 페이지)가 `auth` zone에 걸리는 부수효과를 없앤다.
- OAuth2 콜백을 이전처럼 강하게(5r/m) 묶을지, 별도 `oauth` zone으로 완화할지는 Q9.
- `/error`, `/actuator`는 외부에 노출하지 않는다(현재도 actuator는 관리 포트 전용).
- 전환 기간 브리지를 둔다면(Q2) `location = /auth/token/refresh { … proxy … }`를 한시적으로 추가.

---

## 8. 테스트

### 8.1 변경이 필요한 기존 테스트

| 테스트 | 위치 | 변경 내용 |
|---|---|---|
| `AuthControllerTest` GET 로그인/회원가입 뷰 | `GET_auth_login_폼_렌더링`, `GET_auth_signup_폼_초기화` → 현재 삭제, `GET_auth_login_signup_은_더이상_Spring_화면이_아니다`가 대신함 | 삭제(SPA 라우트) |
| `AuthControllerTest` 회원가입 4종 + 성공 리다이렉트 | `POST_auth_signup_*` 5개 → 현재 `AuthApiContractTest`의 `signup_*` | `POST /api/auth/signup` JSON으로 변환: 201 / 400 `validation_failed`(fieldErrors) / 409 `username_taken` |
| `AuthControllerTest` refresh 성공 | `POST_token_refresh_성공시_새_쿠키_발급` → 현재 `AuthApiContractTest#refresh_성공_204_새_쿠키` | 경로 `/api/auth/refresh`, Path 단언 `Path=/auth` → `Path=/api/auth` |
| `AuthControllerTest` refresh 401/CSRF 403 | `POST_token_refresh_쿠키없으면_401`, `POST_token_refresh_재사용탐지시_401`, `POST_token_refresh_csrf없으면_403` → 현재 `AuthApiContractTest`의 `refresh_*` | 경로 변경, 401 바디 `code` 단언 추가, 403 바디 `csrf_invalid` |
| `AuthControllerTest` logout | `POST_logout_토큰폐기_및_쿠키만료`, `POST_logout_csrf없으면_403` → 현재 API 쪽은 `AuthApiContractTest`의 `logout_*`, 서버 렌더링 대체 경로 쪽은 `AuthControllerTest`의 `POST_logout_*` | `redirectedUrl("/")` → `status().isNoContent()`, 경로 `/api/auth/logout` |
| `SecurityConfigCsrfCookieTest` | `JWT_인증_요청은_기존_XSRF_TOKEN_쿠키를_삭제하지_않는다` | 유지(회귀 방지 핵심). `spa()` 이후에도 "기존 쿠키가 있으면 Set-Cookie 없음"이 성립하는지 확인. `@WebMvcTest(AuthController.class)` 대상 컨트롤러명 변경 반영 |
| `SecurityTestConfig` | `support/SecurityTestConfig`의 `LoginSuccessHandler`·`LoginFailureHandler` 목 빈(현재 제거됨) | `LoginSuccessHandler`/`LoginFailureHandler` 목 제거, `AuthenticationManager`·`AuthSessionService`·OAuth2 핸들러 목 등 새 의존성 제공 |
| `RecordControllerTest` 미인증 리다이렉트 | `GET_contents_미인증_로그인_리다이렉트` | 302 `/auth/login` → 401 JSON(`code=unauthenticated`), Location 헤더 없음 |
| `RecordControllerTest` CSRF 403 | `POST_contents_csrf_없으면_403` 등 폼 기반 POST 전부 | JSON API로 바뀌면 `contentType(APPLICATION_JSON)` + 응답 JSON 단언으로 재작성 |
| `MyPageControllerTest` 미인증 리다이렉트 | `GET_my_page_미인증_로그인_리다이렉트` | 401 JSON |
| `AdminControllerAccessTest` | `ROLE_USER인_demo는_관리자_회원_목록에_403`, `ROLE_ADMIN은_관리자_회원_목록에_200` | 경로 `/api/admin/members`, 403 바디 `code=forbidden`, 200은 JSON 목록 |
| `GlobalExceptionHandlerTest` | 뷰 이름을 단언하는 테스트(`엔티티_미조회는_404_뷰` 등) | 뷰 이름 단언(`error/404` 등) → JSON `status`/`code` 단언. HTML/JSON 분기 테스트(`REST_요청은_JSON_에러_바디로_응답`) 삭제 |
| `HomeControllerRenderTest` 등 Thymeleaf 렌더 테스트 | 테스트 `home/controller/` | 컨트롤러가 API로 바뀌는 시점에 함께 교체(인증 범위 밖) |

변경 불필요(그대로 유효): `TokenServiceTest`, `TokenServiceConcurrencyTest`, `CookieOAuth2AuthorizationRequestRepositoryTest`, `CustomOAuth2UserServiceTest`, `JwtProviderTest`, `UserServiceTest`. (설계 당시 이 목록에 있던 `RefreshTokenCacheServiceTest`는 PR #35에서 리프레시 토큰 Redis 캐시와 함께 삭제됐다.)

### 8.2 추가할 테스트

서버(MockMvc 슬라이스 + 일부 통합):
1. **로그인 API**: 200 + 두 쿠키(HttpOnly, `REFRESH_TOKEN` Path=/api/auth), 잘못된 비밀번호 401 `invalid_credentials`, PENDING 403 `account_pending`, WITHDRAWN 403 `account_withdrawn`, OAuth 전용 계정 401 `invalid_credentials`(구분 불가 확인), 빈 필드 400.
2. **CSRF 실제 경로(SPA 방식)**: `.with(csrf())` 포스트프로세서를 쓰지 말고, `GET /api/me`로 받은 `XSRF-TOKEN` 쿠키 원문을 `X-XSRF-TOKEN` 헤더에 넣은 POST가 통과하는지(평문 비교 경로 검증). 헤더 없음 → 403 `csrf_invalid`. 쿠키 없을 때 `GET`이 `XSRF-TOKEN`(HttpOnly 아님) Set-Cookie를 내리는지.
3. **CSRF 회귀(확장)**: JWT 인증 상태에서 `GET /api/**` 연속 호출 시 XSRF 쿠키가 재발급/삭제되지 않음(`NullAuthenticatedSessionStrategy` 유지 검증).
4. **엔트리포인트**: 미인증 `GET /api/me`, `POST /api/records` → 401 JSON, `Location` 없음, `Accept: text/html`이어도 JSON.
5. **AccessDeniedHandler**: ROLE_USER → `/api/admin/**` 403 `forbidden`; CSRF 실패와 코드가 구분되는지.
6. **`/api/me`**: DB 닉네임 반환(JWT 클레임과 다른 경우 DB 값 우선).
7. **OAuth2 핸들러 단위 테스트**: 성공 → `Location: /auth/callback` 고정 + 쿠키; 실패 코드 매핑(`account_pending`, `account_withdrawn`, `access_denied`→`oauth_cancelled`, 기타→`oauth_failed`); **에러 description/메시지가 Location에 포함되지 않음**; 요청에 `redirect`/`continue` 파라미터를 넣어도 무시됨(open redirect 회귀).
8. **로그아웃**: 액세스 토큰 없이도 204, `revoke` 호출, 새 Path와 구 Path(`/auth`) 쿠키 모두 Max-Age=0.
9. **리프레시**: 만료 401 `refresh_expired`, 재사용 401 `refresh_invalid`.
10. **AuthenticationManager 빈**: 스프링 컨텍스트 통합 테스트로 실제 `DaoAuthenticationProvider` + `PasswordEncoder` 연동 확인.

프론트엔드(Vitest 등, 도구 선정 시 공식 패키지·라이선스 확인 필요):
11. 병렬 5개 요청이 모두 401 → refresh 호출 정확히 1회, 원 요청 5개 각 1회 재시도.
12. `/api/auth/refresh` 자체의 401에는 인터셉터 미적용(루프 없음), refresh 실패 시 `onSessionExpired` 1회.
13. `navigator.locks` 목으로 탭 간 시나리오: 다른 탭의 `lastRefreshAt`이 더 최신이면 refresh 생략.
14. `safeInternalPath`: `//evil.com`, `/\evil.com`, `https://evil.com`, `javascript:` → `/`.
15. CSRF 래퍼: GET에는 헤더 없음, POST/PUT/PATCH/DELETE에는 쿠키 원문 헤더.

E2E(Playwright, 테스트 프로필에서 액세스 TTL을 수 초로 단축):
16. 로그인 → TTL 경과 → 화면 액션이 끊김 없이 성공(silent refresh) → 두 탭 동시 액션 후에도 로그인 유지(family 폐기 없음 — DB `refresh_tokens` 활성 행 확인).
17. PENDING 계정 로그인 시 안내 문구, OAuth2 실패 콜백 `/auth/callback?error=account_pending` 화면.

인프라:
18. CI에서 `nginx -t`로 설정 문법 검사, 그리고 `/api/auth/login` 6회 연속 시 429 확인(스모크, 선택).

---

## 9. 작업 순서 제안
1. 서버: `ApiErrorResponse.code`, JSON 엔트리포인트/AccessDeniedHandler, `csrf.spa()` 전환 + 회귀 테스트.
2. 서버: `/api/auth/*`(login, signup, refresh, logout), `/api/me`, `AuthenticationManager` 빈, `AuthSessionService` 추출, 쿠키 Path 변경 + 구 쿠키 정리.
3. 서버: OAuth2 핸들러 리다이렉트 대상 변경.
4. 프론트: `api.ts`(CSRF + single-flight refresh), `/auth/login`, `/auth/callback`, 라우트 가드.
5. nginx: SPA 서빙 + 새 location/zone, CSP.
6. Thymeleaf 경로·`CookieFlashMapManager`(`WebConfig#flashMapManager`, 리다이렉트 flash 용도가 사라짐) 제거는 모든 화면 이전 후.
7. `docs/auth.md`, `docs/troubleshooting.md` 갱신.

---

## 10. 열린 질문 (사용자 결정 필요)

- **Q1** 서버 측 refresh grace window(스키마 변경 동반)를 1차 범위에 넣을지? (권장: 넣지 않음, 클라이언트 single-flight로 해결)
- **Q2** 배포 시 기존 로그인 사용자 1회 재로그인을 허용할지, 구 경로 `/auth/token/refresh` 브리지를 한시 유지할지?
- **Q3** 로그인 실패 응답 정책은 별도 수정 예정(이 문서 범위 밖).
- **Q4** `/api/me`를 DB 조회로 할지, 닉네임 변경 시 액세스 토큰 재발급으로 할지?
- **Q5** `ACCESS_TOKEN` Path를 `/api`로 좁힐지?
- **Q6** CSRF 쿠키 부트스트랩을 `/api/me`로 충분히 볼지, 전용 `GET /api/auth/csrf`를 둘지?
- **Q7** 로컬 개발에서 Vite 프록시 + IdP redirect URI(5173) 등록 방식으로 갈지, OAuth2만 8080 직접 접속으로 테스트할지?
- **Q8** 비로그인 사용자 refresh 호출을 줄이기 위한 `AUTH_HINT` 쿠키 도입 여부?
- **Q9** nginx 레이트리밋 수치(refresh 30r/m, oauth 20r/m)와 OAuth2 콜백을 `auth` zone에 계속 묶을지?

## 부록: 확인한 외부 근거
- Spring Security 7.0 레퍼런스 CSRF "Single-Page Applications" 절, `CsrfConfigurer.spa()` Javadoc(@since 7.0) — Context7 조회.
- 로컬 Gradle 캐시: `spring-security-config-7.0.4.jar`에 `spa()`와 `CsrfConfigurer$SpaCsrfTokenRequestHandler` 존재(javap), 내부 구현은 `7.1.0-sources.jar` 기준으로 읽음(7.0.4 소스 jar는 캐시에 없음 — 동작 동일 여부는 8.2-2 테스트로 고정).
- `DaoAuthenticationProvider(UserDetailsService)` 생성자, `setPasswordEncoder` 존재(7.0.4 javap).
