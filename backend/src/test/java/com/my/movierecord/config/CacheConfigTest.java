package com.my.movierecord.config;

import com.my.movierecord.booking.dto.CinemaMovie;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.TmdbGenreItem;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/**
 * RedisCacheManager 는 build/initializeCaches 시점에 Redis 에 접속하지 않으므로
 * mock RedisConnectionFactory 로 설정만 검증한다.
 */
class CacheConfigTest {

    private static final String CACHE_VERSION_PREFIX = "v4:";

    private RedisCacheManager cacheManager;

    @BeforeEach
    void setUp() {
        cacheManager = new CacheConfig().cacheManager(mock(RedisConnectionFactory.class), JsonMapper.builder().build(),
                Duration.ofHours(6), Duration.ofSeconds(5), Duration.ofSeconds(1));
        // builder().build() 는 캐시를 초기화하지 않으므로 명시적으로 초기화해야 getCacheConfigurations() 가 채워진다.
        cacheManager.initializeCaches();
    }

    @ParameterizedTest
    @ValueSource(strings = {"dailyBoxOffice", "nowPlaying", "upcomingMovies", "todaySpotlight",
            "lotteBookableMovies", "megaboxBookableMovies", "personDetail.v1", "movieDetail.v1"})
    void 개별_설정된_캐시는_버전_접두사가_붙은_키를_쓴다(String cacheName) {
        Map<String, RedisCacheConfiguration> configs = cacheManager.getCacheConfigurations();

        assertThat(configs).containsKey(cacheName);
        assertThat(configs.get(cacheName).getKeyPrefixFor(cacheName))
                .isEqualTo(CACHE_VERSION_PREFIX + cacheName + "::");
    }

    @Test
    void upcomingMovies_값은_타입_고정_직렬화로_UpcomingItem_인스턴스로_복원된다() {
        SerializationPair<Object> values = cacheManager.getCacheConfigurations()
                .get("upcomingMovies").getValueSerializationPair();
        List<UpcomingItem> original = List.of(
                new UpcomingItem(1L, "제목", "Title", "/p.jpg", "https://img/p.jpg", "2026-10-01", true));

        Object restored = values.read(values.write(original));

        assertThat(restored).isInstanceOf(List.class);
        assertThat((List<?>) restored).singleElement().isInstanceOf(UpcomingItem.class).isEqualTo(original.get(0));
    }

    @Test
    void nowPlaying_값은_타입_고정_직렬화로_NowPlayingItem_인스턴스로_복원된다() {
        // HomeController 가 값을 NowPlayingItem 으로 읽는다. Map 으로 복원되면 ClassCastException 으로 홈이 500 이 된다.
        SerializationPair<Object> values = cacheManager.getCacheConfigurations()
                .get("nowPlaying").getValueSerializationPair();
        List<NowPlayingItem> original = List.of(
                new NowPlayingItem(1L, "제목", "Title", "/p.jpg", "https://img/p.jpg"));

        Object restored = values.read(values.write(original));

        assertThat((List<?>) restored).singleElement().isInstanceOf(NowPlayingItem.class).isEqualTo(original.get(0));
    }

    @Test
    void nowPlaying_은_기존_범용_직렬화기로_저장된_값도_NowPlayingItem_으로_읽는다() {
        // 배포 시점에 Redis 에 남아 있는 v4 캐시 값(타입 정보 없는 JSON)을 버전 변경 없이 그대로 읽을 수 있어야 한다.
        byte[] legacy = GenericJacksonJsonRedisSerializer.builder().build().serialize(List.of(
                new NowPlayingItem(1L, "제목", "Title", "/p.jpg", "https://img/p.jpg")));
        SerializationPair<Object> values = cacheManager.getCacheConfigurations()
                .get("nowPlaying").getValueSerializationPair();

        Object restored = values.read(java.nio.ByteBuffer.wrap(legacy));

        assertThat((List<?>) restored).singleElement().isInstanceOf(NowPlayingItem.class)
                .extracting(item -> ((NowPlayingItem) item).id()).isEqualTo(1L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"lotteBookableMovies", "megaboxBookableMovies"})
    void 영화관_예매목록은_CinemaMovie_인스턴스로_복원되고_TTL은_6시간이다(String cacheName) {
        // BookingLinkService 가 값을 CinemaMovie 로 읽는다. Map 으로 복원되면 상세 페이지가 500 이 된다.
        RedisCacheConfiguration config = cacheManager.getCacheConfigurations().get(cacheName);
        SerializationPair<Object> values = config.getValueSerializationPair();
        List<CinemaMovie> original = List.of(new CinemaMovie("25121", "폭설"));

        Object restored = values.read(values.write(original));

        assertThat((List<?>) restored).singleElement().isInstanceOf(CinemaMovie.class).isEqualTo(original.get(0));
        assertThat(config.getTtlFunction().getTimeToLive(cacheName, original)).isEqualTo(java.time.Duration.ofHours(6));
    }

    @Test
    void 영화_상세는_TmdbMovieDetail_인스턴스로_복원되고_TTL은_1시간이다() {
        // ContentDetailApiService 가 값의 필드(title, imdbId 등)를 읽는다. Map 으로 복원되면 영화 상세·예매 링크가 깨진다.
        RedisCacheConfiguration config = cacheManager.getCacheConfigurations().get("movieDetail.v1");
        SerializationPair<Object> values = config.getValueSerializationPair();
        TmdbMovieDetail original = new TmdbMovieDetail(27205L, "인셉션", "Inception", "태그", "줄거리", "/p.jpg",
                "/b.jpg", "https://img/p.jpg", "https://img/b.jpg", "2010-07-15", 148,
                List.of(new TmdbGenreItem(28L, "액션")), 8.4, 37000, "en", List.of("US"), "tt1375666");

        Object restored = values.read(values.write(original));

        assertThat(restored).isInstanceOf(TmdbMovieDetail.class).isEqualTo(original);
        assertThat(config.getTtlFunction().getTimeToLive("movieDetail.v1", original))
                .isEqualTo(java.time.Duration.ofHours(1));
    }

    @Test
    void 다른_캐시는_타입_정보_없는_JSON으로_저장돼_Map으로_복원된다() {
        // 개별 설정이 없는 캐시는 기본 설정(범용 직렬화기)을 쓴다. dailyBoxOffice·todaySpotlight 는 홈 API 가 필드를 읽어 타입을 고정했다.
        SerializationPair<Object> values = ((RedisCache) cacheManager.getCache("unregisteredCache"))
                .getCacheConfiguration().getValueSerializationPair();
        List<UpcomingItem> original = List.of(
                new UpcomingItem(1L, "제목", "Title", "/p.jpg", "https://img/p.jpg", "2026-10-01", true));

        Object restored = values.read(values.write(original));

        assertThat((List<?>) restored).singleElement().isInstanceOf(Map.class);
    }

    @Test
    void 기본_설정으로_생성되는_캐시도_버전_접두사가_붙은_키를_쓴다() {
        String cacheName = "unregisteredCache";

        RedisCache cache = (RedisCache) cacheManager.getCache(cacheName);

        assertThat(cache).isNotNull();
        assertThat(cache.getCacheConfiguration().getKeyPrefixFor(cacheName))
                .isEqualTo(CACHE_VERSION_PREFIX + cacheName + "::");
    }

    /** 인물 상세처럼 저장소 장애를 캐시 미스로 바꾸는 캐시는 Redis 오류 뒤 잠시 Redis 를 건너뛰는 writer 를 쓴다. */
    @Test
    void 캐시들은_fail_open_writer_위에서_동작한다() {
        RedisCache cache = (RedisCache) cacheManager.getCache("personDetail.v1");

        assertThat(cache).isNotNull();
        assertThat(cache.getNativeCache()).isInstanceOf(FailOpenRedisCacheWriter.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "PT-1S"})
    void fail_open_cooldown_이_0_이하면_시작하지_않는다(String cooldown) {
        assertThatThrownBy(() -> CacheConfig.requireValidFailOpenCooldown(Duration.parse(cooldown), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.cache.fail-open.cooldown");
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT1S", "PT0.5S"})
    void fail_open_cooldown_이_Redis_타임아웃_이하면_시작하지_않는다(String cooldown) {
        assertThatThrownBy(() -> CacheConfig.requireValidFailOpenCooldown(Duration.parse(cooldown), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spring.data.redis.timeout");
    }

    @Test
    void fail_open_cooldown_이_Redis_타임아웃보다_길거나_타임아웃_설정이_없으면_통과한다() {
        assertThatCode(() -> CacheConfig.requireValidFailOpenCooldown(Duration.ofSeconds(5), Duration.ofSeconds(1)))
                .doesNotThrowAnyException();
        assertThatCode(() -> CacheConfig.requireValidFailOpenCooldown(Duration.ofSeconds(5), null))
                .doesNotThrowAnyException();
    }

    @Test
    void 운영_설정의_fail_open_cooldown_은_운영_Redis_타임아웃보다_길다() throws Exception {
        Properties base = new Properties();
        Properties prod = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/application.properties");
             InputStream prodIn = getClass().getResourceAsStream("/application-prod.properties")) {
            base.load(in);
            prod.load(prodIn);
        }
        Duration cooldown = DurationStyle.detectAndParse(
                base.getProperty("app.cache.fail-open.cooldown"));
        Duration timeout = DurationStyle.detectAndParse(
                prod.getProperty("spring.data.redis.timeout"));

        assertThatCode(() -> CacheConfig.requireValidFailOpenCooldown(cooldown, timeout)).doesNotThrowAnyException();
    }
}
