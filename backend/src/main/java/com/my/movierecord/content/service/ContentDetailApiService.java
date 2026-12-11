package com.my.movierecord.content.service;

import com.my.movierecord.api.generated.model.BookingLink;
import com.my.movierecord.api.generated.model.ContentRecordItem;
import com.my.movierecord.api.generated.model.ExternalRating;
import com.my.movierecord.api.generated.model.MovieDetail;
import com.my.movierecord.api.generated.model.MovieDetailResponse;
import com.my.movierecord.api.generated.model.MurabelSummary;
import com.my.movierecord.api.generated.model.TvDetail;
import com.my.movierecord.api.generated.model.TvDetailResponse;
import com.my.movierecord.booking.service.BookingLinkService;
import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.common.api.TmdbDates;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.omdb.dto.OmdbRating;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbGenreItem;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.dto.TmdbTvDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 영화·TV 상세 API 응답을 만든다. 서버 렌더링 화면({@code ContentDetailController})과 같은 데이터를 같은 규칙으로 모은다:
 * TMDB 상세(핵심, 오류 전파), TMDB 평점 + OMDb 평점(OMDb 는 부가, 실패하면 빠짐), 이 작품의 감상 기록.
 *
 * <p>예매 링크는 상세와 따로 받는다({@link #bookingLinks}). 영화관 목록을 최대 약 6초 기다릴 수 있어 상세 응답을 붙잡지 않게 하기 위해서다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContentDetailApiService {

    private static final String TMDB_SOURCE = "TMDB";
    private static final String TMDB_MAX_SCORE = "/10";

    private final MovieDetailService movieDetailService;
    private final TmdbClient tmdbClient;
    private final OmdbClient omdbClient;
    private final WatchRecordRepository watchRecordRepository;
    private final BookingLinkService bookingLinkService;

    public MovieDetailResponse getMovie(long movieId) {
        TmdbMovieDetail detail = movieDetailService.getMovie(movieId);
        List<WatchRecord> records = watchRecordRepository.findByContent(movieId, "movie");
        List<ExternalRating> ratings = ratings(detail.voteAverage(), detail.voteCount(), detail.imdbId());
        return new MovieDetailResponse(toModel(detail), ratings, murabel(records), toRecordItems(records));
    }

    public TvDetailResponse getTv(long tvId) {
        TmdbTvDetail detail = tmdbClient.getTvDetail(tvId);
        if (detail == null) {
            throw new ContentNotFoundException();
        }
        if (detail.id() == null || detail.name() == null) {
            throw new ExternalApiClientException("tmdb", null, "TMDB tv response without id or name");
        }
        // IMDb ID 조회는 부가 영역이라 실패하면 null 이고, 그러면 OMDb 평점 없이 TMDB 평점만 준다.
        String imdbId = tmdbClient.getTvExternalIds(tvId);
        List<WatchRecord> records = watchRecordRepository.findByContent(tvId, "tv");
        List<ExternalRating> ratings = ratings(detail.voteAverage(), detail.voteCount(), imdbId);
        return new TvDetailResponse(toModel(detail), ratings, murabel(records), toRecordItems(records));
    }

    /**
     * 예매 링크. 부가 기능이라 어떤 실패(영화 정보 조회 실패·없는 영화 포함, 영화관 목록 장애, 캐시 장애)도 빈 목록이다.
     * 제목은 클라이언트에게 받지 않고 영화 상세(캐시)에서 다시 읽는다.
     *
     * <p>{@link BookingLinks#complete()}는 영화관 목록을 모두 받아 링크가 정확한지다. 실패해 빈 목록이 된 경우와 체인 목록 일부가
     * 시간 초과·오류였던 경우는 false 라서, 컨트롤러가 브라우저 캐시를 끈다.
     */
    public BookingLinks bookingLinks(long movieId) {
        TmdbMovieDetail detail;
        try {
            detail = movieDetailService.getMovie(movieId);
        } catch (RuntimeException e) {
            log.warn("Booking links skipped for movie {}: movie detail unavailable ({})", movieId,
                    e.getClass().getSimpleName());
            return BookingLinks.FAILED;
        }
        try {
            BookingLinkService.Lookup lookup =
                    bookingLinkService.lookup(detail.id(), detail.title(), detail.originalTitle());
            List<BookingLink> links = lookup.links().stream()
                    .map(ContentDetailApiService::toModel)
                    .toList();
            return new BookingLinks(links, lookup.complete());
        } catch (RuntimeException e) {
            log.warn("Booking links failed for movie {}: {}", movieId, e.toString());
            return BookingLinks.FAILED;
        }
    }

    /**
     * 예매 링크 API 결과.
     *
     * @param links    응답 본문
     * @param complete 영화관 목록을 모두 받아 만든 결과면 true(브라우저에 잠시 캐시해도 됨)
     */
    public record BookingLinks(List<BookingLink> links, boolean complete) {
        static final BookingLinks FAILED = new BookingLinks(List.of(), false);

        public BookingLinks {
            links = List.copyOf(links);
        }
    }

    /** 서버 렌더링 화면과 같은 순서: TMDB(평점이 있을 때) 다음에 OMDb 가 준 평점. */
    private List<ExternalRating> ratings(Double voteAverage, Integer voteCount, String imdbId) {
        List<ExternalRating> ratings = new ArrayList<>();
        if (voteAverage != null) {
            ratings.add(new ExternalRating(TMDB_SOURCE, String.format(Locale.ROOT, "%.1f", voteAverage))
                    .maxScore(TMDB_MAX_SCORE)
                    .voteCount(voteCount == null ? null : voteCount.longValue()));
        }
        for (OmdbRating rating : omdbClient.getRatings(imdbId)) {
            if (rating.source() != null && rating.value() != null) {
                ratings.add(new ExternalRating(rating.source(), rating.value()).maxScore(rating.maxScore()));
            }
        }
        return ratings;
    }

    private static MurabelSummary murabel(List<WatchRecord> records) {
        MurabelSummary summary = new MurabelSummary((long) records.size());
        if (!records.isEmpty()) {
            summary.averageRating(records.stream().mapToDouble(r -> r.getRating().doubleValue()).average().orElseThrow());
        }
        return summary;
    }

    private static List<ContentRecordItem> toRecordItems(List<WatchRecord> records) {
        return records.stream()
                .map(r -> new ContentRecordItem(r.getId(), r.getUser().getDisplayNickname(), r.getWatchedDate(),
                        r.getRating().doubleValue())
                        .oneLiner(r.getOneLiner()))
                .toList();
    }

    private static MovieDetail toModel(TmdbMovieDetail detail) {
        return new MovieDetail(detail.id(), detail.title(), genreNames(detail.genres()))
                .originalTitle(detail.originalTitle())
                .tagline(blankToNull(detail.tagline()))
                .overview(blankToNull(detail.overview()))
                .posterPath(detail.posterPath())
                .posterUrl(detail.posterUrl())
                .backdropUrl(detail.backdropUrl())
                .releaseDate(TmdbDates.isoDateOrNull(detail.releaseDate()))
                .runtime(detail.runtime());
    }

    private static TvDetail toModel(TmdbTvDetail detail) {
        return new TvDetail(detail.id(), detail.name(), genreNames(detail.genres()))
                .originalName(detail.originalName())
                .overview(blankToNull(detail.overview()))
                .posterPath(detail.posterPath())
                .posterUrl(detail.posterUrl())
                .backdropUrl(detail.backdropUrl())
                .firstAirDate(TmdbDates.isoDateOrNull(detail.firstAirDate()))
                .numberOfSeasons(detail.numberOfSeasons())
                .numberOfEpisodes(detail.numberOfEpisodes());
    }

    private static BookingLink toModel(com.my.movierecord.booking.dto.BookingLink link) {
        return new BookingLink(link.cinema(), link.url(), BookingLink.KindEnum.fromValue(link.kind().name()));
    }

    private static List<String> genreNames(List<TmdbGenreItem> genres) {
        return genres == null ? List.of()
                : genres.stream().map(TmdbGenreItem::name).filter(Objects::nonNull).toList();
    }

    /** 서버 렌더링 화면은 빈 줄거리·태그라인을 그리지 않는다. API 는 빈 문자열 대신 null 로 준다. */
    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
