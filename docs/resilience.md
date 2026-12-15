# 장애 격리 — Resilience4j

> [← README](../README.md)

**설계 목표**

이 서비스는 홈 화면 하나를 그리는 데도 TMDB·KOBIS·OMDb 세 외부 API에 의존합니다. 특정 API가 느려지거나 죽었을 때 스레드가 묶여 전체 서비스가 함께 멈추는 상황(장애 전파)을 막는 것이 목표입니다. 설정값은 `application.properties`의 `resilience4j.*`에 있습니다.

## 4중 방어 데코레이터

모든 외부 API 호출 메서드를 Resilience4j 애너테이션으로 감쌌습니다. 실행 순서는 `Bulkhead → RateLimiter → CircuitBreaker → Retry`입니다. KOBIS는 호출량이 하루 한 번 수준이라 RateLimiter를 제외한 3중으로 적용했습니다.

```java
// TmdbClient — 모든 public 호출에 동일한 방어 스택 적용
@Bulkhead(name = "tmdbApi")          // ① 동시 호출 상한 → 스레드 고갈 격리
@RateLimiter(name = "tmdbApi")       // ② 초당 호출 상한 → API 쿼터 보호
@CircuitBreaker(name = "tmdbApi")    // ③ 실패율 초과 시 차단 → 죽은 API로의 호출 조기 차단
@Retry(name = "tmdbApi", fallbackMethod = "searchMultiFallback")  // ④ 일시 장애 재시도
public List<TmdbSearchItem> searchMulti(String query) { ... }
```

| 방어 | 역할 | 핵심 설정 |
|------|------|----------|
| Bulkhead | 외부 API별 동시 호출 수를 제한해 자원을 격리 | tmdbApi 20 / omdbApi 10 / kobisApi 5 / lotteCinemaApi·megaboxApi 각 2 |
| RateLimiter | API 제공사 쿼터를 넘지 않도록 호출량 제한 | tmdbApi 40 req/s, omdbApi 900 req/day |
| CircuitBreaker | 최근 20건 창에서 최소 10건이 쌓인 뒤 실패율이 50% 이상이면 OPEN, 10초 후 Half-Open으로 자동 복구 | 4s를 넘는 느린 호출이 80% 이상이어도 OPEN. 영화관 목록은 최근 5건 창(최소 3건), OPEN 10분 |
| Retry | 일시적 오류를 지수 백오프로 재시도 | 최대 3회(영화관 목록은 2회, OMDb는 5xx·429만 2회이고 전송 오류는 재시도하지 않음), 300ms → 2배 증가 |

## 중요도별 장애 대응 정책

장애 시 어떻게 대응할지를 화면 중요도에 따라 두 갈래로 나눴습니다.

- **핵심 콘텐츠**(검색 결과, 영화/TV/인물 상세): fallback 없이 예외를 전파해 상위에서 503 에러 페이지로 표면화 — 잘못된 정보를 보여주느니 실패를 명확히 드러냄
- **부가 영역**(자동완성, 홈 캐러셀, 박스오피스 포스터 보강, 작품별 한국 개봉일 조회, 영화관 예매 가능 목록): `fallbackMethod`로 빈 결과·null을 반환 — 부가 기능 하나가 죽어도 홈은 정상 렌더링

검색은 같은 TMDB 통합 검색이라도 쓰는 곳에 따라 나눕니다. 검색 결과 화면(`/search`, `GET /api/search`)은 핵심이라 `searchMultiUnified`(fallback 없음, 503)를, 헤더 자동완성(`GET /api/tmdb/search/unified`)은 부가 영역이라 같은 요청에 fallback 만 붙인 `searchMultiSuggest`(장애 시 200 빈 목록)를 씁니다. 기록 폼 제목 검색(`/api/tmdb/search`, `GET /api/search/titles`)도 부가 영역(`searchMulti`)입니다.

SPA API 의 상태 코드도 같은 분류를 따릅니다. 핵심 콘텐츠 API(`/api/search`, `/api/movies/{id}`, `/api/tv/{id}`, `/api/people/{id}`)는 TMDB 404 를 404, 그 밖의 4xx·깨진 응답을 502, 일시 장애를 503 으로 돌려주고, 부가 API(`/api/search/titles`, `/api/movies/{id}/booking-links`, `/api/movies/{id}/ratings`, `/api/tv/{id}/ratings`)는 실패해도 200 빈 목록입니다. SPA 상세 본문(`/api/movies/{id}`, `/api/tv/{id}`)은 OMDb 를 부르지 않고, OMDb 평점은 외부 평점 API 로 따로 받습니다. 서버 렌더링 상세의 OMDb 평점은 실패하면 배지에서 빠질 뿐입니다.

홈 API(`GET /api/home/spotlights`, `box-office`, `now-playing`, `upcoming`, `top-ratings`, `recent-records`)는 섹션마다 따로 부르고, 섹션 하나가 외부 API·캐시(Redis)·DB 오류로 실패해도 그 섹션만 200 빈 목록입니다(`HomeApiService`, 박스오피스는 `baseDate`와 빈 `items`). 서버 렌더링 홈은 외부 API 장애만 빈 목록으로 숨기고 DB 오류에는 화면 전체가 오류였지만, SPA 홈은 섹션별로 따로 불러 한 섹션의 실패가 다른 섹션이나 화면 전체를 막지 않습니다. 실패 로그에는 예외 종류만 남깁니다(외부 API 주소가 메시지에 들어갈 수 있어서). 스포트라이트의 Rotten Tomatoes 점수는 고를 때 읽은 값(이력·하루 캐시)이라 홈 API 가 OMDb 를 새로 부르지 않으며, 캐시 미스 때의 OMDb 호출은 위 스포트라이트 규칙(서킷이 닫혀 있지 않으면 바로 폴백, 1s/2s 타임아웃)을 그대로 따릅니다.

같은 클래스 안에서 다른 메서드를 직접 호출하면 AOP 프록시를 거치지 않아 데코레이터가 적용되지 않습니다. 예를 들어 "곧 개봉해요"의 작품별 개봉일 조회는 `TmdbClient` 내부가 아니라 `TmdbHomeService`가 호출하도록 두어 각 호출이 독립적으로 보호됩니다.

## 예외 분류로 재시도·차단 대상 제어

무엇을 "장애"로 볼지 예외 타입으로 구분했습니다. 재시도해도 소용없는 4xx(존재하지 않는 리소스 등)까지 재시도·서킷에 집계하면 오히려 정상 트래픽을 오판할 수 있기 때문입니다.

| 예외 | 성격 | Retry / CircuitBreaker |
|------|------|------------------------|
| `ExternalApiTransientException` | 5xx·타임아웃 등 일시 장애 | **재시도 O / 실패로 집계** |
| `ExternalApiClientException` | 4xx 등 재시도가 무의미한 오류 | **재시도 X / 무시** |

영화관 목록(`lotteCinemaApi`, `megaboxApi`)은 예외입니다. 인자 없는 목록 조회 엔드포인트라 4xx나 응답 파싱·구조 오류는 잘못된 입력이 아니라 차단이나 API 변경을 뜻합니다. 그래서 두 서킷브레이커 인스턴스는 `base-config=default`를 그대로 상속하고 다음만 재정의합니다.

| 설정 | 값 | 이유 |
|------|-----|------|
| `record-exceptions` | 기본 일시 장애 2종 + `ExternalApiClientException`, `IllegalStateException`(응답 구조 오류), `tools.jackson.core.JacksonException`(롯데 파싱 오류), `RestClientException`(RestClient가 감싼 메가박스 본문 변환 오류) | 차단·API 변경도 장애로 집계 |
| `ignore-exceptions` | 비움 | 기본의 4xx 무시를 상속하지 않음 |
| `sliding-window-size` / `minimum-number-of-calls` | 5 / 3 | 캐시 미스 때만 호출되므로 몇 번의 실패로 열리게 함 |
| `wait-duration-in-open-state` | 10m | 장애 중 상세 페이지마다 외부 호출·재시도가 반복되지 않게 함 |

서킷이 열린 동안은 `CallNotPermittedException`이 기존 fallback을 타서 경고 한 줄을 남기고 빈 목록을 돌려줍니다. 빈 목록은 캐시하지 않으므로 서킷이 닫히면 다음 요청이 바로 다시 읽습니다. 재시도는 기본과 같이 일시 장애만 대상으로 하고(4xx·파싱 오류는 재시도하지 않음), 상세 페이지 지연을 줄이려 `max-attempts=2`로 한 번만 다시 시도합니다.

## OMDb 평점 — 짧은 타임아웃, 타임아웃은 재시도하지 않음

서버 렌더링 영화·TV 상세 화면과 스포트라이트 품질 필터는 OMDb 평점을 동기로 기다립니다(SPA 상세는 본문과 따로 `GET /api/movies/{id}/ratings`·`GET /api/tv/{id}/ratings`로 받아 본문을 붙잡지 않지만, 평점 배지 자리는 같은 시간만큼 기다립니다). 기본 설정(연결 3s·읽기 5s, 타임아웃 포함 최대 3회 재시도)으로는 OMDb가 응답하지 않을 때 상세 화면이 약 3×5s + 0.3s + 0.6s ≈ 16초 동안 멈췄습니다(2026-12-09 운영에서 발생). 평점 배지는 부가 정보라 빨리 포기하고 배지 없이 렌더하는 편이 낫습니다. 평점은 바뀔 수 있어 캐시하지 않습니다.

| 설정 | 값 | 이유 |
|------|-----|------|
| 연결 / 읽기 타임아웃 (`OmdbConfig`) | 1s / 2s | 응답하지 않는 OMDb를 기다리는 상한 |
| `retry.instances.omdbApi.retry-exceptions` | `ExternalApiTransientException`만 | 타임아웃·연결 실패(`ResourceAccessException`)는 다시 시도해도 같은 시간만 더 기다림 |
| `retry.instances.omdbApi.max-attempts` | 2 | 5xx·429는 한 번만 다시 시도 |

인스턴스에서 `retry-exceptions`를 지정하면 `base-config`의 목록과 합쳐지지 않고 바뀝니다(resilience4j 2.4.0 `CommonRetryConfigurationProperties.buildConfig` → `RetryConfig.Builder.retryExceptions`가 배열을 교체). 그래서 OMDb는 `ExternalApiTransientException`만 다시 시도합니다. `ignore-exceptions`(4xx 무시)는 지정하지 않아 기본값을 그대로 상속합니다.

OMDb가 응답하지 않을 때 한 번의 `getRatings` 최악 대기는 연결 ≤1s + 응답 대기 ≤2s(소켓 읽기 1회 기준, DNS 제외) ≈ 3s이고 재시도는 없습니다. 읽기 타임아웃은 소켓 읽기 한 번마다 걸리므로, 바이트를 아주 느리게 흘려보내는 서버라면 이보다 길어질 수 있습니다. 5xx가 이어지면 두 번 호출하고 300ms를 쉽니다.

서킷브레이커 `omdbApi`는 기본 설정 그대로입니다. 타임아웃(`ResourceAccessException`)은 `record-exceptions`에 있어 실패로 집계되므로, 최근 20건 창에 최소 10건이 쌓인 뒤 절반 이상이 타임아웃이면 서킷이 열려 10초 동안 OMDb를 부르지 않고 바로 빈 목록을 돌려줍니다. 느린 호출 기준(4s)을 타임아웃보다 짧게 낮추지는 않았습니다. 낮추면 1.5~2s에 성공한 응답까지 서킷을 열어 받을 수 있는 평점을 숨기게 됩니다.

### 스포트라이트 — OMDb 서킷이 닫혀 있지 않으면 바로 폴백

스포트라이트는 후보 영화마다 TMDB 상세와 OMDb 평점을 차례로 부르고, 홈(`/`) 요청이 이를 동기로 기다립니다. 그래서 홈 요청 경로(`SpotlightService.getSpotlights`)는 OMDb 서킷이 `CLOSED`가 아니면(`OPEN`, `FORCED_OPEN`, `HALF_OPEN`) 외부 API를 부르지 않습니다. 23:00 워밍 경로(`warmSpotlights`)만 `HALF_OPEN`에서 시험 호출을 씁니다(아래). 경로는 메서드로 나누고, 서킷 상태를 보는 판단 객체를 인자로 넘깁니다.

- 새로 고르거나 보조 슬라이드를 채우기 전에, `total_pages` 조회(TMDB discover)보다도 먼저 서킷 상태를 봅니다. 닫혀 있지 않으면 그 날짜 이력만 주거나, 이력이 없으면 이전 날짜 중 가장 최근 이력으로 폴백합니다.
- 탐색 중에 서킷이 열리면 남은 후보의 TMDB 상세도 부르지 않고 멈춥니다. 남은 후보는 어차피 평점 없이 탈락하기 때문입니다.
- 홈 요청이 `HALF_OPEN`에서도 멈추는 이유: 후보마다 OMDb를 부르므로 홈 요청 하나가 시험 호출 3건을 모두 쓰고 최대 약 9초(3 × 약 3s) 멈출 수 있습니다. 홈 요청 대신 상세 화면 트래픽과 23:00 워밍이 시험 호출을 맡습니다.
- 23:00 워밍은 `HALF_OPEN`에서 OMDb를 부릅니다. 사용자가 기다리지 않는 경로라, 상세 화면 트래픽이 없어 서킷이 `HALF_OPEN`에 머물러도 워밍이 시험 호출로 서킷 상태를 정합니다. 시험 호출 허용 수(`permitted-number-of-calls-in-half-open-state=3`)만큼 끝나면 Resilience4j가 실패율로 `CLOSED` 또는 `OPEN`을 정하고, `CLOSED`면 워밍은 평소처럼 3편을 채워 캐시하고, `OPEN`이면 멈춰 폴백합니다. `OPEN`·`FORCED_OPEN`은 홈 요청과 같이 부르지 않습니다.
- 워밍이 `HALF_OPEN`에서 부르는 OMDb 호출 수는 허용 수를 넘지 않습니다. 허가는 호출이 끝나도 돌아오지 않으므로, 상세 화면 요청이 허가를 먼저 가져가면 워밍의 호출은 `CallNotPermittedException`으로 거절되고 OMDb 클라이언트 폴백이 빈 평점을 돌려 그 후보는 탈락합니다. 이때도 워밍은 허용 수만큼 시도한 뒤 멈추므로 거절된 호출로 후보를 끝없이 훑지 않고, 결과는 3편 미만이라 캐시하지 않습니다.
- 이렇게 나온 덜 채워진 결과(3편 미만)는 하루짜리 `todaySpotlight` 캐시에 넣지 않습니다([cache.md](cache.md)). 그 대가로 서킷이 닫힐 때까지 홈 요청마다 `getSpotlights`가 다시 돕니다. 외부 호출 없이 DB 조회 두 번(그 날짜 이력, 폴백 이력) 정도로 끝나므로 비용은 작습니다.
- 서킷 때문에 멈춘 경우는 DEBUG 로그만 남깁니다. 장애 중 홈 요청마다 WARN이 쌓이지 않게 하려는 것으로, 서킷 상태는 CloudWatch 지표로 봅니다.
- 평점 자체는 여전히 캐시하지 않습니다.

## 영화관 목록 — 병렬 조회·대기 상한

영화관 목록은 상세 페이지 요청 중에 캐시 미스가 나면 호출되므로, 장애가 페이지 지연으로 번지지 않도록 몇 겹을 더 둡니다.

| 장치 | 위치 | 동작 |
|------|------|------|
| 병렬 조회 + 대기 상한 | `BookingLinkService`, `CinemaFetchExecutor` | 두 체인을 스레드 4개·대기열 16의 전용 풀에서 동시에 읽고 최대 6초만 기다림. 넘기면 그 체인은 이번 요청에서 빈 목록. 풀이 꽉 차도 빈 목록 |
| Bulkhead 대기 | `application.properties` | 동시 호출 2개, `max-wait-duration=3s`. 동시에 캐시 미스가 난 요청은 바로 빈 목록을 받지 않고 자리를 기다림 |
| 상세 페이지 보호 | `ContentDetailController` | 예매 링크 생성이 예외를 던지면(Redis 장애 등) 경고 후 버튼 없이 렌더 |

## Redis 캐시 장애 — 상세 캐시는 건너뜀

인물·영화 상세 캐시(`personDetail.v1`, `movieDetail.v1`)는 Redis가 멈추거나 오류를 내도 API가 함께 실패하지 않도록 캐시를 건너뛰고 TMDB를 직접 부릅니다. 자세한 동작은 [cache.md](cache.md#ttl-설정)에 있습니다.

| 경로 | Redis가 멈췄을 때 요청이 기다리는 시간 | 실패 처리 |
|------|------|------|
| 조회(동기) | 명령 타임아웃 `spring.data.redis.timeout=1s`까지. 실패 뒤 5초(`app.cache.fail-open.cooldown`) 동안의 요청은 기다리지 않음 | `FailOpenCacheErrorHandler`가 경고 로그 후 캐시 미스로 바꿈 |
| 저장(비동기, Lettuce) | 기다리지 않음 | `FailOpenRedisCacheWriter`가 저장 결과를 받아 경고 로그를 남기고 5초 동안 건너뜀 |

상세 캐시가 아닌 캐시(박스오피스·현재 상영작 등)의 비동기 저장이 실패하면 `Redis cache <캐시> async store failed; value not cached: <가장 안쪽 원인 예외>` 경고 로그만 남고 건너뛰기는 하지 않습니다. 요청은 저장을 기다리지 않고, Redis가 멈춰 있으면 저장은 명령 타임아웃(1초)에 실패로 끝납니다.

로그 문구는 `Cache <캐시> failed on get, bypassing cache: <예외>`(조회)와 `Redis cache <캐시> failed; bypassing fail-open caches for 5000 ms: <가장 안쪽 원인 예외>`(조회·저장 공통, 건너뛰기 시작. 예: 쓰기 거부면 `RedisCommandExecutionException: OOM …`, 멈춤이면 `RedisCommandTimeoutException`)이고, Redis가 돌아오면 `Redis cache <캐시> reachable again; fail-open caches use Redis`가 남습니다.

## 전송 타임아웃 설정

Resilience4j 이전에, RestClient 자체에 connect/read 타임아웃을 걸어 무한 대기를 원천 차단했습니다.

| 클라이언트 | Connect | Read | 비고 |
|-----------|---------|------|------|
| TMDB API | 3s | 5s | `config/TmdbConfig` |
| OMDb | 1s | 2s | `omdb/config/OmdbConfig`. 상세 화면이 동기로 기다리므로 짧게 둠 |
| 롯데시네마·메가박스 | 3s | 5s | `booking/config/CinemaClientConfig` |
| KOBIS | — | — | 공식 SDK라 전송 타임아웃 제어 불가 → **Bulkhead로 자원 격리**로 대체 방어 |

## 검증 테스트

- `ExternalClientResilienceTest`: RestClient 빈을 항상 전송 오류를 내는 스텁으로 바꿔, 부가 호출(자동완성·제목 검색 포함)은 빈 결과를 반환하고(TMDB 부가 호출은 재시도 소진 후, OMDb는 전송 오류를 재시도하지 않고 바로) 핵심 호출(영화 상세, 검색 결과)은 예외를 전파하는지 검증합니다. 자동완성 경로가 부가 메서드를 쓰는지는 `TmdbControllerAutocompleteTest`가 봅니다.
- `KobisClientResilienceTest`: 벤더 SDK를 목으로 대체해 재시도 횟수와 최종 fallback을 확인합니다. 프록시 설정이 빠지면 바로 실패합니다.
- `CinemaClientResilienceTest`: 영화관 클라이언트에 `MockRestServiceServer`를 붙여, 응답 구조 오류와 4xx는 재시도 없이 빈 목록으로 degrade하면서 서킷에 실패로 집계되고, 5xx는 한 번만 다시 시도하는지, 403이나 파싱할 수 없는 본문이 최소 호출 수만큼 반복되면 서킷이 열려 이후 호출이 외부로 나가지 않고(요청 수를 셈) 빈 목록을 받는지 검증합니다.
- `OmdbClientResilienceTest`: OMDb 클라이언트에 `MockRestServiceServer`를 붙여, 읽기 타임아웃은 한 번만 호출하고 빈 목록으로 degrade하면서 서킷에 실패로 집계되는지, 5xx는 최대 2회 호출하는지, 서킷이 열려 있으면 OMDb를 부르지 않고 빈 목록을 주는지, 다른 API의 재시도 설정과 서킷 느린 호출 기준은 그대로인지 검증합니다.
- `OmdbConfigTimeoutTest`: 실제 `OmdbConfig` 클라이언트를 연결은 받고 응답하지 않는 로컬 소켓에 붙여, 4초 안에(읽기 타임아웃 2s) 끊기는지 확인합니다(외부 접속 없음).
- `SpotlightServiceOmdbCircuitTest`: 홈 요청은 OMDb 서킷이 `OPEN`·`FORCED_OPEN`·`HALF_OPEN`이면, 워밍은 `OPEN`·`FORCED_OPEN`이면 TMDB·OMDb를 전혀 부르지 않고 폴백하는지(그 날짜 이력이 있으면 그것만), 워밍은 `HALF_OPEN`에서 실제 서킷을 거친 시험 호출로 서킷이 닫히면 계속 골라 3편을 캐시하고, 시험 호출이 실패하면 허용 수만큼만 부른 뒤 다시 열린 서킷을 보고 폴백하는지, 다른 요청이 허가를 모두 가져가 호출이 거절돼도 허용 수만큼만 시도하고 멈추는지, 탐색 중에 열리면 남은 후보의 TMDB 상세를 부르지 않는지, 그때 나온 덜 채워진 결과는 캐시하지 않고 서킷이 닫힌 뒤 3편이 채워지면 캐시하는지, 서킷이 닫혀 있는데 품질 조건을 못 채운 결과는 예전처럼 캐시하는지, 같은 날짜 이력을 동시에 저장하려 해도 한 번만 저장하는지 검증합니다.
- `SpotlightSchedulerTest`: 23:00 스케줄러가 홈 요청 경로가 아닌 워밍 경로(`warmSpotlights`)로 익일을 계산하는지 검증합니다.
- `SpotlightHistoryRepositoryTest`: 그 날짜 이력만 찾아 23:00 워밍이 저장한 내일 이력을 오늘로 보지 않는지, 폴백은 그 날짜보다 앞선 가장 최근 이력인지, 예전에 중복 저장된 날짜도 하나만 고르는지 검증합니다.
- `FailOpenRedisCacheWriterTest`·`CacheConfigTest`: Redis 오류 뒤 cooldown 동안 상세 캐시의 조회·저장을 건너뛰는지, 리액티브 연결을 주는 팩토리에서 저장이 요청 스레드를 붙잡지 않는지, 비동기 저장이 실패하면 예외 없이 경고 로그를 남기고 cooldown 을 시작하는지, 상세 캐시가 아닌 캐시의 비동기 저장 실패도(기본 writer 만으로는 버려지는 실패) 경고 로그로 남는지 검증합니다.
- `MovieDetailRedisFailOpenContainerTest`: 실제 Redis(Testcontainers, CI)에서 쓰기를 거부(`maxmemory`)해도 영화 상세가 응답하고 저장 실패가 로그로 남는지, 컨테이너를 일시정지하면 첫 요청만 타임아웃(1초)을 기다리고 다음 요청은 기다리지 않는지 검증합니다.
- `RedisAsyncStoreFailureContainerTest`: 실제 Redis(Testcontainers, CI)에서 상세 캐시가 아닌 캐시의 저장이 쓰기 거부(OOM)·일시정지로 실패할 때 저장 호출은 기다리지 않고, 일시정지에서는 명령 타임아웃(`RedisCommandTimeoutException`)으로 끝나 경고 로그가 남는지 검증합니다.
- `BookingLinkServiceTest`: 두 체인 병렬 조회, 대기 시간 초과·예외 시 그 체인만 빈 목록으로 보는지 검증합니다.
