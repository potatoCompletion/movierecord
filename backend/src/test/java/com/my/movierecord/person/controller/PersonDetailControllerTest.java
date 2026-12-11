package com.my.movierecord.person.controller;

import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.common.exception.GlobalExceptionHandler;
import com.my.movierecord.tmdb.client.TmdbClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * 서버 렌더링 인물 화면({@code /person/{id}})의 TMDB 오류 매핑. {@code GET /api/people/{id}}(PersonApiContractTest)와 같이
 * TMDB 404 는 404, 401·403 은 외부 서비스 오류(502)다.
 */
class PersonDetailControllerTest {

    private final TmdbClient tmdbClient = mock(TmdbClient.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new PersonDetailController(tmdbClient))
                .setControllerAdvice(new GlobalExceptionHandler(JsonMapper.builder().build()))
                .build();
    }

    @Test
    void TMDB_404_는_404_화면() throws Exception {
        when(tmdbClient.getPersonDetail(7L)).thenThrow(new ExternalApiClientException("tmdb", 404, "not found"));

        mockMvc.perform(get("/person/7"))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));
    }

    /** 숫자로 읽을 수 없는 id(문자·소수·Long 범위 초과)는 TMDB 를 부르지 않고 404 화면이다(500 이 아니다). */
    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.5", "99999999999999999999"})
    void 숫자가_아닌_id_는_404_화면(String rawId) throws Exception {
        mockMvc.perform(get("/person/" + rawId))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"));

        verifyNoInteractions(tmdbClient);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void TMDB_401_403_은_외부_서비스_오류_화면(int upstreamStatus) throws Exception {
        when(tmdbClient.getPersonDetail(7L))
                .thenThrow(new ExternalApiClientException("tmdb", upstreamStatus, "client error"));

        mockMvc.perform(get("/person/7"))
                .andExpect(status().isBadGateway())
                .andExpect(view().name("error/502"));
    }
}
