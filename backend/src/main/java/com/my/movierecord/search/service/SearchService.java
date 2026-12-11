package com.my.movierecord.search.service;

import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.SearchMediaType;
import com.my.movierecord.api.generated.model.SearchResultItem;
import com.my.movierecord.api.generated.model.TitleSearchItem;
import com.my.movierecord.common.api.TmdbDates;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbSearchItem;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * {@code GET /api/search}, {@code GET /api/search/titles} 응답을 만든다. 결과는 캐시하지 않는다.
 *
 * <p>통합 검색은 핵심 콘텐츠라 TMDB 오류를 그대로 전파하고({@link TmdbClient#searchMultiUnified}),
 * 제목 검색은 부가 기능이라 장애 때 빈 목록이다({@link TmdbClient#searchMulti}의 fallback).
 */
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final Map<String, SearchMediaType> SEARCH_MEDIA_TYPES = Map.of(
            "movie", SearchMediaType.MOVIE, "tv", SearchMediaType.TV, "person", SearchMediaType.PERSON);
    private static final Map<String, ContentMediaType> CONTENT_MEDIA_TYPES = Map.of(
            "movie", ContentMediaType.MOVIE, "tv", ContentMediaType.TV);

    private final TmdbClient tmdbClient;

    public List<SearchResultItem> search(String q) {
        String query = normalize(q);
        if (query.isEmpty()) {
            return List.of();
        }
        return tmdbClient.searchMultiUnified(query).stream()
                .map(SearchService::toSearchResult)
                .filter(Objects::nonNull)
                .toList();
    }

    public List<TitleSearchItem> searchTitles(String q) {
        String query = normalize(q);
        if (query.isEmpty()) {
            return List.of();
        }
        return tmdbClient.searchMulti(query).stream()
                .map(SearchService::toTitleSearchItem)
                .filter(Objects::nonNull)
                .toList();
    }

    private static String normalize(String q) {
        return q == null ? "" : q.strip();
    }

    /** ID 가 없거나 모르는 종류(TMDB 가 새 종류를 추가한 경우 등)는 링크를 만들 수 없으므로 뺀다. */
    private static SearchResultItem toSearchResult(TmdbSearchItem item) {
        SearchMediaType mediaType = item.mediaType() == null ? null : SEARCH_MEDIA_TYPES.get(item.mediaType());
        if (item.id() == null || mediaType == null) {
            return null;
        }
        return new SearchResultItem(item.id(), mediaType)
                .title(item.title())
                .posterUrl(item.posterUrl())
                .releaseDate(TmdbDates.isoDateOrNull(item.releaseDate()));
    }

    private static TitleSearchItem toTitleSearchItem(TmdbSearchItem item) {
        ContentMediaType mediaType = item.mediaType() == null ? null : CONTENT_MEDIA_TYPES.get(item.mediaType());
        if (item.id() == null || mediaType == null) {
            return null;
        }
        return new TitleSearchItem(item.id(), mediaType)
                .title(item.title())
                .posterPath(item.posterPath())
                .posterUrl(item.posterUrl())
                .releaseDate(TmdbDates.isoDateOrNull(item.releaseDate()));
    }
}
