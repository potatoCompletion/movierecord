package com.my.movierecord.person.service;

import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.convert.ConversionService;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.connection.RedisStringCommands.SetOption;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import tools.jackson.databind.json.JsonMapper;

import static com.my.movierecord.person.service.PersonDetailFixtures.person;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 운영 캐시 구성({@code prod} 프로필 {@code RedisCacheManager})과 Spring Boot 가 구성한 {@link JsonMapper} 로
 * Redis 에 오가는 바이트를 확인한다. Redis 연결은 목으로 바꿔 GET 이 돌려줄 값을 정하고 SET 으로 저장된 값을 잡는다.
 */
@SpringJUnitConfig(PersonDetailRedisCacheTest.Config.class)
@ActiveProfiles("prod")
@TestPropertySource(properties = {"app.cache.person-detail.ttl=6h", "app.cache.fail-open.cooldown=5s"})
class PersonDetailRedisCacheTest {

    private static final byte[] KEY = ("v4:" + PersonDetailService.CACHE + "::287").getBytes(StandardCharsets.UTF_8);

    @Configuration
    @ImportAutoConfiguration(JacksonAutoConfiguration.class)
    @Import({CacheConfig.class, PersonDetailService.class})
    static class Config {
        @Bean
        static ConversionService conversionService() {
            return ApplicationConversionService.getSharedInstance();
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    RedisConnectionFactory connectionFactory;

    @MockitoBean
    RedisConnection connection;

    @MockitoBean
    RedisStringCommands stringCommands;

    @Autowired
    JsonMapper bootJsonMapper;

    @Autowired
    PersonDetailService service;

    @BeforeEach
    void wireConnection() {
        given(connectionFactory.getConnection()).willReturn(connection);
        given(connection.stringCommands()).willReturn(stringCommands);
        given(tmdbClient.getPersonDetail(287L)).willReturn(person(287L));
    }

    @Test
    void Boot_JsonMapper_로_저장한_값을_다음_요청에서_같은_값으로_읽는다() {
        PersonDetail first = service.getPerson(287L);
        byte[] stored = capturePut();

        reset(stringCommands);
        given(stringCommands.get(KEY)).willReturn(stored);
        clearInvocations(tmdbClient);

        PersonDetail second = service.getPerson(287L);

        assertThat(second).isNotSameAs(first).isEqualTo(first);
        verify(tmdbClient, never()).getPersonDetail(287L);
        verify(stringCommands, never()).set(any(), any(), any(Expiration.class), any(SetOption.class));
    }

    @Test
    void 깨진_JSON_은_미스로_보고_TMDB_값으로_덮어쓴다() throws Exception {
        given(stringCommands.get(KEY)).willReturn("{\"id\":287,\"filmography\":[".getBytes(StandardCharsets.UTF_8));

        PersonDetail result = service.getPerson(287L);

        assertThat(result.getName()).isEqualTo("인물 287");
        verify(tmdbClient, times(1)).getPersonDetail(287L);
        PersonDetail rewritten = bootJsonMapper.readValue(capturePut(), PersonDetail.class);
        assertThat(rewritten).isEqualTo(result);
    }

    @Test
    void 타입이_맞지_않는_JSON_도_미스로_보고_덮어쓴다() {
        given(stringCommands.get(KEY)).willReturn("[1,2,3]".getBytes(StandardCharsets.UTF_8));

        assertThat(service.getPerson(287L).getId()).isEqualTo(287L);

        verify(tmdbClient, times(1)).getPersonDetail(287L);
        capturePut();
    }

    private byte[] capturePut() {
        ArgumentCaptor<byte[]> value = ArgumentCaptor.forClass(byte[].class);
        verify(stringCommands).set(eq(KEY), value.capture(), any(Expiration.class), any(SetOption.class));
        return value.getValue();
    }
}
