package com.my.movierecord.config;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.cache.CacheStatistics;
import org.springframework.data.redis.cache.CacheStatisticsCollector;
import org.springframework.data.redis.cache.RedisCacheWriter;

/**
 * fail-open 캐시({@link CacheConfig#FAIL_OPEN_CACHES})의 Redis 접근을, Redis 오류가 난 뒤 잠시({@code cooldown}) 건너뛰는
 * {@link RedisCacheWriter} 래퍼.
 *
 * <p>Redis 가 멈추면 명령마다 타임아웃({@code spring.data.redis.timeout})을 기다린다. fail-open 캐시는 조회 오류를 캐시 미스로
 * 바꿔 원래 메서드를 부른 뒤 결과를 다시 저장하므로, 건너뛰지 않으면 한 요청이 조회와 저장에서 타임아웃을 두 번 기다린다.
 * 그래서 조회·저장 중 오류가 나면 그 뒤 {@code cooldown} 동안 같은 캐시들의 조회는 바로 미스, 저장은 바로 건너뛴다.
 * 오류를 낸 요청은 타임아웃을 한 번만 기다리고, 그동안 들어온 요청은 기다리지 않는다. {@code cooldown} 이 지나면 다음 요청이
 * 다시 Redis 를 써 본다.
 *
 * <p>오류 자체는 그대로 던진다. {@link FailOpenCacheErrorHandler}가 로그를 남기고 캐시 미스로 바꾼다.
 * 삭제·비우기는 건너뛰지 않는다(지워야 할 값이 남지 않게, 오류가 나면 지금처럼 오류 처리기가 받는다).
 * 목록에 없는 캐시는 그대로 위임한다.
 */
@Slf4j
public class FailOpenRedisCacheWriter implements RedisCacheWriter {

    private final RedisCacheWriter delegate;
    private final Set<String> failOpenCaches;
    private final long cooldownNanos;
    private final LongSupplier nanoClock;
    /** 이 시각(nanoClock 기준) 전까지 fail-open 캐시의 조회·저장을 건너뛴다. */
    private final AtomicLong bypassUntil;

    public FailOpenRedisCacheWriter(RedisCacheWriter delegate, Set<String> failOpenCaches, Duration cooldown) {
        this(delegate, failOpenCaches, cooldown, System::nanoTime);
    }

    FailOpenRedisCacheWriter(RedisCacheWriter delegate, Set<String> failOpenCaches, Duration cooldown,
                             LongSupplier nanoClock) {
        this(delegate, Set.copyOf(failOpenCaches), cooldown.toNanos(), nanoClock, new AtomicLong(nanoClock.getAsLong()));
    }

    private FailOpenRedisCacheWriter(RedisCacheWriter delegate, Set<String> failOpenCaches, long cooldownNanos,
                                     LongSupplier nanoClock, AtomicLong bypassUntil) {
        this.delegate = delegate;
        this.failOpenCaches = failOpenCaches;
        this.cooldownNanos = cooldownNanos;
        this.nanoClock = nanoClock;
        this.bypassUntil = bypassUntil;
    }

    @Override
    public byte[] get(String name, byte[] key) {
        if (bypassing(name)) {
            return null;
        }
        return guarded(name, () -> delegate.get(name, key));
    }

    @Override
    public byte[] get(String name, byte[] key, Duration ttl) {
        if (bypassing(name)) {
            return null;
        }
        return guarded(name, () -> delegate.get(name, key, ttl));
    }

    @Override
    public byte[] get(String name, byte[] key, Supplier<byte[]> valueLoader, Duration ttl, boolean timeToIdleEnabled) {
        if (bypassing(name)) {
            return valueLoader.get();
        }
        return guarded(name, () -> delegate.get(name, key, valueLoader, ttl, timeToIdleEnabled));
    }

    @Override
    public boolean supportsAsyncRetrieve() {
        return delegate.supportsAsyncRetrieve();
    }

    @Override
    public CompletableFuture<byte[]> retrieve(String name, byte[] key) {
        if (bypassing(name)) {
            return CompletableFuture.completedFuture(null);
        }
        return guardedAsync(name, () -> delegate.retrieve(name, key));
    }

    @Override
    public CompletableFuture<byte[]> retrieve(String name, byte[] key, Duration ttl) {
        if (bypassing(name)) {
            return CompletableFuture.completedFuture(null);
        }
        return guardedAsync(name, () -> delegate.retrieve(name, key, ttl));
    }

    @Override
    public void put(String name, byte[] key, byte[] value, Duration ttl) {
        if (bypassing(name)) {
            return;
        }
        guarded(name, () -> {
            delegate.put(name, key, value, ttl);
            return null;
        });
    }

    @Override
    public CompletableFuture<Void> store(String name, byte[] key, byte[] value, Duration ttl) {
        if (bypassing(name)) {
            return CompletableFuture.completedFuture(null);
        }
        return guardedAsync(name, () -> delegate.store(name, key, value, ttl));
    }

    @Override
    public byte[] putIfAbsent(String name, byte[] key, byte[] value, Duration ttl) {
        if (bypassing(name)) {
            return null;
        }
        return guarded(name, () -> delegate.putIfAbsent(name, key, value, ttl));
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
                failOpenCaches, cooldownNanos, nanoClock, bypassUntil);
    }

    @Override
    public CacheStatistics getCacheStatistics(String cacheName) {
        return delegate.getCacheStatistics(cacheName);
    }

    private boolean bypassing(String name) {
        return failOpenCaches.contains(name) && nanoClock.getAsLong() - bypassUntil.get() < 0;
    }

    private <T> T guarded(String name, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            tripIfFailOpen(name);
            throw e;
        }
    }

    private <T> CompletableFuture<T> guardedAsync(String name, Supplier<CompletableFuture<T>> call) {
        return guarded(name, call).whenComplete((value, error) -> {
            if (error != null) {
                tripIfFailOpen(name);
            }
        });
    }

    private void tripIfFailOpen(String name) {
        if (failOpenCaches.contains(name)) {
            bypassUntil.set(nanoClock.getAsLong() + cooldownNanos);
            log.warn("Redis cache {} failed; bypassing fail-open caches for {} ms", name, cooldownNanos / 1_000_000);
        }
    }
}
