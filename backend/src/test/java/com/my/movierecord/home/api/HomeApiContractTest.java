package com.my.movierecord.home.api;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.home.service.HomeApiService;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.TopRatingProjection;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.service.SpotlightService;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/home/*} 6개 계약 테스트. 실제 {@code SecurityConfig}로 비로그인 요청을 보내고 응답이 {@code api/openapi.yaml}과
 * 맞는지 검증한다. 섹션마다 의존 서비스가 실패해도 200 빈 목록이고, 한 섹션의 실패가 다른 섹션에 번지지 않는지 본다.
 * 이 슬라이스에는 캐시가 없다(Redis 캐시 직렬화는 {@code HomeCacheRedisContainerTest}).
 */
@WebMvcTest(HomeApiController.class)
@ExtendWith(OutputCaptureExtension.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, HomeApiService.class, TmdbImageUrlProvider.class})
@ActiveProfiles("test")
class HomeApiContractTest {

    private static final String SPEC = Path.of(System.getProperty("openapi.spec", "../api/openapi.yaml"))
            .toAbsolutePath().normalize().toString();

    /** KST 2026-12-11 00:30. UTC 로는 아직 12-10 이라, 날짜가 JVM 시간대가 아니라 Clock(Asia/Seoul)을 따르는지 드러난다. */
    private static final Instant NOW = Instant.parse("2026-12-10T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    @TestConfiguration
    static class ClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneId.of("Asia/Seoul"));
        }
    }

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    SpotlightService spotlightService;

    @MockitoBean
    KobisService kobisService;

    @MockitoBean
    TmdbHomeService tmdbHomeService;

    @MockitoBean
    WatchRecordRepository watchRecordRepository;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    // ===== H1 GET /api/home/spotlights =====

    @Test
    void 스포트라이트_200_스펙과_일치하고_선정_시점_평점을_그대로_준다() throws Exception {
        given(spotlightService.getSpotlights(TODAY)).willReturn(List.of(
                new SpotlightDto(272L, "배트맨 비긴즈", "Batman Begins", "/p.jpg", "/b.jpg",
                        "https://image.tmdb.org/t/p/w500/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg",
                        "2005", "브루스 웨인의 이야기", 7.7, "85%"),
                // 포스터·배경·연도·평점이 없는 슬라이드
                new SpotlightDto(273L, "제목만", null, null, null, null, null, "", " ", null, null),
                // 링크를 만들 수 없는 항목은 뺀다
                new SpotlightDto(null, "ID 없음", null, null, null, null, null, null, null, null, null)));

        mockMvc.perform(get("/api/home/spotlights").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].tmdbId").value(272))
                .andExpect(jsonPath("$[0].mediaType").value("movie"))
                .andExpect(jsonPath("$[0].title").value("배트맨 비긴즈"))
                .andExpect(jsonPath("$[0].originalTitle").value("Batman Begins"))
                .andExpect(jsonPath("$[0].posterUrl").value("https://image.tmdb.org/t/p/w500/p.jpg"))
                .andExpect(jsonPath("$[0].backdropUrl").value("https://image.tmdb.org/t/p/w1280/b.jpg"))
                .andExpect(jsonPath("$[0].releaseYear").value("2005"))
                .andExpect(jsonPath("$[0].tmdbRating").value(7.7))
                .andExpect(jsonPath("$[0].rtScore").value("85%"))
                // TMDB 원본 경로는 내보내지 않는다(완성 URL 만)
                .andExpect(jsonPath("$[0].posterPath").doesNotExist())
                .andExpect(jsonPath("$[0].backdropPath").doesNotExist())
                .andExpect(jsonPath("$[1].releaseYear").isEmpty())
                .andExpect(jsonPath("$[1].overview").isEmpty())
                .andExpect(jsonPath("$[1].rtScore").isEmpty());
    }

    // ===== H2 GET /api/home/box-office =====

    @Test
    void 박스오피스_200_기준일은_Asia_Seoul_어제이고_링크_정보는_ID와_종류가_다_있을_때만() throws Exception {
        given(kobisService.getDailyBoxOffice(LocalDate.of(2026, 12, 10))).willReturn(List.of(
                new BoxOfficeItemDto(1, "주토피아 2", "https://image.tmdb.org/t/p/w342/z.jpg", 3_456_789L, 1084242L, "movie"),
                new BoxOfficeItemDto(2, "못 찾은 영화", null, 12_000L, null, null),
                new BoxOfficeItemDto(3, "종류가 이상한 작품", null, 5L, 99L, "person")));

        mockMvc.perform(get("/api/home/box-office").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.baseDate").value("2026-12-10"))
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].rank").value(1))
                .andExpect(jsonPath("$.items[0].title").value("주토피아 2"))
                .andExpect(jsonPath("$.items[0].audienceAccumulated").value(3456789))
                .andExpect(jsonPath("$.items[0].tmdbId").value(1084242))
                .andExpect(jsonPath("$.items[0].mediaType").value("movie"))
                .andExpect(jsonPath("$.items[1].tmdbId").isEmpty())
                .andExpect(jsonPath("$.items[1].mediaType").isEmpty())
                .andExpect(jsonPath("$.items[1].posterUrl").isEmpty())
                .andExpect(jsonPath("$.items[2].tmdbId").isEmpty())
                .andExpect(jsonPath("$.items[2].mediaType").isEmpty());
    }

    // ===== H3·H4 GET /api/home/now-playing, /api/home/upcoming =====

    @Test
    void 현재_상영작은_아직_개봉하지_않은_작품을_빼고_개봉_당일은_남긴다() throws Exception {
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(
                nowPlaying(10L), nowPlaying(20L), nowPlaying(30L),
                new NowPlayingItem(null, "ID 없음", null, null, null)));
        given(tmdbHomeService.getUpcoming()).willReturn(List.of(
                upcoming(20L, TODAY.plusDays(1), false),
                upcoming(30L, TODAY, false)));

        mockMvc.perform(get("/api/home/now-playing").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].title").value("제목10"))
                .andExpect(jsonPath("$[0].originalTitle").value("Title10"))
                .andExpect(jsonPath("$[0].posterUrl").value("https://image.tmdb.org/t/p/w500/p.jpg"))
                .andExpect(jsonPath("$[0].posterPath").doesNotExist())
                .andExpect(jsonPath("$[1].id").value(30));
    }

    @Test
    void 개봉_예정작_실패해도_현재_상영작은_빼지_않고_그대로_준다() throws Exception {
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(nowPlaying(10L), nowPlaying(20L)));
        given(tmdbHomeService.getUpcoming()).willThrow(new RedisConnectionFailureException("down"));

        mockMvc.perform(get("/api/home/now-playing").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void 개봉_예정작_ddays는_Asia_Seoul_오늘_기준이고_지난_작품은_뺀다() throws Exception {
        given(tmdbHomeService.getUpcoming()).willReturn(List.of(
                upcoming(1L, TODAY.minusDays(1), false),
                upcoming(2L, TODAY, false),
                upcoming(3L, TODAY.plusDays(3), true)));

        mockMvc.perform(get("/api/home/upcoming").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[0].releaseDate").value("2026-12-11"))
                .andExpect(jsonPath("$[0].ddays").value(0))
                .andExpect(jsonPath("$[0].reRelease").value(false))
                .andExpect(jsonPath("$[1].id").value(3))
                .andExpect(jsonPath("$[1].releaseDate").value("2026-12-14"))
                .andExpect(jsonPath("$[1].ddays").value(3))
                .andExpect(jsonPath("$[1].reRelease").value(true))
                .andExpect(jsonPath("$[1].releaseDateText").doesNotExist());
    }

    // ===== H5 GET /api/home/top-ratings =====

    @Test
    void 이_주의_명화는_최근_7일_3건이고_순위를_매긴다() throws Exception {
        given(watchRecordRepository.findTopRated(LocalDateTime.of(2026, 12, 4, 0, 30), PageRequest.of(0, 3)))
                .willReturn(List.of(topRated(10L, "movie", 4.75, 4L), topRated(11L, "tv", 4.5, 2L),
                        topRated(12L, "https://example.com", 4.0, 1L)));

        mockMvc.perform(get("/api/home/top-ratings").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].rank").value(1))
                .andExpect(jsonPath("$[0].tmdbId").value(10))
                .andExpect(jsonPath("$[0].mediaType").value("movie"))
                .andExpect(jsonPath("$[0].title").value("명화10"))
                .andExpect(jsonPath("$[0].posterUrl").value("https://image.tmdb.org/t/p/w342/m.jpg"))
                .andExpect(jsonPath("$[0].averageRating").value(4.75))
                .andExpect(jsonPath("$[0].reviewCount").value(4))
                .andExpect(jsonPath("$[1].rank").value(2))
                .andExpect(jsonPath("$[1].mediaType").value("tv"))
                // 저장된 종류가 movie·tv 가 아니면 링크를 만들지 않도록 null
                .andExpect(jsonPath("$[2].rank").value(3))
                .andExpect(jsonPath("$[2].mediaType").isEmpty());
    }

    // ===== H6 GET /api/home/recent-records =====

    @Test
    void 최근_감상평은_서버_렌더링_홈이_보이던_필드만_주고_작성_시각은_날짜만_준다() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(7L, "/r.jpg");
        // 초 이하까지 있는 저장 시각(자정 직전)도 날짜만 나간다.
        ReflectionTestUtils.setField(record, "createdAt", LocalDateTime.of(2026, 12, 9, 23, 59, 59, 999_999_000));
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of(record));

        mockMvc.perform(get("/api/home/recent-records").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].title").value("테스트 영화"))
                .andExpect(jsonPath("$[0].posterUrl").value("https://image.tmdb.org/t/p/w342/r.jpg"))
                .andExpect(jsonPath("$[0].nickname").value("관객"))
                .andExpect(jsonPath("$[0].createdDate").value("2026-12-09"))
                .andExpect(jsonPath("$[0].createdAt").doesNotExist())
                .andExpect(jsonPath("$[0].rating").value(4.5))
                .andExpect(jsonPath("$[0].oneLiner").value("재미있었다"))
                .andExpect(jsonPath("$[0].goodPoints").value("연출이 좋았다"))
                // 화면이 보이지 않는 값(사용자 ID 등)은 내보내지 않는다
                .andExpect(jsonPath("$[0].userId").doesNotExist())
                .andExpect(jsonPath("$[0].username").doesNotExist())
                .andExpect(jsonPath("$[0].badPoints").doesNotExist())
                .andExpect(jsonPath("$[0].watchedDate").doesNotExist())
                .andExpect(jsonPath("$[0].user").doesNotExist());
    }

    @Test
    void 최근_감상평_작성자는_직접_정한_닉네임만_그대로_보인다() throws Exception {
        WatchRecord named = recentRecordBy(7L, "영화광");
        WatchRecord derived = recentRecordBy(8L, "user_1234");
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of(named, derived));

        mockMvc.perform(get("/api/home/recent-records").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$[0].nickname").value("영화광"))
                .andExpect(jsonPath("$[1].nickname").value("관객"))
                .andExpect(content().string(not(containsString("user"))));
    }

    private static WatchRecord recentRecordBy(Long id, String nickname) {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(id);
        record.getUser().updateNickname(nickname);
        ReflectionTestUtils.setField(record, "createdAt", LocalDateTime.of(2026, 12, 9, 21, 30));
        return record;
    }

    // ===== degrade: 섹션마다 실패하면 200 빈 목록 =====

    @ParameterizedTest
    @ValueSource(strings = {"/api/home/spotlights", "/api/home/now-playing", "/api/home/upcoming",
            "/api/home/top-ratings", "/api/home/recent-records"})
    void 섹션_의존_서비스가_실패하면_200_빈_목록(String path) throws Exception {
        failEverySection();

        mockMvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(content().json("[]"));
    }

    @Test
    void 박스오피스가_실패하면_기준일과_빈_목록() throws Exception {
        failEverySection();

        mockMvc.perform(get("/api/home/box-office").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(SPEC))
                .andExpect(jsonPath("$.baseDate").value("2026-12-10"))
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void 한_섹션이_실패해도_다른_섹션은_그대로_나온다() throws Exception {
        given(kobisService.getDailyBoxOffice(any(LocalDate.class)))
                .willThrow(new ExternalApiTransientException("kobis", 503, "down"));
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willThrow(new DataAccessResourceFailureException("db down"));
        given(spotlightService.getSpotlights(TODAY)).willReturn(List.of(
                new SpotlightDto(272L, "배트맨 비긴즈", null, null, null, null, null, null, null, null, null)));
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(7L);
        ReflectionTestUtils.setField(record, "createdAt", LocalDateTime.of(2026, 12, 9, 21, 30));
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of(record));

        mockMvc.perform(get("/api/home/box-office")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));
        mockMvc.perform(get("/api/home/top-ratings")).andExpect(status().isOk())
                .andExpect(content().json("[]"));
        mockMvc.perform(get("/api/home/spotlights")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tmdbId").value(272));
        mockMvc.perform(get("/api/home/recent-records")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7))
                // 연결된 작품이 없는 기록은 포스터 없음
                .andExpect(jsonPath("$[0].posterUrl").isEmpty());
        verify(spotlightService).getSpotlights(TODAY);
    }

    @Test
    void 예상하지_못한_예외도_200_빈_목록이고_로그에_예외_메시지를_남기지_않는다(CapturedOutput output) throws Exception {
        given(spotlightService.getSpotlights(any(LocalDate.class)))
                .willThrow(new IllegalStateException("https://api.example/v1?api_key=leak-me"));
        given(tmdbHomeService.getNowPlaying()).willThrow(new ExternalApiTransientException("tmdb", 503, "key=leak-me"));
        given(tmdbHomeService.getUpcoming()).willReturn(List.of());

        mockMvc.perform(get("/api/home/spotlights")).andExpect(status().isOk()).andExpect(content().json("[]"));
        mockMvc.perform(get("/api/home/now-playing")).andExpect(status().isOk()).andExpect(content().json("[]"));

        assertThat(output.getOut())
                .contains("Home section spotlights degraded to empty list by unexpected java.lang.IllegalStateException at ")
                .contains("Home section now-playing degraded to empty list: "
                        + ExternalApiTransientException.class.getName())
                .doesNotContain("leak-me");
    }

    private void failEverySection() {
        given(spotlightService.getSpotlights(any(LocalDate.class)))
                .willThrow(new DataAccessResourceFailureException("db down"));
        given(kobisService.getDailyBoxOffice(any(LocalDate.class)))
                .willThrow(new RedisConnectionFailureException("redis down"));
        given(tmdbHomeService.getNowPlaying()).willThrow(new ExternalApiTransientException("tmdb", 503, "down"));
        given(tmdbHomeService.getUpcoming()).willThrow(new ExternalApiTransientException("tmdb", 503, "down"));
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willThrow(new DataAccessResourceFailureException("db down"));
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc())
                .willThrow(new DataAccessResourceFailureException("db down"));
    }

    private static NowPlayingItem nowPlaying(long id) {
        return new NowPlayingItem(id, "제목" + id, "Title" + id, "/p.jpg", "https://image.tmdb.org/t/p/w500/p.jpg");
    }

    private static UpcomingItem upcoming(long id, LocalDate releaseDate, boolean reRelease) {
        return new UpcomingItem(id, "개봉" + id, "Upcoming" + id, "/u.jpg", "https://image.tmdb.org/t/p/w500/u.jpg",
                releaseDate.toString(), reRelease);
    }

    private static TopRatingProjection topRated(Long tmdbId, String mediaType, double avg, long count) {
        return new TopRatingProjection() {
            public Long getTmdbId() { return tmdbId; }
            public String getMediaType() { return mediaType; }
            public String getTitle() { return "명화" + tmdbId; }
            public String getPosterPath() { return "/m.jpg"; }
            public Double getAvgRating() { return avg; }
            public Long getReviewCount() { return count; }
        };
    }
}
