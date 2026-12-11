package com.my.movierecord.content.service;

import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.common.cache.SingleFlight;
import com.my.movierecord.common.exception.ExternalApiClientException;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * TMDB 영화 상세를 {@value #CACHE} 캐시에 담아 준다. 영화 상세 API({@code GET /api/movies/{id}})와 예매 링크 API
 * ({@code GET /api/movies/{id}/booking-links}, 제목이 필요하다)가 같이 쓴다. 두 요청이 거의 동시에 오므로 TMDB 는 보통 한 번만 부른다.
 *
 * <p>성공 응답만 담는다. TMDB 오류, "영화 없음", 깨진 응답은 예외로 끝나 캐시에 남지 않는다. 캐시 저장소(Redis) 장애는
 * {@code CacheConfig}의 fail-open 처리로 캐시 미스가 된다. 서버 렌더링 영화 화면({@code ContentDetailController})은 이 캐시를 쓰지 않는다.
 *
 * <p>값에는 TMDB 평점(vote_average, vote_count)도 들어 있어 최대 {@link #TTL} 늦게 반영될 수 있다. OMDb 평점은 여기 담지 않고
 * 요청마다 부른다(평점은 바뀌므로 캐시하지 않는다는 결정).
 */
@Service
@RequiredArgsConstructor
public class MovieDetailService {

    /**
     * 캐시 이름. 끝의 버전은 값 형식 버전이다(전역 {@code CacheConfig.CACHE_VERSION}과 별개). 값은 {@link TmdbMovieDetail}을
     * 그대로 담으므로 그 필드나 값의 의미(이미지 URL 크기 등)가 바뀌면 올린다.
     */
    public static final String CACHE = "movieDetail.v1";

    /**
     * 캐시 TTL. 값은 영화 하나에 1~3KB 다. 줄거리·장르·이미지는 거의 바뀌지 않지만 TMDB 평점이 함께 들어 있어 짧게 둔다.
     * 상세를 열 때 예매 링크 요청이 같은 값을 다시 읽는 것이 주목적이라 길 필요가 없다.
     */
    public static final Duration TTL = Duration.ofHours(1);

    private final TmdbClient tmdbClient;

    private final SingleFlight<Long, TmdbMovieDetail> singleFlight = new SingleFlight<>();

    /**
     * @throws ContentNotFoundException TMDB 가 빈 응답을 줬을 때(TMDB 404 는 {@link ExternalApiClientException}으로 전파)
     * @throws ExternalApiClientException ID·제목이 없는 깨진 응답(502)
     */
    @Cacheable(cacheNames = CACHE, key = "#movieId")
    public TmdbMovieDetail getMovie(long movieId) {
        return singleFlight.run(movieId, () -> load(movieId));
    }

    private TmdbMovieDetail load(long movieId) {
        TmdbMovieDetail detail = tmdbClient.getMovieDetail(movieId);
        if (detail == null) {
            throw new ContentNotFoundException();
        }
        // id·title 은 스펙상 필수라 없으면 응답할 수 없는 깨진 업스트림 응답이다. 캐시하지 않고 502 로 끝낸다.
        if (detail.id() == null || detail.title() == null) {
            throw new ExternalApiClientException("tmdb", null, "TMDB movie response without id or title");
        }
        return detail;
    }
}
