package com.my.movierecord.booking.config;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 상세 페이지에서 롯데시네마·메가박스 목록을 병렬로 읽는 작은 전용 스레드 풀.
 *
 * <p>스레드 수와 대기열을 고정해 외부 사이트가 느려져도 쌓이는 작업에 상한을 둔다. 대기열이 차면
 * {@link java.util.concurrent.RejectedExecutionException} 을 던지고, 호출측은 그 체인을 빈 목록으로 본다.
 * {@link Executor} 타입 빈으로 직접 등록하면 Spring Boot 기본 {@code applicationTaskExecutor} 가 등록되지 않으므로 감싸서 둔다.
 */
public final class CinemaFetchExecutor implements AutoCloseable {

    private final ThreadPoolExecutor pool;

    public CinemaFetchExecutor(int threads, int queueCapacity) {
        AtomicInteger seq = new AtomicInteger();
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "cinema-fetch-" + seq.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        this.pool = new ThreadPoolExecutor(threads, threads, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(queueCapacity), factory, new ThreadPoolExecutor.AbortPolicy());
    }

    public Executor executor() {
        return pool;
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
