package com.my.movierecord.config;

import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 홈 API 가 Java 코드에서 필드를 읽는 두 캐시(dailyBoxOffice, todaySpotlight)가 DTO 로 복원되는지 확인한다.
 * 범용 직렬화기로 저장돼 있던 값(배포 시점에 Redis 에 남아 있는 v4 값)도 그대로 읽혀야 캐시 버전을 올리지 않아도 된다.
 * 실제 Redis 에서의 확인은 {@code HomeCacheRedisContainerTest}(CI)가 한다.
 */
class HomeCacheSerializationTest {

    private static final List<BoxOfficeItemDto> BOX_OFFICE = List.of(
            new BoxOfficeItemDto(1, "주토피아 2", "https://image.tmdb.org/t/p/w342/z.jpg", 3_456_789L, 1084242L, "movie"),
            new BoxOfficeItemDto(2, "못 찾은 영화", null, 12_000L, null, null));

    private static final List<SpotlightDto> SPOTLIGHTS = List.of(
            new SpotlightDto(272L, "배트맨 비긴즈", "Batman Begins", "/p.jpg", "/b.jpg",
                    "https://image.tmdb.org/t/p/w500/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg",
                    "2005", "줄거리", 7.7, "85%"),
            new SpotlightDto(273L, "평점 없음", null, null, null, null, null, null, null, null, null));

    private RedisCacheManager cacheManager;

    @BeforeEach
    void setUp() {
        cacheManager = new CacheConfig().cacheManager(mock(RedisConnectionFactory.class), JsonMapper.builder().build(),
                Duration.ofHours(6), Duration.ofSeconds(5), Duration.ofSeconds(1));
        cacheManager.initializeCaches();
    }

    @Test
    void 박스오피스는_BoxOfficeItemDto_로_복원되고_TTL은_하루다() {
        RedisCacheConfiguration config = cacheManager.getCacheConfigurations().get("dailyBoxOffice");
        SerializationPair<Object> values = config.getValueSerializationPair();

        Object restored = values.read(values.write(BOX_OFFICE));

        assertThat((List<?>) restored).hasSize(2).allMatch(BoxOfficeItemDto.class::isInstance);
        assertThat(restored).isEqualTo(BOX_OFFICE);
        assertThat(config.getTtlFunction().getTimeToLive("dailyBoxOffice", BOX_OFFICE)).isEqualTo(Duration.ofDays(1));
    }

    @Test
    void 스포트라이트는_SpotlightDto_로_복원되고_TTL은_하루다() {
        RedisCacheConfiguration config = cacheManager.getCacheConfigurations().get("todaySpotlight");
        SerializationPair<Object> values = config.getValueSerializationPair();

        Object restored = values.read(values.write(SPOTLIGHTS));

        assertThat((List<?>) restored).hasSize(2).allMatch(SpotlightDto.class::isInstance);
        assertThat(restored).isEqualTo(SPOTLIGHTS);
        assertThat(config.getTtlFunction().getTimeToLive("todaySpotlight", SPOTLIGHTS)).isEqualTo(Duration.ofDays(1));
    }

    @Test
    void 기존_범용_직렬화기로_저장된_값도_DTO_로_읽는다() {
        GenericJacksonJsonRedisSerializer legacy = GenericJacksonJsonRedisSerializer.builder().build();

        Object boxOffice = cacheManager.getCacheConfigurations().get("dailyBoxOffice").getValueSerializationPair()
                .read(ByteBuffer.wrap(legacy.serialize(BOX_OFFICE)));
        Object spotlights = cacheManager.getCacheConfigurations().get("todaySpotlight").getValueSerializationPair()
                .read(ByteBuffer.wrap(legacy.serialize(SPOTLIGHTS)));

        assertThat(boxOffice).isEqualTo(BOX_OFFICE);
        assertThat(spotlights).isEqualTo(SPOTLIGHTS);
    }
}
