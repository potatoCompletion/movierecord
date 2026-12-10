package com.my.movierecord.spotlight.service;

import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.omdb.dto.OmdbRating;
import com.my.movierecord.spotlight.domain.SpotlightHistory;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.repository.SpotlightHistoryRepository;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbDiscoverItem;
import com.my.movierecord.tmdb.dto.TmdbDiscoverResponse;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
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
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * OMDb 서킷이 닫혀 있지 않으면 스포트라이트가 외부 API 를 부르지 않고 바로 폴백하고, 그때 나온 덜 채워진 결과는
 * {@code todaySpotlight} 캐시에 남기지 않는지 실제 캐시 프록시로 검증한다. 같은 날짜 이력 중복 저장 방지도 본다.
 *
 * <p>23시 워밍 경로({@code warmSpotlights})만 HALF_OPEN 시험 호출을 쓰는 것도 본다. 이 테스트들은 목 OMDb 클라이언트의
 * 응답을 실제 서킷에 통과시켜({@link #throughCircuit}) 시험 호출 결과에 따라 서킷이 닫히거나 다시 열리게 한다.
 */
@SpringJUnitConfig
class SpotlightServiceOmdbCircuitTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 9);
    private static final List<OmdbRating> GOOD = List.of(new OmdbRating("IMDb", "8.1/10", "rating-imdb"));
    private static final int HALF_OPEN_PERMITS = 3;

    @Configuration
    @EnableCaching
    static class Config {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            // 운영 설정(application.properties)과 같은 HALF_OPEN 시험 호출 허용 수.
            return CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                    .permittedNumberOfCallsInHalfOpenState(HALF_OPEN_PERMITS)
                    .build());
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
        given(repository.findFirstBySelectedAtOrderByIdAsc(any())).willReturn(Optional.empty());
        given(repository.findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(any())).willReturn(Optional.empty());
        given(repository.save(any())).willAnswer(inv -> inv.getArgument(0));
    }

    private static TmdbMovieDetail detail(Long id) {
        return new TmdbMovieDetail(id, "제목", "Title", null, "줄거리", null, null, null, null,
                "2020-01-01", 120, List.of(), 8.0, 1000, "en", List.of(), "tt" + id);
    }

    private static SpotlightHistory history(long tmdbId, LocalDate selectedAt) {
        return SpotlightHistory.builder().tmdbId(tmdbId).title("이력" + tmdbId).selectedAt(selectedAt).build();
    }

    private void toHalfOpen() {
        omdbCircuit().transitionToOpenState();
        omdbCircuit().transitionToHalfOpenState();
    }

    /**
     * 실제 {@link OmdbClient#getRatings} 처럼 서킷을 거쳐 {@code upstream} 을 부르고, 거절({@code CallNotPermittedException})과
     * 실패는 클라이언트 폴백처럼 빈 평점으로 바꾼다.
     */
    private Answer<List<OmdbRating>> throughCircuit(Supplier<List<OmdbRating>> upstream) {
        return inv -> {
            try {
                return omdbCircuit().executeSupplier(upstream);
            } catch (RuntimeException e) {
                return List.of();
            }
        };
    }

    /** 그 날짜 이력이 없을 때 메서드 본문이 돈 횟수(캐시를 거치지 않은 횟수). */
    private void verifyComputedWithoutHistory(int times) {
        verify(repository, times(times)).findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(DATE);
    }

    @Test
    void 서킷이_열려_있으면_TMDB와_OMDb를_전혀_부르지_않고_결과를_캐시하지_않는다() {
        omdbCircuit().transitionToOpenState();

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();
        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        // total_pages 조회(discover)도 하지 않는다.
        verifyNoInteractions(tmdbClient, omdbClient);
        verify(repository, never()).save(any());
        verifyComputedWithoutHistory(2);
    }

    @Test
    void 강제로_열린_서킷도_TMDB를_부르지_않는다() {
        omdbCircuit().transitionToForcedOpenState();

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        verifyNoInteractions(tmdbClient, omdbClient);
    }

    @Test
    void HALF_OPEN_에서는_시험_호출을_쓰지_않고_전날_이력으로_폴백하며_캐시하지_않는다() {
        given(repository.findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(DATE))
                .willReturn(Optional.of(history(9L, DATE.minusDays(1))));
        omdbCircuit().transitionToOpenState();
        omdbCircuit().transitionToHalfOpenState();

        List<SpotlightDto> first = spotlightService.getSpotlights(DATE);
        assertThat(first).hasSize(1);
        assertThat(first.get(0).tmdbId()).isEqualTo(9L);
        assertThat(spotlightService.getSpotlights(DATE)).hasSize(1);

        verifyNoInteractions(tmdbClient, omdbClient);
        verifyComputedWithoutHistory(2);
        assertThat(omdbCircuit().getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
    }

    @Test
    void 워밍은_HALF_OPEN_에서_시험_호출로_OMDb를_부르고_서킷이_닫히면_계속_골라_3편을_캐시한다() {
        // 앞의 두 호출은 성공이지만 평점이 없어 후보가 탈락하고, 그다음부터 품질을 통과한다.
        AtomicInteger calls = new AtomicInteger();
        given(omdbClient.getRatings(anyString())).willAnswer(throughCircuit(
                () -> calls.incrementAndGet() <= 2 ? List.of() : GOOD));
        toHalfOpen();

        assertThat(spotlightService.warmSpotlights(DATE)).hasSize(3);

        // 시험 호출 3번이 성공해 서킷이 닫힌 뒤에도 허용 수를 넘겨 계속 골랐다.
        assertThat(omdbCircuit().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        verify(omdbClient, times(5)).getRatings(anyString());
        verify(repository, times(1)).save(any());
        // 같은 캐시 항목이라 다음 홈 요청은 캐시에서 나온다.
        assertThat(spotlightService.getSpotlights(DATE)).hasSize(3);
        verifyComputedWithoutHistory(1);
    }

    @Test
    void 워밍_시험_호출이_실패하면_허용_수만큼만_부르고_서킷이_다시_열려_전날_이력으로_폴백하며_캐시하지_않는다() {
        given(repository.findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(DATE))
                .willReturn(Optional.of(history(9L, DATE.minusDays(1))));
        given(omdbClient.getRatings(anyString())).willAnswer(throughCircuit(() -> {
            throw new IllegalStateException("OMDb 장애");
        }));
        toHalfOpen();

        List<SpotlightDto> first = spotlightService.warmSpotlights(DATE);
        assertThat(first).hasSize(1);
        assertThat(first.get(0).tmdbId()).isEqualTo(9L);
        assertThat(omdbCircuit().getState()).isEqualTo(CircuitBreaker.State.OPEN);
        verify(omdbClient, times(HALF_OPEN_PERMITS)).getRatings(anyString());

        // 덜 채워진 결과는 캐시되지 않아 다시 계산되지만, 서킷이 열려 있어 OMDb 는 더 부르지 않는다.
        assertThat(spotlightService.warmSpotlights(DATE)).hasSize(1);
        verifyComputedWithoutHistory(2);
        verify(omdbClient, times(HALF_OPEN_PERMITS)).getRatings(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void 시험_허가를_다른_요청이_모두_가져가도_워밍은_허용_수만큼만_시도하고_멈추며_캐시하지_않는다() {
        given(omdbClient.getRatings(anyString())).willAnswer(throughCircuit(() -> GOOD));
        toHalfOpen();
        // 상세 화면 요청들이 시험 허가를 모두 가져가 아직 끝나지 않은 상황.
        for (int i = 0; i < HALF_OPEN_PERMITS; i++) {
            assertThat(omdbCircuit().tryAcquirePermission()).isTrue();
        }

        assertThat(spotlightService.warmSpotlights(DATE)).isEmpty();

        // 거절된 호출은 클라이언트 폴백으로 빈 평점이 되어 후보가 탈락하고, 허용 수만큼 시도한 뒤 멈춘다.
        verify(omdbClient, times(HALF_OPEN_PERMITS)).getRatings(anyString());
        verify(tmdbClient, times(HALF_OPEN_PERMITS)).getMovieDetail(anyLong());
        assertThat(omdbCircuit().getMetrics().getNumberOfNotPermittedCalls()).isEqualTo(HALF_OPEN_PERMITS);
        assertThat(omdbCircuit().getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
        verify(repository, never()).save(any());

        // 캐시하지 않았으므로 홈 요청이 다시 계산하지만, 홈 경로는 HALF_OPEN 에서 OMDb 를 부르지 않는다.
        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();
        verifyComputedWithoutHistory(2);
        verify(omdbClient, times(HALF_OPEN_PERMITS)).getRatings(anyString());
    }

    @Test
    void 워밍도_서킷이_열려_있으면_TMDB와_OMDb를_부르지_않고_캐시하지_않는다() {
        omdbCircuit().transitionToOpenState();

        assertThat(spotlightService.warmSpotlights(DATE)).isEmpty();
        assertThat(spotlightService.warmSpotlights(DATE)).isEmpty();

        verifyNoInteractions(tmdbClient, omdbClient);
        verifyComputedWithoutHistory(2);
    }

    @Test
    void 워밍도_강제로_열린_서킷에서는_TMDB와_OMDb를_부르지_않는다() {
        omdbCircuit().transitionToForcedOpenState();

        assertThat(spotlightService.warmSpotlights(DATE)).isEmpty();

        verifyNoInteractions(tmdbClient, omdbClient);
    }

    @Test
    void 오늘_이력이_있고_HALF_OPEN_이면_워밍은_시험_호출로_보조_슬라이드를_채운다() {
        given(repository.findFirstBySelectedAtOrderByIdAsc(DATE)).willReturn(Optional.of(history(7L, DATE)));
        given(omdbClient.getRatings(anyString())).willAnswer(throughCircuit(() -> GOOD));
        toHalfOpen();

        List<SpotlightDto> result = spotlightService.warmSpotlights(DATE);

        assertThat(result).hasSize(3);
        assertThat(result.get(0).tmdbId()).isEqualTo(7L);
        verify(omdbClient, times(2)).getRatings(anyString());
        verify(repository, never()).save(any());
    }

    @Test
    void 오늘_이력이_있고_서킷이_열려_있으면_보조_슬라이드_없이_이력만_주고_캐시하지_않는다() {
        given(repository.findFirstBySelectedAtOrderByIdAsc(DATE)).willReturn(Optional.of(history(7L, DATE)));
        omdbCircuit().transitionToOpenState();

        List<SpotlightDto> first = spotlightService.getSpotlights(DATE);
        assertThat(first).hasSize(1);
        assertThat(first.get(0).tmdbId()).isEqualTo(7L);
        assertThat(spotlightService.getSpotlights(DATE)).hasSize(1);

        verifyNoInteractions(tmdbClient, omdbClient);
        verify(repository, times(2)).findFirstBySelectedAtOrderByIdAsc(DATE);
        verify(repository, never()).findFirstBySelectedAtBeforeOrderBySelectedAtDescIdDesc(any());
    }

    @Test
    void 오늘_이력이_있고_서킷이_닫혀_있으면_보조_슬라이드를_채워_캐시한다() {
        given(repository.findFirstBySelectedAtOrderByIdAsc(DATE)).willReturn(Optional.of(history(7L, DATE)));
        given(omdbClient.getRatings(anyString())).willReturn(GOOD);

        assertThat(spotlightService.getSpotlights(DATE)).hasSize(3);
        assertThat(spotlightService.getSpotlights(DATE)).hasSize(3);

        verify(repository, times(1)).findFirstBySelectedAtOrderByIdAsc(DATE);
        verify(repository, never()).save(any());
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
        verifyComputedWithoutHistory(2);
    }

    @Test
    void 서킷이_닫혀_있는데_품질_조건을_못_채운_결과는_예전처럼_캐시한다() {
        given(omdbClient.getRatings(anyString())).willReturn(List.of());

        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();
        assertThat(spotlightService.getSpotlights(DATE)).isEmpty();

        // 요청마다 최대 10페이지 탐색이 반복되지 않도록 한 번만 돈다.
        verifyComputedWithoutHistory(1);
    }

    @Test
    void 저장_직전에_같은_날짜_이력이_생겼으면_새로_저장하지_않고_그_이력을_첫_슬라이드로_쓴다() {
        given(omdbClient.getRatings(anyString())).willReturn(GOOD);
        // 처음 조회 때는 없고, 저장 직전 재확인 때는 다른 요청이 저장해 둔 이력이 보인다.
        given(repository.findFirstBySelectedAtOrderByIdAsc(DATE))
                .willReturn(Optional.empty(), Optional.of(history(42L, DATE)));

        List<SpotlightDto> result = spotlightService.getSpotlights(DATE);

        verify(repository, never()).save(any());
        assertThat(result).hasSize(3);
        assertThat(result.get(0).tmdbId()).isEqualTo(42L);
        // 보조 슬라이드에 같은 영화가 다시 나오지 않는다.
        assertThat(result.stream().map(SpotlightDto::tmdbId)).doesNotHaveDuplicates();
    }

    @Test
    void 동시에_캐시_미스가_나도_같은_날짜_이력은_한_번만_저장한다() throws Exception {
        given(omdbClient.getRatings(anyString())).willReturn(GOOD);
        List<SpotlightHistory> store = new CopyOnWriteArrayList<>();
        given(repository.findFirstBySelectedAtOrderByIdAsc(DATE))
                .willAnswer(inv -> store.stream().findFirst());
        given(repository.save(any())).willAnswer(inv -> {
            SpotlightHistory h = inv.getArgument(0);
            store.add(h);
            return h;
        });

        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<List<SpotlightDto>>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return spotlightService.getSpotlights(DATE);
                }));
            }
            start.countDown();
            for (Future<List<SpotlightDto>> f : futures) {
                assertThat(f.get(10, TimeUnit.SECONDS)).isNotEmpty();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(store).hasSize(1);
    }
}
