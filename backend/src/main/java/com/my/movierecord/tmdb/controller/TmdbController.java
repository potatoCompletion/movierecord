package com.my.movierecord.tmdb.controller;

import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 서버 렌더링 화면의 JS 가 쓰는 검색 JSON. 기록 폼({@code tmdb-search.js})이 {@code /search}를,
 * 헤더 자동완성({@code header-search.js})이 {@code /search/unified}를 부른다.
 *
 * <p>SPA 전환용 API 로 대체됐다: {@code GET /api/search/titles}(기록 폼), {@code GET /api/search}(검색 화면).
 * 서버 렌더링 화면이 남아 있는 동안만 두고, 전환 정리 단계에서 지운다(docs/spa-migration/api-inventory.md 4장 7단계).
 *
 * @deprecated {@code api/openapi.yaml}의 {@code /api/search}, {@code /api/search/titles}를 쓴다.
 */
@Deprecated
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/tmdb")
public class TmdbController {

    private final TmdbClient tmdbClient;

    @GetMapping("/search")
    public List<TmdbSearchItem> search(@RequestParam String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return tmdbClient.searchMulti(query);
    }

    /** 헤더 자동완성. 부가 영역이라 TMDB 장애 때 503 이 아니라 200 빈 목록이다(검색 화면 {@code /search}는 503 유지). */
    @GetMapping("/search/unified")
    public List<TmdbSearchItem> searchUnified(@RequestParam String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return tmdbClient.searchMultiSuggest(query);
    }
}
