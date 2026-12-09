# 인증 설계

> [← README](../README.md)

폼 로그인, JSON 로그인 API, OAuth2 소셜 로그인을 하나의 필터 체인에서 처리하고, HTTP 세션 없이 JWT 액세스 토큰과 서버 보관 리프레시 토큰으로 인증 상태를 유지합니다. 관련 패키지는 `auth/`(api, security, handler, oauth, service, domain)와 `config/SecurityConfig`입니다.

SPA 전환 중이라 서버 렌더링 로그인·회원가입 화면(폼 로그인 `POST /login`)과 인증 API(`/api/auth/*`, `/api/me`)가 함께 동작합니다. 로그인 화면을 SPA로 옮기면 폼 로그인을 없애고 OAuth2 리다이렉트 설정을 바꿉니다([SPA 전환 설계](spa-migration/README.md)).

## 1. Spring Security — 폼 로그인과 OAuth2 이중 인증 체계

**설계 목표**

폼 로그인 전용 계정과 소셜 로그인 전용 계정을 하나의 `users` 테이블에서 관리하면서, 계정 상태(PENDING / ACTIVE / WITHDRAWN)에 따른 접근 제어를 두 인증 경로 모두에 일관되게 적용합니다.

**상태 흐름**

```
회원가입 → PENDING
              ↓ 관리자 승인
           ACTIVE ←── 복구
              ↓ 탈퇴
          WITHDRAWN
```

**폼 로그인 경로**

`UserService`가 `UserDetailsService`를 구현합니다. `loadUserByUsername()`은 계정 상태를 예외로 던지지 않고 `UserDetails`의 `enabled`/`accountNonLocked` 플래그로만 넘깁니다. 상태 검사는 `FormLoginAuthenticationConfig`의 `DaoAuthenticationProvider`가 비밀번호 검증 이후(post-authentication checks, `AccountStatusUserDetailsChecker`)에 수행합니다.

JSON 로그인(`POST /api/auth/login`)도 같은 provider 인스턴스를 씁니다. `FormLoginAuthenticationConfig`가 이 provider 하나만 감싼 `AuthenticationManager` 빈(`apiAuthenticationManager`)을 따로 등록하고, 로그인 컨트롤러가 이 빈을 주입받습니다. Spring Security 의 전역 매니저는 `AuthenticationProvider` 빈으로 먼저 만들어지므로, 이 빈을 추가해도 폼 로그인이 쓰는 매니저는 바뀌지 않습니다(`FormLoginAuthenticationConfigTest`). 실패 응답은 아래 표처럼 두 경로가 같은 규칙입니다.

| 경우 | 폼 로그인 | JSON 로그인 |
|------|-----------|-------------|
| 비밀번호가 맞은 `PENDING` (`DisabledException`) | `/auth/login?disabled` | 403 `ACCOUNT_PENDING` |
| 비밀번호가 맞은 `WITHDRAWN` (`LockedException`) | `/auth/login?withdrawn` | 403 `ACCOUNT_WITHDRAWN` |
| 그 밖의 실패 | `/auth/login?error` | 401 `INVALID_CREDENTIALS` |

- 비밀번호가 맞은 `PENDING` → `DisabledException` → 로그인 실패 핸들러가 `/auth/login?disabled`로 리다이렉트
- 비밀번호가 맞은 `WITHDRAWN` → `LockedException` → `/auth/login?withdrawn`으로 리다이렉트
- 없는 아이디, 틀린 비밀번호(계정 상태 무관), OAuth2 전용 계정 → 모두 `/auth/login?error`
- OAuth2 전용 계정(`provider != null`) → `UsernameNotFoundException`으로 폼 로그인 자체를 차단(없는 아이디와 같은 경로로 처리). 비밀번호 필드에는 `{noop}OAUTH_ACCOUNT_NO_PASSWORD` 센티넬 값을 저장해 실수로 인증이 통과되지 않도록 이중 방어
- 없는 아이디에 대한 더미 비밀번호 비교와 `hideUserNotFoundExceptions`는 `DaoAuthenticationProvider` 기본 동작을 그대로 사용

**OAuth2 경로**

`CustomOAuth2UserService`가 `OAuth2UserService`를 구현합니다. `loadUser()`에서 소셜 사용자를 DB에 등록하거나 조회한 뒤, 상태가 PENDING·WITHDRAWN이면 커스텀 `errorCode`를 담은 `OAuth2AuthenticationException`을 던집니다.

```java
// CustomOAuth2UserService.loadUser()
if (user.getStatus() == UserStatus.PENDING) {
    throw new OAuth2AuthenticationException(
        new OAuth2Error("account_pending", "Account is awaiting admin approval", null));
}
```

`OAuth2LoginFailureHandler`는 `errorCode`를 Java 21 switch expression으로 분기해 설정(`OAuth2RedirectProperties`)의 고정 경로로 보냅니다.

```java
url = switch (oae.getError().getErrorCode()) {
    case "account_pending"   -> redirects.pending();    // 기본값 /auth/login?disabled
    case "account_withdrawn" -> redirects.withdrawn();  // 기본값 /auth/login?withdrawn
    case "access_denied"     -> redirects.cancelled();  // IdP 동의 화면에서 취소. 기본값 /auth/login?error
    default                  -> redirects.failed();     // 기본값 /auth/login?error
};
```

성공 후 리다이렉트(`app.auth.oauth2-redirect.success`, 기본값 `/records`)도 같은 설정에 있습니다. 대상은 설정에서만 오고 요청(쿼리·헤더·Referer)에서 받지 않으며, IdP 가 준 오류 설명은 URL에 넣지 않습니다. 설정 값은 같은 오리진의 경로(`/`로 시작, `//`·`/\`로 시작하지 않음, 공백·제어 문자 없음)만 받고, 어기면 기동이 실패합니다. SPA 로그인 화면으로 바꿀 때는 `application.properties`의 `app.auth.oauth2-redirect.*` 다섯 값만 바꿉니다.

**핸들러 분리**

성공·실패 후처리 로직을 `LoginSuccessHandler`, `OAuth2LoginSuccessHandler`, `LoginFailureHandler`, `OAuth2LoginFailureHandler` 네 클래스로 분리하고 `SecurityConfig`에 주입했습니다. 로그인 성공 공통 처리(최근 로그인 시각 기록 → 사용자 조회 → 토큰 쌍 발급)는 `AuthSessionService.establish()`에 있고, 두 성공 핸들러와 JSON 로그인 컨트롤러가 함께 씁니다. 쿠키를 응답에 쓰는 방법만 호출하는 쪽마다 다릅니다(핸들러는 `HttpServletResponse`, 컨트롤러는 `ResponseEntity` 헤더).

**결과**

폼 로그인·소셜 로그인 어느 경로로 시도해도 PENDING·WITHDRAWN 계정은 동일한 안내 메시지 화면으로 리다이렉트됩니다. 폼 로그인에서는 비밀번호가 맞은 경우에만 이 안내가 나오고, 그 밖의 실패는 모두 같은 응답입니다.

**데모 계정**

운영에서는 `.env`의 `DEMO_PASSWORD`가 설정되어 있을 때만 기동 시 `ProdDataInitializer`가 `demo` 계정(ROLE_USER, ACTIVE)을 시딩합니다. 값이 없으면 경고 로그만 남기고 건너뛰며, 이미 존재하면 다시 만들지 않습니다. 반면 관리자 계정은 `ADMIN_PASSWORD`가 없으면 기동 자체를 실패시킵니다. 데모는 있으면 좋은 것이고 관리자는 없으면 운영이 불가능하기 때문입니다. 승인 절차 없이 감상 기록과 마이페이지 통계를 바로 체험하기 위한 계정입니다.

## 2. 토큰 기반 stateless 인증 — JWT 액세스 토큰 + 서버 보관 리프레시 토큰

**설계 목표**

HTTP 세션 없이 인증 상태를 유지합니다. 서버가 세션을 들고 있지 않으므로 인스턴스를 교체하거나 재시작해도 로그인이 유지되고, 컨테이너 메모리에 세션 저장소가 필요 없습니다. 대신 "서버가 로그아웃을 강제할 수 없다"는 stateless JWT의 약점을 서버 보관 리프레시 토큰 원장으로 보완합니다.

**토큰 구조**

| 토큰 | 형식 | 보관 | TTL |
|------|------|------|-----|
| 액세스 토큰 | JWT (HS256) | httpOnly 쿠키 `ACCESS_TOKEN`, `Path=/` | 15분 |
| 리프레시 토큰 | 32바이트 난수 | httpOnly 쿠키 `REFRESH_TOKEN`, `Path=/api/auth` + DB(SHA-256 해시) | 14일 |

`JwtAuthenticationFilter`가 매 요청 `ACCESS_TOKEN` 쿠키를 검증해 SecurityContext를 재구성합니다(`SessionCreationPolicy.STATELESS`). 두 쿠키 모두 `HttpOnly`, `SameSite=Lax`이고 운영에서는 `Secure`를 강제합니다(`app.cookie.secure`). 리프레시 쿠키는 `Path=/api/auth`로 스코프를 좁혀 토큰 회전·로그아웃 API(`/api/auth/*`)에만 전송됩니다. 액세스 토큰은 서버 렌더링 화면도 읽으므로 `Path=/`를 유지합니다.

리프레시 쿠키의 이전 Path는 `/auth`였습니다. 이전 쿠키는 새 경로로 전송되지 않으므로, 배포 시점에 로그인해 있던 사용자는 액세스 토큰이 만료되면(최대 15분) 한 번 다시 로그인합니다. 이전 경로를 잇는 브리지는 두지 않았습니다. 로그아웃은 두 Path의 리프레시 쿠키를 모두 `Max-Age=0`으로 지웁니다. 이전 쿠키의 토큰은 서버에서 폐기할 수 없고 14일 뒤 만료됩니다. 서명 시크릿(`APP_JWT_SECRET`)은 환경 변수로만 주입하며, 누락되거나 32바이트 미만이면 기동 시 fail-fast 합니다.

**리프레시 토큰 원장과 Redis 캐시**

리프레시 토큰은 원문을 저장하지 않고 SHA-256 해시만 `refresh_tokens` 테이블에 보관합니다. DB가 유출돼도 원문을 복원할 수 없습니다. Redis에는 해시 → userId 조회 캐시를 write-through로 함께 기록하되, DB가 유일한 원장(source of truth)이고 Redis는 best-effort입니다.

Redis 접근은 별도 서킷브레이커(`refreshTokenCache`)로 감쌌습니다. 외부 API용 기본 설정은 HTTP 예외만 집계하므로 이 인스턴스는 `record-exceptions`를 재정의해 Redis 장애가 집계되도록 했고, Redis 호출은 외부 API보다 훨씬 빨라야 하므로 open-state 대기를 5초로 짧게 잡았습니다. 서킷이 열리거나 Redis가 죽으면 `TokenService`가 예외를 삼키고 DB 원장으로 폴백해 로그인 유지에는 영향이 없습니다.

```java
// TokenService — Redis 캐시는 best-effort, 실패 시 DB 원장으로 폴백
private Optional<Long> lookupCache(String hash) {
    try {
        return cacheService.findUserId(hash);
    } catch (Exception e) {
        log.warn("Redis 리프레시 캐시 조회 실패 → DB 폴백: {}", e.toString());
        return Optional.empty();
    }
}
```

**회전(rotation)과 재사용 탐지**

`POST /api/auth/refresh`는 리프레시 토큰을 일회용으로 소비하고 새 액세스·리프레시 쌍을 발급합니다. 회전 체인은 `familyId`로 묶이며, 이미 폐기된 토큰이 다시 제출되면 탈취로 간주해 같은 family 전체를 폐기합니다. 회전할 때마다 사용자 상태를 DB에서 재확인하므로 탈퇴 처리가 다음 재발급 시점에 반영됩니다.

같은 리프레시 토큰으로 두 요청이 동시에 들어오면 "조회 후 폐기" 방식은 둘 다 통과시킵니다(TOCTOU). `WHERE revoked_at IS NULL` 조건부 UPDATE 하나로 소비를 원자화해, 정확히 한 요청만 1행을 갱신하고 나머지는 0행을 받아 재사용 탐지로 흘러갑니다. 이 동작은 `TokenServiceConcurrencyTest`로 검증합니다.

```java
// RefreshTokenRepository — 원자적 one-time-use 소비
@Modifying
@Query("update RefreshToken r set r.revokedAt = :now where r.tokenHash = :hash and r.revokedAt is null")
int revokeIfActive(@Param("hash") String hash, @Param("now") LocalDateTime now);
```

**강제 로그아웃의 트레이드오프**

관리자가 회원을 강제 탈퇴시키면 `TokenService.revokeAllForUser()`로 해당 사용자의 리프레시 토큰을 모두 폐기해 재발급을 차단합니다. 이미 발급된 액세스 토큰은 서버가 회수할 수 없으므로 최대 15분간 유효합니다. 액세스 토큰 TTL을 짧게 잡은 이유이며, 즉시 차단이 필요해지면 블랙리스트를 추가하는 선택지를 남겨 두었습니다.

**세션이 생기지 않도록 한 부수 작업**

STATELESS로 바꿔도 Spring Security의 기본 구성 요소 몇 가지가 여전히 세션을 만들어 `JSESSIONID`가 발급되는 문제가 있었습니다. 세션 의존 지점을 모두 쿠키 기반으로 교체했습니다.

| 세션 사용 지점 | 교체 |
|---------------|------|
| OAuth2 인가 요청(state, nonce) 저장소 | `CookieOAuth2AuthorizationRequestRepository` — JSON → Base64URL + HMAC-SHA256 서명 쿠키, 10분 만료 |
| CSRF 토큰 저장소 | `CookieCsrfTokenRepository` (`csrf.spa()`) |
| 리다이렉트 flash 속성 | `CookieFlashMapManager` |

CSRF 쿠키 전환 후에는 JWT 필터가 인증을 채운 매 요청마다 기본 `CsrfAuthenticationStrategy`가 `XSRF-TOKEN` 쿠키를 삭제해, JSON 응답 뒤의 폼 POST가 403이 되는 회귀가 있었습니다. 세션이 없어 토큰 고정(fixation) 방어가 의미 없으므로 `NullAuthenticatedSessionStrategy`로 교체했고, `SecurityConfigCsrfCookieTest`로 재발을 막고 있습니다. 두 문제의 진단 과정은 [트러블슈팅](troubleshooting.md)에 있습니다.

## 3. 인증 API와 CSRF

계약은 [`api/openapi.yaml`](../api/openapi.yaml)(태그 `auth`)이고, 구현은 생성된 `AuthApi`를 구현한 `auth/api/AuthApiController`입니다. 오류 본문은 다른 API와 같은 `Problem`(RFC 9457 + `code`)입니다.

| 엔드포인트 | 성공 | 실패 `code` |
|-----------|------|-------------|
| `GET /api/auth/csrf` | 204, 쿠키가 없으면 `XSRF-TOKEN` 설정 | — |
| `POST /api/auth/login` | 200 현재 사용자 + 토큰 쿠키 | 400 `VALIDATION_FAILED`, 401 `INVALID_CREDENTIALS`, 403 `ACCOUNT_PENDING`·`ACCOUNT_WITHDRAWN`, 415, 429 `RATE_LIMITED`, 500(인증 처리 중 서버 장애) |
| `POST /api/auth/signup` | 201 `{username, status: PENDING}` | 400 `VALIDATION_FAILED`(필드별 `errors`), 409 `USERNAME_TAKEN`, 415, 429 `RATE_LIMITED` |
| `POST /api/auth/refresh` | 204 + 새 토큰 쿠키 | 401 `REFRESH_INVALID`·`REFRESH_EXPIRED`(죽은 `REFRESH_TOKEN` 쿠키도 지움), 429 `RATE_LIMITED` |
| `POST /api/auth/logout` | 204, 쿠키 삭제 | — |
| `GET /api/me` | 200 `{id, username, nickname, role, provider}` | 401 `UNAUTHENTICATED` |

- 회원가입 검증 규칙은 `SignupForm` 한곳에만 있습니다. API도 서버 렌더링 화면과 같은 규칙·메시지를 쓰고, 스펙의 `SignupRequest`에는 필수 여부만 두고 길이·패턴은 설명으로만 적었습니다(생성된 모델의 Bean Validation 이 먼저 실패해 검증기 기본 문구·영어 메시지가 나가지 않게). 필수 필드가 빠져 생성 모델 검증이 실패해도 오류 목록은 `SignupForm` 규칙으로 다시 만듭니다. 그래서 `errors[].message`는 요청 언어와 관계없이 한국어 고정 문구이고, `code`는 제약 이름(`NotBlank`, `Size`, `Pattern`, `Utf8MaxBytes`) 또는 `mismatch`(비밀번호 확인 불일치)입니다. 로그인 API의 빈 값도 같은 방식으로 `NotBlank`와 고정 문구입니다.
- 비밀번호는 글자 수(8~72자)와 함께 UTF-8 72바이트 이내여야 합니다(`@Utf8MaxBytes`). BCrypt 는 72바이트를 넘는 값을 해시하지 못하므로, 한글이 많은 비밀번호는 72자보다 먼저 걸립니다. 화면과 API 모두 필드 오류로 돌려줍니다. 로그인할 때는 BCrypt 가 앞 72바이트만 비교하므로 길이로 실패하지 않습니다.
- 아이디 중복은 먼저 조회로 거르고, 동시 가입으로 조회를 함께 통과한 경우는 저장 시 유니크 제약(`uk_users_username`) 위반을 같은 "아이디 중복"(화면은 필드 오류, API 는 409 `USERNAME_TAKEN`)으로 바꿉니다. 기본 닉네임은 아이디와 같은데, 다른 사용자가 그 값을 이미 닉네임으로 쓰면 `아이디_1234`처럼 숫자 접미사를 붙입니다. 닉네임은 가입 후 바꿀 수 있으므로 닉네임 때문에 가입을 막지 않습니다.
- 사용자 조회 중 DB 장애 같은 서버 쪽 오류(`InternalAuthenticationServiceException`)는 JSON 로그인에서 401 이 아니라 500 `INTERNAL_ERROR`입니다. 폼 로그인은 기존대로 `?error`로 보냅니다.
- `GET /api/me`는 액세스 토큰 클레임이 아니라 DB의 현재 값을 줍니다. 닉네임을 바꾼 직후에도 맞고, 토큰의 사용자가 없거나 `ACTIVE`가 아니면 401입니다.
- JSON 로그인 요청에 이전 `REFRESH_TOKEN`이 실려 오면 새 쌍을 발급하기 전에 폐기합니다.
- 서버 렌더링 화면의 로그아웃 폼(헤더, 마이페이지 사이드 메뉴)은 모두 `data-api-logout`을 달고, `/js/logout.js`가 `POST /api/auth/logout`(폼의 `_csrf` 값을 함께 보냄)을 먼저 불러 리프레시 토큰을 서버에서 폐기한 뒤 홈으로 이동합니다. 리프레시 쿠키가 `/auth/logout`으로는 전송되지 않기 때문입니다. API 가 2xx 가 아니거나 네트워크 오류면 원래 폼(`POST /auth/logout`, 인증 쿠키 3개 삭제 후 `redirect:/`)을 제출합니다. `LogoutFormTemplateTest`가 속성 누락을, `backend/src/test/js/logout.test.mjs`(CI `backend-js` 잡)가 대체 경로를 검증합니다.
- 예전 `POST /auth/token/refresh`는 없앴습니다. 리프레시 쿠키가 그 경로로 더 이상 전송되지 않고, 서버 렌더링 화면에서 부르는 코드도 없었습니다.

**CSRF**

`csrf.spa()`(Spring Security 7)를 씁니다. 저장소는 이전과 같은 `CookieCsrfTokenRepository.withHttpOnlyFalse()`(`XSRF-TOKEN` 쿠키)이고, 요청 핸들러가 두 방식을 모두 받습니다.

- SPA: `XSRF-TOKEN` 쿠키 값을 그대로 `X-XSRF-TOKEN` 헤더에 넣습니다(평문 비교).
- 서버 렌더링 폼: Thymeleaf가 그리는 `_csrf` 숨은 필드(XOR 마스킹 값)를 보냅니다.

토큰은 매 요청 불러오고, 쿠키가 없으면 그 응답에 새로 설정합니다. SPA는 시작할 때 `GET /api/auth/csrf`로 쿠키를 확보합니다. 로그인 CSRF를 막기 위해 로그인·회원가입·토큰 회전·로그아웃 API도 CSRF 검사 대상입니다. `NullAuthenticatedSessionStrategy`는 그대로 둡니다(인증된 요청마다 토큰이 바뀌지 않게).

**오류 응답 경계**

| 상황 | `/api/**` | 서버 렌더링 경로 |
|------|-----------|------------------|
| 미인증 | 401 `Problem` `UNAUTHENTICATED` (`Accept`와 무관, 리다이렉트 없음) | `/auth/login`으로 리다이렉트 (JSON만 받는 요청은 기존 401 JSON) |
| 접근 거부 | 403 `Problem` `FORBIDDEN` | 기본 403 처리 |
| CSRF 실패 | 403 `Problem` `CSRF_INVALID` | 기본 403 처리 |
| `Accept`로 줄 형식 없음 / `Content-Type` 미지원 | 406 `NOT_ACCEPTABLE` / 415 `UNSUPPORTED_MEDIA_TYPE` `Problem` | 기존 오류 뷰(상태 코드만 406·415) |
| 레이트리밋 초과(nginx) | 429 `Problem` `RATE_LIMITED`(인증 API 세 경로) | nginx 기본 응답 |

경로 분기는 `RestAuthenticationEntryPoint`와 `ApiAccessDeniedHandler` 안에서 합니다. `exceptionHandling().accessDeniedHandler(...)`로 등록해야 `CsrfFilter`도 같은 핸들러를 씁니다. `defaultAccessDeniedHandlerFor`는 매핑이 하나뿐이면 경로와 관계없이 모든 요청에 적용되므로 쓰지 않습니다. 이 연결은 `AuthApiIntegrationTest`가 고정합니다.

테스트에서 CSRF 쿠키를 다루는 규칙(`csrf()` 후처리기와 컨텍스트 격리)은 [테스트](testing.md)에 있습니다.

**레이트리밋(nginx)**

`POST /api/auth/login`, `POST /api/auth/signup`은 폼 로그인·회원가입과 같은 `auth_post` 존(IP당 5r/m, burst 5, 합산)을 씁니다. `POST /api/auth/refresh`는 별도 `auth_refresh` 존(30r/m, burst 10)입니다. 이 세 API 경로의 429 는 nginx 가 `error_page 429 @api_rate_limited`로 `Problem` JSON(`code=RATE_LIMITED`)을 돌려주고, 폼 경로는 nginx 기본 응답 그대로입니다. CI의 웹 스모크 테스트(`scripts/ci/web-smoke.sh`)가 두 존의 429와 응답 형식을 확인합니다.
