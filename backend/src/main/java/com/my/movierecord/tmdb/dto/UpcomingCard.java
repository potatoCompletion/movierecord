package com.my.movierecord.tmdb.dto;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 홈 '곧 개봉해요' 뷰 DTO. 캐시된 {@link UpcomingItem}을 요청 시각 기준으로 변환한다.
 * ddays는 렌더 시점에 계산하므로 캐시가 하루 묵어도 드리프트가 없고, 개봉일이 지난 항목은 제외한다.
 */
public record UpcomingCard(
        Long id,
        String title,
        String originalTitle,
        String posterPath,
        String posterUrl,
        LocalDate releaseDate,   // 한국 극장 개봉일(조회 실패 시 최초 개봉일)
        String releaseDateText,  // "MM.dd"
        long ddays,
        boolean reRelease
) {
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("MM.dd");

    public static List<UpcomingCard> fromAll(List<UpcomingItem> items, LocalDate today) {
        return items.stream()
                .map(item -> from(item, today))
                .filter(card -> card.ddays() >= 0)
                .toList();
    }

    /**
     * TMDB now_playing 은 개봉 며칠 전 작품까지 돌려주므로, '곧 개봉해요'에서 한국 개봉일이
     * 아직 오지 않은(D-1 이상) 작품은 현재 상영작에서 뺀다. 개봉 당일(D-DAY)은 상영 중으로 본다.
     * 서버 렌더링 홈과 홈 API 가 같은 규칙을 쓴다.
     */
    public static List<NowPlayingItem> excludeNotYetReleased(List<NowPlayingItem> nowPlaying,
                                                             List<UpcomingCard> upcoming) {
        Set<Long> notYetReleased = upcoming.stream()
                .filter(card -> card.ddays() > 0)
                .map(UpcomingCard::id)
                .collect(Collectors.toSet());
        return nowPlaying.stream()
                .filter(item -> !notYetReleased.contains(item.id()))
                .toList();
    }

    static UpcomingCard from(UpcomingItem item, LocalDate today) {
        LocalDate release = LocalDate.parse(item.releaseDate());
        return new UpcomingCard(
                item.id(),
                item.title(),
                item.originalTitle(),
                item.posterPath(),
                item.posterUrl(),
                release,
                release.format(DISPLAY_FMT),
                ChronoUnit.DAYS.between(today, release),
                item.reRelease()
        );
    }
}
