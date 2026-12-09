# 캐시 전략

> [← README](../README.md)

## Spring Cache + Redis (운영 전용)

Spring Cache 추상화 위에 Redis를 백엔드로 사용합니다. `@Cacheable` 어노테이션만으로 캐시를 적용할 수 있어 도메인별로 점진적으로 확장합니다. 설정은 `config/CacheConfig`에 있습니다.

## TTL 설정

캐시 이름별로 TTL을 개별 지정하고, 별도 설정이 없는 캐시는 기본 TTL을 따릅니다.

| 캐시 이름 | 대상 | 키 | TTL |
|----------|------|-----|-----|
| `todaySpotlight` | 홈 스포트라이트 3편 | 날짜(`LocalDate`) | 1일 (전날 23:00 스케줄러가 사전 워밍) |
| `dailyBoxOffice` | KOBIS 일별 박스오피스 TOP 10 | `LocalDate.now().minusDays(1)` | 1일 |
| `nowPlaying` | TMDB 현재 상영 | 고정 키 | 1일 (빈 목록은 캐시하지 않음) |
| `upcomingMovies` | TMDB 개봉 예정 | 고정 키 | 1일 |
| `lotteBookableMovies`, `megaboxBookableMovies` | 영화관 체인별 예매 가능 영화 목록 | 고정 키 | 6시간 (빈 목록은 캐시하지 않음) |
| 기본 | 개별 TTL을 지정하지 않은 캐시 | 메서드별 | 1시간 |

빈 목록은 대개 외부 호출 실패 fallback의 결과라서 캐시하지 않습니다(`unless = "#result.isEmpty()"`). `nowPlaying`의 빈 목록을 하루 동안 캐시하면 홈 캐러셀이 비고 영화 상세의 예매 버튼 판단도 하루 내내 틀어집니다. 영화관 목록은 빈 목록을 캐시하지 않는 대신, 장애 중 매 요청마다 외부 호출이 반복되지 않도록 체인별 서킷브레이커가 몇 번의 실패 뒤 10분 동안 호출을 막습니다([resilience.md](resilience.md#예외-분류로-재시도차단-대상-제어)).

캐시 조회 자체의 장애(Redis 다운)는 전역 `CacheErrorHandler`로 삼키지 않습니다. 영화 상세의 예매 링크처럼 부가 기능은 호출하는 쪽(`ContentDetailController`)에서 예외를 잡아 기능만 숨깁니다.

예외로 인물 상세(`personDetail.v1`, `CacheConfig.FAIL_OPEN_CACHES`)는 캐시 저장소 장애를 캐시 미스로 바꿉니다(`FailOpenCacheErrorHandler`): 조회가 실패하면 TMDB를 직접 부르고, 저장 실패는 무시합니다. 이때 Redis가 멈춰 있으면 조회와 저장이 각각 타임아웃(`spring.data.redis.timeout=1s`)을 기다려 한 요청이 두 번 기다리게 되므로, `FailOpenRedisCacheWriter`가 이 캐시들의 Redis 조회·저장이 한 번 실패하면 `app.cache.fail-open.cooldown`(5초) 동안 Redis를 쓰지 않습니다(조회는 바로 미스, 저장은 건너뜀). 오류를 낸 요청은 한 번만 기다리고 그동안의 요청은 기다리지 않습니다. 시간이 지나면 요청 하나만(`compareAndSet`으로 먼저 차지한 요청) 다시 Redis를 써 보고 나머지는 그 결과가 나올 때까지 계속 건너뛰므로, Redis가 아직 멈춰 있어도 동시에 들어온 요청들이 함께 기다리지 않습니다. 써 본 호출이 성공하면 평소대로 돌아가고 실패하면 다시 5초를 셉니다. 캐시를 채우는 원래 메서드의 예외(TMDB 오류 등)는 Redis 오류가 아니므로 건너뛰기를 시작하지 않습니다. 삭제는 건너뛰지 않습니다. 건너뛰는 시간은 0보다 크고 Redis 명령 타임아웃보다 길어야 하며, 아니면 운영 캐시 구성(`CacheConfig`)이 시작하지 않습니다.

리프레시 토큰 조회 캐시는 Spring Cache가 아니라 `StringRedisTemplate`으로 직접 다루며, 키마다 리프레시 토큰 만료 시각과 같은 TTL을 둡니다. 장애 시 DB 원장으로 폴백하는 구조는 [auth.md](auth.md)에 있습니다.

## 스포트라이트 사전 워밍

`SpotlightScheduler`가 매일 23:00(`cron = "0 0 23 * * *"`)에 익일 날짜로 `SpotlightService.getSpotlights()`를 호출합니다. 캐시 키가 날짜 기반이므로 자정 이후 첫 요청에서 cache miss → 신규 픽(OMDb 평점 검증, 최대 10회 재시도)이 일어나기 전에 스케줄러가 미리 채워 둡니다. 자정 직후 접속한 사용자도 지연 없이 응답을 받습니다.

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

`nowPlaying`과 `upcomingMovies` 캐시는(영화관 예매 목록 캐시도 같은 이유로 `CinemaMovie` 타입 고정) 예외적으로 타입을 고정한 `JacksonJsonRedisSerializer<List<NowPlayingItem>>`, `JacksonJsonRedisSerializer<List<UpcomingItem>>`를 씁니다. 컨트롤러가 이 값을 Java 타입으로 읽기 때문에(`UpcomingItem`은 D-Day 계산, `NowPlayingItem`은 개봉 전 작품 제외) `LinkedHashMap`으로 복원되면 `ClassCastException`이 납니다. 템플릿에서만 읽는 캐시는 Map이어도 동작하지만, Java 코드에서 필드를 읽기 시작하면 같은 처리가 필요합니다. 저장 형식은 범용 직렬화기와 같은 평범한 JSON이라, 직렬화기를 바꿔도 이미 저장된 값을 그대로 읽으므로 캐시 버전을 올리지 않아도 됩니다.

## 로컬 환경

`local` 프로파일은 `spring.cache.type=simple`로 Spring의 기본 `ConcurrentMapCacheManager`를 사용하고, Redis용 `RedisCacheManager` 빈은 `prod` 프로파일에서만 등록됩니다. Redis 없이 로컬 개발이 가능합니다. 테스트도 같은 이유로 Redis 없이 돌아갑니다.
