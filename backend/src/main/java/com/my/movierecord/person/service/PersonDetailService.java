package com.my.movierecord.person.service;

import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.FilmographyItem;
import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbPersonDetail;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * {@code GET /api/people/{personId}} 응답을 만든다. 성공 응답만 {@value #CACHE} 캐시에 담는다.
 *
 * <p>TMDB 오류와 "인물 없음"은 예외로 끝나므로 캐시에 남지 않는다. 캐시 저장소(Redis) 장애는
 * {@code CacheConfig}의 오류 처리기가 캐시 미스로 바꿔, 이 메서드가 TMDB를 직접 부른다.
 *
 * <p>TMDB 언어는 {@code ko-KR}로 고정이라 키는 인물 ID 하나다. 언어나 지역을 파라미터로 받게 되면 키에 넣어야 한다.
 * SSR 인물 화면({@code PersonDetailController})은 이 캐시를 쓰지 않는다.
 */
@Service
@RequiredArgsConstructor
public class PersonDetailService {

    public static final String CACHE = "personDetail";

    private final TmdbClient tmdbClient;

    @Cacheable(cacheNames = CACHE, key = "#personId")
    public PersonDetail getPerson(long personId) {
        TmdbPersonDetail detail = tmdbClient.getPersonDetail(personId);
        if (detail == null) {
            throw new ContentNotFoundException();
        }
        return toModel(detail);
    }

    private static PersonDetail toModel(TmdbPersonDetail detail) {
        List<FilmographyItem> filmography = detail.filmography() == null ? List.of()
                : detail.filmography().stream().map(PersonDetailService::toModel).toList();
        return new PersonDetail(detail.id(), detail.name(), filmography)
                .profileUrl(detail.profileUrl())
                .knownForDepartment(detail.knownForDepartment())
                .birthday(detail.birthday())
                .biography(detail.biography());
    }

    private static FilmographyItem toModel(TmdbPersonDetail.FilmographyItem item) {
        // 페이지(person-detail.html)와 같은 규칙: movie가 아니면 tv로 본다.
        ContentMediaType mediaType = "movie".equals(item.mediaType()) ? ContentMediaType.MOVIE : ContentMediaType.TV;
        return new FilmographyItem(item.tmdbId(), mediaType)
                .title(item.title())
                .year(item.year())
                .posterUrl(item.posterUrl());
    }
}
