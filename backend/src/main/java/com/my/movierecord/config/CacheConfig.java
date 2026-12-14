package com.my.movierecord.config;

import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.booking.dto.CinemaMovie;
import com.my.movierecord.content.service.MovieDetailService;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.person.service.PersonDetailService;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.cache.CacheKeyPrefix;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;

@EnableCaching
@Configuration
public class CacheConfig implements CachingConfigurer {

    /**
     * 캐시 키 버전 접두사. 캐시 값은 타입 정보 없이 JSON으로 저장되어 LinkedHashMap 으로 복원되므로,
     * 캐시된 값의 구조 또는 의미가 바뀌면 이 값을 올려 옛 캐시를 무효화한다.
     * 필드 구성이 그대로여도 값의 형식이나 출처가 바뀌면 대상이다 (예: 포스터 URL 이 /uploads/ 경로에서 TMDB CDN URL 로 변경).
     * 올리지 않으면 TTL 만료 전까지 옛 값이 그대로 서빙된다.
     * 예외로 Java 코드가 값을 타입으로 읽는 캐시(nowPlaying, upcomingMovies, dailyBoxOffice, todaySpotlight, 영화관 예매 목록)는
     * 타입 고정 직렬화기를 쓴다. 템플릿에서만 읽는 캐시는 Map 이어도 동작하지만, Java 코드에서 필드를 읽기 시작하면 여기에 추가해야 한다.
     * 타입 고정 캐시의 DTO({@code NowPlayingItem}, {@code UpcomingItem}, {@code BoxOfficeItemDto}, {@code SpotlightDto},
     * {@code CinemaMovie})의 필드를 바꾸거나 빼면, 옛 값이 새 타입으로 읽히지 않거나 잘못 읽히므로 이 값을 올린다.
     */
    private static final String CACHE_VERSION = "v4";

    /**
     * 캐시 저장소 장애를 캐시 미스로 바꿔 원래 호출로 진행하는 캐시. Redis 가 죽어도 API 가 함께 죽지 않게 한다.
     * 목록에 없는 캐시는 지금처럼 예외가 그대로 전파된다.
     */
    static final Set<String> FAIL_OPEN_CACHES = Set.of(PersonDetailService.CACHE, MovieDetailService.CACHE);

    @Override
    public CacheErrorHandler errorHandler() {
        return new FailOpenCacheErrorHandler(FAIL_OPEN_CACHES);
    }

    @Bean
    @Profile("prod")
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, ObjectMapper objectMapper,
                                          @Value("${app.cache.person-detail.ttl}") Duration personDetailTtl,
                                          @Value("${app.cache.fail-open.cooldown}") Duration failOpenCooldown,
                                          @Value("${spring.data.redis.timeout:#{null}}") Duration redisCommandTimeout) {
        requireValidFailOpenCooldown(failOpenCooldown, redisCommandTimeout);
        GenericJacksonJsonRedisSerializer serializer = GenericJacksonJsonRedisSerializer.builder().build();

        RedisCacheConfiguration config = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofHours(1))
                .computePrefixWith(CacheKeyPrefix.prefixed(CACHE_VERSION + ":"))
                .serializeKeysWith(SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(SerializationPair.fromSerializer(serializer))
                .disableCachingNullValues();

        RedisCacheConfiguration oneDayConfig = config.entryTtl(Duration.ofDays(1));

        // 타입 정보 없는 JSON 은 LinkedHashMap 으로 복원되므로, 컨트롤러가 필드를 읽는 캐시는 타입을 고정한다.
        // 저장 형식은 범용 직렬화기와 같은 평범한 JSON 이라 이미 저장된 값도 그대로 읽힌다.
        RedisCacheConfiguration nowPlayingConfig = typedList(oneDayConfig, objectMapper, NowPlayingItem.class);
        RedisCacheConfiguration upcomingConfig = typedList(oneDayConfig, objectMapper, UpcomingItem.class);
        // 영화관 예매 가능 목록: 새 사전 예매작이 하루 가까이 늦게 잡히지 않도록 6시간으로 둔다.
        RedisCacheConfiguration cinemaMoviesConfig =
                typedList(config.entryTtl(Duration.ofHours(6)), objectMapper, CinemaMovie.class);

        // 인물 상세(/api/people/{id}): API 응답 모델을 그대로 담는다. 값 크기와 TTL 근거는 application.properties 참고.
        // 값 형식 버전은 캐시 이름(PersonDetailService.CACHE)에 따로 있어 키는 v4:personDetail.v1::{id} 다.
        RedisCacheConfiguration personDetailConfig = typed(config.entryTtl(personDetailTtl), objectMapper,
                objectMapper.getTypeFactory().constructType(PersonDetail.class));

        // 영화 상세(/api/movies/{id}와 예매 링크가 같이 읽는 TMDB 상세): 서비스 코드가 필드를 읽으므로 타입을 고정한다.
        // 키는 v4:movieDetail.v1::{id} 다. TTL 근거는 MovieDetailService.TTL 참고.
        RedisCacheConfiguration movieDetailConfig = typed(config.entryTtl(MovieDetailService.TTL), objectMapper,
                objectMapper.getTypeFactory().constructType(TmdbMovieDetail.class));

        // fail-open 캐시는 Redis 오류 뒤 잠시 Redis 를 건너뛴다(조회·저장에서 타임아웃을 두 번 기다리지 않게).
        RedisCacheWriter cacheWriter = new FailOpenRedisCacheWriter(
                RedisCacheWriter.nonLockingRedisCacheWriter(connectionFactory), FAIL_OPEN_CACHES, failOpenCooldown);
        return RedisCacheManager.builder(cacheWriter)
                .cacheDefaults(config)
                .withCacheConfiguration("dailyBoxOffice", typedList(oneDayConfig, objectMapper, BoxOfficeItemDto.class))
                .withCacheConfiguration("nowPlaying", nowPlayingConfig)
                .withCacheConfiguration("upcomingMovies", upcomingConfig)
                .withCacheConfiguration("todaySpotlight", typedList(oneDayConfig, objectMapper, SpotlightDto.class))
                .withCacheConfiguration("lotteBookableMovies", cinemaMoviesConfig)
                .withCacheConfiguration("megaboxBookableMovies", cinemaMoviesConfig)
                .withCacheConfiguration(PersonDetailService.CACHE, personDetailConfig)
                .withCacheConfiguration(MovieDetailService.CACHE, movieDetailConfig)
                .build();
    }

    /**
     * fail-open 캐시의 건너뛰기 시간 검사. 0 이하면 건너뛰지 않으므로 Redis 가 멈췄을 때 요청마다 타임아웃을 다시 기다리고,
     * Redis 명령 타임아웃({@code spring.data.redis.timeout}) 이하면 다시 써 보는 호출이 아직 타임아웃을 기다리는 동안 다음
     * 호출이 또 써 보게 된다. 둘 다 설정 실수라 시작을 막는다. 타임아웃을 설정하지 않았으면 비교하지 않는다.
     */
    static void requireValidFailOpenCooldown(Duration cooldown, Duration redisCommandTimeout) {
        if (cooldown == null || cooldown.isNegative() || cooldown.isZero()) {
            throw new IllegalStateException("app.cache.fail-open.cooldown must be positive: " + cooldown);
        }
        if (redisCommandTimeout != null && cooldown.compareTo(redisCommandTimeout) <= 0) {
            throw new IllegalStateException("app.cache.fail-open.cooldown (" + cooldown
                    + ") must be longer than spring.data.redis.timeout (" + redisCommandTimeout + ")");
        }
    }

    private static RedisCacheConfiguration typedList(RedisCacheConfiguration base, ObjectMapper objectMapper,
                                                     Class<?> elementType) {
        return typed(base, objectMapper,
                objectMapper.getTypeFactory().constructCollectionType(List.class, elementType));
    }

    private static RedisCacheConfiguration typed(RedisCacheConfiguration base, ObjectMapper objectMapper,
                                                 JavaType valueType) {
        JacksonJsonRedisSerializer<Object> serializer = new JacksonJsonRedisSerializer<>(objectMapper, valueType);
        return base.serializeValuesWith(SerializationPair.fromSerializer(serializer));
    }
}
