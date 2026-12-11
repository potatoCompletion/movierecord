package com.my.movierecord.content.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.config.FailOpenRedisCacheWriter;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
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
import org.springframework.test.annotation.DirtiesContext;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 영화 상세 캐시({@value MovieDetailService#CACHE})가 실제 Redis 장애에서 fail-open 으로 동작하는지 확인한다.
 *
 * <ul>
 *   <li>저장만 실패할 때(Redis 가 쓰기를 거부): 조회는 되고 저장은 비동기라 요청은 성공한다. 이 실패는 요청 스레드 밖에서 나므로
 *       {@link FailOpenRedisCacheWriter}가 결과를 받아 로그를 남기고 cooldown 을 시작해야 한다.</li>
 *   <li>Redis 가 멈췄을 때(컨테이너 일시정지): 첫 요청은 조회 타임아웃(1초)을 한 번 기다린 뒤 TMDB 값을 받고, cooldown 동안의
 *       다음 요청은 Redis 를 기다리지 않는다.</li>
 * </ul>
 *
 * <p>cooldown 상태가 다음 테스트로 넘어가지 않게 테스트마다 컨텍스트를 새로 만든다. Docker 가 없으면 건너뛴다(로컬).
 * CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 */
@SpringJUnitConfig(MovieDetailRedisFailOpenContainerTest.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {"app.cache.person-detail.ttl=6h", "app.cache.fail-open.cooldown=5s",
        "spring.data.redis.timeout=1s"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Testcontainers(disabledWithoutDocker = true)
class MovieDetailRedisFailOpenContainerTest {

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(1);

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:8.6.3-alpine")).withExposedPorts(6379);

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
                    .commandTimeout(COMMAND_TIMEOUT)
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

    private final Logger writerLogger = (Logger) LoggerFactory.getLogger(FailOpenRedisCacheWriter.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        writerLogger.addAppender(logs);
    }

    @AfterEach
    void restore() {
        writerLogger.detachAppender(logs);
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.serverCommands().setConfig("maxmemory", "0");
            connection.serverCommands().flushAll();
        }
    }

    @Test
    void Redis_가_쓰기를_거부해도_응답하고_저장_실패를_로그로_남긴다() {
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        // 메모리 한도를 넘겨 쓰기(SET)만 OOM 으로 거부되게 한다. 읽기(GET)는 된다.
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.serverCommands().setConfig("maxmemory-policy", "noeviction");
            connection.serverCommands().setConfig("maxmemory", "1");
        }

        assertThat(service.getMovie(27205L).title()).isEqualTo("인셉션");

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains(MovieDetailService.CACHE, "bypassing fail-open caches",
                    "OOM");
        }));
        try (RedisConnection connection = connectionFactory.getConnection()) {
            assertThat(connection.keyCommands().exists(key(27205L))).isFalse();
        }
    }

    @Test
    void Redis_가_멈추면_첫_요청만_타임아웃을_기다리고_cooldown_동안의_요청은_기다리지_않는다() {
        given(tmdbClient.getMovieDetail(1L)).willReturn(movie(1L));
        given(tmdbClient.getMovieDetail(27205L)).willReturn(movie(27205L));
        // 연결을 먼저 맺어 둔다(멈춘 뒤 새 연결을 맺느라 기다리는 시간을 빼고 명령 타임아웃만 보도록).
        service.getMovie(1L);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            try (RedisConnection connection = connectionFactory.getConnection()) {
                assertThat(connection.keyCommands().exists(key(1L))).isTrue();
            }
        });

        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
        try {
            long first = elapsedMillis(() -> assertThat(service.getMovie(27205L).title()).isEqualTo("인셉션"));
            long second = elapsedMillis(() -> assertThat(service.getMovie(27205L).title()).isEqualTo("인셉션"));

            assertThat(first).isGreaterThanOrEqualTo(COMMAND_TIMEOUT.toMillis() - 100)
                    .isLessThan(COMMAND_TIMEOUT.toMillis() + 1_500);
            assertThat(second).isLessThan(500);
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
        }

        verify(tmdbClient, times(2)).getMovieDetail(27205L);
        assertThat(logs.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains(MovieDetailService.CACHE, "bypassing fail-open caches"));
    }

    private static long elapsedMillis(Runnable action) {
        long start = System.nanoTime();
        action.run();
        return Duration.ofNanos(System.nanoTime() - start).toMillis();
    }

    private static byte[] key(long movieId) {
        return ("v4:" + MovieDetailService.CACHE + "::" + movieId).getBytes(StandardCharsets.UTF_8);
    }

    private static TmdbMovieDetail movie(long id) {
        return new TmdbMovieDetail(id, "인셉션", "Inception", "꿈속의 꿈", "꿈을 훔치는 사람들", "/p.jpg", "/b.jpg",
                "https://image.tmdb.org/t/p/w342/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg", "2010-07-15", 148,
                List.of(), 8.369, 37000, "en", List.of("United States of America"), "tt1375666");
    }
}
