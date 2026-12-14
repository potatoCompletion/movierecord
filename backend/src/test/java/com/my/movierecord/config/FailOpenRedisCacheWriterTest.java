package com.my.movierecord.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.lettuce.core.RedisCommandTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Redis 오류 뒤 cooldown 동안 fail-open 캐시의 조회·저장을 건너뛰는지(요청당 타임아웃을 한 번만 기다리는지), 비동기 저장의
 * 실패도 받아 cooldown 을 시작하는지, 목록에 없는 캐시의 비동기 저장 실패도 로그로 남기는지.
 */
class FailOpenRedisCacheWriterTest {

    private static final String FAIL_OPEN = "personDetail.v1";
    private static final String OTHER = "dailyBoxOffice";
    private static final byte[] KEY = "k".getBytes(StandardCharsets.UTF_8);
    private static final byte[] VALUE = "v".getBytes(StandardCharsets.UTF_8);
    private static final Duration TTL = Duration.ofHours(1);
    private static final Duration COOLDOWN = Duration.ofSeconds(5);

    private final RedisCacheWriter delegate = mock(RedisCacheWriter.class);
    private final AtomicLong now = new AtomicLong(1_000L);
    private FailOpenRedisCacheWriter writer;

    @BeforeEach
    void setUp() {
        writer = new FailOpenRedisCacheWriter(delegate, Set.of(FAIL_OPEN), COOLDOWN, now::get);
    }

    @Test
    void 평소에는_그대로_위임한다() {
        given(delegate.get(FAIL_OPEN, KEY)).willReturn(VALUE);

        assertThat(writer.get(FAIL_OPEN, KEY)).isEqualTo(VALUE);
        writer.put(FAIL_OPEN, KEY, VALUE, TTL);

        verify(delegate).get(FAIL_OPEN, KEY);
        verify(delegate).put(FAIL_OPEN, KEY, VALUE, TTL);
    }

    @Test
    void 조회가_실패하면_오류는_그대로_던지고_이어지는_저장은_Redis_에_가지_않는다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).get(FAIL_OPEN, KEY);

        // 캐시 미스로 바꾸는 것은 FailOpenCacheErrorHandler 몫이라 오류는 그대로 올라간다.
        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY)).isInstanceOf(QueryTimeoutException.class);
        // 같은 요청의 저장(원래 메서드 결과)은 Redis 를 기다리지 않는다.
        writer.put(FAIL_OPEN, KEY, VALUE, TTL);

        verify(delegate, times(1)).get(FAIL_OPEN, KEY);
        verify(delegate, never()).put(any(), any(), any(), any());
    }

    @Test
    void cooldown_동안의_다른_요청은_Redis_에_가지_않고_미스가_된다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).get(FAIL_OPEN, KEY);
        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY)).isInstanceOf(QueryTimeoutException.class);

        now.addAndGet(COOLDOWN.toNanos() - 1);

        assertThat(writer.get(FAIL_OPEN, KEY)).isNull();
        assertThat(writer.get(FAIL_OPEN, KEY, TTL)).isNull();
        assertThat(writer.putIfAbsent(FAIL_OPEN, KEY, VALUE, TTL)).isNull();
        assertThat(writer.retrieve(FAIL_OPEN, KEY)).isCompletedWithValue(null);
        assertThat(writer.store(FAIL_OPEN, KEY, VALUE, TTL)).isCompletedWithValue(null);
        assertThat(writer.get(FAIL_OPEN, KEY, () -> VALUE, TTL, false)).isEqualTo(VALUE);

        verify(delegate, times(1)).get(FAIL_OPEN, KEY);
        verify(delegate, never()).get(eq(FAIL_OPEN), any(), any(Duration.class));
        verify(delegate, never()).putIfAbsent(any(), any(), any(), any());
        verify(delegate, never()).retrieve(any(), any());
        verify(delegate, never()).store(any(), any(), any(), any());
    }

    @Test
    void cooldown_이_지나면_다시_Redis_를_써_본다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).put(FAIL_OPEN, KEY, VALUE, TTL);
        assertThatThrownBy(() -> writer.put(FAIL_OPEN, KEY, VALUE, TTL)).isInstanceOf(QueryTimeoutException.class);

        now.addAndGet(COOLDOWN.toNanos());
        given(delegate.get(FAIL_OPEN, KEY)).willReturn(VALUE);

        assertThat(writer.get(FAIL_OPEN, KEY)).isEqualTo(VALUE);
    }

    @Test
    void 삭제는_cooldown_중에도_건너뛰지_않는다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).get(FAIL_OPEN, KEY);
        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY)).isInstanceOf(QueryTimeoutException.class);

        writer.evict(FAIL_OPEN, KEY);

        verify(delegate).evict(FAIL_OPEN, KEY);
    }

    @Test
    void 목록에_없는_캐시는_오류가_나도_건너뛰지_않고_다른_캐시의_cooldown_도_시작하지_않는다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).get(OTHER, KEY);

        assertThatThrownBy(() -> writer.get(OTHER, KEY)).isInstanceOf(QueryTimeoutException.class);
        assertThatThrownBy(() -> writer.get(OTHER, KEY)).isInstanceOf(QueryTimeoutException.class);
        writer.put(FAIL_OPEN, KEY, VALUE, TTL);

        verify(delegate, times(2)).get(OTHER, KEY);
        verify(delegate).put(FAIL_OPEN, KEY, VALUE, TTL);
    }

    @Test
    void cooldown_이_끝나면_동시에_들어온_요청_중_하나만_Redis_를_써_보고_나머지는_계속_건너뛴다() throws Exception {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).put(FAIL_OPEN, KEY, VALUE, TTL);
        assertThatThrownBy(() -> writer.put(FAIL_OPEN, KEY, VALUE, TTL)).isInstanceOf(QueryTimeoutException.class);
        now.addAndGet(COOLDOWN.toNanos());

        // 써 보는 호출은 Redis 응답을 기다리는 중이다. 테스트가 풀어 줄 때까지 붙잡아 두도록, 아래 테스트 쪽 대기(5초)보다 길게 둔다.
        CountDownLatch probeStarted = new CountDownLatch(1);
        CountDownLatch releaseProbe = new CountDownLatch(1);
        given(delegate.get(FAIL_OPEN, KEY)).willAnswer(invocation -> {
            probeStarted.countDown();
            releaseProbe.await(30, TimeUnit.SECONDS);
            return VALUE;
        });

        int requests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<byte[]>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return writer.get(FAIL_OPEN, KEY);
                }));
            }
            start.countDown();
            assertThat(probeStarted.await(5, TimeUnit.SECONDS)).isTrue();

            // 써 보는 호출 하나를 뺀 나머지는 Redis 를 기다리지 않고 미스로 끝난다.
            List<Future<byte[]>> finished = waitUntilDone(results, requests - 1);
            assertThat(finished).hasSize(requests - 1).allSatisfy(f -> assertThat(f.get()).isNull());
            verify(delegate, times(1)).get(FAIL_OPEN, KEY);

            releaseProbe.countDown();
            for (Future<byte[]> result : results) {
                result.get(5, TimeUnit.SECONDS);
            }
        } finally {
            releaseProbe.countDown();
            pool.shutdownNow();
        }

        // 써 본 호출이 성공했으므로 평소대로 돌아간다.
        assertThat(writer.get(FAIL_OPEN, KEY)).isEqualTo(VALUE);
        verify(delegate, times(2)).get(FAIL_OPEN, KEY);
    }

    @Test
    void 써_본_호출이_실패하면_cooldown_을_다시_시작한다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).get(FAIL_OPEN, KEY);
        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY)).isInstanceOf(QueryTimeoutException.class);
        now.addAndGet(COOLDOWN.toNanos());

        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY)).isInstanceOf(QueryTimeoutException.class);
        now.addAndGet(COOLDOWN.toNanos() - 1);

        assertThat(writer.get(FAIL_OPEN, KEY)).isNull();
        verify(delegate, times(2)).get(FAIL_OPEN, KEY);
    }

    @Test
    void valueLoader_의_예외는_cooldown_을_시작하지_않는다() {
        given(delegate.get(eq(FAIL_OPEN), eq(KEY), any(), eq(TTL), eq(false)))
                .willAnswer(invocation -> invocation.<Supplier<byte[]>>getArgument(2).get());
        IllegalStateException loaderFailure = new IllegalStateException("TMDB down");

        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY, () -> {
            throw loaderFailure;
        }, TTL, false)).isSameAs(loaderFailure);

        given(delegate.get(FAIL_OPEN, KEY)).willReturn(VALUE);
        assertThat(writer.get(FAIL_OPEN, KEY)).isEqualTo(VALUE);
    }

    @Test
    void valueLoader_오버로드에서도_Redis_오류는_cooldown_을_시작한다() {
        willThrow(new QueryTimeoutException("timeout"))
                .given(delegate).get(eq(FAIL_OPEN), eq(KEY), any(), eq(TTL), eq(false));

        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY, () -> VALUE, TTL, false))
                .isInstanceOf(QueryTimeoutException.class);

        assertThat(writer.get(FAIL_OPEN, KEY)).isNull();
        verify(delegate, never()).get(FAIL_OPEN, KEY);
    }

    @Test
    void 비동기를_쓸_수_있으면_모든_캐시의_저장을_store_로_보내고_기다리지_않는다() {
        given(delegate.supportsAsyncRetrieve()).willReturn(true);
        given(delegate.store(any(), any(), any(), any())).willReturn(new CompletableFuture<>());

        writer.put(FAIL_OPEN, KEY, VALUE, TTL);
        writer.put(OTHER, KEY, VALUE, TTL);

        verify(delegate).store(FAIL_OPEN, KEY, VALUE, TTL);
        verify(delegate).store(OTHER, KEY, VALUE, TTL);
        verify(delegate, never()).put(any(), any(), any(), any());
    }

    @Test
    void 목록에_없는_캐시의_비동기_저장이_실패하면_WARN_로그만_남기고_건너뛰지_않는다() {
        given(delegate.supportsAsyncRetrieve()).willReturn(true);
        CompletableFuture<Void> pending = new CompletableFuture<>();
        given(delegate.store(OTHER, KEY, VALUE, TTL)).willReturn(pending);
        ListAppender<ILoggingEvent> logs = captureWriterLogs();
        try {
            writer.put(OTHER, KEY, VALUE, TTL);
            // 리액티브 경로처럼 감싼 예외. 로그에는 가장 안쪽 원인이 남아야 한다.
            pending.completeExceptionally(new RedisSystemException("Error in execution",
                    new RedisCommandTimeoutException("Command timed out after 1 second(s)")));

            assertThat(logs.list).singleElement().satisfies(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.WARN);
                assertThat(event.getFormattedMessage())
                        .contains(OTHER, "async store failed", "RedisCommandTimeoutException")
                        .doesNotContain("bypassing");
            });
        } finally {
            detach(logs);
        }

        // cooldown 은 fail-open 캐시에만 있다. 목록에 없는 캐시도, fail-open 캐시도 계속 Redis 를 쓴다.
        writer.get(OTHER, KEY);
        writer.get(FAIL_OPEN, KEY);
        verify(delegate).get(OTHER, KEY);
        verify(delegate).get(FAIL_OPEN, KEY);
    }

    @Test
    void 기본_writer_의_put_은_비동기_저장_실패를_버리지만_래퍼를_거치면_로그가_남는다() {
        // 실제 Spring Data Redis 기본 writer. 리액티브 연결을 얻지 못하면 비동기 저장(store)이 실패한다.
        LettuceConnectionFactory connectionFactory = mock(LettuceConnectionFactory.class);
        given(connectionFactory.getReactiveConnection())
                .willThrow(new RedisConnectionFailureException("Unable to connect to Redis"));
        RedisCacheWriter defaultWriter = RedisCacheWriter.nonLockingRedisCacheWriter(connectionFactory);
        ListAppender<ILoggingEvent> logs = captureWriterLogs();
        try {
            // 위임 writer 만 쓰면 예외도 로그도 없이 사라진다(결과 Future 를 버리므로).
            defaultWriter.put(OTHER, KEY, VALUE, TTL);
            assertThat(defaultWriter.store(OTHER, KEY, VALUE, TTL)).isCompletedExceptionally();

            new FailOpenRedisCacheWriter(defaultWriter, Set.of(FAIL_OPEN), COOLDOWN, now::get)
                    .put(OTHER, KEY, VALUE, TTL);

            assertThat(logs.list).singleElement().satisfies(event -> assertThat(event.getFormattedMessage())
                    .contains(OTHER, "async store failed", "Unable to connect to Redis"));
        } finally {
            detach(logs);
        }
    }

    private static ListAppender<ILoggingEvent> captureWriterLogs() {
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(FailOpenRedisCacheWriter.class)).addAppender(logs);
        return logs;
    }

    private static void detach(ListAppender<ILoggingEvent> logs) {
        ((Logger) LoggerFactory.getLogger(FailOpenRedisCacheWriter.class)).detachAppender(logs);
    }

    @Test
    void 비동기_저장이_실패하면_예외를_던지지_않고_cooldown_을_시작한다() {
        given(delegate.supportsAsyncRetrieve()).willReturn(true);
        CompletableFuture<Void> pending = new CompletableFuture<>();
        given(delegate.store(FAIL_OPEN, KEY, VALUE, TTL)).willReturn(pending);

        writer.put(FAIL_OPEN, KEY, VALUE, TTL);
        // 저장 결과가 나오기 전에는 평소대로 Redis 를 쓴다.
        writer.get(FAIL_OPEN, KEY);
        verify(delegate, times(1)).get(FAIL_OPEN, KEY);

        pending.completeExceptionally(new QueryTimeoutException("timeout"));

        assertThat(writer.get(FAIL_OPEN, KEY)).isNull();
        writer.put(FAIL_OPEN, KEY, VALUE, TTL);
        verify(delegate, times(1)).get(FAIL_OPEN, KEY);
        verify(delegate, times(1)).store(any(), any(), any(), any());
    }

    @Test
    void cooldown_뒤_써_보는_호출이_비동기_저장이면_저장이_끝난_뒤에야_평소대로_돌아간다() {
        willThrow(new QueryTimeoutException("timeout")).given(delegate).get(FAIL_OPEN, KEY);
        assertThatThrownBy(() -> writer.get(FAIL_OPEN, KEY)).isInstanceOf(QueryTimeoutException.class);
        now.addAndGet(COOLDOWN.toNanos());
        given(delegate.supportsAsyncRetrieve()).willReturn(true);
        CompletableFuture<Void> probe = new CompletableFuture<>();
        given(delegate.store(FAIL_OPEN, KEY, VALUE, TTL)).willReturn(probe);

        writer.put(FAIL_OPEN, KEY, VALUE, TTL);
        // 결과가 나오기 전에는 다른 요청이 계속 건너뛴다.
        assertThat(writer.get(FAIL_OPEN, KEY)).isNull();
        verify(delegate, times(1)).get(FAIL_OPEN, KEY);

        probe.complete(null);
        willReturn(VALUE).given(delegate).get(FAIL_OPEN, KEY);

        assertThat(writer.get(FAIL_OPEN, KEY)).isEqualTo(VALUE);
    }

    /** 완료된 Future 가 {@code expected} 개가 될 때까지 기다린다(최대 5초). */
    private static List<Future<byte[]>> waitUntilDone(List<Future<byte[]>> futures, int expected)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        List<Future<byte[]>> done = List.of();
        while (System.nanoTime() < deadline) {
            done = futures.stream().filter(Future::isDone).toList();
            if (done.size() >= expected) {
                return done;
            }
            Thread.sleep(10);
        }
        return done;
    }
}
