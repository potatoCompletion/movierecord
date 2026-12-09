package com.my.movierecord.content.controller;

import com.my.movierecord.booking.service.BookingLinkService;
import com.my.movierecord.common.exception.GlobalExceptionHandler;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.tmdb.client.TmdbClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/** 영화·TV 상세의 id 가 TMDB id 범위(1..Integer.MAX_VALUE) 밖이면 TMDB 를 부르지 않고 404 화면으로 끝난다. */
class ContentDetailIdRangeTest {

    private final TmdbClient tmdbClient = mock(TmdbClient.class);
    private final WatchRecordRepository watchRecordRepository = mock(WatchRecordRepository.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ContentDetailController controller = new ContentDetailController(tmdbClient, watchRecordRepository,
                mock(OmdbClient.class), mock(BookingLinkService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(JsonMapper.builder().build()))
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/movie/0", "/movie/-1", "/movie/2147483648", "/tv/0", "/tv/-5", "/tv/9999999999"})
    void 범위_밖_id_는_TMDB_를_부르지_않고_404(String path) throws Exception {
        mockMvc.perform(get(path))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));

        verifyNoInteractions(tmdbClient, watchRecordRepository);
    }

    @Test
    void 범위_끝의_id_는_TMDB_를_부른다() throws Exception {
        // TMDB 가 null 을 주면 기존처럼 검색으로 보낸다.
        mockMvc.perform(get("/movie/1")).andExpect(redirectedUrl("/search"));
        mockMvc.perform(get("/tv/2147483647")).andExpect(redirectedUrl("/search"));

        verify(tmdbClient).getMovieDetail(1L);
        verify(tmdbClient).getTvDetail(2147483647L);
    }
}
