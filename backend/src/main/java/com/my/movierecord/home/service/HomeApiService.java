package com.my.movierecord.home.service;

import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.HomeBoxOffice;
import com.my.movierecord.api.generated.model.HomeBoxOfficeItem;
import com.my.movierecord.api.generated.model.HomeNowPlayingMovie;
import com.my.movierecord.api.generated.model.HomeRecentRecord;
import com.my.movierecord.api.generated.model.HomeSpotlight;
import com.my.movierecord.api.generated.model.HomeTopRating;
import com.my.movierecord.api.generated.model.HomeUpcomingMovie;
import com.my.movierecord.common.controller.HomeController;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.movie.domain.ContentMediaTypes;
import com.my.movierecord.record.dto.RecentRecordItem;
import com.my.movierecord.record.dto.TopRatingItem;
import com.my.movierecord.record.repository.TopRatingProjection;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.spotlight.dto.SpotlightDto;
import com.my.movierecord.spotlight.service.SpotlightService;
import com.my.movierecord.tmdb.dto.NowPlayingItem;
import com.my.movierecord.tmdb.dto.UpcomingCard;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import com.my.movierecord.tmdb.service.TmdbHomeService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * 홈 화면 섹션 API({@code GET /api/home/*}) 응답을 만든다. 서버 렌더링 홈({@link HomeController})과 같은 서비스·캐시·규칙을 쓴다.
 *
 * <p>섹션은 서로 독립이다. 한 섹션의 외부 API·캐시·DB 오류가 다른 섹션이나 화면 전체를 막지 않도록, 섹션마다 실패를
 * 빈 목록으로 바꾼다({@link #degrade}). 외부 API 의 재시도·서킷·타임아웃은 각 클라이언트 설정을 그대로 따른다.
 *
 * <p>날짜는 모두 {@link Clock}(Asia/Seoul, {@code TimeConfig}) 기준이다. 컨테이너 시간대 설정과 관계없이 "오늘"·"어제"가 같다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HomeApiService {

    /** "이 주의 무라벨 명화" 건수(3건 유지, 2026-12-09 결정)와 집계 기간(최근 7일). 서버 렌더링 홈도 같은 값을 쓴다. */
    public static final int TOP_RATING_LIMIT = 3;
    public static final int TOP_RATING_DAYS = 7;

    private static final Pattern YEAR = Pattern.compile("\\d{4}");

    private final SpotlightService spotlightService;
    private final KobisService kobisService;
    private final TmdbHomeService tmdbHomeService;
    private final WatchRecordRepository watchRecordRepository;
    private final TmdbImageUrlProvider images;
    private final Clock clock;

    public List<HomeSpotlight> spotlights() {
        return degrade("spotlights", () -> spotlightService.getSpotlights(today()).stream()
                .map(HomeApiService::toSpotlight)
                .filter(Objects::nonNull)
                .toList());
    }

    public HomeBoxOffice boxOffice() {
        LocalDate baseDate = today().minusDays(1);
        List<HomeBoxOfficeItem> items = degrade("box-office", () -> kobisService.getDailyBoxOffice(baseDate).stream()
                .map(HomeApiService::toBoxOfficeItem)
                .filter(Objects::nonNull)
                .toList());
        return new HomeBoxOffice(baseDate, items);
    }

    /**
     * 현재 상영작. 개봉 예정작 목록에서 아직 개봉하지 않은 작품을 빼므로 개봉 예정작도 읽는다. 개봉 예정작을 읽지 못하면 빼지 않고
     * 현재 상영작을 그대로 준다(서버 렌더링 홈에서 개봉 예정작이 빈 목록일 때와 같다).
     */
    public List<HomeNowPlayingMovie> nowPlaying() {
        return degrade("now-playing", () -> {
            List<UpcomingCard> upcoming = degrade("now-playing/upcoming", this::upcomingCards);
            return UpcomingCard.excludeNotYetReleased(tmdbHomeService.getNowPlaying(), upcoming).stream()
                    .map(HomeApiService::toNowPlaying)
                    .filter(Objects::nonNull)
                    .toList();
        });
    }

    public List<HomeUpcomingMovie> upcoming() {
        return degrade("upcoming", () -> upcomingCards().stream()
                .map(HomeApiService::toUpcoming)
                .filter(Objects::nonNull)
                .toList());
    }

    public List<HomeTopRating> topRatings() {
        return degrade("top-ratings", () -> {
            LocalDateTime since = LocalDateTime.now(clock).minusDays(TOP_RATING_DAYS);
            List<TopRatingProjection> rows =
                    watchRecordRepository.findTopRated(since, PageRequest.of(0, TOP_RATING_LIMIT));
            List<HomeTopRating> result = new ArrayList<>(rows.size());
            for (TopRatingProjection row : rows) {
                HomeTopRating item = toTopRating(TopRatingItem.from(row, images), result.size() + 1);
                if (item != null) {
                    result.add(item);
                }
            }
            return List.copyOf(result);
        });
    }

    /** 서버 렌더링 홈이 보여 주던 필드만 준다(작성자는 닉네임만, 사용자 ID 등은 넣지 않는다). */
    public List<HomeRecentRecord> recentRecords() {
        return degrade("recent-records", () -> watchRecordRepository.findTop4ByOrderByCreatedAtDesc().stream()
                .map(record -> toRecentRecord(RecentRecordItem.from(record, images)))
                .filter(Objects::nonNull)
                .toList());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private List<UpcomingCard> upcomingCards() {
        return UpcomingCard.fromAll(tmdbHomeService.getUpcoming(), today());
    }

    /**
     * 섹션 하나를 계산하고, 실패하면 빈 목록을 준다. 예외 메시지에는 외부 API 주소(키 포함 가능)가 들어갈 수 있어 로그에는 예외 종류만 남긴다.
     */
    private static <T> List<T> degrade(String section, Supplier<List<T>> supplier) {
        try {
            return supplier.get();
        } catch (RuntimeException e) {
            log.warn("Home section {} degraded to empty list: {}", section, e.getClass().getName());
            return List.of();
        }
    }

    /**
     * 스포트라이트 한 편. {@code rtScore}·{@code tmdbRating}은 스포트라이트를 고를 때 읽어 이력·하루 캐시에 담긴 값을 그대로 준다
     * (사용자 결정, 2026-12-11). 이 API 는 OMDb 를 새로 부르지 않고 OMDb 평점용 캐시도 따로 두지 않는다.
     * 링크를 만들 수 없는 항목(ID·제목 없음)은 뺀다.
     */
    static HomeSpotlight toSpotlight(SpotlightDto dto) {
        if (dto.tmdbId() == null || dto.title() == null) {
            return null;
        }
        return new HomeSpotlight(dto.tmdbId(), ContentMediaType.MOVIE, dto.title())
                .originalTitle(dto.originalTitle())
                .posterUrl(dto.posterUrl())
                .backdropUrl(dto.backdropUrl())
                .releaseYear(dto.releaseYear() != null && YEAR.matcher(dto.releaseYear()).matches()
                        ? dto.releaseYear() : null)
                .overview(blankToNull(dto.overview()))
                .tmdbRating(dto.tmdbRating())
                .rtScore(blankToNull(dto.rtScore()));
    }

    /** TMDB ID 와 작품 종류(movie·tv)가 둘 다 있을 때만 상세 링크 정보를 준다. */
    private static HomeBoxOfficeItem toBoxOfficeItem(BoxOfficeItemDto dto) {
        if (dto.movieNm() == null || dto.audiAcc() == null) {
            return null;
        }
        HomeBoxOfficeItem item = new HomeBoxOfficeItem(dto.rank(), dto.movieNm(), dto.audiAcc())
                .posterUrl(dto.posterUrl());
        String mediaType = ContentMediaTypes.orNull(dto.mediaType());
        if (dto.tmdbId() != null && mediaType != null) {
            item.tmdbId(dto.tmdbId()).mediaType(HomeBoxOfficeItem.MediaTypeEnum.fromValue(mediaType));
        }
        return item;
    }

    private static HomeNowPlayingMovie toNowPlaying(NowPlayingItem item) {
        if (item.id() == null) {
            return null;
        }
        return new HomeNowPlayingMovie(item.id())
                .title(item.title())
                .originalTitle(item.originalTitle())
                .posterUrl(item.posterUrl());
    }

    private static HomeUpcomingMovie toUpcoming(UpcomingCard card) {
        if (card.id() == null) {
            return null;
        }
        return new HomeUpcomingMovie(card.id(), card.releaseDate(), Math.toIntExact(card.ddays()), card.reRelease())
                .title(card.title())
                .originalTitle(card.originalTitle())
                .posterUrl(card.posterUrl());
    }

    private static HomeTopRating toTopRating(TopRatingItem item, int rank) {
        if (item.tmdbId() == null || item.title() == null || item.avgRating() == null || item.reviewCount() == null) {
            return null;
        }
        HomeTopRating rating = new HomeTopRating(rank, item.tmdbId(), item.title(), item.avgRating(), item.reviewCount())
                .posterUrl(item.posterUrl());
        if (item.mediaType() != null) {
            rating.mediaType(HomeTopRating.MediaTypeEnum.fromValue(item.mediaType()));
        }
        return rating;
    }

    /** 작성 시각은 DB 에 Asia/Seoul 로컬 시각으로 저장되므로 그 시간대의 오프셋(+09:00)을 붙인다. */
    private HomeRecentRecord toRecentRecord(RecentRecordItem item) {
        if (item.id() == null || item.title() == null || item.nickname() == null || item.createdAt() == null) {
            return null;
        }
        return new HomeRecentRecord(item.id(), item.title(), item.nickname(),
                item.createdAt().atZone(clock.getZone()).toOffsetDateTime())
                .posterUrl(item.posterUrl())
                .rating(item.rating() == null ? null : item.rating().doubleValue())
                .oneLiner(item.oneLiner())
                .goodPoints(item.goodPoints());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
