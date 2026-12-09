package com.my.movierecord.person.service;

import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.core.convert.ConversionService;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.stereotype.Component;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import tools.jackson.databind.json.JsonMapper;

import static com.my.movierecord.person.service.PersonDetailFixtures.person;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 운영 캐시 구성({@code prod} 프로필의 {@link RedisCacheManager})에 연결할 수 없는 Redis 를 붙여, Redis 장애가
 * 인물 API 장애로 번지지 않고 TMDB 직접 호출로 이어지는지 확인한다. 실제 Lettuce 연결 실패를 쓴다.
 */
@SpringJUnitConfig(PersonDetailRedisFallbackTest.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {"app.cache.person-detail.ttl=6h", "app.cache.fail-open.cooldown=5s"})
class PersonDetailRedisFallbackTest {

    @Configuration
    @Import({CacheConfig.class, PersonDetailService.class, OtherCachedBean.class})
    static class Config {
        /** 운영(Spring Boot)처럼 "6h" 같은 기간 문자열을 Duration 으로 바꾼다. */
        @Bean
        static ConversionService conversionService() {
            return ApplicationConversionService.getSharedInstance();
        }

        @Bean
        JsonMapper objectMapper() {
            return JsonMapper.builder().build();
        }

        /** 아무도 듣지 않는 포트. 연결이 곧바로 거부된다. */
        @Bean
        LettuceConnectionFactory redisConnectionFactory() throws IOException {
            int port;
            try (ServerSocket socket = new ServerSocket(0)) {
                port = socket.getLocalPort();
            }
            LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                    .commandTimeout(Duration.ofSeconds(1))
                    .build();
            return new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", port), client);
        }
    }

    /** fail-open 목록에 없는 캐시. 기존처럼 저장소 오류가 그대로 전파돼야 한다. */
    @Component
    static class OtherCachedBean {
        @Cacheable(cacheNames = "nowPlaying", key = "'default'")
        public List<String> load() {
            return List.of("x");
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    PersonDetailService service;

    @Autowired
    OtherCachedBean otherCachedBean;

    @Autowired
    RedisCacheManager cacheManager;

    @Test
    void Redis_장애면_캐시를_건너뛰고_TMDB_를_직접_부른다() {
        given(tmdbClient.getPersonDetail(287L)).willReturn(person(287L));

        assertThat(service.getPerson(287L).getName()).isEqualTo("인물 287");
        assertThat(service.getPerson(287L).getName()).isEqualTo("인물 287");

        verify(tmdbClient, times(2)).getPersonDetail(287L);
    }

    @Test
    void 다른_캐시의_Redis_오류는_지금처럼_전파된다() {
        assertThatThrownBy(() -> otherCachedBean.load()).isInstanceOf(RedisConnectionFailureException.class);
    }

    @Test
    void 운영_직렬화기로_저장한_값을_같은_타입으로_읽는다() {
        RedisCacheConfiguration config = cacheManager.getCacheConfigurations().get(PersonDetailService.CACHE);
        assertThat(config.getTtlFunction().getTimeToLive("k", null)).isEqualTo(Duration.ofHours(6));

        given(tmdbClient.getPersonDetail(287L)).willReturn(person(287L));
        PersonDetail value = service.getPerson(287L);
        ByteBuffer written = config.getValueSerializationPair().write(value);
        Object read = config.getValueSerializationPair().read(written);

        assertThat(read).isInstanceOf(PersonDetail.class).isEqualTo(value);
        PersonDetail restored = (PersonDetail) read;
        assertThat(restored.getFilmography()).hasSize(2);
        assertThat(restored.getFilmography().get(0).getMediaType()).isEqualTo(ContentMediaType.MOVIE);
        assertThat(restored.getFilmography().get(1).getMediaType()).isEqualTo(ContentMediaType.TV);
    }
}
