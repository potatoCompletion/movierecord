package com.my.movierecord.content.service;

import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbGenreItem;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 영화 상세 캐시({@value MovieDetailService#CACHE})를 실제 Redis 에 붙여 운영 캐시 구성({@code prod} 프로필의
 * {@code RedisCacheManager}, fail-open 캐시 writer, 타입을 지정한 JSON 직렬화기)이 키·TTL·값을 그대로 지키는지 확인한다.
 *
 * <p>Lettuce(리액티브 드라이버)를 쓰면 Spring Data Redis 4 의 캐시 저장은 기본으로 비동기다. 그래서 저장 결과는 키가 나타날 때까지
 * 기다린 뒤 확인한다({@link #awaitStored}).
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인해, 이 테스트가 조용히
 * 건너뛰어지지 않게 한다. 이미지는 운영 compose 와 같은 버전이다.
 */
@SpringJUnitConfig(MovieDetailRedisContainerTest.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {"app.cache.person-detail.ttl=6h", "app.cache.fail-open.cooldown=5s",
        "spring.data.redis.timeout=1s"})
@Testcontainers(disabledWithoutDocker = true)
class MovieDetailRedisContainerTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.6.3-alpine")).withExposedPorts(6379);

    private static final byte[] KEY = key(27205L);

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("test.redis.host", REDIS::getHost);
        registry.add("test.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Configuration
    @ImportAutoConfiguration(JacksonAutoConfiguration.class)
    @Import({CacheConfig.class, MovieDetailService.class})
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
    TmdbClient tmdbClient;

    @Autowired
    MovieDetailService service;

    @Autowired
    LettuceConnectionFactory connectionFactory;

    @AfterEach
    void flush() {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.serverCommands().flushAll();
        }
    }

    @Test
    void 성공_응답을_버전_접두사_키에_1시간_TTL_로_저장하고_같은_타입으로_다시_읽는다() {
        TmdbMovieDetail movie = movie(27205L);
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie);

        TmdbMovieDetail first = service.getMovie(27205L);
        awaitStored(KEY);

        try (RedisConnection connection = connectionFactory.getConnection()) {
            Long ttlSeconds = connection.keyCommands().ttl(KEY);
            assertThat(ttlSeconds).isNotNull()
                    .isGreaterThan(MovieDetailService.TTL.minusMinutes(1).toSeconds())
                    .isLessThanOrEqualTo(MovieDetailService.TTL.toSeconds());
        }

        clearInvocations(tmdbClient);
        TmdbMovieDetail second = service.getMovie(27205L);

        assertThat(second).isNotSameAs(first).isEqualTo(movie);
        assertThat(second.genres()).extracting(TmdbGenreItem::name).containsExactly("액션", "SF");
        assertThat(second.voteAverage()).isEqualTo(8.369);
        verify(tmdbClient, never()).getMovieDetail(27205L);
    }

    @Test
    void 실패한_조회는_저장하지_않는다() {
        given(tmdbClient.getMovieDetail(404L)).willReturn(null);
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));

        assertThatThrownBy(() -> service.getMovie(404L)).isInstanceOf(RuntimeException.class);
        // 저장이 비동기라, 뒤이은 성공 조회가 저장된 것을 본 뒤에 실패한 조회의 키가 없는지 확인한다.
        service.getMovie(27205L);
        awaitStored(KEY);

        try (RedisConnection connection = connectionFactory.getConnection()) {
            assertThat(connection.keyCommands().exists(key(404L))).isFalse();
        }
    }

    @Test
    void 깨진_값은_미스로_보고_TMDB_값으로_덮어쓴다() {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.stringCommands().set(KEY, "{\"id\":27205,\"genres\":[".getBytes(StandardCharsets.UTF_8));
        }
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));

        assertThat(service.getMovie(27205L).title()).isEqualTo("인셉션");
        verify(tmdbClient, times(1)).getMovieDetail(27205L);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            try (RedisConnection connection = connectionFactory.getConnection()) {
                assertThat(new String(connection.stringCommands().get(KEY), StandardCharsets.UTF_8))
                        .contains("\"title\":\"인셉션\"");
            }
        });

        clearInvocations(tmdbClient);
        assertThat(service.getMovie(27205L).title()).isEqualTo("인셉션");
        verify(tmdbClient, never()).getMovieDetail(27205L);
    }

    private void awaitStored(byte[] key) {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            try (RedisConnection connection = connectionFactory.getConnection()) {
                assertThat(connection.keyCommands().exists(key)).isTrue();
            }
        });
    }

    private static byte[] key(long movieId) {
        return ("v4:" + MovieDetailService.CACHE + "::" + movieId).getBytes(StandardCharsets.UTF_8);
    }

    private static TmdbMovieDetail movie(long id) {
        return new TmdbMovieDetail(id, "인셉션", "Inception", "꿈속의 꿈", "꿈을 훔치는 사람들", "/p.jpg", "/b.jpg",
                "https://image.tmdb.org/t/p/w342/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg", "2010-07-15", 148,
                List.of(new TmdbGenreItem(28L, "액션"), new TmdbGenreItem(878L, "SF")), 8.369, 37000, "en",
                List.of("United States of America"), "tt1375666");
    }
}
