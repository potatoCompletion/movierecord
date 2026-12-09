package com.my.movierecord.person.service;

import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import tools.jackson.databind.json.JsonMapper;

import static com.my.movierecord.person.service.PersonDetailFixtures.person;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Redis 가 응답하지 않을 때 인물 상세 요청이 Redis 를 몇 번 기다리는지. 운영과 같은 {@link CacheConfig}의 Redis 캐시 매니저와
 * 오류 처리기를 쓰고, 연결을 얻을 때마다 실패하는 연결 팩토리로 Redis 장애를 흉내 낸다(실제 장애에서는 이 한 번이 타임아웃 대기다).
 */
@SpringJUnitConfig(PersonDetailRedisOutageTest.Config.class)
class PersonDetailRedisOutageTest {

    @Configuration
    @Import({CacheConfig.class, PersonDetailService.class})
    static class Config {

        @Bean
        RedisConnectionFactory redisConnectionFactory() {
            RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
            given(factory.getConnection()).willThrow(new RedisConnectionFailureException("redis down"));
            return factory;
        }

        @Bean
        RedisCacheManager cacheManager(RedisConnectionFactory redisConnectionFactory) {
            return new CacheConfig().cacheManager(redisConnectionFactory, JsonMapper.builder().build(),
                    Duration.ofHours(6), Duration.ofMinutes(1), Duration.ofSeconds(1));
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    PersonDetailService service;

    @Autowired
    RedisConnectionFactory redisConnectionFactory;

    @Test
    void Redis_장애_중_첫_요청은_Redis_를_한_번만_기다리고_뒤이은_요청은_기다리지_않는다() {
        given(tmdbClient.getPersonDetail(287L)).willReturn(person(287L));

        // 첫 요청: 캐시 조회에서 실패(한 번) → TMDB → 저장은 건너뜀.
        assertThat(service.getPerson(287L).getId()).isEqualTo(287L);
        verify(redisConnectionFactory, times(1)).getConnection();

        // cooldown 안의 요청: Redis 에 가지 않고 TMDB 로.
        assertThat(service.getPerson(287L).getId()).isEqualTo(287L);
        verify(redisConnectionFactory, times(1)).getConnection();
        verify(tmdbClient, times(2)).getPersonDetail(287L);
    }
}
