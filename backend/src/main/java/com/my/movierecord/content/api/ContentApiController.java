package com.my.movierecord.content.api;

import com.my.movierecord.api.generated.api.ContentApi;
import com.my.movierecord.api.generated.model.BookingLink;
import com.my.movierecord.api.generated.model.ExternalRating;
import com.my.movierecord.api.generated.model.MovieDetailResponse;
import com.my.movierecord.api.generated.model.TvDetailResponse;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.content.service.ContentDetailApiService;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

/**
 * {@code GET /api/movies/{movieId}}, {@code GET /api/movies/{movieId}/ratings},
 * {@code GET /api/movies/{movieId}/booking-links}, {@code GET /api/tv/{tvId}}, {@code GET /api/tv/{tvId}/ratings}.
 * 계약은 {@code api/openapi.yaml}이다.
 * 상세의 TMDB 오류는 {@code ApiExceptionHandler}가 상태 코드로 바꾸고(404·502·503), 외부 평점과 예매 링크는 항상 200 이다(실패하면 빈 목록).
 */
@RequiredArgsConstructor
@ApiController
public class ContentApiController implements ContentApi {

    /** 예매 링크 브라우저 캐시. 영화관 목록 서버 캐시(6시간)보다 짧게, 상세 화면을 오가는 동안만 다시 받지 않게 한다. */
    static final Duration BOOKING_LINKS_MAX_AGE = Duration.ofMinutes(5);

    private final ContentDetailApiService contentDetailApiService;

    @Override
    public ResponseEntity<MovieDetailResponse> getMovie(Long movieId) {
        return ResponseEntity.ok(contentDetailApiService.getMovie(movieId));
    }

    /** OMDb 평점은 바뀌므로 브라우저에도 남기지 않는다(서버도 캐시하지 않는다). */
    @Override
    public ResponseEntity<List<ExternalRating>> getMovieRatings(Long movieId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(contentDetailApiService.movieRatings(movieId));
    }

    /**
     * 영화관 목록을 모두 받아 만든 링크만 브라우저에 잠시 남긴다. 빈 목록(일시 장애의 결과일 수 있음)과 체인 목록 일부가 시간 초과·오류여서
     * 덜 정확한 링크는 {@code no-store}다(서버도 빈 체인 목록은 캐시하지 않는다).
     */
    @Override
    public ResponseEntity<List<BookingLink>> getMovieBookingLinks(Long movieId) {
        ContentDetailApiService.BookingLinks result = contentDetailApiService.bookingLinks(movieId);
        CacheControl cacheControl = result.complete() && !result.links().isEmpty()
                ? CacheControl.maxAge(BOOKING_LINKS_MAX_AGE).cachePrivate()
                : CacheControl.noStore();
        return ResponseEntity.ok().cacheControl(cacheControl).body(result.links());
    }

    @Override
    public ResponseEntity<TvDetailResponse> getTv(Long tvId) {
        return ResponseEntity.ok(contentDetailApiService.getTv(tvId));
    }

    @Override
    public ResponseEntity<List<ExternalRating>> getTvRatings(Long tvId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(contentDetailApiService.tvRatings(tvId));
    }
}
