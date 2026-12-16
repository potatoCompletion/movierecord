package com.my.movierecord.content.api;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.service.BookingLinkService;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.content.service.ContentDetailApiService;
import com.my.movierecord.content.service.MovieDetailService;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.omdb.dto.OmdbRating;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbGenreItem;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.dto.TmdbTvDetail;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/movies/{movieId}}, {@code GET /api/movies/{movieId}/ratings},
 * {@code GET /api/movies/{movieId}/booking-links}, {@code GET /api/tv/{tvId}}, {@code GET /api/tv/{tvId}/ratings} 계약 테스트.
 * 실제 {@code SecurityConfig}로 비로그인 요청을 보내고 응답이 {@code api/openapi.yaml}과 맞는지 검증한다.
 * 이 슬라이스에는 캐시가 없다(캐시 동작은 {@code MovieDetailCacheTest}).
 */
@WebMvcTest(ContentApiController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, ContentDetailApiService.class, MovieDetailService.class})
@ActiveProfiles("test")
class ContentApiContractTest {

    private static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    private static final Duration TMDB_OPEN_STATE_WAIT = Duration.ofSeconds(30);

    /** OMDb 가 응답하지 않는 상황을 흉내 내는 대기. 상세 본문이 이만큼 기다리면 실패다. */
    private static final Duration OMDB_STALL = Duration.ofSeconds(5);

    @TestConfiguration
    static class CircuitBreakerTestConfig {
        @Bean
        CircuitBreakerRegistry circuitBreakerRegistry() {
            CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
            registry.circuitBreaker("tmdbApi",
                    CircuitBreakerConfig.custom().waitDurationInOpenState(TMDB_OPEN_STATE_WAIT).build());
            return registry;
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    OmdbClient omdbClient;

    @MockitoBean
    WatchRecordRepository watchRecordRepository;

    @MockitoBean
    BookingLinkService bookingLinkService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    static TmdbMovieDetail movie(long id) {
        return new TmdbMovieDetail(id, "인셉션", "Inception", "", "꿈속의 꿈", "/p.jpg", "/b.jpg",
                "https://image.tmdb.org/t/p/w342/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg", "2010-07-15", 148,
                List.of(new TmdbGenreItem(28L, "액션"), new TmdbGenreItem(878L, "SF")), 8.369, 37000, "en",
                List.of("United States of America"), "tt1375666");
    }

    // ===== GET /api/movies/{movieId} =====

    @Test
    void 영화_상세_200_스펙과_일치() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        WatchRecord first = WatchRecordFixture.createWatchRecordWithId(11L);
        WatchRecord second = WatchRecordFixture.createWatchRecordWithId(12L);
        second.getUser().updateNickname("영화광");
        given(watchRecordRepository.findByContent(27205L, "movie")).willReturn(List.of(first, second));

        mockMvc.perform(get("/api/movies/27205").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.movie.id").value(27205))
                .andExpect(jsonPath("$.movie.title").value("인셉션"))
                .andExpect(jsonPath("$.movie.originalTitle").value("Inception"))
                // 빈 태그라인은 null 로 준다.
                .andExpect(jsonPath("$.movie.tagline").value(nullValue()))
                .andExpect(jsonPath("$.movie.posterPath").value("/p.jpg"))
                .andExpect(jsonPath("$.movie.backdropPath").doesNotExist())
                .andExpect(jsonPath("$.movie.imdbId").doesNotExist())
                .andExpect(jsonPath("$.movie.genres[1]").value("SF"))
                .andExpect(jsonPath("$.movie.releaseDate").value("2010-07-15"))
                // 본문은 TMDB 평점만: 소수 한 자리, 만점 표기와 참여 수(숫자). OMDb 평점은 /ratings 로 따로 받는다.
                .andExpect(jsonPath("$.ratings", hasSize(1)))
                .andExpect(jsonPath("$.ratings[0].source").value("TMDB"))
                .andExpect(jsonPath("$.ratings[0].value").value("8.4"))
                .andExpect(jsonPath("$.ratings[0].maxScore").value("/10"))
                .andExpect(jsonPath("$.ratings[0].voteCount").value(37000))
                .andExpect(jsonPath("$.murabel.recordCount").value(2))
                .andExpect(jsonPath("$.murabel.averageRating").value(4.5))
                .andExpect(jsonPath("$.records", hasSize(2)))
                .andExpect(jsonPath("$.records[0].id").value(11))
                .andExpect(jsonPath("$.records[0].nickname").value("관객"))
                .andExpect(jsonPath("$.records[1].nickname").value("영화광"))
                .andExpect(jsonPath("$.records[0].watchedDate").value("2024-06-01"))
                .andExpect(jsonPath("$.records[0].rating").value(4.5))
                .andExpect(jsonPath("$.records[0].oneLiner").value("재미있었다"))
                // 엔티티를 그대로 내보내지 않는다.
                .andExpect(jsonPath("$.records[0].user").doesNotExist())
                .andExpect(jsonPath("$.records[0].goodPoints").doesNotExist());

        verifyNoInteractions(omdbClient);
    }

    @Test
    void 영화_상세_기록이_없으면_평균은_null() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(watchRecordRepository.findByContent(27205L, "movie")).willReturn(List.of());

        mockMvc.perform(get("/api/movies/27205"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.murabel.recordCount").value(0))
                .andExpect(jsonPath("$.murabel.averageRating").value(nullValue()))
                .andExpect(jsonPath("$.records", hasSize(0)))
                .andExpect(jsonPath("$.ratings", hasSize(1)));
    }

    /**
     * 상세 본문은 OMDb 를 부르지 않는다. OMDb 가 응답하지 않는 상황(호출하면 오래 막히는 목)에서도 본문은 바로 온다.
     * OMDb 를 부르는 순간 테스트 시간 상한을 넘기므로 "부르지 않음"과 "기다리지 않음"을 함께 확인한다.
     */
    @Test
    void 영화_상세는_OMDb_지연과_무관하게_바로_응답한다() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(omdbClient.getRatings(anyString())).willAnswer(invocation -> {
            Thread.sleep(OMDB_STALL.toMillis());
            return List.of();
        });
        given(watchRecordRepository.findByContent(anyLong(), anyString())).willReturn(List.of());

        long start = System.nanoTime();
        mockMvc.perform(get("/api/movies/27205"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.ratings", hasSize(1)))
                .andExpect(jsonPath("$.ratings[0].source").value("TMDB"));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        verifyNoInteractions(omdbClient);
        assertThat(elapsed).isLessThan(OMDB_STALL);
    }

    @Test
    void 영화_없음_404_CONTENT_NOT_FOUND() throws Exception {
        given(tmdbClient.getMovieDetail(anyLong())).willReturn(null);

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"))
                .andExpect(jsonPath("$.instance").value("/api/movies/1"));
    }

    @Test
    void 영화_TMDB_404_404_CONTENT_NOT_FOUND() throws Exception {
        given(tmdbClient.getMovieDetail(anyLong())).willThrow(new ExternalApiClientException("tmdb", 404, "nf"));

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
    }

    @Test
    void 영화_TMDB_응답에_제목이_없으면_502_EXTERNAL_ERROR() throws Exception {
        given(tmdbClient.getMovieDetail(anyLong())).willReturn(new TmdbMovieDetail(1L, null, null, null, null, null,
                null, null, null, null, null, List.of(), null, null, null, List.of(), null));

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isBadGateway())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("EXTERNAL_ERROR"));
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 503})
    void 영화_TMDB_일시_장애_503_EXTERNAL_UNAVAILABLE(int upstreamStatus) throws Exception {
        given(tmdbClient.getMovieDetail(anyLong()))
                .willThrow(new ExternalApiTransientException("tmdb", upstreamStatus, "boom"));

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().doesNotExist("Retry-After"))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("boom"))));
    }

    @Test
    void 영화_서킷_오픈_503_Retry_After는_서킷_대기시간() throws Exception {
        given(tmdbClient.getMovieDetail(anyLong())).willThrow(CallNotPermittedException
                .createCallNotPermittedException(circuitBreakerRegistry.circuitBreaker("tmdbApi")));

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Retry-After", String.valueOf(TMDB_OPEN_STATE_WAIT.toSeconds())));
    }

    @Test
    void 영화_예상하지_못한_예외_500_INTERNAL_ERROR() throws Exception {
        given(tmdbClient.getMovieDetail(anyLong())).willThrow(new IllegalStateException("internal-secret"));

        mockMvc.perform(get("/api/movies/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("internal-secret"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "0", "2147483648", "99999999999999999999"})
    void 잘못된_ID_400_INVALID_PARAMETER_TMDB_를_부르지_않는다(String rawId) throws Exception {
        for (String path : List.of("/api/movies/", "/api/tv/")) {
            mockMvc.perform(get(path + rawId))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        }
        verifyNoInteractions(tmdbClient);
    }

    // ===== GET /api/movies/{movieId}/ratings =====

    @Test
    void 영화_외부_평점_200_IMDb_ID_는_서버가_영화_상세에서_읽는다() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(omdbClient.getRatings("tt1375666")).willReturn(List.of(
                new OmdbRating("IMDb", "8.8/10", "rating-imdb"),
                new OmdbRating("Rotten Tomatoes", "87%", "rating-rt-fresh"),
                new OmdbRating("Metacritic", null, "rating-mc-green")));

        mockMvc.perform(get("/api/movies/27205/ratings"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                // 평점은 캐시하지 않는다.
                .andExpect(header().string("Cache-Control", "no-store"))
                // 값이 없는 항목은 뺀다. TMDB 평점은 상세 본문에 있다.
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].source").value("IMDb"))
                .andExpect(jsonPath("$[0].value").value("8.8/10"))
                .andExpect(jsonPath("$[0].cssClass").doesNotExist())
                .andExpect(jsonPath("$[1].source").value("Rotten Tomatoes"))
                .andExpect(jsonPath("$[1].value").value("87%"));

        verify(omdbClient).getRatings("tt1375666");
        verifyNoInteractions(watchRecordRepository, bookingLinkService);
    }

    /** OMDb 실패·타임아웃·서킷 열림은 OmdbClient fallback 이 빈 목록으로 바꾼다(실제 프록시 동작은 ContentRatingsApiResilienceTest). */
    @Test
    void 영화_외부_평점_OMDb_가_빈_목록이면_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(omdbClient.getRatings("tt1375666")).willReturn(List.of());

        mockMvc.perform(get("/api/movies/27205/ratings"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    /** fallback 밖에서 새어 나온 예외도 화면을 깨지 않게 빈 목록이다. */
    @Test
    void 영화_외부_평점_OMDb_예외도_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(omdbClient.getRatings("tt1375666")).willThrow(new IllegalStateException("internal-secret"));

        mockMvc.perform(get("/api/movies/27205/ratings"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(0)))
                .andExpect(content().string(not(containsString("internal-secret"))));
    }

    /** 외부 평점은 부가 정보라 영화 정보 조회가 어떻게 실패해도(없는 영화 포함) 404·503 이 아니라 빈 목록이다. OMDb 도 부르지 않는다. */
    @Test
    void 영화_외부_평점_영화_조회_실패는_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(1L)).willReturn(null);
        given(tmdbClient.getMovieDetail(2L)).willThrow(new ExternalApiClientException("tmdb", 404, "nf"));
        given(tmdbClient.getMovieDetail(3L)).willThrow(new ExternalApiTransientException("tmdb", 503, "down"));
        given(tmdbClient.getMovieDetail(4L)).willThrow(CallNotPermittedException
                .createCallNotPermittedException(circuitBreakerRegistry.circuitBreaker("tmdbApi")));

        for (long id = 1; id <= 4; id++) {
            mockMvc.perform(get("/api/movies/" + id + "/ratings"))
                    .andExpect(status().isOk())
                    .andExpect(openApi().isValid(SPEC))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$", hasSize(0)));
        }
        verifyNoInteractions(omdbClient);
    }

    /** IMDb ID 가 없는 영화는 OMDb 를 부르지 않는다(레이트리미터의 일일 호출 허가를 쓰지 않게). */
    @Test
    void 영화_외부_평점_IMDb_ID_가_없으면_OMDb_를_부르지_않는다() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(new TmdbMovieDetail(27205L, "인셉션", null, null, null,
                null, null, null, null, null, null, List.of(), null, null, null, List.of(), null));

        mockMvc.perform(get("/api/movies/27205/ratings"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(0)));

        verifyNoInteractions(omdbClient);
    }

    @Test
    void 외부_평점_잘못된_ID_400_INVALID_PARAMETER() throws Exception {
        for (String path : List.of("/api/movies/0/ratings", "/api/tv/2147483648/ratings")) {
            mockMvc.perform(get(path))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        }
        verifyNoInteractions(tmdbClient, omdbClient);
    }

    // ===== GET /api/movies/{movieId}/booking-links =====

    @Test
    void 예매_링크_200_제목은_서버가_영화_상세에서_읽는다() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(bookingLinkService.lookup(27205L, "인셉션", "Inception"))
                .willReturn(new BookingLinkService.Lookup(fourLinks(), true));

        mockMvc.perform(get("/api/movies/27205/booking-links"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Cache-Control", "max-age=300, private"))
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[1].cinema").value("롯데시네마"))
                .andExpect(jsonPath("$[1].kind").value("DIRECT"))
                .andExpect(jsonPath("$[3].kind").value("SEARCH"))
                // 표시 문구(hint)는 화면이 kind 로 정한다.
                .andExpect(jsonPath("$[0].hint").doesNotExist())
                .andExpect(jsonPath("$[0].direct").doesNotExist());

        verify(bookingLinkService).lookup(27205L, "인셉션", "Inception");
    }

    /** 체인 목록 일부가 시간 초과·오류였다면 링크가 덜 정확할 수 있어 브라우저에 남기지 않는다. */
    @Test
    void 영화관_목록_일부_실패면_200_링크는_주되_no_store() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(bookingLinkService.lookup(27205L, "인셉션", "Inception"))
                .willReturn(new BookingLinkService.Lookup(fourLinks(), false));

        mockMvc.perform(get("/api/movies/27205/booking-links"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$", hasSize(4)));
    }

    private static List<BookingLink> fourLinks() {
        return List.of(
                new BookingLink("CGV", "https://cgv.co.kr/cnm/movieBook/movie", BookingLink.Kind.MAIN),
                new BookingLink("롯데시네마", "https://www.lottecinema.co.kr/NLCHS/Ticketing?link_movieCd=1",
                        BookingLink.Kind.DIRECT),
                new BookingLink("메가박스", "https://www.megabox.co.kr/booking", BookingLink.Kind.MAIN),
                new BookingLink("기타 영화관", "https://search.naver.com/search.naver?query=x", BookingLink.Kind.SEARCH));
    }

    @Test
    void 예매_불가면_200_빈_목록_no_store() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(bookingLinkService.lookup(any(), any(), any())).willReturn(new BookingLinkService.Lookup(List.of(), true));

        mockMvc.perform(get("/api/movies/27205/booking-links"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    /** 예매 링크는 부가 기능이라 영화 정보 조회가 어떻게 실패해도(없는 영화 포함) 404·503 이 아니라 빈 목록이다. */
    @Test
    void 예매_링크_영화_조회_실패는_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(1L)).willReturn(null);
        given(tmdbClient.getMovieDetail(2L)).willThrow(new ExternalApiClientException("tmdb", 404, "nf"));
        given(tmdbClient.getMovieDetail(3L)).willThrow(new ExternalApiTransientException("tmdb", 503, "down"));
        given(tmdbClient.getMovieDetail(4L)).willThrow(CallNotPermittedException
                .createCallNotPermittedException(circuitBreakerRegistry.circuitBreaker("tmdbApi")));

        for (long id = 1; id <= 4; id++) {
            mockMvc.perform(get("/api/movies/" + id + "/booking-links"))
                    .andExpect(status().isOk())
                    .andExpect(openApi().isValid(SPEC))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$", hasSize(0)));
        }
        verifyNoInteractions(bookingLinkService);
    }

    /** 링크 생성 중 예외(캐시 저장소 장애 등)도 빈 목록이다. 서버 렌더링 화면의 처리와 같다. */
    @Test
    void 예매_링크_생성_실패는_200_빈_목록() throws Exception {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        given(bookingLinkService.lookup(any(), any(), any())).willThrow(new IllegalStateException("redis down"));

        mockMvc.perform(get("/api/movies/27205/booking-links"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void 예매_링크_잘못된_ID_400_INVALID_PARAMETER() throws Exception {
        mockMvc.perform(get("/api/movies/0/booking-links"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));

        verifyNoInteractions(tmdbClient, bookingLinkService);
    }

    // ===== GET /api/tv/{tvId} =====

    @Test
    void TV_상세_200_스펙과_일치() throws Exception {
        given(tmdbClient.getTvDetail(1399L)).willReturn(new TmdbTvDetail(1399L, "왕좌의 게임", "Game of Thrones",
                "줄거리", "/t.jpg", "/tb.jpg", "https://image.tmdb.org/t/p/w342/t.jpg", null, "2011-04-17", 8, 73,
                List.of(new TmdbGenreItem(10765L, "Sci-Fi & Fantasy")), 8.456, 24000));
        given(watchRecordRepository.findByContent(1399L, "tv")).willReturn(List.of());

        mockMvc.perform(get("/api/tv/1399"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.tv.id").value(1399))
                .andExpect(jsonPath("$.tv.name").value("왕좌의 게임"))
                .andExpect(jsonPath("$.tv.posterPath").value("/t.jpg"))
                .andExpect(jsonPath("$.tv.backdropUrl").value(nullValue()))
                .andExpect(jsonPath("$.tv.firstAirDate").value("2011-04-17"))
                .andExpect(jsonPath("$.tv.numberOfSeasons").value(8))
                // 본문은 TMDB 평점만. IMDb ID(TMDB 외부 ID)와 OMDb 는 /ratings 가 부른다.
                .andExpect(jsonPath("$.ratings", hasSize(1)))
                .andExpect(jsonPath("$.ratings[0].value").value("8.5"))
                .andExpect(jsonPath("$.murabel.averageRating").value(nullValue()));

        verify(tmdbClient, never()).getTvExternalIds(anyLong());
        verifyNoInteractions(omdbClient);
    }

    @Test
    void TV_TMDB_평점이_없으면_ratings_는_빈_목록() throws Exception {
        given(tmdbClient.getTvDetail(1399L)).willReturn(new TmdbTvDetail(1399L, "왕좌의 게임", null, null, null,
                null, null, null, null, null, null, List.of(), null, null));
        given(watchRecordRepository.findByContent(1399L, "tv")).willReturn(List.of());

        mockMvc.perform(get("/api/tv/1399"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.ratings", hasSize(0)))
                .andExpect(jsonPath("$.tv.firstAirDate").value(nullValue()));
    }

    @Test
    void TV_상세의_작성자도_공개_이름으로_준다() throws Exception {
        given(tmdbClient.getTvDetail(1399L)).willReturn(new TmdbTvDetail(1399L, "왕좌의 게임", null, null, null, null,
                null, null, null, null, null, List.of(), null, null));
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(13L);
        record.getUser().updateNickname("user_1234");
        given(watchRecordRepository.findByContent(1399L, "tv")).willReturn(List.of(record));

        mockMvc.perform(get("/api/tv/1399"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.records[0].nickname").value("관객"));
    }

    // ===== GET /api/tv/{tvId}/ratings =====

    @Test
    void TV_외부_평점_200_IMDb_ID_는_TMDB_외부_ID_에서_읽는다() throws Exception {
        given(tmdbClient.getTvExternalIds(1399L)).willReturn("tt0944947");
        given(omdbClient.getRatings("tt0944947")).willReturn(List.of(new OmdbRating("IMDb", "9.2/10", "rating-imdb")));

        mockMvc.perform(get("/api/tv/1399/ratings"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].source").value("IMDb"))
                .andExpect(jsonPath("$[0].value").value("9.2/10"));

        verify(tmdbClient, never()).getTvDetail(anyLong());
    }

    /** IMDb ID 조회는 부가 영역이라 실패하면(클라이언트 fallback null, 그 밖의 예외) OMDb 를 부르지 않고 빈 목록이다. */
    @Test
    void TV_외부_평점_IMDb_ID_를_모르면_200_빈_목록() throws Exception {
        given(tmdbClient.getTvExternalIds(1L)).willReturn(null);
        given(tmdbClient.getTvExternalIds(2L)).willReturn("");
        given(tmdbClient.getTvExternalIds(3L)).willThrow(new IllegalStateException("boom"));

        for (long id = 1; id <= 3; id++) {
            mockMvc.perform(get("/api/tv/" + id + "/ratings"))
                    .andExpect(status().isOk())
                    .andExpect(openApi().isValid(SPEC))
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$", hasSize(0)));
        }
        verifyNoInteractions(omdbClient);
    }

    @Test
    void TV_없음_404_CONTENT_NOT_FOUND() throws Exception {
        given(tmdbClient.getTvDetail(anyLong())).willReturn(null);

        mockMvc.perform(get("/api/tv/1"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("CONTENT_NOT_FOUND"));
    }

    @Test
    void TV_TMDB_장애_503_EXTERNAL_UNAVAILABLE() throws Exception {
        given(tmdbClient.getTvDetail(anyLong())).willThrow(new ExternalApiTransientException("tmdb", 500, "boom"));

        mockMvc.perform(get("/api/tv/1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("EXTERNAL_UNAVAILABLE"));
    }

    @Test
    void TV_TMDB_403_502_EXTERNAL_ERROR() throws Exception {
        given(tmdbClient.getTvDetail(anyLong())).willThrow(new ExternalApiClientException("tmdb", 403, "forbidden"));

        mockMvc.perform(get("/api/tv/1"))
                .andExpect(status().isBadGateway())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.code").value("EXTERNAL_ERROR"));
    }
}
