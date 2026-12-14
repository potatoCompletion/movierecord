package com.my.movierecord.kobis.service;

import com.my.movierecord.kobis.client.KobisClient;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/**
 * 박스오피스 항목의 포스터·링크를 TMDB 검색 결과에서 바로 만드는지 본다. {@link KobisService}는 DB(콘텐츠 행)에 의존하지 않으므로,
 * 공개 GET(홈) 처리 중 캐시 미스가 나도 콘텐츠 행이 생기지 않는다.
 */
class KobisServiceTest {

    private static final LocalDate BASE_DATE = LocalDate.of(2026, 12, 10);
    private static final String TWO_MOVIES = """
            {"boxOfficeResult":{"dailyBoxOfficeList":[
              {"rank":"1","movieNm":"마지막 상영","audiAcc":"3,456,789","openDt":"2026-11-26"},
              {"rank":"2","movieNm":"찾을 수 없는 영화","audiAcc":"1,000","openDt":"2026-12-03"}]}}
            """;

    private final KobisClient kobisClient = mock(KobisClient.class);
    private final TmdbClient tmdbClient = mock(TmdbClient.class);
    private final KobisService service = new KobisService(kobisClient, tmdbClient, JsonMapper.builder().build(),
            new TmdbImageUrlProvider("https://image.tmdb.org/t/p"));

    @Test
    void 항목의_tmdbId_mediaType_포스터는_제목이_가장_비슷한_TMDB_검색_결과에서_만든다() {
        given(kobisClient.fetchDailyBoxOffice("20261210")).willReturn(TWO_MOVIES);
        given(tmdbClient.searchMovie("마지막 상영", "2026")).willReturn(List.of(
                new TmdbSearchItem(11L, "마지막 상영회", "/other.jpg", null, "movie", "2026-11-26"),
                // id 가 없는 결과는 제목이 같아도 고르지 않는다(링크를 만들 수 없다).
                new TmdbSearchItem(null, "마지막 상영", "/noid.jpg", null, "movie", "2026-11-26"),
                new TmdbSearchItem(22L, "마지막 상영", "/match.jpg", null, "movie", "2026-11-26")));
        given(tmdbClient.searchMovie("찾을 수 없는 영화", "2026")).willReturn(List.of());

        List<BoxOfficeItemDto> items = service.getDailyBoxOffice(BASE_DATE);

        assertThat(items).containsExactly(
                new BoxOfficeItemDto(1, "마지막 상영", "https://image.tmdb.org/t/p/w342/match.jpg", 3_456_789L,
                        22L, "movie"),
                new BoxOfficeItemDto(2, "찾을 수 없는 영화", null, 1_000L, null, null));
    }

    @Test
    void TMDB_검색이_실패한_항목은_포스터와_링크_없이_순위만_보인다() {
        given(kobisClient.fetchDailyBoxOffice("20261210")).willReturn(TWO_MOVIES);
        given(tmdbClient.searchMovie("마지막 상영", "2026")).willThrow(new IllegalStateException("TMDB down"));
        given(tmdbClient.searchMovie("찾을 수 없는 영화", "2026")).willReturn(List.of());

        assertThat(service.getDailyBoxOffice(BASE_DATE))
                .extracting(BoxOfficeItemDto::rank, BoxOfficeItemDto::tmdbId, BoxOfficeItemDto::posterUrl)
                .containsExactly(tuple(1, null, null), tuple(2, null, null));
    }
}
