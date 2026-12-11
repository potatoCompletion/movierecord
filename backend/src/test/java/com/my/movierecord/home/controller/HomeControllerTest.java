package com.my.movierecord.home.controller;

import com.my.movierecord.common.controller.HomeController;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.spotlight.service.SpotlightService;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.UpcomingCard;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * HomeController 단위 테스트. standalone MockMvc 를 사용해 보안 필터/뷰 렌더링 없이
 * 컨트롤러의 뷰 이름과 모델 구성만 검증한다. 외부 연동 서비스는 모두 목으로 대체한다.
 */
@ExtendWith(MockitoExtension.class)
class HomeControllerTest {

    @Mock
    KobisService kobisService;

    @Mock
    TmdbHomeService tmdbHomeService;

    @Mock
    SpotlightService spotlightService;

    @Mock
    WatchRecordRepository watchRecordRepository;

    @Mock
    TmdbImageUrlProvider images;

    /** KST 2026-12-11 00:30. UTC 로는 아직 12-10 이라, 날짜가 JVM 시간대가 아니라 Clock(Asia/Seoul)을 따르는지 드러난다. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of("Asia/Seoul"));

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        HomeController homeController = new HomeController(
                kobisService, tmdbHomeService, spotlightService, watchRecordRepository, images, CLOCK);
        mockMvc = MockMvcBuilders.standaloneSetup(homeController).build();
    }

    @Test
    void GET_루트_home_뷰와_모델_구성() throws Exception {
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of());
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of());
        given(tmdbHomeService.getUpcoming()).willReturn(List.of());
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of());
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("home"))
                .andExpect(model().attributeExists(
                        "spotlights", "boxOffice", "boxOfficeBaseDayText",
                        "nowPlaying", "upcoming", "topRatings", "recentReviews"));
    }

    @Test
    void 날짜는_Clock_Asia_Seoul_기준이다() throws Exception {
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of());
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of());
        given(tmdbHomeService.getUpcoming()).willReturn(List.of());
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of());
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("boxOfficeBaseDayText", "12월 10일"));

        verify(spotlightService).getSpotlights(LocalDate.of(2026, 12, 11));
        verify(kobisService).getDailyBoxOffice(LocalDate.of(2026, 12, 10));
        // 이 주의 명화: 최근 7일, 3건(TOP 3 유지)
        verify(watchRecordRepository).findTopRated(LocalDateTime.of(2026, 12, 4, 0, 30), PageRequest.of(0, 3));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 곧_개봉해요는_요청_시점_ddays로_변환하고_개봉일이_지난_항목은_제외한다() throws Exception {
        LocalDate today = LocalDate.now(CLOCK);
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of());
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of());
        given(tmdbHomeService.getUpcoming()).willReturn(List.of(
                upcomingItem(1L, today.minusDays(1), false),   // 캐시가 묵어 개봉일이 지난 항목
                upcomingItem(2L, today, false),
                upcomingItem(3L, today.plusDays(3), true)));   // 재개봉작
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of());
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    List<UpcomingCard> upcoming =
                            (List<UpcomingCard>) result.getModelAndView().getModel().get("upcoming");
                    assertThat(upcoming).extracting(UpcomingCard::id).containsExactly(2L, 3L);
                    assertThat(upcoming).extracting(UpcomingCard::ddays).containsExactly(0L, 3L);
                    assertThat(upcoming).extracting(UpcomingCard::reRelease).containsExactly(false, true);
                });
    }

    @Test
    @SuppressWarnings("unchecked")
    void 현재_상영작에서_아직_개봉_전인_곧_개봉해요_작품은_제외한다() throws Exception {
        // TMDB now_playing 은 개봉 며칠 전 작품도 돌려주므로, 한국 개봉일이 미래로 확인된 작품은 빼야 한다.
        LocalDate today = LocalDate.now(CLOCK);
        given(spotlightService.getSpotlights(any(LocalDate.class))).willReturn(List.of());
        given(kobisService.getDailyBoxOffice(any(LocalDate.class))).willReturn(List.of());
        given(tmdbHomeService.getNowPlaying()).willReturn(List.of(
                nowPlayingItem(10L),    // 이미 상영 중
                nowPlayingItem(20L),    // 내일 개봉 (D-1)
                nowPlayingItem(30L)));  // 오늘 개봉 (D-DAY) → 상영 중으로 본다
        given(tmdbHomeService.getUpcoming()).willReturn(List.of(
                upcomingItem(20L, today.plusDays(1), false),
                upcomingItem(30L, today, false)));
        given(watchRecordRepository.findTopRated(any(LocalDateTime.class), any(Pageable.class)))
                .willReturn(List.of());
        given(watchRecordRepository.findTop4ByOrderByCreatedAtDesc()).willReturn(List.of());

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    List<NowPlayingItem> nowPlaying =
                            (List<NowPlayingItem>) result.getModelAndView().getModel().get("nowPlaying");
                    assertThat(nowPlaying).extracting(NowPlayingItem::id).containsExactly(10L, 30L);
                });
    }

    private static NowPlayingItem nowPlayingItem(long id) {
        return new NowPlayingItem(id, "제목" + id, "Title" + id, "/p.jpg", "https://img/p.jpg");
    }

    private static UpcomingItem upcomingItem(long id, LocalDate releaseDate, boolean reRelease) {
        return new UpcomingItem(id, "제목" + id, "Title" + id, "/p.jpg", "https://img/p.jpg",
                releaseDate.toString(), reRelease);
    }
}
