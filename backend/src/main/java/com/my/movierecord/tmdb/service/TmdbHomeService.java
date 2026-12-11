package com.my.movierecord.tmdb.service;

import com.my.movierecord.common.cache.SingleFlight;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.UpcomingItem;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class TmdbHomeService {

    private final TmdbClient tmdbClient;
    /** Asia/Seoul({@code TimeConfig}). 한국 개봉일 조회 기준일을 서비스 시간대로 센다. */
    private final Clock clock;

    /** 홈의 현재 상영작·개봉 예정작 API 가 동시에 캐시 미스를 내도 TMDB 조회(후보마다 한국 개봉일)를 한 번만 한다. */
    private final SingleFlight<String, List<UpcomingItem>> upcomingFlight = new SingleFlight<>();

    // 외부 호출 실패 시의 graceful degrade(빈 목록/null)는 TmdbClient의 resilience4j
    // fallbackMethod에서 처리한다. 여기서는 캐싱과 여러 호출의 조합만 담당한다.
    // 실패 fallback 의 빈 목록을 하루 동안 캐시하면 홈 캐러셀과 상세 페이지 예매 버튼 판단이 하루 내내 틀어진다.
    @Cacheable(value = "nowPlaying", key = "'default'", unless = "#result.isEmpty()")
    public List<NowPlayingItem> getNowPlaying() {
        return tmdbClient.getNowPlaying();
    }

    /**
     * discover 후보(최대 8건)마다 한국 극장 개봉일을 조회해 조립한다. 하루 1회(캐시 TTL) 만 발생한다.
     * 작품별 release_dates 조회가 실패하면 null 이 돌아와 discover 최초 개봉일로 폴백한다.
     * D-Day 는 저장하지 않고 렌더 시점에 계산한다({@code UpcomingCard}).
     *
     * <p>빈 목록은 캐시하지 않는다(nowPlaying 과 같은 기준). 후보 조회가 실패하면 클라이언트 fallback 이 빈 목록을 주는데,
     * 그것을 하루 캐시하면 TMDB 가 곧 복구돼도 '곧 개봉해요'가 하루 내내 빈다. 동시 미스는 {@link SingleFlight}로 한 번만 계산한다
     * ({@code @Cacheable(sync = true)}는 {@code unless}와 함께 쓸 수 없다).
     */
    @Cacheable(value = "upcomingMovies", key = "'default'", unless = "#result.isEmpty()")
    public List<UpcomingItem> getUpcoming() {
        return upcomingFlight.run("default", this::loadUpcoming);
    }

    private List<UpcomingItem> loadUpcoming() {
        LocalDate today = LocalDate.now(clock);
        return tmdbClient.getUpcoming().stream()
                .map(c -> UpcomingItem.from(c, tmdbClient.getKoreanReleaseDate(c.id(), today)))
                .sorted(Comparator.comparing(UpcomingItem::releaseDate))
                .toList();
    }
}
