package com.my.movierecord.tmdb.controller;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 서버 렌더링 헤더 자동완성({@code header-search.js} → {@code GET /api/tmdb/search/unified}). 부가 영역이라
 * 장애 때 503 이 아니라 빈 목록을 주는 클라이언트 메서드({@link TmdbClient#searchMultiSuggest})를 쓰는지 본다.
 * 메서드의 degrade 자체는 {@code ExternalClientResilienceTest}가 본다.
 */
@WebMvcTest(TmdbController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
@SuppressWarnings("deprecation")
class TmdbControllerAutocompleteTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 비로그인도_자동완성_결과를_받는다() throws Exception {
        given(tmdbClient.searchMultiSuggest("인셉션")).willReturn(List.of(
                new TmdbSearchItem(27205L, "인셉션", "/i.jpg", "https://image.tmdb.org/t/p/w185/i.jpg", "movie",
                        "2010-07-15")));

        mockMvc.perform(get("/api/tmdb/search/unified").param("query", "인셉션"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(27205))
                .andExpect(jsonPath("$[0].mediaType").value("movie"));

        verify(tmdbClient, never()).searchMultiUnified(anyString());
    }

    @Test
    void TMDB_장애면_200_빈_목록() throws Exception {
        given(tmdbClient.searchMultiSuggest(anyString())).willReturn(List.of());

        mockMvc.perform(get("/api/tmdb/search/unified").param("query", "인셉션"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}
