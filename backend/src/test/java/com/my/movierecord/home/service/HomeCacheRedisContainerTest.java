package com.my.movierecord.home.service;

import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.kobis.client.KobisClient;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.repository.SpotlightHistoryRepository;
import com.my.movierecord.spotlight.service.SpotlightService;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 홈 API 가 Java 코드에서 필드를 읽는 캐시(dailyBoxOffice, todaySpotlight)를 실제 Redis 와 운영 캐시 구성({@code prod} 프로필의
 * {@code RedisCacheManager})에 붙여, 캐시 적중 값이 {@code LinkedHashMap} 이 아니라 DTO 로 돌아오는지 확인한다.
 *
 * <p>배포 시점에 Redis 에는 예전 범용 직렬화기로 저장된 v4 값이 남아 있다. 그 값을 새 타입 고정 직렬화기로 그대로 읽으므로
 * 캐시 버전을 올리지 않는다. 그 근거를 여기서 증명한다.
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 */
@SpringJUnitConfig(HomeCacheRedisContainerTest.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {"app.cache.person-detail.ttl=6h", "app.cache.fail-open.cooldown=5s",
        "spring.data.redis.timeout=1s"})
@Testcontainers(disabledWithoutDocker = true)
class HomeCacheRedisContainerTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.6.3-alpine")).withExposedPorts(6379);

    private static final LocalDate BASE_DATE = LocalDate.of(2026, 12, 10);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    private static final List<BoxOfficeItemDto> BOX_OFFICE = List.of(
            new BoxOfficeItemDto(1, "주토피아 2", "https://image.tmdb.org/t/p/w342/z.jpg", 3_456_789L, 1084242L, "movie"),
            new BoxOfficeItemDto(2, "못 찾은 영화", null, 12_000L, null, null));

    private static final List<SpotlightDto> SPOTLIGHTS = List.of(
            new SpotlightDto(272L, "배트맨 비긴즈", "Batman Begins", "/p.jpg", "/b.jpg",
                    "https://image.tmdb.org/t/p/w500/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg",
                    "2005", "줄거리", 7.7, "85%"));

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("test.redis.host", REDIS::getHost);
        registry.add("test.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Configuration
    @ImportAutoConfiguration(JacksonAutoConfiguration.class)
    @Import({CacheConfig.class, KobisService.class, SpotlightService.class})
    static class Config {
        @Bean
        static ConversionService conversionService() {
            return ApplicationConversionService.getSharedInstance();
        }

        @Bean
        LettuceConnectionFactory redisConnectionFactory(@Value("${test.redis.host}") String host,
                                                        @Value("${test.redis.port}") int port) {
            LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                    .commandTimeout(Duration.ofSeconds(1))
                    .build();
            return new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port), client);
        }
    }

    @MockitoBean
    KobisClient kobisClient;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    OmdbClient omdbClient;

    @MockitoBean
    ContentService contentService;

    @MockitoBean
    SpotlightHistoryRepository spotlightHistoryRepository;

    @MockitoBean
    TmdbImageUrlProvider images;

    @MockitoBean
    CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    KobisService kobisService;

    @Autowired
    SpotlightService spotlightService;

    @Autowired
    CacheManager cacheManager;

    @Autowired
    LettuceConnectionFactory connectionFactory;

    @AfterEach
    void flush() {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.serverCommands().flushAll();
        }
    }

    @Test
    void 예전_범용_직렬화기로_저장된_박스오피스를_DTO_로_읽는다() {
        storeLegacy("v4:dailyBoxOffice::2026-12-10", BOX_OFFICE);

        List<BoxOfficeItemDto> result = kobisService.getDailyBoxOffice(BASE_DATE);

        assertThat(result).hasSize(2).allMatch(BoxOfficeItemDto.class::isInstance);
        assertThat(result).isEqualTo(BOX_OFFICE);
        verifyNoInteractions(kobisClient, tmdbClient, contentService);
    }

    @Test
    void 예전_범용_직렬화기로_저장된_스포트라이트를_DTO_로_읽는다() {
        storeLegacy("v4:todaySpotlight::2026-12-11", SPOTLIGHTS);

        List<SpotlightDto> result = spotlightService.getSpotlights(TODAY);

        assertThat(result).singleElement().isInstanceOf(SpotlightDto.class);
        assertThat(result).isEqualTo(SPOTLIGHTS);
        assertThat(result.getFirst().rtScore()).isEqualTo("85%");
        verifyNoInteractions(tmdbClient, omdbClient, spotlightHistoryRepository);
    }

    @Test
    void 새로_저장한_값도_같은_키에_하루_TTL_로_남고_DTO_로_다시_읽는다() {
        cacheManager.getCache("dailyBoxOffice").put(BASE_DATE.toString(), BOX_OFFICE);
        cacheManager.getCache("todaySpotlight").put(TODAY.toString(), SPOTLIGHTS);
        awaitStored("v4:dailyBoxOffice::2026-12-10");
        awaitStored("v4:todaySpotlight::2026-12-11");

        try (RedisConnection connection = connectionFactory.getConnection()) {
            for (String key : List.of("v4:dailyBoxOffice::2026-12-10", "v4:todaySpotlight::2026-12-11")) {
                Long ttl = connection.keyCommands().ttl(bytes(key));
                assertThat(ttl).isNotNull().isGreaterThan(Duration.ofDays(1).minusMinutes(1).toSeconds())
                        .isLessThanOrEqualTo(Duration.ofDays(1).toSeconds());
                // 타입 정보 없는 평범한 JSON 이다(예전 범용 직렬화기와 같은 형식)
                assertThat(new String(connection.stringCommands().get(bytes(key)), StandardCharsets.UTF_8))
                        .startsWith("[{").doesNotContain("@class");
            }
        }

        assertThat(kobisService.getDailyBoxOffice(BASE_DATE)).isEqualTo(BOX_OFFICE);
        assertThat(spotlightService.getSpotlights(TODAY)).isEqualTo(SPOTLIGHTS);
        verifyNoInteractions(kobisClient, tmdbClient, omdbClient);
    }

    private void storeLegacy(String key, Object value) {
        byte[] legacy = GenericJacksonJsonRedisSerializer.builder().build().serialize(value);
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.stringCommands().set(bytes(key), legacy);
        }
    }

    private void awaitStored(String key) {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            try (RedisConnection connection = connectionFactory.getConnection()) {
                assertThat(connection.keyCommands().exists(bytes(key))).isTrue();
            }
        });
    }

    private static byte[] bytes(String key) {
        return key.getBytes(StandardCharsets.UTF_8);
    }
}
