package com.my.movierecord.common.cache;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/**
 * 같은 키로 동시에 들어온 캐시 미스가 원본(외부 API)을 한 번만 부르게 한다(앱 인스턴스 하나 기준).
 * 먼저 온 호출이 원본을 부르고, 그동안 온 호출은 그 결과나 예외를 그대로 받는다. 끝나면 키를 지우므로 결과를 보관하지 않는다.
 *
 * <p>인물 상세({@code PersonDetailService}), 영화 상세({@code MovieDetailService}), 홈 박스오피스({@code KobisService})·개봉 예정작
 * ({@code TmdbHomeService}) 캐시가 쓴다. {@code @Cacheable(sync = true)}를
 * 쓰지 않는 이유: Spring Data Redis 4 의 기본(잠금 없는) 캐시 writer 는 동시 미스를 묶지 않고, 저장된 값이 깨지면 다시 저장하지 않는다.
 */
public final class SingleFlight<K, V> {

    private final ConcurrentMap<K, CompletableFuture<V>> inFlight = new ConcurrentHashMap<>();

    public V run(K key, Supplier<V> loader) {
        CompletableFuture<V> mine = new CompletableFuture<>();
        CompletableFuture<V> running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            return await(running);
        }
        try {
            V result = loader.get();
            mine.complete(result);
            return result;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(key, mine);
        }
    }

    private static <V> V await(CompletableFuture<V> running) {
        try {
            return running.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (e.getCause() instanceof Error cause) {
                throw cause;
            }
            throw e;
        }
    }
}
