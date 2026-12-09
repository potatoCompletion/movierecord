package com.my.movierecord.config;

import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.SimpleCacheErrorHandler;

/**
 * 지정한 캐시에서 난 캐시 저장소 오류(Redis 연결 실패, 타임아웃, 역직렬화 실패 등)를 삼켜 캐시를 건너뛰게 한다.
 * 조회 오류는 캐시 미스가 되어 원래 메서드가 실행되고, 저장·삭제 오류는 무시된다.
 *
 * <p>나머지 캐시는 {@link SimpleCacheErrorHandler}처럼 예외를 그대로 던져 기존 동작을 유지한다.
 * 로그에는 예외 종류와 메시지만 남긴다(장애 동안 요청마다 찍히므로 스택은 생략한다).
 */
@Slf4j
public class FailOpenCacheErrorHandler implements CacheErrorHandler {

    private final Set<String> failOpenCaches;
    private final CacheErrorHandler delegate = new SimpleCacheErrorHandler();

    public FailOpenCacheErrorHandler(Set<String> failOpenCaches) {
        this.failOpenCaches = Set.copyOf(failOpenCaches);
    }

    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        if (!skip("get", exception, cache)) {
            delegate.handleCacheGetError(exception, cache, key);
        }
    }

    @Override
    public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
        if (!skip("put", exception, cache)) {
            delegate.handleCachePutError(exception, cache, key, value);
        }
    }

    @Override
    public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
        if (!skip("evict", exception, cache)) {
            delegate.handleCacheEvictError(exception, cache, key);
        }
    }

    @Override
    public void handleCacheClearError(RuntimeException exception, Cache cache) {
        if (!skip("clear", exception, cache)) {
            delegate.handleCacheClearError(exception, cache);
        }
    }

    private boolean skip(String operation, RuntimeException exception, Cache cache) {
        if (!failOpenCaches.contains(cache.getName())) {
            return false;
        }
        log.warn("Cache {} failed on {}, bypassing cache: {}", cache.getName(), operation, exception.toString());
        return true;
    }
}
