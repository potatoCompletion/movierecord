package com.my.movierecord.person.service;

import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.ExternalApiTransientException;
import com.my.movierecord.config.CacheConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static com.my.movierecord.person.service.PersonDetailFixtures.person;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@link PersonDetailService} 캐시 동작. 운영과 같은 {@link CacheConfig}(오류 처리기 포함)에 메모리 캐시를 붙여
 * 성공 응답만 캐시되고 오류는 캐시되지 않는지 확인한다.
 */
@SpringJUnitConfig(PersonDetailCacheTest.Config.class)
class PersonDetailCacheTest {

    @Configuration
    @Import({CacheConfig.class, PersonDetailService.class})
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    PersonDetailService service;

    @Autowired
    CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void 같은_인물은_두_번째부터_캐시에서_준다() {
        given(tmdbClient.getPersonDetail(287L)).willReturn(person(287L));

        PersonDetail first = service.getPerson(287L);
        PersonDetail second = service.getPerson(287L);

        assertThat(second).isEqualTo(first);
        assertThat(second.getName()).isEqualTo("인물 287");
        verify(tmdbClient, times(1)).getPersonDetail(287L);
    }

    @Test
    void 다른_인물은_따로_캐시된다() {
        given(tmdbClient.getPersonDetail(1L)).willReturn(person(1L));
        given(tmdbClient.getPersonDetail(2L)).willReturn(person(2L));

        assertThat(service.getPerson(1L).getId()).isEqualTo(1L);
        assertThat(service.getPerson(2L).getId()).isEqualTo(2L);
        assertThat(service.getPerson(1L).getId()).isEqualTo(1L);

        verify(tmdbClient, times(1)).getPersonDetail(1L);
        verify(tmdbClient, times(1)).getPersonDetail(2L);
    }

    @Test
    void 인물_없음은_캐시하지_않는다() {
        given(tmdbClient.getPersonDetail(5L)).willReturn(null).willReturn(person(5L));

        assertThatThrownBy(() -> service.getPerson(5L)).isInstanceOf(ContentNotFoundException.class);
        assertThat(service.getPerson(5L).getId()).isEqualTo(5L);

        verify(tmdbClient, times(2)).getPersonDetail(5L);
    }

    @Test
    void TMDB_오류는_캐시하지_않는다() {
        given(tmdbClient.getPersonDetail(7L))
                .willThrow(new ExternalApiClientException("tmdb", 404, "not found"))
                .willThrow(new ExternalApiClientException("tmdb", 401, "unauthorized"))
                .willThrow(new ExternalApiTransientException("tmdb", 503, "unavailable"))
                .willReturn(person(7L));

        assertThatThrownBy(() -> service.getPerson(7L)).isInstanceOf(ExternalApiClientException.class);
        assertThatThrownBy(() -> service.getPerson(7L)).isInstanceOf(ExternalApiClientException.class);
        assertThatThrownBy(() -> service.getPerson(7L)).isInstanceOf(ExternalApiTransientException.class);
        assertThat(service.getPerson(7L).getId()).isEqualTo(7L);
        assertThat(service.getPerson(7L).getId()).isEqualTo(7L);

        // 오류 세 번은 매번 TMDB 로 가고, 성공 뒤에는 캐시에서 준다.
        verify(tmdbClient, times(4)).getPersonDetail(7L);
        assertThat(cacheManager.getCache(PersonDetailService.CACHE).get(7L)).isNotNull();
    }
}
