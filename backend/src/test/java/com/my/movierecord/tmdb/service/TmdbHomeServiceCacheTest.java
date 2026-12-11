package com.my.movierecord.tmdb.service;

import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.UpcomingCandidate;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** nowPlaying·upcomingMovies 캐시가 실패 fallback 의 빈 목록을 저장하지 않는지, 동시 미스를 한 번만 계산하는지 실제 캐시 프록시로 검증한다. */
@SpringJUnitConfig
class TmdbHomeServiceCacheTest {

    @Configuration
    @EnableCaching
    static class Config {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        TmdbHomeService tmdbHomeService(TmdbClient tmdbClient) {
            return new TmdbHomeService(tmdbClient, Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of("Asia/Seoul")));
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    TmdbHomeService tmdbHomeService;

    @Autowired
    CacheManager cacheManager;

    /** 테스트들이 같은 컨텍스트(같은 캐시)를 쓰므로 앞 테스트가 남긴 값을 지운다. */
    @BeforeEach
    void clearCaches() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void nowPlaying_빈_목록은_캐시하지_않고_성공한_목록만_캐시한다() {
        List<NowPlayingItem> playing = List.of(new NowPlayingItem(1L, "제목", "Title", null, null));
        given(tmdbClient.getNowPlaying()).willReturn(List.of(), playing);

        assertThat(tmdbHomeService.getNowPlaying()).isEmpty();
        assertThat(tmdbHomeService.getNowPlaying()).isEqualTo(playing);
        assertThat(tmdbHomeService.getNowPlaying()).isEqualTo(playing);

        verify(tmdbClient, times(2)).getNowPlaying();
    }

    @Test
    void upcoming_빈_목록은_캐시하지_않고_성공한_목록만_캐시한다() {
        UpcomingCandidate candidate =
                new UpcomingCandidate(1L, "제목", "Title", null, null, LocalDate.of(2026, 12, 20));
        given(tmdbClient.getUpcoming()).willReturn(List.of(), List.of(candidate));

        assertThat(tmdbHomeService.getUpcoming()).isEmpty();
        assertThat(tmdbHomeService.getUpcoming()).extracting(UpcomingItem::id).containsExactly(1L);
        assertThat(tmdbHomeService.getUpcoming()).extracting(UpcomingItem::id).containsExactly(1L);

        verify(tmdbClient, times(2)).getUpcoming();
    }

    @Test
    void upcoming_동시_미스는_TMDB_를_한_번만_부른다() throws Exception {
        UpcomingCandidate candidate =
                new UpcomingCandidate(2L, "제목", "Title", null, null, LocalDate.of(2026, 12, 20));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        given(tmdbClient.getUpcoming()).willAnswer(invocation -> {
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
            return List.of(candidate);
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<List<UpcomingItem>> first = pool.submit(tmdbHomeService::getUpcoming);
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            Future<List<UpcomingItem>> second = pool.submit(tmdbHomeService::getUpcoming);
            // 두 번째 호출이 계산 중인 첫 호출을 기다리게 한 뒤 풀어 준다.
            Thread.sleep(200);
            release.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).extracting(UpcomingItem::id).containsExactly(2L);
            assertThat(second.get(5, TimeUnit.SECONDS)).extracting(UpcomingItem::id).containsExactly(2L);
        } finally {
            pool.shutdownNow();
        }
        verify(tmdbClient, times(1)).getUpcoming();
    }
}
