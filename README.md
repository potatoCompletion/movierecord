# MovieRecord

![CI](https://github.com/potatoCompletion/movierecord/actions/workflows/ci.yml/badge.svg?branch=master)

영화·TV 시리즈 감상 기록 웹 서비스입니다. TMDB·KOBIS·OMDb API로 홈 화면과 작품 상세를 구성하고, 통합 검색으로 찾은 작품에 별점·감정·몰입감·스토리·취향 일치도를 기록합니다. 화면은 모두 React SPA(nginx가 서빙)이고, Spring Boot는 JSON API와 소셜 로그인을 맡습니다. Thymeleaf 서버 렌더링 화면 15개를 화면 단위로 옮겼습니다(2026-12 완료).

영화를 좋아하는 개발자로서, 평소 이용하던 여러 영화 커뮤니티 사이트의 불편한 점은 덜고 각 사이트의 장점은 살려 '영화 애호가들이 사용하기 좋은' 영화 사이트를 만들고 싶었습니다.

> 개인 프로젝트 | **서비스: [mu-ra-bel.com](https://mu-ra-bel.com)**
> 데모 계정: `demo` / `demo`
> 데모 계정은 모든 방문자가 함께 쓰며, 기록 목록·상세는 비로그인으로도 공개됩니다.

![홈 화면](docs/images/home.png)

![Java](https://img.shields.io/badge/Java_21-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot_4.0.5-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring_Security-6DB33F?style=flat-square&logo=springsecurity&logoColor=white)
![JWT](https://img.shields.io/badge/JWT-000000?style=flat-square&logo=jsonwebtokens&logoColor=white)
![Spring Data JPA](https://img.shields.io/badge/Spring_Data_JPA-6DB33F?style=flat-square&logo=spring&logoColor=white)
![React](https://img.shields.io/badge/React_19-20232A?style=flat-square&logo=react&logoColor=61DAFB)
![React Router](https://img.shields.io/badge/React_Router_8-CA4245?style=flat-square&logo=reactrouter&logoColor=white)
![TanStack Query](https://img.shields.io/badge/TanStack_Query_5-FF4154?style=flat-square&logo=reactquery&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript_6-3178C6?style=flat-square&logo=typescript&logoColor=white)
![Vite](https://img.shields.io/badge/Vite_8-646CFF?style=flat-square&logo=vite&logoColor=white)
![OpenAPI](https://img.shields.io/badge/OpenAPI_3.0-6BA539?style=flat-square&logo=openapiinitiative&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL_8.4-4479A1?style=flat-square&logo=mysql&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-CC0200?style=flat-square&logo=flyway&logoColor=white)
![Redis](https://img.shields.io/badge/Redis_8.6-DC382D?style=flat-square&logo=redis&logoColor=white)
![Resilience4j](https://img.shields.io/badge/Resilience4j_2.4-121212?style=flat-square&logo=resilience4j&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-2496ED?style=flat-square&logo=docker&logoColor=white)
![Nginx](https://img.shields.io/badge/Nginx-009639?style=flat-square&logo=nginx&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle_9.4-02303A?style=flat-square&logo=gradle&logoColor=white)
![AWS](https://img.shields.io/badge/AWS_EC2-FF9900?style=flat-square&logo=amazonec2&logoColor=white)
![CloudWatch](https://img.shields.io/badge/CloudWatch-FF4F8B?style=flat-square&logo=amazoncloudwatch&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub_Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white)

## 핵심 설계 결정

각 결정의 대가(포기한 것)까지 상세 문서에 적어 두었습니다.

- **세션 없는 인증**: JWT 액세스 토큰과 서버에 보관하는 리프레시 토큰을 씁니다. 리프레시 토큰은 SHA-256 해시로 DB에 두고, 재발급할 때마다 이전 토큰을 폐기하고 재사용을 탐지해 탈취에 대응합니다. 동시 재발급 요청은 조건부 UPDATE 하나로 하나만 통과시킵니다. 대가: 이미 발급된 액세스 토큰은 서버가 회수할 수 없어 강제 탈퇴 후에도 최대 15분간 유효합니다. 액세스 토큰 TTL을 짧게 잡은 이유이고, 블랙리스트는 필요해질 때의 선택지로 남겼습니다. → [docs/auth.md](docs/auth.md#2-토큰-기반-stateless-인증--jwt-액세스-토큰--서버-보관-리프레시-토큰)
- **화면 중요도에 따른 장애 격리**: 외부 API를 Resilience4j로 감쌉니다. 핵심 콘텐츠는 503으로 명확히 실패시키고, 부가 영역(평점·예매 링크·스포트라이트 등)은 빈 결과로 대체해 화면은 그대로 렌더링합니다. 대가: 부가 정보가 빠진 화면이 나갈 수 있습니다. 예를 들어 OMDb 평점은 1s/2s 타임아웃 뒤 배지 없이 렌더합니다. → [docs/resilience.md](docs/resilience.md#중요도별-장애-대응-정책)
- **화면 단위 SPA 전환과 spec-first API**: 화면을 하나씩 React SPA로 옮기며 옮긴 경로만 nginx가 SPA로 서빙했고, 모두 옮긴 뒤 서버 렌더링 코드를 지웠습니다. API 계약은 [api/openapi.yaml](api/openapi.yaml)에 먼저 씁니다. 여기서 백엔드 인터페이스(openapi-generator)와 프런트 클라이언트(orval)를 생성하고, 계약 테스트로 응답이 스펙과 맞는지 확인합니다. → [docs/spa-migration/README.md](docs/spa-migration/README.md)
- **관측 데이터를 서버 외부로 분리**: 지표·로그·알람을 CloudWatch로 보내, 서버가 죽어도 마지막 상태가 남습니다. → [docs/monitoring.md](docs/monitoring.md)
- **포스터 이미지를 CDN에서 직접 서빙**: TMDB 이미지 경로만 저장하고, 브라우저가 TMDB CDN에서 직접 받습니다. → [docs/external-api.md](docs/external-api.md#4-이미지-서빙--tmdb-cdn-직접-참조)

## 주요 기능

상세 설명과 화면별 스크린샷은 [docs/features.md](docs/features.md)에 있습니다.

- **스포트라이트**: 매일 TMDB에서 무작위로 고른 영화를 OMDb 평점(IMDb·RT·Metacritic)으로 검증해 3편을 홈 히어로에 표시합니다. 매일 23:00에 다음 날 분을 미리 계산합니다.
- **박스오피스·곧 개봉해요**: KOBIS 전일 일별 순위에 TMDB 포스터를 매칭한 캐러셀과, 한국 개봉일 기준 D-Day(재개봉작 구분)를 보여 줍니다.
- **통합 검색과 작품 상세**: 영화·TV·인물을 한 번에 검색합니다. 작품 페이지에 TMDB·OMDb 평점 배지와 사용자 평균 별점을, 영화 상세에는 CGV·롯데시네마·메가박스 예매 링크를 표시합니다.
- **감상 기록과 마이페이지**: 별점, 한줄평, 몰입감, 스토리, 감정, 취향 일치도를 기록합니다. 마이페이지에서 기간별 기록 수·평균 별점·월별 그래프·감정 분포를 봅니다.
- **인증과 관리자**: 아이디·비밀번호 로그인과 회원가입(SPA 화면), Google·Naver OAuth2를 지원합니다. 관리자 승인제(PENDING → ACTIVE)이며, 강제 탈퇴하면 그 사용자의 리프레시 토큰을 일괄 폐기합니다.

![감상 기록 작성](docs/images/record-form.png)
![마이페이지](docs/images/mypage.png)

## 기술 스택

| 분류 | 기술 | 선택 이유 |
|------|------|---------|
| Backend | Java 21, Spring Boot 4.0.5, Spring Data JPA, Gradle 9.4 | Record·패턴 매칭으로 간결한 DTO·분기. 화면 없이 JSON API만 제공 |
| Frontend | React 19, React Router 8, TanStack Query 5, TypeScript 6, Vite 8, Vitest | 화면 단위로 옮겨 모든 화면을 SPA로 전환 완료(2026-12). 빌드 결과는 nginx 이미지에 넣어 별도 Node 서버 없이 서빙 |
| API 계약 | OpenAPI 3.0.3, openapi-generator 7.28(백엔드 인터페이스), orval 8(프런트 클라이언트), Redocly CLI(lint) | 스펙 하나에서 백엔드 인터페이스와 프런트 클라이언트를 함께 생성 |
| Security | Spring Security, jjwt 0.12.6, OAuth2 Client(Google·Naver) | JSON 로그인과 OAuth2를 한 필터 체인에서 처리. 세션 없는 stateless 인증, 리프레시 토큰은 DB 원장(SHA-256 해시) |
| Data | MySQL 8.4(운영) / H2(로컬·테스트), Flyway, Redis 8.6 | 스키마는 버전 관리되는 마이그레이션으로만 변경. Redis는 외부 API 결과의 TTL 캐시 전용 |
| Resilience | Resilience4j 2.4.0 | 외부 API 장애가 전체 서비스로 번지지 않도록 격리·차단 |
| Infra | AWS EC2(ARM64), Docker Compose, Nginx, GHCR, GitHub Actions | 컨테이너 단위 배포, 리버스 프록시로 TLS 종단과 앱 분리, 커밋 SHA 태그 이미지로 배포·롤백 |
| Observability | AWS CloudWatch + Spring Boot Actuator | 관측 데이터를 인스턴스 외부에 적재 |
| Test | JUnit 5, Testcontainers(MySQL 8.4), Vitest | H2로 재현되지 않는 MySQL 동작만 운영과 같은 버전의 컨테이너로 검증 |

## 시스템 아키텍처

AWS EC2 단일 인스턴스에서 Docker Compose로 nginx · Spring Boot · MySQL · Redis 네 컨테이너를 운영합니다. nginx 컨테이너는 SPA 정적 파일을 포함한 자체 web 이미지이고, 컨테이너 로그는 `awslogs` 드라이버로 CloudWatch Logs에 보냅니다. 구성 요소, ARM64 전환, 컨테이너 메모리 상한은 [docs/architecture.md](docs/architecture.md)에 있습니다.

| 요청 경로 | 처리 |
|-----------|------|
| 화면(`/`, `/search`, `/movie/*`, `/tv/*`, `/person/*`, `/records…`, `/my-page…`, `/admin/members`, `/auth/login`, `/auth/signup`) | nginx가 SPA(`index.html`) 서빙 |
| `/spa-assets/*` | nginx가 SPA 빌드 산출물 서빙(장기 캐시) |
| `/images/*` | nginx가 로고 이미지 서빙 |
| `/api/*` | Spring Boot JSON API (spec-first) |
| OAuth2 리다이렉트, `POST /auth/logout`(로그아웃 대체 경로) | Spring Boot |
| 그 밖의 경로 | Spring이 404를 주면 nginx가 SPA 404 화면으로 |

nginx는 IP 단위 요청 제한(일반·로그인/회원가입·토큰 재발급 구역)과 SPA 경로의 보안 헤더(CSP 등)를 맡습니다.

![서버 아키텍처](docs/images/architecture.svg)

> [스펙 JSON](docs/diagrams/server-architecture.json)을 Archify로 렌더링·검증한 다이어그램입니다. 확대·경로 추적이 되는 인터랙티브 버전은 [docs/diagrams/server-architecture.html](docs/diagrams/server-architecture.html)을 내려받아 브라우저로 열면 됩니다.

## 디렉터리 구조

```text
backend/    Spring Boot 애플리케이션 (Gradle, Dockerfile)
frontend/   React SPA와 운영 nginx(web) 이미지
api/        openapi.yaml — 백엔드·프런트가 공유하는 API 계약
nginx/      운영 nginx 설정(default.conf, snippets/), compose가 마운트
scripts/    deploy.sh(서버 배포)와 ci/(CI·CD 보조 스크립트)
docs/       설계·운영 문서, 다이어그램, 스크린샷
.github/    workflows/ci.yml, workflows/cd.yml
```

백엔드 패키지는 기능 단위(`auth`, `record`, `mypage`, `admin`, `spotlight`, `booking`, `tmdb`, `kobis`, `omdb` 등)로 나뉘며, 패키지별 역할은 [docs/architecture.md](docs/architecture.md)에 있습니다.

## 인증과 인가

- **로그인**: `POST /api/auth/login`(아이디·비밀번호, JSON)과 Google·Naver OAuth2를 씁니다. 폼 로그인은 없습니다.
- **토큰**: 액세스 토큰은 JWT(HS256)를 HttpOnly 쿠키 `ACCESS_TOKEN`(15분)으로, 리프레시 토큰은 HttpOnly 쿠키 `REFRESH_TOKEN`(14일, `Path=/api/auth`)으로 발급합니다. 리프레시 토큰은 SHA-256 해시로 DB `refresh_tokens`에 저장합니다. 재발급할 때마다 이전 토큰을 폐기하고, 이미 쓴 토큰이 다시 오면 같은 로그인 묶음(family) 전체를 폐기합니다.
- **CSRF**: Spring Security `csrf.spa()` 를 씁니다. SPA는 CSRF 쿠키(운영 `__Host-XSRF-TOKEN`, 로컬 http `XSRF-TOKEN`, [docs/auth.md 3장](docs/auth.md#3-인증-api와-csrf)) 값을 `X-XSRF-TOKEN` 헤더로 보냅니다. SPA는 `GET /api/auth/csrf`로 토큰을 받습니다.
- **권한**: `ROLE_USER`, `ROLE_ADMIN`. 홈·검색·작품·인물 상세와 기록 목록·상세는 공개입니다. 기록 작성·마이페이지·`/api/me`는 로그인이 필요하고, `/api/admin/**`는 관리자만 접근합니다.
- **가입 상태**: 가입(또는 첫 OAuth2 로그인) 시 `PENDING` → 관리자 승인 시 `ACTIVE` → 강제 탈퇴 시 `WITHDRAWN`(리프레시 토큰 일괄 폐기).

리프레시 토큰 재발급(`POST /api/auth/refresh`)은 다음과 같이 판정합니다. 만료된 토큰은 그 토큰만 폐기하고 401을 돌려주며, 그림에서는 생략했습니다.

```mermaid
sequenceDiagram
  participant B as Browser (SPA)
  participant S as TokenService
  participant D as MySQL refresh_tokens
  B->>S: POST /api/auth/refresh (REFRESH_TOKEN 쿠키)
  S->>D: token_hash 로 조회
  alt 이미 폐기된 토큰 (재사용)
    S->>D: UPDATE … WHERE family_id = ? AND revoked_at IS NULL
    S-->>B: 401 (쿠키 삭제)
  else 활성 토큰
    S->>D: UPDATE … WHERE token_hash = ? AND revoked_at IS NULL
    alt 0행 (동시 재발급에서 짐)
      S->>D: family 조건부 UPDATE (승자가 막 받은 토큰까지)
      S-->>B: 401 (쿠키 삭제)
    else 1행
      S->>D: 같은 family 로 새 토큰 INSERT
      S-->>B: 204 + 새 쿠키
    end
  end
```

실패 경로의 폐기는 401 응답과 함께 커밋되도록 이 두 예외로는 롤백하지 않습니다(`noRollbackFor`, [TokenService.java](backend/src/main/java/com/my/movierecord/auth/service/TokenService.java)). 설계 배경과 흐름은 [docs/auth.md](docs/auth.md)에 있습니다.

## 데이터베이스

스키마는 Flyway 마이그레이션(`backend/src/main/resources/db/migration/`)으로만 바뀌며, 모든 프로필에서 JPA는 `ddl-auto=validate`입니다.

| 테이블 | 내용 |
|--------|------|
| `users` | 계정(아이디·닉네임·OAuth2 제공자), 역할, 가입 상태 |
| `refresh_tokens` | 리프레시 토큰 해시, family, 만료·폐기 시각 |
| `content` | 작품(TMDB id + 미디어 타입)과 포스터 경로 |
| `watch_record`, `watch_record_emotion` | 감상 기록(제목·별점·평가 항목)과 기록별 감정 |
| `spotlight_history` | 날짜별 스포트라이트 선정 이력 |

| 프로필 | DB | 캐시 |
|--------|----|------|
| `local` | H2 파일 DB(`backend/data/`, MySQL 모드) | 인메모리 |
| `test` | H2 인메모리(MySQL 모드). 일부 테스트는 Testcontainers MySQL 8.4 | 인메모리 |
| `prod` | MySQL 8.4 | Redis(외부 API 결과 캐시, TTL 기반) |

캐시 이름과 TTL, 사전 워밍, 키 버저닝은 [docs/cache.md](docs/cache.md)에 있습니다.

## 문제 해결 사례

증상에서 원인, 수정, 재발을 막는 테스트까지 커밋으로 남긴 사례입니다.

### 1. MySQL에서 리프레시 토큰 family 폐기가 새 토큰을 놓칠 수 있던 문제

- **문제**: 재사용 탐지나 동시 재발급에서 진 요청은 같은 family의 토큰을 모두 폐기해야 합니다. 그런데 처음에는 "조회 후 엔티티별 폐기"였습니다. MySQL InnoDB의 기본 격리 수준(REPEATABLE READ)에서는 조회가 트랜잭션의 첫 읽기 스냅샷을 보므로, 그 뒤 다른 트랜잭션이 커밋한 토큰(동시 재발급의 승자가 막 받은 토큰)을 놓칠 수 있습니다. 테스트는 H2에서만 돌아 이 차이가 드러나지 않았습니다.
- **해결**: family·사용자 단위 폐기를 조건부 UPDATE 한 문장으로 바꿨습니다. UPDATE는 최신 커밋 기준으로 행을 고릅니다(InnoDB current read). ([RefreshTokenRepository.java](backend/src/main/java/com/my/movierecord/auth/repository/RefreshTokenRepository.java))
- **검증**: [RefreshTokenMySqlRevokeTest](backend/src/test/java/com/my/movierecord/auth/repository/RefreshTokenMySqlRevokeTest.java)가 Testcontainers로 `mysql:8.4`를 띄웁니다. 같은 트랜잭션 안에서 일반 조회는 나중에 커밋된 토큰을 보지 못하고(대조군) 조건부 UPDATE는 두 토큰을 모두 폐기하는지 함께 단언합니다. 동시 재발급 시나리오는 5회 반복합니다. Docker가 없으면 이 테스트가 건너뛰어지므로, CI에서는 [DockerAvailableInCiTest](backend/src/test/java/com/my/movierecord/support/DockerAvailableInCiTest.java)가 Docker를 쓸 수 없을 때 실패시킵니다. 같은 PR에서 판정에 쓰이지 않던 리프레시 토큰 Redis 캐시를 지웠습니다(PR #35).

### 2. OMDb 무응답 때 작품 상세가 약 16초 멈춘 장애 (운영)

- **문제**: OMDb가 응답하지 않자 상세 화면이 멈췄습니다. 서비스를 직접 사용하다가 발견했습니다. 기본 설정(연결 3s·읽기 5s, 타임아웃 포함 최대 3회 재시도)으로 약 3×5s + 백오프만큼 기다렸습니다.
- **원인**: 재시도해도 같은 시간만 더 기다리는 구조였고, 평점 배지는 부가 정보인데 화면 전체를 붙잡았습니다.
- **해결**: 연결 1s·읽기 2s, 타임아웃은 재시도하지 않고 5xx·429만 한 번 더 시도합니다. 스포트라이트는 OMDb 서킷이 닫혀 있지 않으면 외부 호출 없이 이력으로 폴백합니다. 평점은 바뀔 수 있어 캐시하지 않습니다.
- **검증**: 응답하지 않는 로컬 소켓으로 타임아웃을 확인하는 [OmdbConfigTimeoutTest](backend/src/test/java/com/my/movierecord/omdb/config/OmdbConfigTimeoutTest.java)와 [OmdbClientResilienceTest](backend/src/test/java/com/my/movierecord/omdb/client/OmdbClientResilienceTest.java). 원인 계산과 설정 표는 [docs/resilience.md](docs/resilience.md#omdb-평점--짧은-타임아웃-타임아웃은-재시도하지-않음)에 있습니다(PR #30).

### 3. 재발급 실패 경로의 토큰 폐기가 롤백되던 문제

- **문제**: 재사용 탐지·비활성 사용자·만료 경로에서 토큰을 폐기한 뒤 예외를 던지면, 그 예외 때문에 트랜잭션이 롤백돼 폐기도 함께 사라졌습니다.
- **해결**: 재발급 메서드가 두 인증 예외로는 롤백하지 않게 했습니다(`@Transactional(noRollbackFor = …)`). 새 토큰 발급은 예외가 없는 성공 경로에서만 하므로, 예외 경로에서 커밋되는 변경은 폐기뿐입니다.
- **검증**: 목이 아닌 실제 트랜잭션으로 폐기가 커밋되는지 보는 [TokenServiceRevocationIntegrationTest](backend/src/test/java/com/my/movierecord/auth/service/TokenServiceRevocationIntegrationTest.java)(PR #33).

그 밖의 사례(JSESSIONID 발급, 폼 POST 403, 음수 D-Day, 배포 직후 500 등)는 [docs/troubleshooting.md](docs/troubleshooting.md)에 증상·원인·해결 순으로 있습니다.

## 테스트와 CI/CD

백엔드 테스트는 외부 API·Redis 없이 H2와 목으로 돌아갑니다. 스키마도 테스트에서 Flyway로 만들어, 마이그레이션과 엔티티가 어긋나면 바로 드러납니다. 운영 MySQL에서만 드러나는 동작(리프레시 토큰 폐기와 격리 수준)은 Testcontainers로 `mysql:8.4`를 띄워 검증합니다. 이 테스트는 Docker가 없는 로컬에서는 건너뛰고, CI에서는 Docker를 쓸 수 없으면 빌드를 실패시킵니다. 단위 테스트, `@WebMvcTest`, `@DataJpaTest`, `@SpringBootTest` 통합 테스트, `api/openapi.yaml` 대비 응답을 검증하는 계약 테스트로 구성됩니다. 설계 결정이 실제로 지켜지는지(중요도별 장애 대응, 리프레시 토큰 one-time-use 동시성, CSRF 쿠키 회귀 등)도 테스트로 확인합니다. 계층별 구성은 [docs/testing.md](docs/testing.md)에 있습니다.

```bash
cd backend && ./gradlew test                                   # 백엔드 (Docker가 있으면 MySQL 컨테이너 테스트 포함)
cd frontend && npm run lint && npm run typecheck && npm test   # 프런트엔드 (npm ci 이후)
```

[CI](.github/workflows/ci.yml)는 master push·master 대상 PR마다 다음 job을 실행합니다.

| Job | 내용 |
|-----|------|
| `build` | 백엔드 테스트, bootJar, app Docker 이미지 빌드 |
| `frontend` | API 클라이언트 생성, lint, typecheck, Vitest, 빌드, web 이미지 빌드와 스모크 테스트(`scripts/ci/web-smoke.sh`) |
| `spec-lint` | `api/openapi.yaml` Redocly lint |
| `nginx-config` | 운영 nginx 설정 `nginx -t` 검사 |
| `compose-config` | docker compose 설정 검사, nginx 마운트 목록 일치 검사 |
| `deploy-scripts` | 배포 스크립트 `bash -n`·shellcheck, 이미지 빌드 계획 스크립트 테스트 |
| `mysql-backup` | MySQL 백업·복구 리허설 스크립트를 일회용 `mysql:8.4` 컨테이너로 왕복 검사(`scripts/ci/mysql-backup.test.sh`) |

master에서 CI가 성공하면 [CD](.github/workflows/cd.yml)가 이어서 실행됩니다.

1. app·web 이미지마다 입력 경로가 바뀌었거나 기존 이미지가 14일보다 오래됐으면 ARM64로 빌드합니다. 아니면 기존 이미지에 새 커밋 SHA 태그만 붙여 GHCR에 올립니다.
2. SSH로 서버에서 `scripts/deploy.sh`를 실행합니다(이미지 pull, nginx 설정 사전 검사, `docker compose up`).
3. 헬스 체크 URL로 스모크 확인을 합니다. 실패하면 이전 커밋 SHA를 지정해 CD를 수동 실행(`workflow_dispatch`)하는 방식으로 롤백합니다.

배포 설정, 강제 빌드, 롤백 절차는 [docs/deploy.md](docs/deploy.md)에 있습니다.

## 운영

- **로그**: 모든 컨테이너가 `awslogs` 드라이버로 CloudWatch Logs(`/movierecord/{app,mysql,nginx,redis}`)에 기록합니다.
- **지표·헬스 체크**: Spring Boot Actuator를 운영에서는 내부 관리 포트(9090)로 분리해 노출합니다. 지표·알람·대시보드 구성은 [docs/monitoring.md](docs/monitoring.md)에 있습니다.
- **자원 상한**: 컨테이너마다 `mem_limit`을 둡니다(app 900m, mysql 400m, redis 96m, nginx 64m). Redis는 64MB `allkeys-lru` 순수 캐시로 영속화하지 않습니다.

## 문서

상세 설계와 운영 기록은 `docs/`에 있습니다.

| 문서 | 내용 |
|------|------|
| [docs/features.md](docs/features.md) | 기능별 상세 설명과 스크린샷 |
| [docs/auth.md](docs/auth.md) | JSON 로그인·OAuth2, JWT + 리프레시 토큰 원장, CSRF, SPA 로그인 화면 |
| [docs/external-api.md](docs/external-api.md) | OMDb 평점, KOBIS + TMDB 포스터 합성, 한국 개봉일 D-Day, CDN 이미지 서빙 |
| [docs/resilience.md](docs/resilience.md) | Resilience4j 설정, 중요도별 장애 대응, 예외 분류, OMDb 지연 장애 |
| [docs/cache.md](docs/cache.md) | Redis 캐시 TTL, 사전 워밍, 캐시 키 버저닝 |
| [docs/architecture.md](docs/architecture.md) | 서버 구성, ARM64 전환, 메모리 상한, 패키지 구조 |
| [docs/testing.md](docs/testing.md) | 테스트 계층, 설계 결정 검증 테스트 |
| [docs/monitoring.md](docs/monitoring.md) | CloudWatch 지표·로그·헬스 체크·알람 |
| [docs/deploy.md](docs/deploy.md) | CI와 Docker 빌드, CD(자동 배포)와 롤백, Flyway 마이그레이션 |
| [docs/troubleshooting.md](docs/troubleshooting.md) | 개발·운영 중 겪은 문제와 해결, 설계 단계에서 막은 문제 |
| [docs/spa-migration/README.md](docs/spa-migration/README.md) | React SPA 전환 설계: API 인벤토리, 인증, OpenAPI 도구, 디자인 방향 (2026-12 완료) |
| [frontend/README.md](frontend/README.md) | React SPA 로컬 실행, API 코드 생성, web 이미지 빌드 |

## 로컬 실행

필요한 것: JDK 21, Node.js 22.22 이상(프런트엔드). MySQL·Redis는 필요 없습니다. Docker가 있으면 백엔드 테스트 중 MySQL 컨테이너 테스트도 함께 돕니다.

### 백엔드

`backend/` 디렉터리에 `.env.properties` 파일을 만들고(`.gitignore` 대상) 아래 키를 채웁니다. `local` 프로필이 `spring.config.import`로 이 파일을 읽으므로, 같은 값을 환경 변수로 넘겨도 됩니다.

```properties
TMDB_API_TOKEN=          # Bearer 접두사 없이 토큰만 (클라이언트가 붙임)
KOBIS_API_KEY=
OMDB_API_KEY=
GOOGLE_CLIENT_ID=
GOOGLE_CLIENT_SECRET=
NAVER_CLIENT_ID=
NAVER_CLIENT_SECRET=
```

JWT 서명 시크릿(`APP_JWT_SECRET`)은 `local` 프로필에 개발용 기본값이 있어 생략할 수 있습니다. 운영에서는 32바이트 이상 값을 반드시 주입해야 하며, 없으면 기동에 실패합니다.

```bash
cd backend
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun
```

`local` 프로필은 H2 파일 DB(`backend/data/`)와 인메모리 캐시를 씁니다. 스키마는 Flyway가 만들고, 관리자 계정은 `DataInitializer`가 생성합니다. Flyway 도입 이전에 만든 `backend/data/`가 있으면 기동이 실패하므로 먼저 지웁니다(`rm -rf backend/data`, 로컬 데이터가 모두 지워집니다).

| 항목 | 값 |
|------|---|
| API(Spring) | http://localhost:8080 (화면은 아래 프런트엔드 개발 서버 http://localhost:5173) |
| H2 콘솔 | http://localhost:8080/h2-console |
| JDBC URL | `jdbc:h2:file:./data/movierecord;AUTO_SERVER=TRUE;MODE=MySQL` |

### 프런트엔드

백엔드를 8080에서 실행한 상태에서:

```bash
cd frontend
npm ci
npm run dev
```

Vite 개발 서버(http://localhost:5173)가 `/api` 요청만 8080으로 프록시하고, 헤더·푸터 로고(`/images/*`)는 `frontend/public/`의 파일을 직접 줍니다. API 클라이언트는 `npm run dev`·`npm run build` 전에 `api/openapi.yaml`에서 자동 생성됩니다. 소셜 로그인 확인, web 이미지 빌드와 스모크 테스트는 [frontend/README.md](frontend/README.md)에 있습니다.

운영 배포와 스키마 마이그레이션 절차는 [docs/deploy.md](docs/deploy.md)에 있습니다.
