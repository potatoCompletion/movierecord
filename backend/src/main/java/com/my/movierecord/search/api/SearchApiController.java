package com.my.movierecord.search.api;

import com.my.movierecord.api.generated.api.SearchApi;
import com.my.movierecord.api.generated.model.SearchResultItem;
import com.my.movierecord.api.generated.model.TitleSearchItem;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.search.service.SearchService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;

/**
 * {@code GET /api/search}(공개), {@code GET /api/search/titles}(로그인 필요). 계약은 {@code api/openapi.yaml}이다.
 * 통합 검색의 TMDB 오류는 {@code ApiExceptionHandler}가 상태 코드로 바꾼다(502·503).
 */
@RequiredArgsConstructor
@ApiController
public class SearchApiController implements SearchApi {

    private final SearchService searchService;

    @Override
    public ResponseEntity<List<SearchResultItem>> search(String q) {
        return ResponseEntity.ok(searchService.search(q));
    }

    @Override
    public ResponseEntity<List<TitleSearchItem>> searchTitles(String q) {
        return ResponseEntity.ok(searchService.searchTitles(q));
    }
}
