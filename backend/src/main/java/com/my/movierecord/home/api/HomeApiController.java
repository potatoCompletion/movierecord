package com.my.movierecord.home.api;

import com.my.movierecord.api.generated.api.HomeApi;
import com.my.movierecord.api.generated.model.HomeBoxOffice;
import com.my.movierecord.api.generated.model.HomeNowPlayingMovie;
import com.my.movierecord.api.generated.model.HomeRecentRecord;
import com.my.movierecord.api.generated.model.HomeSpotlight;
import com.my.movierecord.api.generated.model.HomeTopRating;
import com.my.movierecord.api.generated.model.HomeUpcomingMovie;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.home.service.HomeApiService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;

/**
 * 홈 화면 섹션 6개({@code GET /api/home/*}). 모두 공개다. 계약은 {@code api/openapi.yaml}이다.
 * 섹션마다 따로 부르고, 각 섹션은 실패해도 200 빈 목록이다({@link HomeApiService}).
 */
@RequiredArgsConstructor
@ApiController
public class HomeApiController implements HomeApi {

    private final HomeApiService homeApiService;

    @Override
    public ResponseEntity<List<HomeSpotlight>> getHomeSpotlights() {
        return ResponseEntity.ok(homeApiService.spotlights());
    }

    @Override
    public ResponseEntity<HomeBoxOffice> getHomeBoxOffice() {
        return ResponseEntity.ok(homeApiService.boxOffice());
    }

    @Override
    public ResponseEntity<List<HomeNowPlayingMovie>> getHomeNowPlaying() {
        return ResponseEntity.ok(homeApiService.nowPlaying());
    }

    @Override
    public ResponseEntity<List<HomeUpcomingMovie>> getHomeUpcoming() {
        return ResponseEntity.ok(homeApiService.upcoming());
    }

    @Override
    public ResponseEntity<List<HomeTopRating>> getHomeTopRatings() {
        return ResponseEntity.ok(homeApiService.topRatings());
    }

    @Override
    public ResponseEntity<List<HomeRecentRecord>> getHomeRecentRecords() {
        return ResponseEntity.ok(homeApiService.recentRecords());
    }
}
