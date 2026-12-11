package com.my.movierecord.content.service;

import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@link MovieDetailService} 캐시 동작. 운영과 같은 {@link CacheConfig}(오류 처리기 포함)에 메모리 캐시를 붙여
 * 성공 응답만 캐시되고 오류는 캐시되지 않는지, 동시 미스가 TMDB 를 한 번만 부르는지 확인한다.
 */
@SpringJUnitConfig(MovieDetailCacheTest.Config.class)
class MovieDetailCacheTest {

    @Configuration
    @Import({CacheConfig.class, MovieDetailService.class})
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    MovieDetailService service;

    @Autowired
    CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    static TmdbMovieDetail movie(long id) {
        return new TmdbMovieDetail(id, "영화 " + id, "Movie " + id, null, null, null, null, null, null, null, null,
                List.of(), 7.0, 10, null, List.of(), null);
    }

    @Test
    void 같은_영화는_두_번째부터_캐시에서_준다() {
        given(tmdbClient.getMovieDetail(1L)).willReturn(movie(1L));

        TmdbMovieDetail first = service.getMovie(1L);
        TmdbMovieDetail second = service.getMovie(1L);

        assertThat(second).isEqualTo(first);
        verify(tmdbClient, times(1)).getMovieDetail(1L);
    }

    @Test
    void 영화_없음과_깨진_응답은_캐시하지_않는다() {
        given(tmdbClient.getMovieDetail(5L))
                .willReturn(null)
                .willReturn(new TmdbMovieDetail(5L, null, null, null, null, null, null, null, null, null, null,
                        List.of(), null, null, null, List.of(), null))
                .willReturn(movie(5L));

        assertThatThrownBy(() -> service.getMovie(5L)).isInstanceOf(ContentNotFoundException.class);
        assertThatThrownBy(() -> service.getMovie(5L)).isInstanceOf(ExternalApiClientException.class)
                .extracting(e -> ((ExternalApiClientException) e).getStatus()).isNull();
        assertThat(service.getMovie(5L).title()).isEqualTo("영화 5");
        assertThat(service.getMovie(5L).title()).isEqualTo("영화 5");

        verify(tmdbClient, times(3)).getMovieDetail(5L);
    }

    @Test
    void TMDB_오류는_캐시하지_않는다() {
        given(tmdbClient.getMovieDetail(7L))
                .willThrow(new ExternalApiClientException("tmdb", 404, "not found"))
                .willThrow(new ExternalApiTransientException("tmdb", 503, "unavailable"))
                .willReturn(movie(7L));

        assertThatThrownBy(() -> service.getMovie(7L)).isInstanceOf(ExternalApiClientException.class);
        assertThatThrownBy(() -> service.getMovie(7L)).isInstanceOf(ExternalApiTransientException.class);
        assertThat(service.getMovie(7L).id()).isEqualTo(7L);
        assertThat(service.getMovie(7L).id()).isEqualTo(7L);

        verify(tmdbClient, times(3)).getMovieDetail(7L);
        assertThat(cacheManager.getCache(MovieDetailService.CACHE).get(7L)).isNotNull();
    }

    /** 상세 화면은 영화 상세와 예매 링크를 거의 동시에 요청한다. 둘이 같이 캐시 미스여도 TMDB 는 한 번만 부른다. */
    @Test
    void 같은_영화_동시_미스는_TMDB_를_한_번만_부른다() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        given(tmdbClient.getMovieDetail(9L)).willAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return movie(9L);
        });

        List<Future<TmdbMovieDetail>> results = runConcurrently(3, entered, release, () -> service.getMovie(9L));

        for (Future<TmdbMovieDetail> result : results) {
            assertThat(result.get(5, TimeUnit.SECONDS).id()).isEqualTo(9L);
        }
        verify(tmdbClient, times(1)).getMovieDetail(9L);
    }

    /** 첫 요청이 TMDB 호출 안에서 멈춘 동안 나머지 요청이 진행 중 호출을 기다리게(WAITING) 한 뒤 풀어 준다. */
    private static <T> List<Future<T>> runConcurrently(int count, CountDownLatch entered, CountDownLatch release,
                                                       Callable<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            List<Thread> threads = new ArrayList<>();
            List<Future<T>> results = new ArrayList<>();
            results.add(pool.submit(call));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            for (int i = 1; i < count; i++) {
                results.add(pool.submit(() -> {
                    synchronized (threads) {
                        threads.add(Thread.currentThread());
                    }
                    return call.call();
                }));
            }
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (!allWaiting(threads, count - 1)) {
                assertThat(System.nanoTime()).as("waiters did not block in time").isLessThan(deadline);
                Thread.sleep(10);
            }
            release.countDown();
            return results;
        } finally {
            pool.shutdown();
        }
    }

    private static boolean allWaiting(List<Thread> threads, int expected) {
        synchronized (threads) {
            return threads.size() == expected
                    && threads.stream().allMatch(t -> t.getState() == Thread.State.WAITING);
        }
    }
}
