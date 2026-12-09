package com.my.movierecord.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.cache.RedisCacheWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** Redis 오류 뒤 cooldown 동안 fail-open 캐시의 조회·저장을 건너뛰는지(요청당 타임아웃을 한 번만 기다리는지). */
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
}
