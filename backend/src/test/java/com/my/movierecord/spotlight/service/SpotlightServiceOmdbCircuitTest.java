package com.my.movierecord.spotlight.service;

import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.omdb.dto.OmdbRating;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.repository.SpotlightHistoryRepository;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbDiscoverItem;
import com.my.movierecord.tmdb.dto.TmdbDiscoverResponse;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * OMDb 서킷이 열려 있으면 스포트라이트 후보 탐색을 바로 멈추고, 그때 나온 덜 채워진 결과는
 * {@code todaySpotlight} 캐시에 남기지 않는지 실제 캐시 프록시로 검증한다.
 */
@SpringJUnitConfig
class SpotlightServiceOmdbCircuitTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 9);
    private static final List<OmdbRating> GOOD = List.of(new OmdbRating("IMDb", "8.1/10", "rating-imdb"));

    @Configuration
    @EnableCaching
    static class Config {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            return CircuitBreakerRegistry.ofDefaults();
        }

        @Bean
        SpotlightService spotlightService(TmdbClient tmdbClient, OmdbClient omdbClient,
                SpotlightHistoryRepository repository, CircuitBreakerRegistry circuitBreakerRegistry) {
            return new SpotlightService(tmdbClient, omdbClient, repository,
                    new TmdbImageUrlProvider("https://image.test"), circuitBreakerRegistry);
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    OmdbClient omdbClient;

    @MockitoBean
    SpotlightHistoryRepository repository;

    @Autowired
    SpotlightService spotlightService;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    CacheManager cacheManager;

    private CircuitBreaker omdbCircuit() {
        return circuitBreakerRegistry.circuitBreaker(OmdbClient.INSTANCE);
    }

    @BeforeEach
    void setUp() {
        omdbCircuit().reset();
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());

        List<TmdbDiscoverItem> items = LongStream.rangeClosed(1, 5)
                .mapToObj(id -> new TmdbDiscoverItem(id, "제목" + id, "Title" + id, "줄거리", null, null,
                        "2020-01-01", 8.0, 1000))
                .toList();
        given(tmdbClient.discoverHighRated(anyInt())).willReturn(new TmdbDiscoverResponse(items, 3));
        given(tmdbClient.getMovieDetail(anyLong())).willAnswer(inv -> detail(inv.getArgument(0)));
        given(repository.findTopByOrderBySelectedAtDesc()).willReturn(Optional.empty());
        given(repository.save(any())).willAnswer(inv -> inv.getArgument(0));
    }

    private static TmdbMovieDetail detail(Long id) {
        return new TmdbMovieDetail(id, "제목", "Title", null, "줄거리", null, null, null, null,
                "2020-01-01", 120, List.of(), 8.0, 1000, "en", List.of(), "tt" + id);
    }

    @Test
    void 서킷이_처음부터_열려_있으면_TMDB_상세와_OMDb를_부르지_않고_결과를_캐시하지_않는다() {
        omdbCircuit().transitionToOpenState();

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();
        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        verify(tmdbClient, never()).getMovieDetail(anyLong());
        verify(omdbClient, never()).getRatings(anyString());
        // 캐시하지 않았으므로 두 번 다 메서드 본문이 돈다.
        verify(repository, times(2)).findTopByOrderBySelectedAtDesc();
    }

    @Test
    void 강제로_열린_서킷도_후보_탐색을_멈춘다() {
        omdbCircuit().transitionToForcedOpenState();

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        verify(tmdbClient, never()).getMovieDetail(anyLong());
    }

    @Test
    void 탐색_중에_서킷이_열리면_남은_후보의_TMDB_상세를_부르지_않는다() {
        given(omdbClient.getRatings(anyString())).willAnswer(inv -> {
            omdbCircuit().transitionToOpenState();
            return List.of();
        });

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        // 후보가 5편이고 최대 10페이지를 도는데, 서킷이 열린 뒤에는 한 편도 더 보지 않는다.
        verify(tmdbClient, times(1)).getMovieDetail(anyLong());
        verify(omdbClient, times(1)).getRatings(anyString());
    }

    @Test
    void 첫_슬롯만_채운_뒤_서킷이_열린_결과는_캐시하지_않고_서킷이_닫히면_다시_채워_캐시한다() {
        given(omdbClient.getRatings(anyString())).willAnswer(inv -> {
            omdbCircuit().transitionToOpenState();
            return GOOD;
        });

        List<SpotlightDto> partial = spotlightService.getSpotlights(DATE);
        assertThat(partial).hasSize(1);

        // 다시 스텁할 때 given(...) 안의 호출이 앞 답변(서킷 열기)을 실행하므로 스텁을 바꾼 뒤 서킷을 닫는다.
        given(omdbClient.getRatings(anyString())).willReturn(GOOD);
        omdbCircuit().reset();

        assertThat(spotlightService.getSpotlights(DATE)).hasSize(3);
        assertThat(spotlightService.getSpotlights(DATE)).hasSize(3);

        // 1회차(덜 채워짐, 캐시 안 함) + 2회차(3편, 캐시) — 3회차는 캐시에서 나온다.
        verify(repository, times(2)).findTopByOrderBySelectedAtDesc();
    }

    @Test
    void 서킷이_닫혀_있는데_품질_조건을_못_채운_결과는_예전처럼_캐시한다() {
        given(omdbClient.getRatings(anyString())).willReturn(List.of());

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();
        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        // 요청마다 최대 10페이지 탐색이 반복되지 않도록 한 번만 돈다.
        verify(repository, times(1)).findTopByOrderBySelectedAtDesc();
    }
}
