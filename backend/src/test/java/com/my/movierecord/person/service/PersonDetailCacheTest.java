package com.my.movierecord.person.service;

import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbPersonDetail;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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

import static com.my.movierecord.person.service.PersonDetailFixtures.person;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@link PersonDetailService} 캐시 동작. 운영과 같은 {@link CacheConfig}(오류 처리기 포함)에 메모리 캐시를 붙여
 * 성공 응답만 캐시되고 오류는 캐시되지 않는지 확인한다.
 */
@SpringJUnitConfig(PersonDetailCacheTest.Config.class)
class PersonDetailCacheTest {

    @Configuration
    @Import({CacheConfig.class, PersonDetailService.class})
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    PersonDetailService service;

    @Autowired
    CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void 같은_인물은_두_번째부터_캐시에서_준다() {
        given(tmdbClient.getPersonDetail(287L)).willReturn(person(287L));

        PersonDetail first = service.getPerson(287L);
        PersonDetail second = service.getPerson(287L);

        assertThat(second).isEqualTo(first);
        assertThat(second.getName()).isEqualTo("인물 287");
        verify(tmdbClient, times(1)).getPersonDetail(287L);
    }

    @Test
    void 다른_인물은_따로_캐시된다() {
        given(tmdbClient.getPersonDetail(1L)).willReturn(person(1L));
        given(tmdbClient.getPersonDetail(2L)).willReturn(person(2L));

        assertThat(service.getPerson(1L).getId()).isEqualTo(1L);
        assertThat(service.getPerson(2L).getId()).isEqualTo(2L);
        assertThat(service.getPerson(1L).getId()).isEqualTo(1L);

        verify(tmdbClient, times(1)).getPersonDetail(1L);
        verify(tmdbClient, times(1)).getPersonDetail(2L);
    }

    @Test
    void 인물_없음은_캐시하지_않는다() {
        given(tmdbClient.getPersonDetail(5L)).willReturn(null).willReturn(person(5L));

        assertThatThrownBy(() -> service.getPerson(5L)).isInstanceOf(ContentNotFoundException.class);
        assertThat(service.getPerson(5L).getId()).isEqualTo(5L);

        verify(tmdbClient, times(2)).getPersonDetail(5L);
    }

    @Test
    void TMDB_오류는_캐시하지_않는다() {
        given(tmdbClient.getPersonDetail(7L))
                .willThrow(new ExternalApiClientException("tmdb", 404, "not found"))
                .willThrow(new ExternalApiClientException("tmdb", 401, "unauthorized"))
                .willThrow(new ExternalApiTransientException("tmdb", 503, "unavailable"))
                .willReturn(person(7L));

        assertThatThrownBy(() -> service.getPerson(7L)).isInstanceOf(ExternalApiClientException.class);
        assertThatThrownBy(() -> service.getPerson(7L)).isInstanceOf(ExternalApiClientException.class);
        assertThatThrownBy(() -> service.getPerson(7L)).isInstanceOf(ExternalApiTransientException.class);
        assertThat(service.getPerson(7L).getId()).isEqualTo(7L);
        assertThat(service.getPerson(7L).getId()).isEqualTo(7L);

        // 오류 세 번은 매번 TMDB 로 가고, 성공 뒤에는 캐시에서 준다.
        verify(tmdbClient, times(4)).getPersonDetail(7L);
        assertThat(cacheManager.getCache(PersonDetailService.CACHE).get(7L)).isNotNull();
    }

    @Test
    void id나_이름이_없는_깨진_응답은_502용_예외로_끝나고_캐시하지_않는다() {
        given(tmdbClient.getPersonDetail(8L))
                .willReturn(new TmdbPersonDetail(null, "이름", null, null, null, null, null, List.of()))
                .willReturn(new TmdbPersonDetail(8L, null, null, null, null, null, null, List.of()))
                .willReturn(person(8L));

        assertThatThrownBy(() -> service.getPerson(8L)).isInstanceOf(ExternalApiClientException.class)
                .extracting(e -> ((ExternalApiClientException) e).getStatus()).isNull();
        assertThatThrownBy(() -> service.getPerson(8L)).isInstanceOf(ExternalApiClientException.class);
        assertThat(service.getPerson(8L).getId()).isEqualTo(8L);
        assertThat(service.getPerson(8L).getId()).isEqualTo(8L);

        verify(tmdbClient, times(3)).getPersonDetail(8L);
    }

    @Test
    void 필모그래피_0편은_정상_응답으로_캐시한다() {
        given(tmdbClient.getPersonDetail(10L))
                .willReturn(new TmdbPersonDetail(10L, "신인", null, null, null, null, null, List.of()));

        assertThat(service.getPerson(10L).getFilmography()).isEmpty();
        assertThat(service.getPerson(10L).getFilmography()).isEmpty();

        verify(tmdbClient, times(1)).getPersonDetail(10L);
    }

    @Test
    void 같은_인물_동시_미스는_TMDB_를_한_번만_부른다() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        given(tmdbClient.getPersonDetail(9L)).willAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return person(9L);
        });

        List<Future<PersonDetail>> results = runConcurrently(5, entered, release, () -> service.getPerson(9L));

        for (Future<PersonDetail> result : results) {
            assertThat(result.get(5, TimeUnit.SECONDS).getId()).isEqualTo(9L);
        }
        verify(tmdbClient, times(1)).getPersonDetail(9L);
    }

    @Test
    void 동시_미스_중_TMDB_오류는_기다리던_요청에도_같은_예외로_전달되고_캐시하지_않는다() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        given(tmdbClient.getPersonDetail(11L)).willAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            throw new ExternalApiTransientException("tmdb", 503, "unavailable");
        });

        List<Future<PersonDetail>> results = runConcurrently(3, entered, release, () -> service.getPerson(11L));

        for (Future<PersonDetail> result : results) {
            Throwable thrown = catchThrowable(() -> result.get(5, TimeUnit.SECONDS));
            assertThat(thrown).hasCauseInstanceOf(ExternalApiTransientException.class);
        }
        verify(tmdbClient, times(1)).getPersonDetail(11L);
        assertThat(cacheManager.getCache(PersonDetailService.CACHE).get(11L)).isNull();
    }

    /**
     * 첫 요청이 TMDB 호출 안에서 멈춘 동안 나머지 요청이 모두 진행 중 호출을 기다리게(WAITING) 한 뒤 풀어 준다.
     * 이렇게 해야 늦게 온 요청이 캐시 저장 뒤에 도착해 우연히 통과하는 경우를 배제할 수 있다.
     */
    private static <T> List<Future<T>> runConcurrently(int count, CountDownLatch entered, CountDownLatch release,
                                                       java.util.concurrent.Callable<T> call) throws Exception {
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
