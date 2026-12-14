package com.my.movierecord.kobis.service;

import org.apache.commons.lang3.StringUtils;
import org.springframework.cache.annotation.Cacheable;
import tools.jackson.databind.ObjectMapper;
import com.my.movierecord.common.cache.SingleFlight;
import com.my.movierecord.kobis.client.KobisClient;
import com.my.movierecord.kobis.dto.BoxOfficeItemDto;
import com.my.movierecord.kobis.dto.KobisBoxOfficeResponse;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class KobisService {

    private static final DateTimeFormatter KOBIS_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final KobisClient kobisClient;
    private final TmdbClient tmdbClient;
    private final ObjectMapper objectMapper;
    private final TmdbImageUrlProvider images;

    private final SingleFlight<LocalDate, List<BoxOfficeItemDto>> flight = new SingleFlight<>();

    /**
     * {@code targetDt} 날짜의 일별 박스오피스. 홈은 Asia/Seoul 기준 어제를 넘긴다. 키는 날짜 문자열(yyyy-MM-dd)이다.
     * 기준일을 호출하는 쪽이 정해 넘기므로, 화면에 보이는 기준일과 실제로 읽은 날짜가 자정 전후에도 어긋나지 않는다.
     *
     * <p>빈 목록은 캐시하지 않는다. KOBIS 장애·응답 오류면 {@link #fetchDailyBoxOffice}가 빈 목록을 주는데, 그것을 하루 캐시하면
     * KOBIS 가 곧 복구돼도 그날 내내 박스오피스가 빈다(nowPlaying 과 같은 기준). 성공 결과의 TTL(하루)은 그대로다.
     * 서버 렌더링 홈과 홈 API 가 동시에 미스를 내도 KOBIS·TMDB 조회는 {@link SingleFlight}로 한 번만 한다
     * ({@code @Cacheable(sync = true)}는 {@code unless}와 함께 쓸 수 없다).
     *
     * <p>DB 는 쓰지 않는다. 항목의 포스터·링크(tmdbId·mediaType)는 TMDB 검색 결과에서 바로 만든다. 예전에는 캐시 미스 때 공개 GET
     * 요청(홈) 처리 중에 콘텐츠 행을 만들었지만, 이 응답에는 행의 값 중 TMDB 검색 결과와 다른 것이 없다. 행은 기록을 저장할 때
     * ({@code WatchRecordService}) 만든다.
     */
    @Cacheable(value = "dailyBoxOffice", key = "#targetDt.toString()", unless = "#result.isEmpty()")
    public List<BoxOfficeItemDto> getDailyBoxOffice(LocalDate targetDt) {
        return flight.run(targetDt, () -> fetchDailyBoxOffice(targetDt));
    }

    private List<BoxOfficeItemDto> fetchDailyBoxOffice(LocalDate targetDt) {
        try {
            String dateStr = targetDt.format(KOBIS_DATE);
            String json = kobisClient.fetchDailyBoxOffice(dateStr);
            if (json == null) {
                return List.of();
            }

            KobisBoxOfficeResponse response = objectMapper.readValue(json, KobisBoxOfficeResponse.class);
            if (response.boxOfficeResult() == null
                    || response.boxOfficeResult().dailyBoxOfficeList() == null) {
                return List.of();
            }

            return response.boxOfficeResult()
                    .dailyBoxOfficeList()
                    .stream()
                    .filter(item -> StringUtils.isNotBlank(item.openDt()))
                    .map(item -> {
                        String year = item.openDt().split("-")[0];
                        return BoxOfficeItemDto.of(item, findMovie(item.movieNm(), year), images);
                    })
                    .toList();
        } catch (Exception e) {
            log.warn("KOBIS box office fetch failed for {}: {}", targetDt, e.getMessage());
            return List.of();
        }
    }

    /** KOBIS 영화명·개봉 연도로 TMDB 영화를 찾는다. 제목이 가장 비슷한 결과를 고르고, 없거나 검색이 실패하면 null. */
    private TmdbSearchItem findMovie(String movieNm, String year) {
        try {
            List<TmdbSearchItem> results = tmdbClient.searchMovie(movieNm, year);
            if (results.isEmpty() || results.getFirst().id() == null) {
                return null;
            }

            List<TmdbSearchItem> validResults = results.stream()
                    .filter(r -> r.title() != null && r.id() != null)
                    .toList();
            if (validResults.isEmpty()) {
                return null;
            }

            String replacedMovieNm = movieNm.replace(" ", "");
            int bestScoreIndex = -1;
            int bestScore = Integer.MIN_VALUE;

            for (int i = 0; i < validResults.size(); i++) {
                TmdbSearchItem item = validResults.get(i);

                String replacedTitle = item.title().replace(" ", "");
                int score = getTitleEqualScore(replacedTitle, replacedMovieNm);

                if (score > bestScore) {
                    bestScore = score;
                    bestScoreIndex = i;
                }
            }

            return validResults.get(bestScoreIndex);
        } catch (Exception e) {
            log.warn("TMDB search failed for '{}': {}", movieNm, e.getMessage());
            return null;
        }
    }

    private int getTitleEqualScore(String title, String movieNm) {
        int minLength = Math.min(title.length(), movieNm.length());

        int matched = 0;
        int mismatched = 0;

        for (int i = 0; i < minLength; i++) {
            if (title.charAt(i) == movieNm.charAt(i)) {
                matched++;
            } else {
                mismatched++;
            }
        }

        mismatched += Math.abs(title.length() - movieNm.length());

        return matched -  mismatched;
    }

}
