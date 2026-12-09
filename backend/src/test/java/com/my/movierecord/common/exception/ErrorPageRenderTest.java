package com.my.movierecord.common.exception;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.booking.service.BookingLinkService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.content.controller.ContentDetailController;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.tmdb.client.TmdbClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 오류 화면(404·500·502·503)을 실제 템플릿으로 그린다. 버튼은 스크립트 URL 이 아닌 일반 링크다. "새로고침"은 같은 주소
 * (빈 href: 경로와 쿼리 그대로)로 간다.
 */
@WebMvcTest(ContentDetailController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class ErrorPageRenderTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    TmdbClient tmdbClient;

    @MockitoBean
    WatchRecordRepository watchRecordRepository;

    @MockitoBean
    OmdbClient omdbClient;

    @MockitoBean
    BookingLinkService bookingLinkService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    UserService userService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 외부_서비스_오류_502_화면의_새로고침은_같은_주소로_가는_일반_링크다() throws Exception {
        given(tmdbClient.getMovieDetail(1L)).willThrow(new ExternalApiClientException("tmdb", 401, "unauthorized"));

        String html = mockMvc.perform(get("/movie/1"))
                .andExpect(status().isBadGateway())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("502", "<a class=\"btn btn-secondary\" href=\"\">새로고침</a>")
                .doesNotContain("javascript:");
    }

    @Test
    void 일시_장애_503_화면의_새로고침은_같은_주소로_가는_일반_링크다() throws Exception {
        given(tmdbClient.getMovieDetail(1L)).willThrow(new ExternalApiTransientException("tmdb", 503, "down"));

        String html = mockMvc.perform(get("/movie/1"))
                .andExpect(status().isServiceUnavailable())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("503", "<a class=\"btn btn-secondary\" href=\"\">새로고침</a>")
                .doesNotContain("javascript:");
    }

    @Test
    void 서버_오류_500_화면의_새로고침은_같은_주소로_가는_일반_링크다() throws Exception {
        given(tmdbClient.getMovieDetail(1L)).willThrow(new IllegalStateException("boom"));

        String html = mockMvc.perform(get("/movie/1"))
                .andExpect(status().isInternalServerError())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("500", "<a class=\"btn btn-secondary\" href=\"\">새로고침</a>")
                .doesNotContain("javascript:");
    }

    /** 이전 페이지(history.back)는 바로 열었거나 다른 사이트에서 왔을 때 아무 일도 없거나 사이트를 떠나므로 홈 링크를 둔다. */
    @Test
    void 없는_화면_404_의_보조_버튼은_홈으로_가는_일반_링크다() throws Exception {
        String html = mockMvc.perform(get("/movie/0"))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("404", "<a class=\"btn btn-secondary\" href=\"/\">홈으로</a>")
                .doesNotContain("javascript:");
    }
}
