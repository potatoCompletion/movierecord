package com.my.movierecord.home.controller;

import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.common.controller.HomeController;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.config.TimeConfig;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.TopRatingProjection;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.service.SpotlightService;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 홈 템플릿 렌더 결과를 검증한다. 모델 구성은 {@link HomeControllerTest}가 다루고,
 * 여기서는 D-Day/재개봉 뱃지, 박스오피스 문구, 작성자 이름이 실제 HTML 에 어떻게 찍히는지만 본다.
 */
@WebMvcTest(HomeController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, TmdbImageUrlProvider.class, TimeConfig.class})
@ActiveProfiles("test")
class HomeControllerRenderTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    KobisService kobisService;

    @MockitoBean
    TmdbHomeService tmdbHomeService;

    @MockitoBean
    SpotlightService spotlightService;

    @MockitoBean
    WatchRecordRepository watchRecordRepository;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    UserService userService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Test
    void 홈은_재개봉_뱃지와_전일_기준_문구를_렌더하고_음수_DDay가_없다() throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of());
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of(
                new BoxOfficeItemDto(1, "영화", null, 1000L, null, null)));
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of());
        given(tmdbHomeService.getUpcoming()).willReturn(List.of(
                new UpcomingItem(1L, "지난 작품", "Past", null, null, today.minusDays(2).toString(), false),
                new UpcomingItem(2L, "오늘 개봉", "Today", null, null, today.toString(), false),
                new UpcomingItem(3L, "재개봉작", "Again", null, null, today.plusDays(3).toString(), true)));
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of());
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        String html = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("전일 기준", "D-DAY", "재개봉 · D-3", "up-dday--rerelease");
        assertThat(html).doesNotContain("실시간", "D--", "지난 작품");
    }

    @Test
    void 이_주의_명화는_작품_종류가_허용_밖이면_링크를_만들지_않는다() throws Exception {
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of());
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of());
        given(tmdbHomeService.getUpcoming()).willReturn(List.of());
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of(topRated(10L, "https://example.com"), topRated(11L, "tv")));
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        String html = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("href=\"/tv/11\"");
        assertThat(html).containsPattern("class=\"rating-row\"\\s+href=\"#\"");
        assertThat(html).doesNotContain("/10\"", "example.com", "/null/");
    }

    @Test
    void 스포트라이트와_박스오피스가_DTO_값이어도_그대로_렌더한다() throws Exception {
        // 운영 Redis 캐시가 두 섹션 값을 Map 대신 DTO 로 복원하도록 바뀌었다(홈 API). 템플릿이 DTO 로도 같은 HTML 을 그리는지 본다.
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of(
                new SpotlightDto(272L, "배트맨 비긴즈", "Batman Begins", "/p.jpg", "/b.jpg",
                        "https://image.tmdb.org/t/p/w500/p.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg",
                        "2005", "브루스 웨인의 이야기", 7.66, "85%"),
                new SpotlightDto(273L, "두 번째", "Second", null, null, null, null, null, "줄거리", null, null)));
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of(
                new BoxOfficeItemDto(1, "주토피아 2", "https://image.tmdb.org/t/p/w342/z.jpg", 3_456_789L, 1084242L, "movie")));
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of());
        given(tmdbHomeService.getUpcoming()).willReturn(List.of());
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of());
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        String html = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("배트맨 비긴즈", "href=\"/movie/272\"", "★ <span>7.7</span>", "85%",
                "https://image.tmdb.org/t/p/w1280/b.jpg", "aria-label=\"슬라이드 2\"",
                "주토피아 2", "href=\"/movie/1084242\"", "3,456,789");
    }

    @Test
    void 최근_감상평_작성자는_공개_이름으로_보인다() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(7L);
        ReflectionTestUtils.setField(record, "createdAt", LocalDateTime.of(2026, 12, 9, 21, 30));
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of(record));

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains(">관객</span>").doesNotContain(">user</span>"));
    }

    private static TopRatingProjection topRated(Long tmdbId, String mediaType) {
        return new TopRatingProjection() {
            public Long getTmdbId() { return tmdbId; }
            public String getMediaType() { return mediaType; }
            public String getTitle() { return "명화" + tmdbId; }
            public String getPosterPath() { return null; }
            public Double getAvgRating() { return 4.5; }
            public Long getReviewCount() { return 1L; }
        };
    }
}
