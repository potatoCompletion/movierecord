package com.my.movierecord.config;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.redis.cache.CacheStatistics;
import org.springframework.data.redis.cache.CacheStatisticsCollector;
import org.springframework.data.redis.cache.RedisCacheWriter;

/**
 * fail-open 캐시({@link CacheConfig#FAIL_OPEN_CACHES})의 Redis 접근을, Redis 오류가 난 뒤 잠시({@code cooldown}) 건너뛰는
 * {@link RedisCacheWriter} 래퍼.
 *
 * <p>Redis 가 멈추면 조회 명령마다 타임아웃({@code spring.data.redis.timeout})을 기다린다. fail-open 캐시는 조회 오류를 캐시
 * 미스로 바꿔 원래 메서드를 부르므로 요청은 성공하지만, 건너뛰지 않으면 Redis 가 멈춘 동안 모든 요청이 조회에서 타임아웃을
 * 기다리고 저장 명령도 계속 쌓인다. 그래서 조회·저장 중 오류가 나면 그 뒤 {@code cooldown} 동안 같은 캐시들의 조회는 바로 미스,
 * 저장은 바로 건너뛴다. 오류를 낸 요청은 타임아웃을 한 번만 기다리고, 그동안 들어온 요청은 기다리지 않는다.
 *
 * <p>{@code cooldown} 이 지나면 요청 하나만 Redis 를 다시 써 본다(시각을 먼저 바꾼 요청, compareAndSet). 나머지는 그 결과가
 * 나올 때까지 계속 건너뛰므로, Redis 가 아직 멈춰 있어도 동시에 들어온 요청들이 함께 타임아웃을 기다리지 않는다.
 * 써 본 호출이 성공하면 평소대로 돌아가고, 실패하면 {@code cooldown} 을 다시 시작한다.
 *
 * <p>저장({@link #put})은 Lettuce 처럼 비동기 명령을 쓸 수 있는 연결이면 요청 스레드가 기다리지 않는다. Spring Data Redis 4 의
 * 기본 writer({@code DefaultRedisCacheWriter#put})도 이때 비동기 저장({@code store})을 시작하고 결과를 버리므로, 저장 실패가
 * 이 래퍼에도 {@link FailOpenCacheErrorHandler}에도 오지 않아 로그도 cooldown 도 없었다. 그래서 비동기를 쓸 수 있으면 모든
 * 캐시의 저장을 여기서 직접 {@link RedisCacheWriter#store}로 보내고 그 결과를 받는다. 실패하면 fail-open 캐시는 로그를 남기고
 * cooldown 을 시작하고, 목록에 없는 캐시는 WARN 로그만 남긴다(건너뛰지 않는다). 어느 쪽도 요청은 저장을 기다리지 않는다.
 * 위임 writer 의 즉시 쓰기 설정({@code immediateWrites})은 보지 않는다. 지금 구성({@link CacheConfig})은 기본값(비동기)이다.
 * Redis 가 멈춰도(연결은 살아 있고 응답이 없음) 비동기 저장은 Lettuce 명령 타임아웃({@code spring.data.redis.timeout})에
 * 실패로 끝난다. Spring Boot 가 Lettuce 의 명령 타임아웃({@code TimeoutOptions})을 켜 두기 때문이다.
 *
 * <p>오류 자체는 그대로 던진다. {@link FailOpenCacheErrorHandler}가 로그를 남기고 캐시 미스로 바꾼다. 캐시를 채우는 원래
 * 메서드({@code valueLoader})의 예외는 Redis 오류가 아니므로 {@code cooldown} 을 시작하지 않는다.
 * 삭제·비우기는 건너뛰지 않는다(지워야 할 값이 남지 않게, 오류가 나면 지금처럼 오류 처리기가 받는다).
 * 목록에 없는 캐시는 그대로 위임한다.
 */
@Slf4j
public class FailOpenRedisCacheWriter implements RedisCacheWriter {

    /** 이번 호출이 Redis 를 쓰는지. */
    private enum Admission {
        /** 평소대로 쓴다. */
        PASS,
        /** 건너뛴다(조회는 미스, 저장은 하지 않음). */
        BYPASS,
        /** cooldown 뒤 다시 써 보는 하나의 호출. 성공하면 평소대로 돌아간다. */
        PROBE
    }

    /** 통계 수집기를 붙인 사본({@link #withStatisticsCollector})과 함께 쓰는 상태. */
    private static final class BypassState {
        /** Redis 오류 뒤 아직 성공한 호출이 없음. */
        final AtomicBoolean tripped = new AtomicBoolean();
        /** tripped 인 동안, 이 시각(nanoClock 기준) 전까지 건너뛴다. */
        final AtomicLong bypassUntil = new AtomicLong();
    }

    private final RedisCacheWriter delegate;
    private final Set<String> failOpenCaches;
    private final long cooldownNanos;
    private final LongSupplier nanoClock;
    private final BypassState state;

    public FailOpenRedisCacheWriter(RedisCacheWriter delegate, Set<String> failOpenCaches, Duration cooldown) {
        this(delegate, failOpenCaches, cooldown, System::nanoTime);
    }

    FailOpenRedisCacheWriter(RedisCacheWriter delegate, Set<String> failOpenCaches, Duration cooldown,
                             LongSupplier nanoClock) {
        this(delegate, Set.copyOf(failOpenCaches), cooldown.toNanos(), nanoClock, new BypassState());
    }

    private FailOpenRedisCacheWriter(RedisCacheWriter delegate, Set<String> failOpenCaches, long cooldownNanos,
                                     LongSupplier nanoClock, BypassState state) {
        this.delegate = delegate;
        this.failOpenCaches = failOpenCaches;
        this.cooldownNanos = cooldownNanos;
        this.nanoClock = nanoClock;
        this.state = state;
    }

    @Override
    public byte[] get(String name, byte[] key) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return null;
        }
        return call(name, admission, () -> delegate.get(name, key));
    }

    @Override
    public byte[] get(String name, byte[] key, Duration ttl) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return null;
        }
        return call(name, admission, () -> delegate.get(name, key, ttl));
    }

    @Override
    public byte[] get(String name, byte[] key, Supplier<byte[]> valueLoader, Duration ttl, boolean timeToIdleEnabled) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return valueLoader.get();
        }
        AtomicBoolean loaderFailed = new AtomicBoolean();
        Supplier<byte[]> trackedLoader = () -> {
            try {
                return valueLoader.get();
            } catch (RuntimeException | Error e) {
                loaderFailed.set(true);
                throw e;
            }
        };
        return call(name, admission, () -> delegate.get(name, key, trackedLoader, ttl, timeToIdleEnabled),
                loaderFailed::get);
    }

    @Override
    public boolean supportsAsyncRetrieve() {
        return delegate.supportsAsyncRetrieve();
    }

    @Override
    public CompletableFuture<byte[]> retrieve(String name, byte[] key) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return CompletableFuture.completedFuture(null);
        }
        return callAsync(name, admission, () -> delegate.retrieve(name, key));
    }

    @Override
    public CompletableFuture<byte[]> retrieve(String name, byte[] key, Duration ttl) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return CompletableFuture.completedFuture(null);
        }
        return callAsync(name, admission, () -> delegate.retrieve(name, key, ttl));
    }

    @Override
    public void put(String name, byte[] key, byte[] value, Duration ttl) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return;
        }
        if (delegate.supportsAsyncRetrieve()) {
            // 기본 writer 처럼 기다리지 않되, 결과를 받아 실패를 기록한다(클래스 설명 참고).
            callAsync(name, admission, () -> delegate.store(name, key, value, ttl)).whenComplete((ignored, error) -> {
                if (error != null && !failOpenCaches.contains(name)) {
                    logAsyncStoreFailure(name, error);
                }
            });
            return;
        }
        call(name, admission, () -> {
            delegate.put(name, key, value, ttl);
            return null;
        });
    }

    @Override
    public CompletableFuture<Void> store(String name, byte[] key, byte[] value, Duration ttl) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return CompletableFuture.completedFuture(null);
        }
        return callAsync(name, admission, () -> delegate.store(name, key, value, ttl));
    }

    @Override
    public byte[] putIfAbsent(String name, byte[] key, byte[] value, Duration ttl) {
        Admission admission = admit(name);
        if (admission == Admission.BYPASS) {
            return null;
        }
        return call(name, admission, () -> delegate.putIfAbsent(name, key, value, ttl));
    }

    @Override
    public void evict(String name, byte[] key) {
        delegate.evict(name, key);
    }

    @Override
    public boolean evictIfPresent(String name, byte[] key) {
        return delegate.evictIfPresent(name, key);
    }

    @Override
    public void clear(String name, byte[] pattern) {
        delegate.clear(name, pattern);
    }

    @Override
    public boolean invalidate(String name, byte[] pattern) {
        return delegate.invalidate(name, pattern);
    }

    @Override
    public void clearStatistics(String name) {
        delegate.clearStatistics(name);
    }

    @Override
    public RedisCacheWriter withStatisticsCollector(CacheStatisticsCollector cacheStatisticsCollector) {
        return new FailOpenRedisCacheWriter(delegate.withStatisticsCollector(cacheStatisticsCollector),
                failOpenCaches, cooldownNanos, nanoClock, state);
    }

    @Override
    public CacheStatistics getCacheStatistics(String cacheName) {
        return delegate.getCacheStatistics(cacheName);
    }

    private Admission admit(String name) {
        if (!failOpenCaches.contains(name) || !state.tripped.get()) {
            return Admission.PASS;
        }
        long until = state.bypassUntil.get();
        long now = nanoClock.getAsLong();
        if (now - until < 0) {
            return Admission.BYPASS;
        }
        // cooldown 이 끝났다. 시각을 먼저 바꾼 요청 하나만 써 보고, 나머지는 그 결과가 나올 때까지 계속 건너뛴다.
        return state.bypassUntil.compareAndSet(until, now + cooldownNanos) ? Admission.PROBE : Admission.BYPASS;
    }

    private <T> T call(String name, Admission admission, Supplier<T> redisCall) {
        return call(name, admission, redisCall, () -> false);
    }

    /**
     * @param failedOutsideRedis 실패가 Redis 가 아닌 곳(valueLoader)에서 났는지. 그렇다면 상태를 바꾸지 않는다.
     */
    private <T> T call(String name, Admission admission, Supplier<T> redisCall, BooleanSupplier failedOutsideRedis) {
        T result;
        try {
            result = redisCall.get();
        } catch (RuntimeException e) {
            if (!failedOutsideRedis.getAsBoolean()) {
                tripIfFailOpen(name, e);
            }
            throw e;
        }
        if (admission == Admission.PROBE) {
            recover(name);
        }
        return result;
    }

    private <T> CompletableFuture<T> callAsync(String name, Admission admission,
                                               Supplier<CompletableFuture<T>> redisCall) {
        return call(name, Admission.PASS, redisCall).whenComplete((value, error) -> {
            if (error != null) {
                tripIfFailOpen(name, error);
            } else if (admission == Admission.PROBE) {
                recover(name);
            }
        });
    }

    /**
     * 로그에는 가장 안쪽 원인의 종류와 메시지만 남긴다(장애 동안 반복되므로 스택은 생략한다). 비동기 저장 실패는 다른 곳에서 로그가
     * 남지 않으므로 원인을 여기 적는다. 리액티브 경로의 예외는 {@code RedisSystemException: Error in execution} 처럼 감싸져 있어,
     * 바깥 예외만 적으면 Redis 가 무엇을 거부했는지(예: {@code OOM}) 알 수 없다.
     */
    private void tripIfFailOpen(String name, Throwable error) {
        if (failOpenCaches.contains(name)) {
            state.bypassUntil.set(nanoClock.getAsLong() + cooldownNanos);
            state.tripped.set(true);
            log.warn("Redis cache {} failed; bypassing fail-open caches for {} ms: {}", name,
                    cooldownNanos / 1_000_000, NestedExceptionUtils.getMostSpecificCause(error).toString());
        }
    }

    /**
     * 목록에 없는 캐시의 비동기 저장 실패. 요청은 이미 끝났으므로 오류 처리기로 보낼 곳이 없어 여기서 로그만 남긴다. 키는 남기지 않는다
     * (캐시 키에 검색어 등 사용자 입력이 들어갈 수 있다). 원인은 {@link #tripIfFailOpen}과 같은 이유로 가장 안쪽 것을 적는다.
     */
    private static void logAsyncStoreFailure(String name, Throwable error) {
        log.warn("Redis cache {} async store failed; value not cached: {}", name,
                NestedExceptionUtils.getMostSpecificCause(error).toString());
    }

    private void recover(String name) {
        if (state.tripped.compareAndSet(true, false)) {
            log.info("Redis cache {} reachable again; fail-open caches use Redis", name);
        }
    }
}
