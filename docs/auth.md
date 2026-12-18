# 인증 설계

> [← README](../README.md)

아이디·비밀번호 로그인(JSON API)과 OAuth2 소셜 로그인을 하나의 필터 체인에서 처리하고, HTTP 세션 없이 JWT 액세스 토큰과 서버 보관 리프레시 토큰으로 인증 상태를 유지합니다. 관련 패키지는 `auth/`(api, security, handler, oauth, service, domain)와 `config/SecurityConfig`입니다.

로그인·회원가입 화면은 React SPA(`/auth/login`, `/auth/signup`, nginx 가 서빙)이고 인증 API(`/api/auth/*`, `/api/me`)를 부릅니다. 예전 폼 로그인(`POST /login`)과 Thymeleaf 로그인·회원가입 화면은 없앴습니다. 홈·검색·상세·감상평·마이페이지·관리자 화면도 SPA 이고, 서버 렌더링(Thymeleaf) 화면은 정리 단계에서 모두 지웠습니다. Spring 은 `/api/**`, OAuth2 리다이렉트, 로그아웃 대체 경로(`POST /auth/logout`)만 받습니다([SPA 전환 설계](spa-migration/README.md), SPA 쪽은 [4장](#4-spa-로그인회원가입-화면)).

## 1. Spring Security — 아이디·비밀번호 로그인과 OAuth2 이중 인증 체계

**설계 목표**

폼 로그인 전용 계정과 소셜 로그인 전용 계정을 하나의 `users` 테이블에서 관리하면서, 계정 상태(PENDING / ACTIVE / SUSPENDED)에 따른 접근 제어를 두 인증 경로 모두에 일관되게 적용합니다.

**상태 흐름**

```
회원가입 → PENDING ──┐
              ↓ 관리자 승인 │ 관리자 이용 정지
           ACTIVE ←── 복구 ─┤
              ↓ 관리자 이용 정지
          SUSPENDED

ACTIVE ── 본인 탈퇴(POST /api/me/withdrawal) ──→ 계정·기록·토큰 즉시 파기(상태가 아니라 행 삭제)
```

관리자의 이용 정지(`SUSPENDED`)는 데이터를 지우지 않고 복구할 수 있습니다. 회원이 스스로 하는 탈퇴는 상태를 바꾸지 않고 계정 행과 그 회원의 데이터를 바로 지웁니다(아래 "회원 탈퇴"). 예전에는 관리자 처리를 `WITHDRAWN`(탈퇴)이라 불렀고, `V4` 마이그레이션이 그 값을 모두 `SUSPENDED`로 바꿨습니다.

실명은 받지 않습니다. 가입 폼에는 이름 입력이 없고 소셜 가입도 이름·이메일을 읽거나 저장하지 않습니다. `users.full_name`은 `V4`가 비우고 NULL 을 허용했으며 엔티티에 매핑하지 않습니다(컬럼 삭제는 후속 마이그레이션).

**아이디·비밀번호 로그인 경로**

`UserService`가 `UserDetailsService`를 구현합니다. `loadUserByUsername()`은 계정 상태를 예외로 던지지 않고 `UserDetails`의 `enabled`/`accountNonLocked` 플래그로만 넘깁니다. 상태 검사는 `FormLoginAuthenticationConfig`의 `DaoAuthenticationProvider`가 비밀번호 검증 이후(post-authentication checks, `AccountStatusUserDetailsChecker`)에 수행합니다. 클래스 이름은 폼 로그인이 있던 때의 것입니다.

JSON 로그인(`POST /api/auth/login`)이 이 provider 를 씁니다. `FormLoginAuthenticationConfig`가 이 provider 하나만 감싼 `AuthenticationManager` 빈(`apiAuthenticationManager`)을 등록하고, 로그인 컨트롤러가 이 빈을 주입받습니다. Spring Security 의 전역 매니저도 같은 provider 하나로 만들어집니다(`FormLoginAuthenticationConfigTest`).

| 경우 | 응답 |
|------|------|
| 비밀번호가 맞은 `PENDING` (`DisabledException`) | 403 `ACCOUNT_PENDING` |
| 비밀번호가 맞은 `SUSPENDED` (`LockedException`) | 403 `ACCOUNT_SUSPENDED` |
| 그 밖의 실패(없는 아이디, 틀린 비밀번호, OAuth2 전용 계정) | 401 `INVALID_CREDENTIALS` |

- 계정 상태는 비밀번호가 맞을 때만 드러납니다. 모든 실패 경로가 비밀번호 비교를 정확히 한 번 거쳐 응답 시간으로도 구분되지 않습니다(`PasswordLoginFailureTest`).
- OAuth2 전용 계정(`provider != null`) → `UsernameNotFoundException`으로 아이디·비밀번호 로그인 자체를 차단(없는 아이디와 같은 경로로 처리). 비밀번호 필드에는 `{noop}OAUTH_ACCOUNT_NO_PASSWORD` 센티넬 값을 저장해 실수로 인증이 통과되지 않도록 이중 방어
- 없는 아이디에 대한 더미 비밀번호 비교와 `hideUserNotFoundExceptions`는 `DaoAuthenticationProvider` 기본 동작을 그대로 사용

**OAuth2 경로**

요청하는 범위와 읽는 값은 회원 식별자뿐입니다.

| 제공자 | 경로 | 요청 범위 | 읽는 값 |
|--------|------|-----------|---------|
| Google | OIDC(`CustomOidcUserService`) | `GOOGLE_OAUTH_SCOPE`, 기본 `openid` | ID 토큰의 `sub`. userinfo 엔드포인트는 범위와 관계없이 부르지 않습니다(`OidcUserService.setRetrieveUserInfo(false)`) |
| Naver | OAuth2(`CustomOAuth2UserService`) | 없음(Naver 는 인증 요청에 scope 를 받지 않고 개발자센터의 "제공 정보" 설정을 따릅니다) | 프로필 응답의 `response.id`(이용자 식별자, 설정과 관계없이 항상 옵니다) |

- Google 공식 문서는 `sub`를 사용자 식별자로 쓰라고 합니다. 예전 userinfo 경로가 저장한 `provider_id`도 같은 `sub`라 기존 회원이 그대로 이어집니다(확인 필요: 운영 반영 전 실제 로그인으로 확인). 같은 문서가 scope 에 `openid`와 함께 `profile`·`email` 중 하나를 넣으라고 적고 있어, `openid`만으로 로그인이 안 되면 코드 수정 없이 `GOOGLE_OAUTH_SCOPE=openid,email`로 바꿉니다. 그때도 이메일은 읽거나 저장하지 않습니다(`CustomOidcUserServiceTest`가 `openid`, `openid,email`, `openid,profile,email`에서 userinfo 를 부르지 않고 `sub`만 쓰는지 봅니다).
- Naver 개발자센터의 제공 정보(회원이름, 연락처 이메일 등)를 해제하면 동의 화면에도 나오지 않습니다. 해제하지 않아도 서버는 `id` 말고는 읽지 않습니다(`OAuthAttributes`는 식별자만 남기고, 인증 주체의 속성도 식별자 하나뿐입니다).
- 메모리에 머무는 값: 인증 주체(`CustomOidcUserPrincipal`)는 Spring 이 검증한 ID 토큰을 그대로 듭니다. scope 에 `email`·`profile`을 넣으면 그 토큰에 이메일·이름 클레임이 들어 있어, 소셜 로그인 콜백 요청 하나가 끝날 때까지 메모리에 있습니다. 저장하거나 로그에 남기지 않고, 세션이 없어(STATELESS) 요청이 끝나면 버려집니다. 주체만 줄여도 Spring 의 토큰 응답과 서명된 토큰 문자열이 같은 요청 동안 같은 값을 들고 있으므로 따로 줄이지 않았습니다. 기본 scope(`openid`)에서는 이 클레임이 없습니다.

판정은 `SocialLoginResolver` 한곳에 있고 두 경로가 함께 씁니다. 처음 로그인한 사용자는 계정을 만들지 않고 `SocialSignupRequiredException`(`signup_required`)으로 돌려보내며(아래 "소셜 첫 가입"), 상태가 PENDING·SUSPENDED 이면 커스텀 `errorCode`를 담은 `OAuth2AuthenticationException`을 던집니다.

```java
// SocialLoginResolver.resolve()
if (user.getStatus() == UserStatus.PENDING) {
    throw new OAuth2AuthenticationException(
        new OAuth2Error("account_pending", "Account is awaiting admin approval", null));
}
```

`OAuth2LoginFailureHandler`는 `errorCode`를 Java 21 switch expression으로 분기해 설정(`OAuth2RedirectProperties`)의 고정 경로로 보냅니다. 기본값은 SPA 로그인 화면의 안내 쿼리이고, 화면이 쿼리별로 정해진 문구를 보여 줍니다(쿼리 값을 화면에 그대로 옮기지 않습니다).

```java
url = switch (oae.getError().getErrorCode()) {
    case "account_pending"   -> redirects.pending();    // 기본값 /auth/login?disabled
    case "account_suspended" -> redirects.suspended();  // 기본값 /auth/login?suspended
    case "access_denied"     -> redirects.cancelled();  // IdP 동의 화면에서 취소. 기본값 /auth/login?oauthError
    default                  -> redirects.failed();     // 기본값 /auth/login?oauthError
};
```

`SocialSignupRequiredException`은 이 분기 앞에서 따로 처리합니다(서명 쿠키 설정 후 `app.auth.oauth2-redirect.social-signup`, 기본값 `/auth/signup?social`).

성공 후 리다이렉트(`app.auth.oauth2-redirect.success`, 기본값 `/records`)도 같은 설정에 있습니다. 토큰 쿠키가 이 리다이렉트 응답에 이미 실리므로 감상평 목록(SPA)으로 바로 보내고, 별도 콜백 화면(`/auth/callback`)은 두지 않았습니다. 대상은 설정에서만 오고 요청(쿼리·헤더·Referer)에서 받지 않으며, IdP 가 준 오류 설명은 URL에 넣지 않습니다. 설정 값은 같은 오리진의 경로(`SameOriginPaths`: `/`로 시작, `//`·`/\`로 시작하지 않음, 공백·제어 문자·백슬래시 없음)만 받고, 어기면 기동이 실패합니다.

**소셜 첫 가입(만 14세 확인)**

소셜 로그인만으로는 계정이 생기지 않습니다. 만 14세 이상 확인을 받은 뒤에 만듭니다.

1. 콜백에서 처음 온 사용자를 만나면 실패 핸들러가 서명 쿠키 `SOCIAL_SIGNUP`을 설정하고 `/auth/signup?social`(SPA 회원가입 화면의 소셜 모드)로 보냅니다. 쿠키에는 제공자 이름, 제공자 식별자, 만료 시각(10분)만 들어 있습니다(`SocialSignupCookie`). HttpOnly, Secure(운영), SameSite=Lax, `Path=/api/auth/social-signup`이고, 서명 키는 JWT 시크릿에서 용도 문자열로 따로 만들어 다른 서명 쿠키의 값이 통하지 않습니다. 만료는 값 안의 시각으로 다시 봅니다.
2. 화면이 "만 14세 이상입니다" 체크를 받아 `POST /api/auth/social-signup {ageConfirmed: true}`(CSRF 필요)를 보냅니다.
3. 서버는 쿠키를 검증하고(없거나 만료·위조면 400 `SOCIAL_SIGNUP_EXPIRED`, 쿠키 삭제), `ageConfirmed`가 `true`인지 보고(아니면 400 `VALIDATION_FAILED`, 쿠키 유지), 승인 대기(`PENDING`) 계정을 만든 뒤 쿠키를 지웁니다(201). 이미 있는 계정이면 409 `SOCIAL_ACCOUNT_EXISTS`입니다. 일반 가입처럼 관리자 승인 뒤 소셜 로그인할 수 있습니다.

서버는 기다리는 가입을 저장하지 않습니다(DB·세션 없음). 확인 여부도 검증만 하고 저장하지 않습니다.

**회원 탈퇴(즉시 파기)**

`POST /api/me/withdrawal`(로그인 + CSRF)은 액세스 토큰의 본인 계정만 지웁니다. 회원 id 를 받지 않습니다.

- 본인 확인: 아이디·비밀번호 회원은 지금 비밀번호(`password`), 소셜 회원은 확인 문구 `회원 탈퇴`(`confirmation`)입니다. 실패하면 400 이고 아무것도 지우지 않습니다. 소셜 회원의 확인 문구는 실수로 누르는 것을 막을 뿐입니다. 세션(쿠키)이 탈취되거나 XSS 로 같은 출처에서 요청을 보낼 수 있으면 문구도 함께 보낼 수 있으므로 재인증 효과는 없습니다(사용자가 승인한 설계, IdP 재인증은 후속 과제).
- 관리자 계정은 스스로 탈퇴할 수 없습니다(409 `CANNOT_WITHDRAW_ADMIN`). 관리자가 사라지는 사고를 막기 위해서입니다.
- 승인 대기·이용 정지 회원은 로그인할 수 없어 이 API 를 부를 수 없습니다. 이런 회원의 삭제 요청은 문의 메일로 받아 운영자가 처리합니다.
- 파기는 한 트랜잭션입니다(`AccountWithdrawalService`). 계정 행을 쓰기 잠금으로 읽고(`SELECT ... FOR UPDATE`, 그사이 같은 회원의 기록 저장·관리자 상태 변경이 기다립니다), 본인 확인 뒤 감정 태그 → 감상 기록 → 리프레시 토큰(접속 IP·User-Agent 포함) → 계정 순으로 지웁니다. 중간에 실패하면 모두 되돌리고 500 입니다(`AccountWithdrawalApiTest`). 감상 기록은 익명으로 남기지 않습니다. 작품(`content`)은 개인정보가 아니고 다른 회원과 함께 쓰므로 남깁니다.
- 집계: 무라벨 평점과 TOP 평점은 캐시 없이 요청마다 기록에서 계산하므로 바로 빠집니다. 서버 캐시(`CacheConfig`)에는 기록에서 만든 값이 없어 비울 것이 없습니다.
- 성공하면 204 와 함께 인증 쿠키를 모두 지웁니다(로그아웃). 로그에는 내부 id 와 지운 건수만 남깁니다.
- 같은 아이디로 다시 가입할 수 있습니다(탈퇴 회원 정보를 남겨 막지 않습니다). 탈퇴한 회원의 남은 액세스 토큰은 같은 아이디로 새로 가입한 계정에 통하지 않습니다. `ActiveUsers`가 토큰의 회원 id 와 DB 의 id 를 함께 봅니다. 회원 id 클레임이 없는 액세스 토큰은 `JwtAuthenticationFilter`가 인증에 쓰지 않으므로(401) 클라이언트가 재발급으로 새 토큰을 받습니다.
- 탈퇴와 같은 순간에 그 회원의 토큰 재발급이 진행되면, 재발급이 탈퇴 뒤에 새 토큰 행을 남길 수 있습니다(`refresh_tokens.user_id`에는 FK 가 없습니다). 이 행은 사용자가 없어 재발급에 쓸 수 없고, 매일 정리 작업이 지웁니다(아래 "만료된 리프레시 토큰 정리").
- 백업: 지운 계정·기록은 이미 만든 DB 백업 덤프에는 남아 있습니다. 로컬 덤프는 최근 14개만 두고 스크립트가 지우며, S3 복사본은 버킷 수명주기 규칙이 정한 기간이 지나면 지워집니다([백업](backup.md)). 그 기간이 지나야 백업에서도 사라집니다.
- 비밀번호 확인이 로그인 API 밖에 하나 더 생겼으므로, 이 경로도 로그인과 같은 nginx `auth_post` 존(IP 당 합산)으로 시도 횟수를 묶습니다(아래 3장 레이트리밋). 계정 단위 잠금은 두지 않았습니다.

**핸들러 분리**

OAuth2 성공·실패 후처리는 `OAuth2LoginSuccessHandler`, `OAuth2LoginFailureHandler`로 분리해 `SecurityConfig`에 주입했습니다. 로그인 성공 공통 처리(최근 로그인 시각 기록 → 사용자 조회 → 토큰 쌍 발급)는 `AuthSessionService.establish()`에 있고, OAuth2 성공 핸들러와 JSON 로그인 컨트롤러가 함께 씁니다. 쿠키를 응답에 쓰는 방법만 호출하는 쪽마다 다릅니다(핸들러는 `HttpServletResponse`, 컨트롤러는 `ResponseEntity` 헤더).

**결과**

아이디·비밀번호·소셜 로그인 어느 경로로 시도해도 PENDING·SUSPENDED 계정은 로그인 화면에서 같은 안내 문구를 봅니다. 아이디·비밀번호 로그인에서는 비밀번호가 맞은 경우에만 이 안내가 나오고, 그 밖의 실패는 모두 같은 응답입니다.

**데모 계정**

운영에서는 `.env`의 `DEMO_PASSWORD`가 설정되어 있을 때만 기동 시 `ProdDataInitializer`가 `demo` 계정(ROLE_USER, ACTIVE)을 시딩합니다. 값이 없으면 경고 로그만 남기고 건너뛰며, 이미 존재하면 다시 만들지 않습니다. 반면 관리자 계정은 `ADMIN_PASSWORD`가 없으면 기동 자체를 실패시킵니다. 데모는 있으면 좋은 것이고 관리자는 없으면 운영이 불가능하기 때문입니다. 승인 절차 없이 감상 기록과 마이페이지 통계를 바로 체험하기 위한 계정입니다.

로컬(`local` 프로필)에서는 환경변수나 `.env.properties`에 `LOCAL_ADMIN_PASSWORD`가 있을 때만 기동 시 `DataInitializer`가 `admin` 계정(ROLE_ADMIN, ACTIVE)을 시딩합니다. 값이 없으면 경고 로그만 남기고 건너뛰며, 이미 존재하면 다시 만들지 않습니다.

## 2. 토큰 기반 stateless 인증 — JWT 액세스 토큰 + 서버 보관 리프레시 토큰

**설계 목표**

HTTP 세션 없이 인증 상태를 유지합니다. 서버가 세션을 들고 있지 않으므로 인스턴스를 교체하거나 재시작해도 로그인이 유지되고, 컨테이너 메모리에 세션 저장소가 필요 없습니다. 대신 "서버가 로그아웃을 강제할 수 없다"는 stateless JWT의 약점을 서버 보관 리프레시 토큰 원장으로 보완합니다.

**토큰 구조**

| 토큰 | 형식 | 보관 | TTL |
|------|------|------|-----|
| 액세스 토큰 | JWT (HS256) | httpOnly 쿠키 `ACCESS_TOKEN`, `Path=/` | 15분 |
| 리프레시 토큰 | 32바이트 난수 | httpOnly 쿠키 `REFRESH_TOKEN`, `Path=/api/auth` + DB(SHA-256 해시) | 14일 |

`JwtAuthenticationFilter`가 매 요청 `ACCESS_TOKEN` 쿠키를 검증해 SecurityContext를 재구성합니다(`SessionCreationPolicy.STATELESS`). 두 쿠키 모두 `HttpOnly`, `SameSite=Lax`이고 운영에서는 `Secure`를 강제합니다(`app.cookie.secure`). 리프레시 쿠키는 `Path=/api/auth`로 스코프를 좁혀 토큰 재발급·로그아웃 API(`/api/auth/*`)에만 전송됩니다. 액세스 토큰은 `Path=/`입니다. 로그아웃 대체 경로(`POST /auth/logout`)가 이 쿠키로 그 로그인의 리프레시 토큰을 찾습니다.

리프레시 쿠키의 이전 Path는 `/auth`였습니다. 이전 쿠키는 새 경로로 전송되지 않으므로, 배포 시점에 로그인해 있던 사용자는 액세스 토큰이 만료되면(최대 15분) 한 번 다시 로그인합니다. 이전 경로를 잇는 브리지는 두지 않았습니다. 로그아웃은 두 Path의 리프레시 쿠키를 모두 `Max-Age=0`으로 지웁니다. 이전 쿠키의 토큰은 서버에서 폐기할 수 없고 14일 뒤 만료됩니다. 서명 시크릿(`APP_JWT_SECRET`)은 환경 변수로만 주입하며, 누락되거나 32바이트 미만이면 기동 시 fail-fast 합니다.

**리프레시 토큰 원장**

리프레시 토큰은 원문을 저장하지 않고 SHA-256 해시만 `refresh_tokens` 테이블에 보관합니다. DB가 유출돼도 원문을 복원할 수 없습니다. 재발급·폐기 판정은 DB 만으로 합니다. 예전에는 Redis 에 해시 → userId 조회 캐시를 함께 기록했지만, 판정에 쓰이지 않아 없앴습니다(재발급할 때마다 Redis 를 부르지 않습니다). Redis 는 Spring Cache 용으로만 씁니다.

**리프레시 토큰 재발급(Refresh Token Rotation)과 재사용 탐지**

`POST /api/auth/refresh`는 리프레시 토큰을 일회용으로 소비하고 새 액세스·리프레시 쌍을 발급합니다. 재발급 체인은 `familyId`로 묶이며, 이미 폐기된 토큰이 다시 제출되면 탈취로 간주해 같은 family 전체를 폐기합니다. 재발급할 때마다 사용자 상태를 DB에서 재확인하므로 이용 정지가 다음 재발급 시점에 반영됩니다(스스로 탈퇴하면 토큰 행 자체가 지워집니다).

같은 리프레시 토큰으로 두 요청이 동시에 들어오면 "조회 후 폐기" 방식은 둘 다 통과시킵니다(TOCTOU). `WHERE revoked_at IS NULL` 조건부 UPDATE 하나로 소비를 원자화해, 정확히 한 요청만 1행을 갱신하고 나머지는 0행을 받아 재사용 탐지로 흘러갑니다. 이 동작은 `TokenServiceConcurrencyTest`로 검증합니다.

family·사용자 단위 폐기(재사용 탐지, 로그아웃, 회원 탈퇴)도 조회한 뒤 엔티티별로 바꾸지 않고 조건부 UPDATE 한 번으로 합니다(`revokeFamilyIfActive`, `revokeFamilyOfUserIfActive`, `revokeAllOfUserIfActive`). UPDATE 는 트랜잭션의 읽기 스냅샷이 아니라 최신 커밋 기준으로 행을 고르므로(MySQL InnoDB 의 기본 격리 수준 REPEATABLE READ 에서도), 같은 family 에 다른 트랜잭션이 막 커밋한 토큰도 함께 폐기됩니다.

재발급이 실패로 끝나는 경로(재사용·동시 재발급 패배·비활성 사용자는 family 폐기, 만료는 그 토큰 폐기)는 폐기한 뒤 401 예외를 던집니다. 이 폐기가 오류 응답과 함께 확정되도록 `refresh()`는 두 예외(`InvalidRefreshTokenException`, `ExpiredRefreshTokenException`)로 롤백하지 않습니다(`noRollbackFor`). 새 토큰 발급은 성공 경로에서만 하므로 예외 경로에서 확정되는 변경은 폐기뿐이고, 그 밖의 예외는 그대로 롤백합니다. `TokenServiceRevocationIntegrationTest`가 실제 트랜잭션으로 확인합니다.

```java
// RefreshTokenRepository — 원자적 one-time-use 소비
@Modifying
@Query("update RefreshToken r set r.revokedAt = :now where r.tokenHash = :hash and r.revokedAt is null")
int revokeIfActive(@Param("hash") String hash, @Param("now") LocalDateTime now);
```

**만료된 리프레시 토큰 정리**

재발급할 때마다 새 행이 생기므로 지우지 않으면 `refresh_tokens`가 계속 늘어납니다. `RefreshTokenCleanupScheduler`가 매일 04:00(Asia/Seoul)에 만료 시각(`expires_at`)이 지난 지 보관 기간(기본 7일)이 넘은 행을 지웁니다. 이어서 사용자 행이 없는 토큰(회원 탈퇴와 동시에 진행된 재발급이 남긴 행)을 만료 여부와 관계없이 지웁니다(`RefreshTokenCleanupService.purgeOrphaned`). 두 정리는 따로 시도하므로 하나가 실패해도 다른 하나는 돕니다. 폐기 여부는 보지 않습니다. 발급·만료·폐기 시각과 정리 기준 시각은 모두 서비스 `Clock`(`TimeConfig`, Asia/Seoul) 기준 로컬 시각이라, JVM 기본 시간대와 상관없이 같은 기준으로 비교합니다.

- **폐기됐지만 아직 만료되지 않은 행은 남깁니다.** 재사용 탐지는 폐기된 행이 남아 있어야 동작합니다. `refresh()`는 해시로 행을 찾지 못하면 "모르는 토큰"으로 401 만 내고 family 를 폐기하지 않으므로, 이 행을 지우면 탈취된 토큰이 다시 와도 탐지하지 못합니다.
- **만료 뒤 보관 기간이 지난 행은 탐지에 필요 없습니다.** 만료된 토큰은 행이 있어도 재발급에 쓰이지 않습니다. 리프레시 쿠키의 `Max-Age`가 토큰 TTL(`app.jwt.refresh-token-ttl-seconds`)과 같아, 정상 브라우저는 만료된 토큰을 보내지 않습니다. 한 family 안에서는 뒤에 발급된 토큰일수록 늦게 만료되므로, 지워지는 것은 늘 체인의 앞쪽 토큰이고 살아 있는 로그인의 마지막 토큰은 남습니다. 지워진 토큰이 다시 오면 다른 무효 토큰과 같은 401 `REFRESH_INVALID`입니다. 보관 기간은 시계 오차에 대한 여유이자 만료 직후 조사용 기록(`user_agent`, `ip_address`)을 남겨 두는 기간입니다.
- 정리 대상 id 를 잠그지 않는 일반 조회로 고른 뒤 기본 키로 지우고, 한 번에 최대 `batch-size`(기본 500)행씩 트랜잭션을 나눕니다. 삭제는 지울 행만 잠그므로 같은 시각의 재발급·로그아웃(살아 있는 행의 UPDATE)을 기다리게 하지 않습니다. `expires_at`에는 인덱스를 두지 않았습니다. 정리 뒤 남는 행은 최근 (TTL 14일 + 보관 7일) 동안 발급된 것뿐이라 하루 한 번 테이블을 훑는 비용이 작고, 인덱스는 발급마다 쓰기 비용을 더합니다. 행이 크게 늘면 그때 Flyway 로 추가합니다.
- 운영 앱 인스턴스가 하나라 분산 잠금은 두지 않습니다. 둘이 동시에 돌아도 같은 조건의 삭제라 결과가 같습니다.
- 지운 행 수만 INFO 로그 한 줄(`[RefreshTokenCleanup] 만료된 리프레시 토큰 N행 삭제`)로 남기고, 토큰 값·사용자 정보는 남기지 않습니다. 실패하면 ERROR 로그를 남기고 다음 날 다시 돕니다.
- 설정: `app.auth.refresh-token-cleanup.cron`(기본 `0 0 4 * * *`, `-`이면 끔), `.retention`(기본 `7d`, 0 이하이면 기동 실패), `.batch-size`(기본 500). 기본값은 코드에 있고 `application.properties`에도 같은 값을 적어 두었습니다. 테스트 프로파일은 스케줄을 끕니다.
- 리프레시 토큰은 Redis 에 두지 않으므로(위 "리프레시 토큰 원장") 행을 지운 뒤 맞춰야 할 캐시가 없습니다.

**강제 로그아웃의 트레이드오프**

로그아웃도 그 로그인(family)을 끝냅니다. 제출된 리프레시 토큰과 같은 family 의 남은 토큰을 모두 폐기합니다. 액세스 토큰에는 그 로그인의 id(`sid` 클레임 = family id)가 들어 있어, 리프레시 쿠키가 실리지 않는 로그아웃 대체 경로(`POST /auth/logout`)도 같은 family 를 폐기할 수 있습니다(3장).

관리자가 회원을 이용 정지하면 `TokenService.revokeAllForUser()`로 해당 사용자의 리프레시 토큰을 모두 폐기해 재발급을 차단합니다. 이미 발급된 액세스 토큰은 서버가 회수할 수 없으므로 최대 15분간 유효합니다. 액세스 토큰 TTL을 짧게 잡은 이유이며, 즉시 차단이 필요해지면 블랙리스트를 추가하는 선택지를 남겨 두었습니다. 다만 현재 사용자, 기록 작성·수정·삭제, 마이페이지, 관리자 API 는 요청마다 DB 의 상태를 확인하므로(`ActiveUsers`) 남은 액세스 토큰으로도 401 입니다.

관리자 API(`POST /api/admin/users/{id}/suspend`)는 상태 변경과 토큰 폐기를 한 트랜잭션으로 묶습니다. 상태 변경은 지금 상태를 조건에 넣은 UPDATE 한 번이라(`UserRepository.changeStatusIfIn`), 동시에 온 다른 처리가 이미 바꾼 상태를 덮어쓰지 않습니다. `User`는 바뀐 컬럼만 저장합니다(`@DynamicUpdate`). 그러지 않으면 로그인 시각이나 닉네임을 저장하는 요청이 읽어 둔 `status`까지 다시 써서, 그사이 커밋된 이용 정지를 되돌립니다(`AdminUserStatusRaceTest`).

**세션이 생기지 않도록 한 부수 작업**

STATELESS로 바꿔도 Spring Security의 기본 구성 요소 몇 가지가 여전히 세션을 만들어 `JSESSIONID`가 발급되는 문제가 있었습니다. 세션 의존 지점을 모두 쿠키 기반으로 교체했습니다.

| 세션 사용 지점 | 교체 |
|---------------|------|
| OAuth2 인가 요청(state, nonce) 저장소 | `CookieOAuth2AuthorizationRequestRepository` — JSON → Base64URL + HMAC-SHA256 서명 쿠키, 10분 만료 |
| CSRF 토큰 저장소 | `CookieCsrfTokenRepository` (`csrf.spa()`, 운영은 쿠키 이름만 `__Host-XSRF-TOKEN`) |
| 리다이렉트 flash 속성 | 서버 렌더링 화면이 쓰던 `CookieFlashMapManager`. 화면을 지우며 함께 지웠다(지금은 flash 를 쓰지 않는다) |

CSRF 쿠키 전환 후에는 JWT 필터가 인증을 채운 매 요청마다 기본 `CsrfAuthenticationStrategy`가 `XSRF-TOKEN` 쿠키를 삭제해, JSON 응답 뒤의 폼 POST가 403이 되는 회귀가 있었습니다. 세션이 없어 토큰 고정(fixation) 방어가 의미 없으므로 `NullAuthenticatedSessionStrategy`로 교체했고, `SecurityConfigCsrfCookieTest`로 재발을 막고 있습니다. 두 문제의 진단 과정은 [트러블슈팅](troubleshooting.md)에 있습니다.

## 3. 인증 API와 CSRF

계약은 [`api/openapi.yaml`](../api/openapi.yaml)(태그 `auth`)이고, 구현은 생성된 `AuthApi`를 구현한 `auth/api/AuthApiController`입니다. 오류 본문은 다른 API와 같은 `Problem`(RFC 9457 + `code`)입니다.

| 엔드포인트 | 성공 | 실패 `code` |
|-----------|------|-------------|
| `GET /api/auth/csrf` | 204, 쿠키가 없으면 CSRF 쿠키(운영 `__Host-XSRF-TOKEN`, 로컬 `XSRF-TOKEN`) 설정 | — |
| `POST /api/auth/login` | 200 현재 사용자 + 토큰 쿠키 | 400 `VALIDATION_FAILED`, 401 `INVALID_CREDENTIALS`, 403 `ACCOUNT_PENDING`·`ACCOUNT_SUSPENDED`, 415, 429 `RATE_LIMITED`, 500(인증 처리 중 서버 장애) |
| `POST /api/auth/signup` | 201 `{username, status: PENDING}` | 400 `VALIDATION_FAILED`(필드별 `errors`, 만 14세 확인 `ageConfirmed` 포함), 409 `USERNAME_TAKEN`, 415, 429 `RATE_LIMITED` |
| `POST /api/auth/social-signup` | 201 `{status: PENDING}`, `SOCIAL_SIGNUP` 쿠키 삭제 | 400 `SOCIAL_SIGNUP_EXPIRED`·`VALIDATION_FAILED`(`ageConfirmed`), 403 `CSRF_INVALID`, 409 `SOCIAL_ACCOUNT_EXISTS`, 415 |
| `POST /api/me/withdrawal` | 204, 계정·감상 기록·리프레시 토큰 파기, 인증 쿠키 삭제 | 400 `VALIDATION_FAILED`(`password`·`confirmation`), 401 `UNAUTHENTICATED`, 403 `CSRF_INVALID`, 409 `CANNOT_WITHDRAW_ADMIN`, 415 |
| `POST /api/auth/refresh` | 204 + 새 토큰 쿠키 | 401 `REFRESH_INVALID`·`REFRESH_EXPIRED`(죽은 `REFRESH_TOKEN` 쿠키도 지움), 429 `RATE_LIMITED` |
| `POST /api/auth/logout` | 204, 그 로그인(family)의 리프레시 토큰 폐기, 쿠키 삭제 | — |
| `GET /api/me` | 200 `{id, username, nickname, role, provider}` | 401 `UNAUTHENTICATED` |
| `PATCH /api/me/nickname`(태그 `my-page`) | 200 바뀐 현재 사용자. 토큰은 다시 발급하지 않음 | 400 `VALIDATION_FAILED`, 401 `UNAUTHENTICATED`, 403 `CSRF_INVALID`, 409 `NICKNAME_TAKEN`, 415 |
| `GET /api/admin/users?status=`(태그 `admin`) | 200 회원 목록 | 400 `INVALID_PARAMETER`, 401 `UNAUTHENTICATED`, 403 `FORBIDDEN` |
| `POST /api/admin/users/{id}/approve`·`suspend`·`restore`(태그 `admin`) | 200 바뀐 회원. `suspend`(이용 정지)는 그 회원의 리프레시 토큰을 모두 폐기하고 데이터는 지우지 않음 | 400 `INVALID_PARAMETER`, 401 `UNAUTHENTICATED`, 403 `FORBIDDEN`·`CSRF_INVALID`, 404 `USER_NOT_FOUND`, 409 `INVALID_STATUS_TRANSITION`·`CANNOT_SUSPEND_SELF`(`suspend`만) |

- 회원가입 검증 규칙은 `SignupForm` 한곳에만 있습니다. API는 그 규칙·메시지를 쓰고, 스펙의 `SignupRequest`에는 필수 여부만 두고 길이·패턴은 설명으로만 적었습니다(생성된 모델의 Bean Validation 이 먼저 실패해 검증기 기본 문구·영어 메시지가 나가지 않게). 필수 필드가 빠져 생성 모델 검증이 실패해도 오류 목록은 `SignupForm` 규칙으로 다시 만듭니다. 그래서 `errors[].message`는 요청 언어와 관계없이 한국어 고정 문구이고, `code`는 제약 이름(`NotBlank`, `Size`, `Pattern`, `Utf8MaxBytes`, 만 14세 확인의 `NotNull`·`AssertTrue`) 또는 `mismatch`(비밀번호 확인 불일치)입니다. 만 14세 확인(`ageConfirmed`)은 서버가 검증만 하고 저장하지 않습니다. 로그인 API의 빈 값도 같은 방식으로 `NotBlank`와 고정 문구입니다.
- 비밀번호는 글자 수(8~72자)와 함께 UTF-8 72바이트 이내여야 합니다(`@Utf8MaxBytes`). BCrypt 는 72바이트를 넘는 값을 해시하지 못하므로, 한글이 많은 비밀번호는 72자보다 먼저 걸립니다. API 는 필드 오류(400)로 돌려줍니다. 로그인할 때는 BCrypt 가 앞 72바이트만 비교하므로 길이로 실패하지 않습니다.
- 아이디 중복은 먼저 조회로 거르고, 동시 가입으로 조회를 함께 통과한 경우는 저장 시 유니크 제약(`uk_users_username`) 위반을 같은 "아이디 중복"(화면은 필드 오류, API 는 409 `USERNAME_TAKEN`)으로 바꿉니다. 기본 닉네임은 일반·소셜 가입 모두 `관객_48213`처럼 아이디와 무관한 자동 닉네임(`관객_` + 무작위 숫자 5자리)이고, 이미 쓰는 값이면 다시 뽑습니다(`NewUserSaver`). 닉네임은 가입 후 마이페이지에서 바꿀 수 있습니다. 닉네임 확인과 저장 사이에 다른 가입이 같은 닉네임을 먼저 저장하면(`uk_users_nickname` 위반) 새로 뽑아 한 번 더 저장합니다. 그래서 가입 저장은 시도마다 별도 트랜잭션입니다(제약 위반으로 실패한 트랜잭션은 롤백 전용).
- 기록 작성자처럼 다른 사람에게 보이는 이름은 `User#getPublicNickname()`입니다. 닉네임을 따로 정하지 않은 사용자는 `관객`으로 보입니다. 헤더·`GET /api/me`·마이페이지·관리자 화면처럼 본인과 관리자가 보는 곳은 `User#getDisplayNickname()`을 씁니다.
- 사용자 조회 중 DB 장애 같은 서버 쪽 오류(`InternalAuthenticationServiceException`)는 401 이 아니라 500 `INTERNAL_ERROR`입니다.
- `GET /api/me`는 액세스 토큰 클레임이 아니라 DB의 현재 값을 줍니다. 닉네임을 바꾼 직후에도 맞고, 토큰의 사용자가 없거나 `ACTIVE`가 아니면 401입니다. 이 확인은 `ActiveUsers` 한곳에 있고 기록·마이페이지·관리자 API 가 함께 씁니다(공개 기록 조회는 401 대신 비로그인으로 봅니다).
- 관리자 API(`/api/admin/**`)는 `SecurityConfig`가 토큰의 역할을 먼저 거르고, 서비스가 DB 의 역할을 다시 확인합니다. 응답에는 비밀번호 해시와 `providerId` 필드를 싣지 않습니다. 실명(이름)은 받지 않으므로 응답에도 없습니다. 다만 소셜 회원의 `username`은 제공자 이름과 소셜 계정 번호로 만든 값(`UserService.socialSignup`)이라 그 번호가 들어 있습니다. 관리자 화면은 소셜 회원의 아이디를 보이지 않고 "구글 로그인"·"네이버 로그인"으로 적습니다. 닉네임이 없어 `nickname`이 `username`과 같은 소셜 회원도 "닉네임 없음"으로 보입니다.
- JSON 로그인 요청에 이전 `REFRESH_TOKEN`이 실려 오면 새 쌍을 발급하기 전에 폐기합니다.
- 로그아웃 대체 경로(`POST /auth/logout`): SPA 는 `POST /api/auth/logout`이 거듭 실패할 때만 이 경로를 fetch 로 부릅니다(CSRF 는 쿠키 원문을 헤더로, 302 를 따라가지 않음). 인증 쿠키 3개를 지우고 `redirect:/`로 302 를 줍니다. 이 경로에는 리프레시 쿠키(`Path=/api/auth`)가 실리지 않으므로, 액세스 토큰 쿠키(`Path=/`)의 `sid` 클레임으로 그 로그인의 리프레시 토큰을 서버에서 폐기합니다. 액세스 토큰이 만료됐어도 서명이 유효하고 만료된 지 리프레시 토큰 수명(14일) 이내면 받습니다(폐기에만 쓰고 인증에는 쓰지 않음). 폐기는 그 family 의 토큰 중 액세스 토큰의 사용자와 같은 사용자의 것만 합니다. `sid`가 없는 예전 액세스 토큰은 폐기하지 못하고 쿠키만 지웁니다. 폐기가 실패해도(DB 장애 등) 경고 로그만 남기고 쿠키 삭제와 이동은 합니다. `AuthApiIntegrationTest`가 이 경로 뒤 재발급이 401 인지, `ServerErrorResponseTest`가 실제 컨테이너에서 302 인지 확인합니다. 서버 렌더링 화면의 로그아웃 폼과 `/js/logout.js`는 화면과 함께 지웠습니다.
- 예전 `POST /auth/token/refresh`는 없앴습니다. 리프레시 쿠키가 그 경로로 더 이상 전송되지 않습니다.

**CSRF**

`csrf.spa()`(Spring Security 7)를 씁니다. 저장소는 `CookieCsrfTokenRepository.withHttpOnlyFalse()`이고 쿠키 이름만 환경에 따라 다릅니다(`SecurityConfig.csrfTokenRepository`, 아래 쿠키 이름 전환). 요청 핸들러는 `spa()` 그대로입니다.

- SPA: CSRF 쿠키 값을 그대로 `X-XSRF-TOKEN` 헤더에 넣습니다(평문 비교). `__Host-XSRF-TOKEN`이 있으면 그것을, 없으면 `XSRF-TOKEN`을 읽습니다(운영은 앞의 것, 로컬 http 는 뒤의 것).
- 폼 파라미터 `_csrf`는 XOR 마스킹 값만 받습니다(쿠키 원문을 넣으면 403). 이 값을 그리던 서버 렌더링 폼은 지웠으므로 지금 쓰는 곳은 없습니다.

토큰은 매 요청 불러오고, 쿠키가 없으면 그 응답에 새로 설정합니다. SPA는 시작할 때 `GET /api/auth/csrf`로 쿠키를 확보합니다. 로그인 CSRF를 막기 위해 로그인·회원가입·토큰 재발급·로그아웃 API도 CSRF 검사 대상입니다. `NullAuthenticatedSessionStrategy`는 그대로 둡니다(인증된 요청마다 토큰이 바뀌지 않게).

**CSRF 쿠키 이름 전환(두 단계, 완료)**

Secure 쿠키를 쓰는 환경(운영)의 CSRF 쿠키 이름을 `__Host-XSRF-TOKEN`(Secure, `Path=/`, Domain 없음, HttpOnly 아님)으로 바꿨습니다. 접두사가 붙은 쿠키는 브라우저가 이 속성일 때만 받으므로, 같은 site 의 다른 서브도메인이나 http 응답이 같은 이름의 쿠키를 심을 수 없습니다. 배포 시점에 열려 있던 예전 번들 탭이 깨지지 않도록 두 단계로 나눴습니다.

| 단계 | 서버 | SPA |
|------|------|-----|
| 1단계 | 그대로 `XSRF-TOKEN` | `__Host-XSRF-TOKEN`을 먼저, 없으면 `XSRF-TOKEN`을 읽음 |
| 2단계(지금) | 운영은 `__Host-XSRF-TOKEN`으로 발급. 예전 `XSRF-TOKEN` 쿠키는 지우기만 하고 값은 쓰지 않음(항상 서버가 새로 만든 값을 저장) | 그대로. 403 `CSRF_INVALID`면 토큰을 다시 받아 한 번 다시 보냄(기존 동작) |

| 환경 | 쿠키 |
|------|------|
| Secure 쿠키를 쓰는 환경(`app.cookie.secure=true`, 운영) | `__Host-XSRF-TOKEN` (Secure, `Path=/`, Domain 없음, HttpOnly 아님) |
| 로컬 http(`app.cookie.secure=false`, 테스트 포함) | `XSRF-TOKEN` (`Path=/`, HttpOnly 아님), `csrf.spa()`의 저장소 그대로 |

- 운영 저장소는 Secure 를 고정합니다. 프록시 뒤에서 `request.isSecure()`가 false 여도 접두사 쿠키가 버려지지 않게 하려는 것입니다.
- 운영 저장소는 예전 이름 쿠키를 읽지 않습니다. 예전 쿠키만 가진 요청은 쿠키가 없는 요청과 같아서, 서버가 새 토큰을 만들어 `__Host-XSRF-TOKEN`으로 설정하고 상태 변경 요청이면 403 입니다.
- 예전 `XSRF-TOKEN` 쿠키가 실려 오면 `LegacyCsrfCookieRemovalFilter`(CSRF 필터 앞, 운영에서만 등록)가 같은 응답에서 `Path=/`, `Max-Age=0`으로 지웁니다. 403 응답에서도 지웁니다. 로컬 http 에서는 그 이름이 지금 쓰는 쿠키이므로 등록하지 않습니다.
- 로컬 http 를 나누는 이유: Chrome·Firefox 는 `http://localhost`의 Secure 쿠키를 받지만 Safari 는 받지 않습니다.
- 2단계 배포 직후 영향: 배포 뒤 첫 응답(어떤 요청이든)이 예전 쿠키를 지우고 새 쿠키를 주므로, SPA 는 보통 첫 상태 변경 요청 전에 이미 새 쿠키를 갖습니다. 배포 전 응답의 토큰으로 곧바로 보낸 상태 변경 요청은 한 번 403 `CSRF_INVALID`이고, SPA 는 위 재시도로 회복합니다(로그인 상태는 그대로). 배포 전에 열어 둔 서버 렌더링 화면의 폼 제출은 한 번 403 이 될 수 있습니다(새로고침하면 됩니다).
- `SecurityConfigHostCsrfCookieTest`가 운영 설정의 쿠키 이름·속성, 예전 쿠키 삭제, 예전 값 거절, 새 이름 통과를 확인합니다.

**오류 응답 경계**

화면이 모두 SPA 라 Spring 이 내는 오류는 경로·`Accept`와 관계없이 `Problem` JSON 입니다. 본문은 고정 문구이고 예외 메시지·스택은 싣지 않습니다(Whitelabel 오류 페이지 대신 `ProblemErrorController`가 `/error`를 맡습니다).

| 상황 | `/api/**` | `/api` 밖(로그아웃 대체 경로 등) |
|------|-----------|------------------|
| 미인증 | 401 `Problem` `UNAUTHENTICATED` (`Accept`와 무관, 리다이렉트 없음) | 로그인이 필요한 경로가 없다(아래 "없는 경로") |
| 접근 거부 | 403 `Problem` `FORBIDDEN` | 같음 |
| CSRF 실패 | 403 `Problem` `CSRF_INVALID` | 같음(SPA 가 토큰을 다시 받아 한 번 더 보낸다) |
| 없는 경로 | 비로그인 401 `UNAUTHENTICATED`(API 는 기본이 로그인 필요), 로그인하면 404 `NOT_FOUND` | 로그인 여부와 관계없이 404 `NOT_FOUND`(nginx 가 SPA 404 화면으로 바꾼다). 예전 화면 경로·예전 폼 POST 포함 |
| 받지 않는 메서드 | 405 `METHOD_NOT_ALLOWED`(`Allow` 헤더) | 같음 |
| `Accept`로 줄 형식 없음 / `Content-Type` 미지원 | 406 `NOT_ACCEPTABLE` / 415 `UNSUPPORTED_MEDIA_TYPE` `Problem` | 같음 |
| 레이트리밋 초과(nginx) | 429 `Problem` `RATE_LIMITED`(인증 API 세 경로) | nginx 기본 응답 |

`SecurityConfig`는 `/api/**`를 기본으로 로그인 필요(공개 조회와 인증 API 만 따로 열고, `/api/admin/**`는 관리자)로 두고, `/api` 밖은 모두 엽니다(`anyRequest().permitAll()`). `/api` 밖에는 로그아웃 대체 경로(CSRF 검사)와 `/error`, 그리고 앞단 필터가 처리하는 OAuth2 시작·콜백, 관리 포트의 actuator 말고는 처리기가 없어 열어도 404 이고, 로그인 화면으로 302 를 보내지 않으므로 nginx 가 SPA 404 화면을 보일 수 있습니다. `/api` 밖에 처리기를 새로 두면 `NonApiMappingsTest`가 실패하므로 그때 공개 여부를 정합니다.

경로 분기는 `RestAuthenticationEntryPoint`와 `ApiAccessDeniedHandler` 안에서 합니다. `exceptionHandling().accessDeniedHandler(...)`로 등록해야 `CsrfFilter`도 같은 핸들러를 씁니다. `defaultAccessDeniedHandlerFor`는 매핑이 하나뿐이면 경로와 관계없이 모든 요청에 적용되므로 쓰지 않습니다. 이 연결은 `AuthApiIntegrationTest`가 고정합니다.

테스트에서 CSRF 쿠키를 다루는 규칙(`csrf()` 후처리기와 컨텍스트 격리)은 [테스트](testing.md)에 있습니다.

**레이트리밋(nginx)**

`POST /api/auth/login`, `POST /api/auth/signup`, `POST /api/auth/social-signup`, `POST /api/me/withdrawal`(회원 탈퇴의 비밀번호 확인)은 `auth_post` 존(IP당 5r/m, burst 5, 합산)을 씁니다. `POST /api/auth/refresh`는 별도 `auth_refresh_session` 존(30r/m, burst 10)인데, 리프레시 쿠키(`REFRESH_TOKEN`, 값이 비지 않은 것)가 실린 POST 만 셉니다(`map "$request_method:$http_cookie"`, 쿠키 이름은 대소문자 구분 없이, 이름·`=`·값 사이의 공백 허용). 비로그인 방문자는 SPA 화면을 열 때 쿠키 없이 재발급을 한 번 시도해 401 을 받는데, 이것까지 세면 같은 IP 뒤의 로그인 사용자의 재발급이 429 가 되기 때문입니다(쿠키 없는 재발급은 서버가 DB 를 보지 않고 401). 키를 바꾸면서 존 이름도 바꿨습니다(예전 `auth_refresh`). `$cookie_` 변수는 이름 대소문자를 구분하지 않을 수 있어 다른 대소문자의 빈 쿠키를 앞에 두면 판단이 흐려지므로 Cookie 헤더 원문을 정규식으로 봅니다. 웹 스모크가 쿠키 없음 14회 → 429 없음, 있음 14회 → 429, 빈 값·공백뿐인 값·이름이 다른 쿠키는 세지 않음, 대소문자가 섞인 쿠키·소문자 이름·`=` 앞뒤에 공백이 있는 쿠키도 센다는 것을 확인합니다. 어떤 요청을 세는지만 넓히는 변경(공백 허용 등)은 키 변수와 값이 같아 존 이름을 그대로 둡니다. 이 API 경로들의 429 는 nginx 가 `error_page 429 @api_rate_limited`로 `Problem` JSON(`code=RATE_LIMITED`)을 돌려줍니다. 본문의 `instance`는 요청 URI 를 그대로 넣지 않고 `map`으로 정한 값만 씁니다. 폼 로그인 경로(`POST /login`)를 없앴으므로 그 경로의 제한도 없앴고, `auth_post` 존의 이름과 키는 그대로입니다(키가 바뀐 존을 같은 이름으로 두면 reload 가 거부됩니다). CI의 웹 스모크 테스트(`scripts/ci/web-smoke.sh`)가 두 존의 429와 응답 형식을 확인합니다.

## 4. SPA 로그인·회원가입 화면

nginx 는 `GET /auth/login`, `GET /auth/signup` 두 경로만 정확히 맞춰(`location =`) SPA `index.html`을 주고, 그 밖의 `/auth/*`(로그아웃 대체 경로 `POST /auth/logout` 등)는 Spring 으로 보냅니다. 끝에 `/`가 붙은 주소는 쿼리를 살려 정규 경로로 301, 예전 폼이 보내는 `POST /auth/login`·`/auth/signup`은 같은 화면으로 303(GET) 입니다. Spring 의 `/auth/login`·`/auth/signup`은 열어 둔 채(permitAll) 화면이 없어 404 입니다(로컬처럼 nginx 없이 Spring 까지 와도 리다이렉트가 같은 경로로 돌지 않게).

**fetch 래퍼(`frontend/src/api/http.ts`의 `customFetch`)**

- 같은 출처로 가는 상태 변경 요청(POST·PUT·PATCH·DELETE)에만 CSRF 쿠키(`__Host-XSRF-TOKEN`, 없으면 `XSRF-TOKEN`) 값을 그대로 `X-XSRF-TOKEN` 헤더에 넣습니다. 쿠키가 없으면 먼저 `GET /api/auth/csrf`로 받습니다(동시에 여러 요청이 와도 한 번). 403 `CSRF_INVALID`면 토큰을 다시 받아 한 번만 다시 보냅니다. 두 이름의 쿠키가 모두 있고 값이 다르면(롤백 등으로 서버가 쓰지 않는 쪽이 남은 경우) 다시 보낼 때는 방금 거절된 값이 아닌 쪽을 씁니다.
- 401 이면 `POST /api/auth/refresh`를 한 번 시도하고, 성공하면 원 요청을 한 번만 다시 보냅니다. 재발급은 탭 안에서 진행 중인 Promise 를 공유하고(single-flight), `navigator.locks`가 있으면 탭 사이에서도 락으로 직렬화합니다. 락을 얻은 뒤 다른 탭이 이미 재발급했으면(`localStorage`의 `auth:lastRefreshAt`) 재발급 없이 다시 보내기만 합니다. 같은 리프레시 토큰을 두 번 내면 서버가 탈취로 보고 그 로그인의 토큰을 모두 폐기하기 때문입니다. 재발급을 기다리는 것은 10초, 락 대기는 15초까지이고, 시간이 지나면 그 요청은 실패(로그인 상태 유지)로 봅니다. 재발급 요청 자체는 10초에 끊지 않습니다. 서버가 재발급을 마친 뒤 끊으면 브라우저가 새 쿠키를 받지 못하고, 다음 재발급에서 이미 쓴 토큰을 다시 내 그 로그인이 폐기되기 때문입니다. 그래서 재발급은 응답이 올 때까지 락과 진행 중인 Promise 를 유지하고, 그동안 온 401 은 같은 재발급에 합류하며, 늦게 온 응답의 새 쿠키로 재발급을 마칩니다. 응답이 끝내 오지 않을 때 락을 계속 쥐지 않도록 재발급 요청(그 안의 CSRF 쿠키 확보·재시도 포함)은 120초에 끊습니다(운영은 nginx 의 upstream 응답 대기 기본 60초가 먼저 끝납니다). `AbortSignal.timeout`이 없는 브라우저(Safari 16 미만)에서는 `AbortController`와 타이머로 같은 제한을 만듭니다.
- 한계: 응답이 브라우저에 닿지 못하는 경우(서버가 재발급을 마친 뒤 연결이 끊김, 재발급 중 탭을 닫거나 다른 페이지로 이동, 120초 상한)는 클라이언트만으로 막을 수 없습니다. 이때는 다음 재발급에서 그 로그인이 끊기고 다시 로그인하면 됩니다. 서버 쪽 유예(직전 토큰 재사용 허용)는 두지 않기로 했습니다([SPA 전환 결정](spa-migration/README.md) Q1).
- 한계: Web Locks 를 지원하지 않는 브라우저에서는 탭 안의 single-flight 만 합니다. 두 탭이 거의 동시에 재발급하면 서버가 재사용으로 보고 그 로그인을 끊을 수 있습니다(다시 로그인하면 됩니다). 이번에는 다른 수단으로 보완하지 않았습니다.
- 재발급이 401(`REFRESH_INVALID`·`REFRESH_EXPIRED`)이면 비로그인으로 확정하고 `/api/me` 쿼리 캐시를 `null`로 바꿉니다. 재발급이 429·5xx·네트워크 오류면 로그인 상태를 바꾸지 않고 그 오류를 냅니다. 인증 API 자체(`csrf`, `login`, `signup`, `refresh`, `logout`)의 401 은 재발급하지 않습니다(루프 없음).
- nginx 의 429 Problem 과 Problem 이 아닌 응답(HTML 502 등)은 `ApiError`의 `status`와 (있으면) `problem.code`로 구분합니다.

**로그인 상태와 헤더**

`GET /api/me`를 react-query 로 앱 시작 때 한 번 확인합니다. 로그인 상태이거나 확인이 실패했으면 창 포커스 때(1분 지난 뒤) 다시 확인하고, 비로그인으로 확정됐으면 포커스 때 다시 확인하지 않습니다(비로그인 확인은 매번 재발급 요청까지 가므로). 비로그인 화면 한 번 로드의 인증 요청은 `GET /api/me`, (쿠키가 없을 때) `GET /api/auth/csrf`, `POST /api/auth/refresh` 세 건입니다(개발 서버의 React StrictMode 에서는 `/api/me`가 한 번 더 나갑니다).

헤더는 로그인하면 닉네임·마이페이지·관리자 페이지(ADMIN)·로그아웃을, 비로그인이면 로그인 링크(지금 SPA 화면을 `next`로)를 보입니다. 확인이 실패하면(429·5xx) 상태를 모르므로 둘 다 두지 않습니다. 로그아웃 요청(API 와 대체 경로 모두)은 토큰 재발급과 순서를 맞춥니다. 탭 안에서 진행 중인 재발급이 끝나기를, 그다음 재발급과 같은 Web Lock 을 5초 안에서 기다렸다가 락 안에서 보냅니다. 시간 안에 못 잡거나 Web Locks 가 없으면 그대로 보내고, 보낸 시각을 `localStorage`(`auth:logoutAt`)에 남깁니다. 이 탭이나 다른 탭의 재발급이 그 시각 뒤에 끝나면(재발급 응답이 지운 쿠키를 다시 설정했으므로) 재발급한 탭이 로그아웃을 한 번 더 보내고 비로그인으로 끝냅니다. 이 판단에는 재발급을 시작한 뒤이면서 지금보다 앞선, 재발급 상한(120초)+30초 안의 기록만 씁니다(기기 시계가 바뀐 뒤 남은 기록 때문에 로그아웃이 되풀이되지 않게). 로그인에 성공하면 기록을 지웁니다. 로그아웃 요청 한 번은 30초에 끊고 실패로 봅니다(아래 실패 처리·대체 경로로). 로그아웃은 `POST /api/auth/logout`이 성공해야 캐시를 비우고 `/`로 전체 이동하고, 실패하면 오류를 알리고 로그인 상태를 그대로 둡니다(쿠키가 남은 채 로그아웃된 척하지 않습니다). 두 번째 실패부터는 서버 렌더링 화면의 대체 경로 `POST /auth/logout`을 fetch 로(CSRF 는 헤더) 불러 쿠키를 지우고 이동합니다. 폼 제출로는 할 수 없습니다: 폼의 `_csrf`는 XOR 마스킹 값만 받는데 SPA 는 쿠키 원문만 갖고 있습니다. 이 경로에는 리프레시 쿠키(`Path=/api/auth`)가 실리지 않지만, 서버가 액세스 토큰의 `sid`로 그 로그인의 리프레시 토큰을 폐기합니다(3장, logout.js 대체 경로와 같음). 그것도 실패하면 새로고침 후 다시 시도하라고 안내합니다.

로그아웃하면 이 브라우저에 남은 감상평 임시 저장(`localStorage`의 `movierecord:record-draft:*`)을 모두 지웁니다.

**로그인이 필요한 SPA 화면**

`/records/new`, `/records/{id}/edit`와 `/records?filter=mine`은 비로그인이면 지금 주소(쿼리 포함)를 `next`로 붙여 로그인 화면으로 보냅니다. 작성·수정 화면은 로그인 확인이 실패하면(429·5xx·네트워크) 로그인 화면으로 보내지 않고 다시 시도하게 합니다. 폼을 연 뒤 로그인이 만료되면 화면을 옮기지 않고 임시 저장을 남긴 채 로그인 링크를 보이며, 돌아오면 이어 쓸지 묻습니다. 소셜 로그인은 `next`를 쓰지 않아 `/records`로 돌아오므로, 작성 화면을 다시 열면 이어 쓸 수 있습니다.

마이페이지(`/my-page`, `/my-page/records`, `/my-page/profile`)도 같은 규칙입니다. 작성·수정 화면과 함께 `RequireUser`(`frontend/src/auth/RequireUser.tsx`)를 씁니다. 통계와 내 기록은 보는 중에 로그인이 만료돼도 로그인 화면으로 보내고, 내 정보 수정은 화면을 옮기지 않고 새 탭으로 여는 로그인 링크를 보입니다(임시 저장이 없으므로 입력을 잃지 않게). 만료된 사이 다른 탭에서 다른 사용자가 로그인했으면 저장 요청을 보내지 않습니다(`confirmSameUser`, 감상평 저장과 같음). 닉네임을 바꾸면 응답으로 `GET /api/me` 캐시를 바꿔 헤더에 바로 반영합니다.

관리자 회원 관리(`/admin/members`)도 `RequireUser`를 씁니다. 로그인했지만 관리자가 아니면(`GET /api/me`의 `role`) 회원 API 를 부르지 않고 "관리자만 볼 수 있는 화면" 안내를 `noindex`로 보입니다. 목록이나 처리가 403 `FORBIDDEN`이면(그사이 역할이 바뀜) 같은 안내로 바꾸고 로그인 상태를 다시 확인합니다. 화면의 판단은 편의일 뿐이고 권한은 서버가 정합니다. 보는 중에 로그인이 만료되면 화면을 옮기지 않고 로그인 링크를 보이며, 만료된 사이 다른 사용자가 로그인했으면 승인·이용 정지·복구 요청을 보내지 않습니다(`confirmSameUser`). 회원 목록은 쿼리 키에 관리자 id 를 넣고 화면을 떠나면 캐시에서 바로 지웁니다(`gcTime: 0`).


**화면**

- `/auth/login`: 성공하면 `next`나 `/records`로 전체 페이지 이동합니다(비로그인으로 받아 둔 SPA 캐시도 함께 비웁니다). `next`는 같은 오리진 경로만 받습니다: 원문을 검사하고(`//`, `/\`, 스킴, 공백·제어 문자 거절), URL 로 정리한(점 세그먼트 등) 결과를 다시 같은 규칙과 오리진으로 검사해 정리된 경로로 이동합니다. 로그인 화면 자신(`/auth`, `/auth/*`, `/login`, `/login/*`)과 오류 화면(`/error`, `/error/*`)은 `/records`로 바꿉니다. 이미 로그인돼 있으면(액세스 토큰 만료로 왔지만 재발급이 성공한 경우 등) 폼을 보이지 않고 바로 이동합니다. 오류 코드(`INVALID_CREDENTIALS`, `ACCOUNT_PENDING`, `ACCOUNT_SUSPENDED`, `RATE_LIMITED`)마다 정해진 문구를 보이고, 쿼리 `?disabled`, `?suspended`, `?oauthError`(소셜 로그인 취소·실패), `?signup=success`와 예전 값 `?error`, `?withdrawn`(이용 정지와 같은 문구)을 정해진 문구로 보입니다. 소셜 로그인은 `/oauth2/authorization/{google,naver}`로 가는 일반 링크입니다.
- 알림 방식: 폼 수준 안내·오류는 항상 마운트된 화면 밖 라이브 영역(`Announcer`, 오류는 `role="alert"`, 안내는 `role="status"`)이 읽습니다. 영역을 빈 채로 먼저 그리고 내용은 다음 틱에 넣어, 클라이언트 라우팅으로 막 들어온 화면의 쿼리 안내(가입 완료 등)도 읽힙니다. 보이는 안내는 역할 없이 그리고 포커스도 옮기지 않습니다(두 번 읽히지 않게). 필드 오류는 첫 오류 필드로 포커스를 옮기고, 입력란의 `aria-describedby`로 읽힙니다. 연속 제출(더블 클릭)은 요청 한 건만 보냅니다.
- `/auth/signup`: 이름 입력은 없고(닉네임은 자동), "만 14세 이상입니다" 체크박스가 있습니다. 클라이언트는 즉시 피드백용으로 같은 규칙(필수(Java `String.trim` 기준), 아이디 3~20자·`google_`/`naver_` 금지·줄 끝 문자 금지(Java `.`), 비밀번호 8~72자·72바이트, 확인 일치, 만 14세 확인)만 검사하고, 최종 판단은 서버 400 의 `errors[]`를 필드마다 보여 줍니다. 409 `USERNAME_TAKEN`은 아이디 필드 오류입니다. 가입하면 `/auth/login?signup=success`로 갑니다. 손으로 옮긴 규칙이 서버와 어긋나지 않게 같은 경계값 표를 `SignupFormBoundaryTest`(서버)와 `signupRules.test.ts`(프런트)에 둡니다. `?social`이면 소셜 첫 가입 확인(체크박스와 "가입 신청" 버튼만)입니다. 고지 문구·처리방침 링크 등 시안대로의 화면은 다음 프런트 작업에서 만듭니다.
