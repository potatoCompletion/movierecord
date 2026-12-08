package com.my.movierecord.person.api;

import com.my.movierecord.api.generated.api.PersonApi;
import com.my.movierecord.api.generated.model.ContentMediaType;
import com.my.movierecord.api.generated.model.FilmographyItem;
import com.my.movierecord.api.generated.model.PersonDetail;
import com.my.movierecord.common.api.ContentNotFoundException;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbPersonDetail;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/people/{personId}}. 계약은 {@code api/openapi.yaml}이고, 매핑은 생성된 {@link PersonApi}가 갖는다.
 *
 * <p>인물 상세는 핵심 콘텐츠라 TMDB 장애는 예외로 전파돼 {@code ApiExceptionHandler}가 503으로 바꾼다.
 */
@RequiredArgsConstructor
@RestController
public class PersonApiController implements PersonApi {

    private final TmdbClient tmdbClient;

    @Override
    public ResponseEntity<PersonDetail> getPerson(Long personId) {
        TmdbPersonDetail detail = tmdbClient.getPersonDetail(personId);
        if (detail == null) {
            throw new ContentNotFoundException();
        }
        return ResponseEntity.ok(toModel(detail));
    }

    private static PersonDetail toModel(TmdbPersonDetail detail) {
        List<FilmographyItem> filmography = detail.filmography() == null ? List.of()
                : detail.filmography().stream().map(PersonApiController::toModel).toList();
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
