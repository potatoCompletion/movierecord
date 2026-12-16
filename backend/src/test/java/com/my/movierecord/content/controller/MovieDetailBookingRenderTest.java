package com.my.movierecord.content.controller;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.dto.BookingLink.Kind;
import com.my.movierecord.booking.service.BookingLinkService;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.dto.TmdbTvDetail;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 영화 상세 페이지의 "예매하기" 드롭다운이 예매 가능할 때만 렌더되는지, 영화·TV 상세의 작성자가 공개 이름으로 보이는지 검증한다. */
@WebMvcTest(ContentDetailController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class})
@ActiveProfiles("test")
class MovieDetailBookingRenderTest {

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

    @BeforeEach
    void setUp() {
        given(tmdbClient.getMovieDetail(1L)).willReturn(new TmdbMovieDetail(1L, "폭설", "Snowstorm", null, null,
                null, null, null, null, "2026-11-18", 110, List.of(), 7.0, 10, "ko", List.of(), null));
        given(watchRecordRepository.findByContent(anyLong(), eq("movie"))).willReturn(List.of());
        given(omdbClient.getRatings(any())).willReturn(List.of());
    }

    @Test
    void 영화_TV_상세의_작성자는_공개_이름으로_보인다() throws Exception {
        WatchRecord byUnnamed = WatchRecordFixture.createWatchRecordWithId(11L);
        WatchRecord byNamed = WatchRecordFixture.createWatchRecordWithId(12L);
        byNamed.getUser().updateNickname("영화광");
        given(watchRecordRepository.findByContent(anyLong(), any())).willReturn(List.of(byUnnamed, byNamed));
        given(tmdbClient.getTvDetail(1L)).willReturn(new TmdbTvDetail(1L, "드라마", null, null, null, null,
                null, null, null, null, null, List.of(), null, null));

        for (String path : List.of("/movie/1", "/tv/1")) {
            String html = mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertThat(html).contains("<span class=\"record-card-user\">관객</span>",
                    "<span class=\"record-card-user\">영화광</span>");
        }
    }

    @Test
    void 예매_가능하면_영화관별_링크가_새_탭으로_열리게_렌더된다() throws Exception {
        given(bookingLinkService.linksFor(1L, "폭설", "Snowstorm")).willReturn(List.of(
                new BookingLink("CGV", "https://cgv.co.kr/cnm/movieBook/movie", Kind.MAIN),
                new BookingLink("롯데시네마",
                        "https://www.lottecinema.co.kr/NLCHS/Ticketing?link_movieCd=25121", Kind.DIRECT)));

        String html = mockMvc.perform(get("/movie/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("예매하기", "booking-item--direct", "이 영화로 바로 예매", "예매 페이지에서 선택",
                "href=\"https://www.lottecinema.co.kr/NLCHS/Ticketing?link_movieCd=25121\"",
                "rel=\"noopener noreferrer\"", "/js/booking-menu.js");
    }

    @Test
    void 예매_불가능하면_버튼을_렌더하지_않는다() throws Exception {
        given(bookingLinkService.linksFor(1L, "폭설", "Snowstorm")).willReturn(List.of());

        String html = mockMvc.perform(get("/movie/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).doesNotContain("data-booking-menu", "예매하기");
    }

    @Test
    void 예매_링크_생성이_실패해도_상세_페이지는_버튼_없이_렌더된다() throws Exception {
        // 예: Redis 장애로 nowPlaying·영화관 목록 캐시 조회가 예외를 던지는 경우
        given(bookingLinkService.linksFor(1L, "폭설", "Snowstorm"))
                .willThrow(new IllegalStateException("simulated redis failure"));

        String html = mockMvc.perform(get("/movie/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("폭설").doesNotContain("data-booking-menu", "예매하기");
    }
}
