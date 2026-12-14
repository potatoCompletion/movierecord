package com.my.movierecord.kobis.service;

import com.my.movierecord.kobis.client.KobisClient;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import java.time.LocalDate;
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
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 박스오피스 캐시({@code dailyBoxOffice})가 KOBIS 장애·빈 응답의 빈 목록을 하루 동안 저장하지 않는지 실제 캐시 프록시로 확인한다.
 * 성공한 결과는 그대로 캐시한다(TTL 정책은 바꾸지 않음).
 */
@SpringJUnitConfig
class KobisServiceCacheTest {

    private static final LocalDate BASE_DATE = LocalDate.of(2026, 12, 10);
    private static final String ONE_MOVIE = """
            {"boxOfficeResult":{"dailyBoxOfficeList":[
              {"rank":"1","movieNm":"마지막 상영","audiAcc":"3,456,789","openDt":"2026-11-26"}]}}
            """;

    @Configuration
    @EnableCaching
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        ObjectMapper objectMapper() {
            return JsonMapper.builder().build();
        }

        @Bean
        KobisService kobisService(KobisClient kobisClient, TmdbClient tmdbClient, ContentService contentService,
                                  ObjectMapper objectMapper, TmdbImageUrlProvider images) {
            return new KobisService(kobisClient, tmdbClient, contentService, objectMapper, images);
        }
    }

    @MockitoBean
    KobisClient kobisClient;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    ContentService contentService;

    @MockitoBean
    TmdbImageUrlProvider images;

    @Autowired
    KobisService kobisService;

    @Test
    void KOBIS_실패의_빈_목록은_캐시하지_않고_성공한_목록은_캐시한다() {
        // 첫 호출은 KOBIS 장애(클라이언트가 null), 두 번째는 정상 응답
        given(kobisClient.fetchDailyBoxOffice("20261210")).willReturn(null, ONE_MOVIE);
        given(tmdbClient.searchMovie(anyString(), anyString())).willReturn(List.of());

        assertThat(kobisService.getDailyBoxOffice(BASE_DATE)).isEmpty();
        List<BoxOfficeItemDto> second = kobisService.getDailyBoxOffice(BASE_DATE);
        List<BoxOfficeItemDto> third = kobisService.getDailyBoxOffice(BASE_DATE);

        assertThat(second).singleElement().extracting(BoxOfficeItemDto::movieNm).isEqualTo("마지막 상영");
        assertThat(third).isEqualTo(second);
        verify(kobisClient, times(2)).fetchDailyBoxOffice("20261210");
    }
}
