package com.my.movierecord.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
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
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * fail-open 이 아닌 캐시의 비동기 저장이 실제 Redis 에서 실패할 때 {@link FailOpenRedisCacheWriter}가 WARN 로그를 남기는지 본다.
 *
 * <ul>
 *   <li>Redis 가 쓰기를 거부할 때(OOM): 저장은 요청 스레드 밖에서 실패하고, 로그에 가장 안쪽 원인(OOM)이 남는다.</li>
 *   <li>Redis 가 멈췄을 때(컨테이너 일시정지, 연결은 살아 있고 응답 없음): 저장 호출은 기다리지 않고 돌아오고, 비동기 저장은
 *       Lettuce 명령 타임아웃(1초)에 실패로 끝나 로그가 남는다. 타임아웃이 없다면 이 로그는 나오지 않는다.</li>
 * </ul>
 *
 * <p>Docker 가 없으면 건너뛴다(로컬). CI 에서는 {@code DockerAvailableInCiTest}가 Docker 가 있는지 확인한다.
 */
@SpringJUnitConfig(RedisAsyncStoreFailureContainerTest.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {"app.cache.person-detail.ttl=6h", "app.cache.fail-open.cooldown=5s",
        "spring.data.redis.timeout=1s"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@Testcontainers(disabledWithoutDocker = true)
class RedisAsyncStoreFailureContainerTest {

    /** fail-open 목록에 없는 캐시. 따로 설정하지 않은 이름이라 기본 구성(범용 JSON 직렬화)으로 만들어진다. */
    private static final String CACHE = "asyncStoreProbe";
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
    @Import(CacheConfig.class)
    static class Config {
        @Bean
        static ConversionService conversionService() {
            return ApplicationConversionService.getSharedInstance();
        }

        /** 운영(Spring Boot 자동 구성)처럼 명령 타임아웃을 준다. Lettuce 의 기본 ClientOptions 는 명령 타임아웃을 켠다. */
        @Bean
        LettuceConnectionFactory redisConnectionFactory(@Value("${test.redis.host}") String host,
                                                        @Value("${test.redis.port}") int port) {
            LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                    .commandTimeout(COMMAND_TIMEOUT)
                    .build();
            return new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port), client);
        }
    }

    @Autowired
    CacheManager cacheManager;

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
    void Redis_가_쓰기를_거부하면_비동기_저장_실패를_WARN_로그로_남긴다() {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            connection.serverCommands().setConfig("maxmemory-policy", "noeviction");
            connection.serverCommands().setConfig("maxmemory", "1");
        }

        cache().put("k1", "v1");

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(logs.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains(CACHE, "async store failed", "OOM")
                    .doesNotContain("k1");
        }));
        assertThat(exists("k1")).isFalse();
    }

    @Test
    void Redis_가_멈추면_저장은_기다리지_않고_명령_타임아웃에_실패해_로그가_남는다() {
        // 연결을 먼저 맺어 둔다(멈춘 뒤 새 연결을 맺느라 기다리는 시간을 빼고 명령 타임아웃만 보도록).
        cache().put("warm", "v");
        await().atMost(Duration.ofSeconds(5)).until(() -> exists("warm"));

        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
        try {
            long start = System.nanoTime();
            cache().put("k2", "v2");
            long putMillis = Duration.ofNanos(System.nanoTime() - start).toMillis();

            assertThat(putMillis).as("요청 스레드는 저장을 기다리지 않는다").isLessThan(500);
            await().atMost(COMMAND_TIMEOUT.plusSeconds(4)).untilAsserted(() -> assertThat(logs.list)
                    .anySatisfy(event -> assertThat(event.getFormattedMessage())
                            .contains(CACHE, "async store failed", "RedisCommandTimeoutException")));
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
        }
    }

    private Cache cache() {
        Cache cache = cacheManager.getCache(CACHE);
        assertThat(cache).isNotNull();
        return cache;
    }

    private boolean exists(String key) {
        try (RedisConnection connection = connectionFactory.getConnection()) {
            return Boolean.TRUE.equals(connection.keyCommands()
                    .exists(("v4:" + CACHE + "::" + key).getBytes(StandardCharsets.UTF_8)));
        }
    }
}
