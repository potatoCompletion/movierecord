package com.my.movierecord.tmdb.service;

import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.UpcomingCandidate;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TmdbHomeServiceTest {

    /** KST 2026-12-11 00:30 = UTC 2026-12-10 15:30. 한국 개봉일 조회 기준일이 JVM 시간대가 아니라 Asia/Seoul 인지 본다. */
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T15:30:00Z"), ZoneId.of("Asia/Seoul"));
    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    @Mock
    TmdbClient tmdbClient;

    TmdbHomeService tmdbHomeService;

    @BeforeEach
    void setUp() {
        tmdbHomeService = new TmdbHomeService(tmdbClient, CLOCK);
    }

    private static UpcomingCandidate candidate(long id, LocalDate firstReleaseDate) {
        return new UpcomingCandidate(id, "제목" + id, "Title" + id, "/p.jpg", "https://img/p.jpg", firstReleaseDate);
    }

    @Test
    void 후보마다_KR_개봉일을_조회하고_실패한_건만_discover_날짜로_폴백한다() {
        LocalDate far = LocalDate.now().plusDays(20);
        LocalDate near = LocalDate.now().plusDays(5);
        given(tmdbClient.getUpcoming()).willReturn(List.of(
                candidate(1L, LocalDate.of(2019, 5, 30)),   // 재개봉작: KR 조회 성공
                candidate(2L, far)));                       // KR 조회 실패(null) → discover 날짜
        given(tmdbClient.getKoreanReleaseDate(eq(1L), any(LocalDate.class))).willReturn(near);
        given(tmdbClient.getKoreanReleaseDate(eq(2L), any(LocalDate.class))).willReturn(null);

        List<UpcomingItem> items = tmdbHomeService.getUpcoming();

        assertThat(items).extracting(UpcomingItem::id).containsExactly(1L, 2L);
        assertThat(items.get(0).releaseDate()).isEqualTo(near.toString());
        assertThat(items.get(0).reRelease()).isTrue();
        assertThat(items.get(1).releaseDate()).isEqualTo(far.toString());
        assertThat(items.get(1).reRelease()).isFalse();
        verify(tmdbClient).getKoreanReleaseDate(eq(1L), eq(TODAY));
    }

    @Test
    void 결과는_KR_개봉일_오름차순이다() {
        LocalDate d1 = LocalDate.now().plusDays(3);
        LocalDate d2 = LocalDate.now().plusDays(10);
        given(tmdbClient.getUpcoming()).willReturn(List.of(candidate(1L, d2), candidate(2L, d1)));
        given(tmdbClient.getKoreanReleaseDate(eq(1L), any(LocalDate.class))).willReturn(d2);
        given(tmdbClient.getKoreanReleaseDate(eq(2L), any(LocalDate.class))).willReturn(d1);

        List<UpcomingItem> items = tmdbHomeService.getUpcoming();

        assertThat(items).extracting(UpcomingItem::id).containsExactly(2L, 1L);
    }

    @Test
    void 후보가_없으면_빈_목록이다() {
        given(tmdbClient.getUpcoming()).willReturn(List.of());

        assertThat(tmdbHomeService.getUpcoming()).isEmpty();
    }
}
