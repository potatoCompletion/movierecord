# 캐시 전략

> [← README](../README.md)

## Spring Cache + Redis (운영 전용)

Spring Cache 추상화 위에 Redis를 백엔드로 사용합니다. `@Cacheable` 어노테이션만으로 캐시를 적용할 수 있어 도메인별로 점진적으로 확장합니다. 설정은 `config/CacheConfig`에 있습니다.

## TTL 설정

캐시 이름별로 TTL을 개별 지정하고, 별도 설정이 없는 캐시는 기본 TTL을 따릅니다.

| 캐시 이름 | 대상 | 키 | TTL |
|----------|------|-----|-----|
| `todaySpotlight` | 홈 스포트라이트 3편(서버 렌더링 홈과 `GET /api/home/spotlights`) | 날짜(`LocalDate`, Asia/Seoul 오늘) | 1일 (전날 23:00 스케줄러가 `warmSpotlights()`로 사전 워밍. OMDb 서킷이 `CLOSED`가 아닐 때 나온 3편 미만 결과는 캐시하지 않음) |
| `dailyBoxOffice` | KOBIS 일별 박스오피스 TOP 10(서버 렌더링 홈과 `GET /api/home/box-office`) | 기준일(`yyyy-MM-dd`, Asia/Seoul 어제. 호출하는 쪽이 `Clock`으로 정해 넘김) | 1일 (빈 목록은 캐시하지 않음, 동시 미스는 한 번만 계산) |
| `nowPlaying` | TMDB 현재 상영 | 고정 키 | 1일 (빈 목록은 캐시하지 않음) |
| `upcomingMovies` | TMDB 개봉 예정 | 고정 키 | 1일 (빈 목록은 캐시하지 않음, 동시 미스는 한 번만 계산) |
| `lotteBookableMovies`, `megaboxBookableMovies` | 영화관 체인별 예매 가능 영화 목록 | 고정 키 | 6시간 (빈 목록은 캐시하지 않음) |
| `personDetail.v1` | 인물 상세 API 응답(`GET /api/people/{id}`) | 인물 ID | 6시간(`app.cache.person-detail.ttl`, 성공 응답만) |
| `movieDetail.v1` | TMDB 영화 상세(`GET /api/movies/{id}`, 외부 평점 API, 예매 링크 API 가 같이 읽음) | 영화 ID | 1시간(`MovieDetailService.TTL`, 성공 응답만. TMDB 평점 포함, OMDb 평점은 캐시하지 않음) |
| 기본 | 개별 TTL을 지정하지 않은 캐시 | 메서드별 | 1시간 |

빈 목록은 대개 외부 호출 실패 fallback의 결과라서 캐시하지 않습니다(`unless = "#result.isEmpty()"`). `nowPlaying`의 빈 목록을 하루 동안 캐시하면 홈 캐러셀이 비고 영화 상세의 예매 버튼 판단도 하루 내내 틀어집니다. 영화관 목록은 빈 목록을 캐시하지 않는 대신, 장애 중 매 요청마다 외부 호출이 반복되지 않도록 체인별 서킷브레이커가 몇 번의 실패 뒤 10분 동안 호출을 막습니다([resilience.md](resilience.md#예외-분류로-재시도차단-대상-제어)).

캐시 조회 자체의 장애(Redis 다운)는 전역 `CacheErrorHandler`로 삼키지 않습니다. 영화 상세의 예매 링크처럼 부가 기능은 호출하는 쪽(`ContentDetailController`)에서 예외를 잡아 기능만 숨깁니다.

예외로 인물 상세(`personDetail.v1`)와 영화 상세(`movieDetail.v1`)(`CacheConfig.FAIL_OPEN_CACHES`)는 캐시 저장소 장애를 캐시 미스로 바꿉니다(`FailOpenCacheErrorHandler`): 조회가 실패하면 TMDB를 직접 부르고, 저장 실패는 무시합니다. 조회와 저장은 Redis를 쓰는 방식이 다릅니다(Spring Data Redis 4.0.4 · Lettuce 6.8.2 기준).

- **조회는 동기**입니다(`RedisCacheWriter.get`). Redis가 멈춰 있으면 요청이 명령 타임아웃(`spring.data.redis.timeout=1s`)까지 기다린 뒤 미스가 됩니다. 이 타임아웃은 Spring Boot 가 Lettuce 의 명령 타임아웃(`TimeoutOptions`)을 켜 두어 동기·비동기 명령 모두에 걸립니다.
- **저장은 비동기**입니다. `@Cacheable`의 저장(`RedisCache.put`)을 받은 기본 writer(`DefaultRedisCacheWriter.put`)는 연결 팩토리가 리액티브 연결을 줄 수 있으면(Lettuce) 즉시 쓰기(`immediateWrites`)를 켜지 않은 한 비동기 저장(`store`)을 시작하고 결과를 기다리지 않습니다. 그래서 저장이 느리거나 실패해도 요청은 기다리지 않고 실패하지도 않습니다. 다만 기본 writer는 그 결과를 버리므로 저장 실패가 오류 처리기에 오지 않아 로그가 남지 않았습니다. `FailOpenRedisCacheWriter`는 모든 캐시의 저장을 직접 `store`로 보내 결과를 받고(요청은 여전히 기다리지 않습니다), 이 캐시들의 저장이 실패하면 경고 로그(`Redis cache movieDetail.v1 failed; bypassing fail-open caches for 5000 ms: <가장 안쪽 원인 예외>`)를 남깁니다. Redis가 멈춰 있으면 비동기 저장도 명령 타임아웃(1초)에 실패로 끝나므로, 응답 없는 Redis 에 저장 명령이 타임아웃 없이 쌓이지는 않습니다.

Redis가 멈추면 요청마다 조회 타임아웃을 기다리게 되므로, `FailOpenRedisCacheWriter`는 이 캐시들의 Redis 조회·저장이 한 번 실패하면 `app.cache.fail-open.cooldown`(5초) 동안 Redis를 쓰지 않습니다(조회는 바로 미스, 저장은 건너뜀). 오류를 낸 요청은 한 번만 기다리고 그동안의 요청은 기다리지 않습니다. 비동기 저장의 실패는 요청이 끝난 뒤 결과가 나오므로, 그 뒤에 들어온 요청부터 건너뜁니다. 시간이 지나면 요청 하나만(`compareAndSet`으로 먼저 차지한 요청) 다시 Redis를 써 보고 나머지는 그 결과가 나올 때까지 계속 건너뛰므로, Redis가 아직 멈춰 있어도 동시에 들어온 요청들이 함께 기다리지 않습니다. 써 본 호출이 성공하면(비동기 저장이면 저장이 끝난 뒤) 평소대로 돌아가고 실패하면 다시 5초를 셉니다. 캐시를 채우는 원래 메서드의 예외(TMDB 오류 등)는 Redis 오류가 아니므로 건너뛰기를 시작하지 않습니다. 삭제는 건너뛰지 않습니다. 건너뛰는 시간은 0보다 크고 Redis 명령 타임아웃보다 길어야 하며, 아니면 운영 캐시 구성(`CacheConfig`)이 시작하지 않습니다. 실제 Redis가 쓰기를 거부하거나 멈췄을 때의 동작은 `MovieDetailRedisFailOpenContainerTest`(Testcontainers, CI 에서 실행)가 확인합니다.

나머지 캐시의 저장도 같은 이유로 비동기라, 저장 실패는 요청을 실패시키지 않습니다. 저장이 실패하면 `FailOpenRedisCacheWriter`가 경고 로그(`Redis cache <캐시> async store failed; value not cached: <가장 안쪽 원인 예외>`)만 남기고 건너뛰기는 하지 않습니다. 캐시 키는 로그에 남기지 않습니다. 쓰기 거부·멈춤에서 이 로그가 남는지는 `RedisAsyncStoreFailureContainerTest`(Testcontainers, CI)가 확인합니다. 조회 실패는 예외로 전파됩니다.

영화 상세 캐시(`movieDetail.v1`)는 상세 화면이 영화 상세 API, 외부 평점 API(OMDb 에 넘길 IMDb ID 가 필요), 예매 링크 API(영화관 목록과 맞출 제목이 필요)를 거의 동시에 부를 때 TMDB 를 여러 번 부르지 않으려고 둡니다(api-inventory 2.3 방안 (a)). 같은 영화의 동시 미스는 앱 안에서 한 번으로 묶습니다(`SingleFlight`, 인물 상세와 같은 방식). 평점은 출처에 따라 다르게 다룹니다. TMDB 평점(vote_average)은 상세 정보의 일부로 이 캐시에 함께 들어가므로 최대 1시간 늦게 반영될 수 있고, 그래서 TTL 을 1시간으로 짧게 두었습니다. OMDb 평점(IMDb·로튼 토마토·메타크리틱)은 캐시하지 않고 외부 평점 API 요청마다 새로 읽습니다(응답도 `Cache-Control: no-store`). 감상 기록도 요청마다 새로 읽습니다. TV 상세와 서버 렌더링 영화 화면은 이 캐시를 쓰지 않습니다. 실제 Redis 에서의 키·TTL·직렬화는 `MovieDetailRedisContainerTest`(Testcontainers, CI 에서 실행)가 확인합니다.

예매 링크 API 응답은 브라우저에만 5분(`Cache-Control: max-age=300, private`) 남깁니다. 빈 목록이거나 영화관 목록 일부가 시간 초과·오류여서 링크가 덜 정확할 수 있으면 `no-store`입니다.

리프레시 토큰은 Redis 에 두지 않습니다. 재발급·폐기는 DB(`refresh_tokens`)만으로 판정합니다([auth.md](auth.md)).

## 스포트라이트 사전 워밍

`SpotlightScheduler`가 매일 23:00(`cron = "0 0 23 * * *"`)에 익일 날짜로 `SpotlightService.warmSpotlights()`를 호출합니다. 홈 요청이 쓰는 `getSpotlights()`와 같은 캐시·키·`unless` 조건을 쓰고, 다른 점은 OMDb 서킷이 `HALF_OPEN`일 때 시험 호출을 쓴다는 것 하나입니다(아래). 캐시 키가 날짜 기반이므로 자정 이후 첫 요청에서 cache miss → 신규 픽(OMDb 평점 검증, 최대 10회 재시도)이 일어나기 전에 스케줄러가 미리 채워 둡니다. 자정 직후 접속한 사용자도 지연 없이 응답을 받습니다.

스포트라이트 이력은 날짜가 일치하는 것만 그 날짜의 첫 슬라이드로 씁니다. 23:00 워밍은 다음 날 날짜로 이력을 저장하므로, "가장 최근 이력"을 쓰면 23~24시 사이 캐시 미스 때 내일 이력이 오늘로 보입니다. 그 날짜 이력이 없을 때의 폴백도 그 날짜보다 앞선 가장 최근 이력에서만 고릅니다. 같은 날짜 이력은 저장 직전에 한 번 더 확인하고 이 확인과 저장을 JVM 락으로 묶어(앱 컨테이너가 하나) 두 번 저장되지 않게 합니다. 예전에 중복 저장된 날짜가 있어도 먼저 저장된 것 하나만 씁니다.

OMDb 서킷이 `CLOSED`가 아니어서 외부 API를 부르지 않거나 탐색을 멈추면(홈 요청은 `HALF_OPEN` 포함, 워밍은 `OPEN`·`FORCED_OPEN`이거나 `HALF_OPEN` 시험 호출이 서킷을 닫지 못했을 때) 그 날짜 이력만 주거나 이전 이력으로 폴백하고, 이 3편 미만 결과는 캐시하지 않습니다(`unless`가 `#root.target.isOmdbCircuitClosed()`로 서킷 상태를 봄). 저장하면 OMDb가 복구돼도 그날 내내 덜 채워진 스포트라이트가 나가기 때문입니다. 그 대가로 서킷이 닫힐 때까지 홈 요청마다 `getSpotlights`가 다시 돌지만, 외부 호출 없이 DB 조회 두 번 정도로 끝납니다. 홈 요청은 `HALF_OPEN` 시험 호출을 쓰지 않고 상세 화면 트래픽과 23:00 워밍이 맡습니다. 상세 트래픽이 없어 서킷이 `HALF_OPEN`에 머물러도 23:00 워밍이 시험 호출로 서킷을 닫으면 3편을 채워 캐시하므로, 덜 채워진 상태가 다음 날까지 이어지지 않습니다([resilience.md](resilience.md#스포트라이트--omdb-서킷이-닫혀-있지-않으면-바로-폴백)). 서킷이 닫혀 있는데 품질 조건을 못 채운 결과는 요청마다 최대 10페이지 탐색이 반복되지 않도록 그대로 캐시합니다. OMDb 평점 자체는 바뀔 수 있어 캐시하지 않습니다.

## 직렬화와 캐시 키 버저닝

`GenericJacksonJsonRedisSerializer`로 값을 순수 JSON으로 저장합니다. `enableDefaultTyping`을 쓰지 않아 JSON에 `@class` 타입 정보가 들어가지 않으므로, 클래스 경로가 바뀌어도 기존 캐시 데이터를 역직렬화할 수 있다는 장점이 있지만, **캐시된 값의 구조나 의미가 바뀌면 배포 직후 옛 캐시가 그대로 서빙된다**는 문제가 따라옵니다. TTL이 만료될 때까지 새 코드가 옛 형식의 데이터를 읽게 됩니다.

캐시 키에 버전 접두사를 붙여 해결했습니다. 배포 시 버전만 올리면 애플리케이션이 새 키를 조회하므로 옛 캐시를 자연스럽게 우회하고, 남은 키는 TTL로 소멸합니다.

```java
// CacheConfig.java
// 캐시된 값의 구조 또는 의미가 바뀌면 이 값을 올린다
private static final String CACHE_VERSION = "v4";

RedisCacheConfiguration.defaultCacheConfig()
        .computePrefixWith(CacheKeyPrefix.prefixed(CACHE_VERSION + ":"))
```

키는 `v4:nowPlaying::default` 형태가 됩니다. `@Cacheable` 선언을 수정하지 않고 설정 한 곳에서 전체 캐시를 무효화할 수 있습니다. 버전을 올린 이력은 다음과 같습니다.

| 버전 | 계기 |
|------|------|
| v3 | 포스터 URL을 `/uploads/` 경로에서 TMDB CDN URL로 전환. 필드 구조는 같지만 값의 의미가 바뀜 |
| v4 | "곧 개봉해요" 캐시 항목에서 사전 계산 D-Day를 제거하고 한국 개봉일·재개봉 플래그를 저장하도록 구조 변경 |

`nowPlaying`과 `upcomingMovies` 캐시는(영화관 예매 목록 캐시도 같은 이유로 `CinemaMovie` 타입 고정, 홈 API 가 필드를 읽는 `dailyBoxOffice`·`todaySpotlight`도 `BoxOfficeItemDto`·`SpotlightDto`로 고정) 예외적으로 타입을 고정한 `JacksonJsonRedisSerializer<List<NowPlayingItem>>`, `JacksonJsonRedisSerializer<List<UpcomingItem>>`를 씁니다. 컨트롤러가 이 값을 Java 타입으로 읽기 때문에(`UpcomingItem`은 D-Day 계산, `NowPlayingItem`은 개봉 전 작품 제외) `LinkedHashMap`으로 복원되면 `ClassCastException`이 납니다. 템플릿에서만 읽는 캐시는 Map이어도 동작하지만, Java 코드에서 필드를 읽기 시작하면 같은 처리가 필요합니다. 저장 형식은 범용 직렬화기와 같은 평범한 JSON이라, 직렬화기를 바꿔도 이미 저장된 값을 그대로 읽으므로 캐시 버전을 올리지 않아도 됩니다. `dailyBoxOffice`·`todaySpotlight`를 바꿀 때(SPA 홈 API) 예전 범용 직렬화기로 저장된 값을 새 직렬화기가 DTO 로 읽는지는 `HomeCacheSerializationTest`와 `HomeCacheRedisContainerTest`(실제 Redis, CI)로 확인했습니다.

## 로컬 환경

`local` 프로파일은 `spring.cache.type=simple`로 Spring의 기본 `ConcurrentMapCacheManager`를 사용하고, Redis용 `RedisCacheManager` 빈은 `prod` 프로파일에서만 등록됩니다. Redis 없이 로컬 개발이 가능합니다. 테스트도 같은 이유로 Redis 없이 돌아갑니다.
