package com.my.movierecord.tmdb.service;

import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** nowPlaying 캐시가 실패 fallback 의 빈 목록을 저장하지 않는지 실제 캐시 프록시로 검증한다. */
@SpringJUnitConfig
class TmdbHomeServiceCacheTest {

    @Configuration
    @EnableCaching
    static class Config {

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        TmdbHomeService tmdbHomeService(TmdbClient tmdbClient) {
            return new TmdbHomeService(tmdbClient);
        }
    }

    @MockitoBean
    TmdbClient tmdbClient;

    @Autowired
    TmdbHomeService tmdbHomeService;

    @Test
    void nowPlaying_빈_목록은_캐시하지_않고_성공한_목록만_캐시한다() {
        List<NowPlayingItem> playing = List.of(new NowPlayingItem(1L, "제목", "Title", null, null));
        given(tmdbClient.getNowPlaying()).willReturn(List.of(), playing);

        assertThat(tmdbHomeService.getNowPlaying()).isEmpty();
        assertThat(tmdbHomeService.getNowPlaying()).isEqualTo(playing);
        assertThat(tmdbHomeService.getNowPlaying()).isEqualTo(playing);

        verify(tmdbClient, times(2)).getNowPlaying();
    }
}
